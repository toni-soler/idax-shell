package io.github.tonisoler.idaxshell.communication;

import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.me.UserPreferencesService;
import es.idynamicsax.idax.service.me.dto.UserPreferencesRequest;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * The language a person is written to in: the welcome email and every later communication. It is the IDAX Core
 * user preference {@code default_language} (per user and tenant), chosen by whoever creates the user and changed by
 * the person whenever they pick another language in the interface. Anything sent to a person without one uses
 * {@code idax.shell.communications.default-language}.
 */
@Service
public class CommunicationLanguages {
  /** The 12 IDAX languages (Japanese is "jp" in IDAX). */
  public static final List<String> SUPPORTED = List.of("es", "en", "ca", "eu", "gl", "de", "fr", "it", "pt", "pt-BR", "jp", "zh");

  private final UserPreferencesService preferences;
  private final MemberLanguageStore members;
  private final String fallback;

  public CommunicationLanguages(UserPreferencesService preferences, MemberLanguageStore members,
      @Value("${idax.shell.communications.default-language:es}") String fallback) {
    this.preferences = preferences;
    this.members = members;
    String normalized = normalize(fallback);
    this.fallback = normalized == null ? "es" : normalized;
  }

  /** An IDAX language code for a value such as "en-GB", "pt-br" or "ja"; null when blank or not one of the 12. */
  public static String normalize(String value) {
    if (value == null || value.isBlank()) return null;
    String tag = value.trim().replace('_', '-').toLowerCase(Locale.ROOT);
    if (tag.equals("pt-br") || tag.startsWith("pt-br-")) return "pt-BR";
    String base = tag.split("-", 2)[0];
    if (base.equals("ja")) base = "jp";
    return SUPPORTED.contains(base) ? base : null;
  }

  public String fallback() { return fallback; }

  /** The language chosen for this member in this tenant, or null when none was ever chosen. */
  public String chosen(UUID tenantId, UUID userId) {
    try {
      return normalize(members.of(tenantId, userId));
    } catch (RuntimeException unreadable) {
      return null;
    }
  }

  /** The language chosen by each member of the tenant who has one (for the users list). */
  public java.util.Map<UUID, String> chosenInTenant(UUID tenantId) {
    try {
      java.util.Map<UUID, String> chosen = new java.util.HashMap<>();
      members.ofTenant(tenantId).forEach((user, language) -> { String code = normalize(language); if (code != null) chosen.put(user, code); });
      return chosen;
    } catch (RuntimeException unreadable) {
      return java.util.Map.of();
    }
  }

  /** The language to write to this person in: theirs, or the installation's default. */
  public String of(UUID tenantId, UUID userId) {
    String chosen = chosen(tenantId, userId);
    return chosen == null ? fallback : chosen;
  }

  /**
   * Stores a member's language, chosen by an administrator, in the current transaction; {@code language} must
   * already be normalized. Call it as the last write of the request (see MemberLanguageStore).
   */
  public void set(UUID tenantId, UUID userId, String language) {
    members.set(tenantId, userId, language);
  }

  public String chosen(CurrentUser user) {
    try {
      return normalize(preferences.get(user).defaultLanguage());
    } catch (RuntimeException unreadable) {
      return null;
    }
  }

  public void set(CurrentUser user, String language) { preferences.update(user, request(language)); }

  private static UserPreferencesRequest request(String language) {
    return new UserPreferencesRequest(null, null, language, null, null, null, null, null, null);
  }
}
