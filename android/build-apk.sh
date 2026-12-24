#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SDK="${ANDROID_HOME:-/opt/android-sdk}"
BT="${SDK}/build-tools/35.0.0"
PLATFORM="${SDK}/platforms/android-35/android.jar"
BUILD="${SCRIPT_DIR}/build"
DIST="${SCRIPT_DIR}/dist"
VERSION_NAME="$(python3 -c "import xml.etree.ElementTree as ET; print(ET.parse('${SCRIPT_DIR}/AndroidManifest.xml').getroot().attrib['{http://schemas.android.com/apk/res/android}versionName'])")"
APK_NAME="panun-qlx-v${VERSION_NAME}.apk"
KEYSTORE="${SCRIPT_DIR}/panun-qlx-release.jks"
PASS_FILE="${SCRIPT_DIR}/.keystore.pass"
KEY_ALIAS="panunqlx"

if [ ! -f "${PASS_FILE}" ]; then
  if [ -n "${PANUN_KEYSTORE_PASS:-}" ]; then
    printf '%s' "${PANUN_KEYSTORE_PASS}" > "${PASS_FILE}"
  else
    openssl rand -hex 16 > "${PASS_FILE}"
  fi
  chmod 600 "${PASS_FILE}"
fi
KEY_PASS="$(tr -d '\r\n' < "${PASS_FILE}")"

rm -rf "${BUILD}" "${DIST}"
mkdir -p "${BUILD}/gen" "${BUILD}/classes" "${BUILD}/dex" "${DIST}"

echo "1/5 Compiling resources with aapt2..."
"${BT}/aapt2" compile --dir "${SCRIPT_DIR}/res" -o "${BUILD}/compiled_res.zip"

echo "2/5 Linking resources & generating R.java..."
"${BT}/aapt2" link \
  -o "${BUILD}/unsigned.apk" \
  -I "${PLATFORM}" \
  --manifest "${SCRIPT_DIR}/AndroidManifest.xml" \
  --java "${BUILD}/gen" \
  --auto-add-overlay \
  "${BUILD}/compiled_res.zip"

echo "3/5 Compiling Java sources..."
javac --release 11 \
  -classpath "${PLATFORM}" \
  -d "${BUILD}/classes" \
  "${BUILD}/gen/com/panunqlx/app/R.java" \
  "${SCRIPT_DIR}/src/com/panunqlx/app/MainActivity.java"

echo "4/5 Converting bytecode to DEX with d8..."
"${BT}/d8" --lib "${PLATFORM}" --min-api 24 --output "${BUILD}/dex" \
  $(find "${BUILD}/classes" -name '*.class')

echo "5/5 Packaging, aligning, signing & verifying APK..."
python3 - <<PY
import zipfile, shutil
src = "${BUILD}/unsigned.apk"
dst = "${BUILD}/unaligned.apk"
shutil.copyfile(src, dst)
with zipfile.ZipFile(dst, "a", compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write("${BUILD}/dex/classes.dex", "classes.dex")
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
head -n 12 "${BUILD}/badging.txt"
ls -lh "${DIST}/${APK_NAME}"
echo "SUCCESS: ${DIST}/${APK_NAME}"
