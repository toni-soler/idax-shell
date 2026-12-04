package io.github.tonisoler.idaxshell.admin;

import es.idynamicsax.idax.service.tenant.dto.TenantUserRequest;
import es.idynamicsax.idax.service.tenant.dto.TenantUserResponse;
import java.util.UUID;

/** A tenant member as the Shell administers it: the IDAX Core user plus the language they are written to in. */
public final class ShellUser {
  private ShellUser() {}

  /** Core's TenantUserRequest plus {@code language} (an IDAX code; empty keeps the current one). */
  public record Request(String subject, String email, String displayName, String authProvider, String password,
      String role, Boolean enabled, Boolean bpmUserEnabled, String language) {
    public TenantUserRequest toCore() {
      return new TenantUserRequest(subject, email, displayName, authProvider, password, role, enabled, bpmUserEnabled);
    }
  }

  /**
   * Core's TenantUserResponse plus the language chosen for the person (null when none was chosen) and whether they
   * have two-step verification active.
   */
  public record View(UUID userId, String subject, String email, String displayName, String authProvider, String role,
      boolean enabled, boolean bpmUserEnabled, String language, boolean mfaActive) {
    static View of(TenantUserResponse user, String language, boolean mfaActive) {
      return new View(user.userId(), user.subject(), user.email(), user.displayName(), user.authProvider(), user.role(),
          user.enabled(), user.bpmUserEnabled(), language, mfaActive);
    }
  }
}
