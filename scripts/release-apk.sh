#!/usr/bin/env bash
set -euo pipefail

usage() {
  printf '%s\n' 'Usage: scripts/release-apk.sh [--unsigned]' >&2
  exit 2
}
die() { printf '%s\n' "$*" >&2; exit 1; }
[[ $# -le 1 ]] || usage
mode=${1:-signed}
[[ "$mode" == signed || "$mode" == --unsigned ]] || usage

cd "$(dirname "$0")/.."
read_version() { awk -F= -v key="$1" '$1 == key {print $2}' release/version.properties; }
version=$(read_version versionName)
code=$(read_version versionCode)
published=$(read_version lastPublishedCode)
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && "$code" =~ ^[1-9][0-9]*$ && "$published" =~ ^(0|[1-9][0-9]*)$ ]] ||
  die 'Invalid release/version.properties.'

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
[[ -n "$sdk" ]] || die 'Set ANDROID_HOME to your Android SDK directory.'
tools="$sdk/build-tools/${PILLLOG_BUILD_TOOLS:-36.0.0}"
for tool in aapt2 apksigner zipalign; do
  [[ -x "$tools/$tool" ]] || die "Missing $tool in the selected Android Build Tools."
done

if [[ "$mode" == signed ]]; then
  (( code > published )) || die 'Increase versionCode above the last published version.'
  : "${PILLLOG_RELEASE_KEYSTORE:?Set the path to the permanent release keystore.}"
  : "${PILLLOG_RELEASE_KEY_ALIAS:?Set the release key alias.}"
  : "${PILLLOG_RELEASE_STORE_PASSWORD:?Provide the keystore password through the environment.}"
  : "${PILLLOG_RELEASE_KEY_PASSWORD:?Provide the key password through the environment.}"
  [[ -r "$PILLLOG_RELEASE_KEYSTORE" ]] || die 'Release keystore is unreadable.'
  normalize_fingerprint() { tr -d ':[:space:]' | tr '[:upper:]' '[:lower:]'; }
  expected=$(normalize_fingerprint < release/signer.sha256)
  [[ "$expected" =~ ^[0-9a-f]{64}$ ]] || die 'Invalid pinned release certificate fingerprint.'
  if [[ -n "${PILLLOG_RELEASE_CERT_SHA256:-}" ]]; then
    provided=$(printf '%s' "$PILLLOG_RELEASE_CERT_SHA256" | normalize_fingerprint)
    [[ "$provided" == "$expected" ]] || die 'Supplied certificate fingerprint does not match the release pin.'
  fi
fi

# Gradle receives the build environment but does not need signing credentials.
(
  unset PILLLOG_RELEASE_STORE_PASSWORD PILLLOG_RELEASE_KEY_PASSWORD
  ./gradlew --no-daemon --no-watch-fs :app:assembleRelease
)
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
[[ -f "$unsigned" ]] || die 'Unsigned release APK not found.'
"$tools/zipalign" -c -P 16 4 "$unsigned"
badging=$("$tools/aapt2" dump badging "$unsigned")
grep -F "package: name='com.pilllog.app' versionCode='$code' versionName='$version'" <<< "$badging" >/dev/null ||
  die 'Unexpected package or version.'
if grep -F "android.permission.INTERNET" <<< "$badging" >/dev/null; then die 'Unexpected INTERNET permission.'; fi
if [[ "$mode" == --unsigned ]]; then
  printf 'Unsigned APK: %s\n' "$unsigned"
  exit
fi

mkdir -p dist
name="PillLog-v$version.apk"
[[ ! -e "dist/$name" && ! -e "dist/$name.sha256" ]] || die 'Existing release output. Move it before rebuilding.'
tmp=$(mktemp -d dist/.pilllog-release.XXXXXXXX)
trap 'rm -rf "$tmp"' EXIT
"$tools/apksigner" sign --ks "$PILLLOG_RELEASE_KEYSTORE" --ks-key-alias "$PILLLOG_RELEASE_KEY_ALIAS" \
  --ks-pass env:PILLLOG_RELEASE_STORE_PASSWORD --key-pass env:PILLLOG_RELEASE_KEY_PASSWORD \
  --out "$tmp/$name" "$unsigned"
signers=$("$tools/apksigner" verify --print-certs "$tmp/$name")
actual=$(awk -F': ' '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print tolower($2)}' <<< "$signers")
[[ "$actual" == "$expected" ]] || die 'APK signer does not match the trusted certificate.'
if grep -qi 'CN=Android Debug' <<< "$signers"; then die 'Debug certificates cannot sign a public release.'; fi
"$tools/zipalign" -c -P 16 4 "$tmp/$name"
( cd "$tmp"; if command -v sha256sum >/dev/null; then sha256sum "$name"; else shasum -a 256 "$name"; fi ) > "$tmp/$name.sha256"
mv "$tmp/$name" "$tmp/$name.sha256" dist/
printf 'Signed APK: dist/%s\nSHA-256: dist/%s.sha256\n' "$name" "$name"
