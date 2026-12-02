import React from "react";
import { QRCodeSVG } from "qrcode.react";

export const groupSecret = (secret) => (secret ?? "").replace(/\s+/g, "").replace(/(.{4})/g, "$1 ").trim();

/**
 * The two-step setup key: a QR to scan with the phone, the same key in text for typing it in, and a link for an
 * authenticator on this device. The QR is drawn here from the otpauth:// URI (the server never makes or keeps an image).
 */
export default function MfaKey({ t, setup, testid }) {
  return <div className="mfa-key">
    <QRCodeSVG className="mfa-qr" value={setup.otpauthUri} size={184} marginSize={2} level="M" title={t("mfa.setupQr")} role="img" aria-label={t("mfa.setupQr")} data-testid={`${testid}-qr`} />
    <span>{t("mfa.setupKey")}</span><code data-testid={`${testid}-secret`}>{groupSecret(setup.secret)}</code>
    <a href={setup.otpauthUri} data-testid={`${testid}-link`}>{t("mfa.setupOpenApp")}</a></div>;
}
