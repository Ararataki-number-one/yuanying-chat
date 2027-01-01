package local.pocketchat

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointBuilder
import computer.iroh.EndpointId
import computer.iroh.IrohAndroid
import computer.iroh.RelayMode
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Arrays
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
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
import local.pocketchat.LinkTransport.HANDSHAKE_TIMEOUT_MS
import local.pocketchat.LinkTransport.RPC_TIMEOUT_MS
import local.pocketchat.LinkTransport.TAG
import local.pocketchat.LinkTransport.closeRpcConnection
import local.pocketchat.LinkTransport.collectReachableAddrs
import org.json.JSONObject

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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val blobs = LinkBlobTransport(scope)
    private val rpcServer = LinkRpcServer(scope)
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
            val label = rpcServer.logLabel(method)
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
    ): ProxyStreamHandle = LinkTransport.openProxyStream(context, peer, syncUuid, targetHost, targetPort, session)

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
    ): JSONObject = blobs.pull(
        context, peer, ticketId, fallbackFileName, expectedSha256, fallbackMime, sourceLabel, progress, owner,
    )

    fun buildEndpointAddr(peer: LumaLinkStore.TrustedPeer): EndpointAddr = LinkTransport.buildEndpointAddr(peer)

    internal fun recordOffline(nodeId: String, error: String) {
        telemetryByPeer[nodeId] = PeerTelemetry(TransportKind.OFFLINE, -1L, System.currentTimeMillis(), error)
    }

    internal fun recordTelemetry(nodeId: String, conn: Connection) {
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
                rpcServer.serve(context, hostNodeId, remoteId, conn, epoch)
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
                blobs.serve(context, remoteId, conn, epoch)
            } else {
                try {
                    conn.close(LumaLinkProtocol.CLOSE_CODE_UNSUPPORTED_ALPN, "unsupported alpn".toByteArray(StandardCharsets.UTF_8))
                } catch (_: Exception) {}
                try { conn.close() } catch (_: Exception) {}
            }
        } finally { lease.close() }
    }

    suspend fun writeJsonFrame(bi: BiStream, json: JSONObject) = LinkTransport.writeJsonFrame(bi, json)

    suspend fun readJsonFrame(bi: BiStream): JSONObject = LinkTransport.readJsonFrame(bi)
}
