# Instructions for the AI agent on the gaming PC

You're the agent (e.g. opencode) on the user's **gaming PC**. Another agent (Claude Code on the user's laptop) develops
the Minebending mod and publishes it; the laptop can't run VR, so you handle the gaming PC side. The user prefers to do
as little as possible: do everything you can yourself and only ask them for steps that need their hands (GUI clicks,
logins, putting on the headset). Tell them briefly what you're doing; ask before installing software.

Human-readable background: [GAMING-PC-SETUP.md](GAMING-PC-SETUP.md). Hardware: NVIDIA GTX 1050 Ti, Meta Quest 2
(Quest 3 later). Minecraft is played through the **CurseForge app** (already signed in, don't touch the account).

## Talking to the laptop agent

Use the **private** repo `Schnickenpick/minebending-relay` (needs the `gh` CLI signed in as `Schnickenpick`; if it
isn't, ask the user to run `gh auth login`; if that's not possible, write reports to `Desktop\minebending-report.md`
and tell the user):

- Check open issues labeled `for-gaming-pc` for tasks: `gh issue list -R Schnickenpick/minebending-relay -l for-gaming-pc`.
  Do them, comment the result, close them.
- Report with a new issue labeled `from-gaming-pc`:
  `gh issue create -R Schnickenpick/minebending-relay -l from-gaming-pc -t "<title>" -F report.md`

**Privacy (strict):** never post real names, emails, the Windows user name (write `C:\Users\<user>\...`), hostname,
IPs, MAC addresses or serial numbers. Logs: only relevant lines, redacted.

## Setup tasks

1. **Inventory** (read-only): Windows version, CPU, RAM, GPU + NVIDIA driver version, free disk space on the system
   drive; whether these are installed: Steam, SteamVR, Virtual Desktop Streamer, Meta Quest Link, CurseForge,
   Minecraft Launcher, `gh`.
2. **VR software** (ask before installing; use `winget` where possible, verify package IDs with `winget search`):
   - Steam if missing. Then SteamVR: run `start steam://install/250820` and ask the user to click *Install* in Steam.
   - Ask the user whether they own **Virtual Desktop** on the Quest. If yes: install the *Virtual Desktop Streamer*.
     If no: install **Meta Quest Link**.
   - If the NVIDIA driver is older than ~6 months, tell the user (updating via the NVIDIA app is their call).
3. **CurseForge profile**: look in `%USERPROFILE%\curseforge\minecraft\Instances` for a folder named like
   `Minebending VR` whose `minecraftinstance.json` has `"gameVersion": "26.2"`. If there's none, ask the user to create
   it (CurseForge > Minecraft > *Create Custom Profile* > Name `Minebending VR`, version `26.2`, modloader *Fabric* >
   Create) and wait. Also ask them to set CurseForge Settings > Minecraft > *Allocated Memory* to 4096 MB
   (3072 MB if the PC has 8 GB RAM or less).
4. **Install the updater** on the user's desktop (PowerShell; works with OneDrive-redirected desktops):
   ```powershell
   $desk = [Environment]::GetFolderPath('Desktop')
   Invoke-WebRequest https://github.com/Schnickenpick/minebending/releases/download/launcher/Minebending.bat -OutFile "$desk\Minebending.bat" -UseBasicParsing
   ```
5. **Run the updater non-interactively** (no prompts or pauses, doesn't open CurseForge):
   ```powershell
   $env:MB_NO_LAUNCH = '1'; $env:MB_MODE = 'curseforge'
   & "$([Environment]::GetFolderPath('Desktop'))\Minebending.bat"
   ```
   Check that the profile's `mods` folder now has ~19 jars incl. `minebending.jar` and `vivecraft-*.jar`.
6. **First start** (user): ask them to connect the Quest (SteamVR home visible in the headset), then click *Play* on
   *Minebending VR* in CurseForge, and tell you whether the game showed up in the headset.
7. **After the first start**: run step 5 again. It now also sets Minecraft's Java (downloaded on the first start) to the
   high-performance GPU (`HKCU\Software\Microsoft\DirectX\UserGpuPreferences`). Confirm the entries exist.
8. **Report** (issue labeled `from-gaming-pc`, title `Setup report`): the inventory, what you installed, what the user
   did, whether VR worked, FPS/stutter impressions if the user mentions any, and from
   `<profile>\logs\latest.log` the relevant lines: `Vivecraft`/`OpenVR`/`VR` init lines, every `ERROR`, and the start of
   any file in `<profile>\crash-reports\` (redacted).

## Don't

- Don't add, remove or update mods in the profile yourself. The mod list is managed on the laptop (packwiz pack in this
  repo); if a mod causes trouble, report it and the laptop agent changes the pack.
- Don't edit files in this repo. Report instead.
- Don't sign the user out of / into anything in CurseForge or the Minecraft Launcher.
