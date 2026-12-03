package io.github.tonisoler.idaxshell.communication;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Carries the language chosen when a user is created to the welcome email. IDAX Core sends that email after the
 * transaction commits, on the same thread, knowing only the username; the language is remembered here for that
 * thread and forgotten when the transaction completes, whether the email went out or not.
 */
@Component
public class WelcomeLanguage {
  private final ThreadLocal<Map<String, String>> pending = new ThreadLocal<>();

  public void remember(String username, String language) {
    Map<String, String> languages = pending.get();
    if (languages == null) {
      languages = new HashMap<>();
      pending.set(languages);
      if (TransactionSynchronizationManager.isSynchronizationActive())
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
          @Override public void afterCompletion(int status) { pending.remove(); }
        });
    }
    languages.put(key(username), language);
  }

  /** The language remembered for this username on this thread; with a single user being created, that one's. */
  public String take(String username) {
    Map<String, String> languages = pending.get();
    if (languages == null || languages.isEmpty()) return null;
    String language = languages.remove(key(username));
    if (language == null && languages.size() == 1) language = languages.values().iterator().next();
    return language;
  }

  private static String key(String username) {
    if (username == null) return "";
    String trimmed = username.trim();
    if (trimmed.startsWith("local:")) trimmed = trimmed.substring("local:".length());
    return trimmed.toLowerCase(Locale.ROOT);
  }
}
