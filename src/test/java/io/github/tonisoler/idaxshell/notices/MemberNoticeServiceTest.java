package io.github.tonisoler.idaxshell.notices;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.domain.AppUser;
import es.idynamicsax.idax.repository.AppUserRepository;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import es.idynamicsax.idax.service.me.UserPreferencesService;
import io.github.tonisoler.idaxshell.admin.WelcomeEmailProperties;
import io.github.tonisoler.idaxshell.auth.LocalAuthenticationService;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.CommunicationTexts;
import io.github.tonisoler.idaxshell.communication.MemberLanguageStore;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** A service emails a member of its own tenant, in the member's language, and learns nothing about them. */
class MemberNoticeServiceTest {
  final UUID tenant = UUID.randomUUID(), memberId = UUID.randomUUID();
  final AppUserRepository users = mock(AppUserRepository.class);
  final LocalAuthenticationService memberships = mock(LocalAuthenticationService.class);
  final IdaxEmailService email = mock(IdaxEmailService.class);
  final MemberLanguageStore store = mock(MemberLanguageStore.class);
  final IdaxMailProperties mail = new IdaxMailProperties();
  final MemberNoticeService service = new MemberNoticeService(users, memberships, email, mail,
      new WelcomeEmailProperties("Example Market", "#1f4a2c", null), new CommunicationTexts(),
      new CommunicationLanguages(mock(UserPreferencesService.class), store, "es"),
      new MemberNoticeProperties(List.of("https://market.example/", "")));
  final CurrentUser caller = new CurrentUser(UUID.randomUUID(), "market-notices", tenant, Set.of(MemberNoticeService.PERMISSION));
  final AppUser member = AppUser.builder().id(memberId).email("ann@x").displayName("Ann <A>").isActive(true).build();

  @BeforeEach void aMemberOfTheCallersTenantWithMailOn() {
    when(users.findById(memberId)).thenReturn(Optional.of(member));
    when(memberships.isActiveMember(memberId, tenant)).thenReturn(true);
    when(store.of(tenant, memberId)).thenReturn("es");
    when(email.send(any())).thenReturn(true);
    mail.setEnabled(true);
  }

  MemberNoticeRequest notice(String link, Map<String, MemberNoticeRequest.Text> texts) {
    return new MemberNoticeRequest(memberId, "en", texts, link);
  }

  Map<String, MemberNoticeRequest.Text> englishAndSpanish() {
    return Map.of(
        "en", new MemberNoticeRequest.Text("Your month ends soon", "Renewal due", "Line one\n\nLine <two>", "Open"),
        "es", new MemberNoticeRequest.Text("Tu mes acaba pronto", "Renovación pendiente", "Línea uno\n\nLínea <dos>", "Abrir"));
  }

  IdaxEmailMessage sent() {
    ArgumentCaptor<IdaxEmailMessage> message = ArgumentCaptor.forClass(IdaxEmailMessage.class);
    verify(email).send(message.capture());
    return message.getValue();
  }

  static HttpStatus status(Runnable call) {
    return (HttpStatus) assertThrows(ResponseStatusException.class, call::run).getStatusCode();
  }

  static String reason(Runnable call) { return assertThrows(ResponseStatusException.class, call::run).getReason(); }

  @Test void writesInTheMembersLanguageEscapedAndWithTheAllowedLink() {
    MemberNoticeResult result = service.send(caller, notice("https://market.example/#/agreements", englishAndSpanish()));
    assertEquals(new MemberNoticeResult(true, "SENT", "es"), result);
    IdaxEmailMessage message = sent();
    assertEquals(List.of("ann@x"), message.to());
    assertEquals("Tu mes acaba pronto", message.subject());
    assertTrue(message.body().contains("Renovación pendiente"));
    assertTrue(message.body().contains("Ann &lt;A&gt;"));
    assertTrue(message.body().contains("<p>Línea uno</p>"));
    assertTrue(message.body().contains("<p>Línea &lt;dos&gt;</p>"));
    assertTrue(message.body().contains("href=\"https://market.example/#/agreements\""));
    assertTrue(message.body().contains(">Abrir</a>"));
  }

  @Test void aLanguageNotWrittenFallsBackToTheDefaultAndPortugueseFormsStandInForEachOther() {
    when(store.of(tenant, memberId)).thenReturn("de");
    assertEquals("en", service.send(caller, notice(null, englishAndSpanish())).language());
    assertFalse(sent().body().contains("<a "));
    var portuguese = Map.of("pt-BR", new MemberNoticeRequest.Text("s", "h", "b", null));
    assertEquals("pt-BR", MemberNoticeService.pick("pt", portuguese, "en"));
  }

  @Test void onlyAServiceHoldingThePermissionMaySend() {
    CurrentUser person = new CurrentUser(UUID.randomUUID(), "boss@x", tenant, true, Set.of(MemberNoticeService.PERMISSION));
    assertEquals("SERVICE_ONLY", reason(() -> service.send(person, notice(null, englishAndSpanish()))));
    assertEquals("SERVICE_ONLY", reason(() -> service.send(null, notice(null, englishAndSpanish()))));
    CurrentUser other = new CurrentUser(UUID.randomUUID(), "other", tenant, Set.of("shell.something-else"));
    assertEquals("PERMISSION_DENIED", reason(() -> service.send(other, notice(null, englishAndSpanish()))));
    verifyNoInteractions(email);
  }

  @Test void someoneOutsideTheTenantIsNotFound() {
    when(memberships.isActiveMember(memberId, tenant)).thenReturn(false);
    assertEquals(HttpStatus.NOT_FOUND, status(() -> service.send(caller, notice(null, englishAndSpanish()))));
    when(users.findById(memberId)).thenReturn(Optional.empty());
    assertEquals("MEMBER_NOT_FOUND", reason(() -> service.send(caller, notice(null, englishAndSpanish()))));
    verifyNoInteractions(email);
  }

  @Test void linksMayOnlyPointToAListedOrigin() {
    for (String link : List.of("https://evil.example/#/agreements", "http://market.example/", "https://market.example.evil/",
        "https://user@market.example/", "javascript:alert(1)", "https://market.example:8443/")) {
      assertEquals("LINK_NOT_ALLOWED", reason(() -> service.send(caller, notice(link, englishAndSpanish()))), link);
    }
    verifyNoInteractions(email);
  }

  @Test void malformedNoticesAreRefused() {
    var blankBody = Map.of("en", new MemberNoticeRequest.Text("s", "h", " ", null));
    var unknownLanguage = Map.of("en", new MemberNoticeRequest.Text("s", "h", "b", null), "xx", new MemberNoticeRequest.Text("s", "h", "b", null));
    var longSubject = Map.of("en", new MemberNoticeRequest.Text("s".repeat(161), "h", "b", null));
    for (var texts : List.of(blankBody, unknownLanguage, longSubject))
      assertEquals("INVALID_NOTICE", reason(() -> service.send(caller, notice(null, texts))));
    assertEquals("INVALID_NOTICE", reason(() -> service.send(caller, null)));
    var noDefault = new MemberNoticeRequest(memberId, "fr", englishAndSpanish(), null);
    assertEquals("INVALID_DEFAULT_LANGUAGE", reason(() -> service.send(caller, noDefault)));
  }

  @Test void withoutMailOrAddressNothingIsSentAndTheServiceIsToldWhy() {
    mail.setEnabled(false);
    assertEquals("MAIL_DISABLED", service.send(caller, notice(null, englishAndSpanish())).outcome());
    mail.setEnabled(true);
    when(users.findById(memberId)).thenReturn(Optional.of(AppUser.builder().id(memberId).build()));
    assertEquals("NO_EMAIL", service.send(caller, notice(null, englishAndSpanish())).outcome());
    verifyNoInteractions(email);
    when(users.findById(memberId)).thenReturn(Optional.of(member));
    when(email.send(any())).thenThrow(new IllegalStateException("smtp down"));
    assertEquals(new MemberNoticeResult(false, "DELIVERY_FAILED", "es"), service.send(caller, notice(null, englishAndSpanish())));
  }
}
