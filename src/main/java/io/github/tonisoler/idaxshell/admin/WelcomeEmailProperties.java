package io.github.tonisoler.idaxshell.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How the welcome email a new LOCAL user receives presents the product it signs them into. The link is
 * idax.mail.frontend-url (IDAX Core); these only name the product, colour the heading and say where the temporary
 * password is changed, so an installation can point to its own front door (for instance a market built on the Shell).
 *
 * @param productName  shown in the subject and the heading ("Bienvenido a ...")
 * @param accentColor  heading colour, a #hex value; anything else falls back to the default
 * @param passwordHint where the person changes the temporary password, as plain text
 */
@ConfigurationProperties("idax.shell.welcome-email")
public record WelcomeEmailProperties(String productName, String accentColor, String passwordHint) {
  static final String DEFAULT_PRODUCT = "IDAX";
  static final String DEFAULT_ACCENT = "#0f766e";
  static final String DEFAULT_HINT = "Mi cuenta (el círculo con tu inicial) → Cambiar contraseña";

  public WelcomeEmailProperties {
    productName = blank(productName) ? DEFAULT_PRODUCT : productName.trim();
    accentColor = blank(accentColor) || !accentColor.trim().matches("#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}") ? DEFAULT_ACCENT : accentColor.trim();
    passwordHint = blank(passwordHint) ? DEFAULT_HINT : passwordHint.trim();
  }

  private static boolean blank(String value) { return value == null || value.isBlank(); }
}
