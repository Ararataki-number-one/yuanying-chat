package local.pocketchat;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.BindException;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.NoRouteToHostException;
import java.net.ProtocolException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;
import javax.net.ssl.SSLException;

/**
 * Pure-Java subscription fetcher and leak-safe error classifier.
 *
 * <p>Uses Android/JVM's standard {@link HttpURLConnection} stack (honoring system Wi-Fi HTTP
 * proxy, VPN, dual-stack IPv4/IPv6, HTTP/1.0 & HTTP/1.1, gzip, and explicit cross-scheme
 * HTTP->HTTPS redirects) with automatic {@link Proxy#NO_PROXY} fallback when a configured system
 * proxy fails before an HTTP response. Every thrown error message is strictly sanitized and never
 * embeds raw URLs, hosts, IPs, tokens, or node credentials.
 */
final class SubscriptionFetchPolicy {
  private SubscriptionFetchPolicy() {}

  static final int MAX_BYTES = 16 * 1024 * 1024;
  static final int MAX_REDIRECTS = 5;
  static final int CONNECT_TIMEOUT_MS = 12_000;
  static final int READ_TIMEOUT_MS = 20_000;
  static final int TOTAL_TIMEOUT_MS = 30_000;
  static final String USER_AGENT = "mihomo";

  // A native DNS/PAC call can ignore interruption. Never queue behind a stuck call or let
  // repeated retries create unbounded threads. Disconnect may itself wait on a socket lock.
  private static final ThreadPoolExecutor DOWNLOADS = workers("subscription-download");
  private static final ThreadPoolExecutor CLOSERS = workers("subscription-disconnect");

  private static ThreadPoolExecutor workers(String name) {
    return new ThreadPoolExecutor(0, 4, 15, TimeUnit.SECONDS, new SynchronousQueue<>(), task -> {
      Thread thread = new Thread(task, name);
      thread.setDaemon(true);
      return thread;
    });
  }

  static final class FetchException extends IOException {
    final boolean transportFailure;
    final int httpStatus;

    FetchException(String safeMessage, boolean transportFailure, int httpStatus) {
      super(safeMessage);
      this.transportFailure = transportFailure;
      this.httpStatus = httpStatus;
    }

    FetchException(String safeMessage, boolean transportFailure) {
      this(safeMessage, transportFailure, 0);
    }
  }

  private static final class Request {
    final long deadline;
    volatile HttpURLConnection active;
    volatile boolean cancelled;

    Request(int timeoutMs) {
      deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
    }

    long remainingNanos() throws FetchException {
      if (cancelled || Thread.currentThread().isInterrupted()) {
        throw new FetchException("订阅下载已取消", false);
      }
      long left = deadline - System.nanoTime();
      if (left <= 0) throw timeout();
      return left;
    }

    void abort() {
      cancelled = true;
      HttpURLConnection connection = active;
      if (connection != null) {
        try {
          CLOSERS.execute(() -> disconnect(connection));
        } catch (Throwable unavailable) {
          // The download worker also disconnects in finally.
        }
      }
    }
  }

  private static FetchException timeout() {
    return new FetchException("订阅下载总超时，请稍后重试", false);
  }

  private static void disconnect(HttpURLConnection connection) {
    try {
      connection.disconnect();
    } catch (Throwable ignored) {
      // Never replace a sanitized result with a platform cleanup error.
    }
  }

  static byte[] fetch(String rawUrl) throws IOException {
    return fetch(rawUrl, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS, MAX_BYTES);
  }

  static byte[] fetch(String rawUrl, int connectTimeoutMs, int readTimeoutMs, int maxBytes)
      throws IOException {
    return fetch(rawUrl, connectTimeoutMs, readTimeoutMs, maxBytes, TOTAL_TIMEOUT_MS);
  }

  static byte[] fetch(String rawUrl, int connectTimeoutMs, int readTimeoutMs, int maxBytes,
      int totalTimeoutMs) throws IOException {
    Request request = new Request(totalTimeoutMs);
    request.remainingNanos();
    Future<byte[]> task = null;
    try {
      task = DOWNLOADS.submit(() ->
          download(request, rawUrl, connectTimeoutMs, readTimeoutMs, maxBytes));
      byte[] body = task.get(request.remainingNanos(), TimeUnit.NANOSECONDS);
      request.remainingNanos();
      return body;
    } catch (TimeoutException expired) {
      throw timeout();
    } catch (InterruptedException stop) {
      Thread.currentThread().interrupt();
      throw new FetchException("订阅下载已取消", false);
    } catch (RejectedExecutionException busy) {
      throw new FetchException("订阅下载任务繁忙，请稍后重试", false);
    } catch (ExecutionException failure) {
      Throwable cause = failure.getCause();
      if (cause instanceof FetchException known) {
        // Stream close failures may have appended unsanitized suppressed exceptions.
        throw new FetchException(known.getMessage(), known.transportFailure, known.httpStatus);
      }
      throw classifyTransportError(cause);
    } finally {
      if (task != null && !task.isDone()) {
        request.abort();
        task.cancel(true);
      }
    }
  }

  private static byte[] download(Request request, String rawUrl, int connectTimeoutMs,
      int readTimeoutMs, int maxBytes) throws FetchException {
    String cleaned = rawUrl != null && rawUrl.length() <= NetworkRoutePolicy.MAX_SUBSCRIPTION_URL_LENGTH
        ? PocketRustCore.cleanSubscriptionUrl(rawUrl) : null;
    String normalized = NetworkRoutePolicy.normalizeSubscriptionUrl(cleaned != null ? cleaned : rawUrl);
    if (normalized.isEmpty()) {
      throw new FetchException("订阅地址无效，请填写完整的 HTTP/HTTPS 地址", false);
    }
    try {
      return fetchWithProxy(request, normalized, null, connectTimeoutMs, readTimeoutMs, maxBytes);
    } catch (FetchException primary) {
      request.remainingNanos();
      if (primary.transportFailure && hasExplicitSystemProxy(normalized)) {
        try {
          return fetchWithProxy(
              request, normalized, Proxy.NO_PROXY, connectTimeoutMs, readTimeoutMs, maxBytes);
        } catch (FetchException fallback) {
          throw fallback.transportFailure ? primary : fallback;
        }
      }
      throw primary;
    }
  }

  static boolean hasExplicitSystemProxy(String url) {
    try {
      ProxySelector selector = ProxySelector.getDefault();
      if (selector == null) return false;
      List<Proxy> proxies = selector.select(new URI(url));
      if (proxies == null) return false;
      for (Proxy proxy : proxies) {
        if (proxy != null && proxy.type() != Proxy.Type.DIRECT) {
          return true;
        }
      }
    } catch (Exception ignored) {
    }
    return false;
  }

  private static byte[] fetchWithProxy(
      Request request, String startUrl, Proxy forcedProxy, int connectTimeoutMs, int readTimeoutMs,
      int maxBytes)
      throws FetchException {
    String current = startUrl;
    for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
      request.remainingNanos();
      HttpURLConnection conn = null;
      int code = -1;
      try {
        URL url = new URL(current);
        conn =
            forcedProxy == null
                ? (HttpURLConnection) url.openConnection()
                : (HttpURLConnection) url.openConnection(forcedProxy);
        request.active = conn;
        int remainingMs = (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(request.remainingNanos()));
        conn.setInstanceFollowRedirects(false);
        conn.setUseCaches(false);
        conn.setConnectTimeout(Math.min(remainingMs, Math.max(1, connectTimeoutMs)));
        conn.setReadTimeout(Math.min(remainingMs, Math.max(1, readTimeoutMs)));
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "text/yaml, application/x-yaml, text/plain, */*");
        conn.setRequestProperty("Accept-Encoding", "gzip, identity");
        conn.setRequestProperty("Connection", "close");

        request.remainingNanos();
        code = conn.getResponseCode();
        request.remainingNanos();
        if (isRedirect(code)) {
          if (hop == MAX_REDIRECTS) {
            throw new FetchException("订阅链接重定向次数过多，请检查订阅地址", false, code);
          }
          String location = conn.getHeaderField("Location");
          String next = resolveRedirectTarget(current, location, current.startsWith("https://"));
          if (next.isEmpty()) {
            throw new FetchException("订阅跳转地址无效或不安全，已取消读取", false, code);
          }
          current = next;
          continue;
        }

        if (code < 200 || code >= 300) {
          throw new FetchException(
              "订阅服务器返回 HTTP " + code + "，请检查订阅链接是否有效", false, code);
        }

        long declaredLength = conn.getContentLengthLong();
        if (declaredLength > maxBytes) {
          throw new FetchException("订阅内容超过 16 MB 大小限制", false, code);
        }

        String contentEncoding = conn.getContentEncoding();
        String contentType = conn.getContentType();
        byte[] body;
        try (InputStream rawIn = conn.getInputStream();
            InputStream in =
                contentEncoding != null && "gzip".equalsIgnoreCase(contentEncoding.trim())
                    ? new GZIPInputStream(rawIn)
                    : rawIn) {
          body = readBounded(request, in, maxBytes);
        }
        if (body.length == 0) {
          throw new FetchException("订阅服务器返回内容为空，请检查链接是否过期", false, code);
        }
        if (looksLikeHtmlDocument(body, contentType)) {
          throw new FetchException(
              "订阅链接返回了网页（HTML）而非节点配置，请确认链接有效或已通过验证",
              false,
              code);
        }
        return body;
      } catch (FetchException known) {
        throw known;
      } catch (IOException error) {
        FetchException failure = classifyTransportError(error);
        if (code > 0) throw new FetchException(failure.getMessage(), false, code);
        throw failure;
      } finally {
        if (conn != null) disconnect(conn);
        request.active = null;
      }
    }
    throw new FetchException("订阅链接重定向次数过多，请检查订阅地址", false);
  }

  static boolean isRedirect(int code) {
    return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
  }

  static String resolveRedirectTarget(String currentUrl, String location, boolean forbidHttpDowngrade) {
    if (location == null) return "";
    String cleanLocation = NetworkRoutePolicy.stripNoise(location);
    if (cleanLocation.isEmpty()) return "";
    try {
      URI base = new URI(currentUrl);
      URI resolved = base.resolve(cleanLocation);
      String normalized = NetworkRoutePolicy.normalizeSubscriptionUrl(resolved.toString());
      if (normalized.isEmpty()) return "";
      if (forbidHttpDowngrade && normalized.startsWith("http://")) {
        return "";
      }
      return normalized;
    } catch (Exception invalid) {
      return "";
    }
  }

  private static byte[] readBounded(Request request, InputStream in, int maxBytes) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    int total = 0;
    while (true) {
      request.remainingNanos();
      int count = in.read(buf);
      if (count < 0) break;
      if (count == 0) continue;
      total += count;
      if (total > maxBytes) {
        throw new FetchException("订阅内容超过 16 MB 大小限制", false);
      }
      out.write(buf, 0, count);
    }
    return out.toByteArray();
  }

  static boolean looksLikeHtmlDocument(byte[] bytes, String contentType) {
    if (bytes == null || bytes.length == 0) return false;
    int previewLen = Math.min(bytes.length, 4096);
    String head = new String(bytes, 0, previewLen, StandardCharsets.UTF_8);
    if (head.startsWith("\uFEFF")) head = head.substring(1);
    String trimmed = head.trim().toLowerCase(Locale.ROOT);
    boolean htmlPrefix =
        trimmed.startsWith("<!doctype html")
            || trimmed.startsWith("<html")
            || trimmed.startsWith("<!--") && trimmed.contains("<html");
    if (!htmlPrefix) return false;
    // Never misclassify a YAML config that somehow starts strangely if it actually has proxies:
    return !trimmed.contains("\nproxies:") && !trimmed.startsWith("proxies:");
  }

  static FetchException classifyTransportError(Throwable error) {
    Throwable root = unwrap(error);
    if (root instanceof OutOfMemoryError) {
      return new FetchException("订阅下载内存不足，请关闭其他应用后重试", false);
    }
    if (root instanceof LinkageError) {
      return new FetchException("订阅下载组件不可用，请更新应用", false);
    }
    if (root instanceof ZipException) {
      return new FetchException("订阅压缩内容损坏，请检查订阅链接", false);
    }
    if (root instanceof SocketTimeoutException) {
      return new FetchException("订阅服务器连接超时，请检查网络或开启 VPN 后重试", true);
    }
    if (root instanceof UnknownHostException) {
      return new FetchException("订阅地址域名无法解析，请检查网络或 DNS", true);
    }
    if (root instanceof SSLException) {
      return new FetchException("订阅 HTTPS 证书或安全连接失败，请检查系统时间或网络", true);
    }
    if (root instanceof ConnectException
        || root instanceof NoRouteToHostException
        || root instanceof BindException) {
      return new FetchException("无法连接订阅服务器，请检查网络、端口或开启 VPN 后重试", true);
    }
    if (root instanceof EOFException || root instanceof ProtocolException) {
      return new FetchException("订阅传输异常中断，请检查网络后重试", true);
    }
    return new FetchException("订阅下载失败，请检查网络或开启 VPN 后重试", error instanceof IOException);
  }

  private static Throwable unwrap(Throwable error) {
    Throwable cur = error;
    for (int i = 0; i < 8 && cur != null && cur.getCause() != null && cur.getCause() != cur; i++) {
      if (cur instanceof LinkageError
          || cur instanceof OutOfMemoryError
          || cur instanceof SocketTimeoutException
          || cur instanceof UnknownHostException
          || cur instanceof SSLException
          || cur instanceof ConnectException
          || cur instanceof NoRouteToHostException) {
        return cur;
      }
      cur = cur.getCause();
    }
    return cur;
  }

  /**
   * Maps raw Mihomo provider parser errors (from PUT /providers/proxies/Subscription) into
   * leak-free, actionable Chinese diagnostics without ever echoing URLs, hosts, or credentials.
   */
  static String classifyProviderError(String rawMihomoError) {
    if (rawMihomoError == null || rawMihomoError.trim().isEmpty()) {
      return "订阅未读到可用节点，请确认它是 Clash / Mihomo 订阅链接";
    }
    String lower = rawMihomoError.toLowerCase(Locale.ROOT);
    if (lower.contains("must have a `proxies` field")
        || (lower.contains("proxies") && lower.contains("field"))) {
      return "订阅缺少 Clash / Mihomo 节点列表（proxies），请确认导入的是 Clash 订阅链接";
    }
    if (lower.contains("doesn't have any proxy") || lower.contains("doesn't match any proxy")) {
      return "订阅内没有可用节点，请检查订阅内容或联系机场更新";
    }
    if (lower.contains("invalid reality") || lower.contains("fail to create reality")) {
      return "订阅中 VLESS Reality 节点参数无效，无法解析";
    }
    if (lower.contains("unsupport proxy type") || lower.contains("unsupported proxy")) {
      return "订阅包含当前内核暂不支持的代理协议类型";
    }
    if (lower.contains("unsupported xtls flow") || lower.contains("unknown obfs type")) {
      return "订阅包含当前内核暂不支持的传输或混淆参数";
    }
    if (lower.contains("invalid port") || lower.contains("invalid range")) {
      return "订阅中存在无效的端口或端口范围配置";
    }
    if (lower.contains("ambiguous proxy fingerprint")) {
      return "订阅节点存在重复冲突字段（大小写/下划线别名），请整理后重试";
    }
    if (lower.contains("yaml:") || lower.contains("unmarshal")) {
      return "订阅 YAML 语法无法解析，请确认订阅链接返回的是 Clash / Mihomo 配置";
    }
    if (lower.contains("proxy ") && lower.contains(" error:")) {
      return "订阅中有节点参数格式异常，内核无法解析";
    }
    if (lower.contains("timeout") || lower.contains("deadline exceeded")) {
      return "订阅解析超时，请稍后重试";
    }
    return "订阅内容无法解析，请确认它是 Clash / Mihomo 订阅格式";
  }
}
