#!/bin/bash
# Manual APK build (no Gradle): aapt2 + javac + d8 + zipalign + apksigner
# Deen Focus — try-out build (was Sabr) (Google TEST AdMob IDs only)
set -e
cd "$(dirname "$0")"
export JAVA_HOME=${JAVA_HOME:-/tmp/jdk-17}
export ANDROID_HOME=$HOME/Android/sdk
BT=$ANDROID_HOME/build-tools/34.0.0
ANDROID_JAR=$ANDROID_HOME/platforms/android-34/android.jar
AAPT2=$BT/aapt2
D8=$BT/d8
ZIPALIGN=$BT/zipalign
APKSIGNER=$BT/apksigner
JAVAC=$JAVA_HOME/bin/javac
KEYTOOL=$JAVA_HOME/bin/keytool

rm -rf build && mkdir -p build/compiled-res build/gen build/classes build/dex

# --- 1. Dedupe deps: keep newest version per artifact ---
python3 - <<'PYEOF'
import os, re, glob
deps = {}
for f in glob.glob("deps/*"):
    m = re.match(r"(.+)-([0-9][0-9A-Za-z.\-_]*)\.(aar|jar)$", os.path.basename(f))
    if not m:
        print("skip", f); continue
    name, ver, ext = m.group(1), m.group(2), m.group(3)
    key = (name, ext)
    def vkey(v):
        parts = re.split(r"[.\-]", v)
        out = []
        for p in parts:
            out.append((0, int(p)) if p.isdigit() else (1, p))
        return out
    if key not in deps or vkey(ver) > vkey(deps[key][1]):
        deps[key] = (f, ver)
with open("build/deps-selected.txt", "w") as fh:
    for (name, ext), (f, ver) in sorted(deps.items()):
        fh.write(f + "\n")
print(f"selected {len(deps)} deps")
PYEOF

# --- 2. Extract AARs: classes.jar, res, manifest package ---
mkdir -p build/aar
EXTRA_PKGS=""
COMPILED=""
while read -r f; do
  case "$f" in
    *.aar)
      name=$(basename "$f" .aar)
      dest="build/aar/$name"
      mkdir -p "$dest"
      unzip -q -o "$f" -d "$dest"
      pkg=$(python3 -c "import xml.etree.ElementTree as ET,sys; print(ET.parse('$dest/AndroidManifest.xml').getroot().get('package'))" 2>/dev/null || true)
      if [ -n "$pkg" ] && [ "$pkg" != "com.dreamscape.deenfocus" ]; then
        EXTRA_PKGS="$EXTRA_PKGS --extra-packages $pkg"
      fi
      if [ -d "$dest/res" ]; then
        $AAPT2 compile --dir "$dest/res" -o "build/compiled-res/$name.zip" 2>/dev/null || $AAPT2 compile --dir "$dest/res" -o "build/compiled-res/$name.zip"
        COMPILED="$COMPILED build/compiled-res/$name.zip"
      fi
      ;;
  esac
done < build/deps-selected.txt
# my own res
$AAPT2 compile --dir res -o build/compiled-res/app.zip
COMPILED="$COMPILED build/compiled-res/app.zip"

# --- 3. aapt2 link ---
sed 's/\${applicationId}/com.dreamscape.deenfocus/g' AndroidManifest.xml > build/AndroidManifest.xml
$AAPT2 link -o build/app-unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest build/AndroidManifest.xml \
  --min-sdk-version 24 --target-sdk-version 34 \
  --java build/gen \
  --auto-add-overlay \
  -A assets \
  $EXTRA_PKGS \
  $COMPILED
echo "LINK OK"

# --- 4. javac (app sources + generated R.java) ---
CP="$ANDROID_JAR"
for jar in build/aar/*/classes.jar deps/*.jar; do
  [ -f "$jar" ] && CP="$CP:$PWD/$jar"
done
find src build/gen -name "*.java" > build/sources.txt
$JAVAC -encoding UTF-8 -source 8 -target 8 -nowarn -cp "$CP" -d build/classes @build/sources.txt
echo "JAVAC OK"

# --- 5. d8 dex (jar the compiled classes first — d8 rejects bare dirs) ---
$JAVA_HOME/bin/jar cf build/app-classes.jar -C build/classes .
D8INPUTS="$PWD/build/app-classes.jar"
for jar in build/aar/*/classes.jar deps/*.jar; do
  case "$jar" in *listenablefuture*) continue;; esac
  [ -f "$jar" ] && D8INPUTS="$D8INPUTS $PWD/$jar"
done
$D8 --release --min-api 24 --lib "$ANDROID_JAR" --output build/dex $D8INPUTS
echo "D8 OK: $(ls build/dex/)"

# --- 6. Add dex files to APK ---
python3 - <<'PYEOF'
import zipfile, glob, os
apk = "build/app-unsigned.apk"
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    for dex in sorted(glob.glob("build/dex/*.dex")):
        z.write(dex, os.path.basename(dex))
print("DEX ADDED")
PYEOF

# --- 7. zipalign + sign ---
$ZIPALIGN -f 4 build/app-unsigned.apk build/app-aligned.apk
if [ ! -f debug.keystore ]; then
  $KEYTOOL -genkeypair -keystore debug.keystore -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=Android Debug, O=Android, C=US" -noprompt
fi
$APKSIGNER sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out build/deen-focus.apk build/app-aligned.apk
echo "SIGNED OK"
$APKSIGNER verify -v build/deen-focus.apk | tail -5
$AAPT2 dump badging build/deen-focus.apk | head -8
ls -la build/deen-focus.apk
