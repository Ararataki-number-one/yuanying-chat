package local.pocketchat;

import java.io.IOException;
import java.util.Locale;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkBlobCodec {
  private LinkBlobCodec() {}

  static boolean isValidSha256Hex(String hash) {
    if (hash == null) return false;
    String s = hash.trim();
    if (s.length() != 64) return false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) return false;
    }
    return true;
  }

  static JSONObject buildBlobRequest(String ticketId, long offset) {
    return J.obj("ticketId", ticketId == null ? "" : ticketId.trim(), "offset", Math.max(0L, offset));
  }

  static JSONObject buildBlobOkHeader(String fileName, long sizeBytes, String sha256, long offset, String mime) {
    return J.obj(
        "ok", true,
        "fileName", fileName == null ? "file.bin" : fileName,
        "sizeBytes", Math.max(0L, sizeBytes),
        "sha256", sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT),
        "offset", Math.max(0L, offset),
        "mime", (mime == null || mime.trim().isEmpty()) ? "application/octet-stream" : mime.trim());
  }

  static JSONObject buildBlobErrHeader(String code, String message) {
    return J.obj(
        "ok", false,
        "code", code == null ? "blob_error" : code,
        "message", message == null ? "" : message);
  }

  static BlobHeader parseBlobHeader(JSONObject obj) throws IOException {
    if (obj == null) throw new IOException("Empty blob response header");
    boolean ok = obj.optBoolean("ok", false);
    if (!ok) {
      return new BlobHeader(false, "", 0L, "", 0L, "",
          obj.optString("code", "blob_error"),
          obj.optString("message", "文件传输失败"));
    }
    long size = obj.optLong("sizeBytes", -1L);
    long off = obj.optLong("offset", -1L);
    String sha = obj.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
    String name = obj.optString("fileName", "").trim();
    if (size < 0 || off < 0 || off > size) {
      throw new IOException("Invalid blob size/offset in header: offset=" + off + ", size=" + size);
    }
    if (!sha.isEmpty() && !isValidSha256Hex(sha)) {
      throw new IOException("Invalid sha256 in blob header");
    }
    return new BlobHeader(true, name.isEmpty() ? "file.bin" : name, size, sha, off,
        obj.optString("mime", "application/octet-stream"), "", "");
  }
}
