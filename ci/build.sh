#!/usr/bin/env bash
# Builds the shipped (release) APK and publishes it under three names:
#   study-planner-<version>.apk  - the versioned asset for this release
#   study-planner.apk            - the stable name the durable link uses
#   study-planner-1.0.apk        - legacy name the workflow and the emulator check use
#
# Two passes: the first build learns the signing certificate this runner used, that fingerprint is
# written into assets/signer.txt, and the second build carries it. Both passes sign with the same
# key, so the app's own startup signature check matches. The R8 mapping file is published too.
set -euo pipefail

APP_VERSION=2.52
TAG="v$APP_VERSION"

# The installed version string and the release tag must be the same number, or the app's own
# update check compares equal and stays silent. Derive both from APP_VERSION, never by hand.
IFS='.' read -r V_MAJ V_MIN V_PAT <<< "$APP_VERSION"
V_PAT="${V_PAT:-0}"
V_CODE=$(( V_MAJ*10000 + V_MIN*100 + V_PAT ))
sed -i -E "s/versionCode [0-9]+/versionCode $V_CODE/" app/build.gradle
sed -i -E "s/versionName '[^']*'/versionName '$APP_VERSION'/" app/build.gradle
grep -E "versionCode|versionName" app/build.gradle

# The keeper keystore comes from an Actions secret, never from the repo. Without it (a local run)
# the build falls back to the runner's debug key, which is why the fingerprint is checked below.
if [ -n "${KEYSTORE_B64:-}" ]; then
  export KS_FILE="${RUNNER_TEMP:-/tmp}/release.jks"
  printf '%s' "$KEYSTORE_B64" | base64 -d > "$KS_FILE"
  echo "signing: keeper keystore"
else
  echo "signing: no keystore secret, runner debug key"
fi
APK_REL=app/build/outputs/apk/release/app-release.apk
SIGNER=app/src/main/assets/app/signer.txt
mkdir -p app/src/main/assets/app

norm() { tr -d ':' | tr 'A-Z' 'a-z' | tr -d ' \t\r\n'; }

cert_from_apk() {
  local f="$1"
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  local apksigner=""
  if [ -n "$sdk" ]; then
    apksigner=$(ls "$sdk"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1 || true)
  fi
  if [ -n "$apksigner" ] && [ -x "$apksigner" ]; then
    "$apksigner" verify --print-certs "$f" 2>/dev/null | sed -n 's/^Signer #1 certificate SHA-256 digest: //p' | head -1 | norm
    return
  fi
  keytool -printcert -jarfile "$f" 2>/dev/null | sed -n 's/.*SHA256: //p' | head -1 | norm
}

# the certificate's own SHA-256, exactly what the app computes at startup:
# sha256 over the DER bytes of the signing certificate, taken from the APK's v1 signature block
cert_from_zip() {
  local f="$1" entry pem sha
  entry=$(unzip -Z1 "$f" 2>/dev/null | grep -m1 -E '^META-INF/.*\.(RSA|DSA|EC)$' || true)
  [ -n "$entry" ] || return 0
  pem=$(unzip -p "$f" "$entry" 2>/dev/null | openssl pkcs7 -inform DER -print_certs -outform PEM 2>/dev/null || true)
  [ -n "$pem" ] || return 0
  sha=$(printf '%s' "$pem" | openssl x509 -outform DER 2>/dev/null | openssl dgst -sha256 -hex 2>/dev/null | awk '{print $NF}')
  printf '%s' "$sha"
}

cert_from_keystore() {
  if [ -n "${KS_FILE:-}" ] && [ -f "$KS_FILE" ]; then
    keytool -list -v -keystore "$KS_FILE" -storepass "$KS_PASS" -alias "${KS_ALIAS:-studyplanner}" 2>/dev/null \
      | sed -n 's/.*SHA256: //p' | head -1 | norm
    return
  fi
  keytool -list -v -keystore "$HOME/.android/debug.keystore" -storepass android -alias androiddebugkey 2>/dev/null \
    | sed -n 's/.*SHA256: //p' | head -1 | norm
}

# The printed answer lives under "a" in the shipped bank, in both books: zero "ans" keys, and
# every question carries "a". The bank files in the source use both keys, so the build refuses to
# ship one that was not normalised.
python3 - <<'PYCHK'
import glob, json, sys
bad = 0
for f in sorted(glob.glob('app/src/main/assets/app/kayan-bank-*.js')):
    s = open(f, encoding='utf-8').read()
    d = json.loads(s[s.index('{'):s.rindex('}')+1])
    for book, b in d.items():
        qs = [q for u in b['units'].values() for q in u['q']]
        ans = sum(1 for q in qs if 'ans' in q)
        noa = sum(1 for q in qs if 'a' not in q)
        empty = [q for q in qs if not (q.get('a') or '').strip()]
        # 2.43: a question the booklet has not answered yet ships with an empty answer and the app
        # shows «إجابة لسه» for it. What is refused is a question that ticks an option but prints no
        # answer text, which would show a right answer with nothing under it.
        badempty = [q for q in empty if isinstance(q.get('k'), int)]
        print(f'{f} {book}: {len(qs)} questions, ans keys {ans}, without a {noa}, empty a {len(empty)}')
        if ans or noa or badempty:
            bad = 1
        for q in badempty:
            print(f'  empty answer on {q.get("i")}: {q.get("t", "")[:60]}')
sys.exit(bad)
PYCHK

sed -i -E 's/var APP_VERSION="[^"]*"/var APP_VERSION="'"$APP_VERSION"'"/' app/src/main/assets/app/index.html
grep -o 'var APP_VERSION="[^"]*"' app/src/main/assets/app/index.html
gradle :app:assembleRelease --no-daemon --stacktrace

# only these three permissions may reach the shipped APK
MERGED=$(ls app/build/intermediates/merged_manifests/release/*/AndroidManifest.xml app/build/intermediates/merged_manifests/release/AndroidManifest.xml 2>/dev/null | head -1 || true)
if [ -n "$MERGED" ] && [ -f "$MERGED" ]; then
  BAD=$(grep -o 'android:name="android.permission.[A-Z_]*"' "$MERGED" | sort -u | grep -v -E 'POST_NOTIFICATIONS|RECEIVE_BOOT_COMPLETED|INTERNET|REQUEST_INSTALL_PACKAGES' || true)
  if [ -n "$BAD" ]; then echo "unexpected permission in the merged manifest: $BAD"; exit 1; fi
  echo "permissions: $(grep -o 'android:name="android.permission.[A-Z_]*"' "$MERGED" | sort -u | tr '\n' ' ')"
fi

ls -l "$APK_REL" || true
FROM_ZIP=$(cert_from_zip "$APK_REL" || true)
echo "cert from zip: '${FROM_ZIP}'"
FROM_APK=$(cert_from_apk "$APK_REL" || true)
FROM_KS=$(cert_from_keystore || true)
echo "cert from apk: '${FROM_APK}'"
echo "cert from keystore: '${FROM_KS}'"
CERT="${FROM_ZIP:-${FROM_APK:-$FROM_KS}}"
if [ -z "$CERT" ]; then echo "no signing certificate found"; exit 1; fi
printf '%s' "$CERT" > "$SIGNER"
test -s "$SIGNER" || { echo "empty signer file"; exit 1; }
echo "signer=$(cat "$SIGNER")"

gradle :app:assembleRelease --no-daemon --stacktrace
NOW=$(cert_from_zip "$APK_REL" || true)
[ -n "$NOW" ] || NOW=$(cert_from_apk "$APK_REL" || true)
[ -n "$NOW" ] || NOW=$(cert_from_keystore || true)
[ "$NOW" = "$(cat "$SIGNER")" ] || { echo "signature changed between the two passes"; exit 1; }

mkdir -p out
cp "$APK_REL" out/study-planner-1.0.apk
cp "$APK_REL" "out/study-planner-$APP_VERSION.apk"
cp "$APK_REL" out/study-planner.apk
cp app/build/outputs/mapping/release/mapping.txt "out/mapping-$APP_VERSION.txt"
ls -l out
echo "apk_size_mb=$(du -m out/study-planner-1.0.apk | cut -f1)"

gh release create "$TAG" --title "مذاكرتي $APP_VERSION" --notes-file RELEASE_NOTES.md || true
gh release upload "$TAG" "out/study-planner-$APP_VERSION.apk" out/study-planner.apk "out/mapping-$APP_VERSION.txt" --clobber
gh release view "$TAG" --json assets --jq '.assets[] | {name, size}'
