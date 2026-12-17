#!/usr/bin/env bash
# 用免安装 ZIP 版部署 Android Studio + SDK（不需要管理员权限）
# 用法：bash tools/setup-android-env.sh
set -e
INST="D:/workbuddy/_installers"
AS_DIR="D:/AndroidStudio"
SDK_DIR="D:/AndroidSdk"

echo "== 1. 解压 Android Studio（ZIP 版，免安装） =="
if [ ! -f "$AS_DIR/bin/studio64.exe" ] && [ ! -f "$AS_DIR/bin/studio.bat" ]; then
  mkdir -p "$AS_DIR"
  unzip -q "$INST/android-studio.zip" -d "D:/"
  # ZIP 解压后顶层是 android-studio-2026.2.2.11
  if [ -d "D:/android-studio-2026.2.2.11" ]; then
    mv "D:/android-studio-2026.2.2.11" "$AS_DIR"
  fi
fi
ls "$AS_DIR/bin/" | head -5

echo "== 2. 部署命令行工具（sdkmanager） =="
mkdir -p "$SDK_DIR/cmdline-tools"
if [ ! -f "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager.bat" ]; then
  unzip -q "$INST/cmdline-tools.zip" -d "$SDK_DIR/cmdline-tools/"
  mv "$SDK_DIR/cmdline-tools/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
fi
ls "$SDK_DIR/cmdline-tools/latest/bin/" | head -5

echo "== 3. 接受 SDK 协议 =="
yes | "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager.bat" --licenses > /dev/null 2>&1 || true

echo "== 4. 安装 SDK Platform 34 + Build Tools =="
"$SDK_DIR/cmdline-tools/latest/bin/sdkmanager.bat" \
  "platforms;android-34" "build-tools;34.0.0" "platform-tools"

echo "== 5. 写 local.properties =="
printf 'sdk.dir=D:/AndroidSdk\n' > "$(dirname "$0")/../local.properties"

echo "== 完成 =="
echo "Android Studio: $AS_DIR/bin/studio64.exe"
echo "SDK: $SDK_DIR"
