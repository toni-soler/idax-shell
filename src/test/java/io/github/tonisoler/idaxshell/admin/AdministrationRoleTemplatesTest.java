package io.github.tonisoler.idaxshell.admin;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.idynamicsax.idax.alerts.SavedFilterAlertRunnerService;
import es.idynamicsax.idax.alerts.SavedFilterAlertService;
import es.idynamicsax.idax.service.me.UserPreferencesService;
import es.idynamicsax.idax.service.permission.RolePermissionService;
import es.idynamicsax.idax.service.tenant.TenantUserService;
import es.idynamicsax.idax.service.tenant.dto.TenantUserResponse;
import io.github.tonisoler.idaxshell.communication.CommunicationLanguages;
import io.github.tonisoler.idaxshell.communication.WelcomeLanguage;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

/** Members join with the default template roles; a template role is disabled, never deleted. */
class AdministrationRoleTemplatesTest {
  final UUID tenant = UUID.randomUUID();
  final TenantUserService users = mock(TenantUserService.class);
  final RolePermissionService roles = mock(RolePermissionService.class);
  final RoleTemplateService templates = mock(RoleTemplateService.class);
  final es.idynamicsax.idax.config.IdaxMailProperties mail = new es.idynamicsax.idax.config.IdaxMailProperties();
  final es.idynamicsax.idax.repository.AppUserRepository appUsers = mock(es.idynamicsax.idax.repository.AppUserRepository.class);
  final CommunicationLanguages languages = mock(CommunicationLanguages.class);
  final WelcomeLanguage welcomeLanguage = new WelcomeLanguage();
  final MemberMfaResetService mfaResets = mock(MemberMfaResetService.class);
  final AdministrationController controller = new AdministrationController(users, roles, mock(UserPreferencesService.class),
      mock(SavedFilterAlertService.class), mock(SavedFilterAlertRunnerService.class), new ObjectMapper(), templates, mail, appUsers,
      languages, welcomeLanguage, mfaResets);

  static ShellUser.Request req(String subject, String email, String name, String provider, String password, String role,
      Boolean enabled, Boolean bpm) { return new ShellUser.Request(subject, email, name, provider, password, role, enabled, bpm, null); }

  @Test void aNewMemberJoinsWithTheDefaultTemplateRoles() {
    UUID userId = UUID.randomUUID();
    var created = new TenantUserResponse(userId, "ana@x", "ana@x", "Ana", "local", "user", true, false);
    var request = req("ana@x", "ana@x", "Ana", "local", "secret", "user", true, false);
    when(users.create(tenant, request.toCore())).thenReturn(created);

    assertEquals(ShellUser.View.of(created, null, false), controller.createUser(tenant, request));

    var order = inOrder(users, templates);
    order.verify(users).create(tenant, request.toCore());
    order.verify(templates).assignDefaults(tenant, userId);
  }

  @Test void aTemplateRoleCannotBeDeletedButAnyOtherRoleCan() {
    UUID template = UUID.randomUUID(), plain = UUID.randomUUID();
    when(templates.isTemplateRole(tenant, template)).thenReturn(true);

    var refused = assertThrows(ResponseStatusException.class, () -> controller.deleteRole(tenant, template));
    assertEquals(409, refused.getStatusCode().value());
    verify(roles, never()).delete(any(), any());

    controller.deleteRole(tenant, plain);
    verify(roles).delete(tenant, plain);
  }

  @Test void roleWritesGoThroughTheTemplateGuard() {
    UUID roleId = UUID.randomUUID();
    var request = new es.idynamicsax.idax.service.permission.dto.RoleRequest("k", "N", null, true, null, null, null);
    var guarded = new es.idynamicsax.idax.service.permission.dto.RoleRequest("k", "N", null, true, "EXTENSION_TEMPLATE", "garden:member", null);
    when(templates.guard(tenant, roleId, request)).thenReturn(guarded);
    controller.updateRole(tenant, roleId, request);
    verify(roles).update(tenant, roleId, guarded);

    var claim = new es.idynamicsax.idax.service.permission.dto.RoleRequest("f", "F", null, true, "EXTENSION_TEMPLATE", "garden:x", null);
    when(templates.guard(tenant, null, claim)).thenThrow(new IllegalArgumentException("no"));
    var refused = assertThrows(ResponseStatusException.class, () -> controller.createRole(tenant, claim));
    assertEquals(400, refused.getStatusCode().value());
    verify(roles, never()).create(any(), any());
  }

  @Test void applyingReconcilesAndOnlyAssignsExistingMembersWhenAsked() {
    when(templates.apply(any(), anyBoolean())).thenReturn(new RoleTemplateService.ApplyResult(List.of(), 0));
    controller.applyRoleTemplates(tenant, null);
    verify(templates).apply(tenant, false);
    controller.applyRoleTemplates(tenant, new AdministrationController.ApplyTemplatesRequest(true));
    verify(templates).apply(tenant, true);
  }

  @Test void anEmptyPasswordIsOnlyAcceptedWhenTheWelcomeEmailWillTellIt() {
    var blank = req("eva@x", "eva@x", "Eva", "local", " ", "user", true, false);
    var refused = assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> controller.createUser(tenant, blank));
    assertEquals("PASSWORD_REQUIRED_WITHOUT_WELCOME_EMAIL", refused.getReason());
    verify(users, never()).create(tenant, blank.toCore());
    assertEquals(false, controller.welcomeEmail(tenant).get("enabled"));

    mail.setEnabled(true);
    var created = new TenantUserResponse(UUID.randomUUID(), "eva@x", "eva@x", "Eva", "local", "user", true, false);
    when(users.create(tenant, blank.toCore())).thenReturn(created);
    assertEquals(ShellUser.View.of(created, null, false), controller.createUser(tenant, blank));
    assertEquals(true, controller.welcomeEmail(tenant).get("enabled"));
  }

  @Test void addingBackAnExistingUserWithAnEmptyPasswordIsRefusedBecauseNoEmailWouldTellIt() {
    mail.setEnabled(true);
    var blank = req("cam@x", "cam@x", "Cam", "local", "", "user", true, false);
    when(appUsers.existsByExternalSubject("local:cam@x")).thenReturn(true);
    var refused = assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> controller.createUser(tenant, blank));
    assertEquals("USER_EXISTS_SET_PASSWORD", refused.getReason());
    assertEquals(409, refused.getStatusCode().value());
    verify(users, never()).create(tenant, blank.toCore());

    var withPassword = req("cam@x", "cam@x", "Cam", "local", "a chosen password", "user", true, false);
    var created = new TenantUserResponse(UUID.randomUUID(), "cam@x", "cam@x", "Cam", "local", "user", true, false);
    when(users.create(tenant, withPassword.toCore())).thenReturn(created);
    assertEquals(ShellUser.View.of(created, null, false), controller.createUser(tenant, withPassword));
  }

  @Test void theLanguageChosenOnCreationIsStoredAndWritesTheWelcomeEmail() {
    mail.setEnabled(true);
    UUID userId = UUID.randomUUID();
    var request = new ShellUser.Request("lu@x", "lu@x", "Lu", "local", "", "user", true, false, "en-GB");
    var created = new TenantUserResponse(userId, "lu@x", "lu@x", "Lu", "local", "user", true, false);
    when(users.create(tenant, request.toCore())).thenAnswer(call -> {
      assertEquals("en", welcomeLanguage.take("lu@x"), "remembered before the Core sends the email");
      return created;
    });
    assertEquals(ShellUser.View.of(created, "en", false), controller.createUser(tenant, request));
    verify(languages).set(tenant, userId, "en");
  }

  @Test void withoutALanguageTheWelcomeUsesTheInstallationDefaultAndNothingIsStored() {
    mail.setEnabled(true);
    when(languages.fallback()).thenReturn("es");
    var request = req("mo@x", "mo@x", "Mo", "local", "", "user", true, false);
    when(users.create(tenant, request.toCore())).thenAnswer(call -> {
      assertEquals("es", welcomeLanguage.take("mo@x"));
      return new TenantUserResponse(UUID.randomUUID(), "mo@x", "mo@x", "Mo", "local", "user", true, false);
    });
    controller.createUser(tenant, request);
    verify(languages, never()).set(any(UUID.class), any(UUID.class), any());
  }

  @Test void anUnknownLanguageIsRefusedBeforeAnythingIsCreated() {
    var request = new ShellUser.Request("x@x", "x@x", "X", "local", "a password!", "user", true, false, "klingon");
    var refused = assertThrows(ResponseStatusException.class, () -> controller.createUser(tenant, request));
    assertEquals("UNSUPPORTED_LANGUAGE", refused.getReason());
    verify(users, never()).create(any(), any());
  }

  @Test void editingCanChangeAMembersLanguageAndTheListShowsIt() {
    UUID userId = UUID.randomUUID();
    var row = new TenantUserResponse(userId, "cam@x", "cam@x", "Cam", "local", "user", true, false);
    var request = new ShellUser.Request("cam@x", "cam@x", "Cam", "local", null, "user", true, false, "fr");
    when(users.update(tenant, userId, request.toCore())).thenReturn(row);
    assertEquals("fr", controller.updateUser(tenant, userId, request).language());
    verify(languages).set(tenant, userId, "fr");

    when(users.findAll(tenant)).thenReturn(List.of(row));
    when(languages.chosenInTenant(tenant)).thenReturn(java.util.Map.of(userId, "fr"));
    assertEquals("fr", controller.users(tenant).get(0).language());
  }

  @Test void theMembershipTypeIsOneOfUserAdminOrOwner() {
    var odd = new ShellUser.Request("z@x", "z@x", "Z", "local", "a password!", "stir_electorate", true, false, null);
    var refused = assertThrows(ResponseStatusException.class, () -> controller.createUser(tenant, odd));
    assertEquals("INVALID_MEMBERSHIP", refused.getReason());
    UUID userId = UUID.randomUUID();
    var toAdmin = new ShellUser.Request("z@x", "z@x", "Z", "local", null, "Admin", true, false, null);
    when(users.update(tenant, userId, toAdmin.toCore())).thenReturn(new TenantUserResponse(userId, "z@x", "z@x", "Z", "local", "admin", true, false));
    assertEquals("admin", controller.updateUser(tenant, userId, toAdmin).role());
    verify(users, never()).create(any(), any());
  }

  @Test void theListSaysWhoHasTwoStepVerificationAndTheResetGoesToTheService() {
    UUID userId = UUID.randomUUID();
    when(users.findAll(tenant)).thenReturn(List.of(new TenantUserResponse(userId, "m@x", "m@x", "M", "local", "user", true, false)));
    when(mfaResets.isActive(userId)).thenReturn(true);
    assertTrue(controller.users(tenant).get(0).mfaActive());
    var admin = new es.idynamicsax.idax.security.CurrentUser(UUID.randomUUID(), "a@x", tenant, java.util.Set.of());
    controller.resetMemberMfa(tenant, userId, admin, new AdministrationController.MfaResetRequest("pw", "123456"));
    verify(mfaResets).reset(admin, tenant, userId, "pw", "123456");
  }
}
