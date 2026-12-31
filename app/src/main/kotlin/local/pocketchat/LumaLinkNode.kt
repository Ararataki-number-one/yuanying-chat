package local.pocketchat

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointBuilder
import computer.iroh.EndpointId
import computer.iroh.IrohAndroid
import computer.iroh.RelayMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android Iroh 1.7 / UniFFI 2.0.0 transport node for LumaPocket Sync v2.0.
 *
 * Strictly enforces:
 * - {@link IrohAndroid#installAndroidContext(Context)} once before endpoint binding
 * - Persistent Ed25519 SecretKey encrypted at rest in {@link LumaLinkStore}
 * - Fail-closed trust gate: untrusted peers on non-pair ALPNs are immediately closed with code 403
 * - Exact [u32 BE][UTF-8 JSON] framing matching LumaBrowse-v2/src-tauri/src/sync/node.rs
 */
internal object LumaLinkNode {
    enum class TransportKind { OFFLINE, CONNECTING, DIRECT, RELAY }

    data class PeerTelemetry(
        val kind: TransportKind,
        val rttMs: Long,
        val updatedAtMs: Long,
        val lastError: String = "",
        val pathLabel: String = "",
    )

    class ProxyStreamHandle internal constructor(
        private val connection: Connection,
        private val biStream: BiStream,
    ) : ProxySessions.Remote {
        private val closed = AtomicBoolean(false)
        private val lifetime = SupervisorJob()
        private val finished = AtomicBoolean(false)
        private val sender = biStream.send()
        private val receiver = biStream.recv()
        @Volatile private var receivedFin = false

        // Java callers already own a bounded worker. Resume on its event loop.
        private fun <T> blocking(block: suspend () -> T): T {
            if (closed.get()) throw IOException("Proxy stream closed")
            return try {
                runBlocking(lifetime) { block() }
            } catch (e: Exception) {
                if (e is InterruptedException) Thread.currentThread().interrupt()
                throw IOException("Proxy I/O failed", e)
            }
        }

        override fun writeAllBlocking(data: ByteArray) = blocking { sender.writeAll(data) }

        override fun readBlocking(maxLen: Int): ByteArray? = blocking {
            receiver.read(maxLen.coerceIn(1, 65536).toUInt()).also {
                if (it.isEmpty()) receivedFin = true
            }
        }

        override fun finishSendBlocking() = blocking {
            if (!finished.get()) {
                sender.finish()
                finished.set(true)
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            lifetime.cancel()
            // Abort stalled native reads on error. Never race a clean FIN with CONNECTION_CLOSE.
            if (!finished.get() || !receivedFin) {
                try { connection.close(0L, ByteArray(0)) } catch (_: Exception) {}
            }
            try { sender.close() } catch (_: Exception) {}
            try { receiver.close() } catch (_: Exception) {}
            try { biStream.close() } catch (_: Exception) {}
            try { connection.close() } catch (_: Exception) {}
        }
    }

    private const val TAG = "LumaLinkNode"
    private const val HANDSHAKE_TIMEOUT_MS = 18_000L
    private const val RPC_TIMEOUT_MS = 25_000L
    private const val PROXY_OPEN_TIMEOUT_MS = 15_000L

    // Never log arbitrary method strings supplied by a peer.
    private val loggableRpcMethods = setOf(
        LumaLinkProtocol.METHOD_PC_CONTROL,
        LumaLinkProtocol.METHOD_APOLLO_INFO,
        LumaLinkProtocol.METHOD_DEVICE_INFO,
        LumaLinkProtocol.METHOD_ENV_LIST,
        LumaLinkProtocol.METHOD_ENV_PULL,
        LumaLinkProtocol.METHOD_ENV_PUSH,
        LumaLinkProtocol.METHOD_ENV_HANDOFF_ACQUIRE,
        LumaLinkProtocol.METHOD_VAULT_SYNC,
        LumaLinkProtocol.METHOD_FILE_OFFER,
        LumaLinkProtocol.METHOD_WORKBENCH_SYNC,
        LumaLinkProtocol.METHOD_INBOX_SEND,
        LumaLinkProtocol.METHOD_TABS_LIST,
        LumaLinkProtocol.METHOD_DOWNLOAD_SUBMIT,
        LumaLinkProtocol.METHOD_DOWNLOAD_STATUS,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startMutex = Mutex()
    private val contextInstalled = AtomicBoolean(false)
    private val telemetryByPeer = ConcurrentHashMap<String, PeerTelemetry>()
    private val rpcConnections = ConcurrentHashMap<String, Connection>()
    private val rpcConnectLocks = ConcurrentHashMap<String, Mutex>()

    @Volatile private var appContext: Context? = null
    @Volatile private var endpoint: Endpoint? = null
    @Volatile private var acceptJob: Job? = null
    @Volatile private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @JvmStatic
    fun telemetry(nodeId: String?): PeerTelemetry {
        val key = nodeId?.trim()?.lowercase().orEmpty()
        return telemetryByPeer[key] ?: PeerTelemetry(TransportKind.OFFLINE, -1L, 0L)
    }

    @JvmStatic
    fun isStarted(): Boolean = endpoint?.let { !it.isClosed() } == true

    @JvmStatic
    fun localNodeIdOrEmpty(): String = try {
        endpoint?.id()?.toString().orEmpty()
    } catch (_: Exception) {
        ""
    }

    @JvmStatic
    fun localRelayUrlOrEmpty(): String = try {
        endpoint?.addr()?.use { it.relayUrl().orEmpty() }.orEmpty()
    } catch (_: Exception) {
        ""
    }

    @JvmStatic
    fun localBoundAddrs(): List<String> = try {
        val ep = endpoint ?: return emptyList()
        collectReachableAddrs(ep).second
    } catch (_: Exception) {
        emptyList()
    }

    private fun collectReachableAddrs(ep: Endpoint): Pair<String, List<String>> {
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

    @JvmStatic
    @Throws(IOException::class)
    fun ensureStartedBlocking(context: Context): String = runBlocking {
        ensureStarted(context).id().toString()
    }

    suspend fun ensureStarted(context: Context): Endpoint {
        val current = endpoint
        if (current != null && !current.isClosed()) return current
        return startMutex.withLock {
            val recheck = endpoint
            if (recheck != null && !recheck.isClosed()) return@withLock recheck
            val global = Profiles.global(context).applicationContext
            appContext = global
            if (contextInstalled.compareAndSet(false, true)) {
                try {
                    IrohAndroid.installAndroidContext(global)
                } catch (err: Throwable) {
                    contextInstalled.set(false)
                    throw IOException("Iroh Android 运行时初始化失败", err)
                }
            }
            val secretBytes = LumaLinkStore.loadOrCreateSecretKey(global)
            val bound = try {
                val builder = EndpointBuilder()
                try {
                    builder.applyN0()
                    builder.secretKey(secretBytes)
                    builder.relayMode(RelayMode.defaultMode())
                    builder.alpns(
                        listOf(
                            LumaLinkProtocol.ALPN_PAIR_BYTES,
                            LumaLinkProtocol.ALPN_RPC_BYTES,
                            LumaLinkProtocol.ALPN_PROXY_BYTES,
                            LumaLinkProtocol.ALPN_EVENTS_BYTES,
                            LumaLinkProtocol.ALPN_BLOB_BYTES,
                        )
                    )
                    builder.bind()
                } finally {
                    try { builder.close() } catch (_: Exception) {}
                }
            } catch (err: Throwable) {
                throw IOException("无法启动设备互联节点：" + (err.message ?: err.javaClass.simpleName), err)
            } finally {
                Arrays.fill(secretBytes, 0.toByte())
            }
            endpoint = bound
            registerNetworkObserver(global)
            acceptJob?.cancel()
            acceptJob = scope.launch { runAcceptLoop(global, bound) }
            scope.launch { PeerDownloads.prune(File(global.cacheDir, "lumalink-blob-parts"), null, 0L, System.currentTimeMillis()) }
            bound
        }
    }

    @Synchronized
    fun registerNetworkObserver(context: Context) {
        if (networkCallback != null) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            var current: Network? = null

            override fun onAvailable(network: Network) = changed(network, true)
            override fun onLost(network: Network) = changed(network, false)

            private fun changed(network: Network, available: Boolean) {
                synchronized(this@LumaLinkNode) {
                    if (networkCallback !== this) return
                    if (available && current == network) return
                    if (!available && current != network) return
                    current = if (available) network else null
                    notifyNetworkChanged()
                    LinkStream.networkChanged(available)
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
            appContext = context.applicationContext
            // Re-sample after registration to cover a loss just before it.
            cb.current = cm.activeNetwork
            LinkStream.networkChanged(cb.current != null)
        } catch (_: RuntimeException) {
            LinkStream.networkChanged(true)
        }
    }

    @JvmStatic
    fun notifyNetworkChanged(): Job? {
        clearRpcConnections()
        val ep = endpoint ?: return null
        if (ep.isClosed()) return null
        return scope.launch {
            try { ep.networkChange() } catch (_: Exception) {}
        }
    }

    @JvmStatic
    @Synchronized
    fun shutdown() {
        acceptJob?.cancel()
        acceptJob = null
        val ep = endpoint
        endpoint = null
        clearRpcConnections()
        val cb = networkCallback
        networkCallback = null
        if (cb != null) {
            try {
                val cm = appContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Exception) {}
        }
        if (ep != null) {
            scope.launch {
                try { ep.shutdown() } catch (_: Exception) {}
                try { ep.close() } catch (_: Exception) {}
            }
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun pairWithUriBlocking(context: Context, rawUri: String, queued: Long): LumaLinkStore.TrustedPeer =
        runBlocking {
            val parsed = LumaLinkProtocol.parsePairingUri(rawUri)
            val pairingEpoch = PeerAccess.epochAt(parsed.nodeId, queued)
            val nowSec = System.currentTimeMillis() / 1000L
            if (parsed.isExpired(nowSec)) {
                throw IOException("配对二维码已过期，请在电脑端重新生成")
            }
            val ep = ensureStarted(context)
            val remoteId = EndpointId.fromString(parsed.nodeId)
            val targetAddr = EndpointAddr(
                remoteId,
                parsed.relayUrl.ifEmpty { null },
                parsed.addrs,
            )
            telemetryByPeer[parsed.nodeId] = PeerTelemetry(TransportKind.CONNECTING, -1L, System.currentTimeMillis())
            val conn = try {
                withTimeout(HANDSHAKE_TIMEOUT_MS) {
                    ep.connect(targetAddr, LumaLinkProtocol.ALPN_PAIR_BYTES)
                }
            } catch (err: Throwable) {
                telemetryByPeer[parsed.nodeId] = PeerTelemetry(
                    TransportKind.OFFLINE, -1L, System.currentTimeMillis(), err.message.orEmpty()
                )
                throw IOException("无法连接到电脑节点，请确认电脑端已开启互联：" + (err.message ?: ""), err)
            }
            try {
                val bi = withTimeout(HANDSHAKE_TIMEOUT_MS) { conn.openBi() }
                try {
                    val (localRelay, localAddrs) = collectReachableAddrs(ep)
                    val req = LumaLinkProtocol.buildPairRequest(
                        parsed.code,
                        LumaLinkStore.deviceName(context),
                        localRelay,
                        localAddrs,
                    )
                    writeJsonFrame(bi, req)
                    bi.send().use { it.finish() }
                    val resp = withTimeout(RPC_TIMEOUT_MS) { readJsonFrame(bi) }
                    if (!resp.optBoolean("ok", false)) {
                        val errObj = resp.optJSONObject("error")
                        val errMsg = errObj?.optString("message").orEmpty().ifBlank { "电脑端拒绝了配对请求" }
                        throw IOException(errMsg)
                    }
                    val confirmedNodeId = resp.optString("nodeId", parsed.nodeId).trim().lowercase()
                    if (confirmedNodeId != parsed.nodeId.lowercase()) throw IOException("配对公钥不一致")
                    val confirmedName = resp.optString("deviceName", parsed.name).trim().ifEmpty { parsed.name }
                    val nowMs = System.currentTimeMillis()
                    val trusted = LumaLinkStore.TrustedPeer(
                        confirmedNodeId,
                        confirmedName,
                        "windows",
                        parsed.relayUrl,
                        parsed.addrs,
                        nowMs,
                        nowMs,
                    )
                    val committed = LumaLinkStore.upsertTrustedPeer(context, trusted, pairingEpoch)
                    recordTelemetry(confirmedNodeId, conn)
                    LumaLinkStore.findPeer(context,confirmedNodeId)?.takeIf { it.epoch == committed }
                        ?: throw IOException("配对已取消")
                } finally {
                    try { bi.close() } catch (_: Exception) {}
                }
            } finally {
                try { conn.close(0L, "pair done".toByteArray(StandardCharsets.UTF_8)) } catch (_: Exception) {}
                try { conn.close() } catch (_: Exception) {}
            }
        }

    private suspend fun getOrConnectRpc(ep: Endpoint, peer: LumaLinkStore.TrustedPeer): Connection =
        getOrConnectRpc(ep, peer) {}

    private suspend fun getOrConnectRpc(
        ep: Endpoint,
        peer: LumaLinkStore.TrustedPeer,
        onCacheHit: () -> Unit,
    ): Connection {
        val key = peer.nodeId
        rpcConnections[key]?.let {
            onCacheHit()
            return it
        }
        val lock = rpcConnectLocks.computeIfAbsent(key) { Mutex() }
        return lock.withLock {
            if (endpoint !== ep || rpcConnectLocks[key] !== lock) throw IOException("RPC network changed")
            // A concurrent caller may have completed the handshake while we waited.
            rpcConnections[key]?.let {
                onCacheHit()
                return@withLock it
            }
            telemetryByPeer[key] = PeerTelemetry(TransportKind.CONNECTING, -1L, System.currentTimeMillis())
            val conn = withTimeout(HANDSHAKE_TIMEOUT_MS) {
                ep.connect(buildEndpointAddr(peer), LumaLinkProtocol.ALPN_RPC_BYTES)
            }
            // Clearing the locks invalidates handshakes started on the previous network.
            synchronized(rpcConnections) {
                if (endpoint === ep && rpcConnectLocks[key] === lock && PeerAccess.valid(key, peer.epoch)) {
                    rpcConnections[key] = conn
                    return@withLock conn
                }
            }
            closeRpcConnection(conn)
            throw IOException("RPC network changed")
        }
    }

    private fun closeRpcConnection(conn: Connection) {
        try { conn.close(0L, ByteArray(0)) } catch (_: Exception) {}
        try { conn.close() } catch (_: Exception) {}
    }

    @JvmStatic fun revokePeer(node: String) {
        val stale = synchronized(rpcConnections) {
            rpcConnectLocks.remove(node)
            rpcConnections.remove(node)
        }
        if (stale != null) scope.launch { closeRpcConnection(stale) }
        telemetryByPeer.remove(node)
    }

    private fun clearRpcConnections() {
        val stale = synchronized(rpcConnections) {
            rpcConnectLocks.clear()
            rpcConnections.values.toList().also { rpcConnections.clear() }
        }
        // Native shutdown must not hold the cache publication lock or block ConnectivityManager.
        if (stale.isNotEmpty()) scope.launch { stale.forEach(::closeRpcConnection) }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun rpcCallBlocking(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        method: String,
        params: JSONObject,
    ): JSONObject = runBlocking {
        rpcCall(context, peer, method, params)
    }

    suspend fun rpcCall(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        method: String,
        params: JSONObject,
    ): JSONObject = coroutineScope {
        val ep = ensureStarted(context)
        PeerAccess.require(peer.nodeId, peer.epoch)
        val reqId = "m-" + System.currentTimeMillis()
        val req = LumaLinkProtocol.buildRpcRequest(reqId, method, params)

        suspend fun exchange(conn: Connection): JSONObject {
            val response = try {
                val bi = withTimeout(HANDSHAKE_TIMEOUT_MS) { conn.openBi() }
                try {
                    withTimeout(RPC_TIMEOUT_MS) {
                        PeerAccess.require(peer.nodeId, peer.epoch)
                        writeJsonFrame(bi, req)
                        bi.send().use { it.finish() }
                        readJsonFrame(bi)
                    }
                } finally {
                    try { bi.close() } catch (_: Exception) {}
                }
            } catch (err: Exception) {
                currentCoroutineContext().ensureActive()
                if (rpcConnections.remove(peer.nodeId, conn)) closeRpcConnection(conn)
                throw err
            }
            recordTelemetry(peer.nodeId, conn)
            return response
        }

        val response = try {
            var reused = false
            val conn = getOrConnectRpc(ep, peer) { reused = true }
            try {
                exchange(conn)
            } catch (err: Exception) {
                if (!reused || !LumaLinkProtocol.mayRetryCachedRpc(method, params)) throw err
                currentCoroutineContext().ensureActive()
                exchange(getOrConnectRpc(ep, peer))
            }
        } catch (err: Exception) {
            currentCoroutineContext().ensureActive()
            val label = method.takeIf { it in loggableRpcMethods } ?: "unknown"
            Log.w(TAG, "RPC connect failed method=$label: ${err.javaClass.simpleName}")
            telemetryByPeer[peer.nodeId] = PeerTelemetry(
                TransportKind.OFFLINE, -1L, System.currentTimeMillis(), err.javaClass.simpleName
            )
            throw IOException("电脑当前离线或暂不可达", err)
        }
        PeerAccess.require(peer.nodeId, peer.epoch)
        LumaLinkStore.touchLastSeen(context, peer.nodeId, peer.epoch)
        PeerAccess.require(peer.nodeId, peer.epoch)
        response
    }

    @JvmStatic
    @Throws(IOException::class)
    fun openProxyStreamBlocking(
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
                telemetryByPeer[peer.nodeId] = PeerTelemetry(
                    TransportKind.OFFLINE, -1L, System.currentTimeMillis(), err.javaClass.simpleName
                )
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

    fun interface BlobProgressListener {
        fun onProgress(downloadedBytes: Long, totalBytes: Long)
    }

    /**
     * Pulls a file over {@code /lumapocket/blob/1} with automatic {@code .part} resume,
     * mandatory full-file SHA-256 verification, and atomic publication into Downloads.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun pullBlobToDownloadsBlocking(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        ticketId: String,
        fallbackFileName: String,
        expectedSha256: String,
        fallbackMime: String,
        sourceLabel: String,
        progress: BlobProgressListener?,
    ): JSONObject = runBlocking {
        pullBlobToDownloads(context, peer, ticketId, fallbackFileName, expectedSha256, fallbackMime, sourceLabel, progress)
    }

    suspend fun pullBlobToDownloads(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        ticketId: String,
        fallbackFileName: String,
        expectedSha256: String,
        fallbackMime: String,
        sourceLabel: String,
        progress: BlobProgressListener?,
        owner: EnvironmentSpec.Identity = PluginRouteClient.peerFileOwner(context),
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
            telemetryByPeer[peer.nodeId] = PeerTelemetry(
                TransportKind.OFFLINE, -1L, System.currentTimeMillis(), err.message.orEmpty()
            )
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

    fun buildEndpointAddr(peer: LumaLinkStore.TrustedPeer): EndpointAddr {
        val id = EndpointId.fromString(peer.nodeId)
        return EndpointAddr(id, peer.relayUrl.ifEmpty { null }, peer.directAddrs)
    }

    private fun recordTelemetry(nodeId: String, conn: Connection) {
        try {
            val paths = conn.paths()
            val selected = paths.firstOrNull { it.isSelected } ?: paths.firstOrNull()
            val kind = when {
                selected == null -> TransportKind.RELAY
                selected.isIp -> TransportKind.DIRECT
                selected.isRelay -> TransportKind.RELAY
                else -> TransportKind.DIRECT
            }
            val rtt = selected?.rttMs?.toLong() ?: -1L
            val label = when {
                selected == null -> "路径未知"
                selected.isIp -> LumaLinkProtocol.directPath(selected.remoteAddr)
                selected.isRelay -> "N0 中继"
                else -> "直连"
            }
            telemetryByPeer[nodeId] = PeerTelemetry(kind, rtt, System.currentTimeMillis(), pathLabel = label)
        } catch (_: Exception) {
            telemetryByPeer[nodeId] = PeerTelemetry(TransportKind.DIRECT, -1L, System.currentTimeMillis())
        }
    }

    private suspend fun runAcceptLoop(context: Context, ep: Endpoint) {
        try {
            val hostNodeId = ep.id().toString()
            while (!ep.isClosed()) {
                val incoming = ep.acceptNext() ?: break
                val queued = PeerAccess.checkpoint()
                scope.launch {
                    try {
                        val conn = incoming.accept().connect()
                        handleIncomingConnection(context, hostNodeId, conn, queued)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (err: Exception) {
                        Log.w(TAG, "Incoming connection failed: ${err.javaClass.simpleName}")
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            Log.w(TAG, "Accept failed: ${err.javaClass.simpleName}")
        } finally {
            Log.i(TAG, "Accept loop exited")
        }
    }

    private suspend fun handleIncomingConnection(context: Context, hostNodeId: String, conn: Connection, queued: Long) {
        val remoteId = try {
            conn.remoteId().toString().lowercase()
        } catch (err: Exception) {
            Log.w(TAG, "Peer lookup failed: ${err.javaClass.simpleName}")
            conn.close()
            return
        }
        val alpn = try { conn.alpn() } catch (_: Exception) { ByteArray(0) }
        val alpnName = when {
            alpn.contentEquals(LumaLinkProtocol.ALPN_PAIR_BYTES) -> LumaLinkProtocol.ALPN_PAIR
            alpn.contentEquals(LumaLinkProtocol.ALPN_RPC_BYTES) -> LumaLinkProtocol.ALPN_RPC
            alpn.contentEquals(LumaLinkProtocol.ALPN_EVENTS_BYTES) -> LumaLinkProtocol.ALPN_EVENTS
            alpn.contentEquals(LumaLinkProtocol.ALPN_BLOB_BYTES) -> LumaLinkProtocol.ALPN_BLOB
            alpn.contentEquals(LumaLinkProtocol.ALPN_PROXY_BYTES) -> LumaLinkProtocol.ALPN_PROXY
            else -> "unknown"
        }
        val epoch = try { PeerAccess.epochAt(remoteId, queued) }
        catch (_: IOException) { closeRpcConnection(conn); return }
        val trusted = LumaLinkStore.isTrusted(context, remoteId) && PeerAccess.valid(remoteId,epoch)
        Log.i(TAG, "Incoming alpn=$alpnName trusted=$trusted")

        // Fail-closed security gate: untrusted peers NEVER access /lumapocket/rpc/1 or /lumapocket/proxy/1.
        if (alpnName != LumaLinkProtocol.ALPN_PAIR && !trusted) {
            try {
                conn.close(LumaLinkProtocol.CLOSE_CODE_UNTRUSTED, "untrusted peer".toByteArray(StandardCharsets.UTF_8))
            } catch (_: Exception) {}
            try { conn.close() } catch (_: Exception) {}
            return
        }

        val serving = currentCoroutineContext()[Job]
        val lease = try { PeerAccess.watch(remoteId,epoch) {
            serving?.cancel()
            scope.launch { closeRpcConnection(conn) }
        } }
        catch (_: IOException) { closeRpcConnection(conn); return }
        try {
        if (alpnName == LumaLinkProtocol.ALPN_RPC) {
            recordTelemetry(remoteId, conn)
            LumaLinkStore.touchLastSeen(context, remoteId, epoch)
            handleRpcServerConnection(context, hostNodeId, remoteId, conn, epoch)
        } else if (alpnName == LumaLinkProtocol.ALPN_EVENTS) {
            LinkStream.serve(remoteId, epoch, conn)
        } else if (alpnName == LumaLinkProtocol.ALPN_PROXY) {
            // The phone is not a proxy server. Answer a paired readiness probe without opening a socket.
            try {
                val bi = withTimeout(8_000L) { conn.acceptBi() }
                try {
                    val request = withTimeout(5_000L) { readJsonFrame(bi) }
                    if (!LumaLinkProtocol.isChannelProbe(request) ||
                        !LumaLinkStore.isTrusted(context, remoteId)) return
                    writeJsonFrame(bi, LumaLinkProtocol.channelProbe(alpnName))
                    bi.send().use { it.finish() }
                } finally { try { bi.close() } catch (_: Exception) {} }
            } finally { try { conn.close() } catch (_: Exception) {} }
        } else if (alpnName == LumaLinkProtocol.ALPN_BLOB) {
            recordTelemetry(remoteId, conn)
            LumaLinkStore.touchLastSeen(context, remoteId, epoch)
            handleBlobServerConnection(context, remoteId, conn, epoch)
        } else {
            try {
                conn.close(LumaLinkProtocol.CLOSE_CODE_UNSUPPORTED_ALPN, "unsupported alpn".toByteArray(StandardCharsets.UTF_8))
            } catch (_: Exception) {}
            try { conn.close() } catch (_: Exception) {}
        }
        } finally { lease.close() }
    }

    private suspend fun handleBlobServerConnection(context: Context, remoteId: String, conn: Connection, epoch: Long) {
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

    private suspend fun handleRpcServerConnection(
        context: Context,
        hostNodeId: String,
        remoteId: String,
        conn: Connection, epoch: Long,
    ) {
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
                            val req = readJsonFrame(bi)
                            PeerAccess.require(remoteId,epoch)
                            val resp = dispatchServerRpc(context, hostNodeId, remoteId, epoch, req)
                            PeerAccess.require(remoteId,epoch)
                            val method = req.optString("method", "").takeIf { it in loggableRpcMethods } ?: "unknown"
                            Log.i(TAG, "RPC method=$method ok=${resp.optBoolean("ok")}")
                            writeJsonFrame(bi, resp)
                            bi.send().use { it.finish() }
                        } catch (err: Exception) {
                            Log.w(TAG, "RPC failed: ${err.javaClass.simpleName}")
                            try {
                                val errResp = LumaLinkProtocol.buildRpcErr("", "invalid_frame", err.message ?: "error")
                                writeJsonFrame(bi, errResp)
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

    private fun dispatchServerRpc(
        context: Context,
        hostNodeId: String,
        remoteId: String,
        epoch: Long,
        req: JSONObject,
    ): JSONObject {
        val id = req.optString("id", "")
        val method = req.optString("method", "")
        val params = req.optJSONObject("params") ?: JSONObject()
        val catalog = SyncedEnvironmentCatalog.get(context)

        return try {
            when (method) {
                LumaLinkProtocol.METHOD_DEVICE_INFO -> {
                    val info = LumaLinkProtocol.buildDeviceInfoResult(
                        hostNodeId,
                        LumaLinkStore.deviceName(context),
                        AppVersion.name(context),
                    )
                    LumaLinkProtocol.buildRpcOk(id, info)
                }
                LumaLinkProtocol.METHOD_ENV_LIST -> {
                    val arr = JSONArray()
                    for (rec in catalog.list()) {
                        arr.put(
                            J.obj(
                                "syncUuid", rec.syncUuid,
                                "name", rec.name,
                                "group", rec.groupName,
                                "revision", rec.revision,
                                "running", SyncedBrowserActivity.isRunning(rec.syncUuid),
                                "color", rec.color,
                                "updatedAtMs", rec.updatedAtMs,
                                "geoHint", J.obj(
                                    "countryCode", rec.countryCode,
                                    "city", rec.city,
                                    "lastExitIp", rec.exitIp,
                                ),
                            )
                        )
                    }
                    LumaLinkProtocol.buildRpcOk(id, J.obj("environments", arr))
                }
                LumaLinkProtocol.METHOD_ENV_PULL -> {
                    val syncUuid = params.optString("syncUuid", "").trim()
                    val payload = catalog.loadPayload(syncUuid)
                        ?: return LumaLinkProtocol.buildRpcErr(id, "not_found", "Unknown syncUuid")
                    LumaLinkProtocol.buildRpcOk(id, J.obj("payload", payload))
                }
                LumaLinkProtocol.METHOD_ENV_PUSH -> {
                    PeerAccess.require(remoteId, epoch)
                    val payload = params.optJSONObject("payload") ?: params
                    val saved = catalog.receivePush(payload, remoteId, epoch)
                        ?: return LumaLinkProtocol.buildRpcErr(id, "conflict", "环境状态已更新")
                    LumaLinkManager.notifyListeners()
                    LumaLinkProtocol.buildRpcOk(
                        id,
                        J.obj(
                            "syncUuid", saved.syncUuid,
                            "revision", saved.revision,
                            "merged", true,
                        ),
                    )
                }
                LumaLinkProtocol.METHOD_ENV_HANDOFF_ACQUIRE -> {
                    val syncUuid = params.optString("syncUuid", "").trim()
                    val payload = SyncedBrowserActivity.releaseForPcHandoffBlocking(syncUuid, remoteId, epoch)?.let { JSONObject(it) }
                        ?: catalog.loadPayload(syncUuid)
                        ?: return LumaLinkProtocol.buildRpcErr(id, "not_found", "Unknown syncUuid")
                    LumaLinkManager.notifyListeners()
                    LumaLinkProtocol.buildRpcOk(id, J.obj("released", true, "payload", payload))
                }
                LumaLinkProtocol.METHOD_VAULT_SYNC -> {
                    val incoming = SyncedVaultStore.fromJsonArray(LumaLinkProtocol.extractVaultItems(params))
                    val res = SyncedVaultStore.mergeFromRemote(context, incoming)
                    LumaLinkManager.notifyListeners()
                    LumaLinkProtocol.buildRpcOk(
                        id,
                        J.obj(
                            "items", SyncedVaultStore.toJsonArray(res.merged),
                            "added", res.addedCount,
                            "updated", res.updatedCount,
                            "conflicts", res.conflictCopyCount,
                            "deleted", res.deletedCount,
                        ),
                    )
                }
                LumaLinkProtocol.METHOD_FILE_OFFER -> {
                    val offer = LumaLinkProtocol.FileOffer.fromJson(params)
                    val peer = LumaLinkStore.findPeer(context, remoteId)?.takeIf { it.epoch == epoch }
                        ?: return LumaLinkProtocol.buildRpcErr(id, "untrusted_peer", "Unknown trusted peer")
                    val envLabel = if (LumaLinkProtocol.SCOPE_WORKBENCH.equals(offer.targetScope, ignoreCase = true)) {
                        "来自电脑 · 工作台"
                    } else {
                        val rec = catalog.find(offer.targetScope)
                        if (rec != null && rec.name.isNotBlank()) "来自电脑 · ${rec.name}" else "来自电脑 · 跨端快传"
                    }
                    scope.launch {
                        try {
                            pullBlobToDownloads(
                                context,
                                peer,
                                offer.ticketId,
                                offer.fileName,
                                offer.sha256,
                                offer.mime,
                                envLabel,
                                null,
                            )
                            LumaLinkManager.notifyListeners()
                        } catch (_: Exception) {}
                    }
                    LumaLinkProtocol.buildRpcOk(
                        id,
                        J.obj(
                            "accepted", true,
                            "autoPullStarted", true,
                            "savedName", offer.fileName,
                        ),
                    )
                }
                LumaLinkProtocol.METHOD_WORKBENCH_SYNC -> {
                    val incMemos = LumaLinkProtocol.parseSyncMemos(params.optJSONArray("memos"))
                    val incBookmarks = LumaLinkProtocol.parseSyncCloudBookmarks(params.optJSONArray("cloudBookmarks"))
                    val incTools = LumaLinkProtocol.parseSyncWebTools(params.optJSONArray("webTools"))
                    val merged = SyncedWorkbenchStore.mergeFromRemote(context, incMemos, incBookmarks, incTools)
                    LumaLinkProtocol.buildRpcOk(id, merged.toResponseJson(System.currentTimeMillis()))
                }
                LumaLinkProtocol.METHOD_INBOX_SEND -> {
                    val item = LumaLinkProtocol.InboxItem.fromJson(params)
                    // Strict anti-collision invariant: NEVER writes Android system clipboard for scoped env items!
                    SyncedWorkbenchStore.deliverIncomingInbox(item)
                    LinkStream.emit("inbox", "inbox_received", remoteId)
                    LumaLinkProtocol.buildRpcOk(
                        id,
                        J.obj("delivered", true, "scope", item.scope),
                    )
                }
                LumaLinkProtocol.METHOD_TABS_LIST -> {
                    LumaLinkProtocol.buildRpcOk(
                        id,
                        J.obj("tabs", SyncedWorkbenchStore.listAllSyncedTabsJson(context)),
                    )
                }
                LumaLinkProtocol.METHOD_DOWNLOAD_STATUS -> {
                    val arr = JSONArray()
                    for (t in SyncedWorkbenchStore.cachedRemoteTasks()) arr.put(t.toJson())
                    LumaLinkProtocol.buildRpcOk(id, J.obj("tasks", arr))
                }
                else -> LumaLinkProtocol.buildRpcErr(id, "method_not_found", "Unsupported RPC method")
            }
        } catch (err: Exception) {
            LumaLinkProtocol.buildRpcErr(id, "internal_error", err.message ?: "error")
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
