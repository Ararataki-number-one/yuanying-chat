package local.pocketchat;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-JVM catalog of built-in AI homepage presets (Antigravity, ChatGPT, Claude, Gemini)
 * plus user-defined custom homepage shortcuts.
 */
final class BrowserHomePresets {
  static final String SETTING_CUSTOM_SITES = "customHomeSites";
  static final int MAX_CUSTOM_SITES = 8;
  static final int MAX_CUSTOM_NAME_LEN = 20;

  static final class Preset {
    final String id, label, subtitle, url, domain, glyph;
    final String[] aliasHosts;

    Preset(String id, String label, String subtitle, String url, String domain, String glyph, String... aliasHosts) {
      this.id = id;
      this.label = label;
      this.subtitle = subtitle;
      this.url = url;
      this.domain = domain;
      this.glyph = glyph;
      this.aliasHosts = aliasHosts == null ? new String[0] : aliasHosts;
    }

    boolean matchesHost(String normalizedHost) {
      if (normalizedHost == null || normalizedHost.isEmpty()) return false;
      if (normalizedHost.equals(domain) || normalizedHost.equals("www." + domain)) return true;
      for (String alias : aliasHosts) {
        if (normalizedHost.equals(alias) || normalizedHost.equals("www." + alias)) return true;
      }
      return false;
    }
  }

  static final class CustomSite {
    final String name, url;

    CustomSite(String name, String url) {
      this.name = name;
      this.url = url;
    }
  }

  static final Preset ANTIGRAVITY = new Preset(
      "antigravity", "反重力", "Google Antigravity",
      "https://antigravity.google/", "antigravity.google", "ai-antigravity");

  static final Preset CHATGPT = new Preset(
      "chatgpt", "ChatGPT", "OpenAI 官方网页",
      "https://chatgpt.com/", "chatgpt.com", "ai-chatgpt", "chat.openai.com");

  static final Preset CLAUDE = new Preset(
      "claude", "Claude", "Anthropic 官方网页",
      "https://claude.ai/", "claude.ai", "ai-claude");

  static final Preset GEMINI = new Preset(
      "gemini", "Gemini", "Google Gemini 网页",
      "https://gemini.google.com/", "gemini.google.com", "ai-gemini");

  static final Preset[] BUILT_IN = new Preset[] {
      ANTIGRAVITY, CHATGPT, CLAUDE, GEMINI
  };

  private BrowserHomePresets() {}

  /** Normalizes a homepage candidate strictly (no search fallback); returns empty string if invalid. */
  static String normalizeUrlOrEmpty(String input) {
    if (input == null) return "";
    String value = input.trim();
    if (value.isEmpty()) return "";
    for (int i = 0; i < value.length(); i++) {
      if (Character.isWhitespace(value.charAt(i)) || Character.isSpaceChar(value.charAt(i))) return "";
    }
    boolean explicit = value.matches("(?i)^https?://.*") || value.startsWith("//");
    if (!explicit && value.indexOf('.') < 0 && !value.startsWith("[")) return "";
    String candidate = value.startsWith("//") ? "https:" + value : (explicit ? value : "https://" + value);
    if (!BrowserAddressPolicy.allowed(candidate)) return "";
    try {
      return BrowserAddressPolicy.normalizeInput(candidate);
    } catch (IllegalArgumentException invalid) {
      return "";
    }
  }

  static String extractHost(String url) {
    if (url == null) return "";
    String normalized = normalizeUrlOrEmpty(url);
    if (normalized.isEmpty()) return "";
    try {
      URI u = new URI(normalized);
      String host = u.getHost();
      if (host == null || host.isEmpty()) return "";
      host = host.toLowerCase(Locale.ROOT);
      while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
      return host;
    } catch (Exception ignored) {
      return "";
    }
  }

  /** Matches a built-in preset by hostname (e.g., antigravity.google, chatgpt.com, claude.ai, gemini.google.com). */
  static Preset match(String url) {
    String host = extractHost(url);
    if (host.isEmpty()) return null;
    for (Preset preset : BUILT_IN) {
      if (preset.matchesHost(host)) return preset;
    }
    return null;
  }

  static boolean isBuiltIn(String url) {
    return match(url) != null;
  }

  /** Short human-readable host (strips leading www.). */
  static String hostLabel(String url) {
    String host = extractHost(url);
    if (host.isEmpty()) return "";
    if (host.startsWith("www.") && host.length() > 4) host = host.substring(4);
    return host;
  }

  /** Display label for badges, cards, and subtitles (e.g. "反重力", "ChatGPT", "Claude", "Gemini", or custom host). */
  static String label(String url) {
    return label(url, Collections.emptyList());
  }

  static String label(String url, List<CustomSite> customSites) {
    Preset preset = match(url);
    if (preset != null) return preset.label;
    String normalized = normalizeUrlOrEmpty(url);
    if (!normalized.isEmpty() && customSites != null) {
      for (CustomSite site : customSites) {
        if (site != null && normalized.equals(site.url)) return site.name;
      }
      String host = extractHost(normalized);
      for (CustomSite site : customSites) {
        if (site != null && !host.isEmpty() && host.equals(extractHost(site.url))) return site.name;
      }
    }
    String host = hostLabel(url);
    if (host.isEmpty()) return CHATGPT.label;
    return host.length() > 16 ? host.substring(0, 15) + "…" : host;
  }

  static String summary(String url, List<CustomSite> customSites) {
    Preset preset = match(url);
    if (preset != null) return preset.label + " · " + preset.domain;
    String host = hostLabel(url);
    String name = label(url, customSites);
    if (host.isEmpty()) return CHATGPT.label + " · " + CHATGPT.domain;
    return name.equalsIgnoreCase(host) ? ("自定义 · " + host) : (name + " · " + host);
  }

  static String sanitizeCustomName(String rawName, String fallbackUrl) {
    String clean = rawName == null ? "" : rawName.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim();
    if (clean.isEmpty()) {
      String host = hostLabel(fallbackUrl);
      clean = host.isEmpty() ? "自定义主页" : host;
    }
    if (clean.length() > MAX_CUSTOM_NAME_LEN) {
      clean = clean.substring(0, MAX_CUSTOM_NAME_LEN).trim();
    }
    return clean.isEmpty() ? "自定义主页" : clean;
  }

  /** Parses newline-delimited "name\turl" custom homepage records, ignoring malformed or built-in duplicates. */
  static List<CustomSite> parseCustomSites(String raw) {
    if (raw == null || raw.trim().isEmpty()) return new ArrayList<>();
    Map<String, CustomSite> dedup = new LinkedHashMap<>();
    String[] lines = raw.split("\\r?\\n");
    for (String line : lines) {
      if (line == null || line.trim().isEmpty()) continue;
      int tab = line.indexOf('\t');
      if (tab < 0) continue;
      String rawName = line.substring(0, tab);
      String rawUrl = line.substring(tab + 1);
      String url = normalizeUrlOrEmpty(rawUrl);
      if (url.isEmpty() || isBuiltIn(url)) continue;
      String name = sanitizeCustomName(rawName, url);
      dedup.put(url, new CustomSite(name, url));
      if (dedup.size() >= MAX_CUSTOM_SITES) break;
    }
    return new ArrayList<>(dedup.values());
  }

  static String serializeCustomSites(List<CustomSite> sites) {
    if (sites == null || sites.isEmpty()) return "";
    StringBuilder out = new StringBuilder();
    int count = 0;
    for (CustomSite site : sites) {
      if (site == null) continue;
      String url = normalizeUrlOrEmpty(site.url);
      if (url.isEmpty() || isBuiltIn(url)) continue;
      String name = sanitizeCustomName(site.name, url);
      if (count > 0) out.append('\n');
      out.append(name).append('\t').append(url);
      count++;
      if (count >= MAX_CUSTOM_SITES) break;
    }
    return out.toString();
  }

  /** Upserts a custom homepage site at the head of the list (capped at MAX_CUSTOM_SITES). */
  static List<CustomSite> upsertCustomSite(List<CustomSite> existing, String name, String urlInput) {
    String url = normalizeUrlOrEmpty(urlInput);
    if (url.isEmpty()) throw new IllegalArgumentException("请输入有效的 HTTP 或 HTTPS 网站地址");
    if (isBuiltIn(url)) throw new IllegalArgumentException("该网址已是内置预设主页，无需重复收藏");
    String cleanName = sanitizeCustomName(name, url);
    List<CustomSite> next = new ArrayList<>();
    next.add(new CustomSite(cleanName, url));
    if (existing != null) {
      for (CustomSite site : existing) {
        if (site == null || url.equals(site.url) || isBuiltIn(site.url)) continue;
        next.add(site);
        if (next.size() >= MAX_CUSTOM_SITES) break;
      }
    }
    return next;
  }

  static List<CustomSite> removeCustomSite(List<CustomSite> existing, String url) {
    List<CustomSite> next = new ArrayList<>();
    if (existing == null) return next;
    String normalized = normalizeUrlOrEmpty(url);
    for (CustomSite site : existing) {
      if (site == null) continue;
      if (!normalized.isEmpty() && normalized.equals(site.url)) continue;
      if (url != null && url.equals(site.url)) continue;
      next.add(site);
    }
    return next;
  }
}
