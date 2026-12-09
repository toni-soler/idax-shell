#!/bin/sh
# Provision (or re-check) a service client that asks this Shell for client-credentials tokens
# (POST /api/service-auth/token). Safe to run again: it creates only what is missing.
#
#   PG=<postgres container> CLIENT_ID=<id> TENANT_ID=<uuid> AUDIENCE=<audience> PERMISSIONS=<a,b> \
#   SECRET_FILE=<path> [SECRET_MODE=600] [DISPLAY_NAME=<text>] [DB=idax] [ACTOR=<operator>] sh scripts/service_client.sh
#
# - The client is created through idax_core.service_principal_create, the grant through
#   idax_core.service_principal_create_grant (with the tenant context set), as Core's runbooks require.
# - The secret is generated on this host into SECRET_FILE when that file does not exist, and only its
#   BCrypt hash (pgcrypto, the same $2a$ format Core's BCryptPasswordEncoder checks) reaches the database. The secret
#   travels to psql on stdin, never on a command line, and is never printed. A credential is added only when no active
#   one already matches the secret, so re-running changes nothing. The file is SECRET_MODE (600 by default); a
#   Compose file secret read by a container's non-root user needs 644, inside a directory only its owner can enter
#   (mode 700, as the script creates it).
# - The grant gets exactly PERMISSIONS for that one tenant and audience (re-running with other permissions replaces
#   them). Revoke with idax_core.service_principal_revoke_grant / _revoke_credential.
#
# Example (FreeFolk Market member notices, docs/MEMBER_NOTICES.md):
#   PG=stir-prod-postgres-1 CLIENT_ID=ffm-member-notices TENANT_ID=<tenant> AUDIENCE=idax-shell \
#   PERMISSIONS=shell.member-notices.send SECRET_FILE=<ffm>/deploy/.local/secrets/ffm_shell_notices_secret SECRET_MODE=644 \
#   sh scripts/service_client.sh
set -eu

fail() { echo "service_client: $*" >&2; exit 1; }
: "${PG:?PG (postgres container) is required}" "${CLIENT_ID:?}" "${TENANT_ID:?}" "${AUDIENCE:?}" "${PERMISSIONS:?}" "${SECRET_FILE:?}"
DB=${DB:-idax}
DISPLAY_NAME=${DISPLAY_NAME:-$CLIENT_ID}
ACTOR=${ACTOR:-operator:$(id -un 2>/dev/null || echo unknown)}

echo "$CLIENT_ID" | grep -Eq '^[a-z0-9][a-z0-9._-]{2,119}$' || fail "CLIENT_ID must be 3-120 of a-z 0-9 . _ -"
echo "$TENANT_ID" | grep -Eqi '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' || fail "TENANT_ID must be a UUID"
echo "$AUDIENCE" | grep -Eq '^[a-z0-9][a-z0-9._-]{1,119}$' || fail "AUDIENCE must be a-z 0-9 . _ -"
echo "$PERMISSIONS" | grep -Eq '^[A-Za-z0-9._-]+(,[A-Za-z0-9._-]+)*$' || fail "PERMISSIONS must be a comma-separated list"
echo "$DISPLAY_NAME" | grep -Eq "^[^'\\\\]{1,200}$" || fail "DISPLAY_NAME must be 1-200 characters without quotes"
echo "$ACTOR" | grep -Eq "^[^'\\\\]{1,200}$" || fail "ACTOR must be 1-200 characters without quotes"

if [ ! -s "$SECRET_FILE" ]; then
  umask 077
  [ -d "$(dirname "$SECRET_FILE")" ] || { mkdir -p "$(dirname "$SECRET_FILE")"; chmod 700 "$(dirname "$SECRET_FILE")"; }
  head -c 32 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=\n' > "$SECRET_FILE"
  echo "service_client: generated a new secret in $SECRET_FILE"
fi
SECRET_MODE=${SECRET_MODE:-600}
echo "$SECRET_MODE" | grep -Eq '^6[04][04]$' || fail "SECRET_MODE must be 600, 640 or 644"
chmod "$SECRET_MODE" "$SECRET_FILE"
SECRET=$(cat "$SECRET_FILE")
echo "$SECRET" | grep -Eq '^[A-Za-z0-9_-]{32,200}$' || fail "the secret in $SECRET_FILE is not 32-200 URL-safe characters"
PERMISSION_ARRAY=$(echo "$PERMISSIONS" | sed "s/,/','/g")

docker exec -i "$PG" sh -c "psql -v ON_ERROR_STOP=1 -X -q -A -t -U \"\${POSTGRES_USER:-postgres}\" -d '$DB'" <<SQL
\set client '$CLIENT_ID'
\set name '$DISPLAY_NAME'
\set tenant '$TENANT_ID'
\set audience '$AUDIENCE'
\set actor '$ACTOR'
\set secret '$SECRET'
SET search_path = idax_core, public;
BEGIN;
SELECT NOT EXISTS (SELECT 1 FROM idax_core.service_principal WHERE client_id = :'client') AS missing \gset
\if :missing
SELECT 'created service client ' || service_principal_id FROM idax_core.service_principal_create(gen_random_uuid(), :'client', :'name');
\endif
SELECT service_principal_id AS sp, enabled AS sp_enabled FROM idax_core.service_principal WHERE client_id = :'client' \gset
SELECT NOT EXISTS (SELECT 1 FROM idax_core.service_principal_credential
  WHERE service_principal_id = :'sp' AND revoked_at IS NULL AND secret_hash = crypt(:'secret', secret_hash)) AS new_credential \gset
\if :new_credential
INSERT INTO idax_core.service_principal_credential (credential_id, service_principal_id, secret_hash, created_by)
  VALUES (gen_random_uuid(), :'sp', crypt(:'secret', gen_salt('bf', 10)), :'actor');
INSERT INTO idax_core.service_principal_audit (audit_id, service_principal_id, client_id, event_type, result, actor)
  VALUES (gen_random_uuid(), :'sp', :'client', 'SERVICE_CREDENTIAL_CREATED', 'SUCCESS', :'actor');
SELECT 'added a credential for the secret file';
\else
SELECT 'credential already matches the secret file';
\endif
SELECT set_config('app.tenant_id', :'tenant', true);
SELECT 'grant ' || grant_id || ': tenant ' || tenant_id || ', audience ' || audience || ', permissions ' || array_to_string(permissions, ',')
  FROM idax_core.service_principal_create_grant(gen_random_uuid(), :'sp', :'tenant'::uuid, :'audience',
    ARRAY['$PERMISSION_ARRAY']::text[], :'actor');
COMMIT;
SELECT CASE WHEN :'sp_enabled'::boolean THEN 'client ' || :'client' || ' is enabled' ELSE 'WARNING: client ' || :'client' || ' is disabled' END;
SQL
