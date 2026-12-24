#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SDK="${ANDROID_HOME:-/opt/android-sdk}"
BT="${SDK}/build-tools/35.0.0"
PLATFORM="${SDK}/platforms/android-35/android.jar"
DEPS="${SCRIPT_DIR}/deps"
BUILD="${SCRIPT_DIR}/build"
DIST="${SCRIPT_DIR}/dist"
ASSETS="${SCRIPT_DIR}/assets"
VERSION_NAME="$(python3 -c "import xml.etree.ElementTree as ET; print(ET.parse('${SCRIPT_DIR}/AndroidManifest.xml').getroot().attrib['{http://schemas.android.com/apk/res/android}versionName'])")"
APK_NAME="panun-qlx-v${VERSION_NAME}.apk"
KEYSTORE="${SCRIPT_DIR}/panun-qlx-release.jks"
PASS_FILE="${SCRIPT_DIR}/.keystore.pass"
KEY_ALIAS="panunqlx"

if [ ! -d "${DEPS}/jars" ] || [ -z "$(ls -A "${DEPS}/jars" 2>/dev/null || true)" ]; then
  echo "Fetching Google Play Services Auth dependencies..."
  bash "${SCRIPT_DIR}/fetch-deps.sh"
fi

if [ ! -f "${PASS_FILE}" ]; then
  if [ -n "${PANUN_KEYSTORE_PASS:-}" ]; then
    printf '%s' "${PANUN_KEYSTORE_PASS}" > "${PASS_FILE}"
  else
    openssl rand -hex 16 > "${PASS_FILE}"
  fi
  chmod 600 "${PASS_FILE}"
fi
KEY_PASS="$(tr -d '\r\n' < "${PASS_FILE}")"

rm -rf "${BUILD}" "${DIST}" "${ASSETS}"
mkdir -p "${BUILD}/gen" "${BUILD}/classes" "${BUILD}/dex" "${BUILD}/compiled_deps" "${DIST}" "${ASSETS}/images"

echo "0/5 Bundling offline preset images..."
cp "${REPO_ROOT}/public/images/"*.jpg "${ASSETS}/images/"

echo "1/5 Compiling app and AAR resources with aapt2..."
"${BT}/aapt2" compile --dir "${SCRIPT_DIR}/res" -o "${BUILD}/app_res.zip"
EXTRA_ZIPS=()
EXTRA_PKGS=()
for d in "${DEPS}/res/"*; do
  [ -d "$d" ] || continue
  name="$(basename "$d")"
  zip_out="${BUILD}/compiled_deps/${name}.zip"
  "${BT}/aapt2" compile --dir "$d" -o "${zip_out}"
  EXTRA_ZIPS+=("${zip_out}")
  manifest="${DEPS}/manifests/${name}.xml"
  if [ -f "${manifest}" ]; then
    pkg="$(python3 -c "import xml.etree.ElementTree as ET; print(ET.parse('${manifest}').getroot().attrib.get('package',''))")"
    if [ -n "${pkg}" ]; then
      EXTRA_PKGS+=("${pkg}")
    fi
  fi
done
EXTRA_PKGS_STR="$(IFS=:; echo "${EXTRA_PKGS[*]}")"

echo "2/5 Linking resources & generating R.java..."
"${BT}/aapt2" link \
  -o "${BUILD}/unsigned.apk" \
  -I "${PLATFORM}" \
  --manifest "${SCRIPT_DIR}/AndroidManifest.xml" \
  --java "${BUILD}/gen" \
  --auto-add-overlay \
  --extra-packages "${EXTRA_PKGS_STR}" \
  -A "${ASSETS}" \
  "${BUILD}/app_res.zip" \
  "${EXTRA_ZIPS[@]}"

echo "3/5 Compiling native Java sources..."
DEP_CP="$(find "${DEPS}/jars" -name '*.jar' | sort | paste -sd: -)"
GEN_JAVA="$(find "${BUILD}/gen" -name '*.java')"
APP_JAVA="$(find "${SCRIPT_DIR}/src" -name '*.java')"
javac --release 11 \
  -classpath "${PLATFORM}:${DEP_CP}" \
  -d "${BUILD}/classes" \
  ${GEN_JAVA} \
  ${APP_JAVA}

echo "4/5 Converting app + Play Services bytecode to DEX with d8..."
DEP_JARS=($(find "${DEPS}/jars" -name '*.jar' | sort))
APP_CLASSES=($(find "${BUILD}/classes" -name '*.class' | sort))
"${BT}/d8" --release --lib "${PLATFORM}" --min-api 24 --output "${BUILD}/dex" \
  "${APP_CLASSES[@]}" \
  "${DEP_JARS[@]}"

echo "5/5 Packaging, aligning, signing & verifying APK..."
python3 - <<PY
import zipfile, shutil, glob, os
src = "${BUILD}/unsigned.apk"
dst = "${BUILD}/unaligned.apk"
shutil.copyfile(src, dst)
with zipfile.ZipFile(dst, "a", compression=zipfile.ZIP_DEFLATED) as zf:
    for dex in sorted(glob.glob("${BUILD}/dex/classes*.dex")):
        zf.write(dex, os.path.basename(dex))
PY

"${BT}/zipalign" -f -p 4 "${BUILD}/unaligned.apk" "${BUILD}/aligned.apk"

if [ ! -f "${KEYSTORE}" ]; then
  keytool -genkeypair \
    -keystore "${KEYSTORE}" \
    -alias "${KEY_ALIAS}" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "${KEY_PASS}" -keypass "${KEY_PASS}" \
    -dname "CN=Panun QLX, OU=Marketplace, O=Panun QLX, L=Srinagar, ST=JK, C=IN" \
    >/dev/null 2>&1
fi

"${BT}/apksigner" sign \
  --ks "${KEYSTORE}" \
  --ks-key-alias "${KEY_ALIAS}" \
  --ks-pass "pass:${KEY_PASS}" \
  --key-pass "pass:${KEY_PASS}" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --out "${DIST}/${APK_NAME}" \
  "${BUILD}/aligned.apk"

"${BT}/apksigner" verify --verbose "${DIST}/${APK_NAME}"
"${BT}/aapt2" dump badging "${DIST}/${APK_NAME}" > "${BUILD}/badging.txt"
head -n 14 "${BUILD}/badging.txt"
ls -lh "${DIST}/${APK_NAME}"
echo "SUCCESS: ${DIST}/${APK_NAME}"
