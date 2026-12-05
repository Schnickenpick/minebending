# Minebending: update + play with the official Minecraft Launcher (no Prism, no extra login).
# Started by Minebending.bat, which always fetches the newest copy of this script from GitHub first.
#
#  1. first run: adds a "Minebending VR" profile (Fabric 26.2, own game folder) to the Minecraft Launcher
#  2. every run: syncs mods from the pack on GitHub (packwiz-installer)
#  3. opens the Minecraft Launcher, the profile is preselected -> click Play
#
# Test/override env vars: MB_MC_DIR (.minecraft folder), MB_GAME_DIR (Minebending game folder), MB_NO_LAUNCH=1
$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"   # Invoke-WebRequest is very slow with the progress bar on PS 5.1
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$PackUrl       = "https://raw.githubusercontent.com/Schnickenpick/minebending/main/pack/pack.toml"
$McVersion     = "26.2"
$LoaderVersion = "0.20.1"
$ProfileKey    = "minebending-vr"
$ProfileName   = "Minebending VR"
$JvmArgs       = "-Xms4G -Xmx4G -XX:+UseZGC -XX:+AlwaysPreTouch -XX:+DisableExplicitGC"
$BootstrapUrl  = "https://github.com/packwiz/packwiz-installer-bootstrap/releases/download/v0.0.3/packwiz-installer-bootstrap.jar"
$JreUrl        = "https://api.adoptium.net/v3/binary/latest/25/ga/windows/x64/jre/hotspot/normal/eclipse"

$McDir   = if ($env:MB_MC_DIR)   { $env:MB_MC_DIR }   else { Join-Path $env:APPDATA ".minecraft" }
$GameDir = if ($env:MB_GAME_DIR) { $env:MB_GAME_DIR } else { Join-Path $env:APPDATA ".minebending" }
$Utf8NoBom = New-Object System.Text.UTF8Encoding $false

function Write-Step($msg) { Write-Host ""; Write-Host "== $msg" -ForegroundColor Cyan }

# --- 0. the launcher must be closed while we edit its profile file ------------------------------------------
function Test-LauncherRunning {
    [bool](Get-Process -ErrorAction SilentlyContinue | Where-Object { $_.ProcessName -match '^(MinecraftLauncher|Minecraft)$' })
}
if (-not $env:MB_NO_LAUNCH) {
    while (Test-LauncherRunning) {
        Write-Host "Please close the Minecraft Launcher (and Minecraft), then press Enter." -ForegroundColor Yellow
        [void](Read-Host)
    }
}

New-Item -ItemType Directory -Force $GameDir | Out-Null

# --- 1. Fabric version + launcher profile --------------------------------------------------------------------
Write-Step "Checking Fabric $LoaderVersion for Minecraft $McVersion"
$versionJson = Invoke-RestMethod "https://meta.fabricmc.net/v2/versions/loader/$McVersion/$LoaderVersion/profile/json"
$versionId = $versionJson.id
$versionDir = Join-Path $McDir "versions\$versionId"
$versionFile = Join-Path $versionDir "$versionId.json"
if (-not (Test-Path $versionFile)) {
    New-Item -ItemType Directory -Force $versionDir | Out-Null
    [IO.File]::WriteAllText($versionFile, ($versionJson | ConvertTo-Json -Depth 100), $Utf8NoBom)
    # The launcher expects a jar next to the json; like the Fabric installer, an empty one is enough.
    [IO.File]::WriteAllBytes((Join-Path $versionDir "$versionId.jar"), [byte[]](0x50,0x4B,0x05,0x06 + (,0 * 18)))
    Write-Host "Installed $versionId"
} else { Write-Host "$versionId already installed" }

Write-Step "Setting up the '$ProfileName' profile in the Minecraft Launcher"
$profileFiles = @("launcher_profiles.json", "launcher_profiles_microsoft_store.json") |
    ForEach-Object { Join-Path $McDir $_ } | Where-Object { Test-Path $_ }
if (-not $profileFiles) {
    $new = Join-Path $McDir "launcher_profiles.json"
    New-Item -ItemType Directory -Force $McDir | Out-Null
    [IO.File]::WriteAllText($new, '{ "profiles": {}, "settings": {}, "version": 3 }', $Utf8NoBom)
    $profileFiles = @($new)
}
$now = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ss.fffZ")
foreach ($pf in $profileFiles) {
    $backup = "$pf.minebending-backup"
    if (-not (Test-Path $backup)) { Copy-Item $pf $backup }
    $data = [IO.File]::ReadAllText($pf) | ConvertFrom-Json
    if (-not $data.profiles) { $data | Add-Member -NotePropertyName profiles -NotePropertyValue ([pscustomobject]@{}) -Force }
    $existing = $data.profiles.$ProfileKey
    $profile = [ordered]@{
        created       = if ($existing -and $existing.created) { $existing.created } else { $now }
        icon          = "Diamond_Block"
        lastUsed      = $now                 # newest lastUsed = preselected in the launcher
        lastVersionId = $versionId
        name          = $ProfileName
        type          = "custom"
        gameDir       = $GameDir
        javaArgs      = $JvmArgs
    }
    $data.profiles | Add-Member -NotePropertyName $ProfileKey -NotePropertyValue ([pscustomobject]$profile) -Force
    [IO.File]::WriteAllText($pf, ($data | ConvertTo-Json -Depth 100), $Utf8NoBom)
    Write-Host "Profile written to $(Split-Path $pf -Leaf)"
}

# --- 2. Java for the mod updater -----------------------------------------------------------------------------
Write-Step "Looking for Java (only used to download mods)"
$java = $null
$localJre = Join-Path $GameDir "updater-jre\bin\java.exe"
if (Test-Path $localJre) { $java = $localJre }
if (-not $java) {
    $cmd = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($cmd) { $java = $cmd.Source }
}
if (-not $java) {
    # Java the Minecraft Launcher downloaded for itself (classic launcher and Xbox app launcher locations)
    $roots = @(
        (Join-Path $McDir "runtime"),
        (Join-Path $env:LOCALAPPDATA "Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime")
    ) | Where-Object { Test-Path $_ }
    foreach ($r in $roots) {
        $found = Get-ChildItem $r -Recurse -Filter java.exe -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { $java = $found.FullName; break }
    }
}
if (-not $java) {
    Write-Host "No Java found, downloading a small private copy (once, ~50 MB)..."
    $zip = Join-Path $GameDir "updater-jre.zip"
    $tmp = Join-Path $GameDir "updater-jre-tmp"
    Invoke-WebRequest $JreUrl -OutFile $zip -UseBasicParsing
    if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
    Expand-Archive $zip -DestinationPath $tmp
    $inner = Get-ChildItem $tmp -Directory | Select-Object -First 1
    Move-Item $inner.FullName (Join-Path $GameDir "updater-jre")
    Remove-Item $zip, $tmp -Recurse -Force
    $java = $localJre
}
Write-Host "Using $java"

# --- 3. sync mods ---------------------------------------------------------------------------------------------
Write-Step "Updating Minebending and mods"
$bootstrap = Join-Path $GameDir "packwiz-installer-bootstrap.jar"
if (-not (Test-Path $bootstrap)) { Invoke-WebRequest $BootstrapUrl -OutFile $bootstrap -UseBasicParsing }
Push-Location $GameDir
try {
    & $java -jar $bootstrap -s client $PackUrl
    $updateOk = ($LASTEXITCODE -eq 0)
} finally { Pop-Location }
if (-not $updateOk) {
    Write-Host "Mod update failed (no internet?). Starting with the mods from last time." -ForegroundColor Yellow
}

# --- 4. open the launcher -------------------------------------------------------------------------------------
if ($env:MB_NO_LAUNCH) { Write-Host "MB_NO_LAUNCH set, not opening the launcher."; exit 0 }
Write-Step "Opening the Minecraft Launcher - '$ProfileName' is selected, just click Play"
$exes = @(
    "C:\XboxGames\Minecraft Launcher\Content\Minecraft.exe",
    "${env:ProgramFiles(x86)}\Minecraft Launcher\MinecraftLauncher.exe",
    "$env:ProgramFiles\Minecraft Launcher\MinecraftLauncher.exe"
)
$exe = $exes | Where-Object { Test-Path $_ } | Select-Object -First 1
if ($exe) { Start-Process $exe }
else {
    try { Start-Process "shell:AppsFolder\Microsoft.4297127D64EC6_8wekyb3d8bbwe!Minecraft" }
    catch { Write-Host "Couldn't find the launcher - open the Minecraft Launcher yourself and pick '$ProfileName'." -ForegroundColor Yellow }
}
Start-Sleep 3
