package io.github.tonisoler.idaxshell.admin;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.domain.AppUser;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.CommunicationTexts;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Tells a member, in their language, that an administrator reset their two-step verification and who did it, so an
 * unexpected reset never goes unnoticed. Sent only when mail is on (idax.mail.enabled); a delivery failure is logged
 * and never undoes the reset (the reset itself is always in the security audit log).
 */
@Component
public class MfaResetNotice {
  private static final Logger LOG = LoggerFactory.getLogger(MfaResetNotice.class);

  private final IdaxEmailService email;
  private final IdaxMailProperties mail;
  private final WelcomeEmailProperties brand;
  private final CommunicationTexts texts;
  private final CommunicationLanguages languages;

  public MfaResetNotice(IdaxEmailService email, IdaxMailProperties mail, WelcomeEmailProperties brand,
      CommunicationTexts texts, CommunicationLanguages languages) {
    this.email = email; this.mail = mail; this.brand = brand; this.texts = texts; this.languages = languages;
  }

  /** @return whether the email was handed to the mail server */
  public boolean send(UUID tenantId, AppUser member, String adminName) {
    if (!mail.isEnabled() || member.getEmail() == null || member.getEmail().isBlank()) return false;
    String language = languages.of(tenantId, member.getId());
    try {
      return email.send(new IdaxEmailMessage(List.of(member.getEmail().trim()), List.of(), List.of(),
          subject(language), body(language, member, adminName), true, List.of()));
    } catch (RuntimeException failed) {
      LOG.warn("Could not send the two-step verification reset notice to member {}", member.getId(), failed);
      return false;
    }
  }

  String subject(String language) { return texts.text(language, "mfaReset.subject", Map.of("product", brand.productName())); }

  String body(String language, AppUser member, String adminName) {
    String name = escape(member.getDisplayName() == null || member.getDisplayName().isBlank() ? member.getEmail() : member.getDisplayName());
    String product = escape(brand.productName());
    String link = escape(loginUrl());
    String anchor = "<a href=\"%s\" style=\"color:%s\">%s</a>".formatted(link, brand.accentColor(), link);
    return """
        <div style="font-family:Arial,sans-serif;color:#1f2a44;line-height:1.5">
          <h2 style="color:%s">%s</h2>
          <p>%s</p>
          <p>%s</p>
          <p>%s</p>
          <p><strong>%s</strong></p>
          <p style="color:#5f6368;font-size:0.9em">%s</p>
        </div>
        """.formatted(brand.accentColor(),
        line(language, "mfaReset.heading", Map.of("product", product)),
        line(language, "welcome.greeting", Map.of("name", name)),
        line(language, "mfaReset.what", Map.of("admin", "<strong>" + escape(adminName) + "</strong>", "product", product)),
        line(language, "mfaReset.next", Map.of("link", anchor)),
        line(language, "mfaReset.notYou", Map.of()),
        line(language, "welcome.automatic", Map.of()));
  }

  private String line(String language, String key, Map<String, String> safeValues) {
    String text = escape(texts.text(language, key));
    for (var entry : safeValues.entrySet()) text = text.replace("{" + entry.getKey() + "}", entry.getValue());
    return text;
  }

  private String loginUrl() {
    String url = mail.getFrontendUrl() == null || mail.getFrontendUrl().isBlank() ? "http://localhost:3000" : mail.getFrontendUrl().trim();
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  private static String escape(String value) {
    return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;");
  }
}
