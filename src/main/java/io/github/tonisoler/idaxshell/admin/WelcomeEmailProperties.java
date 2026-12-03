package io.github.tonisoler.idaxshell.admin;

import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the welcome email a new LOCAL user receives presents the product it signs them into. The link is
 * idax.mail.frontend-url (IDAX Core); these only name the product, colour the heading and say where the temporary
 * password is changed, so an installation can point to its own front door (for instance a market built on the Shell).
 * The rest of the email is in the person's language (see CommunicationTexts).
 *
 * @param productName  shown in the subject and the heading
 * @param accentColor  heading colour, a #hex value; anything else falls back to the default
 * @param passwordHint where the person changes the temporary password, per language:
 *                     {@code es=Mi perfil → Cambiar contraseña|en=My profile → Change password|...}. A text without a
 *                     language prefix is used for any language not listed. Empty: the Shell's own "My account" path.
 */
@ConfigurationProperties("idax.shell.welcome-email")
public record WelcomeEmailProperties(String productName, String accentColor, String passwordHint) {
  static final String DEFAULT_PRODUCT = "IDAX";
  static final String DEFAULT_ACCENT = "#0f766e";
  private static final Pattern ENTRY = Pattern.compile("^\\s*([A-Za-z]{2}(?:[-_][A-Za-z]{2})?)\\s*=\\s*(.*)$", Pattern.DOTALL);

  public WelcomeEmailProperties {
    productName = blank(productName) ? DEFAULT_PRODUCT : productName.trim();
    accentColor = blank(accentColor) || !accentColor.trim().matches("#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}") ? DEFAULT_ACCENT : accentColor.trim();
    passwordHint = blank(passwordHint) ? null : passwordHint.trim();
  }

  /** The configured hint for {@code language}, or null to use the Shell's own (CommunicationTexts welcome.passwordHint). */
  public String passwordHintFor(String language) {
    Map<String, String> hints = hints();
    String hint = hints.get(CommunicationLanguages.normalize(language));
    return hint != null ? hint : hints.get("*");
  }

  Map<String, String> hints() {
    Map<String, String> hints = new LinkedHashMap<>();
    if (passwordHint == null) return hints;
    for (String entry : passwordHint.split("\\|")) {
      if (entry.isBlank()) continue;
      Matcher matcher = ENTRY.matcher(entry);
      String language = matcher.matches() ? CommunicationLanguages.normalize(matcher.group(1)) : null;
      if (language != null) {
        if (!matcher.group(2).isBlank()) hints.putIfAbsent(language, matcher.group(2).trim());
      } else {
        hints.putIfAbsent("*", entry.trim());
      }
    }
    return hints;
  }

  private static boolean blank(String value) { return value == null || value.isBlank(); }
}
