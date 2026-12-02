package io.github.tonisoler.idaxshell.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import es.idynamicsax.idax.controller.me.dto.RecoveryCodesResponse;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.me.MfaSelfServiceService;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** One's own two-step sign-in: delegated to Core, outcomes relayed as stable codes, a wrong code never ends the session. */
class AccountSecurityControllerTest {
  final MfaSelfServiceService mfa = mock(MfaSelfServiceService.class);
  final AccountSecurityController controller = new AccountSecurityController(mfa);
  final CurrentUser superuser = new CurrentUser(UUID.randomUUID(), "admin@example.org", null, true, Set.of("ROLE_SUPERUSER"));

  @Test void aSuperuserCanTurnItOnAndGetsTheRecoveryCodesOnce() {
    var codes = new RecoveryCodesResponse(List.of("aaaa-bbbb", "cccc-dddd"), OffsetDateTime.now());
    when(mfa.activate(superuser, "123456")).thenReturn(codes);
    assertSame(codes, controller.activate(superuser, new AccountSecurityController.CodeRequest(" 123456 ")));
  }

  @Test void turningItOffAndNewCodesAskForThePasswordAndACurrentCode() {
    controller.disable(superuser, new AccountSecurityController.ReauthenticateRequest("secret", " 654321"));
    verify(mfa).disable(superuser, "secret", "654321");
    controller.regenerate(superuser, new AccountSecurityController.ReauthenticateRequest("secret", "111222"));
    verify(mfa).regenerateRecoveryCodes(superuser, "secret", "111222");
  }

  @Test void knownOutcomesAreRelayedAndAWrongCodeIsNot401() {
    assertEquals(403, controller.outcome(new IllegalArgumentException("INVALID_TOTP")).getStatusCode().value());
    assertEquals(403, controller.outcome(new IllegalArgumentException("CURRENT_PASSWORD_INCORRECT")).getStatusCode().value());
    var conflict = controller.outcome(new IllegalArgumentException("MFA_DISABLED_GLOBALLY"));
    assertEquals(409, conflict.getStatusCode().value());
    assertEquals("MFA_DISABLED_GLOBALLY", conflict.getBody().get("code"));
    var unknown = controller.outcome(new IllegalArgumentException("some internal detail"));
    assertEquals(400, unknown.getStatusCode().value());
    assertEquals("MFA_REQUEST_FAILED", unknown.getBody().get("code"), "unknown messages are never relayed");
  }
}
