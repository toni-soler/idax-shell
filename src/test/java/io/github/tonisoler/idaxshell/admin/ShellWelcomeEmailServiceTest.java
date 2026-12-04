package io.github.tonisoler.idaxshell.admin;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import es.idynamicsax.idax.service.me.UserPreferencesService;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.CommunicationTexts;
import io.github.tonisoler.idaxshell.communication.WelcomeLanguage;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ShellWelcomeEmailServiceTest {
  final IdaxEmailService email = mock(IdaxEmailService.class);
  final IdaxMailProperties mail = new IdaxMailProperties();
  final WelcomeLanguage welcomeLanguage = new WelcomeLanguage();

  ShellWelcomeEmailService service(WelcomeEmailProperties welcome) {
    return new ShellWelcomeEmailService(email, mail, welcome, new CommunicationTexts(),
        new CommunicationLanguages(mock(UserPreferencesService.class), mock(io.github.tonisoler.idaxshell.communication.MemberLanguageStore.class), "es"), welcomeLanguage);
  }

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
    assertTrue(body.contains("<strong>Mi cuenta → Cambiar contraseña</strong>"), body);
    assertTrue(body.contains("Hola Eva &lt;b&gt;,"), body);
    assertTrue(body.contains("Tmp&amp;Pass1"), body);
    assertFalse(body.contains("IDAX"), body);
  }

  @Test void isWrittenInTheLanguageChosenWhenThePersonWasCreated() {
    when(email.send(any())).thenReturn(true);
    welcomeLanguage.remember("local:ann@example", "en");
    service(new WelcomeEmailProperties("Example Market", null, "es=Mi perfil → Cambiar contraseña|en=My profile → Change password"))
        .sendWelcomeEmail("ann@example", "Ann", "ann@example", "Tmp1");
    var message = sent();
    assertEquals("Welcome to Example Market", message.subject());
    assertTrue(message.body().contains("Hello Ann,"), message.body());
    assertTrue(message.body().contains("Temporary password:"), message.body());
    assertTrue(message.body().contains("<strong>My profile → Change password</strong>"), message.body());
    assertFalse(message.body().contains("Contraseña"), message.body());
    assertNull(welcomeLanguage.take("ann@example"), "the language is used once");
  }

  @Test void everyLanguageHasItsOwnWordsAndTheShellsOwnPasswordPathWhenNoneIsConfigured() {
    when(email.send(any())).thenReturn(true);
    welcomeLanguage.remember("kai@example", "de");
    service(new WelcomeEmailProperties("Example", null, null)).sendWelcomeEmail("kai@example", "Kai", "kai@example", "Tmp1");
    var message = sent();
    assertEquals("Willkommen bei Example", message.subject());
    assertTrue(message.body().contains("Mein Konto (der Kreis mit deinem Anfangsbuchstaben) → Passwort ändern"), message.body());
  }

  @Test void withoutALanguageChosenTheInstallationDefaultIsUsed() {
    when(email.send(any())).thenReturn(true);
    service(new WelcomeEmailProperties("Example", null, null)).sendWelcomeEmail("bo@example", "Bo", "bo@example", "Tmp1");
    assertEquals("Bienvenido a Example", sent().subject());
  }

  @Test void defaultsAreTheShellsAndAColourThatIsNotAHexValueIsIgnored() {
    var defaults = new WelcomeEmailProperties(null, "red;background:url(x)", " ");
    assertEquals("IDAX", defaults.productName());
    assertEquals("#0f766e", defaults.accentColor());
    assertNull(defaults.passwordHintFor("es"));
  }

  @Test void aHintWithoutALanguagePrefixServesEveryLanguageNotListed() {
    var hints = new WelcomeEmailProperties(null, null, "Profile → Password|en-GB=My profile → Change password|xx=not a language");
    assertEquals("My profile → Change password", hints.passwordHintFor("en"));
    assertEquals("Profile → Password", hints.passwordHintFor("fr"));
  }

  @Test void sendsNothingWithoutAnAddressOrATemporaryPassword() {
    var service = service(new WelcomeEmailProperties(null, null, null));
    assertFalse(service.sendWelcomeEmail(" ", "Eva", "eva", "x"));
    assertFalse(service.sendWelcomeEmail("eva@example", "Eva", "eva", null));
    verifyNoInteractions(email);
  }
}
