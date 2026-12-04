package io.github.tonisoler.idaxshell.communication;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import es.idynamicsax.idax.service.me.UserPreferencesService;
import es.idynamicsax.idax.service.me.dto.UserPreferencesRequest;
import es.idynamicsax.idax.service.me.dto.UserPreferencesResponse;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Every communication exists in the 12 IDAX languages, and a person is written to in theirs. */
class CommunicationTextsTest {
  static Properties bundle(String language) throws Exception {
    String suffix = language.equals("en") ? "" : "_" + language.replace('-', '_');
    var stream = CommunicationTexts.class.getClassLoader().getResourceAsStream(CommunicationTexts.BUNDLE + suffix + ".properties");
    assertNotNull(stream, language);
    var properties = new Properties();
    try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) { properties.load(reader); }
    return properties;
  }

  @Test void everyLanguageHasEveryTextWithTheSamePlaceholders() throws Exception {
    Properties english = bundle("en");
    assertFalse(english.isEmpty());
    for (String language : CommunicationLanguages.SUPPORTED) {
      Properties texts = bundle(language);
      assertEquals(english.stringPropertyNames(), texts.stringPropertyNames(), language);
      for (String key : english.stringPropertyNames()) {
        String value = texts.getProperty(key);
        assertFalse(value.isBlank(), language + " " + key);
        for (String placeholder : new String[] {"{product}", "{name}", "{link}", "{hint}", "{admin}"})
          assertEquals(english.getProperty(key).contains(placeholder), value.contains(placeholder), language + " " + key + " " + placeholder);
      }
    }
  }

  @Test void readsEachLanguageAndFallsBackToEnglish() {
    var texts = new CommunicationTexts();
    assertEquals("Bienvenido a Market", texts.text("es", "welcome.subject", Map.of("product", "Market")));
    assertEquals("Boas-vindas a Market", texts.text("pt-BR", "welcome.subject", Map.of("product", "Market")));
    assertEquals("Market へようこそ", texts.text("jp", "welcome.subject", Map.of("product", "Market")));
    assertEquals("Welcome to Market", texts.text("en-GB", "welcome.subject", Map.of("product", "Market")));
    assertEquals("Welcome to Market", texts.text("xx", "welcome.subject", Map.of("product", "Market")));
    assertEquals("Seu usuário foi criado em M.", texts.text("pt-BR", "welcome.created", Map.of("product", "M")));
    assertEquals("S'ha creat el teu usuari a M.", texts.text("ca", "welcome.created", Map.of("product", "M")));
  }

  @Test void languageCodesAreTheIdaxOnes() {
    assertEquals("en", CommunicationLanguages.normalize("en-GB"));
    assertEquals("pt-BR", CommunicationLanguages.normalize("pt_br"));
    assertEquals("pt", CommunicationLanguages.normalize("pt-PT"));
    assertEquals("jp", CommunicationLanguages.normalize("ja-JP"));
    assertNull(CommunicationLanguages.normalize("xx"));
    assertNull(CommunicationLanguages.normalize(" "));
  }

  @Test void aPersonIsWrittenToInTheirLanguageOrTheInstallationDefault() {
    var store = mock(MemberLanguageStore.class);
    UUID tenant = UUID.randomUUID(), withOne = UUID.randomUUID(), without = UUID.randomUUID();
    when(store.of(tenant, withOne)).thenReturn("fr");
    when(store.ofTenant(tenant)).thenReturn(Map.of(withOne, "fr", without, "klingon"));
    var languages = new CommunicationLanguages(mock(UserPreferencesService.class), store, "en-GB");
    assertEquals("en", languages.fallback());
    assertEquals("fr", languages.of(tenant, withOne));
    assertEquals("en", languages.of(tenant, without));
    assertNull(languages.chosen(tenant, without));
    assertEquals(Map.of(withOne, "fr"), languages.chosenInTenant(tenant), "only valid codes are shown");

    languages.set(tenant, without, "de");
    verify(store).set(tenant, without, "de");
  }

  @Test void aPersonsOwnLanguageGoesThroughCoreAsThemselves() {
    var preferences = mock(UserPreferencesService.class);
    var me = new es.idynamicsax.idax.security.CurrentUser(UUID.randomUUID(), "me@x", UUID.randomUUID(), java.util.Set.of());
    var languages = new CommunicationLanguages(preferences, mock(MemberLanguageStore.class), "es");
    languages.set(me, "it");
    var request = ArgumentCaptor.forClass(UserPreferencesRequest.class);
    verify(preferences).update(eq(me), request.capture());
    assertEquals("it", request.getValue().defaultLanguage());
    assertNull(request.getValue().savedFilters(), "only the language is touched");
  }

  @Test void aLanguageRememberedForAWelcomeIsUsedOnceAndOnlyForThatThread() throws Exception {
    var welcome = new WelcomeLanguage();
    welcome.remember("local:Ana@X", "ca");
    var seenElsewhere = new java.util.concurrent.atomic.AtomicReference<String>("unset");
    Thread other = new Thread(() -> seenElsewhere.set(welcome.take("ana@x")));
    other.start(); other.join();
    assertNull(seenElsewhere.get());
    assertEquals("ca", welcome.take("ana@x"));
    assertNull(welcome.take("ana@x"));
  }

  static UserPreferencesResponse response(UUID tenant, UUID user, String language) {
    return new UserPreferencesResponse(tenant, user, null, null, language, null, 10, Map.of(), Map.of(), Map.of(), Map.of());
  }
}
