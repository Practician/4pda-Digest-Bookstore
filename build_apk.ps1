$ErrorActionPreference = "Stop"
if (Test-Path ".\gradlew.bat") {
    .\gradlew.bat assembleDebug assembleRelease
} else {
    gradle assembleDebug assembleRelease
}
Write-Host "APK build complete! Check app/build/outputs/apk/"
