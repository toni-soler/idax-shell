# Member notices

A service that works for a workspace (for instance a market built on the Shell that wants to remind a member that a
monthly agreement is about to end) sometimes needs to email a member when nobody is signed in. It must not hold
members' addresses, and it must not send mail by itself. The Shell already knows the address and the language and
already sends the Shell's own emails, so the service asks the Shell.

## The call

`POST /api/shell/v1/member-notices` with a service token (below):

```json
{
  "memberId": "<IDAX user id>",
  "defaultLanguage": "en",
  "texts": {
    "en": { "subject": "…", "heading": "…", "body": "Paragraph one\n\nParagraph two", "action": "Open" },
    "es": { "subject": "…", "heading": "…", "body": "…", "action": "Abrir" }
  },
  "link": "https://market.example/#/agreements"
}
```

Answer: `{"sent": true, "outcome": "SENT", "language": "es"}`. `outcome` is `SENT`, `MAIL_DISABLED` (this
installation sends no mail), `NO_EMAIL` (the member has no address) or `DELIVERY_FAILED` (worth trying later).

Refusals, as `{"error": CODE}`:

| Status | Code | When |
|---|---|---|
| 401 | | no valid token |
| 403 | `SERVICE_ONLY` | the caller is a person (whatever their permissions, superusers included) |
| 403 | `PERMISSION_DENIED` | the token lacks `shell.member-notices.send` |
| 404 | `MEMBER_NOT_FOUND` | not an active member of the token's workspace (also for people who exist elsewhere) |
| 400 | `INVALID_NOTICE` | missing member or texts, an unknown language, a blank or too long text |
| 400 | `INVALID_DEFAULT_LANGUAGE` | `defaultLanguage` is not one of the languages in `texts` |
| 400 | `LINK_NOT_ALLOWED` | the link's origin is not listed in `idax.shell.member-notices.link-origins` |

## What the Shell guarantees

- Only a **service** principal holding the permission for the token's workspace can send, and only to an active
  member of that same workspace.
- The service never learns the member's address or language choice beyond which language was used.
- Texts are plain text: the Shell escapes them, turns blank lines into paragraphs and puts them in the same frame as
  its other emails (greeting by name, the product's accent colour, "this message was generated automatically").
  Limits: subject and heading 160 characters, body 4000, action 60, up to 20 languages.
- Language: the member's (IDAX codes: `es`, `en`, `ca`, `eu`, `gl`, `de`, `fr`, `it`, `pt`, `pt-BR`, `jp`, `zh`;
  `en-GB`, `ja` and similar are folded the same way as everywhere in the Shell); `pt` and `pt-BR` stand in for each
  other; otherwise `defaultLanguage`.
- A link may only point to a listed origin (scheme, host and port), so a client allowed to send notices cannot send
  members elsewhere. With no origins configured, notices carry no link.
- The Shell keeps no record of notices beyond its log line (client, member, workspace, outcome, language). Deciding
  when to send, and never sending twice, is the service's job.

## Configuration

The Shell issues and accepts service tokens only when told to:

```
--idax.service-auth.issuer-enabled=true
--idax.service-auth.validation-enabled=true
--idax.service-auth.accepted-audience=idax-shell
--idax.service-auth.private-key-location=file:/run/secrets/service_private_key
--idax.service-auth.public-key-location=file:/run/secrets/service_public_key
--idax.shell.member-notices.link-origins=https://market.example
```

The service key pair is not the people's JWT key. Accepting service tokens does not change how people's tokens are
checked: Core picks the validator by the token's issuer.

Mail itself is the Shell's usual delivery (`IDAX_MAIL_ENABLED` and the SMTP settings, see the README).

## Provisioning a client

`scripts/service_client.sh` creates the client through Core's `service_principal_create`, adds a credential whose
secret is generated on the host (only its BCrypt hash reaches the database) and grants exactly the permissions given,
for one workspace and audience, through `service_principal_create_grant`. Running it again changes nothing; run it once
per workspace the service works for (the same secret serves every workspace, only the grant differs).

```sh
PG=<postgres container> CLIENT_ID=market-notices TENANT_ID=<workspace id> AUDIENCE=idax-shell \
PERMISSIONS=shell.member-notices.send SECRET_FILE=/path/to/market_notices_secret [SECRET_MODE=644] sh scripts/service_client.sh
```

The service then asks for a token with
`POST /api/service-auth/token {"clientId", "clientSecret", "tenantId", "audience": "idax-shell"}` and calls the notice
endpoint with it. To stop it: revoke the grant (per workspace) or the credential with Core's
`service_principal_revoke_grant` / `service_principal_revoke_credential`, or disable the client.
