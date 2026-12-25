#!/usr/bin/env bash
#
# Characterization tests for docker/root/etc/s6-overlay/s6-rc.d/init-spc-config/run.
#
# That script is a pure function from environment to /app/serverpackcreator/overrides.properties, and
# it fails *silently*: a wrong branch or a missing `$` produces a plausible-looking file, not an error.
# CLAUDE.md therefore requires a test here, so this executes the real script - unmodified, mounted
# read-only - inside the same base image the production Dockerfile uses. That image already provides
# `with-contenv` and `lsiown`, so nothing has to be stubbed and the script runs exactly as it does in a
# real container.
#
# Not wired into Gradle on purpose: the script lives outside every module and needs Docker, so a
# Gradle -> Docker dependency would cost more than it returns. test.yml's docker job runs it; so can you, by hand.
#
# Usage: docker/tests/init-spc-config-test.sh
# Exit:  0 = all assertions passed, 1 = one or more failed, 2 = cannot run (no Docker)

set -uo pipefail

readonly IMAGE="ghcr.io/linuxserver/baseimage-ubuntu:noble"
readonly SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly INIT_SCRIPT="${SCRIPT_DIR}/../root/etc/s6-overlay/s6-rc.d/init-spc-config/run"
readonly DEFAULTS="${SCRIPT_DIR}/../root/defaults/serverpackcreator.properties"

declare -i passed=0 failed=0

if ! docker info >/dev/null 2>&1; then
  echo "SKIP: Docker is not available - cannot execute the init script." >&2
  exit 2
fi

if [[ ! -f ${INIT_SCRIPT} ]]; then
  echo "FAIL: init script not found at ${INIT_SCRIPT}" >&2
  exit 1
fi

# Runs the real init script with the given `KEY=VALUE` environment and echoes the resulting
# overrides.properties. The script copies /defaults/serverpackcreator.properties, so that is provided
# too; its chown/stat block is exercised as-is. Both files are copied in with `docker cp` rather than
# bind-mounted, because Docker Desktop refuses a mount of a path outside its file-sharing list.
run_init() {
  local -a env_args=()
  local pair container
  for pair in "$@"; do
    env_args+=("-e" "${pair}")
  done
  container="$(docker create "${env_args[@]}" --entrypoint bash "${IMAGE}" -c \
    'mkdir -p /app/serverpackcreator /defaults && cp /spc-defaults.properties /defaults/serverpackcreator.properties && bash /init-run >/dev/null 2>&1; cat /app/serverpackcreator/overrides.properties')" || return 1
  docker cp "${INIT_SCRIPT}" "${container}:/init-run" >/dev/null
  docker cp "${DEFAULTS}" "${container}:/spc-defaults.properties" >/dev/null
  docker start --attach "${container}"
  docker rm --force "${container}" >/dev/null
}

# Asserts that the generated overrides.properties contains an exact line.
assert_line() {
  local description="$1" expected="$2" output="$3"
  if grep -Fxq -- "${expected}" <<<"${output}"; then
    echo "  PASS: ${description}"
    (( passed++ ))
  else
    echo "  FAIL: ${description}"
    echo "        expected line: ${expected}"
    echo "        actual output:"
    sed 's/^/          /' <<<"${output}" | grep -E "mongodb|loglevel|zip.exclude" || sed 's/^/          /' <<<"${output}"
    (( failed++ ))
  fi
}

# Asserts that no line of the generated file matches a pattern.
assert_no_match() {
  local description="$1" pattern="$2" output="$3"
  if grep -Eq -- "${pattern}" <<<"${output}"; then
    echo "  FAIL: ${description}"
    echo "        offending line(s):"
    grep -E -- "${pattern}" <<<"${output}" | sed 's/^/          /'
    (( failed++ ))
  else
    echo "  PASS: ${description}"
    (( passed++ ))
  fi
}

echo "=== Case 1: all five SPC_DATABASE_* set - full authenticated URI ==="
out="$(run_init \
  SPC_DATABASE_HOST=serverpackcreatordb \
  SPC_DATABASE_PORT=27017 \
  SPC_DATABASE_DB=serverpackcreatordb \
  SPC_DATABASE_USERNAME=spcuser \
  SPC_DATABASE_PASSWORD=spcpass)"
assert_line "authenticated URI is composed from the env" \
  'spring.mongodb.uri=mongodb\://spcuser\:spcpass@serverpackcreatordb\:27017/serverpackcreatordb' \
  "${out}"

echo "=== Case 2: auth-less Mongo (no username/password) - must still be a parseable URI ==="
# Spring Boot 4 hands any non-null spring.mongodb.uri straight to com.mongodb.ConnectionString,
# which rejects anything not starting with mongodb:// or mongodb+srv://. A degenerate value is a hard
# startup failure, so this must produce a valid auth-less URI - or no line at all.
out="$(run_init \
  SPC_DATABASE_HOST=serverpackcreatordb \
  SPC_DATABASE_PORT=27017 \
  SPC_DATABASE_DB=serverpackcreatordb)"
assert_no_match "no degenerate 'mongodb:' URI is written" \
  '^spring\.mongodb\.uri=mongodb\\?:$' "${out}"
assert_line "auth-less URI omits the credentials segment" \
  'spring.mongodb.uri=mongodb\://serverpackcreatordb\:27017/serverpackcreatordb' \
  "${out}"

echo "=== Case 2b: credentials are percent-encoded as UTF-8, so they survive both decoders ==="
# The raw values are what MongoDB's MONGODB_INITDB_ROOT_* receive, so they must reach the driver unchanged.
# Two decoders stand in between: Spring Boot reads overrides.properties as ISO-8859-1 and expands `\`
# escapes (`ß` became `Ã` + U+009F, `\t` a TAB, both rejected by SASLprep), and the connection string
# percent-decodes as UTF-8, turning `+` into a space. Encoding every byte outside RFC 3986's unreserved set
# leaves pure ASCII with no `\` and no `+`, which both decoders hand back as the original.
out="$(run_init \
  SPC_DATABASE_HOST=serverpackcreatordb \
  SPC_DATABASE_PORT=27017 \
  SPC_DATABASE_DB=serverpackcreatordb \
  'SPC_DATABASE_USERNAME=us:er' \
  'SPC_DATABASE_PASSWORD=ßü\t%+@:/" #$,<abc')"
assert_line "username and password are percent-encoded byte by byte" \
  'spring.mongodb.uri=mongodb\://us%3Aer\:%C3%9F%C3%BC%5Ct%25%2B%40%3A%2F%22%20%23%24%2C%3Cabc@serverpackcreatordb\:27017/serverpackcreatordb' \
  "${out}"

echo "=== Case 3: SPC_LOG_LEVEL is expanded, not written literally ==="
out="$(run_init SPC_LOG_LEVEL=DEBUG)"
assert_line "loglevel carries the value" \
  'de.griefed.serverpackcreator.loglevel=DEBUG' "${out}"
assert_no_match "loglevel is not the literal placeholder" \
  '\{S?PC?_?LOG_LEVEL\}|loglevel=\{' "${out}"

echo "=== Case 4: zip-exclude overrides are not wrapped in literal braces ==="
out="$(run_init \
  SPC_SERVERPACK_ZIP_EXCLUDE=server.jar,other.jar \
  SPC_SERVERPACK_ZIP_EXCLUDE_ENABLED=true)"
assert_line "zip.exclude carries the bare value" \
  'de.griefed.serverpackcreator.serverpack.zip.exclude=server.jar,other.jar' "${out}"
assert_line "zip.exclude.enabled carries the bare value" \
  'de.griefed.serverpackcreator.serverpack.zip.exclude.enabled=true' "${out}"
assert_no_match "no braces leak into any value" 'zip\.exclude(\.enabled)?=\{' "${out}"

echo "=== Case 5: unconditional lines are always present ==="
out="$(run_init SPC_LOG_LEVEL=INFO)"
assert_line "tomcat basedir is pinned to the app dir" \
  'server.tomcat.basedir=/app/serverpackcreator' "${out}"
assert_line "home is pinned to the app dir" \
  'de.griefed.serverpackcreator.home=/app/serverpackcreator' "${out}"

echo "=== Case 6: the reset's two variables reach the overrides, and an unset one writes nothing ==="
out="$(run_init SPC_RESET_ENABLED=true 'SPC_SCHEDULE_RESET=0 15 3 * * *')"
assert_line "SPC_RESET_ENABLED switches the reset" \
  'de.griefed.serverpackcreator.spring.reset.enabled=true' "${out}"
assert_line "SPC_SCHEDULE_RESET carries the cron, asterisks unexpanded" \
  'de.griefed.serverpackcreator.spring.schedules.reset=0 15 3 * * *' "${out}"
out="$(run_init SPC_LOG_LEVEL=INFO)"
assert_no_match "neither reset key is written without its variable" \
  'spring\.reset\.enabled|spring\.schedules\.reset' "${out}"

echo "=== Case 7: the upload limit's two variables reach the overrides, and an unset one writes nothing ==="
out="$(run_init SPC_UPLOAD_IP_RESTRICTION_ENABLED=false SPC_UPLOAD_IP_RESTRICTION_HOURLY_LIMIT=12)"
assert_line "SPC_UPLOAD_IP_RESTRICTION_ENABLED switches the limit" \
  'de.griefed.serverpackcreator.spring.upload-ip-restriction.enabled=false' "${out}"
assert_line "SPC_UPLOAD_IP_RESTRICTION_HOURLY_LIMIT carries the limit" \
  'de.griefed.serverpackcreator.spring.upload-ip-restriction.hourly-limit=12' "${out}"
out="$(run_init SPC_LOG_LEVEL=INFO)"
assert_no_match "neither upload-limit key is written without its variable" \
  'upload-ip-restriction' "${out}"

echo "=== Case 7b: the generation limit's three variables reach the overrides, and an unset one writes nothing ==="
out="$(run_init SPC_GENERATION_IP_RESTRICTION_ENABLED=false SPC_GENERATION_IP_RESTRICTION_HOURLY_LIMIT=20 \
  SPC_GENERATION_QUEUE_CAPACITY=80)"
assert_line "SPC_GENERATION_IP_RESTRICTION_ENABLED switches the limit" \
  'de.griefed.serverpackcreator.spring.generation-ip-restriction.enabled=false' "${out}"
assert_line "SPC_GENERATION_IP_RESTRICTION_HOURLY_LIMIT carries the limit" \
  'de.griefed.serverpackcreator.spring.generation-ip-restriction.hourly-limit=20' "${out}"
assert_line "SPC_GENERATION_QUEUE_CAPACITY carries the capacity" \
  'de.griefed.serverpackcreator.spring.generation-queue.capacity=80' "${out}"
out="$(run_init SPC_LOG_LEVEL=INFO)"
assert_no_match "no generation key is written without its variable" \
  'generation-ip-restriction|generation-queue' "${out}"

echo "=== Case 8: the scan's and the ban's seven variables reach the overrides, and an unset one writes nothing ==="
out="$(run_init SPC_SECURITY_CLAMAV_ENABLED=true SPC_SECURITY_CLAMAV_HOST=clamav SPC_SECURITY_CLAMAV_PORT=3310 \
  SPC_SECURITY_CLAMAV_TIMEOUT_SECONDS=600 SPC_SECURITY_CLAMAV_FAIL_OPEN=false \
  SPC_SECURITY_CLAMAV_MAX_CONCURRENT_SCANS=4 SPC_SECURITY_BAN_UPLOADER_IP=false)"
for line in 'clamav.enabled=true' 'clamav.host=clamav' 'clamav.port=3310' 'clamav.timeout-seconds=600' \
  'clamav.fail-open=false' 'clamav.max-concurrent-scans=4' 'ban-uploader-ip=false'; do
  assert_line "the ${line%%=*} variable reaches the overrides" \
    "de.griefed.serverpackcreator.spring.security.${line}" "${out}"
done
out="$(run_init SPC_LOG_LEVEL=INFO)"
assert_no_match "no scan or ban key is written without its variable" \
  'spring\.security\.' "${out}"

echo "=== Case 8b: the quarantine's two variables reach the overrides, and an unset one writes nothing ==="
out="$(run_init SPC_QUARANTINE_BUDGET_MB=20480 SPC_QUARANTINE_FREE_SPACE_FLOOR_MB=1024)"
assert_line "SPC_QUARANTINE_BUDGET_MB carries the budget" \
  'de.griefed.serverpackcreator.spring.quarantine.budget-mb=20480' "${out}"
assert_line "SPC_QUARANTINE_FREE_SPACE_FLOOR_MB carries the floor" \
  'de.griefed.serverpackcreator.spring.quarantine.free-space-floor-mb=1024' "${out}"
out="$(run_init SPC_LOG_LEVEL=INFO)"
assert_no_match "no quarantine key is written without its variable" \
  'spring\.quarantine\.' "${out}"

echo "=== Case 9: the two address lists reach the overrides as written, IPv6 ranges included ==="
out="$(run_init 'SPC_SECURITY_IP_WHITELIST=172.9.0.1,192.168.178.1,10.8.0.0/16' \
  'SPC_SECURITY_IP_BLACKLIST=80.234.0.0/16,2.95.255.126,2001:db8::/32')"
assert_line "SPC_SECURITY_IP_WHITELIST carries the whitelist" \
  'de.griefed.serverpackcreator.spring.security.ip-whitelist=172.9.0.1,192.168.178.1,10.8.0.0/16' "${out}"
assert_line "SPC_SECURITY_IP_BLACKLIST carries the blacklist" \
  'de.griefed.serverpackcreator.spring.security.ip-blacklist=80.234.0.0/16,2.95.255.126,2001:db8::/32' "${out}"

echo "=== Case 9b: an address list that is set but empty writes nothing, and does not disturb the other ==="
out="$(run_init 'SPC_SECURITY_IP_WHITELIST=' 'SPC_SECURITY_IP_BLACKLIST=80.234.0.0/16')"
assert_no_match "an empty SPC_SECURITY_IP_WHITELIST writes no whitelist line" 'ip-whitelist' "${out}"
assert_line "the blacklist beside an empty whitelist is still written" \
  'de.griefed.serverpackcreator.spring.security.ip-blacklist=80.234.0.0/16' "${out}"

echo
echo "===================================="
echo " passed: ${passed}   failed: ${failed}"
echo "===================================="
(( failed == 0 )) || exit 1
