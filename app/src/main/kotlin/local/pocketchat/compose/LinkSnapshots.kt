package local.pocketchat

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Only use for immutable element types. No mutable list escapes.
@Immutable
internal class UiRows<out T>(rows: Collection<T>) : AbstractList<T>() {
    private val values = java.util.List.copyOf(rows)
    override val size get() = values.size
    override fun get(index: Int): T = values[index]
}

@Immutable internal data class PeerUi(val nodeId: String, val name: String, val epoch: Long)
@Immutable internal data class SyncedEnvironmentUi(
    val syncUuid: String, val name: String, val groupName: String, val geo: String,
    val preferPcTunnel: Boolean, val cookieCount: Int, val vaultCount: Int, val openTabCount: Int,
    val pinned: Boolean, val pcRunning: Boolean, val handedOff: Boolean, val revision: Long,
) {
    val search = name.lowercase() + "\n" + groupName.lowercase()
}

// Epochs change on persisted mutations only. Telemetry and UI ticks never invalidate storage.
internal class SnapshotDomain<T>(private val empty: T, private val load: (Context) -> T) {
    val epoch = MutableStateFlow(0L)
    private val gate = Mutex()
    private val cache = HotPathPolicy.Cache<T>()
    fun invalidate() { epoch.update { it + 1 } }
    fun peek(): T = cache.peek(epoch.value, empty)

    @Composable fun observe(context: Context): T {
        val version by epoch.collectAsState()
        val state = remember(version) { mutableStateOf(peek()) }
        LaunchedEffect(version) {
            val result = withContext(Dispatchers.IO) {
                gate.withLock {
                    if (version != epoch.value) return@withLock empty
                    cache.load(Looper.getMainLooper().thread, version) { load(context.applicationContext) }
                }
            }
            if (version == epoch.value) state.value = result
        }
        return state.value
    }
}

internal object LinkSnapshots {
    val peers = SnapshotDomain(UiRows<PeerUi>(emptyList())) { app ->
        UiRows(LumaLinkStore.listTrustedPeers(app).map { PeerUi(it.nodeId,it.name,it.epoch) })
    }
    val environments = SnapshotDomain(UiRows<SyncedEnvironmentUi>(emptyList())) { app ->
        UiRows(SyncedEnvironmentCatalog.get(app).list().map {
            SyncedEnvironmentUi(it.syncUuid,it.name,it.groupName,it.geoSummary(),it.preferPcTunnel,
                it.cookieCount,it.vaultCount,it.openTabCount,it.pinned,it.pcRunning,it.handedOff,it.revision)
        })
    }
    val vaultCount = SnapshotDomain(0) { SyncedVaultStore.activeCount(it) }
    val cloud = SnapshotDomain("未配置 · 可选异地加密备份") { app ->
        try {
            val saved = CloudSyncStore.load(app) ?: return@SnapshotDomain "未配置 · 可选异地加密备份"
            try {
                val provider = if (saved.config.provider == CloudSyncClient.PROVIDER_S3) "S3 / R2" else "WebDAV"
                listOf("已配置",provider,saved.lastSummary).filter { it.isNotBlank() }.joinToString(" · ")
            } finally { saved.config.close() }
        } catch (_: Exception) { "配置读取失败" }
    }
    val boardRevision = MutableStateFlow(0L)
    @JvmStatic fun boardChanged() = boardRevision.update { it + 1 }
    @JvmStatic fun peerChanged() = peers.invalidate()
    @JvmStatic fun envChanged() = environments.invalidate()
    @JvmStatic fun vaultChanged() = vaultCount.invalidate()
    @JvmStatic fun cloudChanged() = cloud.invalidate()
    @JvmStatic fun primaryId() = peers.peek().firstOrNull()?.nodeId.orEmpty()
    @JvmStatic fun peerEpoch() = peers.epoch.value
}
