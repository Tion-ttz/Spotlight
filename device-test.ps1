# 只操作选中的测试设备。示例 .\device-test.ps1 -Serial emulator-5554
param(
    [switch]$Swipe,
    [string]$Apk = (Join-Path $PSScriptRoot 'app/build/outputs/apk/debug/app-debug.apk'),
    [string]$Serial = $env:ANDROID_SERIAL
)

$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $Apk -PathType Leaf)) { throw "未找到 $Apk，请先运行构建或指定 -Apk。" }
$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) {
    foreach ($sdk in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
        if (-not $sdk) { continue }
        $candidate = Join-Path $sdk 'platform-tools/adb.exe'
        if (Test-Path -LiteralPath $candidate) { $adb = $candidate; break }
    }
}
if (-not $adb) { throw '未找到 adb，请安装 Android SDK platform-tools。' }

$devices = @(& $adb devices | ForEach-Object {
    if ($_ -match '^(\S+)\s+device$') { $Matches[1] }
})
if ($LASTEXITCODE -ne 0 -or $devices.Count -eq 0) { throw '请连接设备并允许 USB 调试。' }
if (-not $Serial) {
    if ($devices.Count -ne 1) { throw "检测到多台设备，请传入 -Serial。可选 $($devices -join '，')" }
    $Serial = $devices[0]
}
if ($Serial -notin $devices -or $Serial -notmatch '^[\w.:\[\]-]+$') { throw "设备 $Serial 未就绪或序列号无效。" }

function Invoke-SpotlightAdb {
    param([string[]]$Command)
    $result = & $adb -s $Serial @Command
    if ($LASTEXITCODE -ne 0) { throw "adb 操作失败，退出码 $LASTEXITCODE，命令 $($Command[0])" }
    return $result
}

Write-Host "在 $Serial 上安装并启动 Spotlight" -ForegroundColor Cyan
Invoke-SpotlightAdb -Command @('install', '-r', $Apk)
$launch = Invoke-SpotlightAdb -Command @('shell', 'am', 'start', '-W', '-n', 'com.spotlight.app/.ui.SpotlightActivity')
$launch
if ($launch -match '^Error:|^Status:\s+(timeout|error)') { throw 'Spotlight 启动失败或超时。' }

if ($Swipe) {
    $resolution = Invoke-SpotlightAdb -Command @('shell', 'wm', 'size') | Select-Object -Last 1
    if ($resolution -notmatch '(\d+)x(\d+)') { throw '无法获取屏幕尺寸。' }
    $x = [int]([int]$Matches[1] * 0.5)
    $start = [int]([int]$Matches[2] * 0.36)
    $end = [int]([int]$Matches[2] * 0.72)
    Invoke-SpotlightAdb -Command @('shell', 'input', 'keyevent', 'KEYCODE_HOME') | Out-Null
    Start-Sleep -Milliseconds 800
    Invoke-SpotlightAdb -Command @('shell', 'input', 'swipe', $x, $start, $x, $end, '250')
    Start-Sleep -Milliseconds 1000
}

# 不清空设备日志。只在 Spotlight 位于前台时截屏，避免保存其它应用内容。
$focus = Invoke-SpotlightAdb -Command @('shell', 'dumpsys', 'window', 'windows') |
    Select-String -Pattern 'mCurrentFocus=' | Select-Object -First 1
if (-not $focus) {
    $focus = Invoke-SpotlightAdb -Command @('shell', 'dumpsys', 'window') |
        Select-String -Pattern 'mCurrentFocus=' | Select-Object -First 1
}
if ("$focus" -notmatch 'com\.spotlight\.app/') { throw 'Spotlight 不在前台，已跳过截图。' }
$shot = Join-Path $PSScriptRoot 'device-screenshot.png'
# 用原始字节流保存 PNG，兼容会将 > 重定向内容转成文本的 Windows PowerShell 5.1。
$process = New-Object System.Diagnostics.Process
$process.StartInfo.FileName = $adb
$process.StartInfo.Arguments = "-s $Serial exec-out screencap -p"
$process.StartInfo.UseShellExecute = $false
$process.StartInfo.RedirectStandardOutput = $true
try {
    [void]$process.Start()
    $file = [System.IO.File]::Create($shot)
    try { $process.StandardOutput.BaseStream.CopyTo($file) } finally { $file.Dispose() }
    $process.WaitForExit()
    if ($process.ExitCode -ne 0 -or (Get-Item -LiteralPath $shot).Length -lt 8) { throw '截图失败。' }
} finally {
    $process.Dispose()
}
Write-Host "截图已保存到 $shot" -ForegroundColor Green
