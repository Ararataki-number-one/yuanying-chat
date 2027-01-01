package local.pocketchat

import android.content.Context
import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointId
import java.io.IOException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.pocketchat.LumaLinkNode.ProxyStreamHandle
import local.pocketchat.LumaLinkNode.ensureStarted
import local.pocketchat.LumaLinkNode.recordTelemetry
import org.json.JSONObject

/** Stateless Iroh endpoint, stream-opening and wire frame adapters. */
internal object LinkTransport {
    const val TAG = "LumaLinkNode"
    const val HANDSHAKE_TIMEOUT_MS = 18_000L
    const val RPC_TIMEOUT_MS = 25_000L
    const val PROXY_OPEN_TIMEOUT_MS = 15_000L

    fun collectReachableAddrs(ep: Endpoint): Pair<String, List<String>> {
        var relay = ""
        val addrs = LinkedHashSet<String>()
        try {
            ep.addr().use { addr ->
                relay = addr.relayUrl().orEmpty().trim()
                for (a in addr.directAddresses()) {
                    val trimmed = a.trim()
                    if (LumaLinkProtocol.isRoutableSocketAddr(trimmed)) {
                        addrs.add(trimmed)
                    }
                }
            }
        } catch (_: Exception) {}
        if (addrs.isEmpty()) {
            try {
                for (a in ep.boundSockets()) {
                    val trimmed = a.trim()
                    if (LumaLinkProtocol.isRoutableSocketAddr(trimmed)) {
                        addrs.add(trimmed)
                    }
                }
            } catch (_: Exception) {}
        }
        return relay to addrs.toList()
    }

    fun buildEndpointAddr(peer: LumaLinkStore.TrustedPeer): EndpointAddr {
        val id = EndpointId.fromString(peer.nodeId)
        return EndpointAddr(id, peer.relayUrl.ifEmpty { null }, peer.directAddrs)
    }

    fun closeRpcConnection(conn: Connection) {
        try { conn.close(0L, ByteArray(0)) } catch (_: Exception) {}
        try { conn.close() } catch (_: Exception) {}
    }

    fun openProxyStream(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        syncUuid: String,
        targetHost: String,
        targetPort: Int,
        session: ProxySessions.Session,
    ): ProxyStreamHandle {
        PeerAccess.require(peer.nodeId, peer.epoch)
        val opening = SupervisorJob()
        session.attach(AutoCloseable { opening.cancel() })
        session.onClose(PeerAccess.watch(peer.nodeId,peer.epoch) { session.close() })
        var connection: Connection? = null
        var stream: BiStream? = null
        var transferred = false
        try {
            return runBlocking(opening) {
                val ep = ensureStarted(context)
                val peerAddr = buildEndpointAddr(peer)
                // Keep ownership outside withTimeout, including cancellation at the return boundary.
                val conn = withTimeout(PROXY_OPEN_TIMEOUT_MS) {
                    ep.connect(peerAddr, LumaLinkProtocol.ALPN_PROXY_BYTES).also { connection = it }
                }
                recordTelemetry(peer.nodeId, conn)
                val bi = withTimeout(PROXY_OPEN_TIMEOUT_MS) { conn.openBi().also { stream = it } }
                val resp = withTimeout(PROXY_OPEN_TIMEOUT_MS) {
                    writeJsonFrame(bi, LumaLinkProtocol.buildProxyOpenRequest(syncUuid, targetHost, targetPort))
                    readJsonFrame(bi)
                }
                if (!resp.optBoolean("ok", false)) {
                    val msg = resp.optJSONObject("error")?.optString("message").orEmpty()
                        .ifBlank { resp.optString("message", "电脑端拒绝了代理隧道请求") }
                    throw IOException(msg)
                }
                val handle = ProxyStreamHandle(conn, bi)
                transferred = true
                // attach closes the handle itself if teardown won the race.
                session.attach(handle)
                handle
            }
        } catch (err: Exception) {
            if (err is InterruptedException) Thread.currentThread().interrupt()
            if (connection == null && opening.isActive) {
                LumaLinkNode.recordOffline(peer.nodeId, err.javaClass.simpleName)
            }
            throw IOException("电脑代理隧道连接失败", err)
        } finally {
            opening.cancel()
            if (!transferred) {
                try { stream?.close() } catch (_: Exception) {}
                try { connection?.close(0L, ByteArray(0)) } catch (_: Exception) {}
                try { connection?.close() } catch (_: Exception) {}
            }
        }
    }

    suspend fun writeJsonFrame(bi: BiStream, json: JSONObject) {
        val framed = LumaLinkProtocol.encodeJsonFrame(json)
        bi.send().use { it.writeAll(framed) }
    }

    suspend fun readJsonFrame(bi: BiStream): JSONObject = bi.recv().use { receiver ->
        val hdr = receiver.readExact(4u)
        val len = LumaLinkProtocol.decodeFrameLengthHeader(hdr)
        val body = receiver.readExact(len.toUInt())
        WireJson.objectFromBytes(body)
    }
}
