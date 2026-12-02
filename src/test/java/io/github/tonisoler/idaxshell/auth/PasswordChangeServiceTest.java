package io.github.tonisoler.idaxshell.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import es.idynamicsax.idax.domain.AppUser;
import es.idynamicsax.idax.domain.AppUserCredential;
import es.idynamicsax.idax.repository.AppUserCredentialRepository;
import es.idynamicsax.idax.repository.AppUserRepository;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.security.AuthRateLimiterService;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Changing one's own password: the current one proves who you are, the new one is stored hashed, nothing else changes. */
class PasswordChangeServiceTest {
  final AppUserRepository users = mock(AppUserRepository.class);
  final AppUserCredentialRepository credentials = mock(AppUserCredentialRepository.class);
  final AuthRateLimiterService limiter = mock(AuthRateLimiterService.class);
  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
  final PasswordChangeService service = new PasswordChangeService(users, credentials, encoder, limiter);
  final UUID id = UUID.randomUUID();
  final CurrentUser me = new CurrentUser(id, "member@example.org", null, false, Set.of());
  AppUserCredential credential;

  @BeforeEach void localAccountWithATemporaryPassword() {
    AppUser user = new AppUser();
    user.setId(id);
    user.setAuthProvider("local");
    when(users.findById(id)).thenReturn(Optional.of(user));
    credential = AppUserCredential.builder().userId(id).passwordHash(encoder.encode("Temporary-Pass1")).build();
    when(credentials.findByUserId(id)).thenReturn(Optional.of(credential));
  }

  static String code(Runnable action) {
    return assertThrows(IllegalArgumentException.class, action::run).getMessage();
  }

  @Test void theRightCurrentPasswordChangesItAndStoresOnlyAHash() {
    service.change(me, "Temporary-Pass1", "my own long secret");
    verify(credentials).save(credential);
    assertTrue(encoder.matches("my own long secret", credential.getPasswordHash()));
    assertFalse(credential.getPasswordHash().contains("my own long secret"));
    assertEquals("bcrypt", credential.getPasswordAlgo());
    assertNotNull(credential.getUpdatedAt());
    verify(limiter).registerSuccess("password-change:" + id);
  }

  @Test void aWrongCurrentPasswordCountsTowardsTheLockoutAndChangesNothing() {
    assertEquals("CURRENT_PASSWORD_INCORRECT", code(() -> service.change(me, "guess", "my own long secret")));
    verify(limiter).checkAllowed("password-change:" + id);
    verify(limiter).registerFailure("password-change:" + id);
    verify(credentials, never()).save(any());
  }

  @Test void aLockedOutAccountIsNotEvenChecked() {
    doThrow(new AuthRateLimiterService.RateLimitedException(java.time.OffsetDateTime.now().plusMinutes(5)))
        .when(limiter).checkAllowed("password-change:" + id);
    assertThrows(AuthRateLimiterService.RateLimitedException.class, () -> service.change(me, "Temporary-Pass1", "my own long secret"));
    verify(credentials, never()).save(any());
  }

  @Test void tooShortTooLongOrTheSameIsRefused() {
    assertEquals("PASSWORD_TOO_SHORT", code(() -> service.change(me, "Temporary-Pass1", "short")));
    assertEquals("PASSWORD_TOO_LONG", code(() -> service.change(me, "Temporary-Pass1", "ñ".repeat(37))));
    assertEquals("NEW_PASSWORD_MUST_BE_DIFFERENT", code(() -> service.change(me, "Temporary-Pass1", "Temporary-Pass1")));
    verify(credentials, never()).save(any());
  }

  @Test void anSsoAccountOrAServiceHasNoPasswordHere() {
    users.findById(id).orElseThrow().setAuthProvider("oidc");
    assertEquals("PASSWORD_CHANGE_LOCAL_ONLY", code(() -> service.change(me, "Temporary-Pass1", "my own long secret")));
    CurrentUser service_ = new CurrentUser(null, "svc", null, false, Set.of());
    assertEquals("PASSWORD_USER_NOT_FOUND", code(() -> service.change(service_, "x", "my own long secret")));
  }

  @Test void outcomesAreRelayedAsStableCodes() {
    AccountPasswordController controller = new AccountPasswordController(service);
    assertEquals(403, controller.outcome(new IllegalArgumentException("CURRENT_PASSWORD_INCORRECT")).getStatusCode().value());
    assertEquals(400, controller.outcome(new IllegalArgumentException("PASSWORD_TOO_SHORT")).getStatusCode().value());
    assertEquals(409, controller.outcome(new IllegalArgumentException("PASSWORD_CHANGE_LOCAL_ONLY")).getStatusCode().value());
    var unknown = controller.outcome(new IllegalArgumentException("internal detail"));
    assertEquals("PASSWORD_CHANGE_FAILED", unknown.getBody().get("code"));
  }
}
