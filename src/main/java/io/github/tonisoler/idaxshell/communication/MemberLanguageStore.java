package io.github.tonisoler.idaxshell.communication;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Another member's language, read or written by an administrator (users list, creating or editing a member) or by a
 * communication sent to them. IDAX Core's app_user_preference is row-level secured to its owner for idax_app, so,
 * exactly like Core's own administrative writes (AppUserResolver, TenantOnboardingService), these statements run as
 * idax_admin ("SET LOCAL ROLE", transaction-scoped) and touch only (tenant_id, user_id, default_language).
 * Authorization is the caller's: every use sits behind the users endpoints' tenant access and permission checks, or
 * is a message to that member. A member's own language goes through Core's UserPreferencesService as themselves.
 */
@Component
public class MemberLanguageStore {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate separateRead;

  public MemberLanguageStore(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
    this.jdbc = jdbc;
    this.separateRead = new TransactionTemplate(transactions);
    this.separateRead.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** The stored language of each member of the tenant who has one (user id -> code as stored). */
  public Map<UUID, String> ofTenant(UUID tenantId) {
    return separateRead.execute(status -> {
      jdbc.execute("SET LOCAL ROLE idax_admin");
      Map<UUID, String> languages = new HashMap<>();
      jdbc.query("select user_id, default_language from idax_core.app_user_preference where tenant_id = ? and default_language is not null",
          row -> { languages.put(row.getObject(1, UUID.class), row.getString(2)); }, tenantId);
      return languages;
    });
  }

  /** The stored language of one member in one tenant, or null. */
  public String of(UUID tenantId, UUID userId) {
    return separateRead.execute(status -> {
      jdbc.execute("SET LOCAL ROLE idax_admin");
      List<String> found = jdbc.queryForList("select default_language from idax_core.app_user_preference where tenant_id = ? and user_id = ?",
          String.class, tenantId, userId);
      return found.isEmpty() ? null : found.getFirst();
    });
  }

  /**
   * Stores a member's language in the CURRENT transaction (the member may have been created in it). Call it last:
   * the elevated role lasts until the transaction ends, as it already does after Core creates a user.
   */
  public void set(UUID tenantId, UUID userId, String language) {
    jdbc.execute("SET LOCAL ROLE idax_admin");
    jdbc.update("insert into idax_core.app_user_preference (tenant_id, user_id, default_language) values (?, ?, ?) "
        + "on conflict (user_id, tenant_id) do update set default_language = excluded.default_language", tenantId, userId, language);
  }
}
