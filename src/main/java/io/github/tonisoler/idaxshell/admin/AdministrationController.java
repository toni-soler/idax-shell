package io.github.tonisoler.idaxshell.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.idynamicsax.idax.alerts.SavedFilterAlertRunnerService;
import es.idynamicsax.idax.alerts.SavedFilterAlertService;
import es.idynamicsax.idax.config.IdaxMailProperties;
import es.idynamicsax.idax.domain.UserSavedFilter;
import es.idynamicsax.idax.repository.AppUserRepository;
import es.idynamicsax.idax.domain.UserSavedFilterPreference;
import es.idynamicsax.idax.security.CurrentUser;
import es.idynamicsax.idax.service.me.UserPreferencesService;
import es.idynamicsax.idax.service.me.dto.UserPreferencesRequest;
import es.idynamicsax.idax.service.permission.RolePermissionService;
import es.idynamicsax.idax.service.permission.dto.PermissionInfo;
import es.idynamicsax.idax.service.permission.dto.RoleRequest;
import es.idynamicsax.idax.service.permission.dto.RoleSummary;
import es.idynamicsax.idax.service.permission.dto.RoleUserInfo;
import es.idynamicsax.idax.service.permission.dto.UserRolesRequest;
import es.idynamicsax.idax.service.tenant.TenantUserService;
import es.idynamicsax.idax.service.tenant.dto.TenantUserRequest;
import es.idynamicsax.idax.service.tenant.dto.TenantUserResponse;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.WelcomeLanguage;
import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

import static es.idynamicsax.idax.alerts.dto.SavedFilterAlertDtos.*;

/** Thin public HTTP composition over Core application services. */
@RestController
@RequestMapping("/api/shell/v1/tenants/{tenantId}")
public class AdministrationController {
  private final TenantUserService users;
  private final RolePermissionService roles;
  private final UserPreferencesService preferences;
  private final SavedFilterAlertService alerts;
  private final SavedFilterAlertRunnerService alertRunner;
  private final ObjectMapper mapper;
  private final RoleTemplateService templates;
  private final IdaxMailProperties mail;
  private final AppUserRepository appUsers;
  private final CommunicationLanguages languages;
  private final WelcomeLanguage welcomeLanguage;
  private final MemberMfaResetService mfaResets;

  public AdministrationController(TenantUserService users, RolePermissionService roles,
      UserPreferencesService preferences, SavedFilterAlertService alerts,
      SavedFilterAlertRunnerService alertRunner, ObjectMapper mapper, RoleTemplateService templates, IdaxMailProperties mail,
      AppUserRepository appUsers, CommunicationLanguages languages, WelcomeLanguage welcomeLanguage,
      MemberMfaResetService mfaResets) {
    this.users = users; this.roles = roles; this.preferences = preferences;
    this.alerts = alerts; this.alertRunner = alertRunner; this.mapper = mapper; this.templates = templates; this.mail = mail; this.appUsers = appUsers;
    this.languages = languages; this.welcomeLanguage = welcomeLanguage; this.mfaResets = mfaResets;
  }

  @GetMapping("/users")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.users.read')")
  public List<ShellUser.View> users(@PathVariable UUID tenantId) {
    var chosen = languages.chosenInTenant(tenantId);
    return users.findAll(tenantId).stream()
        .map(user -> ShellUser.View.of(user, chosen.get(user.userId()), mfaResets.isActive(user.userId()))).toList();
  }

  /** The languages a member can be written to in, and the one used when none is chosen. */
  @GetMapping("/users/languages")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.users.read')")
  public Map<String, Object> userLanguages(@PathVariable UUID tenantId) {
    return Map.of("supported", CommunicationLanguages.SUPPORTED, "fallback", languages.fallback());
  }

  @PostMapping("/users") @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.users.create')")
  @Transactional
  public ShellUser.View createUser(@PathVariable UUID tenantId, @RequestBody ShellUser.Request body) {
    String language = language(body.language());
    membership(body.role());
    TenantUserRequest request = body.toCore();
    // With no password the Core generates a temporary one and only the welcome email tells it: without that email
    // nobody would ever know it, so an empty password is refused unless welcome emails are on.
    boolean local = request.authProvider() == null || "local".equalsIgnoreCase(request.authProvider());
    if (local && (request.password() == null || request.password().isBlank()) && !mail.isEnabled())
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "PASSWORD_REQUIRED_WITHOUT_WELCOME_EMAIL");
    // Removing a user only ends their membership: the account and its password stay. Adding it again keeps that
    // password and the Core sends no welcome email, so an empty password would leave the person with no way in.
    if (local && (request.password() == null || request.password().isBlank()) && request.subject() != null
        && appUsers.existsByExternalSubject(localSubject(request.subject())))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "USER_EXISTS_SET_PASSWORD");
    // The welcome email goes out after commit, written in the language chosen here (or the installation's default).
    if (request.subject() != null) welcomeLanguage.remember(request.subject(), language == null ? languages.fallback() : language);
    TenantUserResponse created = users.create(tenantId, request);
    // A new member joins with the roles the installed modules declare as default (RoleTemplateService),
    // in the same transaction: never a member who exists without them.
    templates.assignDefaults(tenantId, created.userId());
    if (language != null) languages.set(tenantId, created.userId(), language);
    return ShellUser.View.of(created, language != null ? language : languages.chosen(tenantId, created.userId()), false);
  }

  /**
   * The membership type is not a permission (roles grant those) but it is not only a label either: owner and admin
   * administer the workspace and, in STIR, act as the community authority while ordinary governance is not enabled.
   * Only these three values exist; anything else is refused (null keeps the current one).
   */
  static final java.util.Set<String> MEMBERSHIPS = java.util.Set.of("user", "admin", "owner");

  private static void membership(String requested) {
    if (requested != null && !requested.isBlank() && !MEMBERSHIPS.contains(requested.trim().toLowerCase(java.util.Locale.ROOT)))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_MEMBERSHIP");
  }

  /**
   * Resets a member's two-step verification (lost phone). The administrator confirms with their own password and a
   * fresh authenticator code; never one's own, never a superuser; the member is told by email. See MemberMfaResetService.
   */
  @PostMapping("/users/{userId}/mfa/reset") @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.users.update')")
  public void resetMemberMfa(@PathVariable UUID tenantId, @PathVariable UUID userId,
      @AuthenticationPrincipal CurrentUser admin, @RequestBody(required = false) MfaResetRequest request) {
    mfaResets.reset(admin, tenantId, userId, request == null ? null : request.password(), request == null ? null : request.code());
  }

  public record MfaResetRequest(String password, String code) {
    @Override public String toString() { return "MfaResetRequest[<redacted>]"; }
  }

  /** The IDAX code for a requested language; null when none was asked for; 400 UNSUPPORTED_LANGUAGE otherwise. */
  private static String language(String requested) {
    if (requested == null || requested.isBlank()) return null;
    String language = CommunicationLanguages.normalize(requested);
    if (language == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_LANGUAGE");
    return language;
  }

  /** The Core stores LOCAL users under "local:" + the subject it was given. */
  static String localSubject(String subject) {
    String trimmed = subject.trim();
    return trimmed.startsWith("local:") ? trimmed : "local:" + trimmed;
  }

  /** Whether creating a LOCAL user sends the welcome email (then the password may be left empty to generate one). */
  @GetMapping("/users/welcome-email")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.users.create')")
  public Map<String, Boolean> welcomeEmail(@PathVariable UUID tenantId) { return Map.of("enabled", mail.isEnabled()); }

  @PutMapping("/users/{userId}")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.users.update')")
  @Transactional
  public ShellUser.View updateUser(@PathVariable UUID tenantId, @PathVariable UUID userId,
      @RequestBody ShellUser.Request body) {
    String language = language(body.language());
    membership(body.role());
    TenantUserResponse updated = users.update(tenantId, userId, body.toCore());
    boolean mfaActive = mfaResets.isActive(userId);
    // Last: storing another member's language raises the transaction to idax_admin (MemberLanguageStore).
    if (language != null) languages.set(tenantId, userId, language);
    return ShellUser.View.of(updated, language != null ? language : languages.chosen(tenantId, userId), mfaActive);
  }

  @DeleteMapping("/users/{userId}") @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.users.delete')")
  public void deleteUser(@PathVariable UUID tenantId, @PathVariable UUID userId) { users.delete(tenantId, userId); }

  @GetMapping("/roles")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.read')")
  public List<RoleSummary> roles(@PathVariable UUID tenantId) { return roles.listRoles(tenantId); }

  @PostMapping("/roles") @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.manage')")
  public RoleSummary createRole(@PathVariable UUID tenantId, @RequestBody RoleRequest request) {
    return roles.create(tenantId, guardTemplateSource(tenantId, null, request));
  }

  @PutMapping("/roles/{roleId}")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.manage')")
  public RoleSummary updateRole(@PathVariable UUID tenantId, @PathVariable UUID roleId, @RequestBody RoleRequest request) {
    return roles.update(tenantId, roleId, guardTemplateSource(tenantId, roleId, request));
  }

  @DeleteMapping("/roles/{roleId}") @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.manage')")
  public void deleteRole(@PathVariable UUID tenantId, @PathVariable UUID roleId) {
    // A module's template role would be recreated by the next reconciliation: disable it instead.
    if (templates.isTemplateRole(tenantId, roleId))
      throw new ResponseStatusException(HttpStatus.CONFLICT, "A module role template cannot be deleted; disable it instead");
    roles.delete(tenantId, roleId);
  }

  @GetMapping("/roles/templates")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.read')")
  public List<RoleTemplateService.TemplateState> roleTemplates(@PathVariable UUID tenantId) { return templates.describe(tenantId); }

  @PostMapping("/roles/templates/apply")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.manage')")
  @Transactional
  public RoleTemplateService.ApplyResult applyRoleTemplates(@PathVariable UUID tenantId, @RequestBody(required = false) ApplyTemplatesRequest request) {
    return templates.apply(tenantId, request != null && request.assignToExistingMembers());
  }

  public record ApplyTemplatesRequest(boolean assignToExistingMembers) {}

  private RoleRequest guardTemplateSource(UUID tenantId, UUID roleId, RoleRequest request) {
    try {
      return templates.guard(tenantId, roleId, request);
    } catch (IllegalArgumentException refused) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, refused.getMessage());
    }
  }

  @GetMapping("/roles/catalog")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.read')")
  public List<PermissionInfo> permissionCatalog(@PathVariable UUID tenantId) { return roles.permissionCatalog(); }

  @GetMapping("/roles/{roleId}/permissions")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.read')")
  public Set<String> rolePermissions(@PathVariable UUID tenantId, @PathVariable UUID roleId) {
    return roles.rolePermissions(tenantId, roleId);
  }

  @PutMapping("/roles/{roleId}/permissions")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.manage')")
  public Set<String> replaceRolePermissions(@PathVariable UUID tenantId, @PathVariable UUID roleId,
      @RequestBody Set<String> permissions) { return roles.replacePermissions(tenantId, roleId, permissions); }

  @GetMapping("/roles/users")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.read')")
  public List<RoleUserInfo> roleUsers(@PathVariable UUID tenantId) { return roles.listUsers(tenantId); }

  @PutMapping("/roles/users/{userId}") @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('system.roles.manage')")
  public void replaceUserRoles(@PathVariable UUID tenantId, @PathVariable UUID userId,
      @RequestBody UserRolesRequest request) { roles.replaceUserRoles(tenantId, userId, request.roleIds()); }

  @GetMapping("/saved-filters/{resource}")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId)")
  public List<Map<String, Object>> savedFilters(@PathVariable UUID tenantId, @PathVariable String resource,
      @AuthenticationPrincipal CurrentUser currentUser) {
    UserSavedFilterPreference value = preferences.get(currentUser).savedFilters().get(resource);
    if (value == null || value.savedFilters() == null) return List.of();
    return value.savedFilters().stream().map(this::toShellFilter).toList();
  }

  @PutMapping("/saved-filters/{resource}")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId)")
  public List<Map<String, Object>> saveFilters(@PathVariable UUID tenantId, @PathVariable String resource,
      @AuthenticationPrincipal CurrentUser currentUser, @RequestBody List<JsonNode> request) {
    List<UserSavedFilter> filters = request.stream().map(this::toCoreFilter).toList();
    UserPreferencesRequest patch = new UserPreferencesRequest(null, null, null, null, null,
        null, null, null, Map.of(resource, new UserSavedFilterPreference(null, filters)));
    preferences.update(currentUser, patch);
    return filters.stream().map(this::toShellFilter).toList();
  }

  @GetMapping("/alerts")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('alerts.request')")
  public List<SavedFilterAlertView> alerts(@PathVariable UUID tenantId,
      @AuthenticationPrincipal CurrentUser currentUser) { return alerts.listMine(currentUser); }

  @PostMapping("/alerts") @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('alerts.request')")
  public SavedFilterAlertView createAlert(@PathVariable UUID tenantId,
      @AuthenticationPrincipal CurrentUser currentUser, @RequestBody JsonNode request) {
    return alerts.create(currentUser, createAlertRequest(request));
  }

  @PutMapping("/alerts/{id}")
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('alerts.request')")
  public SavedFilterAlertView updateAlert(@PathVariable UUID tenantId, @PathVariable UUID id,
      @AuthenticationPrincipal CurrentUser currentUser, @RequestBody JsonNode request) {
    return alerts.update(currentUser, id, new SavedFilterAlertUpdateRequest(
        booleanOrNull(request, "enabled"), text(request, "schedule", "cron"), alertFilters(request),
        booleanOrNull(request, "channelEmail"), booleanOrNull(request, "channelMessage"),
        null, null, null));
  }

  @DeleteMapping("/alerts/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('alerts.request')")
  public void deleteAlert(@PathVariable UUID tenantId, @PathVariable UUID id,
      @AuthenticationPrincipal CurrentUser currentUser) { alerts.delete(currentUser, id); }

  @PostMapping("/alerts/{id}/run-now") @ResponseStatus(HttpStatus.ACCEPTED)
  @PreAuthorize("@tenantAuth.validateTenantAccess(#tenantId) and @permissionService.hasPermission('alerts.request')")
  public void runAlert(@PathVariable UUID tenantId, @PathVariable UUID id,
      @AuthenticationPrincipal CurrentUser currentUser) {
    alerts.assertCanRunNow(currentUser, id); alertRunner.runNow(id);
  }

  private SavedFilterAlertCreateRequest createAlertRequest(JsonNode request) {
    String entity = text(request, "resource", "entityKey");
    String name = text(request, "name");
    String field = text(request, "field");
    return new SavedFilterAlertCreateRequest(entity, name, name, alertFilters(request),
        field == null ? List.of() : List.of(field), List.of(), text(request, "schedule", "cron"),
        request.path("channelEmail").asBoolean(false), request.path("channelMessage").asBoolean(true),
        List.of(), List.of(), List.of());
  }

  private String alertFilters(JsonNode request) {
    if (request.hasNonNull("filters")) return request.get("filters").isTextual()
        ? request.get("filters").asText() : request.get("filters").toString();
    String field = text(request, "field");
    if (field == null) return "{}";
    return mapper.valueToTree(Map.of(field, request.path("value").asText())).toString();
  }

  private UserSavedFilter toCoreFilter(JsonNode node) {
    String id = text(node, "id");
    String name = text(node, "name", "description");
    String field = text(node, "field");
    Map<String, Object> values = new LinkedHashMap<>();
    if (node.has("filters") && node.get("filters").isObject()) {
      node.get("filters").fields().forEachRemaining(entry ->
          values.put(entry.getKey(), mapper.convertValue(entry.getValue(), Object.class)));
    }
    if (field != null) values.put(field, mapper.convertValue(node.get("value"), Object.class));
    return new UserSavedFilter(id, name, values, Map.of(), null, null, null);
  }

  private Map<String, Object> toShellFilter(UserSavedFilter filter) {
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("id", filter.id()); result.put("name", filter.description());
    if (filter.filters() != null && !filter.filters().isEmpty()) {
      result.put("filters", filter.filters());
      var entry = filter.filters().entrySet().iterator().next();
      result.put("field", entry.getKey()); result.put("value", entry.getValue());
    }
    return result;
  }

  private static String text(JsonNode node, String... names) {
    for (String name : names) if (node.hasNonNull(name) && !node.get(name).asText().isBlank()) return node.get(name).asText();
    return null;
  }
  private static Boolean booleanOrNull(JsonNode node, String name) {
    return node.has(name) && !node.get(name).isNull() ? node.get(name).asBoolean() : null;
  }
}
