package local.pocketchat;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-JVM ticket registry for {@code /lumapocket/blob/1} bidirectional resumable file transfer.
 *
 * <p>Enforces fail-closed security gates:
 * <ul>
 *   <li>Every ticket is bound to a single trusted {@code allowedNodeId} (64-hex Ed25519 EndpointId).</li>
 *   <li>Tickets expire after {@link #DEFAULT_TTL_MS} (30 minutes) and are pruned automatically.</li>
 *   <li>Resume offsets are validated strictly within {@code 0 <= offset <= sizeBytes}.</li>
 * </ul>
 */
final class BlobTicketRegistry {
  static final long DEFAULT_TTL_MS = 30L * 60L * 1000L;
  static final int MAX_ACTIVE_TICKETS = 128;

  static final String ERR_NOT_FOUND = "ticket_not_found";
  static final String ERR_FORBIDDEN = "forbidden_peer";
  static final String ERR_EXPIRED = "ticket_expired";
  static final String ERR_INVALID_OFFSET = "invalid_offset";

  static final class Ticket {
    final String ticketId;
    final String fileName;
    final long sizeBytes;
    final String sha256;
    final String mime;
    final String allowedNodeId;
    final long expiresAtMs;
    /** Local file path or Android {@code content://} URI string. */
    final String sourceRef;

    Ticket(String ticketId, String fileName, long sizeBytes, String sha256, String mime,
        String allowedNodeId, long expiresAtMs, String sourceRef) {
      this.ticketId = ticketId;
      this.fileName = fileName;
      this.sizeBytes = Math.max(0L, sizeBytes);
      this.sha256 = sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT);
      this.mime = (mime == null || mime.trim().isEmpty()) ? "application/octet-stream" : mime.trim();
      this.allowedNodeId = allowedNodeId == null ? "" : allowedNodeId.trim().toLowerCase(Locale.ROOT);
      this.expiresAtMs = expiresAtMs;
      this.sourceRef = sourceRef == null ? "" : sourceRef;
    }
  }

  static final class AccessResult {
    final boolean ok;
    final Ticket ticket;
    final String errorCode;
    final String errorMessage;

    private AccessResult(boolean ok, Ticket ticket, String errorCode, String errorMessage) {
      this.ok = ok;
      this.ticket = ticket;
      this.errorCode = errorCode;
      this.errorMessage = errorMessage;
    }

    static AccessResult granted(Ticket t) {
      return new AccessResult(true, t, "", "");
    }

    static AccessResult denied(String code, String msg) {
      return new AccessResult(false, null, code, msg);
    }
  }

  private static final BlobTicketRegistry SHARED = new BlobTicketRegistry();
  private final ConcurrentHashMap<String, Ticket> tickets = new ConcurrentHashMap<>();

  static BlobTicketRegistry shared() {
    return SHARED;
  }

  Ticket issue(String fileName, long sizeBytes, String sha256, String mime,
      String allowedNodeId, String sourceRef) {
    return issue(UUID.randomUUID().toString(), fileName, sizeBytes, sha256, mime,
        allowedNodeId, System.currentTimeMillis() + DEFAULT_TTL_MS, sourceRef);
  }

  Ticket issue(String ticketId, String fileName, long sizeBytes, String sha256, String mime,
      String allowedNodeId, long expiresAtMs, String sourceRef) {
    pruneExpired(System.currentTimeMillis());
    if (tickets.size() >= MAX_ACTIVE_TICKETS) {
      // Evict earliest expiring ticket to bound memory.
      String oldestKey = null;
      long minExp = Long.MAX_VALUE;
      for (Map.Entry<String, Ticket> e : tickets.entrySet()) {
        if (e.getValue().expiresAtMs < minExp) {
          minExp = e.getValue().expiresAtMs;
          oldestKey = e.getKey();
        }
      }
      if (oldestKey != null) tickets.remove(oldestKey);
    }
    String cleanId = (ticketId == null || ticketId.trim().isEmpty())
        ? UUID.randomUUID().toString()
        : ticketId.trim();
    String safeName = DownloadFileFormat.safeName(fileName == null || fileName.trim().isEmpty() ? "file.bin" : fileName);
    Ticket ticket = new Ticket(cleanId, safeName, sizeBytes, sha256, mime, allowedNodeId, expiresAtMs, sourceRef);
    tickets.put(cleanId, ticket);
    return ticket;
  }

  AccessResult validateAccess(String ticketId, String remoteNodeId, long offset, long nowMs) {
    pruneExpired(nowMs);
    String cleanId = ticketId == null ? "" : ticketId.trim();
    if (cleanId.isEmpty()) {
      return AccessResult.denied(ERR_NOT_FOUND, "Missing blob ticketId");
    }
    Ticket t = tickets.get(cleanId);
    if (t == null) {
      return AccessResult.denied(ERR_NOT_FOUND, "Unknown or expired blob ticket");
    }
    if (nowMs > t.expiresAtMs) {
      tickets.remove(cleanId);
      return AccessResult.denied(ERR_EXPIRED, "Blob ticket has expired");
    }
    String caller = remoteNodeId == null ? "" : remoteNodeId.trim().toLowerCase(Locale.ROOT);
    if (t.allowedNodeId.isEmpty() || !t.allowedNodeId.equals(caller)) {
      return AccessResult.denied(ERR_FORBIDDEN, "Peer is not authorized for this blob ticket");
    }
    if (offset < 0L || offset > t.sizeBytes) {
      return AccessResult.denied(ERR_INVALID_OFFSET, "Requested offset out of range: " + offset);
    }
    return AccessResult.granted(t);
  }

  void revokePeer(String node) {
    tickets.forEach((id,t) -> { if(node.equals(t.allowedNodeId)) tickets.remove(id,t); });
  }

  void revoke(String ticketId) {
    if (ticketId != null) tickets.remove(ticketId.trim());
  }

  int pruneExpired(long nowMs) {
    int removed = 0;
    Iterator<Map.Entry<String, Ticket>> it = tickets.entrySet().iterator();
    while (it.hasNext()) {
      Map.Entry<String, Ticket> e = it.next();
      if (nowMs > e.getValue().expiresAtMs) {
        it.remove();
        removed++;
      }
    }
    return removed;
  }

  int activeCount() {
    return tickets.size();
  }
}
