#!/bin/bash
# Runs an x86_64 AppImage in an x86_64 Alpine container, which has no glibc at all, and fails unless:
#  - every shared object in it resolves its libraries from the bundle alone;
#  - `-help` exits 0;
#  - a DNS lookup through the bundled Java works, with no nsswitch.conf and with a systemd-style one naming modules the
#    bundle does not carry.
# Usage: misc/test-appimage-musl.sh <AppImage>
set -euo pipefail
APPIMAGE="${1:?usage: $0 <AppImage>}"
ALPINE_IMAGE="alpine:3.22@sha256:49340b346798875b5592e5d420241f2f9cfba5f47e62ebb1446a1b34734e898f"

CONTAINER="$(docker create --platform linux/amd64 "$ALPINE_IMAGE" sleep 1800)"
trap 'docker rm -f "$CONTAINER" > /dev/null 2>&1 || true' EXIT
docker start "$CONTAINER" > /dev/null
docker cp "$APPIMAGE" "$CONTAINER:/tmp/test.AppImage"

docker exec -i "$CONTAINER" sh -s << 'INNER_EOF'
set -u
cd /tmp
# The AppImage magic sits at ELF offset 8, where QEMU's binfmt_misc pattern expects zeros, so an emulated host refuses to
# exec it; a copy with those bytes zeroed runs anywhere, and the original is what ships.
printf '\000\000\000' | dd of=test.AppImage bs=1 seek=8 conv=notrunc 2> /dev/null
chmod +x test.AppImage
./test.AppImage --appimage-extract > /dev/null 2>&1 || { echo "FAIL: the AppImage does not extract"; exit 1; }
A=/tmp/AppDir; [ -d "$A" ] || A=/tmp/squashfs-root
fails=0

LD="$A/lib/ld-linux-x86-64.so.2"
LIBRARY_PATH_LIST="$A/lib:$A/lib/jvm/temurin/lib:$A/lib/jvm/temurin/lib/server"
checked=0; missing=0
# Shared objects only: the bundled loader cannot --list a sharun-patched executable (it crashes on bin/java on glibc too),
# and the executables are exercised by running them below. A missing direct dependency exits 127 with "error while
# loading shared libraries", a missing indirect one is listed as "not found"; either fails.
for f in $(find "$A/lib" -type f -name '*.so*'); do
  [ "$(head -c 4 "$f" | od -An -c | tr -d ' ')" = "177ELF" ] || continue
  checked=$((checked + 1))
  out="$("$LD" --library-path "$LIBRARY_PATH_LIST" --list "$f" 2>&1)"; rc=$?
  if [ $rc -ne 0 ] || printf '%s\n' "$out" | grep -qE 'not found|error while loading'; then
    echo "MISSING in $f (exit $rc):"; printf '%s\n' "$out" | grep -E 'not found|error' | head -3
    missing=$((missing + 1))
  fi
done
echo "completeness: $checked shared objects, $missing with a missing library"
[ $checked -gt 0 ] || { echo "FAIL: no shared object was checked"; fails=$((fails + 1)); }
[ $missing -eq 0 ] || fails=$((fails + 1))

if "$A/AppRun" -help > /tmp/help.log 2>&1; then echo "-help: exit 0"; else echo "FAIL: -help"; tail -5 /tmp/help.log; fails=$((fails + 1)); fi

cat > /tmp/Lookup.java << 'JAVA_EOF'
public class Lookup {
    public static void main(String[] args) throws Exception {
        System.out.println(args[0] + " -> " + java.net.InetAddress.getByName(args[0]).getHostAddress());
    }
}
JAVA_EOF
lookup() {
  if APPDIR="$A" "$A/bin/java" /tmp/Lookup.java github.com; then echo "DNS ($1): resolved"; else echo "FAIL: DNS ($1)"; fails=$((fails + 1)); fi
}
rm -f /etc/nsswitch.conf
lookup "no nsswitch.conf"
printf 'passwd: files\nhosts: mymachines resolve [!UNAVAIL=return] files myhostname dns\n' > /etc/nsswitch.conf
lookup "systemd-style nsswitch.conf"

echo "musl test: $fails failure(s)"
exit $fails
INNER_EOF
