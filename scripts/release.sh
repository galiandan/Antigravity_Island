#!/usr/bin/env bash
set -euo pipefail

DRY_RUN=0
if [ "${1:-}" = "--dry-run" ]; then
  DRY_RUN=1
elif [ "$#" -gt 0 ]; then
  echo "Usage: $0 [--dry-run]"
  exit 1
fi

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO_ROOT"

SDK_DIR="/opt/android-sdk"
if [ -f local.properties ]; then
  PROP_SDK="$(sed -n 's/^sdk\.dir=//p' local.properties | head -n 1 || true)"
  if [ -n "$PROP_SDK" ]; then
    SDK_DIR="$PROP_SDK"
  fi
fi
BUILD_TOOLS_DIR="$(find "$SDK_DIR/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
AAPT2="$BUILD_TOOLS_DIR/aapt2"
APKSIGNER="$BUILD_TOOLS_DIR/apksigner"

APP_ID="$(sed -n 's/.*applicationId = "\([^"]*\)".*/\1/p' app/build.gradle.kts | head -n 1)"
VERSION_NAME="$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts | head -n 1)"
VERSION_CODE="$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -n 1)"
TAG="v${VERSION_NAME}"
APK="app/build/outputs/apk/release/app-release.apk"

if [ -z "$APP_ID" ] || [ -z "$VERSION_NAME" ] || [ -z "$VERSION_CODE" ]; then
  echo "ERROR: Could not parse applicationId/versionName/versionCode from app/build.gradle.kts"
  exit 1
fi

echo "==> Preparing release $TAG ($APP_ID, versionCode=$VERSION_CODE)"

if [ "$DRY_RUN" -eq 0 ]; then
  if [ -n "$(git status --porcelain)" ]; then
    echo "ERROR: Working tree is dirty. Commit or stash changes first."
    exit 1
  fi
fi

if [ ! -f keystore.properties ]; then
  if [ -z "${KEYSTORE_PATH:-}" ] || [ -z "${KEYSTORE_PASSWORD:-}" ] || [ -z "${KEY_ALIAS:-}" ] || [ -z "${KEY_PASSWORD:-}" ]; then
    echo "ERROR: Missing keystore.properties (or KEYSTORE_* env vars) required for formal release signing."
    exit 1
  fi
fi

if ! grep -q "$TAG" RELEASE_NOTES.md; then
  echo "ERROR: RELEASE_NOTES.md does not mention $TAG"
  exit 1
fi

echo "==> Running unit tests and release build..."
./gradlew testDebugUnitTest assembleRelease --console=plain

if [ ! -f "$APK" ]; then
  echo "ERROR: Missing APK at $APK"
  exit 1
fi

echo "==> Verifying APK identity and version via aapt2..."
ALL_BADGING="$("$AAPT2" dump badging "$APK")"
BADGING="$(printf '%s\n' "$ALL_BADGING" | sed -n '1,5p')"
echo "$BADGING"
APK_ID="$(printf '%s\n' "$ALL_BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | sed -n '1p')"
APK_VER="$(printf '%s\n' "$ALL_BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | sed -n '1p')"
APK_CODE="$(printf '%s\n' "$ALL_BADGING" | sed -n "s/.*versionCode='\([^']*\)'.*/\1/p" | sed -n '1p')"
if [ "$APK_ID" != "$APP_ID" ] || [ "$APK_VER" != "$VERSION_NAME" ] || [ "$APK_CODE" != "$VERSION_CODE" ]; then
  echo "ERROR: APK identity ($APK_ID / $APK_VER / $APK_CODE) does not match Gradle ($APP_ID / $VERSION_NAME / $VERSION_CODE)"
  exit 1
fi

echo "==> Verifying formal release signature via apksigner..."
CERT_INFO="$("$APKSIGNER" verify --print-certs "$APK")"
echo "$CERT_INFO"
if printf '%s\n' "$CERT_INFO" | grep -qi "Android Debug"; then
  echo "ERROR: Release APK is still signed with the debug keystore!"
  exit 1
fi

echo "==> Verifying DEX contains 0 defined classes in Lio/github/libxposed/api/..."
python3 - "$APK" <<'PYEOF'
import struct, sys, zipfile

apk_path = sys.argv[1]
hits = []
with zipfile.ZipFile(apk_path, 'r') as zf:
    for name in sorted(zf.namelist()):
        if not (name.startswith('classes') and name.endswith('.dex')):
            continue
        data = zf.read(name)
        string_ids_size, string_ids_off = struct.unpack_from('<II', data, 56)
        type_ids_size, type_ids_off = struct.unpack_from('<II', data, 64)
        class_defs_size, class_defs_off = struct.unpack_from('<II', data, 96)

        def read_str(idx):
            off, = struct.unpack_from('<I', data, string_ids_off + idx * 4)
            # skip uleb128 length
            pos = off
            while data[pos] & 0x80:
                pos += 1
            pos += 1
            end = data.index(b'\x00', pos)
            return data[pos:end].decode('utf-8', errors='replace')

        def read_type(idx):
            desc_idx, = struct.unpack_from('<I', data, type_ids_off + idx * 4)
            return read_str(desc_idx)

        for i in range(class_defs_size):
            class_idx, = struct.unpack_from('<I', data, class_defs_off + i * 32)
            desc = read_type(class_idx)
            if desc.startswith('Lio/github/libxposed/api/'):
                hits.append(f"{name}:{desc}")

if hits:
    print("ERROR: Found defined libxposed API classes in release DEX:")
    for h in hits:
        print(" ", h)
    sys.exit(1)
print("OK: 0 defined Lio/github/libxposed/api/ classes in release DEX")
PYEOF

APK_SHA256="$(sha256sum "$APK" | awk '{print $1}')"
echo "==> APK SHA-256: $APK_SHA256"

if [ "$DRY_RUN" -eq 1 ]; then
  echo "==> Dry run complete. Skipping git pushes."
  exit 0
fi

TMPDIR="$(mktemp -d)"
trap 'rm -rf "$TMPDIR"' EXIT

cp "$APK" "$TMPDIR/app-release.apk"
(cd "$TMPDIR" && sha256sum app-release.apk > SHA256SUMS.txt)
cat > "$TMPDIR/RELEASE_META.env" <<EOF
TAG=$TAG
VERSION_NAME=$VERSION_NAME
VERSION_CODE=$VERSION_CODE
APK_SHA256=$APK_SHA256
EOF

REMOTE_URL="$(git remote get-url origin)"
echo "==> Pushing prebuilt APK + checksum + metadata to origin release-assets..."
git -C "$TMPDIR" init -b release-assets >/dev/null
git -C "$TMPDIR" config user.name "$(git config user.name || echo 'release-bot')"
git -C "$TMPDIR" config user.email "$(git config user.email || echo 'release-bot@users.noreply.github.com')"
git -C "$TMPDIR" add app-release.apk SHA256SUMS.txt RELEASE_META.env
git -C "$TMPDIR" commit -m "release-assets: $TAG ($VERSION_CODE)" >/dev/null
git -C "$TMPDIR" remote add origin "$REMOTE_URL"
git -C "$TMPDIR" push --force origin release-assets

echo "==> Pushing main and tag $TAG..."
git push origin main
if git rev-parse "$TAG" >/dev/null 2>&1; then
  echo "Tag $TAG already exists locally; skipping tag creation."
else
  git tag -a "$TAG" -m "Release $TAG"
fi
git push origin "$TAG"

echo "==> Done! GitHub Actions will publish Release $TAG shortly."
