package io.github.tonisoler.idaxshell.admin;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import es.idynamicsax.idax.service.mail.UserWelcomeEmailService;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.CommunicationTexts;
import io.github.tonisoler.idaxshell.communication.WelcomeLanguage;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * The Shell's welcome email. IDAX Core sends it once a LOCAL user's first credential is created (after commit, through
 * its own IdaxEmailService and SMTP settings); this replaces only the message: it is written in the language chosen
 * for the person when they were created (or the installation's default), names the configured product, links to
 * idax.mail.frontend-url and says where the Shell (or the front door configured) changes the password.
 */
@Service
@Primary
public class ShellWelcomeEmailService extends UserWelcomeEmailService {
  private final IdaxEmailService email;
  private final IdaxMailProperties mail;
  private final WelcomeEmailProperties welcome;
  private final CommunicationTexts texts;
  private final CommunicationLanguages languages;
  private final WelcomeLanguage welcomeLanguage;

  public ShellWelcomeEmailService(IdaxEmailService email, IdaxMailProperties mail, WelcomeEmailProperties welcome,
      CommunicationTexts texts, CommunicationLanguages languages, WelcomeLanguage welcomeLanguage) {
    super(email, mail);
    this.email = email; this.mail = mail; this.welcome = welcome;
    this.texts = texts; this.languages = languages; this.welcomeLanguage = welcomeLanguage;
  }

  @Override
  public boolean sendWelcomeEmail(String address, String displayName, String username, String temporaryPassword) {
    if (blank(address) || blank(username) || blank(temporaryPassword)) return false;
    String remembered = welcomeLanguage.take(username);
    String language = remembered == null ? languages.fallback() : remembered;
    return email.send(new IdaxEmailMessage(List.of(address.trim()), List.of(), recipients(mail.getUserWelcomeBcc()),
        subject(language), body(language, displayName, username, temporaryPassword), true, List.of()));
  }

  String subject(String language) { return texts.text(language, "welcome.subject", Map.of("product", welcome.productName())); }

  String body(String language, String displayName, String username, String temporaryPassword) {
    String product = escape(welcome.productName());
    String link = escape(loginUrl());
    String anchor = "<a href=\"%s\" style=\"color:%s\">%s</a>".formatted(link, welcome.accentColor(), link);
    String configuredHint = welcome.passwordHintFor(language);
    String hint = "<strong>" + escape(configuredHint != null ? configuredHint : texts.text(language, "welcome.passwordHint")) + "</strong>";
    String name = escape(blank(displayName) ? username : displayName.trim());
    return """
        <div style="font-family:Arial,sans-serif;color:#1f2a44;line-height:1.5">
          <h2 style="color:%s">%s</h2>
          <p>%s</p>
          <p>%s</p>
          <p><strong>%s:</strong> %s<br/>
             <strong>%s:</strong> %s</p>
          <p>%s</p>
          <p>%s</p>
          <p style="color:#5f6368;font-size:0.9em">%s</p>
        </div>
        """.formatted(welcome.accentColor(),
        line(language, "welcome.heading", Map.of("product", product)),
        line(language, "welcome.greeting", Map.of("name", name)),
        line(language, "welcome.created", Map.of("product", product)),
        line(language, "welcome.username", Map.of()), escape(username),
        line(language, "welcome.temporaryPassword", Map.of()), escape(temporaryPassword),
        line(language, "welcome.signIn", Map.of("link", anchor)),
        line(language, "welcome.changePassword", Map.of("hint", hint)),
        line(language, "welcome.automatic", Map.of()));
  }

  /** The translated sentence, escaped, with already-safe HTML values put in its placeholders. */
  private String line(String language, String key, Map<String, String> safeValues) {
    return fill(escape(texts.text(language, key)), safeValues);
  }

  private static String fill(String text, Map<String, String> values) {
    for (var entry : values.entrySet()) text = text.replace("{" + entry.getKey() + "}", entry.getValue());
    return text;
  }

  private String loginUrl() {
    String url = blank(mail.getFrontendUrl()) ? "http://localhost:3000" : mail.getFrontendUrl().trim();
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  private static List<String> recipients(String value) {
    return blank(value) ? List.of() : Arrays.stream(value.split("[;,]")).map(String::trim).filter(item -> !item.isEmpty()).toList();
  }

  private static String escape(String value) {
    return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;");
  }

  private static boolean blank(String value) { return value == null || value.isBlank(); }
}
