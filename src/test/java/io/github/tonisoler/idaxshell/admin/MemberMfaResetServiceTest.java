package io.github.tonisoler.idaxshell.admin;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.domain.AppUser;
import es.idynamicsax.idax.domain.AppUserCredential;
import es.idynamicsax.idax.repository.AppUserCredentialRepository;
import es.idynamicsax.idax.repository.AppUserRepository;
import es.idynamicsax.idax.repository.auth.AuthLocalMfaGateLookupRepository;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.security.approval.OperationIntentDigest;
import es.idynamicsax.idax.service.auth.OperationApprovalService;
import es.idynamicsax.idax.service.mail.IdaxEmailMessage;
import es.idynamicsax.idax.service.mail.IdaxEmailService;
import es.idynamicsax.idax.service.me.UserPreferencesService;
import es.idynamicsax.idax.service.me.dto.UserPreferencesResponse;
import es.idynamicsax.idax.service.security.AuthRateLimiterService;
import es.idynamicsax.idax.service.tenant.TenantUserService;
import io.github.tonisoler.idaxshell.auth.LocalAuthenticationService;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.CommunicationTexts;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

/** Resetting a member's two-step verification needs the administrator's own password and code, and tells the member. */
class MemberMfaResetServiceTest {
  final UUID tenant = UUID.randomUUID(), adminId = UUID.randomUUID(), memberId = UUID.randomUUID();
  final TenantUserService users = mock(TenantUserService.class);
  final AppUserRepository appUsers = mock(AppUserRepository.class);
  final AppUserCredentialRepository credentials = mock(AppUserCredentialRepository.class);
  final PasswordEncoder encoder = mock(PasswordEncoder.class);
  final AuthRateLimiterService limiter = mock(AuthRateLimiterService.class);
  final OperationApprovalService approvals = mock(OperationApprovalService.class);
  final AuthLocalMfaGateLookupRepository mfa = mock(AuthLocalMfaGateLookupRepository.class);
  final LocalAuthenticationService memberships = mock(LocalAuthenticationService.class);
  final IdaxEmailService email = mock(IdaxEmailService.class);
  final UserPreferencesService preferences = mock(UserPreferencesService.class);
  final io.github.tonisoler.idaxshell.communication.MemberLanguageStore store = mock(io.github.tonisoler.idaxshell.communication.MemberLanguageStore.class);
  final IdaxMailProperties mail = new IdaxMailProperties();
  final MfaResetNotice notice = new MfaResetNotice(email, mail, new WelcomeEmailProperties("Example Market", "#1f4a2c", null),
      new CommunicationTexts(), new CommunicationLanguages(preferences, store, "es"));
  final MemberMfaResetService service = new MemberMfaResetService(users, appUsers, credentials, encoder, limiter, approvals, mfa, memberships, notice);
  final CurrentUser admin = new CurrentUser(adminId, "boss@x", UUID.randomUUID(), false, Set.of());
  final AppUser member = AppUser.builder().id(memberId).email("ann@x").displayName("Ann").authProvider("local").isSuperuser(false).isActive(true).build();

  @BeforeEach void aMemberWithTwoStepVerificationAndAnAdministratorWithAPassword() {
    when(appUsers.findById(memberId)).thenReturn(Optional.of(member));
    when(appUsers.findById(adminId)).thenReturn(Optional.of(AppUser.builder().id(adminId).email("boss@x").displayName("Boss <B>").build()));
    when(memberships.isActiveMember(memberId, tenant)).thenReturn(true);
    when(mfa.isMfaActive(memberId)).thenReturn(true);
    var credential = new AppUserCredential(); credential.setPasswordHash("hash");
    when(credentials.findByUserId(adminId)).thenReturn(Optional.of(credential));
    when(encoder.matches("right", "hash")).thenReturn(true);
    when(store.of(tenant, memberId)).thenReturn("en");
    mail.setEnabled(true);
    mail.setFrontendUrl("https://market.example");
    when(email.send(any())).thenReturn(true);
  }

  static String reason(Runnable call) { return assertThrows(ResponseStatusException.class, call::run).getReason(); }

  @Test void withThePasswordAndAFreshCodeTheResetIsCoresAndTheMemberIsToldInTheirLanguage() {
    service.reset(admin, tenant, memberId, "right", " 123456 ");

    var approved = ArgumentCaptor.forClass(CurrentUser.class);
    verify(approvals).approve(approved.capture(), eq(MemberMfaResetService.ACTION), eq(memberId.toString()),
        eq(OperationIntentDigest.of(MemberMfaResetService.ACTION, tenant.toString(), memberId.toString())), eq("123456"));
    assertEquals(tenant, approved.getValue().getTenantId(), "the code confirms this workspace's operation");
    verify(users).resetMfa(tenant, memberId);

    var sent = ArgumentCaptor.forClass(IdaxEmailMessage.class);
    verify(email).send(sent.capture());
    var message = sent.getValue();
    assertEquals(java.util.List.of("ann@x"), message.to());
    assertEquals("Your two-step verification on Example Market was reset", message.subject());
    assertTrue(message.body().contains("<strong>Boss &lt;B&gt;</strong> has reset your two-step verification on Example Market."), message.body());
    assertTrue(message.body().contains("href=\"https://market.example\""), message.body());
    assertTrue(message.body().contains("If you did not ask for this"), message.body());
  }

  @Test void aWrongPasswordStopsBeforeTheCodeIsSpentAndCountsAsAFailure() {
    assertEquals("CURRENT_PASSWORD_INCORRECT", reason(() -> service.reset(admin, tenant, memberId, "wrong", "123456")));
    verify(limiter).registerFailure("mfa-reset:" + adminId);
    verifyNoInteractions(approvals);
    verify(users, never()).resetMfa(any(), any());
    verifyNoInteractions(email);
  }

  @Test void aWrongCodeOrAnAdministratorWithoutTwoStepVerificationResetsNothing() {
    when(approvals.approve(any(), any(), any(), any(), any())).thenThrow(new IllegalArgumentException("INVALID_TOTP"));
    assertEquals("INVALID_TOTP", reason(() -> service.reset(admin, tenant, memberId, "right", "000000")));
    reset(approvals);
    when(approvals.approve(any(), any(), any(), any(), any())).thenThrow(new IllegalArgumentException("MFA_NOT_ENABLED"));
    assertEquals("ADMIN_MFA_REQUIRED", reason(() -> service.reset(admin, tenant, memberId, "right", "123456")));
    verify(users, never()).resetMfa(any(), any());
    verifyNoInteractions(email);
  }

  @Test void neverOnesOwnNeverASuperuserOnlyLocalMembersOfThisWorkspaceWhoHaveItOn() {
    assertEquals("MFA_RESET_SELF", reason(() -> service.reset(admin, tenant, adminId, "right", "123456")));
    member.setIsSuperuser(true);
    assertEquals("MFA_RESET_SUPERUSER", reason(() -> service.reset(admin, tenant, memberId, "right", "123456")));
    member.setIsSuperuser(false);
    member.setAuthProvider("oidc");
    assertEquals("MFA_RESET_LOCAL_ONLY", reason(() -> service.reset(admin, tenant, memberId, "right", "123456")));
    member.setAuthProvider("local");
    when(mfa.isMfaActive(memberId)).thenReturn(false);
    assertEquals("MFA_NOT_ACTIVE", reason(() -> service.reset(admin, tenant, memberId, "right", "123456")));
    when(memberships.isActiveMember(memberId, tenant)).thenReturn(false);
    assertEquals("USER_NOT_FOUND", reason(() -> service.reset(admin, tenant, memberId, "right", "123456")));
    var machine = new CurrentUser(null, "svc", tenant, Set.of());
    assertEquals("PERSON_ONLY", reason(() -> service.reset(machine, tenant, memberId, "right", "123456")));
    verifyNoInteractions(approvals);
    verify(users, never()).resetMfa(any(), any());
  }

  @Test void withMailOffTheResetStillHappensAndNothingIsSent() {
    mail.setEnabled(false);
    service.reset(admin, tenant, memberId, "right", "123456");
    verify(users).resetMfa(tenant, memberId);
    verifyNoInteractions(email);
  }
}
