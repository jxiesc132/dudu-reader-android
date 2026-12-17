@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

rem 双击这个文件即可：装 APK + 实时抓朗读日志。
rem 想只装 / 只导出已有日志，把下面的 both 改成 install 或 dump。

echo ========================================
echo   嘟嘟阅读 - 装 APK 并抓朗读日志
echo ========================================
echo.
echo   1 = 装 APK 并实时抓日志（both）
echo   2 = 只装 APK（install）
echo   3 = 只导出已有日志（dump，不阻塞）
echo.
set /p CHOICE=输入 1/2/3 后回车（直接回车默认 1）:

if "%CHOICE%"=="2" set MODE=install
if "%CHOICE%"=="3" set MODE=dump
if not defined MODE set MODE=both

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\adb-tts-log.ps1" %MODE%

echo.
echo 已结束。按任意键关闭窗口。
pause >nul
