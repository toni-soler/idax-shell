import React, { useState } from "react";
import { shellApi } from "./api.js";

const MIN_LENGTH = 10;
const ERROR_KEYS = {
  CURRENT_PASSWORD_INCORRECT: "account.wrongPassword",
  PASSWORD_TOO_SHORT: "password.tooShort",
  PASSWORD_TOO_LONG: "password.tooLong",
  NEW_PASSWORD_MUST_BE_DIFFERENT: "password.same",
  PASSWORD_CHANGE_LOCAL_ONLY: "password.localOnly",
  RATE_LIMITED: "login.rateLimited",
};

/**
 * Change one's own password, for instance the temporary one the welcome email sent. The passwords live only in this
 * component's state and are cleared after every attempt.
 */
export default function AccountPassword({ t }) {
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [repeat, setRepeat] = useState("");
  const [error, setError] = useState("");
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);
  const submit = async (event) => {
    event.preventDefault();
    setError(""); setDone(false);
    if (next.length < MIN_LENGTH) { setError(t("password.tooShort")); return; }
    if (next !== repeat) { setError(t("password.mismatch")); return; }
    setBusy(true);
    try { await shellApi.changePassword(current, next); setDone(true); }
    catch (exception) { setError(t(ERROR_KEYS[exception?.code] || "account.failed")); }
    finally { setBusy(false); setCurrent(""); setNext(""); setRepeat(""); }
  };
  return <section className="account-security" data-testid="account-password">
    <h2>{t("password.title")}</h2>
    <p className="lead">{t("password.help")}</p>
    {error && <div className="capability-notice" role="alert" data-testid="account-password-error"><span>{error}</span></div>}
    {done && <div className="capability-notice" role="status" data-testid="account-password-changed"><span>{t("password.changed")}</span></div>}
    <form onSubmit={submit}>
      <label>{t("account.password")}<input type="password" value={current} onChange={(e) => setCurrent(e.target.value)} required autoComplete="current-password" data-testid="account-password-current" /></label>
      <label>{t("password.new")}<input type="password" value={next} onChange={(e) => setNext(e.target.value)} required minLength={MIN_LENGTH} autoComplete="new-password" data-testid="account-password-new" /></label>
      <label>{t("password.confirm")}<input type="password" value={repeat} onChange={(e) => setRepeat(e.target.value)} required autoComplete="new-password" data-testid="account-password-repeat" /></label>
      <button disabled={busy} data-testid="account-password-submit">{t("password.submit")}</button>
    </form>
  </section>;
}
