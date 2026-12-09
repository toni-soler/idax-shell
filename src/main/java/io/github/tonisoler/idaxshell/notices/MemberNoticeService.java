package io.github.tonisoler.idaxshell.notices;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.domain.AppUser;
import es.idynamicsax.idax.repository.AppUserRepository;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import io.github.tonisoler.idaxshell.admin.WelcomeEmailProperties;
import io.github.tonisoler.idaxshell.auth.LocalAuthenticationService;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.CommunicationTexts;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Emails a notice to one member on behalf of a service. The boundary, all of it enforced here:
 * <ul>
 *   <li>only a SERVICE principal holding {@value #PERMISSION} for the token's tenant (a person never can, whatever
 *   their permissions or superuser status);</li>
 *   <li>only to an active member of that same tenant; anyone else is "not found", so a service cannot probe which
 *   people exist elsewhere;</li>
 *   <li>the service never learns the member's address or language; it gets back only whether the mail went out;</li>
 *   <li>the words are plain text, escaped by the Shell, inside the installation's own email frame; a link may only
 *   point to an origin the installation lists (idax.shell.member-notices.link-origins).</li>
 * </ul>
 * The Shell keeps no record of what it sent beyond its log: deciding when to send, and never sending twice, is the
 * calling service's job.
 */
@Service
public class MemberNoticeService {
  public static final String PERMISSION = "shell.member-notices.send";
  static final int MAX_LANGUAGES = 20, MAX_SUBJECT = 160, MAX_HEADING = 160, MAX_BODY = 4000, MAX_ACTION = 60, MAX_LINK = 500;
  private static final Logger LOG = LoggerFactory.getLogger(MemberNoticeService.class);

  private final AppUserRepository users;
  private final LocalAuthenticationService memberships;
  private final IdaxEmailService email;
  private final IdaxMailProperties mail;
  private final WelcomeEmailProperties brand;
  private final CommunicationTexts texts;
  private final CommunicationLanguages languages;
  private final MemberNoticeProperties properties;

  public MemberNoticeService(AppUserRepository users, LocalAuthenticationService memberships, IdaxEmailService email,
      IdaxMailProperties mail, WelcomeEmailProperties brand, CommunicationTexts texts, CommunicationLanguages languages,
      MemberNoticeProperties properties) {
    this.users = users; this.memberships = memberships; this.email = email; this.mail = mail; this.brand = brand;
    this.texts = texts; this.languages = languages; this.properties = properties;
  }

  public MemberNoticeResult send(CurrentUser caller, MemberNoticeRequest request) {
    if (caller == null || !caller.isService()) throw refused(HttpStatus.FORBIDDEN, "SERVICE_ONLY");
    if (caller.getRoles() == null || !caller.getRoles().contains(PERMISSION)) throw refused(HttpStatus.FORBIDDEN, "PERMISSION_DENIED");
    UUID tenantId = caller.getTenantId();
    Map<String, MemberNoticeRequest.Text> written = validTexts(request);
    String link = allowedLink(request.link());
    String fallback = CommunicationLanguages.normalize(request.defaultLanguage());
    if (fallback == null || !written.containsKey(fallback)) throw refused(HttpStatus.BAD_REQUEST, "INVALID_DEFAULT_LANGUAGE");

    AppUser member = users.findById(request.memberId()).orElse(null);
    if (member == null || !memberships.isActiveMember(member.getId(), tenantId)) throw refused(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND");

    String language = pick(languages.of(tenantId, member.getId()), written, fallback);
    MemberNoticeResult result = deliver(member, language, written.get(language), link);
    LOG.info("Member notice from service {} to member {} in tenant {}: {} ({})", caller.getClientId(), member.getId(), tenantId,
        result.outcome(), language);
    return result;
  }

  private MemberNoticeResult deliver(AppUser member, String language, MemberNoticeRequest.Text text, String link) {
    if (!mail.isEnabled()) return new MemberNoticeResult(false, "MAIL_DISABLED", language);
    if (member.getEmail() == null || member.getEmail().isBlank()) return new MemberNoticeResult(false, "NO_EMAIL", language);
    try {
      boolean sent = email.send(new IdaxEmailMessage(List.of(member.getEmail().trim()), List.of(), List.of(),
          oneLine(text.subject()), body(language, member, text, link), true, List.of()));
      return new MemberNoticeResult(sent, sent ? "SENT" : "DELIVERY_FAILED", language);
    } catch (RuntimeException failed) {
      LOG.warn("Could not send a member notice to member {}", member.getId(), failed);
      return new MemberNoticeResult(false, "DELIVERY_FAILED", language);
    }
  }

  /** The member's language when written; else the same language's other form (pt / pt-BR); else the default. */
  static String pick(String memberLanguage, Map<String, MemberNoticeRequest.Text> written, String fallback) {
    if (memberLanguage != null && written.containsKey(memberLanguage)) return memberLanguage;
    if ("pt".equals(memberLanguage) && written.containsKey("pt-BR")) return "pt-BR";
    if ("pt-BR".equals(memberLanguage) && written.containsKey("pt")) return "pt";
    return fallback;
  }

  String body(String language, AppUser member, MemberNoticeRequest.Text text, String link) {
    String name = escape(member.getDisplayName() == null || member.getDisplayName().isBlank() ? member.getEmail() : member.getDisplayName());
    StringBuilder paragraphs = new StringBuilder();
    for (String paragraph : text.body().trim().split("\\R\\s*\\R")) {
      paragraphs.append("  <p>").append(escape(paragraph.trim()).replaceAll("\\R", "<br>")).append("</p>\n");
    }
    String button = link == null ? "" : """
          <p><a href="%s" style="display:inline-block;background:%s;color:#ffffff;padding:10px 18px;border-radius:6px;text-decoration:none">%s</a></p>
        """.formatted(escape(link), brand.accentColor(), escape(blank(text.action()) ? link : oneLine(text.action())));
    return """
        <div style="font-family:Arial,sans-serif;color:#1f2a44;line-height:1.5">
          <h2 style="color:%s">%s</h2>
          <p>%s</p>
        %s%s  <p style="color:#5f6368;font-size:0.9em">%s</p>
        </div>
        """.formatted(brand.accentColor(), escape(oneLine(text.heading())),
        escape(texts.text(language, "welcome.greeting")).replace("{name}", name), paragraphs, button,
        escape(texts.text(language, "welcome.automatic")));
  }

  private static Map<String, MemberNoticeRequest.Text> validTexts(MemberNoticeRequest request) {
    if (request == null || request.memberId() == null || request.texts() == null || request.texts().isEmpty()
        || request.texts().size() > MAX_LANGUAGES) throw refused(HttpStatus.BAD_REQUEST, "INVALID_NOTICE");
    Map<String, MemberNoticeRequest.Text> written = new LinkedHashMap<>();
    for (var entry : request.texts().entrySet()) {
      String code = CommunicationLanguages.normalize(entry.getKey());
      MemberNoticeRequest.Text text = entry.getValue();
      if (code == null || written.containsKey(code) || text == null
          || !within(text.subject(), MAX_SUBJECT) || !within(text.heading(), MAX_HEADING) || !within(text.body(), MAX_BODY)
          || (text.action() != null && text.action().length() > MAX_ACTION)) throw refused(HttpStatus.BAD_REQUEST, "INVALID_NOTICE");
      written.put(code, text);
    }
    return written;
  }

  private String allowedLink(String link) {
    if (blank(link)) return null;
    String origin = link.length() > MAX_LINK ? null : origin(link);
    if (origin == null || !properties.linkOrigins().contains(origin)) throw refused(HttpStatus.BAD_REQUEST, "LINK_NOT_ALLOWED");
    return link.trim();
  }

  /** scheme://host[:port] of an absolute http(s) URL without user info, lower case; null for anything else. */
  static String origin(String value) {
    try {
      URI uri = new URI(value.trim());
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
      if (!scheme.equals("https") && !scheme.equals("http") || uri.getHost() == null || uri.getRawUserInfo() != null) return null;
      return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    } catch (Exception malformed) {
      return null;
    }
  }

  private static boolean within(String value, int max) { return !blank(value) && value.length() <= max; }
  private static boolean blank(String value) { return value == null || value.isBlank(); }
  private static String oneLine(String value) { return value.replaceAll("[\\r\\n\\t]+", " ").trim(); }
  private static ResponseStatusException refused(HttpStatus status, String reason) { return new ResponseStatusException(status, reason); }

  private static String escape(String value) {
    return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;");
  }
}
