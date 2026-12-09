package io.github.tonisoler.idaxshell.notices;

/**
 * What happened to a notice: SENT (handed to the mail server), MAIL_DISABLED (this installation sends no mail),
 * NO_EMAIL (the member has no address) or DELIVERY_FAILED (worth trying again later). The language it was written in
 * is returned; the address never is.
 */
public record MemberNoticeResult(boolean sent, String outcome, String language) {}
