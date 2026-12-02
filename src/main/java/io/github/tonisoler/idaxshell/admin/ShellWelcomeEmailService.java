package io.github.tonisoler.idaxshell.admin;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import es.idynamicsax.idax.service.mail.UserWelcomeEmailService;
import java.util.Arrays;
import java.util.List;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * The Shell's welcome email. IDAX Core sends it once a LOCAL user's first credential is created (after commit, through
 * its own IdaxEmailService and SMTP settings); this replaces only the message, so it names the configured product,
 * links to idax.mail.frontend-url and says where the Shell (or the front door configured) changes the password.
 */
@Service
@Primary
public class ShellWelcomeEmailService extends UserWelcomeEmailService {
  private final IdaxEmailService email;
  private final IdaxMailProperties mail;
  private final WelcomeEmailProperties welcome;

  public ShellWelcomeEmailService(IdaxEmailService email, IdaxMailProperties mail, WelcomeEmailProperties welcome) {
    super(email, mail);
    this.email = email; this.mail = mail; this.welcome = welcome;
  }

  @Override
  public boolean sendWelcomeEmail(String address, String displayName, String username, String temporaryPassword) {
    if (blank(address) || blank(username) || blank(temporaryPassword)) return false;
    return email.send(new IdaxEmailMessage(List.of(address.trim()), List.of(), recipients(mail.getUserWelcomeBcc()),
        subject(), body(displayName, username, temporaryPassword), true, List.of()));
  }

  String subject() { return "Bienvenido a " + welcome.productName(); }

  String body(String displayName, String username, String temporaryPassword) {
    String product = escape(welcome.productName());
    String link = escape(loginUrl());
    return """
        <div style="font-family:Arial,sans-serif;color:#1f2a44;line-height:1.5">
          <h2 style="color:%s">Bienvenido a %s</h2>
          <p>Hola %s,</p>
          <p>Se ha creado tu usuario en %s.</p>
          <p><strong>Usuario:</strong> %s<br/>
             <strong>Contraseña temporal:</strong> %s</p>
          <p>Puedes entrar desde <a href="%s" style="color:%s">%s</a>.</p>
          <p>Por seguridad, cambia la contraseña temporal por una tuya en <strong>%s</strong>.</p>
          <p style="color:#5f6368;font-size:0.9em">Este mensaje se ha generado automáticamente. No respondas a este correo.</p>
        </div>
        """.formatted(welcome.accentColor(), product, escape(blank(displayName) ? username : displayName.trim()), product,
        escape(username), escape(temporaryPassword), link, welcome.accentColor(), link, escape(welcome.passwordHint()));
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
