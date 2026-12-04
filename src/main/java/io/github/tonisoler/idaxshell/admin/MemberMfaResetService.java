package io.github.tonisoler.idaxshell.admin;

import es.idynamicsax.idax.domain.AppUser;
import es.idynamicsax.idax.domain.AppUserCredential;
import es.idynamicsax.idax.repository.AppUserCredentialRepository;
import es.idynamicsax.idax.repository.AppUserRepository;
import es.idynamicsax.idax.repository.auth.AuthLocalMfaGateLookupRepository;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.security.approval.OperationIntentDigest;
import es.idynamicsax.idax.service.auth.OperationApprovalService;
import es.idynamicsax.idax.service.security.AuthRateLimiterService;
import es.idynamicsax.idax.service.tenant.TenantUserService;
import io.github.tonisoler.idaxshell.auth.LocalAuthenticationService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/**
 * An administrator resets a member's two-step verification (lost or replaced phone). The reset itself is IDAX Core's
 * (TenantUserService.resetMfa: clears the secret and recovery codes without reading them, audited as
 * MFA_RESET_BY_ADMIN); the Shell adds the safeguards around it:
 * <ul>
 *   <li>the administrator confirms with their own password and a fresh authenticator code. The code is claimed through
 *   Core's OperationApprovalService (the same atomic, replay-safe claim sign-in uses; no recovery codes; rate
 *   limited), so an administrator without two-step verification cannot reset anyone's, and a stolen session alone
 *   is not enough;</li>
 *   <li>never one's own (that is My account), never a platform superuser, only LOCAL members of this workspace who
 *   have it active;</li>
 *   <li>the member is told by email, in their language, who reset it (MfaResetNotice), after the change commits.</li>
 * </ul>
 * Combined with setting a password this is still an account takeover in an administrator's hands: that is why the
 * administrator's own second factor is required and the member is always told.
 */
@Service
public class MemberMfaResetService {
  public static final String ACTION = "USERS.MFA.RESET";

  private final TenantUserService users;
  private final AppUserRepository appUsers;
  private final AppUserCredentialRepository credentials;
  private final PasswordEncoder encoder;
  private final AuthRateLimiterService limiter;
  private final OperationApprovalService approvals;
  private final AuthLocalMfaGateLookupRepository mfa;
  private final LocalAuthenticationService memberships;
  private final MfaResetNotice notice;

  public MemberMfaResetService(TenantUserService users, AppUserRepository appUsers, AppUserCredentialRepository credentials,
      PasswordEncoder encoder, AuthRateLimiterService limiter, OperationApprovalService approvals,
      AuthLocalMfaGateLookupRepository mfa, LocalAuthenticationService memberships, MfaResetNotice notice) {
    this.users = users; this.appUsers = appUsers; this.credentials = credentials; this.encoder = encoder;
    this.limiter = limiter; this.approvals = approvals; this.mfa = mfa; this.memberships = memberships; this.notice = notice;
  }

  /** Whether this member has two-step verification active (shown in the users list). */
  public boolean isActive(UUID userId) {
    try {
      return mfa.isMfaActive(userId);
    } catch (RuntimeException unreadable) {
      return false;
    }
  }

  @Transactional
  public void reset(CurrentUser admin, UUID tenantId, UUID userId, String password, String code) {
    if (admin == null || admin.isService() || admin.getUserId() == null) throw refused(HttpStatus.FORBIDDEN, "PERSON_ONLY");
    if (admin.getUserId().equals(userId)) throw refused(HttpStatus.CONFLICT, "MFA_RESET_SELF");
    AppUser member = appUsers.findById(userId).orElseThrow(() -> refused(HttpStatus.NOT_FOUND, "USER_NOT_FOUND"));
    if (!memberships.isActiveMember(userId, tenantId)) throw refused(HttpStatus.NOT_FOUND, "USER_NOT_FOUND");
    if (Boolean.TRUE.equals(member.getIsSuperuser())) throw refused(HttpStatus.CONFLICT, "MFA_RESET_SUPERUSER");
    if (!"local".equalsIgnoreCase(member.getAuthProvider())) throw refused(HttpStatus.CONFLICT, "MFA_RESET_LOCAL_ONLY");
    if (!isActive(userId)) throw refused(HttpStatus.CONFLICT, "MFA_NOT_ACTIVE");

    confirmPassword(admin.getUserId(), password);
    confirmCode(admin, tenantId, userId, code);

    users.resetMfa(tenantId, userId);
    String adminName = appUsers.findById(admin.getUserId()).map(user -> blank(user.getDisplayName()) ? user.getEmail() : user.getDisplayName())
        .orElse(admin.getUsername());
    Runnable tell = () -> notice.send(tenantId, member, adminName);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCommit() { tell.run(); }
      });
    } else {
      tell.run();
    }
  }

  private void confirmPassword(UUID adminId, String password) {
    AppUserCredential credential = credentials.findByUserId(adminId)
        .orElseThrow(() -> refused(HttpStatus.FORBIDDEN, "CURRENT_PASSWORD_INCORRECT"));
    String key = "mfa-reset:" + adminId;
    limiter.checkAllowed(key);
    if (password == null || !encoder.matches(password, credential.getPasswordHash())) {
      limiter.registerFailure(key);
      throw refused(HttpStatus.FORBIDDEN, "CURRENT_PASSWORD_INCORRECT");
    }
    limiter.registerSuccess(key);
  }

  /** A fresh code from the administrator's own authenticator, claimed once (Core's operation approval). */
  private void confirmCode(CurrentUser admin, UUID tenantId, UUID userId, String code) {
    CurrentUser inWorkspace = new CurrentUser(admin.getUserId(), admin.getUsername(), tenantId, admin.isSuperuser(),
        admin.getRoles(), admin.isLocallyAuthenticated());
    try {
      approvals.approve(inWorkspace, ACTION, userId.toString(),
          OperationIntentDigest.of(ACTION, tenantId.toString(), userId.toString()), code == null ? "" : code.trim());
    } catch (IllegalArgumentException refusedByCore) {
      String reason = refusedByCore.getMessage();
      if ("MFA_NOT_ENABLED".equals(reason)) throw refused(HttpStatus.CONFLICT, "ADMIN_MFA_REQUIRED");
      if ("INVALID_TOTP".equals(reason)) throw refused(HttpStatus.FORBIDDEN, "INVALID_TOTP");
      throw refused(HttpStatus.FORBIDDEN, "MFA_RESET_NOT_CONFIRMED");
    }
  }

  private static ResponseStatusException refused(HttpStatus status, String reason) { return new ResponseStatusException(status, reason); }
  private static boolean blank(String value) { return value == null || value.isBlank(); }
}
