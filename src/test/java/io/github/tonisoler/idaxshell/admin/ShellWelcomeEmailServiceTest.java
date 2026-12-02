package io.github.tonisoler.idaxshell.admin;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ShellWelcomeEmailServiceTest {
  final IdaxEmailService email = mock(IdaxEmailService.class);
  final IdaxMailProperties mail = new IdaxMailProperties();

  ShellWelcomeEmailService service(WelcomeEmailProperties welcome) { return new ShellWelcomeEmailService(email, mail, welcome); }

  IdaxEmailMessage sent() {
    var captor = ArgumentCaptor.forClass(IdaxEmailMessage.class);
    verify(email).send(captor.capture());
    return captor.getValue();
  }

  @Test void namesTheConfiguredProductLinksToItsFrontDoorAndSaysWhereToChangeThePassword() {
    mail.setFrontendUrl("https://market.example/");
    mail.setUserWelcomeBcc("audit@example; ops@example");
    when(email.send(any())).thenReturn(true);
    assertTrue(service(new WelcomeEmailProperties("Example Market", "#1f4a2c", "Mi cuenta → Cambiar contraseña"))
        .sendWelcomeEmail(" eva@example ", "Eva <b>", "eva@example", "Tmp&Pass1"));
    var message = sent();
    assertEquals("Bienvenido a Example Market", message.subject());
    assertEquals(List.of("eva@example"), message.to());
    assertEquals(List.of("audit@example", "ops@example"), message.bcc());
    assertTrue(message.html());
    String body = message.body();
    assertTrue(body.contains("<h2 style=\"color:#1f4a2c\">Bienvenido a Example Market</h2>"), body);
    assertTrue(body.contains("href=\"https://market.example\""), body);
    assertTrue(body.contains("Mi cuenta → Cambiar contraseña"), body);
    assertTrue(body.contains("Hola Eva &lt;b&gt;,"), body);
    assertTrue(body.contains("Tmp&amp;Pass1"), body);
    assertFalse(body.contains("IDAX"), body);
  }

  @Test void defaultsAreTheShellsAndAColourThatIsNotAHexValueIsIgnored() {
    var defaults = new WelcomeEmailProperties(null, "red;background:url(x)", " ");
    assertEquals("IDAX", defaults.productName());
    assertEquals("#0f766e", defaults.accentColor());
    assertTrue(defaults.passwordHint().startsWith("Mi cuenta"));
  }

  @Test void sendsNothingWithoutAnAddressOrATemporaryPassword() {
    var service = service(new WelcomeEmailProperties(null, null, null));
    assertFalse(service.sendWelcomeEmail(" ", "Eva", "eva", "x"));
    assertFalse(service.sendWelcomeEmail("eva@example", "Eva", "eva", null));
    verifyNoInteractions(email);
  }
}
