#!/usr/bin/env bash
# Downloads libVLC's Windows runtime into desktop/vlc-runtime/windows/vlc/ so the desktop app can
# bundle it (users then need NO separate VLC install). The folder is gitignored (~145 MB); run this
# once before `createDistributable`. Requires curl + python3.
set -e
VER="${1:-3.0.21}"
DIR="$(cd "$(dirname "$0")/.." && pwd)/vlc-runtime/windows/vlc"
TMP="$(mktemp -d)"
echo "Downloading VLC $VER win64…"
curl -L -o "$TMP/vlc.zip" "https://get.videolan.org/vlc/$VER/win64/vlc-$VER-win64.zip"
rm -rf "$DIR"; mkdir -p "$DIR"
python "$(command -v python3 || command -v python)" - "$TMP/vlc.zip" "$DIR" "$VER" <<'PY'
import sys, zipfile, os, shutil
src, dst, ver = sys.argv[1], sys.argv[2], sys.argv[3]
pre = f"vlc-{ver}/"
with zipfile.ZipFile(src) as z:
    for i in z.infolist():
        n = i.filename
        if not n.startswith(pre):
            continue
        rel = n[len(pre):]
        if not rel or rel.endswith("/"):
            continue
        if rel not in ("libvlc.dll", "libvlccore.dll") and not rel.startswith("plugins/"):
            continue
        t = os.path.join(dst, rel.replace("/", os.sep))
        os.makedirs(os.path.dirname(t), exist_ok=True)
        with z.open(i) as a, open(t, "wb") as b:
            shutil.copyfileobj(a, b)
print("extracted libVLC runtime")
PY
echo "libVLC runtime -> $DIR"
