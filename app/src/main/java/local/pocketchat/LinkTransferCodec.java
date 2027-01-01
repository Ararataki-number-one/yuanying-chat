package local.pocketchat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkTransferCodec {
  private LinkTransferCodec() {}

  static JSONObject buildDownloadSubmitParams(String kind, String rawText, String syncUuid,
      String quality, boolean autoPullBack) {
    String normKind = "cloud".equalsIgnoreCase(kind == null ? "" : kind.trim()) ? "cloud" : "video";
    return J.obj(
        "kind", normKind,
        "rawText", rawText == null ? "" : rawText.trim(),
        "syncUuid", syncUuid == null ? "" : syncUuid.trim(),
        "quality", quality == null ? "" : quality.trim(),
        "autoPullBack", autoPullBack);
  }

  static JSONObject buildDownloadStatusParams(String taskId, int limit) {
    return J.obj(
        "taskId", taskId == null ? "" : taskId.trim(),
        "limit", Math.max(1, Math.min(100, limit)));
  }

  static RemoteDownloadTask parseRemoteDownloadTask(JSONObject o) {
    if (o == null) return null;
    return new RemoteDownloadTask(
        o.optString("taskId", ""),
        o.optString("source", "video"),
        o.optString("title", ""),
        o.optString("status", "queued"),
        o.optDouble("percent", 0.0),
        o.optLong("downloadedBytes", 0L),
        o.optLong("totalBytes", 0L),
        o.optString("speedText", ""),
        o.optString("etaText", ""),
        o.optString("fileName", ""),
        o.optString("error", ""),
        o.optString("blobTicketId", ""),
        o.optString("sha256", ""),
        o.optString("syncUuid", ""));
  }

  static List<RemoteDownloadTask> parseRemoteDownloadTasks(JSONObject resultObj) {
    List<RemoteDownloadTask> out = new ArrayList<>();
    if (resultObj == null) return out;
    JSONArray arr = resultObj.optJSONArray("tasks");
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      RemoteDownloadTask t = RemoteDownloadTask.fromJson(arr.optJSONObject(i));
      if (t != null && !t.taskId.isEmpty()) out.add(t);
    }
    return out;
  }

  static FileOffer parseFileOffer(JSONObject o) throws IOException {
    if (o == null) throw new IOException("file.offer payload is empty");
    String tid = o.optString("ticketId", "").trim();
    String name = o.optString("fileName", "").trim();
    long size = o.optLong("sizeBytes", -1L);
    String sha = o.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
    if (tid.isEmpty() || name.isEmpty() || size < 0) {
      throw new IOException("file.offer missing required fields");
    }
    if (!sha.isEmpty() && !isValidSha256Hex(sha)) {
      throw new IOException("file.offer invalid sha256");
    }
    return new FileOffer(tid, name, size, sha,
        o.optString("mime", "application/octet-stream"),
        o.optString("targetScope", SCOPE_WORKBENCH));
  }

  static JSONObject encode(RemoteDownloadTask value) {
    return J.obj(
        "taskId", value.taskId,
        "source", value.source,
        "title", value.title,
        "status", value.status,
        "percent", value.percent,
        "downloadedBytes", value.downloadedBytes,
        "totalBytes", value.totalBytes,
        "speedText", value.speedText,
        "etaText", value.etaText,
        "fileName", value.fileName,
        "error", value.error,
        "blobTicketId", value.blobTicketId,
        "sha256", value.sha256,
        "syncUuid", value.syncUuid);
  }

  static JSONObject encode(FileOffer value) {
    return J.obj(
        "ticketId", value.ticketId,
        "fileName", value.fileName,
        "sizeBytes", value.sizeBytes,
        "sha256", value.sha256,
        "mime", value.mime,
        "targetScope", value.targetScope);
  }
}
