param(
    [string]$Jdk = "C:\Program Files\Zulu\zulu-17",
    [string]$Avd = "keaboard_test",
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
Set-Location $root

if (Test-Path $Jdk) {
    $env:JAVA_HOME = $Jdk
}

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$adb = Join-Path $sdk "platform-tools\adb.exe"
$emulator = Join-Path $sdk "emulator\emulator.exe"
$apk = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
$shots = Join-Path $root "artifacts\ui-smoke"
New-Item -ItemType Directory -Force $shots | Out-Null

if (-not $SkipBuild) {
    & (Join-Path $root "gradlew.bat") assembleDebug "-PuiTest=true" --console=plain
    if ($LASTEXITCODE -ne 0) { throw "gradle assembleDebug failed" }
}

$devices = & $adb devices
if ($devices -notmatch "emulator-\d+\s+device") {
    if (-not (Test-Path $emulator)) { throw "emulator not found: $emulator" }
    Start-Process -FilePath $emulator -ArgumentList @(
        "-avd", $Avd, "-no-window", "-no-audio", "-no-boot-anim",
        "-no-snapshot", "-gpu", "swiftshader_indirect"
    ) | Out-Null
}
& $adb wait-for-device
$deadline = (Get-Date).AddMinutes(4)
do {
    Start-Sleep -Seconds 3
    $boot = (& $adb shell getprop sys.boot_completed 2>$null).Trim()
} while ($boot -ne "1" -and (Get-Date) -lt $deadline)
if ($boot -ne "1") { throw "emulator did not boot" }

& $adb install -r $apk
& $adb shell ime enable io.keaboard.ai/.ime.KeyboardImeService | Out-Null
& $adb shell ime set io.keaboard.ai/.ime.KeyboardImeService | Out-Null

function Shot([string]$name) {
    $remote = "/sdcard/$name.png"
    & $adb shell screencap -p $remote
    & $adb pull $remote (Join-Path $shots "$name.png") | Out-Null
}

& $adb shell am start -n io.keaboard.ai/.settings.UiProbeActivity | Out-Null
Start-Sleep -Seconds 3
Shot "ime"

& $adb shell am start -n io.keaboard.ai/.settings.SettingsHomeActivity | Out-Null
Start-Sleep -Seconds 2
Shot "settings-home"

& $adb shell am start -n io.keaboard.ai/.settings.ThemeGalleryActivity | Out-Null
Start-Sleep -Seconds 3
Shot "theme-gallery"

Write-Host "UI smoke done: $shots"
