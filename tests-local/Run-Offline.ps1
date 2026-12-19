# Start an isolated NeoForge GameTest server using an existing Gradle 8.10.2 cache.
param([string]$Gradle = 'gradle', [switch]$Recheck, [switch]$Observations, [switch]$WithPromaid)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$dir = Join-Path $PSScriptRoot '.run'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$homeDir = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path $env:USERPROFILE '.gradle' }
$artifacts = Join-Path $homeDir 'caches/modules-2/files-2.1/net.neoforged/neoforge/21.1.265'
$userdev = Get-ChildItem -LiteralPath $artifacts -File -Recurse -Filter '*-userdev.jar' | Select-Object -First 1
if (!$userdev) { throw "Missing 21.1.265 userdev in Gradle cache. Build the project first." }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($userdev.FullName)
$config = Join-Path $dir 'config.json'
try {
    [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry('config.json'),$config,$true)
} finally { $zip.Dispose() }
if ((Get-FileHash -LiteralPath $config).Hash -ne '6BA7379C288BF716608E2076FF1AA4851E9D49664E92BE9C98260E1E3329DEBA') {
    throw 'Unexpected moddev config hash for NeoForge 21.1.265'
}
$oldClasses = $env:MOD_CLASSES
Push-Location -LiteralPath $root
try {
    $extra = @()
    if ($Recheck) { $extra += '-Precheck' }
    if ($Observations) { $extra += '-Pobservations' }
    & $Gradle -Pintegration @extra -I tests-local/offline.gradle offlineTestCP --offline --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Cannot prepare the test runtime. Check the Gradle cache.' }
    $b = Join-Path $root 'build-gametest'
    $env:MOD_CLASSES = "maidmining%%$b\classes\java\main;maidmining%%$b\resources\main"
    $gameDir = if ($WithPromaid) { 'run-promaid' } else { 'run-gametest' }
    if ($WithPromaid -and !(Get-ChildItem -Path 'run-promaid/mods/*.jar' -File -ErrorAction SilentlyContinue)) {
        throw 'Place the Promaid JAR in run-promaid/mods before using -WithPromaid.'
    }
    New-Item -ItemType Directory -Force -Path $gameDir | Out-Null
    Set-Location -LiteralPath $gameDir
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
    & $java -Xmx2G '@../tests-local/.run/test.args' '@../build-gametest/moddev/gameTestServerRunVmArgs.txt' '@../build-gametest/moddev/gameTestServerRunProgramArgs.txt'
    if ($LASTEXITCODE -ne 0) { throw "GameTest failed with exit code $LASTEXITCODE." }
} finally {
    $env:MOD_CLASSES = $oldClasses
    Pop-Location
}
