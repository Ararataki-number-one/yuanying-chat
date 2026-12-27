package local.pocketchat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.json.*;

public final class Phase3SyncCloudTest {
  private static void check(boolean value, String what) {
    if (!value) throw new AssertionError(what);
  }

  public static void main(String[] args) throws Exception {
    JSONObject request = LumaLinkProtocol.buildPcControlParams("hot_swap_proxy", 4000000000L, "u", "proxy", null);
    check(request.length() == 5 && request.getLong("profileId") == 4000000000L
        && request.getString("syncUuid").equals("u") && request.getString("layout").equals("grid")
        && request.getString("action").equals("hot_swap_proxy") && request.getString("proxy").equals("proxy"), "control");
    JSONArray windows = new JSONArray().put(J.obj("running", true, "syncToPhone", true, "tabCount", 2))
        .put("invalid").put(new JSONObject());
    for (String key : List.of("profiles", "windows")) {
      var result = new LumaLinkProtocol.PcControlResult(J.obj(key, windows));
      check(result.totalCount == 2 && result.runningCount == 1 && result.profiles.get(0).tabCount == 2
          && result.profiles.get(0).syncToPhone, "profile fallback");
    }
    var status = J.obj("totalProfiles", 18, "totalCount", 7, "profiles", windows);
    check(new LumaLinkProtocol.PcControlResult(status).totalCount == 18, "desktop totalProfiles wins");
    check(new LumaLinkProtocol.PcControlResult(J.obj("totalCount", 7)).totalCount == 7, "legacy totalCount");
    var ack = new LumaLinkProtocol.PcControlResult(J.obj("message", "ok"));
    var snapshot = new LumaLinkProtocol.PcControlResult(status);
    check(new LumaLinkProtocol.PcControlResult(new JSONObject()).updatesWindows("status"), "empty status resets windows");
    for (String action : List.of("open_profile", "close_profile", "arrange_windows", "hot_swap_proxy", "close_all")) {
      check(!ack.updatesWindows(action), action + " preserves cached windows");
      check(snapshot.updatesWindows(action), action + " can update profiles");
    }
    var desktopApps = new JSONArray().put(J.obj("name", " Virtual Desktop ", "virtualDisplay", true))
        .put(J.obj("name", "LumaBrowse", "virtualDisplay", true)).put(new JSONObject()).put(JSONObject.NULL);
    check(new LumaLinkProtocol.ApolloCompanionInfo(J.obj("apps", desktopApps)).apps
        .equals(List.of("Virtual Desktop", "LumaBrowse")), "Apollo desktop app objects");
    check(new LumaLinkProtocol.ApolloCompanionInfo(J.obj("apps", new JSONArray().put(" Desktop ").put(" ")))
        .apps.equals(List.of("Desktop")), "Apollo legacy app strings");
    var info = new LumaLinkProtocol.ApolloCompanionInfo(J.obj("serviceName", "Apollo",
        "apps", new JSONArray().put("Desktop"), "virtualDisplayRecommended", true));
    check(info.httpPort == 47989 && info.httpsPort == 47984 && info.apps.equals(List.of("Desktop"))
        && info.virtualDisplayRecommended && LumaLinkProtocol.buildApolloInfoParams().length() == 0, "Apollo");
    String caps = LumaLinkProtocol.buildDeviceInfoResult("a", "b", "c").toString();
    check(caps.contains("pc_control") && caps.contains("cloud_sync_age") && caps.contains("apollo_companion"), "capabilities");
    check(LumaLinkProtocol.buildDeviceInfoResult("a", "b", null).getString("appVersion").equals("4.9.0"), "version");
    vector();
    roundTrip(false);
    roundTrip(true);
    System.out.println("[OK] Phase3SyncCloudTest RPC, AWS vector, WebDAV/S3, 46 fields, vault, workbench, tamper, wrong key");
  }

  private static void vector() throws Exception {
    // AWS S3 GET Object (Range), 24 May 2013, public documentation example.
    String sample = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY";
    var config = new CloudSyncClient.Config("s3", "", "", "", "", "", "us-east-1", "", "AKIA" + "IOSFODNN7EXAMPLE", sample);
    String hash = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
    var headers = Map.of("HOST", "examplebucket.s3.amazonaws.com", "Range", " bytes=0-9 ",
        "x-amz-content-sha256", hash, "x-amz-date", "20130524T000000Z");
    var s = CloudSyncClient.signAwsV4(config, "GET", "/test.txt", Map.of(), headers);
    String names = "host;range;x-amz-content-sha256;x-amz-date";
    check(s.canonical.equals("GET\n/test.txt\n\nhost:examplebucket.s3.amazonaws.com\nrange:bytes=0-9\nx-amz-content-sha256:"
        + hash + "\nx-amz-date:20130524T000000Z\n\n" + names + "\n" + hash), "canonical");
    check(s.stringToSign.equals("AWS4-HMAC-SHA256\n20130524T000000Z\n20130524/us-east-1/s3/aws4_request\n"
        + "7344ae5b7ee6c3e7e6b0fe0640412a37625d1fbfff95c48bbb2dc43964946972"), "string-to-sign");
    check(HexFormat.of().formatHex(CloudSyncClient.signingKey(sample, "20130524", "us-east-1"))
        .equals("dbb893acc010964918f1fd433add87c70e8b0db6be30c1fbeafefa5ec6ba8378"), "key");
    check(s.authorization.equals("AWS4-HMAC-SHA256 Credential=" + config.accessKeyId
        + "/20130524/us-east-1/s3/aws4_request, SignedHeaders=" + names + ", Signature="
        + "f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41"), "authorization");
    check(CloudSyncClient.signAwsV4(config, "GET", "/", Map.of("z", "+", "a", "a b"), headers)
        .canonical.contains("a=a%20b&z=%2B"), "encoded query");
  }

  private static void roundTrip(boolean s3) throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/dav/";
    String pass = UUID.randomUUID().toString();
    String provider = s3 ? "s3" : "webdav";
    var config = new CloudSyncClient.Config(provider, endpoint, "//sync/a b//", pass, "u", pass, "", "bucket", "key", pass);
    for (String invalid : List.of("", " " + pass, pass + "\t", "\u00a0" + pass, pass + "\u3000", pass + "\u0085")) {
      try {
        new CloudSyncClient(new CloudSyncClient.Config(provider, endpoint, "/", invalid, "u", pass, "", "bucket", "key", pass));
        throw new AssertionError("accepted invalid passphrase");
      } catch (IOException expected) { /* rejected before transport */ }
    }
    Map<String, byte[]> files = new ConcurrentHashMap<>();
    List<String> calls = Collections.synchronizedList(new ArrayList<>());
    server.createContext("/", http -> {
      try (http) {
        String method = http.getRequestMethod(), path = http.getRequestURI().getRawPath();
        byte[] body = http.getRequestBody().readAllBytes();
        var h = http.getRequestHeaders();
        String auth = h.getFirst("Authorization");
        if (s3) {
          String date = h.getFirst("x-amz-date");
          check(date.matches("[0-9]{8}T[0-9]{6}Z"), "date");
          String hash = CloudSyncClient.sha256(body);
          check(hash.equals(h.getFirst("x-amz-content-sha256")), "payload");
          check(auth.equals(CloudSyncClient.signAwsV4(config, method, path, Map.of(), Map.of(
              "host", h.getFirst("Host"), "x-amz-date", date, "x-amz-content-sha256", hash)).authorization), "signed");
        } else {
          check(auth.equals("Basic " + Base64.getEncoder().encodeToString(("u:" + pass).getBytes())), "basic");
        }
        calls.add(method);
        String name = path.substring(path.indexOf("a%20b/") + 6);
        if ("PROPFIND".equals(method)) {
          check("0".equals(h.getFirst("Depth")), "depth");
          http.sendResponseHeaders(207, -1);
        } else if ("MKCOL".equals(method)) {
          http.sendResponseHeaders(path.endsWith("sync/") ? 405 : 201, -1);
        } else {
          check(path.equals("/dav/" + (s3 ? "bucket/" : "") + "sync/a%20b/" + name), "path");
          if ("PUT".equals(method)) {
            check(!name.equals("manifest.json") || files.containsKey(CloudSyncClient.Manifest.decode(body).manifestPath), "publish last");
            files.put(name, body);
            http.sendResponseHeaders(200, -1);
          } else if (!files.containsKey(name)) http.sendResponseHeaders(404, -1);
          else if ("HEAD".equals(method)) http.sendResponseHeaders(200, -1);
          else {
            if (name.equals("manifest.json")) http.getResponseHeaders().set("ETag","\"fixture\"");
            http.sendResponseHeaders(200, 0);
            http.getResponseBody().write(files.get(name));
          }
        }
      }
    });
    server.start();
    try {
      CloudSyncClient client = new CloudSyncClient(config);
      check(client.testConnection() == null, "empty");
      JSONObject desktop = new JSONObject();
      for (int i = 0; i < 46; i++) desktop.put("field" + i, "指纹-" + i);
      JSONArray vault = new JSONArray().put(J.obj("id", "a", "username", "u")).put(J.obj("id", "b", "deleted", true));
      JSONObject env = J.obj("syncUuid", "u", "fingerprints", J.obj("desktop", desktop), "vault", vault);
      JSONObject board = J.obj("memos", new JSONArray().put(J.obj("id", "m")), "webTools",
          new JSONArray().put(J.obj("id", "t")), "cloudBookmarks", new JSONArray().put(J.obj("id", "c")));
      JSONObject bundle = J.obj("schema", "lumapocket.bundle.v2", "exportedAtMs", 123L,
          "environments", new JSONArray().put(env), "vault", vault, "workbench", board);
      client.uploadSnapshot(bundle, "Android");
      String snapshotPath = client.testConnection().snapshotPath;
      byte[] data = files.get(snapshotPath);
      check(AgeV1Codec.isAgeV1File(data) && client.testConnection().sizeBytes == data.length, "age");
      check(client.downloadAndVerifySnapshot().toString().equals(bundle.toString()), "lossless");
      try {
        new CloudSyncClient(new CloudSyncClient.Config(provider, endpoint, config.basePath, pass + "x",
            "u", pass, "", "bucket", "key", pass)).downloadAndVerifySnapshot();
        throw new AssertionError("wrong passphrase accepted");
      } catch (IOException expected) { check(!expected.getMessage().contains("SHA-256"), "passphrase"); }
      data[data.length / 2] ^= 1;
      try {
        client.downloadAndVerifySnapshot();
        throw new AssertionError("tamper accepted");
      } catch (IOException expected) { check("SHA-256 mismatch".equals(expected.getMessage()), "digest gate"); }
      byte[] broken = files.get(snapshotPath).clone();
      try {
        client.uploadSnapshot(bundle, "Android");
        throw new AssertionError("corrupt remote was overwritten");
      } catch (IOException expected) { check(Arrays.equals(broken,files.get(snapshotPath)), "remote retained"); }
      data[data.length / 2] ^= 1;
      try {
        new CloudSyncClient(new CloudSyncClient.Config(provider, endpoint, config.basePath, pass + "x",
            "u", pass, "", "bucket", "key", pass)).uploadSnapshot(bundle,"Android");
        throw new AssertionError("wrong passphrase overwrote snapshot");
      } catch (IOException expected) { check(Arrays.equals(data,files.get(snapshotPath)), "wrong key retained"); }
      files.put("vault-snapshot.lpenv", data);
      files.remove("manifest.json");
      try {
        client.uploadSnapshot(bundle,"Android");
        throw new AssertionError("orphan remote was overwritten");
      } catch (IOException expected) { check(!files.containsKey("manifest.json"), "orphan retained"); }
      files.clear();
      // Use a genuine opaque age envelope. Only the outer snapshot is opened by the Android client.
      String ciphertext = Base64.getEncoder().encodeToString(data);
      bundle.put("aiQuotaPool",J.obj("format","age-v1","ciphertext",ciphertext));
      client.uploadSnapshot(bundle, "Desktop");
      bundle.remove("aiQuotaPool");
      client.uploadSnapshot(bundle, "Android");
      JSONObject preserved = client.downloadAndVerifySnapshot().getJSONObject("aiQuotaPool");
      check(preserved.length() == 2 && ciphertext.equals(preserved.getString("ciphertext")), "AI envelope preserved");
      check(calls.containsAll(s3 ? List.of("HEAD", "GET", "PUT") : List.of("PROPFIND", "MKCOL", "GET", "PUT")), "verbs");
    } finally { server.stop(0); }
  }
}
