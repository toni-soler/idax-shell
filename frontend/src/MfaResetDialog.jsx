import React, { useState } from "react";
import { shellApi } from "./api.js";

// Reasons the Shell gives when refusing a reset, shown in the administrator's language.
export const MFA_RESET_ERRORS = {
  CURRENT_PASSWORD_INCORRECT: "mfaReset.wrongPassword", INVALID_TOTP: "mfaReset.wrongCode",
  ADMIN_MFA_REQUIRED: "mfaReset.adminMfaRequired", MFA_RESET_SELF: "mfaReset.self", MFA_RESET_SUPERUSER: "mfaReset.superuser",
  MFA_RESET_LOCAL_ONLY: "mfaReset.localOnly", MFA_NOT_ACTIVE: "mfaReset.notActive", RATE_LIMITED: "mfaReset.rateLimited",
};

/**
 * Reset a member's two-step verification (lost or replaced phone). The administrator confirms with their own password
 * and a fresh code from their own authenticator; the member is told by email who did it. Nothing typed here is kept.
 */
export default function MfaResetDialog({ tenantId, member, t, onClose, onDone }) {
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const submit = async (event) => {
    event.preventDefault(); setBusy(true); setError("");
    try {
      await shellApi.resetMemberMfa(tenantId, member.userId, password, code);
      onDone(member);
    } catch (exception) {
      setError(MFA_RESET_ERRORS[exception.code] || MFA_RESET_ERRORS[exception.message] ? t(MFA_RESET_ERRORS[exception.code] || MFA_RESET_ERRORS[exception.message]) : t("mfaReset.failed"));
    } finally {
      setPassword(""); setCode(""); setBusy(false);
    }
  };
  const name = member.displayName || member.email;
  return <div className="dialog-backdrop" role="presentation" onMouseDown={onClose}>
    <form className="crud-dialog" data-testid="mfa-reset-dialog" onMouseDown={(event) => event.stopPropagation()} onSubmit={submit}>
      <div className="dialog-heading"><div><p className="kicker">{t("crud.users")}</p><h2>{t("mfaReset.title")}</h2></div><button type="button" className="icon-button" aria-label={t("crud.cancel")} onClick={onClose}>×</button></div>
      <p>{t("mfaReset.explain").replace("{name}", name)}</p>
      <p><small>{t("mfaReset.confirmWhy")}</small></p>
      {error && <div className="capability-notice" role="alert"><span>{error}</span></div>}
      <div className="form-grid">
        <label><span>{t("mfaReset.yourPassword")}</span><input type="password" required autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} data-testid="mfa-reset-password"/></label>
        <label><span>{t("mfaReset.yourCode")}</span><input required inputMode="numeric" autoComplete="one-time-code" maxLength={10} value={code} onChange={(e) => setCode(e.target.value)} data-testid="mfa-reset-code"/></label>
      </div>
      <div className="dialog-actions"><button type="button" className="secondary" onClick={onClose}>{t("crud.cancel")}</button><button type="submit" disabled={busy} data-testid="mfa-reset-submit">{t("mfaReset.submit")}</button></div>
    </form>
  </div>;
}
