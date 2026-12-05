# Refreshes the packwiz index in pack/ and (unless -NoPush) commits + pushes it.
# Called by `gradlew publishPack` / `gradlew refreshPack` after the jar was copied to pack/mods/minebending.jar.
param(
    [string]$Version = "dev",
    [switch]$NoPush
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$packwiz = (Get-Command packwiz -ErrorAction SilentlyContinue).Source
if (-not $packwiz) { $packwiz = Join-Path $env:USERPROFILE "go\bin\packwiz.exe" }
if (-not (Test-Path $packwiz)) { throw "packwiz not found. Install it with: go install github.com/packwiz/packwiz@latest" }

Push-Location (Join-Path $root "pack")
try {
    & $packwiz refresh
    if ($LASTEXITCODE -ne 0) { throw "packwiz refresh failed" }
} finally { Pop-Location }

if ($NoPush) { Write-Host "Pack refreshed (not pushed)."; exit 0 }

Push-Location $root
try {
    git add -A
    git diff --cached --quiet
    if ($LASTEXITCODE -eq 0) { Write-Host "Nothing changed, nothing to push."; exit 0 }
    $stamp = Get-Date -Format "yyyy-MM-dd HH:mm"
    git commit -m "Publish Minebending $Version ($stamp)"
    if ($LASTEXITCODE -ne 0) { throw "git commit failed" }
    git push
    if ($LASTEXITCODE -ne 0) { throw "git push failed" }
    Write-Host "Published. The main PC gets it on the next game launch (GitHub may take up to ~5 min to serve it)."
} finally { Pop-Location }
