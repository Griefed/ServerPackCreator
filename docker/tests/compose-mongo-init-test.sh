#!/usr/bin/env bash
#
# Tests that each compose file's database service initialises the way the application needs.
#
# For every case this brings up only `serverpackcreatordb` from a copy of the compose file, under a
# throwaway project name, with fresh volumes and no published ports, so a running dev stack is untouched.
# It then asserts what the init produced, because a wrong variable name or an init script that reads one
# the entrypoint never sets fails silently: the container starts, and only the application's login fails.
#
#   - the entrypoint logs no deprecation warning for the variables the file sets;
#   - the user the `init-mongo` script creates authenticates against the init database, with readWrite;
#   - the root user authenticates against `admin`, which is what the README's updateUser() advice needs.
#
# Credentials are read back from `docker compose config` by suffix, so the test does not depend on which
# variable names the file uses. The deployment file's placeholders are filled with each case's values.
#
# Usage: docker/tests/compose-mongo-init-test.sh
# Exit:  0 = all assertions passed, 1 = one or more failed, 2 = cannot run (no Docker)

set -uo pipefail

readonly SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly DOCKER_DIR="${SCRIPT_DIR}/.."
readonly SERVICE="serverpackcreatordb"

declare -i passed=0 failed=0

if ! docker info >/dev/null 2>&1; then
  echo "SKIP: Docker is not available." >&2
  exit 2
fi

work_dir="$(mktemp -d)"
project=""
cleanup() {
  [[ -n ${project} ]] && docker compose -p "${project}" -f "${work_dir}/compose.yml" -f "${work_dir}/no-ports.yml" \
    down -v >/dev/null 2>&1
  rm -rf "${work_dir}"
}
trap cleanup EXIT

cat >"${work_dir}/no-ports.yml" <<EOF
services:
  ${SERVICE}:
    ports: !reset []
EOF

pass() { echo "  PASS: $1"; (( passed++ )); }
fail() { echo "  FAIL: $1"; [[ -n ${2:-} ]] && sed 's/^/        /' <<<"$2"; (( failed++ )); }

# Prints the value of the db service's environment variable whose name ends in the given suffix.
env_value() {
  docker compose -p "${project}" -f "${work_dir}/compose.yml" config --format json |
    python3 -c 'import json,sys; env=json.load(sys.stdin)["services"][sys.argv[1]].get("environment") or {}
print(next((v for k, v in env.items() if k.endswith(sys.argv[2])), ""))' "${SERVICE}" "$2"
}

percent_encode() { python3 -c 'import sys, urllib.parse; print(urllib.parse.quote(sys.argv[1], safe=""))' "$1"; }

# Runs mongosh inside the db container against a connection string and prints the authenticated users.
authenticated_as() {
  docker compose -p "${project}" -f "${work_dir}/compose.yml" -f "${work_dir}/no-ports.yml" exec -T "${SERVICE}" \
    mongosh --quiet "$1" --eval 'JSON.stringify(db.runCommand({connectionStatus: 1}).authInfo.authenticatedUserRoles)' 2>&1
}

# run_case <description> <compose file> [<username> <password>]
# The username and password replace the deployment file's placeholders; the dev file brings its own.
run_case() {
  local description="$1" source_file="$2" username="${3:-}" password="${4:-}"
  echo "=== ${description} ==="
  project="spc-compose-test-$$-${RANDOM}"
  python3 - "${source_file}" "${work_dir}/compose.yml" "${username}" "${password}" <<'EOF'
import sys
text = open(sys.argv[1], encoding="utf-8").read()
if sys.argv[3]:
    text = text.replace("<DB_ROOT_USERNAME>", sys.argv[3]).replace("<DB_ROOT_PASSWORD>", sys.argv[4])
open(sys.argv[2], "w", encoding="utf-8").write(text)
EOF
  local root_user root_password database
  root_user="$(env_value "${project}" INITDB_ROOT_USERNAME)"
  root_password="$(env_value "${project}" INITDB_ROOT_PASSWORD)"
  database="$(env_value "${project}" INITDB_DATABASE)"

  docker compose -p "${project}" -f "${work_dir}/compose.yml" -f "${work_dir}/no-ports.yml" \
    up -d "${SERVICE}" >/dev/null 2>&1 || { fail "the db service starts"; return; }

  # The entrypoint initialises against a temporary, forked mongod, then starts the real one as its child
  # with --bind_ip_all. Checking earlier can reach the temporary one, which shuts down underneath the next check.
  local attempt server=""
  for attempt in $(seq 1 90); do
    server="$(docker compose -p "${project}" -f "${work_dir}/compose.yml" exec -T "${SERVICE}" sh -c \
      'for p in /proc/[0-9]*; do tr "\0" " " <"$p/cmdline" 2>/dev/null; echo; done' 2>/dev/null |
      grep -E '^mongod .*--bind_ip_all' | grep -v -- '--fork')"
    [[ -n ${server} ]] && break
    sleep 2
  done
  if [[ -z ${server} ]]; then
    fail "the database finishes initialising" \
      "$(docker compose -p "${project}" -f "${work_dir}/compose.yml" logs "${SERVICE}" 2>&1 | grep -vE '\| (admin> )?\{' | tail -8)"
  fi
  sleep 2

  local app_uri root_uri app_roles
  app_uri="mongodb://$(percent_encode "${root_user}"):$(percent_encode "${root_password}")@localhost:27017/${database}"
  root_uri="mongodb://$(percent_encode "${root_user}"):$(percent_encode "${root_password}")@localhost:27017/admin"
  app_roles="$(authenticated_as "${app_uri}")"

  local logs
  logs="$(docker compose -p "${project}" -f "${work_dir}/compose.yml" logs "${SERVICE}" 2>&1)"
  if grep -qi 'deprecated' <<<"${logs}"; then
    fail "the entrypoint logs no deprecation warning" "$(grep -i deprecated <<<"${logs}" | sort -u)"
  else
    pass "the entrypoint logs no deprecation warning"
  fi

  if grep -q "\"readWrite\"" <<<"${app_roles}" && grep -q "\"db\":\"${database}\"" <<<"${app_roles}"; then
    pass "the init script's user authenticates against ${database} with readWrite"
  else
    fail "the init script's user authenticates against ${database} with readWrite" "${app_roles}"
  fi

  local root_roles
  root_roles="$(authenticated_as "${root_uri}")"
  if grep -q '"role":"root"' <<<"${root_roles}"; then
    pass "the root user authenticates against admin with the raw password"
  else
    fail "the root user authenticates against admin with the raw password" "${root_roles}"
  fi

  docker compose -p "${project}" -f "${work_dir}/compose.yml" -f "${work_dir}/no-ports.yml" down -v >/dev/null 2>&1
  project=""
}

run_case "dev stack" "${DOCKER_DIR}/docker-compose-dev.yml"
run_case "deployment file, plain password" "${DOCKER_DIR}/docker-compose.yml" spcuser 'plain-Passw0rd'
run_case "deployment file, password with non-ASCII and URI-reserved characters" \
  "${DOCKER_DIR}/docker-compose.yml" spcuser 'ßü+@:/%pw'
# The image's entrypoint creates the root user by pasting the password into a JavaScript template literal:
# `\t` becomes a TAB that SASLprep rejects and a backtick ends the literal, so the root user is never created.
# The init script must leave both users with the raw value regardless.
run_case "deployment file, password with a backslash escape and a backtick" \
  "${DOCKER_DIR}/docker-compose.yml" spcuser 'a\tb`c\\d'

echo
echo "===================================="
echo " passed: ${passed}   failed: ${failed}"
echo "===================================="
(( failed == 0 )) || exit 1
