package local.pocketchat

import android.content.Context
import android.util.Log
import computer.iroh.Connection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import local.pocketchat.LinkTransport.TAG
import local.pocketchat.LinkTransport.readJsonFrame
import local.pocketchat.LinkTransport.writeJsonFrame
import org.json.JSONArray
import org.json.JSONObject

/** Handles streams on connections admitted and watched by LumaLinkNode. */
internal class LinkRpcServer(private val scope: CoroutineScope) {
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

    fun logLabel(method: String) = method.takeIf { it in loggableRpcMethods } ?: "unknown"

    suspend fun serve(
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
                            val method = logLabel(req.optString("method", ""))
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
                            LumaLinkNode.pullBlobToDownloads(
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
}
