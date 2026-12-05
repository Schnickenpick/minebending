# Builds dist/Minebending-VR.zip: a Prism Launcher instance that auto-updates from the pack on GitHub.
# Import it once on the gaming PC (Prism > Add Instance > Import > select zip or paste its URL).
param([Parameter(Mandatory)][string]$PackUrl, [string]$Out)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
if (-not $Out) { $Out = Join-Path $root "dist\Minebending-VR.zip" }
$tmp = Join-Path ([IO.Path]::GetTempPath()) ("mb-instance-" + [guid]::NewGuid())
Copy-Item (Join-Path $PSScriptRoot "prism-instance") $tmp -Recurse
$cfg = Join-Path $tmp "instance.cfg"
(Get-Content $cfg -Raw).Replace("__PACK_URL__", $PackUrl) | Set-Content $cfg -NoNewline -Encoding ascii
New-Item -ItemType Directory -Force (Split-Path $Out) | Out-Null
if (Test-Path $Out) { Remove-Item $Out }
Compress-Archive -Path (Join-Path $tmp "*") -DestinationPath $Out
Remove-Item $tmp -Recurse -Force
Write-Host "Wrote $Out"
