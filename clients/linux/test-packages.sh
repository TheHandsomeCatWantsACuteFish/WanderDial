#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
version=$(node -p "require('./clients/linux/package.json').version")
deb="$PWD/out/linux/WanderDial-$version-amd64.deb"
image="$PWD/out/linux/WanderDial-$version-x86_64.AppImage"
if [[ $1 == deb ]]; then
  desktop-file-validate clients/linux/wanderdial.desktop
  [[ $(dpkg-deb -f "$deb" Version) == "$version" ]]
  sudo apt-get install -y "$deb"
  [[ -u /opt/wanderdial/chrome-sandbox ]]
fi
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
ffmpeg -loglevel error -f lavfi -i 'sine=frequency=440:duration=15' -c:a aac -f mpegts test.ts
check() {
  timeout 75s dbus-run-session -- xvfb-run -a -s '-screen 0 1440x900x24' \
    bash -c 'openbox >/dev/null 2>&1 & exec "$@"' bash "$@" --smoke-test | tee playback.log
  grep -q '^PASS: HLS redirect' playback.log
}
case "$1" in
  deb) check /usr/bin/wanderdial ;;
  appimage)
    chmod +x "$image"
    if [[ -r /dev/fuse && -w /dev/fuse ]] && command -v fusermount >/dev/null; then
      echo 'Testing FUSE mount'
      check "$image"
    fi
    echo 'Testing extract-and-run'
    check "$image" --appimage-extract-and-run ;;
  *) exit 2 ;;
esac
