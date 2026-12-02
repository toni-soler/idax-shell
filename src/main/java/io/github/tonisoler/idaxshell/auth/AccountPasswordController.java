package io.github.tonisoler.idaxshell.auth;

import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.security.AuthRateLimiterService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Change one's own password from My account (POST /api/shell/v1/me/password -> 204). A wrong current password is 403,
 * never 401: the session itself is still valid. Only known outcomes are relayed.
 */
@RestController
@RequestMapping("/api/shell/v1/me/password")
public class AccountPasswordController {
  static final Map<String, HttpStatus> OUTCOMES = Map.of(
      "CURRENT_PASSWORD_INCORRECT", HttpStatus.FORBIDDEN,
      "PASSWORD_TOO_SHORT", HttpStatus.BAD_REQUEST,
      "PASSWORD_TOO_LONG", HttpStatus.BAD_REQUEST,
      "NEW_PASSWORD_MUST_BE_DIFFERENT", HttpStatus.BAD_REQUEST,
      "PASSWORD_CHANGE_LOCAL_ONLY", HttpStatus.CONFLICT);

  private final PasswordChangeService passwords;

  public AccountPasswordController(PasswordChangeService passwords) { this.passwords = passwords; }

  @PostMapping @ResponseStatus(HttpStatus.NO_CONTENT)
  public void change(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody ChangeRequest request) {
    passwords.change(user, request.currentPassword(), request.newPassword());
  }

  public record ChangeRequest(@NotBlank @Size(max = 512) String currentPassword, @NotNull @Size(max = 512) String newPassword) {}

  @ExceptionHandler(IllegalArgumentException.class)
  ResponseEntity<Map<String, String>> outcome(IllegalArgumentException exception) {
    HttpStatus status = exception.getMessage() == null ? null : OUTCOMES.get(exception.getMessage());
    if (status == null) return ResponseEntity.badRequest().body(Map.of("code", "PASSWORD_CHANGE_FAILED", "message", "Password change failed"));
    return ResponseEntity.status(status).body(Map.of("code", exception.getMessage(), "message", exception.getMessage()));
  }

  @ExceptionHandler(AuthRateLimiterService.RateLimitedException.class)
  ResponseEntity<Map<String, String>> rateLimited(AuthRateLimiterService.RateLimitedException exception) {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("code", "RATE_LIMITED", "message", "Too many attempts",
        "lockedUntil", exception.lockedUntil.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
  }
}
