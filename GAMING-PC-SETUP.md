# Gaming PC setup (one time)

After this, playing the newest Minebending is: put on headset, start Minecraft from Prism. Updates download
automatically before the game starts.

## 1. Install the software

1. **Prism Launcher** (latest version, older ones don't know Minecraft 26.x): https://prismlauncher.org
   Log in with your Microsoft account. In *Settings > Java*, keep **"Automatically download Java"** and
   **"Automatically switch Java"** on (Minecraft 26.2 needs Java 25, Prism fetches it).
2. **Steam** and **SteamVR** (Steam > Library > search "SteamVR" > Install). Vivecraft needs SteamVR even with a Quest.
3. **NVIDIA driver**: update it (GeForce Experience / nvidia.com). The Quest streams video through the GPU's
   hardware encoder, newer drivers matter.
4. One of these to get the Quest to the PC:
   - **Virtual Desktop** (paid, Meta store, plus the free Streamer app on the PC). Usually the smoothest over Wi-Fi.
   - **Meta Quest Link / Air Link** (free, install the *Meta Quest Link* app on the PC). Works over Wi-Fi (Air Link)
     or a USB-C cable (Link).

## 2. Import the instance

Prism > **Add Instance** > **Import** > paste this link > OK:

```
https://github.com/Schnickenpick/minebending/releases/download/instance/Minebending-VR.zip
```

The first launch shows a small packwiz window that downloads Vivecraft, Minebending and the performance mods.
Every later launch only downloads what changed.

## 3. Make Minecraft use the NVIDIA GPU (important)

Windows Settings > System > Display > **Graphics settings** > Browse > add Prism's Java (`javaw.exe`, path shown in
Prism > Settings > Java, usually under `%APPDATA%\PrismLauncher\java\...`) > Options > **High performance** > Save.

Also in the *NVIDIA Control Panel* > Manage 3D settings > Program settings, set that `javaw.exe` to
**High-performance NVIDIA processor** if the option exists.

## 4. Play

1. Connect the Quest (Virtual Desktop or Link/Air Link) so you see the SteamVR home in the headset.
2. Start **Minebending VR** in Prism (on the desktop or through Virtual Desktop's desktop view).
3. The game appears in the headset. In the main menu, the **VR settings** button is where Vivecraft settings live.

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

Memory: the instance is set to 4 GB. If the PC has 16 GB or more you can leave it; with 8 GB total, lower it to
3 GB (Prism > right-click instance > Edit > Settings > Java).

## Troubleshooting

- **Game only on the monitor, not in the headset**: SteamVR must already be running and see the headset before you
  start Minecraft. Re-check step 3 (High performance GPU).
- **packwiz window shows an error**: no internet, or GitHub is briefly unreachable. Click continue/cancel to start
  with the last downloaded version.
- **Just pushed an update but it isn't there**: GitHub can take a few minutes to serve the new files. Restart the game.
- **Don't add mods to this instance by hand**: they won't be updated with the pack and can clash with mods it adds
  later. Add them to the pack on the laptop instead.
