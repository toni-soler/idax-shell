package io.github.tonisoler.idaxshell.notices;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where a member notice may point. A link whose origin (scheme, host and port) is not listed is refused, so a service
 * allowed to send notices cannot send members anywhere else. Empty: notices carry no link.
 */
@ConfigurationProperties("idax.shell.member-notices")
public record MemberNoticeProperties(List<String> linkOrigins) {
  public MemberNoticeProperties {
    linkOrigins = linkOrigins == null ? List.of() : linkOrigins.stream()
        .filter(origin -> origin != null && !origin.isBlank()).map(MemberNoticeService::origin)
        .filter(origin -> origin != null).toList();
  }
}
