package io.github.tonisoler.idaxshell.notices;

import java.util.Map;
import java.util.UUID;

/**
 * A notice a service asks the Shell to email to one member of the token's tenant. The service writes the words, in as
 * many languages as it has, and never sees the member's address or language: the Shell picks the member's language,
 * or {@code defaultLanguage} when the member's is not among {@code texts}.
 *
 * @param memberId        the member (IDAX user id) in the token's tenant
 * @param defaultLanguage an IDAX language code that must be one of the keys of {@code texts}
 * @param texts           per IDAX language code: the words of the notice, plain text (the Shell escapes them)
 * @param link            optional; its origin must be one of idax.shell.member-notices.link-origins
 */
public record MemberNoticeRequest(UUID memberId, String defaultLanguage, Map<String, Text> texts, String link) {
  /** @param body plain text; a blank line starts a new paragraph. @param action the link's label (optional) */
  public record Text(String subject, String heading, String body, String action) {}
}
