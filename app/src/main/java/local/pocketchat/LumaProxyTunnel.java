package local.pocketchat;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * Localhost-only ({@code 127.0.0.1:0}) HTTP/CONNECT proxy server exclusively for
 * {@link SyncedBrowserActivity}. Never touches local {@code slot 0..7} or {@code NetworkTransportService}.
 *
 * <p>Supports two upstream modes:
 * <ol>
 *   <li><b>PC Same-IP Tunnel (Default)</b>: forwards every outbound TCP connection over Iroh
 *       {@code /lumapocket/proxy/1} to LumaBrowse's {@code ProxyBridge} for the matching {@code syncUuid},
 *       giving the phone 100% identical exit IP as the desktop browser window.</li>
 *   <li><b>Synced Standard Proxy Fallback</b>: forwards to the environment's synced encrypted
 *       {@code HTTP/HTTPS} or {@code SOCKS5} proxy (injecting {@code Proxy-Authorization} / SOCKS5 RFC 1929
 *       username+password credentials locally without leaking them into Cefrium proxy rules).</li>
 * </ol>
 */
final class LumaProxyTunnel implements AutoCloseable {
  enum Mode { PC_TUNNEL, STANDARD_PROXY }

  interface Opener {
    ProxySessions.Remote open(String host, int port, ProxySessions.Session session) throws IOException;
  }
  private final Opener opener;
  private final Mode mode;
  private final String upstreamScheme;
  private final String upstreamHost;
  private final int upstreamPort;
  private final String upstreamUser;
  private final String upstreamPass;

  private final ServerSocket serverSocket;
  private final ProxySessions sessions;
  private final AtomicBoolean closed = new AtomicBoolean(false);

  static LumaProxyTunnel startPcTunnel(Opener opener) throws IOException {
    return startPcTunnel(opener, 120_000);
  }

  static LumaProxyTunnel startPcTunnel(Opener opener, long idleMillis) throws IOException {
    return new LumaProxyTunnel(opener, idleMillis, "", "", 0, "", "");
  }

  int activeCount() { return sessions.count(); }

  static LumaProxyTunnel startStandardProxy(JSONObject standardProxy) throws IOException {
    if (standardProxy == null) throw new IOException("No synced standard proxy configured");
    String scheme = standardProxy.optString("scheme", "http").trim().toLowerCase(Locale.ROOT);
    String host = standardProxy.optString("host", "").trim();
    int port = standardProxy.optInt("port", 0);
    String user = standardProxy.optString("username", "");
    String pass = standardProxy.optString("password", "");
    if (!java.util.Set.of("http","https","socks","socks5").contains(scheme))
      throw new IOException("不支持的代理协议");
    if (host.isEmpty() || port <= 0 || port > 65535) {
      throw new IOException("Invalid synced fallback proxy host or port");
    }
    return new LumaProxyTunnel(null, 120_000, scheme, host, port, user, pass);
  }

  private LumaProxyTunnel(Opener opener, long idleMillis,
      String upstreamScheme, String upstreamHost, int upstreamPort, String upstreamUser, String upstreamPass)
      throws IOException {
    this.opener = opener;
    this.mode = opener == null ? Mode.STANDARD_PROXY : Mode.PC_TUNNEL;
    this.upstreamScheme = upstreamScheme;
    this.upstreamHost = upstreamHost;
    this.upstreamPort = upstreamPort;
    this.upstreamUser = upstreamUser == null ? "" : upstreamUser;
    this.upstreamPass = upstreamPass == null ? "" : upstreamPass;

    serverSocket = new ServerSocket();
    sessions = new ProxySessions(16, idleMillis);
    try {
      serverSocket.setReuseAddress(true);
      serverSocket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 64);
      ProxySessions.daemon(this::acceptLoop, "luma-proxy-accept").start();
    } catch (IOException | RuntimeException failure) {
      close();
      throw failure;
    }
  }

  int localPort() {
    return serverSocket.getLocalPort();
  }

  Mode mode() {
    return mode;
  }

  String cefriumProxyRule() {
    return "http=127.0.0.1:" + localPort() + ";https=127.0.0.1:" + localPort();
  }

  private void acceptLoop() {
    while (!closed.get() && !serverSocket.isClosed()) {
      try {
        Socket client = serverSocket.accept();
        sessions.submit(client, this::handleClient);
      } catch (IOException e) {
        if (closed.get()) break;
      }
    }
  }

  private void handleClient(ProxySessions.Session session) throws Exception {
    Socket sock = session.client;
    sock.setTcpNoDelay(true);
    sock.setSoTimeout(30_000);
    BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 8192);
    OutputStream out = sock.getOutputStream();

    String requestLine = readLineCrLf(in);
    if (requestLine == null || requestLine.isEmpty()) return;
    String[] parts = requestLine.split(" ");
    if (parts.length < 3) {
      writeHttpError(out, "400 Bad Request");
      return;
    }
    String method = parts[0].toUpperCase(Locale.ROOT);
    String target = parts[1];
    String version = parts[2];

    ByteArrayOutputStream headersBuf = new ByteArrayOutputStream(512);
    String hostHeader = "";
    String line;
    int headerBytes = 0;
    while ((line = readLineCrLf(in)) != null && !line.isEmpty()) {
      headerBytes += line.length() + 2;
      if (headerBytes > 65536) throw new IOException("Headers too large");
      if (line.regionMatches(true, 0, "Host:", 0, 5)) {
        hostHeader = line.substring(5).trim();
      }
      if (!line.regionMatches(true, 0, "Proxy-Connection:", 0, 17)
          && !line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) {
        headersBuf.write(line.getBytes(StandardCharsets.ISO_8859_1));
        headersBuf.write('\r');
        headersBuf.write('\n');
      }
    }

    String destHost;
    int destPort;
    byte[] initialForwardBytes = null;

    if ("CONNECT".equals(method)) {
      HostPort hp = parseHostPort(target, 443);
      if (hp == null) {
        writeHttpError(out, "400 Bad Request");
        return;
      }
      destHost = hp.host;
      destPort = hp.port;
    } else {
      URI uri;
      try {
        uri = new URI(target);
      } catch (Exception bad) {
        writeHttpError(out, "400 Bad Request");
        return;
      }
      String h = uri.getHost();
      if (h == null || h.isEmpty()) {
        HostPort hp = parseHostPort(hostHeader, 80);
        if (hp == null) {
          writeHttpError(out, "400 Bad Request");
          return;
        }
        destHost = hp.host;
        destPort = hp.port;
      } else {
        destHost = h;
        destPort = uri.getPort() > 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
      }
      String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty()) ? "/" : uri.getRawPath();
      if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
      ByteArrayOutputStream reqOut = new ByteArrayOutputStream(512);
      reqOut.write((method + " " + path + " " + version + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
      reqOut.write(headersBuf.toByteArray());
      reqOut.write("Connection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
      initialForwardBytes = reqOut.toByteArray();
    }

    if (isBlockedLoopbackHost(destHost)) {
      writeHttpError(out, "403 Forbidden");
      return;
    }

    if (mode == Mode.PC_TUNNEL) {
      relayViaPcIroh(session, in, out, "CONNECT".equals(method), destHost, destPort, initialForwardBytes);
    } else {
      relayViaStandardProxy(session, in, out, "CONNECT".equals(method), destHost, destPort, initialForwardBytes);
    }
  }

  private void relayViaPcIroh(ProxySessions.Session session, InputStream clientIn, OutputStream clientOut,
      boolean isConnect, String host, int port, byte[] initialBytes) throws Exception {
    ProxySessions.Remote stream;
    try {
      stream = opener.open(host, port, session);
    } catch (IOException openErr) {
      writeHttpError(clientOut, "502 Bad Gateway");
      return;
    }
    if (isConnect) {
      clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
    } else if (initialBytes != null) {
      stream.writeAllBlocking(initialBytes);
    }
    session.relay(clientIn, clientOut, stream);
  }

  private void relayViaStandardProxy(ProxySessions.Session session, InputStream clientIn, OutputStream clientOut,
      boolean isConnect, String host, int port, byte[] initialBytes) throws Exception {
    Socket upstream = new Socket();
    session.attach(upstream);
    upstream.setSoTimeout(30_000);
    InputStream upIn;
    OutputStream upOut;
    try {
      upstream.setTcpNoDelay(true);
      upstream.connect(new InetSocketAddress(upstreamHost, upstreamPort), 15_000);
      if ("https".equals(upstreamScheme)) {
        var factory=(javax.net.ssl.SSLSocketFactory)javax.net.ssl.SSLSocketFactory.getDefault();
        var tls=(javax.net.ssl.SSLSocket)factory.createSocket(upstream,upstreamHost,upstreamPort,true);
        session.attach(tls);
        var params=tls.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        tls.setSSLParameters(params);
        tls.setSoTimeout(30000);
        tls.startHandshake();
        upstream=tls;
      }
      upIn = upstream.getInputStream();
      upOut = upstream.getOutputStream();

      if (upstreamScheme.startsWith("socks")) {
        performSocks5Connect(upIn, upOut, host, port);
        if (isConnect) {
          clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
          clientOut.flush();
        } else if (initialBytes != null) {
          upOut.write(initialBytes);
          upOut.flush();
        }
      } else {
        // HTTP upstream proxy
        StringBuilder connectReq = new StringBuilder();
        connectReq.append("CONNECT ").append(host).append(':').append(port).append(" HTTP/1.1\r\n");
        connectReq.append("Host: ").append(host).append(':').append(port).append("\r\n");
        if (!upstreamUser.isEmpty() || !upstreamPass.isEmpty()) {
          String b64 = Base64.getEncoder().encodeToString(
              (upstreamUser + ":" + upstreamPass).getBytes(StandardCharsets.UTF_8));
          connectReq.append("Proxy-Authorization: Basic ").append(b64).append("\r\n");
        }
        connectReq.append("\r\n");
        upOut.write(connectReq.toString().getBytes(StandardCharsets.ISO_8859_1));
        upOut.flush();
        BufferedInputStream upBuf = new BufferedInputStream(upIn, 8192);
        String status = readLineCrLf(upBuf);
        if (status == null || !status.contains(" 200")) {
          writeHttpError(clientOut, "502 Bad Gateway");
          return;
        }
        String hdr;
        while ((hdr = readLineCrLf(upBuf)) != null && !hdr.isEmpty()) { /* drain upstream headers */ }
        upIn = upBuf;
        if (isConnect) {
          clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
          clientOut.flush();
        } else if (initialBytes != null) {
          upOut.write(initialBytes);
          upOut.flush();
        }
      }

    } catch (IOException err) {
      writeHttpError(clientOut, "502 Bad Gateway");
      return;
    }
    upstream.setSoTimeout(0);
    session.relay(clientIn, clientOut, ProxySessions.tcp(upstream, upIn, upOut));
  }

  private void performSocks5Connect(InputStream in, OutputStream out, String host, int port) throws IOException {
    boolean useAuth = !upstreamUser.isEmpty() || !upstreamPass.isEmpty();
    if (useAuth) {
      out.write(new byte[]{0x05, 0x02, 0x00, 0x02});
    } else {
      out.write(new byte[]{0x05, 0x01, 0x00});
    }
    out.flush();
    byte[] greeting = readExactBytes(in, 2);
    if (greeting[0] != 0x05) throw new IOException("Invalid SOCKS5 version");
    if (greeting[1] == 0x02) {
      byte[] u = upstreamUser.getBytes(StandardCharsets.UTF_8);
      byte[] p = upstreamPass.getBytes(StandardCharsets.UTF_8);
      if (u.length > 255 || p.length > 255) throw new IOException("SOCKS5 credentials too long");
      ByteArrayOutputStream auth = new ByteArrayOutputStream(3 + u.length + p.length);
      auth.write(0x01);
      auth.write(u.length);
      auth.write(u);
      auth.write(p.length);
      auth.write(p);
      out.write(auth.toByteArray());
      out.flush();
      byte[] authResp = readExactBytes(in, 2);
      if (authResp[1] != 0x00) throw new IOException("SOCKS5 authentication failed");
    } else if (greeting[1] != 0x00) {
      throw new IOException("SOCKS5 method rejected");
    }

    byte[] hostBytes = host.getBytes(StandardCharsets.US_ASCII);
    if (hostBytes.length > 255) throw new IOException("Hostname too long for SOCKS5");
    ByteArrayOutputStream req = new ByteArrayOutputStream(7 + hostBytes.length);
    req.write(0x05);
    req.write(0x01); // CONNECT
    req.write(0x00);
    req.write(0x03); // DOMAINNAME
    req.write(hostBytes.length);
    req.write(hostBytes);
    req.write((port >>> 8) & 0xFF);
    req.write(port & 0xFF);
    out.write(req.toByteArray());
    out.flush();

    byte[] reply = readExactBytes(in, 4);
    if (reply[0] != 0x05 || reply[1] != 0x00) throw new IOException("SOCKS5 CONNECT failed: " + reply[1]);
    int atyp = reply[3] & 0xFF;
    if (atyp == 0x01) readExactBytes(in, 6);
    else if (atyp == 0x04) readExactBytes(in, 18);
    else if (atyp == 0x03) {
      int len = in.read();
      if (len < 0) throw new IOException("SOCKS5 EOF");
      readExactBytes(in, len + 2);
    }
  }

  private static byte[] readExactBytes(InputStream in, int len) throws IOException {
    byte[] b = new byte[len];
    int off = 0;
    while (off < len) {
      int n = in.read(b, off, len - off);
      if (n < 0) throw new IOException("Unexpected EOF");
      off += n;
    }
    return b;
  }

  private static String readLineCrLf(InputStream in) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
    int b;
    while ((b = in.read()) != -1) {
      if (b == '\n') break;
      if (b != '\r') baos.write(b);
      if (baos.size() > 8192) throw new IOException("Header line too long");
    }
    if (b == -1 && baos.size() == 0) return null;
    return baos.toString(StandardCharsets.ISO_8859_1.name());
  }

  private static void writeHttpError(OutputStream out, String status) throws IOException {
    out.write(("HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        .getBytes(StandardCharsets.US_ASCII));
    out.flush();
  }

  private static final class HostPort {
    final String host;
    final int port;
    HostPort(String host, int port) { this.host = host; this.port = port; }
  }

  private static HostPort parseHostPort(String raw, int defaultPort) {
    if (raw == null || raw.trim().isEmpty()) return null;
    String s = raw.trim();
    if (s.startsWith("[")) {
      int close = s.indexOf(']');
      if (close <= 1) return null;
      String h = s.substring(1, close);
      int port = defaultPort;
      if (close + 1 < s.length() && s.charAt(close + 1) == ':') {
        try { port = Integer.parseInt(s.substring(close + 2)); } catch (NumberFormatException e) { return null; }
      }
      return (port > 0 && port <= 65535) ? new HostPort(h, port) : null;
    }
    int colon = s.lastIndexOf(':');
    if (colon > 0) {
      String h = s.substring(0, colon);
      try {
        int port = Integer.parseInt(s.substring(colon + 1));
        return (!h.isEmpty() && port > 0 && port <= 65535) ? new HostPort(h, port) : null;
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return new HostPort(s, defaultPort);
  }

  private static boolean isBlockedLoopbackHost(String host) {
    String h = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
    return h.isEmpty() || "localhost".equals(h) || "127.0.0.1".equals(h)
        || "::1".equals(h) || "0.0.0.0".equals(h) || h.endsWith(".localhost");
  }

  @Override public void close() {
    if (!closed.compareAndSet(false, true)) return;
    try { serverSocket.close(); } catch (IOException ignored) {}
    sessions.close();
  }
}
