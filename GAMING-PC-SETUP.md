# Gaming PC setup (one time)

Uses the normal **Minecraft Launcher** you already have, so there's no new launcher and no new login. After setup,
playing the newest Minebending is: double-click `Minebending.bat`, click **Play**.

## 1. Install the VR software

1. **Steam** and **SteamVR** (Steam > Library > search "SteamVR" > Install). Vivecraft needs SteamVR even with a Quest.
2. **NVIDIA driver**: update it (GeForce Experience / nvidia.com). The Quest streams video through the GPU's
   hardware encoder, newer drivers matter.
3. One of these to get the Quest to the PC:
   - **Virtual Desktop** (paid, Meta store, plus the free Streamer app on the PC). Usually the smoothest over Wi-Fi.
   - **Meta Quest Link / Air Link** (free, install the *Meta Quest Link* app on the PC). Works over Wi-Fi (Air Link)
     or a USB-C cable (Link).

## 2. Get Minebending.bat

Download it here and put it somewhere handy (e.g. the desktop):

```
https://github.com/Schnickenpick/minebending/releases/download/launcher/Minebending.bat
```

Windows may warn because it's a downloaded script: click **More info > Run anyway** (or *Run*) the first time.

## 3. Play

1. Connect the Quest (Virtual Desktop or Link/Air Link) so you see the SteamVR home in the headset.
2. Double-click **Minebending.bat**. It
   - adds a **Minebending VR** profile to the Minecraft Launcher (first time only; it uses its own folder
     `%APPDATA%\.minebending`, so your normal worlds, settings and mods are untouched),
   - downloads the newest Minebending, Vivecraft and performance mods (only what changed),
   - opens the Minecraft Launcher with **Minebending VR** selected.
   If the launcher is already open, it asks you to close it first (it can't add the profile while it's running).
3. Click **Play**. If the launcher warns about mods/a modded version, confirm. The very first start downloads
   Minecraft 26.2 and its Java, so it takes a bit longer.
4. The game appears in the headset. In the main menu, the **VR settings** button is where Vivecraft settings live.

## 4. Make Minecraft use the NVIDIA GPU (important, once)

1. Start the game once (step 3), then open **Task Manager**, find **OpenJDK Platform binary** (or *Java*),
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

Memory: the profile gives Minecraft 4 GB. If the PC has only 8 GB total, lower it to 3 GB: Minecraft Launcher >
Installations > Minebending VR > Edit > More options > JVM arguments, change `-Xms4G -Xmx4G` to `-Xms3G -Xmx3G`.
(Running `Minebending.bat` resets this to 4 GB, so tell the laptop side to change the default instead if needed.)

## Troubleshooting

- **Game only on the monitor, not in the headset**: SteamVR must already be running and see the headset before you
  click Play. Re-check step 4 (High performance GPU).
- **Mod update failed**: no internet, or GitHub is briefly unreachable. The game starts with the mods from last time.
- **Just pushed an update but it isn't there**: GitHub can take a few minutes to serve the new files. Run the .bat again.
- **Started from the launcher directly instead of the .bat**: works, you just get no updates that time.
- **Don't add mods to `%APPDATA%\.minebending\mods` by hand**: they won't be updated with the pack and can clash with
  mods it adds later. Add them to the pack on the laptop instead.
- **Remove everything**: delete `%APPDATA%\.minebending`, the *Minebending VR* installation in the launcher, and
  `%APPDATA%\.minecraft\versions\fabric-loader-0.20.1-26.2`.

## Alternative: Prism Launcher

If you ever use Prism (needs a Microsoft account sign-in there): Add Instance > Import > paste
`https://github.com/Schnickenpick/minebending/releases/download/instance/Minebending-VR.zip`. It auto-updates on
every launch the same way.
