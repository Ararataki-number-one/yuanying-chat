package local.pocketchat;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONObject;

final class CloudSyncStore {
  private static final String SLOT = "lumalink-cloud-sync";
  final CloudSyncClient.Config config;
  final long lastSyncAtMs;
  final String lastDirection, lastSummary;

  CloudSyncStore(CloudSyncClient.Config config, long time, String direction, String summary) {
    this.config = config;
    lastSyncAtMs = time;
    lastDirection = direction;
    lastSummary = summary;
  }

  static CloudSyncStore load(Context context) throws Exception {
    byte[] data = new SecretStore(Profiles.global(context)).get(SLOT);
    if (data == null) return null;
    try {
      JSONObject o = new JSONObject(new String(data, StandardCharsets.UTF_8));
      return new CloudSyncStore(new CloudSyncClient.Config(o.getString("provider"), o.getString("endpointUrl"),
          o.getString("basePath"), o.getString("passphrase"), o.getString("username"), o.getString("password"),
          o.getString("region"), o.getString("bucket"), o.getString("accessKeyId"), o.getString("secretAccessKey"),
          o.optBoolean("autoSyncEnabled", false)),
          o.getLong("lastSyncAtMs"), o.getString("lastDirection"), o.getString("lastSummary"));
    } finally { Arrays.fill(data, (byte) 0); }
  }

  void save(Context context) throws Exception {
    byte[] data = J.obj("provider", config.provider, "endpointUrl", config.endpointUrl,
        "basePath", config.basePath, "passphrase", new String(config.passphrase), "username", config.username,
        "password", new String(config.password),
        "autoSyncEnabled", config.autoSyncEnabled,
        "region", config.region, "bucket", config.bucket,
        "accessKeyId", config.accessKeyId, "secretAccessKey", new String(config.secretAccessKey),
        "lastSyncAtMs", lastSyncAtMs, "lastDirection", lastDirection, "lastSummary", lastSummary)
        .toString().getBytes(StandardCharsets.UTF_8);
    try { new SecretStore(Profiles.global(context)).put(SLOT, data); LinkSnapshots.cloudChanged(); }
    finally { Arrays.fill(data, (byte) 0); }
  }
}
