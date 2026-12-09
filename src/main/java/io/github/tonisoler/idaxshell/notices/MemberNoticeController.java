package io.github.tonisoler.idaxshell.notices;

import es.idynamicsax.idax.security.CurrentUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/shell/v1/member-notices: a service (client-credentials token for audience idax.service-auth
 * .accepted-audience, permission {@value MemberNoticeService#PERMISSION}) emails one member of the token's tenant.
 * People cannot call it, whatever their permissions. See docs/MEMBER_NOTICES.md.
 */
@RestController
public class MemberNoticeController {
  private final MemberNoticeService notices;

  public MemberNoticeController(MemberNoticeService notices) { this.notices = notices; }

  @PostMapping("/api/shell/v1/member-notices")
  public MemberNoticeResult send(@AuthenticationPrincipal CurrentUser caller, @RequestBody(required = false) MemberNoticeRequest request) {
    return notices.send(caller, request);
  }
}
