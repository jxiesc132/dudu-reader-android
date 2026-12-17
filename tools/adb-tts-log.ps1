# 装 APK、抓朗读日志（PowerShell 版，不需要 bash）。
# 从任何目录调用都行：脚本会自己切到项目根目录。
#
# 荣耀/华为把第三方应用的 logcat 加密成 (HKS) 密文块，adb 读不到明文。
# 所以 App 自己把关键时序写进 tts.log，用 pull 模式取出来。
#
# 用法：
#   ... adb-tts-log.ps1 install   只装 APK（-r 覆盖，保留已录音色）
#   ... adb-tts-log.ps1 pull      取 App 写的 tts.log 并打印（最常用）
#   ... adb-tts-log.ps1 clear     清空手机上的 tts.log，便于从零观察
#   ... adb-tts-log.ps1 log       抓 logcat（本机可能只有密文，仅作备用）
#   ... adb-tts-log.ps1 both      装 + 清日志 + 启动应用

param(
    [ValidateSet('install', 'pull', 'clear', 'log', 'both')]
    [string]$Action = 'pull',
    [int]$Tail = 200
)

$ErrorActionPreference = 'Stop'
# 脚本在 tools/ 下，项目根是它的上一级；切过去后相对路径才指得对
$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root

$Adb = if ($env:ADB) { $env:ADB } else { 'D:/AndroidSdk/platform-tools/adb.exe' }
$Apk = 'app/build/outputs/apk/debug/app-debug.apk'
$Pkg = 'com.dudu.reader'
# 外部私有目录，adb 可直接读；App 里 TtsLog 写的就是这里
$Remote = "/sdcard/Android/data/$Pkg/files/tts.log"
$Out = 'build/tts.log'

# 日志按标签过滤：TtsController 看预约与回收，LocalTts 看装载与合成，
# ReaderActivity 看 onStart/onStop 侧的预装载，AndroidRuntime 抓崩溃
$Filter = @(
    'TtsController:V', 'TtsPlayer:V', 'LocalTts:V', 'TtsDownloader:V',
    'VoiceRecorder:V', 'ReaderActivity:V', 'AndroidRuntime:E', '*:S'
)

function Assert-Device {
    if (-not (Test-Path $Adb)) {
        Write-Host "找不到 adb：$Adb" -ForegroundColor Red
        Write-Host '改一下环境变量 ADB 指向你的 adb.exe'
        exit 1
    }
    $lines = & $Adb devices | Select-Object -Skip 1 | Where-Object { $_ -match '\sdevice$' }
    if (-not $lines) {
        Write-Host '没有可用设备。先在手机上打开「开发者选项 → USB 调试」，插线后授权本机。' -ForegroundColor Yellow
        Write-Host '当前设备列表：'
        & $Adb devices -l
        exit 1
    }
    Write-Host '已连接：'
    # adb 用制表符分隔序列号与状态，这里换成空格显示，免得挤成「XXXXdevice」
    $lines | ForEach-Object { Write-Host ('  ' + ($_ -replace '\s+', ' ')) }
}

# 荣耀/华为的 logcat 会插加密块（beginning of (HKS)...(HKE)），
# 一堆十六进制糊在屏幕上，过滤掉只留可读行
function Remove-Noise {
    process {
        if ($_ -notmatch '^-+ beginning of') {
            $_
        }
    }
}

function Invoke-Install {
    if (-not (Test-Path $Apk)) {
        Write-Host 'APK 不存在，先构建：' -ForegroundColor Red
        Write-Host '  powershell -ExecutionPolicy Bypass -File tools\build-apk.ps1'
        exit 1
    }
    Write-Host "== 安装 $Apk =="
    # -r 覆盖安装并保留数据（已录的音色不会丢）
    & $Adb install -r $Apk
    if ($LASTEXITCODE -ne 0) {
        Write-Host '安装失败。若是 INSTALL_FAILED_USER_RESTRICTED，去开发人员选项打开「USB 调试（安全设置）」' -ForegroundColor Red
        exit 1
    }
    Write-Host '== 启动应用 =='
    & $Adb shell monkey -p com.dudu.reader -c android.intent.category.LAUNCHER 1 | Out-Null
}

function Invoke-Log {
    New-Item -ItemType Directory -Force -Path 'build' | Out-Null
    # 先清空旧日志，避免上一次的记录混进来
    & $Adb logcat -c
    Write-Host '== 开始抓日志，操作完按 Ctrl+C 结束 ==' -ForegroundColor Cyan
    Write-Host "   记录同时写入 $Out"
    # -v time 让每行带毫秒级时间，便于算「切后台过了多久」
    & $Adb logcat -v time @Filter | Remove-Noise | Tee-Object -FilePath $Out
}

# App 自己写的 tts.log，荣耀的加密 logcat 绕不过去时靠它
function Invoke-Pull {
    New-Item -ItemType Directory -Force -Path 'build' | Out-Null
    $exists = & $Adb shell "[ -f $Remote ] && echo yes || echo no"
    if ($exists.Trim() -ne 'yes') {
        Write-Host "手机上还没有 $Remote" -ForegroundColor Yellow
        Write-Host '先在应用里进阅读页、点一次朗读、切后台再回来，让日志有内容。'
        exit 1
    }
    Write-Host '== 拉取 tts.log ==' -ForegroundColor Cyan
    # adb pull 把进度打在 stderr，PowerShell 会当错误抛；这里屏蔽掉，只认文件有没有到
    $ErrorActionPreference = 'Continue'
    & $Adb pull $Remote $Out 2>&1 | Out-Null
    $ErrorActionPreference = 'Stop'
    if (-not (Test-Path $Out)) {
        Write-Host '拉取失败，检查数据线连接' -ForegroundColor Red
        exit 1
    }
    $lines = Get-Content -Path $Out -Encoding UTF8
    Write-Host "== 共 $($lines.Count) 行，显示最近 $Tail 行 ==" -ForegroundColor Green
    $lines | Select-Object -Last $Tail
}

function Invoke-Clear {
    & $Adb shell "rm -f $Remote"
    Write-Host '已清空手机上的 tts.log' -ForegroundColor Green
}

Assert-Device
switch ($Action) {
    'install' { Invoke-Install }
    'pull' { Invoke-Pull }
    'clear' { Invoke-Clear }
    'log' { Invoke-Log }
    'both' {
        Invoke-Install
        Invoke-Clear
        Start-Sleep -Seconds 1
        & $Adb shell monkey -p $Pkg -c android.intent.category.LAUNCHER 1 | Out-Null
        Write-Host '== 应用已启动，去操作一遍，然后跑 pull 取日志 ==' -ForegroundColor Cyan
    }
}
