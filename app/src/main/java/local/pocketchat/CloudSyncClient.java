package local.pocketchat;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.net.*;
import java.security.*;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.*;
import org.json.*;

/** Android and host JVM share the same bounded, no-redirect object transport. */
final class CloudSyncClient {
  static final String PROVIDER_WEBDAV = "webdav", PROVIDER_S3 = "s3";
  static final String DEFAULT_PATH = "/lumapocket-sync/";
  private static final String SCHEMA = "lumapocket.cloud.v1";
  private static final String INDEX = "manifest.json", SNAPSHOT = "vault-snapshot.lpenv";
  private static final int LIMIT = LumaLinkProtocol.MAX_LPENV_DECOMPRESSED_BYTES;
  private static final int MAX_OBJECT = LIMIT + 1024 * 1024;
  private static final int TIMEOUT = 20000;
  private static final byte[] EMPTY = new byte[0];
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT)
      .withZone(ZoneOffset.UTC);

  static final class Config {
    final String provider, endpointUrl, basePath, passphrase, username, password;
    final String region, bucket, accessKeyId, secretAccessKey;
    final boolean autoSyncEnabled;

    Config(String provider, String endpointUrl, String basePath, String passphrase, String username,
        String password, String region, String bucket, String accessKeyId, String secretAccessKey) {
      this(provider, endpointUrl, basePath, passphrase, username, password, region, bucket, accessKeyId, secretAccessKey, false);
    }

    Config(String provider, String endpointUrl, String basePath, String passphrase, String username,
        String password, String region, String bucket, String accessKeyId, String secretAccessKey, boolean autoSyncEnabled) {
      this.autoSyncEnabled = autoSyncEnabled;
      this.provider = provider;
      this.endpointUrl = endpointUrl.trim().replaceAll("/+$", "");
      this.basePath = basePath.trim().isEmpty() ? DEFAULT_PATH : ("/" + basePath.trim() + "/").replaceAll("/+", "/");
      this.passphrase = passphrase;
      this.username = username.trim();
      this.password = password;
      this.region = region.trim().isEmpty() ? "auto" : region.trim();
      this.bucket = bucket.trim();
      this.accessKeyId = accessKeyId.trim();
      this.secretAccessKey = secretAccessKey;
    }
  }

  static final class Manifest {
    final String schema = SCHEMA, format = "age-v1";
    final String deviceName, snapshotSha256;
    final long updatedAtMs, sizeBytes;

    Manifest(long time, String name, String digest, long size) throws IOException {
      if (time < 0 || name == null || name.length() > 512 || !digest.matches("[a-f0-9]{64}")
          || size <= 0 || size > MAX_OBJECT) throw new IOException("Invalid manifest");
      updatedAtMs = time;
      deviceName = name;
      snapshotSha256 = digest;
      sizeBytes = size;
    }

    byte[] encode() {
      return J.obj("schema", schema, "updatedAtMs", updatedAtMs, "deviceName", deviceName,
          "snapshotSha256", snapshotSha256, "sizeBytes", sizeBytes, "format", format).toString().getBytes(UTF_8);
    }

    static Manifest decode(byte[] raw) throws IOException {
      JSONObject o = parse(raw);
      if (!SCHEMA.equals(o.opt("schema")) || !"age-v1".equals(o.opt("format"))
          || !(o.opt("deviceName") instanceof String) || !(o.opt("snapshotSha256") instanceof String)
          || !integer(o.opt("sizeBytes")) || !integer(o.opt("updatedAtMs"))) throw new IOException("Invalid manifest");
      return new Manifest(o.optLong("updatedAtMs"), o.optString("deviceName"),
          o.optString("snapshotSha256"), o.optLong("sizeBytes"));
    }

    private static boolean integer(Object n) { return n instanceof Integer || n instanceof Long; }
  }

  private static JSONObject parse(byte[] bytes) throws IOException {
    try {
      JSONTokener reader = new JSONTokener(new String(bytes, UTF_8));
      Object value = reader.nextValue();
      if (!(value instanceof JSONObject) || reader.nextClean() != 0) throw new IOException("Invalid JSON");
      return (JSONObject) value;
    } catch (JSONException invalid) {
      throw new IOException("Invalid JSON");
    }
  }

  private final Config config;
  private final boolean s3;
  private final String root, prefix;
  Manifest lastManifest;

  // Match the desktop's Unicode White_Space check. Never silently trim a secret.
  private static boolean edgeSpace(char c) {
    return Character.isSpaceChar(c) || (c >= '\t' && c <= '\r') || c == 0x85;
  }

  CloudSyncClient(Config c) throws IOException {
    config = c;
    s3 = PROVIDER_S3.equals(c.provider);
    URI uri;
    try { uri = new URI(c.endpointUrl); }
    catch (URISyntaxException invalid) { throw new IOException("Invalid endpoint"); }
    String host = uri.getHost();
    // Plain HTTP is reserved for local loopback.
    boolean local = "localhost".equals(host) || "127.0.0.1".equals(host);
    if (c.autoSyncEnabled && !"https".equals(uri.getScheme())) throw new IOException("HTTPS required");
    if (host == null || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
        || !("https".equals(uri.getScheme()) || (local && "http".equals(uri.getScheme())))
        || c.passphrase.isEmpty() || edgeSpace(c.passphrase.charAt(0))
        || edgeSpace(c.passphrase.charAt(c.passphrase.length() - 1)) || (!s3 && !PROVIDER_WEBDAV.equals(c.provider))
        || (s3 && (!c.bucket.matches("[a-zA-Z0-9][a-zA-Z0-9.-]*") || !c.region.matches("[a-z0-9-]+")
            || !c.accessKeyId.matches("[A-Za-z0-9_-]+") || c.secretAccessKey.isEmpty()))
        || (!s3 && (c.username.contains(":") || c.username.isEmpty() || c.password.isEmpty()))) {
      throw new IOException("Invalid configuration");
    }
    root = uri.getScheme() + "://" + uri.getRawAuthority() + path(uri.getPath()) + (s3 ? "/" + c.bucket : "");
    prefix = path(c.basePath) + "/";
  }

  private static String path(String value) throws IOException {
    StringBuilder result = new StringBuilder();
    for (String segment : value.split("/")) {
      if (".".equals(segment) || "..".equals(segment)) throw new IOException("Invalid path");
      if (!segment.isEmpty()) result.append('/').append(encode(segment));
    }
    return result.toString();
  }

  private static final String HEX = "0123456789abcdef";

  private static String encode(String value) {
    StringBuilder out = new StringBuilder();
    for (byte b : value.getBytes(UTF_8)) {
      int n = b & 255;
      if (n >= 'a' && n <= 'z' || n >= 'A' && n <= 'Z' || n >= '0' && n <= '9' || "-_.~".indexOf(n) >= 0) {
        out.append((char) n);
      } else {
        out.append('%').append(Character.toUpperCase(HEX.charAt(n >> 4)))
            .append(Character.toUpperCase(HEX.charAt(n & 15)));
      }
    }
    return out.toString();
  }

  private static String hex(byte[] bytes) {
    StringBuilder out = new StringBuilder(bytes.length * 2);
    for (byte b : bytes) out.append(HEX.charAt((b & 255) >> 4)).append(HEX.charAt(b & 15));
    return out.toString();
  }

  static String sha256(byte[] data) throws IOException {
    try { return hex(MessageDigest.getInstance("SHA-256").digest(data)); }
    catch (NoSuchAlgorithmException unavailable) { throw new IOException("SHA-256 unavailable"); }
  }

  private static byte[] hmac(byte[] key, String message) throws IOException {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac.doFinal(message.getBytes(UTF_8));
    } catch (GeneralSecurityException unavailable) {
      throw new IOException("HMAC unavailable");
    } finally { Arrays.fill(key, (byte) 0); }
  }

  static byte[] signingKey(String secret, String date, String region) throws IOException {
    return hmac(hmac(hmac(hmac(("AWS4" + secret).getBytes(UTF_8), date), region), "s3"), "aws4_request");
  }

  static final class Signature {
    final String canonical, stringToSign, authorization;
    Signature(String request, String input, String auth) {
      canonical = request;
      stringToSign = input;
      authorization = auth;
    }
  }

  /** The path is the already encoded raw path sent on the wire. Query keys and values are decoded. */
  static Signature signAwsV4(Config c, String method, String rawPath, Map<String, String> query,
      Map<String, String> headers) throws IOException {
    SortedMap<String, String> normalized = new TreeMap<>();
    for (Map.Entry<String, String> h : headers.entrySet()) {
      normalized.put(h.getKey().toLowerCase(Locale.ROOT), h.getValue().trim().replaceAll("\\s+", " "));
    }
    SortedMap<String, String> params = new TreeMap<>();
    for (Map.Entry<String, String> q : query.entrySet()) params.put(encode(q.getKey()), encode(q.getValue()));
    StringJoiner pairs = new StringJoiner("&");
    params.forEach((k, v) -> pairs.add(k + "=" + v));
    String names = String.join(";", normalized.keySet());
    StringBuilder lines = new StringBuilder();
    normalized.forEach((k, v) -> lines.append(k).append(':').append(v).append('\n'));
    String canonical = method + "\n" + rawPath + "\n" + pairs + "\n" + lines + "\n" + names
        + "\n" + normalized.get("x-amz-content-sha256");
    String stamp = normalized.get("x-amz-date"), date = stamp.substring(0, 8);
    String scope = date + "/" + c.region + "/s3/aws4_request";
    String input = "AWS4-HMAC-SHA256\n" + stamp + "\n" + scope + "\n" + sha256(canonical.getBytes(UTF_8));
    String signature = hex(hmac(signingKey(c.secretAccessKey, date, c.region), input));
    return new Signature(canonical, input, "AWS4-HMAC-SHA256 Credential=" + c.accessKeyId + "/" + scope
        + ", SignedHeaders=" + names + ", Signature=" + signature);
  }

  private String basic() {
    byte[] raw = (config.username + ":" + config.password).getBytes(UTF_8);
    try { return "Basic " + Base64.getEncoder().encodeToString(raw); }
    finally { Arrays.fill(raw, (byte) 0); }
  }

  private static String authority(URL url) {
    return url.getHost().toLowerCase(Locale.ROOT) +
        (url.getPort() < 0 || url.getPort() == url.getDefaultPort() ? "" : ":" + url.getPort());
  }

  // HttpURLConnection rejects DAV verbs. We need only the status, so request a single-use connection.
  private int dav(String method, String suffix) throws IOException {
    URL url = new URL(root + suffix);
    int port = url.getPort() < 0 ? url.getDefaultPort() : url.getPort();
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(url.getHost(), port), TIMEOUT);
      socket.setSoTimeout(TIMEOUT);
      Socket channel = socket;
      if ("https".equals(url.getProtocol())) {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket tls = (SSLSocket) factory.createSocket(socket, url.getHost(), port, true);
        SSLParameters params = tls.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        tls.setSSLParameters(params);
        tls.startHandshake();
        channel = tls;
      }
      try (Socket active = channel) {
        String request = method + " " + url.getPath() + " HTTP/1.1\r\nHost: " + authority(url)
            + "\r\nAuthorization: " + basic() + "\r\nDepth: 0\r\nConnection: close\r\nContent-Length: 0\r\n\r\n";
        active.getOutputStream().write(request.getBytes(UTF_8));
        BufferedInputStream in = new BufferedInputStream(active.getInputStream());
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < 1024; i++) {
          int ch = in.read();
          if (ch == '\n' && line.toString().matches("HTTP/1\\.[01] [0-9]{3} .*\\r")) {
            return Integer.parseInt(line.substring(9, 12));
          }
          if (ch < 0 || ch == '\n') break;
          line.append((char) ch);
        }
        throw new IOException("Invalid DAV response");
      }
    }
  }

  private byte[] request(String method, String object, byte[] payload, boolean allowMissing) throws IOException {
    URL url = new URL(root + prefix + object);
    HttpURLConnection connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
    try {
      connection.setConnectTimeout(TIMEOUT);
      connection.setReadTimeout(TIMEOUT);
      connection.setInstanceFollowRedirects(false);
      connection.setUseCaches(false);
      connection.setRequestMethod(method);
      connection.setRequestProperty("Accept-Encoding", "identity");
      if (s3) {
        String hash = sha256(payload), stamp = DATE.format(Instant.now());
        connection.setRequestProperty("x-amz-date", stamp);
        connection.setRequestProperty("x-amz-content-sha256", hash);
        Signature signature = signAwsV4(config, method, url.getPath(), Collections.emptyMap(),
            Map.of("host", authority(url), "x-amz-content-sha256", hash, "x-amz-date", stamp));
        connection.setRequestProperty("Authorization", signature.authorization);
      } else {
        connection.setRequestProperty("Authorization", basic());
      }
      if ("PUT".equals(method)) {
        connection.setRequestProperty("Content-Type", INDEX.equals(object) ? "application/json" : "application/octet-stream");
        connection.setDoOutput(true);
        connection.setFixedLengthStreamingMode(payload.length);
        try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
      }
      int status = connection.getResponseCode();
      if (allowMissing && status == 404) return null;
      if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
      if (!"GET".equals(method)) return EMPTY;
      try (InputStream in = connection.getInputStream()) {
        return J.read(in, INDEX.equals(object) ? 16384 : MAX_OBJECT);
      }
    } finally { connection.disconnect(); }
  }

  Manifest testConnection() throws IOException {
    if (s3) {
      if (request("HEAD", INDEX, EMPTY, true) == null) return null;
    } else {
      int status = dav("PROPFIND", prefix);
      if (status == 404) return null;
      if (status != 200 && status != 207) throw new IOException("DAV " + status);
    }
    byte[] info = request("GET", INDEX, EMPTY, true);
    return info == null ? null : Manifest.decode(info);
  }

  /** The phone only carries the sealed envelope. It never opens the inner account pool. */
  static JSONObject sealedPool(JSONObject bundle) throws IOException {
    if (!bundle.has("aiQuotaPool")) return null;
    JSONObject pool = bundle.optJSONObject("aiQuotaPool");
    if (pool == null || pool.length() != 2 || !"age-v1".equals(pool.opt("format"))
        || !(pool.opt("ciphertext") instanceof String)) throw new IOException("Unsupported encrypted pool");
    String encoded = pool.optString("ciphertext","");
    try {
      byte[] value = Base64.getDecoder().decode(encoded);
      if (!Base64.getEncoder().encodeToString(value).equals(encoded) || !AgeV1Codec.isAgeV1File(value))
        throw new IOException("Invalid encrypted pool");
      return pool;
    } catch (IllegalArgumentException invalid) { throw new IOException("Invalid encrypted pool"); }
  }

  Manifest uploadSnapshot(JSONObject bundle, String device) throws IOException {
    if (!LumaLinkProtocol.SCHEMA_BUNDLE_V2.equals(bundle.opt("schema"))) throw new IOException("Invalid bundle");
    byte[] index = request("GET", INDEX, EMPTY, true);
    JSONObject pool = sealedPool(bundle);
    if (index != null) {
      // An unknown format, stale manifest or wrong passphrase must never erase an existing backup.
      pool = sealedPool(downloadAndVerifySnapshot(Manifest.decode(index)));
    } else if (request("GET", SNAPSHOT, EMPTY, true) != null) {
      throw new IOException("Incomplete remote snapshot");
    }
    try {
      JSONObject outgoing = new JSONObject(bundle.toString());
      outgoing.put("aiQuotaPool", pool);
      bundle = outgoing;
    } catch (JSONException invalid) { throw new IOException("Invalid bundle"); }
    byte[] plain = bundle.toString().getBytes(UTF_8);
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    try (GZIPOutputStream gzip = new GZIPOutputStream(buffer)) {
      if (plain.length > LIMIT) throw new IOException("Bundle too large");
      gzip.write(plain);
    } finally { Arrays.fill(plain, (byte) 0); }
    byte[] compressed = buffer.toByteArray();
    char[] pass = config.passphrase.toCharArray();
    byte[] encrypted;
    try { encrypted = AgeV1Codec.encryptWithPassphrase(compressed, pass); }
    finally {
      Arrays.fill(pass, '\0');
      Arrays.fill(compressed, (byte) 0);
    }
    Manifest info = new Manifest(System.currentTimeMillis(), device, sha256(encrypted), encrypted.length);
    if (!s3) {
      for (int i = 1; i < prefix.length(); i++) {
        if (prefix.charAt(i) != '/') continue;
        String dir = prefix.substring(0, i + 1);
        int status = dav("MKCOL", dir);
        if (status == 201 || status == 405) continue;
        if (status == 301 || status == 409) {
          int probe = dav("PROPFIND", dir);
          if (probe == 200 || probe == 207) continue;
        }
        throw new IOException("DAV " + status);
      }
    }
    if (!Arrays.equals(index, request("GET", INDEX, EMPTY, true)))
      throw new IOException("Snapshot changed during upload");
    request("PUT", SNAPSHOT, encrypted, false);
    request("PUT", INDEX, info.encode(), false);
    return info;
  }

  JSONObject downloadAndVerifySnapshot() throws IOException {
    return downloadAndVerifySnapshot(Manifest.decode(request("GET", INDEX, EMPTY, false)));
  }

  private JSONObject downloadAndVerifySnapshot(Manifest info) throws IOException {
    byte[] encrypted = request("GET", SNAPSHOT, EMPTY, false);
    if (encrypted.length != info.sizeBytes || !sha256(encrypted).equals(info.snapshotSha256)) {
      throw new IOException("SHA-256 mismatch");
    }
    char[] pass = config.passphrase.toCharArray();
    byte[] compressed;
    try { compressed = AgeV1Codec.decryptWithPassphrase(encrypted, pass); }
    finally { Arrays.fill(pass, '\0'); }
    try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
      byte[] raw = J.read(gz, LIMIT);
      try {
        JSONObject bundle = parse(raw);
        if (!LumaLinkProtocol.SCHEMA_BUNDLE_V2.equals(bundle.opt("schema"))
            || bundle.optJSONArray("environments") == null) throw new IOException("Invalid bundle");
        sealedPool(bundle);
        lastManifest = info;
        return bundle;
      } finally { Arrays.fill(raw, (byte) 0); }
    } finally { Arrays.fill(compressed, (byte) 0); }
  }
}
