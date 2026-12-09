# IDAX Shell

IDAX Shell completes the public open-core distribution around IDAX Core
Runtime. It is an independently authored Spring Boot host and React shell. It
does not contain or redistribute any private application, API, frontend,
legacy integration or generator source.

## What is included

- the architecture and reuse gate for login, JWT, secure first-owner bootstrap,
  tenants, users, memberships, roles and permissions;
- responsive base navigation and versioned frontend extension discovery;
- two-step sign-in (TOTP): required per workspace at sign-in, or turned on by anyone for their own account
  under **My account** (`/api/shell/v1/me/mfa`) - the only way for a platform superuser, whom the Core never
  forces; needs `IDAX_SECURITY_MFA_ENABLED=true` and `IDAX_SECURITY_ENCRYPTION_KEY`;
- changing one's own password under **My account** (`/api/shell/v1/me/password`): the current password proves
  who you are (wrong attempts count towards the sign-in lockout), at least 10 characters, LOCAL accounts only;
- welcome email with a temporary password when an administrator creates a LOCAL user: Core's own mail delivery,
  off unless `IDAX_MAIL_ENABLED=true` and `SPRING_MAIL_HOST`/`SPRING_MAIL_USERNAME`/`SPRING_MAIL_PASSWORD` are set
  (`IDAX_MAIL_FROM`, `IDAX_MAIL_FROM_NAME`, `IDAX_MAIL_FRONTEND_URL` for the sign-in link). The message is the
  Shell's: `IDAX_WELCOME_PRODUCT_NAME` (subject and heading), `IDAX_WELCOME_ACCENT_COLOR` (#hex) and
  `IDAX_WELCOME_PASSWORD_HINT` (where the person changes the temporary password, per language:
  `es=Mi perfil → Cambiar contraseña|en=My profile → Change password|...`; empty for the Shell's own path) present
  the product it signs into. The email is only sent when the account is new: removing a user ends their membership but
  keeps the account and its password, so adding them back with an empty password is refused (`USER_EXISTS_SET_PASSWORD`);
- resetting a member's two-step verification (lost or replaced phone) from the users list (`POST /users/{id}/mfa/reset`,
  `system.users.update`): the administrator confirms with their own password and a fresh code from their own
  authenticator (claimed through Core's operation approval, so an administrator without two-step verification cannot
  reset anyone's); never one's own, never a platform superuser, only LOCAL members of the workspace who have it on.
  Core clears it (audited as `MFA_RESET_BY_ADMIN`) and the member is told by email, in their language, who did it.
  The list shows who has it on;
- the membership type is Member, Administrator or Owner (`user`/`admin`/`owner`, anything else is refused): it grants
  no permission (roles do), but administrators and owners administer the workspace and STIR treats them as the
  community authority while ordinary governance is not enabled;
- every member has a language (IDAX Core's `default_language` preference, per workspace): the administrator picks it
  when creating or editing the user (`language` on `/users`, preset to their own), and the person changes it by picking
  another language while signed in (`/api/shell/v1/me/language`, which front doors built on the Shell also use). The
  welcome email and every later communication are written in it (`CommunicationLanguages` + `CommunicationTexts`, whose
  words live in `src/main/resources/i18n/communications_*.properties` for the 12 IDAX languages); people with none get
  `IDAX_DEFAULT_LANGUAGE` (default `es`);
- [member notices](docs/MEMBER_NOTICES.md) (`POST /api/shell/v1/member-notices`): a service with a client-credentials
  token (audience `idax-shell`, permission `shell.member-notices.send`, one grant per workspace) asks the Shell to email
  one member of that workspace. The service writes the words in the languages it has; the Shell picks the member's,
  escapes the text, frames it like its other emails and only allows links to `idax.shell.member-notices.link-origins`.
  The service never sees the member's address or language. `scripts/service_client.sh` provisions such a client;
- [module role templates](docs/MODULE_ROLE_TEMPLATES.md): an extension declares the roles it
  needs; the Shell keeps them in every workspace and new members join with the default ones;
- a production-oriented Compose topology for PostgreSQL, Core, Shell, Ledger,
  osTRIS and Caddy;
- CycloneDX SBOM generation and guarded public-source promotion scripts.

Read [ARCHITECTURE.md](ARCHITECTURE.md), the
[capability reuse matrix](docs/CAPABILITY_REUSE_MATRIX.md) and the
[open-core boundary](docs/OPEN_CORE_BOUNDARIES.md) before contributing. Version
0.4.0 builds on the first complete local-development preview with effective
permission visibility and manifest-driven third-party module extensions.

To open all public repositories together and exercise the current source-built
local stack, follow the [VS Code local development quick steps](docs/LOCAL_DEVELOPMENT.md).
The staged path from the private behavioral reference to a complete public host
is documented in the [functional extraction plan](docs/FUNCTIONAL_EXTRACTION_PLAN.md).

## Build

Requirements: Java 21, Maven 3.9, Node 22 and Docker Compose v2.

```sh
mvn verify
cd frontend
npm ci
npm test
npm run build
```

The Core binary is resolved from its public Maven repository and remains under
its own binary license.

## Linux installation

1. Clone this repository at a signed release tag.
2. Clone the public Core Runtime repository into
   `vendor/idax-core-runtime`, check out the compatible release and verify its
   published checksum.
3. Create Docker secrets named `postgres_password`, `jwt_private_key`,
   `jwt_public_key` and `bootstrap_token`. Use at least 32 random bytes for the
   bootstrap token and an RSA key of at least 3072 bits.
4. Set `IDAX_HOSTNAME` and immutable image references in `.env`.
5. Run `docker compose config`, then `docker compose up -d`.
6. Call `POST /api/shell/v1/bootstrap` once with the bootstrap secret in
   `X-Bootstrap-Token`, then remove that secret from the service definition and
   redeploy.

The bundled Compose file assumes Docker Swarm-style external secrets. For plain
Compose, use an external secret provider or bind read-only root-owned files
under `/run/secrets`; never store secret values in `.env`.

## Updates

Pin every image by digest. Back up first, pull the new tags, inspect release
notes and SBOMs, run migration jobs, then roll backends one at a time. Flyway
migrations are forward-only; application rollback never reverses an applied
schema migration.

## Backup and restore

Take encrypted `pg_dump --format=custom` backups and separately back up Caddy
state and external secret metadata. Test restoration regularly on an isolated
network. Restore PostgreSQL before starting migration jobs or application
containers; rotate service credentials after any disaster recovery event.

## Operations

Monitor `/actuator/health/readiness`, certificate renewal, PostgreSQL capacity,
authentication failures and migration status. Restrict the database network,
run containers as non-root, forward logs to an external store and alert on any
unexpected bootstrap request after installation.

## Safe synchronization

The promotion tool only accepts a closed allowlist manifest conforming to
`sync/export-manifest.schema.json`, pins an immutable source commit and scans
for secrets and environment-specific paths. Reusable code should first be
extracted into a separately reviewed, licensed public component; Shell can then
consume it one-to-one. The exporter only produces drift reports or changes on a
review branch and cannot publish silently to the default branch.
