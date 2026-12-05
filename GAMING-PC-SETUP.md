# Gaming PC setup (one time)

Works with the **CurseForge app** you already use (or the normal Minecraft Launcher), so no new launcher and no new
login. After setup, playing the newest Minebending is: double-click `Minebending.bat`, click **Play**.

## 1. Install the VR software

1. **Steam** and **SteamVR** (Steam > Library > search "SteamVR" > Install). Vivecraft needs SteamVR even with a Quest.
2. **NVIDIA driver**: update it (GeForce Experience / nvidia.com). The Quest streams video through the GPU's
   hardware encoder, newer drivers matter.
3. One of these to get the Quest to the PC:
   - **Virtual Desktop** (paid, Meta store, plus the free Streamer app on the PC). Usually the smoothest over Wi-Fi.
   - **Meta Quest Link / Air Link** (free, install the *Meta Quest Link* app on the PC). Works over Wi-Fi (Air Link)
     or a USB-C cable (Link).

## 2. Create the profile in CurseForge

CurseForge > **Minecraft** > **Create Custom Profile** (top right):

- Name: **Minebending VR**
- Game version: **26.2**
- Modloader: **Fabric** (newest version)

Click **Create**. Don't add mods to it yourself, the .bat fills it.

Memory: CurseForge > Settings (gear) > **Minecraft** > *Java Settings* > **Allocated Memory**: 4096 MB (3072 MB if the
PC only has 8 GB RAM).

## 3. Get Minebending.bat

Download it here and put it somewhere handy (e.g. the desktop):

```
https://github.com/Schnickenpick/minebending/releases/download/launcher/Minebending.bat
```

Windows may warn because it's a downloaded script: click **More info > Run anyway** (or *Run*) the first time.

## 4. Play

1. Connect the Quest (Virtual Desktop or Link/Air Link) so you see the SteamVR home in the headset.
2. Double-click **Minebending.bat**. It finds the *Minebending VR* profile, downloads the newest Minebending,
   Vivecraft and performance mods into it (only what changed), and opens CurseForge.
3. In CurseForge, click **Play** on *Minebending VR*. The game appears in the headset. In the main menu, the
   **VR settings** button is where Vivecraft settings live.

Your other CurseForge profiles and normal worlds are not touched. If the .bat can't find the profile (e.g. CurseForge
keeps profiles in a custom folder), it asks you to paste the profile's folder path once (CurseForge > profile > ...
> *Open Folder*) and remembers it.

**Without CurseForge:** if CurseForge isn't installed, or you type `L` when the .bat asks for the profile, it uses the
normal Minecraft Launcher instead: it adds a *Minebending VR* installation there (own folder `%APPDATA%\.minebending`) and opens the
launcher with it selected.

## 5. Make Minecraft use the NVIDIA GPU (important, once)

1. Start the game once (step 4), then open **Task Manager**, find **OpenJDK Platform binary** (or *Java*),
   right-click > **Open file location**. That `javaw.exe` is what Minecraft runs on.
2. Windows Settings > System > Display > **Graphics settings** > Browse > pick that `javaw.exe` > Options >
   **High performance** > Save.
3. Optional: *NVIDIA Control Panel* > Manage 3D settings > Program settings > add the same `javaw.exe` >
   **High-performance NVIDIA processor**.

## Settings for a GTX 1050 Ti

The 1050 Ti is below the usual PC-VR minimum, so start low and raise things that stay smooth:

| Where | Setting | Start with |
|---|---|---|
| Virtual Desktop (in headset) | Quality / codec | Low or Medium, H.264, 72 Hz |
| Meta Quest Link app | Refresh rate / resolution | 72 Hz, lowest resolution slider |
| SteamVR > Settings > Video | Render resolution | Custom, 50-70% |
| Minecraft Video Settings | Render distance | 6-8 chunks |
| Minecraft Video Settings | Simulation distance | 5-6 |
| Vivecraft VR settings | Render scale / resolution | lower if it stutters |
| Shaders (Iris) | | off at first; if you try, use a light pack |

Quest 3: it has a higher-resolution screen, so keep the SteamVR render resolution low; you won't need to match the
native resolution to have a good time.

## Troubleshooting

- **Game only on the monitor, not in the headset**: SteamVR must already be running and see the headset before you
  click Play. Re-check step 5 (High performance GPU).
- **Mod update failed**: no internet, or GitHub is briefly unreachable. The game starts with the mods from last time.
- **Just pushed an update but it isn't there**: GitHub can take a few minutes to serve the new files. Run the .bat again.
- **Started from CurseForge directly instead of the .bat**: works, you just get no updates that time.
- **CurseForge says files are "unknown"/manually added**: normal, the mods come from the pack, not from CurseForge.
- **Don't add mods to the Minebending VR profile by hand**: they won't be updated with the pack and can clash with
  mods it adds later. Add them to the pack on the laptop instead.
- **Switch between CurseForge and launcher mode**: delete `%APPDATA%\.minebending-tools\mode.txt`, run the .bat again.
- **Remove everything**: delete the *Minebending VR* profile in CurseForge and the folder `%APPDATA%\.minebending-tools`
  (launcher mode: also `%APPDATA%\.minebending`, the *Minebending VR* installation in the launcher and
  `%APPDATA%\.minecraft\versions\fabric-loader-0.20.1-26.2`).

## Alternative: Prism Launcher

If you ever use Prism (needs a Microsoft account sign-in there): Add Instance > Import > paste
`https://github.com/Schnickenpick/minebending/releases/download/instance/Minebending-VR.zip`. It auto-updates on
every launch the same way.
