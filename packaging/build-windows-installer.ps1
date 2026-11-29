param(
    [string]$DestDir = "D:\My\NetTrack\dist\windows",
    [string]$AppVersion = "1.0.1"
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$jarPath = Join-Path $repoRoot "target\nettrack-backend-0.0.1-SNAPSHOT.jar"
if (-not (Test-Path $jarPath)) {
    throw "Packaged JAR not found at $jarPath. Run 'mvn clean package' first."
}

$iconPath = Join-Path $repoRoot "src\main\resources\NetTrack.ico"

$inputDir = Join-Path $repoRoot "target\jpackage-input"
if (Test-Path $inputDir) {
    Remove-Item -Recurse -Force $inputDir
}
New-Item -ItemType Directory -Path $inputDir | Out-Null
Copy-Item $jarPath -Destination $inputDir

if (-not (Test-Path $DestDir)) {
    New-Item -ItemType Directory -Path $DestDir -Force | Out-Null
}

$existingExe = Join-Path $DestDir "NetTrack-$AppVersion.exe"
if (Test-Path $existingExe) {
    Remove-Item -Force $existingExe
}

& jpackage `
    --type exe `
    --name NetTrack `
    --app-version $AppVersion `
    --vendor "NetTrack" `
    --description "NetTrack Network Bandwidth Monitor" `
    --icon $iconPath `
    --input $inputDir `
    --main-jar "nettrack-backend-0.0.1-SNAPSHOT.jar" `
    --dest $DestDir `
    --install-dir NetTrack `
    --win-per-user-install `
    --win-shortcut `
    --win-menu `
    --win-menu-group NetTrack `
    --win-upgrade-uuid "7e6b7c2d-8f3e-4c1c-a3b5-9d8f4f9a1b01" `
    --java-options "-Dnettrack.desktop.enabled=true" `
    --java-options "-Dnettrack.monitoring.enabled=true" `
    --java-options "-Djava.awt.headless=false"

if ($LASTEXITCODE -ne 0) {
    throw "jpackage failed with exit code $LASTEXITCODE"
}

Write-Host "Windows installer created at: $existingExe"
