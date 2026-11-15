# Gradle 8.11 + Firebase/OSS-licenses eklentileri JDK 17+ ister. Bu betik JDK 21'i bulup
# yalnızca bu PowerShell oturumu için JAVA_HOME olarak ayarlar, sonra gateway testlerini ve Android derlemesini çalıştırır.
# Kullanım:  .\scripts\build-android.ps1            (test + assembleDebug)
#            .\scripts\build-android.ps1 -Install   (derleyip emülatöre kurar)
param([switch]$Install)
$ErrorActionPreference = "Stop"
Set-Location (Split-Path -Parent $PSScriptRoot)

$jdk = Get-ChildItem "$env:USERPROFILE\.gradle\jdks" -Directory -ErrorAction SilentlyContinue |
  Where-Object Name -Match '21|17' | Sort-Object Name -Descending | Select-Object -First 1
if (-not $jdk) { throw "JDK 17/21 bulunamadı: $env:USERPROFILE\.gradle\jdks" }
$env:JAVA_HOME = $jdk.FullName
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Write-Host "JAVA_HOME = $env:JAVA_HOME"

$tasks = if ($Install) { @(":argent-android:installDebug") } else { @(":argent-gateway:test", ":argent-android:assembleDebug") }
.\gradlew.bat --no-daemon --max-workers=1 `
  "-Dorg.gradle.java.home=$env:JAVA_HOME" `
  "-Duser.home=$env:USERPROFILE" `
  "-Dorg.gradle.jvmargs=-Xmx1g -Dfile.encoding=UTF-8" `
  "-Pkotlin.compiler.execution.strategy=in-process" `
  @tasks
if ($LASTEXITCODE -ne 0) { throw "Gradle başarısız oldu." }
if ($Install) {
  $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
  & $adb shell monkey -p com.argent.android 1
}
