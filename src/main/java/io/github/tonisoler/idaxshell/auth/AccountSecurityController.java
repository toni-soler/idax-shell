package io.github.tonisoler.idaxshell.auth;

import es.idynamicsax.idax.controller.me.dto.MfaSetupResponse;
import es.idynamicsax.idax.controller.me.dto.MfaStatusResponse;
import es.idynamicsax.idax.controller.me.dto.RecoveryCodesResponse;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.me.MfaSelfServiceService;
import es.idynamicsax.idax.service.security.AuthRateLimiterService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * The signed-in person's own two-step sign-in (TOTP): see it, turn it on, regenerate the recovery codes, turn it off.
 * A workspace can also require it (forced setup at sign-in), but that never applies to a platform superuser (an IDAX
 * Core rule), so this is how the most powerful accounts protect themselves. Once active, every sign-in asks for a
 * code, superuser included. All rules live in Core's MfaSelfServiceService; turning it off and regenerating the
 * codes ask again for the password and a current code. Only known, non-secret outcomes are relayed; a wrong code is
 * 403, never 401, since the session itself is still valid.
 */
@RestController
@RequestMapping("/api/shell/v1/me/mfa")
public class AccountSecurityController {
  static final Map<String, HttpStatus> OUTCOMES = Map.ofEntries(
      Map.entry("INVALID_TOTP", HttpStatus.FORBIDDEN),
      Map.entry("INVALID_RECOVERY_CODE", HttpStatus.FORBIDDEN),
      Map.entry("CURRENT_PASSWORD_INCORRECT", HttpStatus.FORBIDDEN),
      Map.entry("MFA_SETUP_EXPIRED", HttpStatus.CONFLICT),
      Map.entry("MFA_SETUP_NOT_STARTED", HttpStatus.CONFLICT),
      Map.entry("MFA_ACTIVATION_CONFLICT", HttpStatus.CONFLICT),
      Map.entry("MFA_ALREADY_ENABLED", HttpStatus.CONFLICT),
      Map.entry("MFA_NOT_ENABLED", HttpStatus.CONFLICT),
      Map.entry("MFA_DISABLED_GLOBALLY", HttpStatus.CONFLICT),
      Map.entry("MFA_LOCAL_PROVIDER_ONLY", HttpStatus.CONFLICT));

  private final MfaSelfServiceService mfa;

  public AccountSecurityController(MfaSelfServiceService mfa) { this.mfa = mfa; }

  @GetMapping
  public MfaStatusResponse status(@AuthenticationPrincipal CurrentUser user) { return mfa.status(user); }

  @PostMapping("/setup")
  public MfaSetupResponse setup(@AuthenticationPrincipal CurrentUser user) { return mfa.setup(user); }

  @PostMapping("/activate")
  public RecoveryCodesResponse activate(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody CodeRequest request) {
    return mfa.activate(user, request.code().trim());
  }

  @PostMapping("/recovery-codes")
  public RecoveryCodesResponse regenerate(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody ReauthenticateRequest request) {
    return mfa.regenerateRecoveryCodes(user, request.password(), request.code().trim());
  }

  @PostMapping("/disable") @ResponseStatus(HttpStatus.NO_CONTENT)
  public void disable(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody ReauthenticateRequest request) {
    mfa.disable(user, request.password(), request.code().trim());
  }

  public record CodeRequest(@NotBlank @Size(max = 32) String code) {}
  public record ReauthenticateRequest(@NotBlank @Size(max = 512) String password, @NotBlank @Size(max = 32) String code) {}

  @ExceptionHandler(IllegalArgumentException.class)
  ResponseEntity<Map<String, String>> outcome(IllegalArgumentException exception) {
    HttpStatus status = exception.getMessage() == null ? null : OUTCOMES.get(exception.getMessage());
    if (status == null) return ResponseEntity.badRequest().body(Map.of("code", "MFA_REQUEST_FAILED", "message", "Two-step sign-in request failed"));
    return ResponseEntity.status(status).body(Map.of("code", exception.getMessage(), "message", exception.getMessage()));
  }

  @ExceptionHandler(AuthenticationException.class)
  ResponseEntity<Map<String, String>> wrongPassword(AuthenticationException exception) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("code", "INVALID_PASSWORD", "message", "Invalid password"));
  }

  @ExceptionHandler(AuthRateLimiterService.RateLimitedException.class)
  ResponseEntity<Map<String, String>> rateLimited(AuthRateLimiterService.RateLimitedException exception) {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("code", "RATE_LIMITED", "message", "Too many attempts",
        "lockedUntil", exception.lockedUntil.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
  }
}
