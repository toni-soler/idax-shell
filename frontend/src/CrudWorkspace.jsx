import React, { useEffect, useMemo, useState } from "react";
import { shellApi } from "./api.js";
import { localeNames } from "./i18n.js";
import MfaResetDialog from "./MfaResetDialog.jsx";

const demoSeed = {
  users: [
    { userId: "demo-admin", displayName: "Local Administrator", email: "admin@local.test", role: "owner", enabled: true },
    { userId: "demo-reviewer", displayName: "Demo Reviewer", email: "reviewer@local.test", role: "reviewer", enabled: true },
  ],
  roles: [
    { id: "owner", key: "owner", name: "Owner", description: "Full workspace administration", permissionCount: 12, enabled: true, systemRole: true },
    { id: "reviewer", key: "reviewer", name: "Reviewer", description: "Read and verification access", permissionCount: 4, enabled: true, systemRole: false },
  ],
  alerts: [
    { id: "demo-alert", name: "Pending proofs", resource: "ledger.proofs", field: "status", value: "PENDING", schedule: "0 0 9 * * *", enabled: true, status: "APPROVED" },
  ],
};

const definitions = {
  users: {
    id: "userId", columns: ["displayName", "email", "language", "role", "mfaActive", "enabled"],
    fields: [
      { key: "displayName", required: true }, { key: "email", type: "email", required: true },
      { key: "language", type: "language" }, { key: "role", required: true }, { key: "password", type: "password" }, { key: "enabled", type: "checkbox" },
      { key: "roles", type: "userRoles" },
    ],
  },
  roles: {
    id: "id", columns: ["name", "key", "origin", "description", "permissionCount", "enabled"],
    fields: [
      { key: "name", required: true }, { key: "key", required: true }, { key: "description" },
      { key: "permissions", type: "permissions" }, { key: "enabled", type: "checkbox" },
    ],
  },
  alerts: {
    id: "id", columns: ["name", "entityKey", "cron", "status", "enabled"],
    fields: [
      { key: "name", required: true }, { key: "entityKey", required: true }, { key: "filters", required: true },
      { key: "cron", required: true }, { key: "channelEmail", type: "checkbox" },
      { key: "channelMessage", type: "checkbox" }, { key: "enabled", type: "checkbox" },
    ],
  },
};

const normalize = (kind, value) => {
  const next = { ...value };
  if (kind === "users") {
    next.authProvider = next.authProvider || "local";
    if (!MEMBERSHIPS.includes(next.role)) next.role = "user";
    next.subject = next.subject || next.email;
  }
  return next;
};

// The membership type: owner and admin administer the workspace and, in STIR, act as the community authority while
// ordinary governance is not enabled. What a member may do comes from their roles below, not from this.
export const MEMBERSHIPS = ["user", "admin", "owner"];

// Reasons the Shell gives when creating a user, shown in the person's language.
const USER_ERRORS = { PASSWORD_REQUIRED_WITHOUT_WELCOME_EMAIL: "users.passwordRequired", USER_EXISTS_SET_PASSWORD: "users.existsSetPassword", UNSUPPORTED_LANGUAGE: "users.unsupportedLanguage", INVALID_MEMBERSHIP: "users.invalidMembership" };

function Editor({ kind, initial, isEditing, permissionCatalog, permissionCatalogError, roleCatalog, defaultRoleIds = [], welcomeEmail = false, t, onClose, onSave }) {
  const definition = definitions[kind];
  // permissions stays an array for the editor's whole lifecycle - it used to be joined into a
  // display string here and split back apart in normalize(), which left the <select multiple>
  // with nothing to mark as selected (it only ever compares against arrays). Saving without
  // touching the selector happened to round-trip the original set back through normalize(), but
  // any real interaction replaced it with just the visibly-selected options, silently dropping
  // the rest - see AJUSTES_PARA_CLAUDE_CODE.md's P1 "Editor de roles".
  const [value, setValue] = useState(() => ({ enabled: true, ...initial, permissions: Array.isArray(initial?.permissions) ? initial.permissions : [] }));
  const permissions = Array.isArray(value.permissions) ? value.permissions : [];
  const togglePermission = (code, checked) => setValue({ ...value, permissions: checked ? [...permissions, code] : permissions.filter((existing) => existing !== code) });
  const blockSave = kind === "roles" && Boolean(permissionCatalogError);
  // Until the administrator touches a new member's roles, the form shows the current default
  // template roles (they may arrive after the form opened) - exactly what the backend will give.
  const assignedRoleIds = kind === "users" && !isEditing && !value.rolesTouched ? defaultRoleIds : Array.isArray(value.roles) ? value.roles : [];
  const toggleRole = (id, checked) => setValue({ ...value, rolesTouched: true, roles: checked ? [...assignedRoleIds, id] : assignedRoleIds.filter((existing) => existing !== id) });
  // roleCatalog is normally filtered to enabled roles (an admin shouldn't be offered an inactive
  // role for a NEW assignment) - but if the account's EXISTING assignment (role label or roleIds)
  // points at a role that has since been deactivated, that option must still render, or it
  // silently vanishes: the label dropdown falls back to whatever option happens to be first
  // (visually "Administrator", regardless of the account's real role), and any interaction with
  // the roles checkbox list would save a set that's silently missing the inactive one. See
  // AJUSTES_PARA_CLAUDE_CODE.md's P1 "Editor de roles", "Relacionado, mismo formulario".
  const roleCheckboxOptions = roleCatalog.filter((role) => role.enabled !== false || assignedRoleIds.includes(role.id));
  const roleLabel = (role) => (role.name || role.key) + (role.enabled === false ? ` (${t("state.disabled")})` : "");
  return <div className="dialog-backdrop" role="presentation" onMouseDown={onClose}><form className="crud-dialog" onMouseDown={(event) => event.stopPropagation()} onSubmit={(event) => { event.preventDefault(); if (!blockSave) onSave(normalize(kind, value)); }}>
    <div className="dialog-heading"><div><p className="kicker">{t(`crud.${kind}`)}</p><h2>{t(isEditing ? "crud.edit" : "crud.create")}</h2></div><button type="button" className="icon-button" onClick={onClose}>×</button></div>
    {blockSave && <div className="capability-notice" role="alert"><span>{t("field.permissionsLoadError")}</span></div>}
    <div className="form-grid">{definition.fields.map((field) => <label key={field.key} className={field.type === "checkbox" ? "check-field" : field.type === "permissions" || field.type === "userRoles" ? "permissions-field" : ""}>{field.type === "checkbox" ? <><input type="checkbox" checked={Boolean(value[field.key])} onChange={(e) => setValue({ ...value, [field.key]: e.target.checked })}/><span>{t(`field.${field.key}`)}</span></> : field.type === "permissions" ? <><span>{t(`field.${field.key}`)} ({permissions.length} {t("field.permissionsSelected")})</span><div className="permissions-list" role="group" aria-label={t(`field.${field.key}`)}>{permissionCatalog.map((permission) => { const code = permission.code || permission.permissionCode; const checked = permissions.includes(code); return <label key={code} className="permission-row"><input type="checkbox" checked={checked} onChange={(event) => togglePermission(code, event.target.checked)}/><span>{permission.moduleKey ? `${permission.moduleKey} · ` : ""}{permission.description || permission.labelKey || permission.name || code}</span></label>; })}{permissionCatalog.length === 0 && !permissionCatalogError && <small>{t("crud.empty")}</small>}</div></> :
    field.type === "language" ? <><span>{t(`field.${field.key}`)}</span><select data-testid="user-language" value={value.language ?? ""} onChange={(event) => setValue({ ...value, language: event.target.value })}>{!value.language && <option value="">{t("field.languageDefault")}</option>}{Object.entries(localeNames).map(([code, name]) => <option key={code} value={code}>{name}</option>)}</select><small>{t("field.languageHint")}</small></> :
    field.type === "userRoles" ? <><span>{t(`field.${field.key}`)}</span><div className="permissions-list" role="group" aria-label={t(`field.${field.key}`)}>{roleCheckboxOptions.map((role) => { const checked = assignedRoleIds.includes(role.id); return <label key={role.id} className="permission-row"><input type="checkbox" checked={checked} onChange={(event) => toggleRole(role.id, event.target.checked)}/><span>{roleLabel(role)}</span></label>; })}{roleCheckboxOptions.length === 0 && <small>{t("crud.empty")}</small>}</div><small>{t("field.rolesHint")}</small></> : kind === "users" && field.key === "role" ? <><span>{t(`field.${field.key}`)}</span><select required data-testid="user-membership" value={MEMBERSHIPS.includes(value.role) ? value.role : "user"} onChange={(event) => setValue({ ...value, role: event.target.value })}>{MEMBERSHIPS.map((membership) => <option key={membership} value={membership}>{t(`membership.${membership}`)}</option>)}</select><small>{t("field.roleHint")}</small></> : <><span>{t(`field.${field.key}`)}</span><input type={field.type || "text"} required={field.required || (field.key === "password" && !isEditing && !welcomeEmail)} autoComplete={field.key === "password" ? "new-password" : undefined} value={value[field.key] ?? ""} onChange={(e) => setValue({ ...value, [field.key]: e.target.value })}/>{field.hint && <small>{t(`field.${field.hint}`)}</small>}{kind === "users" && field.key === "password" && !isEditing && welcomeEmail && <small data-testid="welcome-email-hint">{t("field.passwordWelcomeHint")}</small>}</>}</label>)}</div>
    <div className="dialog-actions"><button type="button" className="secondary" onClick={onClose}>{t("crud.cancel")}</button><button disabled={blockSave}>{t("crud.save")}</button></div>
  </form></div>;
}

function useFilterBar({ kind, t, tenantId, demo, onCreateAlert }) {
  const columns = definitions[kind].columns.filter((key) => key !== "enabled");
  const storageKey = `idax.demo.filters.${tenantId}.${kind}`;
  const newCriterion = (field = columns[0], value = "") => ({ id: crypto.randomUUID(), field, value: String(value ?? "") });
  const [criteria, setCriteria] = useState(() => [newCriterion()]);
  const [saved, setSaved] = useState(() => demo ? JSON.parse(localStorage.getItem(storageKey) || "[]") : []);
  useEffect(() => { if (!demo) shellApi.savedFilters(tenantId, kind).then(setSaved).catch(() => setSaved([])); }, [demo, tenantId, kind]);
  const persist = async (next) => { setSaved(next); if (demo) localStorage.setItem(storageKey, JSON.stringify(next)); else await shellApi.saveFilters(tenantId, kind, next); };
  const active = criteria.filter((criterion) => criterion.value.trim());
  const values = Object.fromEntries(active.map((criterion) => [criterion.field, criterion.value]));
  const update = (id, patch) => setCriteria((current) => current.map((criterion) => criterion.id === id ? { ...criterion, ...patch } : criterion));
  const applySaved = (item) => {
    const filters = item.filters && Object.keys(item.filters).length ? item.filters : { [item.field]: item.value };
    setCriteria(Object.entries(filters).map(([field, value]) => newCriterion(field, value)));
  };
  const save = async () => {
    if (!active.length) return;
    const suggestion = active.map((criterion) => `${t(`field.${criterion.field}`)}: ${criterion.value}`).join(" · ");
    const name = window.prompt(t("filters.name"), suggestion);
    if (name) await persist([...saved, { id: crypto.randomUUID(), name, filters: values }]);
  };
  return { criteria: active, toolbar: <><div className="filter-panel"><div className="filter-criteria">{criteria.map((criterion) => <div className="filter-row" key={criterion.id}><select value={criterion.field} onChange={(event) => update(criterion.id, { field: event.target.value })}>{columns.map((key) => <option key={key} value={key}>{t(`field.${key}`)}</option>)}</select><input value={criterion.value} onChange={(event) => update(criterion.id, { value: event.target.value })} placeholder={t("filters.placeholder")}/><button type="button" className="filter-remove" aria-label={t("filters.remove")} title={t("filters.remove")} disabled={criteria.length === 1} onClick={() => setCriteria((current) => current.filter((item) => item.id !== criterion.id))}>×</button></div>)}</div><div className="filter-actions"><button type="button" className="secondary" onClick={() => setCriteria((current) => [...current, newCriterion()])}>+ {t("filters.add")}</button><button type="button" className="secondary" onClick={() => setCriteria([newCriterion()])} disabled={!active.length}>{t("filters.clear")}</button><button type="button" className="secondary" onClick={save} disabled={!active.length}>{t("filters.save")}</button><button type="button" className="secondary" onClick={() => onCreateAlert({ resource: kind, filters: values })} disabled={!active.length}>{t("filters.alert")}</button></div></div><div className="saved-filters">{saved.map((item) => <span key={item.id}><button onClick={() => applySaved(item)}>{item.name}</button><button aria-label={t("crud.delete")} onClick={() => persist(saved.filter((candidate) => candidate.id !== item.id))}>×</button></span>)}</div></> };
}

export default function CrudWorkspace({ kind, tenantId, session, t, locale, onNavigate, draft }) {
  const definition = definitions[kind]; const demo = Boolean(session.demo);
  const [rows, setRows] = useState(demo ? demoSeed[kind] : []); const [loading, setLoading] = useState(!demo);
  const [permissionCatalog, setPermissionCatalog] = useState([]);
  const [permissionCatalogError, setPermissionCatalogError] = useState(false);
  const [roleCatalog, setRoleCatalog] = useState(demo ? demoSeed.roles : []);
  // The "role" text field (legacyRole) is display-only history, not what effectivePermissions()
  // grants - actual permission assignment is this per-user roleIds set, via a separate endpoint
  // (roles/users) that until now had no UI anywhere: a user's "role" could be edited with no
  // effect on what they could actually do. See RoleUserInfo/UserRolesRequest in idax-core.
  const [roleAssignments, setRoleAssignments] = useState({});
  // The roles the installed modules declare (RoleTemplateService): a new member joins with the
  // default ones, which the creation form therefore shows ticked; template roles cannot be deleted.
  const [templates, setTemplates] = useState([]);
  const [notice, setNotice] = useState("");
  const defaultRoleIds = templates.filter((template) => template.defaultForNewMembers && template.roleId && template.roleEnabled).map((template) => template.roleId);
  const isTemplateRole = (row) => row.sourceType === "EXTENSION_TEMPLATE";
  const [error, setError] = useState(""); const [editing, setEditing] = useState(null); const [creating, setCreating] = useState(null);
  const load = () => { if (demo) return; setLoading(true); shellApi[kind](tenantId).then(setRows).catch(() => setError(t("admin.coreRequired"))).finally(() => setLoading(false)); };
  useEffect(load, [kind, tenantId, demo]);
  useEffect(() => { if (kind === "roles" && !demo) { setPermissionCatalogError(false); shellApi.permissionCatalog(tenantId).then(setPermissionCatalog).catch(() => { setPermissionCatalog([]); setPermissionCatalogError(true); }); } }, [kind, tenantId, demo]);
  useEffect(() => { setError(""); setEditing(null); setCreating(null); setNotice(""); }, [kind, tenantId]);
  useEffect(() => { if ((kind === "users" || kind === "roles") && !demo) shellApi.roleTemplates(tenantId).then(setTemplates).catch(() => setTemplates([])); else setTemplates([]); }, [kind, tenantId, demo]);
  const applyTemplates = async () => { if (!window.confirm(t("roles.applyTemplatesConfirm"))) return; setError(""); try { const result = await shellApi.applyRoleTemplates(tenantId, { assignToExistingMembers: true }); setTemplates(result.templates || []); setNotice(t("roles.applyTemplatesDone").replace("{count}", String(result.membersAssigned ?? 0))); load(); } catch (exception) { setError(exception.message || t("admin.coreRequired")); } };
  const cell = (row, key) => key === "role" && kind === "users" ? (MEMBERSHIPS.includes(row.role) ? t(`membership.${row.role}`) : row.role) : key === "origin" ? t(isTemplateRole(row) ? "roles.originModule" : "roles.originWorkspace") : key === "language" ? localeNames[row.language] : row[key];
  useEffect(() => { if (kind === "users" && !demo) shellApi.roles(tenantId).then(setRoleCatalog).catch(() => setRoleCatalog([])); }, [kind, tenantId, demo]);
  const [welcomeEmail, setWelcomeEmail] = useState(false);
  const [mfaResetting, setMfaResetting] = useState(null);
  useEffect(() => { if (kind === "users" && !demo) shellApi.welcomeEmail(tenantId).then((status) => setWelcomeEmail(Boolean(status?.enabled))).catch(() => setWelcomeEmail(false)); else setWelcomeEmail(false); }, [kind, tenantId, demo]);
  useEffect(() => { if (kind === "users" && !demo) shellApi.roleUsers(tenantId).then((rows) => setRoleAssignments(Object.fromEntries(rows.map((row) => [row.userId, [...row.roleIds]])))).catch(() => setRoleAssignments({})); }, [kind, tenantId, demo]);
  useEffect(() => { if (kind === "alerts" && draft) setCreating(draft); }, [kind, draft]);
  const alertDraft = (filter) => {
    const draftAlert = { entityKey: filter.resource, filters: JSON.stringify(filter.filters),
      cron: "0 0 9 * * *", channelMessage: true, enabled: true };
    if (kind === "alerts") { setEditing(null); setCreating(draftAlert); } else onNavigate("alerts", draftAlert);
  };
  const filter = useFilterBar({ kind, t, tenantId, demo, onCreateAlert: alertDraft });
  const visible = useMemo(() => rows.filter((row) => filter.criteria.every((criterion) => String(cell(row, criterion.field) ?? "").toLocaleLowerCase().includes(criterion.value.toLocaleLowerCase()))), [rows, filter.criteria]);
  const save = async (value) => { setError(""); try { if (demo) { const idKey = definition.id; const next = editing ? rows.map((row) => row[idKey] === editing[idKey] ? { ...row, ...value } : row) : [...rows, { ...value, [idKey]: crypto.randomUUID(), status: kind === "alerts" ? "DRAFT" : value.status }]; setRows(next); } else { const id = editing?.[definition.id]; const action = id ? `update${kind[0].toUpperCase()}${kind.slice(1, -1)}` : `create${kind[0].toUpperCase()}${kind.slice(1, -1)}`; const saved = await shellApi[action](tenantId, ...(id ? [id, value] : [value])); const savedId = id || saved?.[definition.id]; if (kind === "users" && savedId && (id || value.rolesTouched)) { await shellApi.saveUserRoles(tenantId, savedId, value.roles || []); setRoleAssignments((current) => ({ ...current, [savedId]: value.roles || [] })); } else if (kind === "users" && savedId) setRoleAssignments((current) => ({ ...current, [savedId]: defaultRoleIds })); if (kind === "users" && !id && welcomeEmail && (value.authProvider || "local") === "local") setNotice(t("users.welcomeSent").replace("{email}", value.email || "")); if (saved) setRows(id ? rows.map((row) => row[definition.id] === id ? saved : row) : [...rows, saved]); else load(); } setEditing(null); setCreating(false); } catch (exception) { setError(USER_ERRORS[exception.message] ? t(USER_ERRORS[exception.message]) : exception.message || t("admin.coreRequired")); } };
  const remove = async (row) => { if (!window.confirm(t("crud.confirmDelete"))) return; if (demo) setRows(rows.filter((item) => item[definition.id] !== row[definition.id])); else { try { const action = `delete${kind[0].toUpperCase()}${kind.slice(1, -1)}`; await shellApi[action](tenantId, row[definition.id]); load(); } catch { setError(t("admin.coreRequired")); } } };
  return <section className="crud-workspace"><div className="crud-heading"><div><p className="lead">{t(`${kind}.subtitle`)}</p></div><div className="crud-heading-actions">{kind === "roles" && !demo && templates.length > 0 && <button type="button" className="secondary" onClick={applyTemplates}>{t("roles.applyTemplates")}</button>}<button onClick={() => setCreating(kind === "users" ? { authProvider: "local", role: "user", language: localeNames[locale] ? locale : "" } : {})}>+ {t("crud.create")}</button></div></div>{notice && <div className="capability-notice" role="status"><span>{notice}</span><button type="button" aria-label={t("crud.cancel")} onClick={() => setNotice("")}>×</button></div>}{filter.toolbar}{error && <div className="capability-notice" role="alert"><span>{error}</span><button type="button" aria-label={t("crud.cancel")} onClick={() => setError("")}>×</button></div>}{loading ? <p>{t("crud.loading")}</p> : <div className="crud-table-wrap"><table><thead><tr>{definition.columns.map((key) => <th key={key}>{t(`field.${key}`)}</th>)}<th>{t("crud.actions")}</th></tr></thead><tbody>{visible.map((row) => <tr key={row[definition.id]}>{definition.columns.map((key) => <td key={key}>{key === "mfaActive" ? <span className={row.mfaActive ? "state-on" : "state-off"} data-testid="user-mfa-state">{t(row.mfaActive ? "users.mfaOn" : "users.mfaOff")}</span> : typeof row[key] === "boolean" ? <span className={row[key] ? "state-on" : "state-off"}>{t(row[key] ? "state.enabled" : "state.disabled")}</span> : cell(row, key) ?? "—"}</td>)}<td className="row-actions">{kind === "users" && !demo && row.mfaActive && row.userId !== session?.user?.id && <button type="button" title={t("mfaReset.title")} aria-label={t("mfaReset.title")} data-testid="user-mfa-reset" onClick={() => setMfaResetting(row)}>🔑</button>}<button onClick={async () => { if (kind === "roles" && !demo) { try { const permissions = await shellApi.rolePermissions(tenantId, row.id); setEditing({ ...row, permissions }); } catch { setError(t("field.permissionsLoadError")); } } else if (kind === "users") setEditing({ ...row, roles: roleAssignments[row.userId] || [] }); else setEditing(row); }}>{t("crud.edit")}</button><button disabled={Boolean(row.systemRole) || (kind === "roles" && isTemplateRole(row))} title={kind === "roles" && isTemplateRole(row) ? t("roles.templateNoDelete") : undefined} onClick={() => remove(row)}>{t("crud.delete")}</button></td></tr>)}</tbody></table>{visible.length === 0 && <p className="empty-row">{t("crud.empty")}</p>}</div>}{mfaResetting && <MfaResetDialog tenantId={tenantId} member={mfaResetting} t={t} onClose={() => setMfaResetting(null)} onDone={(member) => { setMfaResetting(null); setRows((current) => current.map((row) => row.userId === member.userId ? { ...row, mfaActive: false } : row)); setNotice(t("mfaReset.done").replace("{name}", member.displayName || member.email)); }}/>}{(creating || editing) && <Editor kind={kind} initial={editing || creating} isEditing={Boolean(editing)} permissionCatalog={permissionCatalog} permissionCatalogError={permissionCatalogError} roleCatalog={roleCatalog} defaultRoleIds={defaultRoleIds} welcomeEmail={welcomeEmail} t={t} onClose={() => { setCreating(null); setEditing(null); }} onSave={save}/>}</section>;
}
