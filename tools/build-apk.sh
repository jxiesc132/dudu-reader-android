#!/usr/bin/env bash
# 一键重建 APK（环境已就绪：JDK17 + Gradle8.7 + SDK34，均在 D 盘免安装部署）
# 用法：bash tools/build-apk.sh
set -e
cd "$(dirname "$0")/.."

export JAVA_HOME="${JAVA_HOME:-/c/Users/15388/AppData/Local/Programs/Microsoft/jdk-17.0.10.7-hotspot}"
export ANDROID_HOME="${ANDROID_HOME:-D:/AndroidSdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

# local.properties 指向 SDK（AGP 从这里找）
printf 'sdk.dir=D:/AndroidSdk\n' > local.properties

echo "== 构建 debug APK =="
./gradlew :app:assembleDebug --no-daemon

APK="app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK" ]; then
  echo "== 构建成功 =="
  ls -lh "$APK"
  echo "传到手机安装即可（需允许安装未知来源应用）。"
fi
