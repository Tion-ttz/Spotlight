# 使用项目自带的 Gradle 8.9 和校验值。示例 .\build.ps1 -Test -Install
param(
    [switch]$Test,
    [switch]$Install,
    [string]$JavaHome = $env:JAVA_HOME,
    [ValidateSet('arm64-v8a', 'armeabi-v7a', 'x86_64', 'x86')]
    [string]$Abi,
    [string]$Serial = $env:ANDROID_SERIAL
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot

if ($JavaHome) {
    $env:JAVA_HOME = $JavaHome
} elseif (-not (Get-Command java -ErrorAction SilentlyContinue)) {
    $studio = 'C:\Program Files\Android\Android Studio\jbr'
    if (Test-Path (Join-Path $studio 'bin\java.exe')) {
        $env:JAVA_HOME = $studio
    } else {
        throw '请安装 JDK 17 并设置 JAVA_HOME，或者传入 -JavaHome。'
    }
}

$wrapper = if ($env:OS -eq 'Windows_NT') { 'gradlew.bat' } else { 'gradlew' }
$gradle = Join-Path $root $wrapper
$tasks = @()
if ($Test) { $tasks += @(':app:testDebugUnitTest', ':app:lintDebug') }
$tasks += ':app:assembleDebug'
if ($Abi) { $tasks += "-PspotlightAbi=$Abi" }

& $gradle -p $root @tasks --console=plain
if ($LASTEXITCODE -ne 0) { throw "构建失败，退出码 $LASTEXITCODE" }

$directory = Join-Path $root 'app/build/outputs/apk/debug'
$metadata = Get-Content (Join-Path $directory 'output-metadata.json') -Raw -Encoding UTF8 | ConvertFrom-Json
$artifact = $metadata.elements[0]
$apk = Join-Path $directory $artifact.outputFile
if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw "未找到产物 $apk" }
$suffix = if ($Abi) { "-$Abi" } else { '' }
$out = Join-Path (Split-Path $root -Parent) "Spotlight-$($artifact.versionName)$suffix-debug.apk"
Copy-Item -LiteralPath $apk -Destination $out -Force
$size = [math]::Round((Get-Item -LiteralPath $out).Length / 1MB, 2)
Write-Host "已生成 $out ($size MB)" -ForegroundColor Green

if ($Install) {
    $device = @()
    if ($Serial) { $device = @('-s', $Serial) }
    & adb @device install -r $out
    if ($LASTEXITCODE -ne 0) { throw '安装失败。请检查设备、APK 架构以及已安装应用的签名。' }
}
