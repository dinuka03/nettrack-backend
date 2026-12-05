param(
    [string]$DestDir = "D:\My\NetTrack\dist\windows",
    [string]$AppVersion = "1.0.6",
    [string]$SignTool = "signtool.exe",
    [string]$CertificateThumbprint,
    [switch]$MachineCertificateStore,
    [string]$SigningLibrary,
    [string]$SigningMetadata,
    [string]$TimestampUrl,
    [switch]$UnsignedTestBuild
)

$ErrorActionPreference = "Stop"

$certificateSigning = -not [string]::IsNullOrWhiteSpace($CertificateThumbprint)
$profileSigning = $SigningLibrary -and $SigningMetadata
if ($UnsignedTestBuild) {
    if ($certificateSigning -or $SigningLibrary -or $SigningMetadata) {
        throw "Unsigned test builds cannot use signing options."
    }
} elseif (($certificateSigning -eq [bool]$profileSigning) -or
          ([bool]$SigningLibrary -ne [bool]$SigningMetadata) -or -not $TimestampUrl) {
    throw "Supply a certificate thumbprint or signing library and metadata, plus a timestamp URL. Use -UnsignedTestBuild for packaging tests."
}

function Invoke-Checked {
    param([string]$Program, [string[]]$Arguments)
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "$Program failed with exit code $LASTEXITCODE"
    }
}

function Sign-Artifact {
    param([string]$Path)
    Invoke-Checked $SignTool (@("sign", "/fd", "SHA256", "/tr", $TimestampUrl, "/td", "SHA256") + $signerArguments + @($Path))
    Invoke-Checked $SignTool @("verify", "/pa", "/all", "/tw", $Path)
    $signature = Get-AuthenticodeSignature -LiteralPath $Path
    if ($signature.Status -ne "Valid" -or -not $signature.TimeStamperCertificate) {
        throw "Expected a valid timestamped Authenticode signature on $Path"
    }
}

$repoRoot = Split-Path -Parent $PSScriptRoot
$jarName = "nettrack-backend-0.0.1-SNAPSHOT.jar"
$jarPath = Join-Path $repoRoot "target\$jarName"
if (-not (Test-Path -LiteralPath $jarPath -PathType Leaf)) {
    throw "Packaged JAR not found at $jarPath. Run 'mvn package' first."
}

if (-not $UnsignedTestBuild) {
    $SignTool = (Get-Command $SignTool -CommandType Application).Source
    if ($certificateSigning) {
        $signerArguments = @("/sha1", $CertificateThumbprint)
        if ($MachineCertificateStore) {
            $signerArguments += "/sm"
        }
    } else {
        $signerArguments = @("/dlib", (Resolve-Path -LiteralPath $SigningLibrary).Path,
                            "/dmdf", (Resolve-Path -LiteralPath $SigningMetadata).Path)
    }
}

$installerName = "NetTrack-$AppVersion.exe"
$destination = New-Item -ItemType Directory -Path $DestDir -Force
$installerPath = Join-Path $destination.FullName $installerName
if (Test-Path -LiteralPath $installerPath) {
    throw "Installer already exists at $installerPath"
}

$workDir = Join-Path $repoRoot ("target\jpackage-" + [guid]::NewGuid())
$inputDir = Join-Path $workDir "input"
$imageDir = Join-Path $workDir "image"
$installerDir = Join-Path $workDir "installer"
$buildTemp = Join-Path $workDir "build"
New-Item -ItemType Directory -Path $inputDir, $imageDir, $installerDir, $buildTemp | Out-Null
Copy-Item -LiteralPath $jarPath -Destination $inputDir
$iconPath = Join-Path $repoRoot "src\main\resources\NetTrack.ico"

Invoke-Checked jpackage @(
    "--type", "app-image", "--name", "NetTrack", "--app-version", $AppVersion,
    "--vendor", "NetTrack", "--description", "NetTrack Network Bandwidth Monitor",
    "--icon", $iconPath, "--input", $inputDir, "--main-jar", $jarName, "--dest", $imageDir,
    "--java-options", "-Dnettrack.desktop.enabled=true",
    "--java-options", "-Dnettrack.monitoring.enabled=true",
    "--java-options", "-Djava.awt.headless=false"
)

$appImage = Join-Path $imageDir "NetTrack"
$launcher = Join-Path $appImage "NetTrack.exe"
if (-not $UnsignedTestBuild) {
    Sign-Artifact $launcher
}
$launcherHash = (Get-FileHash -LiteralPath $launcher).Hash

Invoke-Checked jpackage @(
    "--type", "exe", "--app-image", $appImage, "--name", "NetTrack",
    "--app-version", $AppVersion, "--vendor", "NetTrack",
    "--description", "NetTrack Network Bandwidth Monitor", "--dest", $installerDir,
    "--temp", $buildTemp, "--install-dir", "NetTrack", "--win-per-user-install",
    "--win-shortcut", "--win-menu", "--win-menu-group", "NetTrack",
    "--win-upgrade-uuid", "7e6b7c2d-8f3e-4c1c-a3b5-9d8f4f9a1b01"
)

if ((Get-FileHash -LiteralPath $launcher).Hash -ne $launcherHash) {
    throw "jpackage modified the app-image launcher while building the installer."
}
$stagedInstaller = Join-Path $installerDir $installerName
if (-not $UnsignedTestBuild) {
    Sign-Artifact $stagedInstaller
}
[System.IO.File]::Move($stagedInstaller, $installerPath)
Write-Host "App-image launcher: $launcher"
Write-Host "Windows installer: $installerPath"
