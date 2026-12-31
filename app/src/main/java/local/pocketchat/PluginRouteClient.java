package local.pocketchat;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import org.json.JSONObject;

/**
 * Shared HTTP & DownloadStore bridge for PocketChat plugins.
 * Routes plugin traffic through the user-selected environment's verified Mihomo proxy or device network
 * via AppUpdateRoute, and publishes completed files transactionally into BrowserDownloadStore / DownloadLibrary.
 */
final class PluginRouteClient {
  static final String DEFAULT_UA =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";

  static final class Response {
    final int status;
    final String finalUrl;
    final String contentType;
    final String contentDisposition;
    final long contentLength;
    final byte[] body;

    Response(int status, String finalUrl, String contentType, String contentDisposition, long contentLength, byte[] body) {
      this.status = status;
      this.finalUrl = finalUrl;
      this.contentType = contentType == null ? "" : contentType;
      this.contentDisposition = contentDisposition == null ? "" : contentDisposition;
      this.contentLength = contentLength;
      this.body = body == null ? new byte[0] : body;
    }

    String text() {
      return new String(body, StandardCharsets.UTF_8);
    }
  }

  static final class BoundRoute {
    final int slot;
    final AppUpdateRoute.Selection selection;
    final Proxy proxy;

    BoundRoute(int slot, AppUpdateRoute.Selection selection, Proxy proxy) {
      this.slot = slot;
      this.selection = selection;
      this.proxy = proxy;
    }

    HttpURLConnection open(URL target) throws IOException {
      return (HttpURLConnection) target.openConnection(proxy);
    }

    BrowserDownloadTransfer.Route asTransferRoute() {
      return new BrowserDownloadTransfer.Route() {
        @Override
        public boolean current() {
          return true;
        }

        @Override
        public HttpURLConnection open(URL target) throws IOException {
          return BoundRoute.this.open(target);
        }
      };
    }
  }

  private PluginRouteClient() {}

  /** Resolves the environment's current verified route; fails closed if internal proxy is selected but offline. */
  static BoundRoute bind(Context context, int slot, boolean allowDirectFallback) throws IOException {
    Context global = Profiles.global(context);
    if (slot < 0 || slot >= Profiles.MAX) {
      return new BoundRoute(0, null, Proxy.NO_PROXY);
    }
    try {
      AppUpdateRoute.Selection selection = AppUpdateRoute.select(global, slot, null);
      if (AppUpdateRoute.INTERNAL.equals(selection.scope.source)) {
        if (selection.lease == null) {
          if (allowDirectFallback) {
            return new BoundRoute(slot, selection, Proxy.NO_PROXY);
          }
          throw new IOException("所选环境的内置代理尚未就绪，请先在「网络」中连接，或切换为手机网络环境");
        }
        Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", selection.lease.port));
        return new BoundRoute(slot, selection, proxy);
      }
      return new BoundRoute(slot, selection, Proxy.NO_PROXY);
    } catch (AppUpdateRoute.Unavailable unavailable) {
      if (allowDirectFallback) {
        return new BoundRoute(slot, null, Proxy.NO_PROXY);
      }
      throw unavailable;
    }
  }

  static Response get(BoundRoute route, String rawUrl, Map<String, String> headers, int maxBytes) throws IOException {
    return request(route, "GET", rawUrl, headers, null, maxBytes, 5, 12_000, 16_000);
  }

  static Response getWithTimeout(
      BoundRoute route,
      String rawUrl,
      Map<String, String> headers,
      int maxBytes,
      int connectTimeoutMs,
      int readTimeoutMs) throws IOException {
    return request(route, "GET", rawUrl, headers, null, maxBytes, 5, connectTimeoutMs, readTimeoutMs);
  }

  static Response postForm(BoundRoute route, String rawUrl, Map<String, String> headers, String formBody, int maxBytes)
      throws IOException {
    Map<String, String> merged = new LinkedHashMap<>();
    if (headers != null) merged.putAll(headers);
    if (!merged.containsKey("Content-Type")) {
      merged.put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
    }
    byte[] payload = formBody == null ? new byte[0] : formBody.getBytes(StandardCharsets.UTF_8);
    return request(route, "POST", rawUrl, merged, payload, maxBytes, 3, 12_000, 16_000);
  }

  static Response headOrProbe(BoundRoute route, String rawUrl, Map<String, String> headers) throws IOException {
    try {
      Response head = request(route, "HEAD", rawUrl, headers, null, 0, 5, 10_000, 12_000);
      if (head.status >= 200 && head.status < 400) return head;
    } catch (IOException ignored) {}
    Map<String, String> rangeHeaders = new LinkedHashMap<>();
    if (headers != null) rangeHeaders.putAll(headers);
    rangeHeaders.put("Range", "bytes=0-0");
    return request(route, "GET", rawUrl, rangeHeaders, null, 4096, 5, 10_000, 12_000);
  }

  static String resolveRedirectUrl(BoundRoute route, String rawUrl, Map<String, String> headers) throws IOException {
    URL current = BrowserDownloadTransfer.address(rawUrl);
    for (int hop = 0; hop < 6; hop++) {
      HttpURLConnection conn = route.open(current);
      try {
        conn.setRequestMethod("GET");
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(10_000);
        conn.setUseCaches(false);
        applyHeaders(conn, headers);
        int status = conn.getResponseCode();
        if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
          String loc = conn.getHeaderField("Location");
          if (loc == null || loc.trim().isEmpty()) return current.toExternalForm();
          current = BrowserDownloadTransfer.address(new URL(current, loc.trim()).toExternalForm());
          continue;
        }
        return current.toExternalForm();
      } finally {
        conn.disconnect();
      }
    }
    return current.toExternalForm();
  }

  private static Response request(
      BoundRoute route,
      String method,
      String rawUrl,
      Map<String, String> headers,
      byte[] body,
      int maxBytes,
      int maxRedirects,
      int connectTimeoutMs,
      int readTimeoutMs) throws IOException {
    URL current = BrowserDownloadTransfer.address(rawUrl);
    String currentMethod = method;
    byte[] currentBody = body;

    for (int hop = 0; hop <= maxRedirects; hop++) {
      HttpURLConnection conn = route.open(current);
      try {
        conn.setRequestMethod(currentMethod);
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept-Encoding", "gzip, identity");
        applyHeaders(conn, headers);
        if ("POST".equals(currentMethod) && currentBody != null) {
          conn.setDoOutput(true);
          conn.setFixedLengthStreamingMode(currentBody.length);
          conn.getOutputStream().write(currentBody);
          conn.getOutputStream().flush();
        }
        int status = conn.getResponseCode();
        if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
          if (hop == maxRedirects) throw new IOException("重定向次数过多");
          String loc = conn.getHeaderField("Location");
          if (loc == null || loc.trim().isEmpty()) throw new IOException("重定向目标为空");
          URL next = BrowserDownloadTransfer.address(new URL(current, loc.trim()).toExternalForm());
          if ("https".equalsIgnoreCase(current.getProtocol()) && !"https".equalsIgnoreCase(next.getProtocol())) {
            throw new IOException("重定向降级为非加密 HTTP，已安全拦截");
          }
          current = next;
          if (status == 301 || status == 302 || status == 303) {
            currentMethod = "GET";
            currentBody = null;
          }
          continue;
        }
        String ct = conn.getContentType();
        String cd = conn.getHeaderField("Content-Disposition");
        long len = conn.getContentLengthLong();
        String contentRange = conn.getHeaderField("Content-Range");
        if (contentRange != null && contentRange.contains("/")) {
          String totalStr = contentRange.substring(contentRange.lastIndexOf('/') + 1).trim();
          try {
            long parsedTotal = Long.parseLong(totalStr);
            if (parsedTotal > 0) len = parsedTotal;
          } catch (NumberFormatException ignored) {}
        }
        if ("HEAD".equals(currentMethod) || maxBytes <= 0) {
          return new Response(status, current.toExternalForm(), ct, cd, len, new byte[0]);
        }
        InputStream rawStream = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (rawStream == null) {
          return new Response(status, current.toExternalForm(), ct, cd, len, new byte[0]);
        }
        String enc = conn.getHeaderField("Content-Encoding");
        boolean gzip = enc != null && enc.toLowerCase(Locale.ROOT).contains("gzip");
        try (InputStream in = gzip ? new GZIPInputStream(rawStream, 16384) : rawStream) {
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          byte[] buf = new byte[16384];
          int n;
          while ((n = in.read(buf)) != -1) {
            if (out.size() + n > maxBytes) {
              out.write(buf, 0, Math.max(0, maxBytes - out.size()));
              break;
            }
            out.write(buf, 0, n);
          }
          return new Response(status, current.toExternalForm(), ct, cd, len, out.toByteArray());
        }
      } finally {
        conn.disconnect();
      }
    }
    throw new IOException("重定向次数过多");
  }

  private static void applyHeaders(HttpURLConnection conn, Map<String, String> headers) {
    boolean hasUa = false;
    if (headers != null) {
      for (Map.Entry<String, String> e : headers.entrySet()) {
        String k = e.getKey();
        String v = e.getValue();
        if (k == null || v == null || v.isEmpty()) continue;
        if (v.indexOf('\r') >= 0 || v.indexOf('\n') >= 0) continue;
        if ("User-Agent".equalsIgnoreCase(k)) hasUa = true;
        conn.setRequestProperty(k, v);
      }
    }
    if (!hasUa) {
      conn.setRequestProperty("User-Agent", DEFAULT_UA);
    }
  }

  static File pluginCacheDir(Context context) {
    File dir = new File(Profiles.global(context).getCacheDir(), "plugin-downloads");
    if (!dir.exists()) dir.mkdirs();
    return dir;
  }

  /** Streams a remote file using BrowserDownloadTransfer on the bound environment route and publishes it to Downloads. */
  static JSONObject downloadAndSave(
      Context context,
      BoundRoute route,
      String url,
      String requestedName,
      String fallbackMime,
      String userAgent,
      String referer,
      String cookie,
      BrowserDownloadTransfer transfer,
      BrowserDownloadTransfer.Progress progress) throws IOException {
    File cache = pluginCacheDir(context);
    BrowserDownloadTransfer.Route wrappedRoute = new BrowserDownloadTransfer.Route() {
      @Override
      public boolean current() {
        return !transfer.cancelled;
      }

      @Override
      public HttpURLConnection open(URL target) throws IOException {
        HttpURLConnection conn = route.open(target);
        if (referer != null && !referer.isEmpty() && referer.indexOf('\r') < 0 && referer.indexOf('\n') < 0) {
          conn.setRequestProperty("Referer", referer);
        }
        return conn;
      }
    };
    BrowserDownloadTransfer.Cookies cookies = target -> cookie == null ? "" : cookie;
    String ua = (userAgent == null || userAgent.trim().isEmpty()) ? DEFAULT_UA : userAgent.trim();
    BrowserDownloadTransfer.Result fetched = transfer.fetch(
        url, ua, "", fallbackMime == null ? DownloadFileFormat.GENERIC : fallbackMime, -1L,
        cache, wrappedRoute, cookies, progress != null ? progress : (r, t) -> {});
    try {
      String finalName = pickFileName(requestedName, fetched.disposition, fetched.url, fetched.mime);
      String mime = DownloadFileFormat.mimeForName(finalName, fetched.mime, ext -> "");
      BrowserDownloadTransfer.Result normalized = new BrowserDownloadTransfer.Result(
          fetched.file, fetched.url, fetched.disposition, mime, fetched.bytes);
      return saveLocalFileToDownloads(context, route.slot, normalized, finalName, () -> !transfer.cancelled);
    } finally {
      if (fetched.file != null && fetched.file.exists()) {
        fetched.file.delete();
      }
    }
  }

  /** Publishes an already-assembled local file (e.g., MediaMuxer MP4 or merged HLS file) directly to Downloads. */
  static JSONObject saveLocalFileToDownloads(
      Context context,
      int slot,
      File localFile,
      String requestedName,
      String mime,
      String sourceUrl) throws IOException {
    return saveLocalFileToDownloadsWithSource(context, slot, localFile, requestedName, mime, sourceUrl, null);
  }

  static EnvironmentSpec.Identity peerFileOwner(Context context) throws IOException {
    return PeerDownloads.owner(AppSettings.requestedDefault(context), Profiles.MAX, ProfileCatalog.get(context)::identity);
  }

  static JSONObject publishPeerFile(Context context,EnvironmentSpec.Identity owner,File file,String name,String mime,String url,
      String label,long expected,String sha,java.util.function.BooleanSupplier valid)throws IOException {
    String clean=DownloadFileFormat.safeName(name);
    var result=new BrowserDownloadTransfer.Result(file,url,"",DownloadFileFormat.mimeForName(clean,mime,ext->""),expected);
    return new BrowserDownloadStore(Profiles.context(context,owner.slot)).save(result,clean,valid,
        UUID.randomUUID().toString(),owner,label,sha);
  }

  /** Publishes a local file to Downloads with an optional cross-device source label (e.g. {@code 来自电脑 · 工作台}). */
  static JSONObject saveLocalFileToDownloadsWithSource(
      Context context,
      int slot,
      File localFile,
      String requestedName,
      String mime,
      String sourceUrl,
      String sourceLabel) throws IOException {
    if (localFile == null || !localFile.isFile()) {
      throw new IOException("输出文件不存在，无法保存至下载中心");
    }
    String cleanName = DownloadFileFormat.safeName(requestedName);
    String resolvedMime = DownloadFileFormat.mimeForName(cleanName, mime, ext -> "");
    BrowserDownloadTransfer.Result result = new BrowserDownloadTransfer.Result(
        localFile, sourceUrl == null ? "" : sourceUrl, "", resolvedMime, localFile.length());
    return saveLocalFileToDownloads(context, slot, result, cleanName, () -> true, sourceLabel);
  }

  private static JSONObject saveLocalFileToDownloads(
      Context context,
      int slot,
      BrowserDownloadTransfer.Result result,
      String requestedName,
      java.util.function.BooleanSupplier valid) throws IOException {
    return saveLocalFileToDownloads(context, slot, result, requestedName, valid, null);
  }

  private static JSONObject saveLocalFileToDownloads(
      Context context,
      int slot,
      BrowserDownloadTransfer.Result result,
      String requestedName,
      java.util.function.BooleanSupplier valid,
      String sourceLabel) throws IOException {
    int safeSlot = Math.max(0, Math.min(Profiles.MAX - 1, slot));
    Context profileCtx = Profiles.context(context, safeSlot);
    EnvironmentSpec.Identity owner = null;
    try {
      owner = ProfileCatalog.get(context).identity(safeSlot);
    } catch (IOException ignored) {}
    BrowserDownloadStore store = new BrowserDownloadStore(profileCtx);
    return store.save(result, requestedName, valid, UUID.randomUUID().toString(), owner, sourceLabel);
  }

  static String pickFileName(String requested, String disposition, String finalUrl, String mime) {
    if (requested != null && !requested.trim().isEmpty()) {
      String clean = DownloadFileFormat.safeName(requested.trim());
      if (!DownloadFileFormat.extension(clean).isEmpty()) return clean;
      String extFromDisp = DownloadFileFormat.extension(DownloadFileFormat.dispositionName(disposition));
      if (!extFromDisp.isEmpty()) return DownloadFileFormat.safeName(clean + "." + extFromDisp);
      String extFromMime = extForMime(mime);
      if (!extFromMime.isEmpty()) return DownloadFileFormat.safeName(clean + "." + extFromMime);
      return clean;
    }
    String disp = DownloadFileFormat.dispositionName(disposition);
    if (!disp.isEmpty()) return disp;
    if (finalUrl != null) {
      try {
        String path = new URL(finalUrl).getPath();
        if (path != null && !path.isEmpty()) {
          int slash = path.lastIndexOf('/');
          String seg = slash >= 0 ? path.substring(slash + 1) : path;
          seg = java.net.URLDecoder.decode(seg, "UTF-8");
          if (!seg.trim().isEmpty()) return DownloadFileFormat.safeName(seg.trim());
        }
      } catch (Exception ignored) {}
    }
    String ext = extForMime(mime);
    return DownloadFileFormat.safeName(ext.isEmpty() ? "download.bin" : "download." + ext);
  }

  static String extForMime(String mime) {
    if (mime == null) return "";
    String m = mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
    switch (m) {
      case "video/mp4": return "mp4";
      case "video/webm": return "webm";
      case "audio/mp4":
      case "audio/x-m4a": return "m4a";
      case "audio/mpeg": return "mp3";
      case "image/jpeg": return "jpg";
      case "image/png": return "png";
      case "image/webp": return "webp";
      case "image/gif": return "gif";
      case "application/pdf": return "pdf";
      case "application/zip": return "zip";
      case "application/vnd.android.package-archive": return "apk";
      case "video/mp2t": return "ts";
      default: return "";
    }
  }

  static Map<String, String> headersWith(String ua, String referer, String cookie) {
    Map<String, String> map = new LinkedHashMap<>();
    map.put("User-Agent", (ua == null || ua.trim().isEmpty()) ? DEFAULT_UA : ua.trim());
    if (referer != null && !referer.trim().isEmpty()) map.put("Referer", referer.trim());
    if (cookie != null && !cookie.trim().isEmpty()) map.put("Cookie", cookie.trim());
    return Collections.unmodifiableMap(map);
  }
}
