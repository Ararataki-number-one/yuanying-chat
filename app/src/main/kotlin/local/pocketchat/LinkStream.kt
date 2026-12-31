package local.pocketchat

import android.content.Context
import androidx.core.content.edit
import android.util.Log
import computer.iroh.Connection
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import local.pocketchat.LumaLinkNode.readJsonFrame
import local.pocketchat.LumaLinkNode.writeJsonFrame

/** A separate ALPN on the existing endpoint. No account, URL or cookie data in notifications. */
internal object LinkStream {
    private const val TAG = "LumaLinkNode"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // A generation preserves fast loss/recovery transitions even if StateFlow conflates them.
    private val network = MutableStateFlow<Long?>(0L)
    private var generation = 0L

    @Synchronized fun networkChanged(available: Boolean) {
        network.value = if (available) ++generation else null
        if (!available) {
            servers.values.forEach { it.cancel() }
            if (connected.isNotEmpty()) {
                connected.clear()
                LumaLinkManager.notifyListeners()
            }
        }
    }

    private val clients = ConcurrentHashMap<String, Job>()
    private val servers = ConcurrentHashMap<String, Job>()
    private val connected = ConcurrentHashMap<String, Long>()
    private val generations = java.util.concurrent.atomic.AtomicLong()
    private val quotaRequests = ConcurrentHashMap<String, LinkOperations.PendingQuotaRefresh>()
    private val autoFailed = ConcurrentHashMap.newKeySet<String>()
    @JvmStatic fun autoPullFailed(node: String) = autoFailed.contains(node)
    private val quota = ConcurrentHashMap<String, LinkEvents.Quota>()
    private val fetching = ConcurrentHashMap.newKeySet<String>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val journal = ArrayDeque<Pair<String, JSONObject>>()
    private val outgoing = mutableMapOf<String, Channel<JSONObject>>()
    @Volatile private var active = false

    private val acknowledgements = MutableStateFlow(0L)
    suspend fun awaitConnected(node: String) { acknowledgements.first { connected(node) } }
    @JvmStatic fun connected(node: String) = connected.containsKey(node)
    @JvmStatic fun quota(node: String) = quota[node]

    private val intentVersion = java.util.concurrent.atomic.AtomicLong()
    @JvmStatic fun reconcile(context: Context, enabled: Boolean, peers: List<LumaLinkStore.TrustedPeer>) {
        val version = intentVersion.incrementAndGet()
        val app = context.applicationContext
        applyPeers(version, app, enabled, if (enabled) peers else emptyList())
    }

    @Synchronized private fun applyPeers(version: Long, app: Context, enabled: Boolean, peers: List<LumaLinkStore.TrustedPeer>) {
        if (version != intentVersion.get()) return
        active = enabled
        val ids = peers.map { it.nodeId }.toSet()
        clients.keys.filterNot(ids::contains).forEach { clients.remove(it)?.cancel() }
        servers.keys.filterNot(ids::contains).forEach { servers.remove(it)?.cancel() }
        for (peer in peers) {
            if (!PeerAccess.valid(peer.nodeId, peer.epoch)) continue
            if (clients[peer.nodeId]?.isActive == true) continue
            clients[peer.nodeId] = scope.launch {
                LumaLinkNode.registerNetworkObserver(app)
                network.collectLatest { epoch ->
                    if (epoch != null) subscribe(app, peer, epoch)
                }
            }
        }
    }

    suspend fun reconnect(app: Context, node: String) {
        val context = app.applicationContext
        resetSubscription(scope, {
            clients.remove(node)?.cancelAndJoin()
            withTimeoutOrNull(5_000L) { LumaLinkNode.notifyNetworkChanged()?.join() }
        }) {
            val version = intentVersion.get()
            if (active) applyPeers(version, context, true, LumaLinkStore.listTrustedPeers(context))
        }
    }

    @JvmStatic @Synchronized fun forget(node: String) {
        quotaRequests.remove(node)
        clients.remove(node)?.cancel()
        servers.remove(node)?.cancel()
        connected.remove(node)
        quota.remove(node)
        autoFailed.remove(node)
        synchronized(journal) { journal.removeAll { it.first == node } }
    }

    @JvmStatic fun emit(topic: String, kind: String, target: String) {
        val event = LinkEvents.event(topic, kind, JSONObject())
        synchronized(journal) {
            journal.addLast(target to event)
            if (journal.size > 128) journal.removeFirst()
            outgoing.forEach { (node, channel) ->
                if (target.isEmpty() || target == node) channel.trySend(event)
            }
        }
    }

    suspend fun serve(node: String, epoch: Long, conn: Connection) {
        val job = currentCoroutineContext().job
        val queue = Channel<JSONObject>(128)
        var probeAnswered = false
        try {
            if (!active || !PeerAccess.valid(node, epoch)) return
            val stream = withTimeout(12_000) { conn.acceptBi() }
            try {
                val hello = withTimeout(12_000) { readJsonFrame(stream) }
                // Diagnostics must not replace a live subscriber or consume its cursor.
                if (LumaLinkProtocol.isChannelProbe(hello)) {
                    if (!active || !PeerAccess.valid(node, epoch)) return
                    writeJsonFrame(stream, LumaLinkProtocol.channelProbe(LumaLinkProtocol.ALPN_EVENTS))
                    stream.send().use { it.finish() }
                    probeAnswered = true
                    return
                }
                if (hello.optString("type") != "hello") return
                val topics = hello.optJSONArray("topics") ?: return
                if (topics.length() !in 1..6) return
                val wanted = (0 until topics.length()).map { topics.optString(it) }.toSet()
                if (!LinkEvents.TOPICS.containsAll(wanted)) return
                val since = hello.optLong("sinceMs", 0)
                val now = System.currentTimeMillis()
                synchronized(journal) {
                    if (network.value == null || !active || !PeerAccess.valid(node, epoch)) return
                    servers.put(node, job)?.cancel()
                    outgoing[node] = queue
                    if (since > 0) for ((target, event) in journal) {
                        if ((target.isEmpty() || target == node) && event.optLong("tsMs") > since) queue.trySend(event)
                    }
                }
                writeJsonFrame(stream, J.obj("ok", true, "serverNowMs", now, "heartbeatSec", 25))
                Log.i(TAG, "events server subscribed")
                var nextPing = android.os.SystemClock.elapsedRealtime() + 25_000
                while (active && currentCoroutineContext().isActive) {
                    val timeout = nextPing - android.os.SystemClock.elapsedRealtime()
                    val msg = withTimeoutOrNull(timeout) { queue.receive() }
                    if (msg != null && msg.optString("topic") !in wanted) continue
                    if (!PeerAccess.valid(node, epoch)) return
                    val event = msg ?: LinkEvents.event("ping","heartbeat",JSONObject())
                    withTimeout(10_000) { writeJsonFrame(stream, event) }
                    if (msg == null) nextPing = android.os.SystemClock.elapsedRealtime() + 25_000
                }
            } finally { try { stream.close() } catch (_: Exception) {} }
        } finally {
            servers.remove(node, job)
            synchronized(journal) { outgoing.remove(node, queue) }
            queue.close()
            // A QUIC CONNECTION_CLOSE here could race the probe's FIN and response.
            if (!probeAnswered) try { conn.close(0L, byteArrayOf()) } catch (_: Exception) {}
            try { conn.close() } catch (_: Exception) {}
        }
    }

    private suspend fun subscribe(app: Context, peer: LumaLinkStore.TrustedPeer, epoch: Long) {
        val node = peer.nodeId
        val prefs = app.getSharedPreferences("link-event-cursors", Context.MODE_PRIVATE)
        val seen = linkedSetOf<String>()
        var attempt = 0
        while (active && currentCoroutineContext().isActive && PeerAccess.valid(node, peer.epoch)) {
            val generation = generations.incrementAndGet()
            try {
                val currentPeer = LumaLinkStore.findPeer(app,node)?.takeIf { it.epoch == peer.epoch } ?: return
                val ep = LumaLinkNode.ensureStarted(app)
                val conn = withTimeout(12_000) {
                    ep.connect(LumaLinkNode.buildEndpointAddr(currentPeer), LumaLinkProtocol.ALPN_EVENTS_BYTES)
                }
                try {
                    val stream = withTimeout(12_000) { conn.openBi() }
                    try {
                        val ack = withTimeout(12_000) {
                            writeJsonFrame(stream, LinkEvents.hello(prefs.getLong(node, 0) - 1))
                            readJsonFrame(stream)
                        }
                        if (!ack.optBoolean("ok") || ack.optInt("heartbeatSec") != 25 || ack.optLong("serverNowMs") <= 0) error("handshake")
                        val context = currentCoroutineContext()
                        synchronized(this@LinkStream) {
                            if (!LinkOperations.acceptEpoch(network.value, epoch, active, context.isActive)
                                || !PeerAccess.valid(node, peer.epoch)) return
                            LinkOperations.acknowledge(connected, node, generation)
                            acknowledgements.value = generations.incrementAndGet()
                        }
                        Log.i(TAG, "events client subscribed")
                        LumaLinkManager.notifyListeners()
                        attempt = 0
                        if (quota.containsKey(node)) refreshQuota(app, node, changed = true)
                        while (active && currentCoroutineContext().isActive) {
                            val event = withTimeout(75_000) { readJsonFrame(stream) }
                            if (!LinkOperations.acceptEpoch(network.value, epoch, active, currentCoroutineContext().isActive)
                                || connected[node] != generation || !PeerAccess.valid(node, peer.epoch)) return
                            val topic = event.optString("topic")
                            if (topic == "ping" || topic !in LinkEvents.TOPICS) continue
                            val payload = event.optJSONObject("payload") ?: continue
                            val eventId = event.optString("eventId")
                            if (eventId.length !in 1..128 || !seen.add(eventId)) continue
                            if (seen.size > 512) seen.remove(seen.first())
                            val kind = event.optString("kind")
                            Log.i(TAG, "event topic=$topic")
                            if (topic == "transfer" && kind == "download_completed" && LinkEvents.autoPull(payload)) {
                                pull(app, currentPeer, payload)
                            }
                            if (topic == "ai_quota") refreshQuota(app, node, changed = true)
                            if (LumaLinkManager.resolvePeerFor(app, "")?.nodeId == node)
                                refresh(app, currentPeer, topic)
                            val ts = event.optLong("tsMs")
                            if (ts > prefs.getLong(node,0)) prefs.edit { putLong(node, ts) }
                        }
                    } finally { try { stream.close() } catch (_: Exception) {} }
                } finally {
                    try { conn.close(0L, byteArrayOf()) } catch (_: Exception) {}
                    try { conn.close() } catch (_: Exception) {}
                }
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
            } finally {
                if (LinkOperations.release(connected, node, generation)) LumaLinkManager.notifyListeners()
            }
            delay(LinkRetry.delayMillis(attempt))
            attempt = minOf(5, attempt + 1)
        }
    }

    private fun refresh(app: Context, peer: LumaLinkStore.TrustedPeer, topic: String) {
        if (!PeerAccess.valid(peer.nodeId, peer.epoch)) return
        val key = peer.nodeId + peer.epoch + topic
        if (!fetching.add(key)) { pending.add(key); return }
        fun done() {
            fetching.remove(key)
            if (pending.remove(key) && active && LumaLinkManager.resolvePeerFor(app,"")?.nodeId == peer.nodeId)
                refresh(app, peer, topic)
        }
        when (topic) {
            "pc_control" -> LumaLinkManager.fetchPcControlStatus(app) { _, _, _ -> done() }
            "transfer" -> LumaLinkManager.fetchRemoteDownloadStatus(app, "", 30) { _, _, _ -> done() }
            "env" -> LumaLinkManager.refreshEnvironments(app, peer, ::done)
            "workbench" -> LumaLinkManager.syncWorkbenchNow(app) { _, _, _ -> done() }
            else -> { LumaLinkManager.notifyListeners(); done() }
        }
    }

    private fun pull(app: Context, peer: LumaLinkStore.TrustedPeer, payload: JSONObject) {
        val key = LinkEvents.taskKey(peer.nodeId, payload.getString("taskId"))
        val records = app.getSharedPreferences("link-completed-tasks", Context.MODE_PRIVATE)
        if (records.contains(key)) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            if (records.contains(key)) return@launch
            val size = payload.getLong("sizeBytes")
            val progress = LumaLinkNode.BlobProgressListener { _, total ->
                if (total != size) error("size mismatch")
            }
            var owner: EnvironmentSpec.Identity? = null
            for (attempt in 0..3) {
                if (attempt > 0) delay(1_000L shl attempt)
                network.filterNotNull().first()
                if (!PeerAccess.valid(peer.nodeId, peer.epoch)) return@launch
                try {
                    val target = owner ?: PluginRouteClient.peerFileOwner(app).also { owner = it }
                    LumaLinkNode.pullBlobToDownloads(app, peer, payload.getString("blobTicketId"),
                        payload.optString("fileName"), payload.getString("sha256"), "application/octet-stream",
                        "来自电脑 · 自动拉回", progress, target)
                    if (!PeerAccess.valid(peer.nodeId, peer.epoch)) return@launch
                    records.edit { putBoolean(key, true) }
                    autoFailed.remove(peer.nodeId)
                    Log.i(TAG,"autoPull saved")
                    emit("transfer", "transfer_progress", peer.nodeId)
                    LumaLinkManager.notifyListeners()
                    return@launch
                } catch (_: Exception) { currentCoroutineContext().ensureActive() }
            }
            synchronized(this@LinkStream) {
                if (PeerAccess.valid(peer.nodeId, peer.epoch)) {
                    autoFailed.add(peer.nodeId)
                    LumaLinkManager.notifyListeners()
                    Log.w(TAG,"autoPull retry later")
                }
            }
        }
        // Revoke cancels even a suspended network wait. Completion releases only this lease.
        val lease = try {
            PeerAccess.receive(peer.nodeId, peer.epoch, key) { job.cancel() }
        } catch (_: java.io.IOException) {
            job.cancel()
            return
        }
        job.invokeOnCompletion { lease.close() }
        job.start()
    }

    fun refreshQuota(app: Context, node: String, probe: Boolean = false, changed: Boolean = false, completed: (Boolean) -> Unit = {}) {
        val pending = quotaRequests.computeIfAbsent(node) { LinkOperations.PendingQuotaRefresh() }
        if (!pending.offer(probe, changed) { completed(it) }) return
        scope.launch {
            var requireProbe = probe
            while (true) {
                val result = runCatching {
                    val peer = LumaLinkStore.findPeer(app,node) ?: error("unpaired")
                    val response = LumaLinkNode.rpcCall(app,peer,LumaLinkProtocol.METHOD_QUOTA,J.obj("refresh",requireProbe))
                    if (!response.optBoolean("ok") || quotaRequests[node] !== pending || !LumaLinkStore.isTrusted(app,node))
                        error("offline")
                    LinkEvents.Quota(response.getJSONObject("result"))
                }.getOrNull()
                var ok = false
                val ready = synchronized(this@LinkStream) {
                    val waiters = pending.finish()
                    if (waiters != null && result != null && quotaRequests[node] === pending) {
                        quota[node] = result
                        ok = true
                    }
                    waiters
                }
                if (ready != null) {
                    withContext(Dispatchers.Main) {
                        ready.forEach { waiter -> try { waiter.accept(ok && quotaRequests[node] === pending) } catch (_: RuntimeException) {} }
                        LumaLinkManager.notifyListeners()
                    }
                    break
                }
                requireProbe = pending.probing()
            }
        }
    }

    fun switch(app: Context, node: String, action: String, account: String, strategy: String, completed: (Boolean) -> Unit) {
        scope.launch {
            val ok = runCatching {
                val peer = LumaLinkStore.findPeer(app,node) ?: error("unpaired")
                val response = LumaLinkNode.rpcCall(app,peer,LumaLinkProtocol.METHOD_SWITCH,
                    LinkEvents.switchParams(action,account,1800,strategy))
                response.optBoolean("ok") && response.getJSONObject("result").optBoolean("ok")
            }.getOrDefault(false)
            if (ok) refreshQuota(app,node, changed = true)
            withContext(Dispatchers.Main) { completed(ok) }
        }
    }
}
