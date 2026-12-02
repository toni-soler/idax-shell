import React, { useEffect, useState } from "react";
import { shellApi } from "./api.js";

const groupSecret = (secret) => (secret || "").replace(/(.{4})/g, "$1 ").trim();

const ERROR_KEYS = {
  INVALID_TOTP: "mfa.invalidCode",
  INVALID_RECOVERY_CODE: "mfa.invalidRecovery",
  CURRENT_PASSWORD_INCORRECT: "account.wrongPassword",
  MFA_DISABLED_GLOBALLY: "account.mfaDisabledGlobally",
  MFA_SETUP_EXPIRED: "account.setupExpired",
  RATE_LIMITED: "login.rateLimited",
};
const errorKey = (exception) => ERROR_KEYS[exception?.code] || "account.failed";

/**
 * The signed-in person's own two-step sign-in. A workspace may require it at sign-in, but never for a platform
 * superuser (IDAX Core rule): this panel is how anyone - superuser included - turns it on for themselves. The setup
 * key and the recovery codes live only in this component's state and are shown once; turning it off or getting new
 * codes asks again for the password and a current code.
 */
export default function AccountSecurity({ t }) {
  const [status, setStatus] = useState(null);
  const [setup, setSetup] = useState(null);
  const [codes, setCodes] = useState(null);
  const [saved, setSaved] = useState(false);
  const [action, setAction] = useState(null); // "disable" | "codes" while asking for password + code
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const load = () => shellApi.mfaStatus().then(setStatus).catch((exception) => setError(t(errorKey(exception))));
  useEffect(() => { load(); }, []);
  const run = async (fn) => {
    setBusy(true); setError("");
    try { await fn(); } catch (exception) { setError(t(errorKey(exception))); } finally { setBusy(false); setCode(""); setPassword(""); }
  };
  const start = () => run(async () => setSetup(await shellApi.mfaSetup()));
  const activate = (event) => { event.preventDefault(); run(async () => { const result = await shellApi.mfaActivate(code); setSetup(null); setCodes(result.codes); }); };
  const confirm = (event) => {
    event.preventDefault();
    run(async () => {
      if (action === "disable") { await shellApi.mfaDisable(password, code); setAction(null); await load(); }
      else { const result = await shellApi.mfaRecoveryCodes(password, code); setAction(null); setCodes(result.codes); }
    });
  };
  const finish = (event) => { event.preventDefault(); setCodes(null); setSaved(false); load(); };

  return <section className="account-security" data-testid="account-mfa">
    <h2>{t("account.mfaTitle")}</h2>
    <p className="lead">{t("account.mfaWhy")}</p>
    {error && <div className="capability-notice" role="alert" data-testid="account-mfa-error"><span>{error}</span></div>}
    {codes ? <form onSubmit={finish} data-testid="account-mfa-recovery">
      <h3>{t("mfa.recoveryTitle")}</h3><p>{t("mfa.recoveryHelp")}</p>
      <ol className="recovery-codes" data-testid="account-mfa-recovery-codes">{codes.map((item) => <li key={item}><code>{item}</code></li>)}</ol>
      <label className="check-field"><input type="checkbox" checked={saved} onChange={(e) => setSaved(e.target.checked)} data-testid="account-mfa-recovery-saved" /><span>{t("mfa.recoverySaved")}</span></label>
      <button disabled={!saved} data-testid="account-mfa-done">{t("account.done")}</button>
    </form> : setup ? <form onSubmit={activate} data-testid="account-mfa-setup">
      <p>{t("mfa.setupHelp")}</p>
      <div className="mfa-key"><span>{t("mfa.setupKey")}</span><code data-testid="account-mfa-secret">{groupSecret(setup.secret)}</code>
        <a href={setup.otpauthUri}>{t("mfa.setupOpenApp")}</a></div>
      <label>{t("mfa.setupCode")}<input value={code} onChange={(e) => setCode(e.target.value)} required autoComplete="one-time-code" inputMode="numeric" maxLength={8} data-testid="account-mfa-code" /></label>
      <div className="dialog-actions"><button type="button" className="secondary" onClick={() => setSetup(null)}>{t("account.cancel")}</button>
        <button disabled={busy} data-testid="account-mfa-activate">{t("account.activate")}</button></div>
    </form> : action ? <form onSubmit={confirm} data-testid="account-mfa-reauth">
      <p>{t(action === "disable" ? "account.disableHelp" : "account.newCodesHelp")}</p>
      <label>{t("account.password")}<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required autoComplete="current-password" data-testid="account-mfa-password" /></label>
      <label>{t("account.code")}<input value={code} onChange={(e) => setCode(e.target.value)} required autoComplete="one-time-code" maxLength={32} data-testid="account-mfa-reauth-code" /></label>
      <div className="dialog-actions"><button type="button" className="secondary" onClick={() => setAction(null)}>{t("account.cancel")}</button>
        <button disabled={busy} data-testid="account-mfa-confirm">{t(action === "disable" ? "account.disable" : "account.newCodes")}</button></div>
    </form> : status && <div data-testid={status.enabled ? "account-mfa-on" : "account-mfa-off"}>
      <p><strong>{status.enabled
        ? t("account.mfaOn").replace("{date}", new Date(status.activatedAt).toLocaleDateString()).replace("{count}", String(status.remainingRecoveryCodes))
        : t("account.mfaOff")}</strong></p>
      {status.enabled
        ? <div className="dialog-actions"><button type="button" className="secondary" onClick={() => setAction("codes")}>{t("account.newCodes")}</button>
            <button type="button" className="secondary" onClick={() => setAction("disable")} data-testid="account-mfa-disable">{t("account.disable")}</button></div>
        : <button type="button" onClick={start} disabled={busy} data-testid="account-mfa-enable">{t("account.enable")}</button>}
    </div>}
  </section>;
}
