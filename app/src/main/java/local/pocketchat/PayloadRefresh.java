package local.pocketchat;

import org.json.JSONObject;

/** Authorization for an ordinary refresh. A summary is a fetch hint, never a write grant. */
final class PayloadRefresh {
  private final String uuid, peer, token, owner;
  private final long minimumRevision;

  PayloadRefresh(String uuid, String peer, String owner, String token, long minimumRevision) {
    this.uuid = uuid;
    this.peer = peer;
    this.owner = owner;
    this.token = token;
    this.minimumRevision = minimumRevision;
  }

  boolean accepts(String currentOwner, String currentToken, long latestHint,
      JSONObject local, JSONObject incoming) {
    if (peer.isEmpty() || !owner.equals(currentOwner) || !token.equals(currentToken)
        || (!owner.isEmpty() && !owner.equals(peer))
        || incoming == null || !uuid.equals(incoming.opt("syncUuid"))) return false;
    long revision = counter(incoming.opt("revision"));
    long updated = counter(incoming.opt("updatedAtMs"));
    if (revision < Math.max(0, Math.max(minimumRevision, latestHint)) || updated < 0) return false;
    if (local == null) return true;
    // Missing timestamps must not be synthesized by normalization before this check.
    long previous = counter(local.opt("revision"));
    long time = counter(local.opt("updatedAtMs"));
    return uuid.equals(local.opt("syncUuid")) && previous >= 0 && time >= 0
        && revision >= previous && updated >= time && (revision > previous || updated > time);
  }

  private static long counter(Object value) {
    return value instanceof Long || value instanceof Integer ? ((Number) value).longValue() : -1;
  }
}
