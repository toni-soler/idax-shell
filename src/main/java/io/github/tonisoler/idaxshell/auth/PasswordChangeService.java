package io.github.tonisoler.idaxshell.auth;

import es.idynamicsax.idax.domain.AppUser;
import es.idynamicsax.idax.domain.AppUserCredential;
import es.idynamicsax.idax.repository.AppUserCredentialRepository;
import es.idynamicsax.idax.repository.AppUserRepository;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.security.AuthRateLimiterService;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The signed-in person changes their own local password, for instance the temporary one the welcome email sent.
 * They prove who they are with the current password; wrong attempts count towards the same lockout Core uses for
 * sign-in, under a key of their own. Only LOCAL accounts have a password here (an SSO account changes it at its
 * provider). The new password is stored with the platform's PasswordEncoder (bcrypt), which reads at most 72 bytes,
 * so a longer one is refused instead of being silently cut.
 */
@Service
public class PasswordChangeService {
  static final int MIN_LENGTH = 10;
  static final int MAX_BYTES = 72;

  private final AppUserRepository users;
  private final AppUserCredentialRepository credentials;
  private final PasswordEncoder encoder;
  private final AuthRateLimiterService limiter;

  public PasswordChangeService(AppUserRepository users, AppUserCredentialRepository credentials, PasswordEncoder encoder,
                               AuthRateLimiterService limiter) {
    this.users = users;
    this.credentials = credentials;
    this.encoder = encoder;
    this.limiter = limiter;
  }

  @Transactional
  public void change(CurrentUser current, String currentPassword, String newPassword) {
    if (current == null || current.isService() || current.getUserId() == null) throw new IllegalArgumentException("PASSWORD_USER_NOT_FOUND");
    if (newPassword == null || newPassword.length() < MIN_LENGTH) throw new IllegalArgumentException("PASSWORD_TOO_SHORT");
    if (newPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IllegalArgumentException("PASSWORD_TOO_LONG");
    UUID userId = current.getUserId();
    AppUser user = users.findById(userId).orElseThrow(() -> new IllegalArgumentException("PASSWORD_USER_NOT_FOUND"));
    if (!"local".equalsIgnoreCase(user.getAuthProvider())) throw new IllegalArgumentException("PASSWORD_CHANGE_LOCAL_ONLY");
    AppUserCredential credential = credentials.findByUserId(userId)
        .orElseThrow(() -> new IllegalArgumentException("PASSWORD_CHANGE_LOCAL_ONLY"));

    String key = "password-change:" + userId;
    limiter.checkAllowed(key);
    if (currentPassword == null || !encoder.matches(currentPassword, credential.getPasswordHash())) {
      limiter.registerFailure(key);
      throw new IllegalArgumentException("CURRENT_PASSWORD_INCORRECT");
    }
    limiter.registerSuccess(key);
    if (encoder.matches(newPassword, credential.getPasswordHash())) throw new IllegalArgumentException("NEW_PASSWORD_MUST_BE_DIFFERENT");

    credential.setPasswordHash(encoder.encode(newPassword));
    credential.setPasswordAlgo("bcrypt");
    credential.setUpdatedAt(OffsetDateTime.now());
    credentials.save(credential);
  }
}
