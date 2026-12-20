#!/bin/bash
# Builds the x86_64 AppImage INSIDE ghcr.io/pkgforge-dev/archlinux, as root; misc/build-appimage.sh copies the inputs into
# /work (jdk/, app.jar, icon.png, appdata.xml, this script) and passes the rest as environment variables. quick-sharun
# bundles the JDK with the container's glibc, its loader and the libraries listed below (sharun), so the AppImage needs no
# C library from the host and runs on musl and non-FHS systems too.
set -euo pipefail

: "${APP_NAME:?}" "${APP_VERSION:?}" "${APP_ARGS:?}" "${APP_COMMENT:?}" "${APP_CATEGORIES:?}" "${APP_MAIN_CLASS:?}"
: "${OUTNAME:?}"
UPINFO="${UPINFO:-}"

# quick-sharun, pinned by commit and checksum; it pins and checks everything it downloads itself (sharun, the runtime).
QUICK_SHARUN_COMMIT="54c11c943af4a64e0f515010769ba4124b4e9802"
QUICK_SHARUN_SHA256="8018db1f62c661c54be2aedef58af0573190ad6c96595ab1d48a57b49537fc87"
QUICK_SHARUN_URL="https://raw.githubusercontent.com/pkgforge-dev/Anylinux-AppImages/${QUICK_SHARUN_COMMIT}/useful-tools/quick-sharun.sh"

# Every library here ends up in the AppImage. The X11 set and ALSA are the JDK's DT_NEEDED dependencies; fontconfig,
# freetype, Xrandr, Xinerama and Xcomposite are loaded BY NAME (dlopen), which quick-sharun cannot discover with strace off,
# so they are also passed explicitly below. The rest is quick-sharun's own tooling.
PACKAGES="patchelf file binutils zsync libx11 libxext libxi libxrender libxtst alsa-lib"
PACKAGES="$PACKAGES fontconfig freetype2 libxrandr libxinerama libxcomposite"
BY_NAME_LIBS="/usr/lib/libfontconfig.so.1 /usr/lib/libfreetype.so.6 /usr/lib/libXrandr.so.2"
BY_NAME_LIBS="$BY_NAME_LIBS /usr/lib/libXinerama.so.1 /usr/lib/libXcomposite.so.1"

pacman -Syu --noconfirm --needed $PACKAGES

curl -fsSL -o /usr/local/bin/quick-sharun "$QUICK_SHARUN_URL"
echo "${QUICK_SHARUN_SHA256}  /usr/local/bin/quick-sharun" | sha256sum -c -
chmod +x /usr/local/bin/quick-sharun

rm -rf /usr/lib/jvm/temurin && mkdir -p /usr/lib/jvm && cp -a /work/jdk /usr/lib/jvm/temurin

# sharun's AppRun exports APPDIR; bin/java is the JDK's launcher, wrapped to start through the bundled loader.
cat > "/usr/bin/${APP_NAME}" << LAUNCHER_EOF
#!/bin/sh
exec "\$APPDIR/bin/java" ${APP_ARGS} -jar "\$APPDIR/share/${APP_NAME}/${APP_NAME}.jar" "\$@"
LAUNCHER_EOF
chmod +x "/usr/bin/${APP_NAME}"

cat > "/work/${APP_NAME}.desktop" << EOF
[Desktop Entry]
Type=Application
Name=${APP_NAME}
Comment=${APP_COMMENT}
Exec=${APP_NAME}
Icon=${APP_NAME}
Categories=${APP_CATEGORIES}
Terminal=false
StartupWMClass=${APP_MAIN_CLASS}
EOF
cp /work/icon.png "/work/${APP_NAME}.png"

cd /work
rm -rf AppDir dist
# STRACE_MODE=0 everywhere, CI included: strace cannot run under emulation, and a local build that discovered libraries
# differently from CI's would be a different AppImage. The by-name libraries are passed instead.
export ARCH=x86_64 STRACE_MODE=0 OUTPATH=/work/dist DESKTOP="/work/${APP_NAME}.desktop" ICON="/work/${APP_NAME}.png"
quick-sharun "/usr/bin/${APP_NAME}" /usr/bin/sh /usr/lib/jvm/temurin $BY_NAME_LIBS

mkdir -p "AppDir/share/${APP_NAME}" AppDir/share/metainfo
cp /work/app.jar "AppDir/share/${APP_NAME}/${APP_NAME}.jar"
cp /work/appdata.xml "AppDir/share/metainfo/de.griefed.${APP_NAME}.appdata.xml"

AppDir/bin/java -version

export OUTNAME UPINFO VERSION="$APP_VERSION"
quick-sharun --make-appimage
ls -l "/work/dist/${OUTNAME}"
