package local.pocketchat;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;
import local.pocketchat.NativeNetwork.ExitCheckUnavailable;
import local.pocketchat.NativeNetwork.ExitMismatch;
import local.pocketchat.NativeNetwork.ExitRouteReceipt;
import org.json.JSONException;
import org.json.JSONObject;

/** Validates the bounded detector response and publishes only a still-current exit receipt. */
final class NetworkExitVerifier {
  private NetworkExitVerifier() {}

  private static final String OCTET = "(?:[01]?[0-9]?[0-9]|2[0-4][0-9]|25[0-5])";
  private static final Pattern IPV4 = Pattern.compile("(?:" + OCTET + "\\.){3}" + OCTET);
  private static final Pattern IPV6_CHARS = Pattern.compile("[0-9a-fA-F:]+");

  static boolean validExitIp(String ip) {
    if (ip.indexOf(':') < 0) return IPV4.matcher(ip).matches();
    if (!IPV6_CHARS.matcher(ip).matches()) return false;
    try {
      InetAddress.getByName(ip);
      return true;
    } catch (UnknownHostException invalid) {
      return false;
    }
  }

  static String exitResponse(InputStream in) throws IOException {
    byte[] buffer = new byte[4097];
    int used = 0;
    while (used < buffer.length) {
      int count = in.read(buffer, used, buffer.length - used);
      if (count < 0) return new String(buffer, 0, used, StandardCharsets.UTF_8);
      used += count;
    }
    throw new ExitCheckUnavailable("invalid-response", null);
  }

  static boolean exitTransportInterrupted(IOException failure) {
    boolean interrupted = false;
    Throwable cause = failure;
    for (int depth = 0; cause != null && depth < 8; depth++, cause = cause.getCause()) {
      if (cause instanceof InterruptedIOException || cause instanceof javax.net.ssl.SSLHandshakeException
          || cause instanceof javax.net.ssl.SSLPeerUnverifiedException
          || cause instanceof java.security.cert.CertificateException || cause instanceof UnknownHostException
          || cause instanceof ConnectException || cause instanceof NoRouteToHostException)
        return false;
      String message = cause.getMessage() == null ? "" : cause.getMessage().toLowerCase(Locale.ROOT);
      interrupted |= cause instanceof EOFException
          || (cause instanceof SocketException || cause instanceof javax.net.ssl.SSLException)
              && message.contains("connection reset")
          || message.startsWith("unexpected end of stream") || message.contains("unexpected eof");
    }
    return interrupted;
  }

  static String verifyExitRequest(NativeNetwork n) throws Exception {
    n.maintenanceCheck();
    ExitRouteReceipt attempted = n.exitRouteReceipt();
    HttpURLConnection c = n.openProbeConnection(n.exitCheckUrl(), n.proxyPort);
    n.track(c);
    c.setConnectTimeout(10000);
    c.setReadTimeout(10000);
    String ip;
    boolean reusable = false;
    try {
      int status = c.getResponseCode();
      if (status != 200) throw new ExitCheckUnavailable("http-" + status, null);
      try (InputStream in = c.getInputStream()) {
        try {
          ip = new JSONObject(exitResponse(in)).optString("ip");
        } catch (JSONException invalid) {
          throw new ExitCheckUnavailable("invalid-response", invalid);
        }
      }
      if (!validExitIp(ip)) throw new ExitCheckUnavailable("invalid-response", null);
      reusable = true;
    } catch (SocketTimeoutException timeout) {
      n.maintenanceCheck();
      if (Thread.currentThread().isInterrupted()) throw timeout;
      throw new ExitCheckUnavailable("timeout", timeout);
    } catch (IOException interrupted) {
      n.maintenanceCheck();
      if (Thread.currentThread().isInterrupted() || !exitTransportInterrupted(interrupted)) throw interrupted;
      throw new ExitCheckUnavailable("transport-reset-or-eof", interrupted);
    } finally {
      n.untrack(c);
      if (!reusable) c.disconnect();
    }
    n.maintenanceCheck();
    JSONObject state = n.transport == null ? null : n.transport.state;
    if (!attempted.matches(n, state)) throw new IOException("网络实例已变化，出口核验结果未应用");
    n.observedExitIp = ip;
    n.lastObserved = System.currentTimeMillis();
    String exitSource = n.settings == null ? "" : n.settings.optString("exitSource");
    if (NetworkRoutePolicy.requiresFixedExitPinning(exitSource)) {
      byte[] stored = n.secrets.get("exit-baseline");
      JSONObject old = stored == null ? new JSONObject() : J.parse(new String(stored, StandardCharsets.UTF_8));
      if (NetworkRoutePolicy.shouldRejectExitIpChange(
              exitSource, old.optString("fingerprint"), n.fingerprint, old.optString("ip"), ip)) {
        n.verifiedRoute = null;
        n.recoveryBlocked = true;
        if (n.exitIp.isEmpty()) n.exitIp = old.optString("ip");
        throw new ExitMismatch();
      }
      if (!n.fingerprint.equals(old.optString("fingerprint")))
        n.secrets.put("exit-baseline",
            J.obj("fingerprint", n.fingerprint, "ip", ip).toString().getBytes(StandardCharsets.UTF_8));
    }
    n.exitIp = ip;
    n.lastVerified = System.currentTimeMillis();
    n.verifiedRoute = attempted;
    n.admission = NetworkHealthPolicy.Admission.VERIFIED;
    n.exitCheckFailures = 0;
    n.nextExitCheckAt = 0;
    n.context.getSharedPreferences("chat", 0).edit().putString("lastGoodEntry", n.currentEntry).apply();
    n.scheduleProofRefresh(attempted);
    if (n.proxyPort > 0)
      NetworkRegion.lookupAsync(n.context, ip,
          new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", n.proxyPort)), n::routeChanged);
    return ip;
  }
}
