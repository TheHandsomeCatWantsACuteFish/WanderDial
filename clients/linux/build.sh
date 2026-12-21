#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
[[ $(uname -sm) == "Linux x86_64" ]]
version=$(node -p "require('./clients/linux/package.json').version")
shared=$(node -p "require('./clients/package.json').version")
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
root="$build/root"
app="$root/opt/wanderdial"
dest="$app/resources/app"
out="$PWD/out/linux"
mkdir -p "$app" "$root/usr/bin" "$root/DEBIAN" "$out"
fetch() {
  curl -fsSL --retry 4 --retry-all-errors "$1" -o "$build/$2"
  echo "$3  $build/$2" | sha256sum -c -
}
fetch https://github.com/electron/electron/releases/download/v45.8.2/electron-v45.8.2-linux-x64.zip \
  electron.zip fac4e412c83c71d4fe78c098aba46486db84e76e7511bce28dfe914ee2c737a3
fetch https://github.com/AppImage/type2-runtime/releases/download/20251108/runtime-x86_64 \
  runtime 2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d
unzip -q "$build/electron.zip" -d "$app"
mv "$app/electron" "$app/wanderdial"
rm -f "$app/resources/default_app.asar"
mkdir -p "$dest"
WANDERDIAL_OUT="$build/" node clients/build.mjs
cp -r "$build/WanderDial-Windows-x64-$shared/ui" "$dest/"
# MediaSession accepts data URLs but cannot resolve the internal desktop scheme.
icon=$(base64 -w0 "$dest/ui/128.png")
sed -i "s/ $shared<br>/ $version<br>/;s|href=\"48.png\"|href=\"data:image/png;base64,$icon\"|" "$dest/ui/index.html"
grep -Fq " $version<br>" "$dest/ui/index.html"
cp clients/linux/{main.cjs,bridge.cjs,smoke.cjs,package.json} "$dest/"
ln -s ../../opt/wanderdial/wanderdial "$root/usr/bin/wanderdial"
install -Dm644 clients/linux/wanderdial.desktop "$root/usr/share/applications/wanderdial.desktop"
install -Dm644 "$dest/ui/128.png" "$root/usr/share/icons/hicolor/128x128/apps/wanderdial.png"
chmod 4755 "$app/chrome-sandbox"
cat > "$root/DEBIAN/control" <<EOF
Package: wanderdial
Version: $version
Architecture: amd64
Maintainer: WanderDial <TheHandsomeCatWantsACuteFish@users.noreply.github.com>
Section: sound
Priority: optional
Homepage: https://thehandsomecatwantsacutefish.github.io/WanderDial/
Installed-Size: $(du -sk "$root" | cut -f1)
Depends: libc6 (>= 2.35), libgtk-3-0 | libgtk-3-0t64, libnss3, libasound2 | libasound2t64, libgbm1, libxss1, libx11-xcb1, libnotify4, libdrm2, libglib2.0-bin, libxtst6, libxshmfence1, libatspi2.0-0 | libatspi2.0-0t64
Description: WanderDial internet radio player
 Browse radio stations, save favorites and switch streams automatically.
EOF
dpkg-deb --root-owner-group -Zxz -z3 --build "$root" "$out/WanderDial-$version-amd64.deb"

# AppImage uses Chromium's user namespace sandbox. No setuid bit in portable builds.
mv "$root/DEBIAN" "$build/control"
chmod 0755 "$app/chrome-sandbox"
cp clients/linux/wanderdial.desktop "$root/"
cp "$dest/ui/128.png" "$root/wanderdial.png"
ln -s wanderdial.png "$root/.DirIcon"
cat > "$root/AppRun" <<'SH'
#!/bin/sh
here=$(dirname "$(readlink -f "$0")")
if command -v unshare >/dev/null && ! unshare --user --map-root-user true 2>/dev/null; then
  case "$LANG" in
    zh*) msg="系统限制了用户命名空间，无法启动便携版。请在 Ubuntu 或 Debian 上安装世界之声 DEB 软件包。" ;;
    *) msg="This system restricts user namespaces. On Ubuntu or Debian, install the WanderDial DEB package instead." ;;
  esac
  echo "$msg" >&2
  if command -v zenity >/dev/null; then zenity --error --title=WanderDial --text="$msg"
  elif command -v kdialog >/dev/null; then kdialog --error "$msg"; fi
  exit 1
fi
exec "$here/opt/wanderdial/wanderdial" "$@"
SH
chmod +x "$root/AppRun"
mksquashfs "$root" "$build/app.squashfs" -noappend -all-root -no-progress -comp zstd -Xcompression-level 12
image="$out/WanderDial-$version-x86_64.AppImage"
cat "$build/runtime" "$build/app.squashfs" > "$image"
chmod +x "$image"
sha256sum "$image" "$out/WanderDial-$version-amd64.deb"
