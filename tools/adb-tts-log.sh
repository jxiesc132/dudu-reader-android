#!/usr/bin/env bash
# 装 APK 并只抓本应用朗读相关的日志，方便对齐「预装载 / 切后台 / 回收」的时序。
# 用法：
#   bash tools/adb-tts-log.sh install   只装 APK
#   bash tools/adb-tts-log.sh log       只抓日志（另存 build/tts-log.txt）
#   bash tools/adb-tts-log.sh both      先装再抓
set -e
cd "$(dirname "$0")/.."

ADB="${ADB:-D:/AndroidSdk/platform-tools/adb.exe}"
PKG=com.dudu.reader
APK=app/build/outputs/apk/debug/app-debug.apk
OUT=build/tts-log.txt

# 日志按标签过滤：TtsController 看预约与回收，LocalTts 看装载与合成，
# ReaderActivity 看 onStart/onStop 侧的预装载，AndroidRuntime 抓崩溃
FILTER="TtsController:V TtsPlayer:V LocalTts:V TtsDownloader:V VoiceRecorder:V ReaderActivity:V AndroidRuntime:E *:S"

need_device() {
  local list
  list="$("$ADB" devices | sed -n '2,$p' | grep -w device || true)"
  if [ -z "$list" ]; then
    echo "没有可用设备。先在手机上打开「开发者选项 → USB 调试」，插线后授权本机。"
    echo "当前设备列表："
    "$ADB" devices -l
    exit 1
  fi
  echo "已连接："
  echo "$list"
}

do_install() {
  if [ ! -f "$APK" ]; then
    echo "APK 不存在，先跑：bash tools/build-apk.sh"
    exit 1
  fi
  echo "== 安装 $APK =="
  # -r 覆盖安装并保留数据（已录的音色不会丢）
  "$ADB" install -r "$APK"
  echo "== 启动应用 =="
  "$ADB" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
}

do_log() {
  mkdir -p build
  # 先清空旧日志，避免上一次的记录混进来
  "$ADB" logcat -c
  echo "== 开始抓日志，操作完按 Ctrl+C 结束 =="
  echo "   记录同时写入 $OUT"
  # -v time 让每行带毫秒级时间，便于算「切后台过了多久」
  "$ADB" logcat -v time $FILTER | tee "$OUT"
}

case "${1:-both}" in
  install) need_device; do_install ;;
  log) need_device; do_log ;;
  both) need_device; do_install; sleep 2; do_log ;;
  *)
    echo "用法：bash tools/adb-tts-log.sh [install|log|both]"
    exit 1
    ;;
esac
