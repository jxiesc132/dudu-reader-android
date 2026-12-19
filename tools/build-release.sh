#!/usr/bin/env bash
# 构建并签名正式版 APK：assembleRelease → zipalign → apksigner（调试签名 → 发布签名轮换）
# 用法：bash tools/build-release.sh
# 依赖本机 keystore.properties（不入库）：storeFile / storePassword / keyAlias / keyPassword
set -e
cd "$(dirname "$0")/.."

export JAVA_HOME="${JAVA_HOME:-/c/Users/15388/AppData/Local/Programs/Microsoft/jdk-17.0.10.7-hotspot}"
export ANDROID_HOME="${ANDROID_HOME:-D:/AndroidSdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
BT="$ANDROID_HOME/build-tools/34.0.0"

if [ ! -f keystore.properties ]; then
  echo "缺少 keystore.properties（发布签名配置，不入库）"
  exit 1
fi

prop() { grep -E "^$1=" keystore.properties | head -1 | cut -d= -f2- | tr -d '\r'; }
KS="$(prop storeFile)"
KS_PASS="$(prop storePassword)"
KEY_ALIAS="$(prop keyAlias)"
KEY_PASS="$(prop keyPassword)"
LINEAGE="$(dirname "$KS")/dudu-lineage.bin"
DEBUG_KS="$HOME/.android/debug.keystore"

echo "== 构建 release APK =="
./gradlew :app:assembleRelease --offline -q

UNSIGNED="app/build/outputs/apk/release/app-release-unsigned.apk"
ALIGNED="build/app-release-aligned.apk"
OUT="build/dudu-reader-release.apk"

echo "== 对齐 =="
"$BT/zipalign.exe" -p -f 4 "$UNSIGNED" "$ALIGNED"

echo "== 签名（Android 13+ 用发布签名，Android 7~12 沿用调试签名）=="
"$BT/apksigner.bat" sign \
  --ks "$DEBUG_KS" --ks-key-alias androiddebugkey --ks-pass pass:android \
  --next-signer --ks "$KS" --ks-key-alias "$KEY_ALIAS" --ks-pass "pass:$KS_PASS" \
  --lineage "$LINEAGE" --rotation-min-sdk-version 33 \
  --out "$OUT" "$ALIGNED"

echo "== 校验 =="
"$BT/apksigner.bat" verify --verbose --print-certs "$OUT"
"$BT/aapt.exe" dump badging "$OUT" | head -1

echo "== 产物 =="
ls -lh "$OUT"
