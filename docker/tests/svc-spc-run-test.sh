#!/usr/bin/env bash
#
# Characterization tests for docker/root/etc/s6-overlay/s6-rc.d/svc-spc/run, the command that starts the
# application in the image.
#
# It fails silently too: a misplaced option is either ignored by the JVM or handed to the application as an
# argument. So this runs the real script, unmodified, in the production base image, with `s6-notifyoncheck`, `cd`,
# `s6-setuidgid` and `java` replaced by stubs that pass control along, `java` printing the arguments it received one
# per line. test.yml's docker job runs it beside init-spc-config-test.sh; so can you, by hand.
#
# Usage: docker/tests/svc-spc-run-test.sh
# Exit:  0 = all assertions passed, 1 = one or more failed, 2 = cannot run (no Docker)

set -uo pipefail

readonly IMAGE="ghcr.io/linuxserver/baseimage-ubuntu:noble"
readonly SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
readonly RUN_SCRIPT="${SCRIPT_DIR}/../root/etc/s6-overlay/s6-rc.d/svc-spc/run"

declare -i passed=0 failed=0

if ! docker info >/dev/null 2>&1; then
  echo "SKIP: Docker is not available - cannot execute the run script." >&2
  exit 2
fi

# The stubs. `s6-notifyoncheck` drops its own options (`-c` takes the check command) and runs the rest; `cd` and
# `s6-setuidgid` each drop their one argument, as the real execline programs do after acting on it.
readonly STUBS='
mkdir -p /stubs
printf "%s\n" "#!/bin/bash" "while [[ \$1 == -* ]]; do case \$1 in -c|-d|-n|-w|-t|-s) [[ \$1 == -d ]] && shift || shift 2 ;; *) shift ;; esac; done" "exec \"\$@\"" > /stubs/s6-notifyoncheck
printf "%s\n" "#!/bin/bash" "shift" "exec \"\$@\"" > /stubs/cd
printf "%s\n" "#!/bin/bash" "shift" "exec \"\$@\"" > /stubs/s6-setuidgid
printf "%s\n" "#!/bin/bash" "printf \"ARG %s\n\" \"\$@\"" > /stubs/java
chmod +x /stubs/*
'

# Runs the real script with the given `KEY=VALUE` environment and echoes the `ARG` lines `java` received. A file
# whose name an unquoted `address=*:5005` would expand to sits in the working directory, so globbing shows.
run_service() {
  local -a env_args=()
  local pair container
  for pair in "$@"; do
    env_args+=("-e" "${pair}")
  done
  container="$(docker create ${env_args[@]+"${env_args[@]}"} --entrypoint bash "${IMAGE}" -c \
    "${STUBS}"'cd /tmp && touch -- "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=GLOBBED:5005" && PATH=/stubs:$PATH bash /svc-run')" || return 1
  docker cp "${RUN_SCRIPT}" "${container}:/svc-run" >/dev/null
  docker start --attach "${container}" | grep '^ARG '
  docker rm --force "${container}" >/dev/null
}

assert_equal() {
  local description="$1" expected="$2" actual="$3"
  if [[ "${expected}" == "${actual}" ]]; then
    echo "  PASS: ${description}"
    (( passed++ ))
  else
    echo "  FAIL: ${description}"
    diff <(echo "${expected}") <(echo "${actual}") | sed 's/^/        /'
    (( failed++ ))
  fi
}

readonly UNCHANGED='ARG --enable-native-access=ALL-UNNAMED
ARG -jar
ARG -Djava.io.tmpdir=/app/serverpackcreator/temp
ARG /app/serverpackcreator/serverpackcreator.jar
ARG -web
ARG --home
ARG /app/serverpackcreator'

echo "svc-spc/run"

assert_equal "without SPC_JVM_OPTIONS the command is unchanged" "${UNCHANGED}" "$(run_service)"
assert_equal "an empty SPC_JVM_OPTIONS leaves it unchanged" "${UNCHANGED}" "$(run_service "SPC_JVM_OPTIONS=")"

readonly WITH_DEBUGGER='ARG --enable-native-access=ALL-UNNAMED
ARG -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005
ARG -Xmx2g
ARG -jar
ARG -Djava.io.tmpdir=/app/serverpackcreator/temp
ARG /app/serverpackcreator/serverpackcreator.jar
ARG -web
ARG --home
ARG /app/serverpackcreator'

assert_equal "SPC_JVM_OPTIONS reaches the JVM as options, word by word, before -jar and never globbed" \
  "${WITH_DEBUGGER}" \
  "$(run_service "SPC_JVM_OPTIONS=-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005  -Xmx2g")"

echo
echo "passed: ${passed}, failed: ${failed}"
(( failed == 0 )) || exit 1
