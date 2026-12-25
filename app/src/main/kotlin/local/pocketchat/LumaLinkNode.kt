package local.pocketchat

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import computer.iroh.BiStream
import computer.iroh.Connection
import computer.iroh.Endpoint
import computer.iroh.EndpointAddr
import computer.iroh.EndpointBuilder
import computer.iroh.EndpointId
import computer.iroh.IrohAndroid
import computer.iroh.RelayMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Arrays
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
    )

    class ProxyStreamHandle internal constructor(
        private val connection: Connection,
        private val biStream: BiStream,
    ) : AutoCloseable {
        private val closed = AtomicBoolean(false)

        @Throws(IOException::class)
        fun writeAllBlocking(data: ByteArray) {
            if (closed.get()) throw IOException("Proxy stream closed")
            try {
                runBlocking(Dispatchers.IO) {
                    biStream.send().writeAll(data)
                }
            } catch (e: Exception) {
                throw IOException("Proxy stream write failed", e)
            }
        }

        @Throws(IOException::class)
        fun readBlocking(maxLen: Int): ByteArray? {
            if (closed.get()) return null
            return try {
                runBlocking(Dispatchers.IO) {
                    biStream.recv().read(maxLen.coerceIn(1, 65536).toUInt())
                }
            } catch (e: Exception) {
                if (closed.get()) null else throw IOException("Proxy stream read failed", e)
            }
        }

        fun finishSendBlocking() {
            if (closed.get()) return
            try {
                runBlocking(Dispatchers.IO) {
                    biStream.send().finish()
                }
            } catch (_: Exception) {}
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            try {
                runBlocking(Dispatchers.IO) {
                    try { biStream.send().finish() } catch (_: Exception) {}
                }
            } catch (_: Exception) {}
            try { biStream.close() } catch (_: Exception) {}
            try { connection.close(0L, ByteArray(0)) } catch (_: Exception) {}
            try { connection.close() } catch (_: Exception) {}
        }
    }

    private const val HANDSHAKE_TIMEOUT_MS = 18_000L
    private const val RPC_TIMEOUT_MS = 25_000L
    private const val PROXY_OPEN_TIMEOUT_MS = 15_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startMutex = Mutex()
    private val contextInstalled = AtomicBoolean(false)
    private val telemetryByPeer = ConcurrentHashMap<String, PeerTelemetry>()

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
    fun ensureStartedBlocking(context: Context): String = runBlocking(Dispatchers.IO) {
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
            bound
        }
    }

    private fun registerNetworkObserver(context: Context) {
        if (networkCallback != null) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { notifyNetworkChanged() }
            override fun onLost(network: Network) { notifyNetworkChanged() }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: RuntimeException) {}
    }

    @JvmStatic
    fun notifyNetworkChanged() {
        val ep = endpoint ?: return
        if (ep.isClosed()) return
        scope.launch {
            try { ep.networkChange() } catch (_: Exception) {}
        }
    }

    @JvmStatic
    fun shutdown() {
        acceptJob?.cancel()
        acceptJob = null
        val ep = endpoint
        endpoint = null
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
    fun pairWithUriBlocking(context: Context, rawUri: String): LumaLinkStore.TrustedPeer =
        runBlocking(Dispatchers.IO) {
            val parsed = LumaLinkProtocol.parsePairingUri(rawUri)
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
                    bi.send().finish()
                    val resp = withTimeout(RPC_TIMEOUT_MS) { readJsonFrame(bi) }
                    if (!resp.optBoolean("ok", false)) {
                        val errObj = resp.optJSONObject("error")
                        val errMsg = errObj?.optString("message").orEmpty().ifBlank { "电脑端拒绝了配对请求" }
                        throw IOException(errMsg)
                    }
                    val confirmedNodeId = resp.optString("nodeId", parsed.nodeId).trim().lowercase()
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
                    LumaLinkStore.upsertTrustedPeer(context, trusted)
                    recordTelemetry(confirmedNodeId, conn)
                    trusted
                } finally {
                    try { bi.close() } catch (_: Exception) {}
                }
            } finally {
                try { conn.close(0L, "pair done".toByteArray(StandardCharsets.UTF_8)) } catch (_: Exception) {}
                try { conn.close() } catch (_: Exception) {}
            }
        }

    @JvmStatic
    @Throws(IOException::class)
    fun rpcCallBlocking(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        method: String,
        params: JSONObject,
    ): JSONObject = runBlocking(Dispatchers.IO) {
        val ep = ensureStarted(context)
        val peerAddr = buildEndpointAddr(peer)
        telemetryByPeer[peer.nodeId] = PeerTelemetry(TransportKind.CONNECTING, -1L, System.currentTimeMillis())
        val conn = try {
            withTimeout(HANDSHAKE_TIMEOUT_MS) {
                ep.connect(peerAddr, LumaLinkProtocol.ALPN_RPC_BYTES)
            }
        } catch (err: Throwable) {
            telemetryByPeer[peer.nodeId] = PeerTelemetry(
                TransportKind.OFFLINE, -1L, System.currentTimeMillis(), err.message.orEmpty()
            )
            throw IOException("电脑当前离线或暂不可达", err)
        }
        try {
            recordTelemetry(peer.nodeId, conn)
            LumaLinkStore.touchLastSeen(context, peer.nodeId)
            val bi = withTimeout(HANDSHAKE_TIMEOUT_MS) { conn.openBi() }
            try {
                val reqId = "m-" + System.currentTimeMillis()
                val req = LumaLinkProtocol.buildRpcRequest(reqId, method, params)
                writeJsonFrame(bi, req)
                bi.send().finish()
                withTimeout(RPC_TIMEOUT_MS) { readJsonFrame(bi) }
            } finally {
                try { bi.close() } catch (_: Exception) {}
            }
        } finally {
            try { conn.close(0L, "rpc done".toByteArray(StandardCharsets.UTF_8)) } catch (_: Exception) {}
            try { conn.close() } catch (_: Exception) {}
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun openProxyStreamBlocking(
        context: Context,
        peer: LumaLinkStore.TrustedPeer,
        syncUuid: String,
        targetHost: String,
        targetPort: Int,
    ): ProxyStreamHandle = runBlocking(Dispatchers.IO) {
        val ep = ensureStarted(context)
        val peerAddr = buildEndpointAddr(peer)
        val conn = try {
            withTimeout(PROXY_OPEN_TIMEOUT_MS) {
                ep.connect(peerAddr, LumaLinkProtocol.ALPN_PROXY_BYTES)
            }
        } catch (err: Throwable) {
            telemetryByPeer[peer.nodeId] = PeerTelemetry(
                TransportKind.OFFLINE, -1L, System.currentTimeMillis(), err.message.orEmpty()
            )
            throw IOException("电脑代理隧道连接失败", err)
        }
        var ok = false
        var bi: BiStream? = null
        try {
            recordTelemetry(peer.nodeId, conn)
            bi = withTimeout(PROXY_OPEN_TIMEOUT_MS) { conn.openBi() }
            val openReq = LumaLinkProtocol.buildProxyOpenRequest(syncUuid, targetHost, targetPort)
            writeJsonFrame(bi, openReq)
            val resp = withTimeout(PROXY_OPEN_TIMEOUT_MS) { readJsonFrame(bi) }
            if (!resp.optBoolean("ok", false)) {
                val errObj = resp.optJSONObject("error")
                val msg = errObj?.optString("message").orEmpty()
                    .ifBlank { resp.optString("message", "电脑端拒绝了代理隧道请求") }
                throw IOException(msg)
            }
            ok = true
            ProxyStreamHandle(conn, bi)
        } finally {
            if (!ok) {
                try { bi?.close() } catch (_: Exception) {}
                try { conn.close(0L, "proxy err".toByteArray(StandardCharsets.UTF_8)) } catch (_: Exception) {}
                try { conn.close() } catch (_: Exception) {}
            }
        }
    }

    private fun buildEndpointAddr(peer: LumaLinkStore.TrustedPeer): EndpointAddr {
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
            telemetryByPeer[nodeId] = PeerTelemetry(kind, rtt, System.currentTimeMillis())
        } catch (_: Exception) {
            telemetryByPeer[nodeId] = PeerTelemetry(TransportKind.DIRECT, -1L, System.currentTimeMillis())
        }
    }

    private suspend fun runAcceptLoop(context: Context, ep: Endpoint) {
        val hostNodeId = ep.id().toString()
        while (!ep.isClosed()) {
            val incoming = try {
                ep.acceptNext()
            } catch (_: Exception) {
                break
            } ?: break
            scope.launch {
                try {
                    val accepting = incoming.accept()
                    val conn = accepting.connect()
                    handleIncomingConnection(context, hostNodeId, conn)
                } catch (_: Exception) {}
            }
        }
    }

    private suspend fun handleIncomingConnection(context: Context, hostNodeId: String, conn: Connection) {
        val remoteId = try {
            conn.remoteId().toString().lowercase()
        } catch (_: Exception) {
            conn.close()
            return
        }
        val alpn = try { conn.alpn() } catch (_: Exception) { ByteArray(0) }

        // Fail-closed security gate: untrusted peers NEVER access /lumapocket/rpc/1 or /lumapocket/proxy/1.
        if (!alpn.contentEquals(LumaLinkProtocol.ALPN_PAIR_BYTES) && !LumaLinkStore.isTrusted(context, remoteId)) {
            try {
                conn.close(LumaLinkProtocol.CLOSE_CODE_UNTRUSTED, "untrusted peer".toByteArray(StandardCharsets.UTF_8))
            } catch (_: Exception) {}
            try { conn.close() } catch (_: Exception) {}
            return
        }

        if (alpn.contentEquals(LumaLinkProtocol.ALPN_RPC_BYTES)) {
            recordTelemetry(remoteId, conn)
            LumaLinkStore.touchLastSeen(context, remoteId)
            handleRpcServerConnection(context, hostNodeId, remoteId, conn)
        } else {
            try {
                conn.close(LumaLinkProtocol.CLOSE_CODE_UNSUPPORTED_ALPN, "unsupported alpn".toByteArray(StandardCharsets.UTF_8))
            } catch (_: Exception) {}
            try { conn.close() } catch (_: Exception) {}
        }
    }

    private suspend fun handleRpcServerConnection(
        context: Context,
        hostNodeId: String,
        remoteId: String,
        conn: Connection,
    ) {
        try {
            while (true) {
                val bi = try {
                    conn.acceptBi()
                } catch (_: Exception) {
                    break
                }
                scope.launch {
                    try {
                        val req = readJsonFrame(bi)
                        val resp = dispatchServerRpc(context, hostNodeId, remoteId, req)
                        writeJsonFrame(bi, resp)
                        bi.send().finish()
                    } catch (err: Exception) {
                        try {
                            val errResp = LumaLinkProtocol.buildRpcErr("", "invalid_frame", err.message ?: "error")
                            writeJsonFrame(bi, errResp)
                            bi.send().finish()
                        } catch (_: Exception) {}
                    } finally {
                        try { bi.close() } catch (_: Exception) {}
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
                    val payload = params.optJSONObject("payload") ?: params
                    val saved = catalog.upsertPayload(payload, remoteId, false)
                    LumaLinkManager.notifyListeners()
                    LumaLinkProtocol.buildRpcOk(
                        id,
                        J.obj(
                            "syncUuid", saved?.syncUuid.orEmpty(),
                            "revision", saved?.revision ?: 0L,
                            "merged", true,
                        ),
                    )
                }
                LumaLinkProtocol.METHOD_ENV_HANDOFF_ACQUIRE -> {
                    val syncUuid = params.optString("syncUuid", "").trim()
                    SyncedBrowserActivity.releaseForPcHandoffBlocking(syncUuid)
                    val payload = catalog.loadPayload(syncUuid)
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
                else -> LumaLinkProtocol.buildRpcErr(id, "method_not_found", "Unsupported RPC method")
            }
        } catch (err: Exception) {
            LumaLinkProtocol.buildRpcErr(id, "internal_error", err.message ?: "error")
        }
    }

    private suspend fun writeJsonFrame(bi: BiStream, json: JSONObject) {
        val framed = LumaLinkProtocol.encodeJsonFrame(json)
        bi.send().writeAll(framed)
    }

    private suspend fun readJsonFrame(bi: BiStream): JSONObject {
        val hdr = bi.recv().readExact(4u)
        val len = LumaLinkProtocol.decodeFrameLengthHeader(hdr)
        val body = bi.recv().readExact(len.toUInt())
        return JSONObject(String(body, StandardCharsets.UTF_8))
    }
}
