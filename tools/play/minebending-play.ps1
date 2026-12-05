# Minebending: update + play. Started by Minebending.bat, which always fetches the newest copy of this script first.
#
# Two modes (picked automatically, remembered in %APPDATA%\.minebending\mode.txt):
#  - CurseForge: you create a custom profile "Minebending VR" (Minecraft 26.2, Fabric) in the CurseForge app once.
#    Every run syncs the mods into that profile's folder and opens CurseForge -> click Play.
#  - Minecraft Launcher: adds a "Minebending VR" profile (Fabric 26.2, folder %APPDATA%\.minebending) to the official
#    launcher, syncs the mods there and opens the launcher -> click Play.
# Mods come from the packwiz pack on GitHub (packwiz-installer: downloads only what changed, removes what was dropped).
#
# Test/override env vars: MB_MODE (curseforge|launcher), MB_CF_INSTANCE (CurseForge profile folder), MB_TEST_NO_LAUNCHER,
# MB_MC_DIR (.minecraft folder), MB_GAME_DIR (launcher-mode game folder), MB_NO_LAUNCH=1 (no prompts, don't open apps)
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

$Interactive = -not $env:MB_NO_LAUNCH
$ToolDir   = Join-Path $env:APPDATA ".minebending-tools"   # updater Java, bootstrap jar, remembered settings
$McDir     = if ($env:MB_MC_DIR)   { $env:MB_MC_DIR }   else { Join-Path $env:APPDATA ".minecraft" }
$LauncherGameDir = if ($env:MB_GAME_DIR) { $env:MB_GAME_DIR } else { Join-Path $env:APPDATA ".minebending" }
$ModeFile  = Join-Path $ToolDir "mode.txt"
$CfFile    = Join-Path $ToolDir "curseforge-instance.txt"
$Utf8NoBom = New-Object System.Text.UTF8Encoding $false
New-Item -ItemType Directory -Force $ToolDir | Out-Null

function Write-Step($msg) { Write-Host ""; Write-Host "== $msg" -ForegroundColor Cyan }
function Write-Warn($msg) { Write-Host $msg -ForegroundColor Yellow }

Write-Host "Minebending updater 2026-12-05c"

# =============================================================================================================
# Mode selection
# =============================================================================================================
function Get-CurseForgeInstancesDir {
    # default location first, then the other places CurseForge (or its older Twitch/Overwolf versions) use
    $candidates = @(
        (Join-Path $env:USERPROFILE "curseforge\minecraft\Instances"),
        (Join-Path $env:USERPROFILE "Documents\curseforge\minecraft\Instances"),
        (Join-Path $env:USERPROFILE "Documents\Curse\Minecraft\Instances"),
        (Join-Path $env:USERPROFILE "Twitch\Minecraft\Instances")
    )
    foreach ($drive in (Get-PSDrive -PSProvider FileSystem -ErrorAction SilentlyContinue)) {
        $candidates += (Join-Path $drive.Root "curseforge\minecraft\Instances")
        $candidates += (Join-Path $drive.Root "CurseForge\Minecraft\Instances")
    }
    foreach ($d in $candidates) { if (Test-Path $d) { return $d } }
    return $null
}

function Get-CurseForgeExe {
    @("$env:LOCALAPPDATA\Programs\CurseForge Windows\CurseForge.exe",
      "$env:ProgramFiles\CurseForge Windows\CurseForge.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
}

function Test-CurseForgeInstalled {
    if (Get-CurseForgeExe) { return $true }
    if (Get-CurseForgeInstancesDir) { return $true }
    if (Get-Process -Name "CurseForge*" -ErrorAction SilentlyContinue) { return $true }
    $keys = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*",
            "HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*",
            "HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*"
    $hit = Get-ItemProperty $keys -ErrorAction SilentlyContinue | Where-Object { $_.DisplayName -like "*CurseForge*" }
    return [bool]$hit
}

function Get-LauncherExe {
    if ($env:MB_TEST_NO_LAUNCHER) { return $null }     # tests: pretend it isn't installed
    @("C:\XboxGames\Minecraft Launcher\Content\Minecraft.exe",
      "${env:ProgramFiles(x86)}\Minecraft Launcher\MinecraftLauncher.exe",
      "$env:ProgramFiles\Minecraft Launcher\MinecraftLauncher.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
}

function Find-CurseForgeInstance {
    if ($env:MB_CF_INSTANCE) { return $env:MB_CF_INSTANCE }
    if (Test-Path $CfFile) {
        $saved = (Get-Content $CfFile -Raw).Trim()
        if ($saved -and (Test-Path $saved)) { return $saved }
    }
    $dir = Get-CurseForgeInstancesDir
    if ($dir) {
        $hits = @(Get-ChildItem $dir -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -like "Minebending*" })
        # prefer a profile that is on the right Minecraft version
        $right = $hits | Where-Object { (Get-CurseForgeVersion $_.FullName) -eq $McVersion } | Select-Object -First 1
        if ($right) { return $right.FullName }
        if ($hits) { return $hits[0].FullName }
    }
    return $null
}

function Get-CurseForgeVersion($instanceDir) {
    $f = Join-Path $instanceDir "minecraftinstance.json"
    if (-not (Test-Path $f)) { return $null }
    try { return ([IO.File]::ReadAllText($f) | ConvertFrom-Json).gameVersion } catch { return $null }
}

function Request-CurseForgeInstance {
    # Asks the user to create the profile in CurseForge (or paste its folder). Returns the folder or $null.
    while ($true) {
        Write-Host ""
        Write-Warn "One-time setup in the CurseForge app:"
        Write-Host "  1. Minecraft > Create Custom Profile (top right)"
        Write-Host "  2. Name: $ProfileName   Game version: $McVersion   Modloader: Fabric (newest)   > Create"
        Write-Host "  3. Come back here and press Enter."
        Write-Host ""
        Write-Host "If your CurseForge profiles are in a different folder: paste the profile's folder path"
        Write-Host "(CurseForge > profile > ... > Open Folder, copy the path from the address bar) and press Enter."
        Write-Host "Type L and Enter to use the normal Minecraft Launcher instead."
        $answer = (Read-Host "Enter / path / L").Trim().Trim('"')
        if ($answer -ieq "L") { return $null }
        if ($answer) {
            if (Test-Path $answer) { return (Resolve-Path $answer).Path }
            Write-Warn "That folder doesn't exist: $answer"; continue
        }
        $found = Find-CurseForgeInstance
        if ($found) { return $found }
        Write-Warn "Couldn't find a CurseForge profile named '$ProfileName' yet."
    }
}

$mode = $env:MB_MODE
if (-not $mode -and (Test-Path $ModeFile)) { $mode = (Get-Content $ModeFile -Raw).Trim() }
# A remembered launcher mode makes no sense if there is no launcher: decide again
$launcherAvailable = [bool](Get-LauncherExe)
if (-not $env:MB_MODE -and $mode -eq "launcher" -and -not $launcherAvailable) { $mode = $null }
$cfInstance = $null
$userChoseLauncher = $false
if (-not $mode -or $mode -eq "curseforge") {
    $cfInstance = Find-CurseForgeInstance
    # no profile found: ask, unless the normal launcher is the obvious fallback (no CurseForge at all)
    if (-not $cfInstance -and ($mode -eq "curseforge" -or (Test-CurseForgeInstalled) -or -not $launcherAvailable)) {
        if ($Interactive) {
            $cfInstance = Request-CurseForgeInstance
            $userChoseLauncher = -not $cfInstance
        }
        else { throw "No CurseForge profile '$ProfileName' (Minecraft $McVersion, Fabric) found. Create it in CurseForge first (or set MB_CF_INSTANCE to its folder)." }
    }
    $mode = if ($cfInstance) { "curseforge" } else { "launcher" }
}
if (-not $env:MB_MODE) {
    # only remember launcher mode when it was a real choice (typed L, or CurseForge isn't installed at all)
    if ($mode -eq "curseforge" -or $userChoseLauncher -or ($launcherAvailable -and -not (Test-CurseForgeInstalled))) {
        [IO.File]::WriteAllText($ModeFile, $mode, $Utf8NoBom)
    }
    if ($cfInstance) { [IO.File]::WriteAllText($CfFile, $cfInstance, $Utf8NoBom) }
}

# =============================================================================================================
# Launcher mode: Fabric version + profile in the official Minecraft Launcher
# =============================================================================================================
function Install-LauncherProfile {
    if ($Interactive) {
        while (Get-Process -ErrorAction SilentlyContinue | Where-Object { $_.ProcessName -match '^(MinecraftLauncher|Minecraft)$' }) {
            Write-Warn "Please close the Minecraft Launcher (and Minecraft), then press Enter."
            [void](Read-Host)
        }
    }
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
            gameDir       = $LauncherGameDir
            javaArgs      = $JvmArgs
        }
        $data.profiles | Add-Member -NotePropertyName $ProfileKey -NotePropertyValue ([pscustomobject]$profile) -Force
        [IO.File]::WriteAllText($pf, ($data | ConvertTo-Json -Depth 100), $Utf8NoBom)
        Write-Host "Profile written to $(Split-Path $pf -Leaf)"
    }
}

if ($mode -eq "curseforge") {
    $GameDir = $cfInstance
    Write-Step "Using CurseForge profile: $GameDir"
    $cfVersion = Get-CurseForgeVersion $GameDir
    if ($cfVersion -and $cfVersion -ne $McVersion) {
        # don't put 26.2 mods into a profile of another version; forget it so the next run looks again
        Remove-Item $CfFile, $ModeFile -ErrorAction SilentlyContinue
        Write-Warn "This CurseForge profile is Minecraft $cfVersion, but Minebending needs $McVersion. Nothing was changed."
        Write-Warn "In CurseForge, create a custom profile '$ProfileName' with Minecraft $McVersion + Fabric, then run this again."
        exit 1
    }
} else {
    $GameDir = $LauncherGameDir
    New-Item -ItemType Directory -Force $GameDir | Out-Null
    Install-LauncherProfile
}

# =============================================================================================================
# Java for the mod updater (not for the game; the launcher/CurseForge bring their own)
# =============================================================================================================
Write-Step "Looking for Java (only used to download mods)"
$java = $null
$localJre = Join-Path $ToolDir "updater-jre\bin\java.exe"
if (Test-Path $localJre) { $java = $localJre }
if (-not $java) {
    $cmd = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($cmd) { $java = $cmd.Source }
}
if (-not $java) {
    # Java that the Minecraft Launcher / CurseForge downloaded for themselves
    $roots = @(
        (Join-Path $McDir "runtime"),
        (Join-Path $env:LOCALAPPDATA "Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime"),
        (Join-Path $env:USERPROFILE "curseforge\minecraft\Install\runtime")
    ) | Where-Object { Test-Path $_ }
    foreach ($r in $roots) {
        $found = Get-ChildItem $r -Recurse -Filter java.exe -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { $java = $found.FullName; break }
    }
}
if (-not $java) {
    Write-Host "No Java found, downloading a small private copy (once, ~50 MB)..."
    $zip = Join-Path $ToolDir "updater-jre.zip"
    $tmp = Join-Path $ToolDir "updater-jre-tmp"
    Invoke-WebRequest $JreUrl -OutFile $zip -UseBasicParsing
    if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
    Expand-Archive $zip -DestinationPath $tmp
    $inner = Get-ChildItem $tmp -Directory | Select-Object -First 1
    Move-Item $inner.FullName (Join-Path $ToolDir "updater-jre")
    Remove-Item $zip, $tmp -Recurse -Force
    $java = $localJre
}
Write-Host "Using $java"

# =============================================================================================================
# Sync mods
# =============================================================================================================
Write-Step "Updating Minebending and mods"
$bootstrap = Join-Path $ToolDir "packwiz-installer-bootstrap.jar"
if (-not (Test-Path $bootstrap)) { Invoke-WebRequest $BootstrapUrl -OutFile $bootstrap -UseBasicParsing }
Push-Location $GameDir
try {
    & $java -jar $bootstrap -s client --bootstrap-main-jar (Join-Path $ToolDir "packwiz-installer.jar") $PackUrl
    $updateOk = ($LASTEXITCODE -eq 0)
} finally { Pop-Location }
if (-not $updateOk) { Write-Warn "Mod update failed (no internet?). Starting with the mods from last time." }

# =============================================================================================================
# Force Minecraft's Java onto the high-performance GPU (Windows Graphics settings, per user, no admin needed).
# Minecraft's Java only exists after the first game start, so this also catches it on the next run.
# =============================================================================================================
$GpuKey = if ($env:MB_GPU_REG_KEY) { $env:MB_GPU_REG_KEY } else { "HKCU:\Software\Microsoft\DirectX\UserGpuPreferences" }
$runtimeRoots = @(
    (Join-Path $env:USERPROFILE "curseforge\minecraft\Install\runtime"),
    (Join-Path $McDir "runtime"),
    (Join-Path $env:LOCALAPPDATA "Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime")
) | Where-Object { Test-Path $_ }
$javaExes = foreach ($r in $runtimeRoots) {
    Get-ChildItem $r -Recurse -Include javaw.exe, java.exe -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName
}
if ($javaExes) {
    if (-not (Test-Path $GpuKey)) { New-Item -Path $GpuKey -Force | Out-Null }
    $set = 0
    foreach ($exe in $javaExes) {
        $current = (Get-ItemProperty -Path $GpuKey -Name $exe -ErrorAction SilentlyContinue).$exe
        if ($current -ne "GpuPreference=2;") {
            New-ItemProperty -Path $GpuKey -Name $exe -Value "GpuPreference=2;" -PropertyType String -Force | Out-Null
            $set++
        }
    }
    if ($set) { Write-Host "Set $set Minecraft Java file(s) to use the high-performance GPU." }
}

# =============================================================================================================
# Open the app
# =============================================================================================================
if (-not $Interactive) { Write-Host "MB_NO_LAUNCH set, not opening anything."; exit 0 }

if ($mode -eq "curseforge") {
    Write-Step "Opening CurseForge - pick '$(Split-Path $GameDir -Leaf)' and click Play"
    $exe = Get-CurseForgeExe
    if ($exe) { Start-Process $exe }
    else {
        try { Start-Process "curseforge://" }
        catch { Write-Warn "Couldn't open CurseForge automatically - open it yourself and play '$(Split-Path $GameDir -Leaf)'." }
    }
} else {
    Write-Step "Opening the Minecraft Launcher - '$ProfileName' is selected, just click Play"
    $exe = Get-LauncherExe
    if ($exe) { Start-Process $exe }
    else {
        try { Start-Process "shell:AppsFolder\Microsoft.4297127D64EC6_8wekyb3d8bbwe!Minecraft" }
        catch { Write-Warn "Couldn't find the launcher - open the Minecraft Launcher yourself and pick '$ProfileName'." }
    }
}
Start-Sleep 3
