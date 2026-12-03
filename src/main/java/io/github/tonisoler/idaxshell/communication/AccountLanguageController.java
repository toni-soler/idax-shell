package io.github.tonisoler.idaxshell.communication;

import es.idynamicsax.idax.security.CurrentUser;
import jakarta.validation.constraints.Size;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * One's own language (GET/PUT /api/shell/v1/me/language): the language the interface opens in after signing in and
 * the one every communication is written in. Front doors built on the Shell (a market, for instance) read it after
 * sign-in and store the person's choice whenever they pick another language.
 */
@RestController
@RequestMapping("/api/shell/v1/me/language")
public class AccountLanguageController {
  private final CommunicationLanguages languages;

  public AccountLanguageController(CommunicationLanguages languages) { this.languages = languages; }

  @GetMapping
  public Map<String, Object> get(@AuthenticationPrincipal CurrentUser user) {
    person(user);
    Map<String, Object> result = new HashMap<>();
    result.put("language", languages.chosen(user));
    result.put("fallback", languages.fallback());
    result.put("supported", CommunicationLanguages.SUPPORTED);
    return result;
  }

  @PutMapping
  public Map<String, String> set(@AuthenticationPrincipal CurrentUser user, @RequestBody LanguageRequest request) {
    person(user);
    String language = CommunicationLanguages.normalize(request == null ? null : request.language());
    if (language == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_LANGUAGE");
    languages.set(user, language);
    return Map.of("language", language);
  }

  public record LanguageRequest(@Size(max = 35) String language) {}

  private static void person(CurrentUser user) {
    if (user == null || user.isService() || user.getUserId() == null)
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "PERSON_ONLY");
  }
}
