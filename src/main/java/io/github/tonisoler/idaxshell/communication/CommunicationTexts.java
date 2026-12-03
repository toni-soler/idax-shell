package io.github.tonisoler.idaxshell.communication;

import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import org.springframework.stereotype.Component;

/**
 * The words of everything the Shell sends to people, in each of the 12 IDAX languages:
 * {@code src/main/resources/i18n/communications_<language>.properties} (UTF-8; English is the base file). A new
 * communication adds its keys to all 12 files; {@code CommunicationTextsTest} keeps them complete.
 * Placeholders are {@code {name}}, replaced verbatim (no MessageFormat, so apostrophes need no escaping).
 */
@Component
public class CommunicationTexts {
  static final String BUNDLE = "i18n/communications";
  private static final ResourceBundle.Control NO_FALLBACK = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

  /** The text of {@code key} in {@code language} (an IDAX code), with each {@code {name}} replaced. */
  public String text(String language, String key, Map<String, String> values) {
    String text = raw(language, key);
    for (var entry : values.entrySet()) text = text.replace("{" + entry.getKey() + "}", entry.getValue() == null ? "" : entry.getValue());
    return text;
  }

  public String text(String language, String key) { return raw(language, key); }

  private static String raw(String language, String key) {
    try {
      return ResourceBundle.getBundle(BUNDLE, locale(language), NO_FALLBACK).getString(key);
    } catch (MissingResourceException missing) {
      return ResourceBundle.getBundle(BUNDLE, Locale.ROOT, NO_FALLBACK).getString(key);
    }
  }

  static Locale locale(String language) {
    String code = CommunicationLanguages.normalize(language);
    if (code == null || code.equals("en")) return Locale.ROOT;
    return code.equals("pt-BR") ? Locale.of("pt", "BR") : Locale.of(code);
  }
}
