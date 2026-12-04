import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";

const read = (path) => fs.readFileSync(new URL(path, import.meta.url), "utf8");

test("public shell contains no private or machine-specific references", () => {
  const source = [read("../index.html"), read("../src/App.jsx"), read("../src/api.js")].join("\n");
  assert.doesNotMatch(source, /idax-legacy|(?:https?:\/\/)?[^/"']*\.(?:internal|corp)(?:[/:"']|$)|C:\\\\/i);
});

test("API calls stay behind the versioned shell boundary", () => {
  const source = read("../src/api.js");
  assert.match(source, /\/api\/shell\/v1\/auth\/login/);
  assert.match(source, /\/api\/shell\/v1\/extensions/);
  assert.match(source, /sessionStorage\.setItem\("idax\.accessToken"/);
  assert.match(source, /const isLogin = path\.startsWith\("\/api\/shell\/v1\/auth\/"\)/);
  assert.match(source, /sessionStorage\.removeItem\("idax\.accessToken"\)/);
  assert.doesNotMatch(source, /\/api\/legacy/i);
});

test("administration reuses one generic CRUD workspace and versioned APIs", () => {
  const app = read("../src/App.jsx");
  const crud = read("../src/CrudWorkspace.jsx");
  const api = read("../src/api.js");
  assert.match(app, /<CrudWorkspace kind=\{page\}/);
  assert.match(app, /\["alerts","!"\]/);
  assert.match(crud, /const definitions = \{[\s\S]*users:[\s\S]*roles:[\s\S]*alerts:/);
  assert.match(crud, /savedFilters/);
  assert.match(crud, /filter\.criteria\.every/);
  assert.match(crud, /filters: values/);
  assert.match(crud, /Object\.entries\(filters\)/);
  assert.match(crud, /kind === "users" && field\.key === "role"/);
  assert.match(crud, /next\.subject = next\.subject \|\| next\.email/);
  assert.match(crud, /setError\(""\); setEditing\(null\); setCreating\(null\)/);
  assert.match(crud, /aria-label=\{t\("crud\.cancel"\)\}/);
  assert.match(api, /\/api\/shell\/v1\/tenants\/\$\{encodeURIComponent\(tenantId\)\}\/alerts/);
  assert.match(api, /details\?\.message/);
  assert.doesNotMatch(crud, /idax_core|JdbcTemplate|\/api\/legacy/i);
});

import {matchExtension} from "../src/extensionRoutes.js";

test("platform tenant management is superuser-gated in the nav and the route, and never scoped to a tenantId",()=>{
  const app = read("../src/App.jsx");
  const api = read("../src/api.js");
  // creating a tenant has no tenant context to hang off yet - must never look like the
  // /tenants/{tenantId}/... shape every other admin resource uses
  assert.match(api, /platformTenants: \(\) => request\("\/api\/shell\/v1\/platform\/tenants"\)/);
  assert.doesNotMatch(api, /platformTenants: \(tenantId\)/);
  assert.match(app, /session\.user\?\.superuser \? \[\["tenants","▦"\]\] : \[\]/);
  assert.match(app, /page === "tenants" && session\.user\?\.superuser && <TenantAdmin/);
});
test("module matching uses manifest route, not id or substring",()=>{const modules=[{id:"orchard",route:"/community/garden"}];assert.equal(matchExtension(modules,"/community/garden/new").id,"orchard");assert.equal(matchExtension(modules,"/community/gardening"),undefined);assert.equal(matchExtension(modules,"/orchard"),undefined);});

test("module extensions receive the active tenant as a header, not just on the SDK object",()=>{
  const sdk = read("../src/moduleSdk.js");
  assert.match(sdk, /activeTenantId: session\.activeTenantId/);
  assert.match(sdk, /"X-Tenant":\s*session\.activeTenantId/);
});

test("the Users editor actually assigns roleIds, not just the legacy role label",()=>{
  const crud = read("../src/CrudWorkspace.jsx");
  assert.match(crud, /shellApi\.saveUserRoles/);
  assert.match(crud, /shellApi\.roleUsers/);
  assert.match(crud, /type: "userRoles"/);
});

test("the Roles editor keeps permissions as an array and never round-trips through a joined string",()=>{
  const crud = read("../src/CrudWorkspace.jsx");
  assert.match(crud, /permissions: Array\.isArray\(initial\?\.permissions\) \? initial\.permissions : \[\]/);
  assert.doesNotMatch(crud, /\.join\(", "\)/);
  assert.doesNotMatch(crud, /permissions\.split\(","\)/);
  // toggling one permission must only add/remove that code, never replace the whole set
  assert.match(crud, /permissions: checked \? \[\.\.\.permissions, code\] : permissions\.filter\(\(existing\) => existing !== code\)/);
});

test("the Roles editor blocks saving and surfaces an error when the permission catalog fails to load",()=>{
  const crud = read("../src/CrudWorkspace.jsx");
  assert.match(crud, /setPermissionCatalogError\(true\)/);
  assert.match(crud, /const blockSave = kind === "roles" && Boolean\(permissionCatalogError\)/);
  assert.match(crud, /<button disabled=\{blockSave\}>\{t\("crud\.save"\)\}<\/button>/);
  // a failed per-role permissions fetch must not silently open the editor with an empty list
  assert.match(crud, /catch \{ setError\(t\("field\.permissionsLoadError"\)\); \}/);
});

test("an inactive role assigned to a user still renders instead of silently vanishing from the editor",()=>{
  const crud = read("../src/CrudWorkspace.jsx");
  // the membership type is no longer picked from the role catalog (it is Member/Administrator/Owner), so only the
  // roles checkbox list below depends on it
  // same for the roleIds checkbox list - an inactive-but-assigned role must stay checkable,
  // or any interaction with the list would silently drop it from the saved set
  assert.match(crud, /const roleCheckboxOptions = roleCatalog\.filter\(\(role\) => role\.enabled !== false \|\| assignedRoleIds\.includes\(role\.id\)\)/);
  assert.match(crud, /roleLabel = \(role\) => \(role\.name \|\| role\.key\) \+ \(role\.enabled === false \? ` \(\$\{t\("state\.disabled"\)\}\)` : ""\)/);
  // roles must never go back to a native <select multiple> - same "click clears everything else"
  // failure mode the permissions editor already had
  assert.doesNotMatch(crud, /<select multiple value=\{Array\.isArray\(value\.roles\)/);
});

test("login failures are classified instead of always blamed on a disconnected service",()=>{
  const app = read("../src/App.jsx");
  const en = JSON.parse(read("../src/locales/en.json"));
  assert.doesNotMatch(app, /login\.unavailable/);
  assert.doesNotMatch(app, /catch \{ setError\(t\("login\.unavailable"\)\); \}/);
  assert.match(app, /exception\?\.status === 401.*login\.invalidCredentials/);
  assert.match(app, /exception\?\.status === 429.*login\.rateLimited/);
  assert.match(app, /exception\?\.status >= 500.*login\.serviceUnavailable/);
  assert.match(app, /INVALID_TOTP.*mfa\.invalidCode/);
  for (const key of ["login.invalidCredentials", "login.rateLimited", "login.serviceUnavailable", "login.unexpected", "login.networkError", "mfa.invalidCode", "mfa.expired"]) {
    assert.ok(en[key], `en.json is missing ${key}`);
  }
  assert.equal(en["login.unavailable"], undefined, "dead key should have been removed, not left orphaned");
  assert.equal(en["login.mfaUnsupported"], undefined, "two-step sign-in is supported now; the placeholder key is gone");
});

test("api.js attaches the real HTTP status to a failed request instead of just a message string",()=>{
  const api = read("../src/api.js");
  assert.match(api, /error\.status = response\.status/);
});

test("two-step sign-in follows the shell contracts and keeps secrets out of storage", () => {
  const api = read("../src/api.js");
  const app = read("../src/App.jsx");
  assert.match(api, /\/api\/shell\/v1\/auth\/mfa\/verify/);
  assert.match(api, /\/api\/shell\/v1\/auth\/mfa\/setup-required\/start/);
  assert.match(api, /\/api\/shell\/v1\/auth\/mfa\/setup-required\/activate/);
  // The only thing ever written to storage is the access token of a completed session.
  const writes = (api + app).match(/sessionStorage\.setItem\([^,]+/g) ?? [];
  assert.ok(writes.length >= 1 && writes.every((write) => write === 'sessionStorage.setItem("idax.accessToken"'), writes.join(" | "));
  const local = app.match(/localStorage\.setItem\("[^"]+"/g) ?? [];
  assert.ok(local.every((write) => /"idax\.(sidebarWidth|sidebarCollapsed|locale)"/.test(write)), local.join(" | "));
  assert.doesNotMatch(api + app, /console\.(log|debug|info)\(/);
  assert.match(app, /MFA_SETUP/);
  assert.doesNotMatch(app, /login\.mfaUnsupported/);
});

test("module role templates: new members start with the default roles, which are never silently dropped or deleted", () => {
  const crud = read("../src/CrudWorkspace.jsx");
  const api = read("../src/api.js");
  assert.match(api, /roleTemplates: \(tenantId\) => request\(`\/api\/shell\/v1\/tenants\/\$\{encodeURIComponent\(tenantId\)\}\/roles\/templates`\)/);
  assert.match(api, /\/roles\/templates\/apply`, \{ method: "POST"/);
  // the creation form shows the current default template roles ticked until the administrator
  // touches them, even when the templates arrive after the form opened
  assert.match(crud, /kind === "users" && !isEditing && !value\.rolesTouched \? defaultRoleIds/);
  assert.match(crud, /defaultRoleIds=\{defaultRoleIds\}/);
  // a new member's roles are only replaced when the administrator changed that selection, so the
  // defaults the backend gave them are not wiped by an untouched form
  assert.match(crud, /savedId && \(id \|\| value\.rolesTouched\)/);
  assert.match(crud, /rolesTouched: true/);
  // a template role is disabled, never deleted (the backend refuses it too)
  assert.match(crud, /disabled=\{Boolean\(row\.systemRole\) \|\| \(kind === "roles" && isTemplateRole\(row\)\)\}/);
  assert.match(crud, /row\.sourceType === "EXTENSION_TEMPLATE"/);
});

test("anyone, the platform superuser included, can turn on their own two-step sign-in from My account", () => {
  const app = read("../src/App.jsx");
  const api = read("../src/api.js");
  const account = read("../src/AccountSecurity.jsx");
  assert.match(api, /mfaStatus: \(\) => request\("\/api\/shell\/v1\/me\/mfa"\)/);
  assert.match(api, /\/api\/shell\/v1\/me\/mfa\/activate/);
  assert.match(api, /\/api\/shell\/v1\/me\/mfa\/disable/);
  assert.match(app, /onClick=\{\(\) => navigate\("\/account"\)\} data-testid="nav-account"/);
  assert.match(app, /page === "account" && !session\.demo && <AccountSecurity t=\{t\} \/>/);
  // the setup key and the recovery codes live only in component state; turning it off asks for password + code
  assert.doesNotMatch(account, /localStorage|sessionStorage/);
  assert.match(account, /shellApi\.mfaDisable\(password, code\)/);
});

test("two-step setup shows a QR drawn in the browser, with the key in text as a fallback", () => {
  const app = read("../src/App.jsx");
  const account = read("../src/AccountSecurity.jsx");
  const key = read("../src/MfaKey.jsx");
  assert.match(key, /import \{ QRCodeSVG \} from "qrcode\.react"/);
  assert.match(key, /<QRCodeSVG[^>]*value=\{setup\.otpauthUri\}/);
  assert.match(key, /groupSecret\(setup\.secret\)/);
  assert.match(app, /<MfaKey t=\{t\} setup=\{setup\} testid="mfa-setup" \/>/);
  assert.match(account, /<MfaKey t=\{t\} setup=\{setup\} testid="account-mfa" \/>/);
});

// Skipped when the tests run inside an image build that copies only frontend/ (the Dockerfile is not there).
const dockerfileHere = fs.existsSync(new URL("../../Dockerfile", import.meta.url));
test("the image ships the brand assets from where vite's publicDir points", { skip: !dockerfileHere }, () => {
  const vite = read("../vite.config.js");
  const dockerfile = read("../../Dockerfile");
  assert.match(vite, /publicDir: "\.\.\/brand\/idax"/);
  // WORKDIR is /src/frontend, so ../brand/idax is /src/brand/idax; copying elsewhere ships an image without logos
  assert.match(dockerfile, /^COPY brand\/idax \/src\/brand\/idax$/m);
});

test("the sign-in page uses the logo drawn for a dark background, unfiltered", () => {
  const app = read("../src/App.jsx");
  const css = read("../src/styles.css");
  // logo-horizontal.svg has dark text for light backgrounds; forcing it white with a CSS filter turned it into a blob
  assert.match(app, /<img src="\/logo-horizontal-sidebar\.svg" alt="IDAX" className="brand" \/>/);
  assert.doesNotMatch(css, /\.brand\{[^}]*filter:/);
});

test("My account lets anyone change their own password, for instance the temporary one the welcome email sent", () => {
  const app = read("../src/App.jsx");
  const api = read("../src/api.js");
  const panel = read("../src/AccountPassword.jsx");
  assert.match(api, /changePassword: \(currentPassword, newPassword\) => request\("\/api\/shell\/v1\/me\/password"/);
  assert.match(app, /page === "account" && !session\.demo && <AccountPassword t=\{t\} \/>/);
  assert.match(panel, /autoComplete="current-password"/);
  assert.match(panel, /autoComplete="new-password"/);
  assert.doesNotMatch(panel, /localStorage|sessionStorage/);
  // cleared after every attempt, never kept
  assert.match(panel, /setCurrent\(""\); setNext\(""\); setRepeat\(""\)/);
});

test("with welcome emails on, a new user's password may be left empty: Core generates it and the email tells it", () => {
  const crud = read("../src/CrudWorkspace.jsx");
  const api = read("../src/api.js");
  assert.match(api, /welcomeEmail: \(tenantId\) => request\(`\/api\/shell\/v1\/tenants\/\$\{tenantId\}\/users\/welcome-email`\)/);
  assert.match(crud, /required=\{field\.required \|\| \(field\.key === "password" && !isEditing && !welcomeEmail\)\}/);
  assert.match(crud, /data-testid="welcome-email-hint"/);
});

test("the Shell's reasons for refusing a new user are shown translated, not as codes", () => {
  const crud = read("../src/CrudWorkspace.jsx");
  assert.match(crud, /USER_EXISTS_SET_PASSWORD: "users\.existsSetPassword"/);
  assert.match(crud, /PASSWORD_REQUIRED_WITHOUT_WELCOME_EMAIL: "users\.passwordRequired"/);
});


test("a new user gets a language, preset to the administrator's own, for their welcome email and communications", () => {
  const crud = read("../src/CrudWorkspace.jsx");
  assert.match(crud, /\{ key: "language", type: "language" \}/);
  assert.match(crud, /data-testid="user-language"/);
  assert.match(crud, /language: localeNames\[locale\] \? locale : ""/);
  assert.match(crud, /UNSUPPORTED_LANGUAGE: "users\.unsupportedLanguage"/);
  assert.match(crud, /columns: \["displayName", "email", "language", "role", "mfaActive", "enabled"\]/);
});

test("one's own language is stored when chosen while signed in and opens the interface after signing in", () => {
  const app = read("../src/App.jsx");
  const api = read("../src/api.js");
  assert.match(api, /myLanguage: \(\) => request\("\/api\/shell\/v1\/me\/language"\)/);
  assert.match(api, /setMyLanguage: \(language\) => request\("\/api\/shell\/v1\/me\/language", \{ method: "PUT"/);
  assert.match(app, /else if \(!session\.demo\) shellApi\.setMyLanguage\(value\)/);
  assert.match(app, /if \(!chosenBeforeSignIn\.current && mine\?\.language && locales\[mine\.language\]\)/);
});

test("an administrator resets a member's two-step verification with their own password and code, never their own", () => {
  const crud = read("../src/CrudWorkspace.jsx");
  const dialog = read("../src/MfaResetDialog.jsx");
  const api = read("../src/api.js");
  assert.match(api, /resetMemberMfa: \(tenantId, userId, password, code\) => request\(`\/api\/shell\/v1\/tenants\/\$\{encodeURIComponent\(tenantId\)\}\/users\/\$\{encodeURIComponent\(userId\)\}\/mfa\/reset`, \{ method: "POST"/);
  assert.match(crud, /kind === "users" && !demo && row\.mfaActive && row\.userId !== session\?\.user\?\.id && <button type="button"/);
  assert.match(crud, /data-testid="user-mfa-state"/);
  assert.match(dialog, /autoComplete="current-password"/);
  assert.match(dialog, /autoComplete="one-time-code"/);
  assert.match(dialog, /setPassword\(""\); setCode\(""\); setBusy\(false\);/);
  assert.doesNotMatch(dialog, /localStorage|sessionStorage/);
});

test("the membership type is Member, Administrator or Owner, and says what it means", () => {
  const crud = read("../src/CrudWorkspace.jsx");
  assert.match(crud, /export const MEMBERSHIPS = \["user", "admin", "owner"\];/);
  assert.match(crud, /data-testid="user-membership"/);
  assert.match(crud, /<small>\{t\("field\.roleHint"\)\}<\/small>/);
  assert.match(crud, /if \(!MEMBERSHIPS\.includes\(next\.role\)\) next\.role = "user";/);
});
