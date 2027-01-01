package local.pocketchat

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import computer.iroh.Connection
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import local.pocketchat.LinkTransport.HANDSHAKE_TIMEOUT_MS
import local.pocketchat.LinkTransport.RPC_TIMEOUT_MS
import local.pocketchat.LinkTransport.TAG
import local.pocketchat.LinkTransport.buildEndpointAddr
import local.pocketchat.LinkTransport.closeRpcConnection
import local.pocketchat.LinkTransport.readJsonFrame
import local.pocketchat.LinkTransport.writeJsonFrame
import local.pocketchat.LumaLinkNode.BlobProgressListener
import local.pocketchat.LumaLinkNode.ensureStarted
import local.pocketchat.LumaLinkNode.recordTelemetry
import org.json.JSONObject

/** Resumable, ticket-bound blob transfer. Only revocation cleanup outlives the transfer job. */
internal class LinkBlobTransport(private val scope: CoroutineScope) {
    suspend fun pull(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        ticketId: String,
        fallbackFileName: String,
        expectedSha256: String,
        fallbackMime: String,
        sourceLabel: String,
        progress: BlobProgressListener?,
        owner: EnvironmentSpec.Identity,
    ): JSONObject = coroutineScope {
        val cleanTicket = ticketId.trim()
        if (cleanTicket.isEmpty()) throw IOException("缺少文件传输票据 (ticketId)")
        PeerAccess.require(peer.nodeId,peer.epoch)
        val partsDir = File(Profiles.global(context).cacheDir, "lumalink-blob-parts")
        val cache = PeerDownloads(partsDir, peer.nodeId, peer.epoch, cleanTicket)
        try {
            val expectedNorm = expectedSha256.trim().lowercase(Locale.ROOT)
            val ep = ensureStarted(context)
            val peerAddr = buildEndpointAddr(peer)

            if (!partsDir.exists()) partsDir.mkdirs()
            val partFile = cache.part
            val metaFile = cache.meta

            // Resume from existing .part only if ticketId + sha256 match cleanly.
            var resumeOffset = 0L
            if (partFile.isFile && metaFile.isFile) {
                try {
                    val meta = JSONObject(metaFile.readText(StandardCharsets.UTF_8))
                    val prevSha = meta.optString("sha256", "").trim().lowercase(Locale.ROOT)
                    val prevSize = meta.optLong("sizeBytes", -1L)
                    val curLen = partFile.length()
                    val shaOk = meta.optString("ticketId") == cleanTicket && meta.optLong("pairedAtMs", -1) == peer.pairedAtMs &&
                        meta.optString("owner") == owner.environmentId && meta.optInt("generation", -1) == owner.generation &&
                        prevSha.isNotEmpty() && (expectedNorm.isEmpty() || prevSha == expectedNorm)
                    if (shaOk && curLen > 0L && (prevSize < 0L || curLen <= prevSize)) {
                        resumeOffset = curLen
                    } else {
                        cache.discard()
                    }
                } catch (_: Exception) {
                    cache.discard()
                }
            } else if (partFile.exists() || metaFile.exists()) cache.discard()

            val conn = try {
                withTimeout(HANDSHAKE_TIMEOUT_MS) {
                    ep.connect(peerAddr, LumaLinkProtocol.ALPN_BLOB_BYTES)
                }
            } catch (err: Throwable) {
                Log.w(TAG, "Connect failed alpn=${LumaLinkProtocol.ALPN_BLOB}: ${err.javaClass.simpleName}")
                LumaLinkNode.recordOffline(peer.nodeId, err.message.orEmpty())
                throw IOException("无法连接电脑文件通道，请确认电脑在线", err)
            }
            try {
                val transferJob = currentCoroutineContext()[Job]
                val revoked = PeerAccess.watch(peer.nodeId,peer.epoch) {
                    transferJob?.cancel()
                    scope.launch { closeRpcConnection(conn) }
                }
                try {
                    recordTelemetry(peer.nodeId, conn)
                    LumaLinkStore.touchLastSeen(context, peer.nodeId, peer.epoch)
                    val bi = withTimeout(HANDSHAKE_TIMEOUT_MS) { conn.openBi() }
                    try {
                        writeJsonFrame(bi, LumaLinkProtocol.buildBlobRequest(cleanTicket, resumeOffset))
                        bi.send().use { it.finish() }
                        val headerJson = withTimeout(RPC_TIMEOUT_MS) { readJsonFrame(bi) }
                        val hdr = LumaLinkProtocol.BlobHeader.fromJson(headerJson)
                        if (!hdr.ok) {
                            cache.rejected(hdr.errorCode)
                            throw IOException(hdr.errorMessage.ifBlank { "电脑端拒绝文件传输 (${hdr.errorCode})" })
                        }
                        val finalShaExpected = expectedNorm.ifEmpty { hdr.sha256 }
                        if (!LumaLinkProtocol.isValidSha256Hex(finalShaExpected) ||
                            (hdr.sha256.isNotBlank() && hdr.sha256 != finalShaExpected)) {
                            cache.discard()
                            throw IOException("文件摘要不匹配")
                        }
                        val finalName = DownloadFileFormat.safeName(
                            hdr.fileName.ifBlank { fallbackFileName.ifBlank { "pc_transfer.bin" } }
                        )
                        val finalMime = hdr.mime.ifBlank { fallbackMime.ifBlank { "application/octet-stream" } }
                        val totalSize = hdr.sizeBytes
                        val actualOffset = hdr.offset

                        if (actualOffset != resumeOffset) {
                            // Server chose a different offset (e.g. 0); restart part file cleanly.
                            if (actualOffset == 0L) {
                                partFile.delete()
                                resumeOffset = 0L
                            } else {
                                cache.discard()
                                throw IOException("断点续传偏移不匹配：请求 $resumeOffset，对端返回 $actualOffset")
                            }
                        }

                        metaFile.writeText(
                            J.obj(
                                "ticketId", cleanTicket,
                                "pairedAtMs", peer.pairedAtMs,
                                "owner", owner.environmentId,
                                "generation", owner.generation,
                                "fileName", finalName,
                                "sizeBytes", totalSize,
                                "sha256", finalShaExpected,
                            ).toString(),
                            StandardCharsets.UTF_8,
                        )

                        var received = resumeOffset
                        progress?.onProgress(received, totalSize)
                        FileOutputStream(partFile, resumeOffset > 0L).use { fos ->
                            bi.recv().use { receiver ->
                                while (received < totalSize) {
                                    val remain = (totalSize - received).coerceAtMost(LumaLinkProtocol.BLOB_STREAM_CHUNK_BYTES.toLong())
                                    val chunk = withTimeout(RPC_TIMEOUT_MS) { receiver.read(remain.toUInt()) }
                                    if (chunk.isEmpty()) break
                                    fos.write(chunk)
                                    received += chunk.size.toLong()
                                    progress?.onProgress(received, totalSize)
                                }
                            }
                            fos.fd.sync()
                        }

                        if (received != totalSize) {
                            throw IOException("文件传输未完成（已接收 $received / $totalSize 字节），再次点击可断点续传")
                        }

                        // Mandatory full-file SHA-256 verification before atomic publication into Downloads!
                        val computedSha = sha256File(partFile)
                        if (finalShaExpected.isNotEmpty() && !computedSha.equals(finalShaExpected, ignoreCase = true)) {
                            cache.discard()
                            throw IOException("文件 SHA-256 校验失败，已自动丢弃损坏缓存")
                        }

                        val label = sourceLabel.trim().ifEmpty { "来自电脑 · 工作台" }
                        PeerAccess.require(peer.nodeId, peer.epoch)
                        try {
                            PluginRouteClient.publishPeerFile(
                                context, owner, partFile, finalName, finalMime,
                                "lumalink://${peer.nodeId}/$cleanTicket",
                                label, totalSize, finalShaExpected, { PeerAccess.valid(peer.nodeId,peer.epoch) },
                            )
                        } finally {
                            // A complete file is no longer a resumable transfer, including on owner loss.
                            cache.discard()
                        }
                    } finally {
                        try { bi.close() } catch (_: Exception) {}
                    }
                } finally { revoked.close() }
            } finally {
                try { conn.close(0L, "blob done".toByteArray(StandardCharsets.UTF_8)) } catch (_: Exception) {}
                try { conn.close() } catch (_: Exception) {}
            }
        } finally { cache.close() }
    }

    private suspend fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(LumaLinkProtocol.BLOB_STREAM_CHUNK_BYTES)
        FileInputStream(file).use { fis ->
            var n = fis.read(buf)
            while (n > 0) {
                currentCoroutineContext().ensureActive()
                md.update(buf, 0, n)
                n = fis.read(buf)
            }
        }
        return Sha256.hex(md.digest())
    }

    suspend fun serve(context: Context, remoteId: String, conn: Connection, epoch: Long) {
        try {
            coroutineScope {
                while (true) {
                    val bi = try {
                        conn.acceptBi()
                    } catch (_: Exception) {
                        break
                    }
                    launch {
                        try {
                            val req = withTimeout(RPC_TIMEOUT_MS) { readJsonFrame(bi) }
                            if (LumaLinkProtocol.isChannelProbe(req)) {
                                if (LumaLinkStore.isTrusted(context, remoteId)) {
                                    writeJsonFrame(bi, LumaLinkProtocol.channelProbe(LumaLinkProtocol.ALPN_BLOB))
                                    bi.send().use { it.finish() }
                                }
                                return@launch
                            }
                            val ticketId = req.optString("ticketId", "").trim()
                            val offset = req.optLong("offset", 0L)
                            PeerAccess.require(remoteId,epoch)
                            val access = BlobTicketRegistry.shared()
                                .validateAccess(ticketId, remoteId, offset, System.currentTimeMillis())
                            if (!access.ok || access.ticket == null) {
                                writeJsonFrame(bi, LumaLinkProtocol.buildBlobErrHeader(access.errorCode, access.errorMessage))
                                bi.send().use { it.finish() }
                                return@launch
                            }
                            val ticket = access.ticket
                            val input: InputStream = openTicketInputStream(context, ticket.sourceRef)
                                ?: run {
                                    writeJsonFrame(bi, LumaLinkProtocol.buildBlobErrHeader("file_unavailable", "Local source file unavailable"))
                                    bi.send().use { it.finish() }
                                    return@launch
                                }
                            input.use { stream ->
                                if (offset > 0L) {
                                    skipExact(stream, offset)
                                }
                                writeJsonFrame(
                                    bi,
                                    LumaLinkProtocol.buildBlobOkHeader(
                                        ticket.fileName,
                                        ticket.sizeBytes,
                                        ticket.sha256,
                                        offset,
                                        ticket.mime,
                                    ),
                                )
                                val buf = ByteArray(LumaLinkProtocol.BLOB_STREAM_CHUNK_BYTES)
                                var remaining = ticket.sizeBytes - offset
                                bi.send().use { sender ->
                                    while (remaining > 0L) {
                                        currentCoroutineContext().ensureActive()
                                        val toRead = remaining.coerceAtMost(buf.size.toLong()).toInt()
                                        val n = stream.read(buf, 0, toRead)
                                        if (n <= 0) break
                                        sender.writeAll(if (n == buf.size) buf else buf.copyOf(n))
                                        remaining -= n.toLong()
                                    }
                                    sender.finish()
                                }
                            }
                        } catch (err: Exception) {
                            try {
                                writeJsonFrame(bi, LumaLinkProtocol.buildBlobErrHeader("stream_error", err.message ?: "error"))
                                bi.send().use { it.finish() }
                            } catch (_: Exception) {}
                        } finally {
                            try { bi.close() } catch (_: Exception) {}
                        }
                    }
                }
            }
        } finally {
            try { conn.close() } catch (_: Exception) {}
        }
    }

    private fun openTicketInputStream(context: Context, sourceRef: String): InputStream? {
        if (sourceRef.isBlank()) return null
        return try {
            if (sourceRef.startsWith("content://") || sourceRef.startsWith("file://")) {
                context.contentResolver.openInputStream(sourceRef.toUri())
            } else {
                val f = File(sourceRef)
                if (f.isFile) FileInputStream(f) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    @Throws(IOException::class)
    private fun skipExact(stream: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discard = ByteArray(8192)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
                continue
            }
            val n = stream.read(discard, 0, remaining.coerceAtMost(discard.size.toLong()).toInt())
            if (n < 0) throw IOException("Unexpected EOF while skipping to resume offset")
            remaining -= n.toLong()
        }
    }
}
