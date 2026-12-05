# Minebending

Bending in Minecraft, built for VR with [Vivecraft](https://www.vivecraft.org/).

| | Version |
|---|---|
| Minecraft | 26.2 (newest Vivecraft version below 26.3, which is avoided on purpose) |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.161.1+26.2 |
| Vivecraft | 26.2-1.3.15 |
| Java | 25 |

## How to bend (v0.6: earth, fire + lightning, air, water)

When you first join a world, a screen asks you to pick an element (reopen it any time with **K**). Or use
`/bending choose earth` (`/bending info`, `/bending clear`; ops can set it for others:
`/bending choose earth <players>`). All four elements have moves.

**HUD**: while you bend, a small panel left of the hotbar shows moves that are cooling down (icon, seconds left,
recharge strip in your element's colour; per-hand moves show each hand as one half) and your element's meters:
flamethrower heat, jet fuel and lightning charge, shield stamina, air jumps left, held water orbs or earth blocks.
It only appears while something is cooling down or in use and fades out afterwards. Move it (left/right of the
hotbar, top left, hidden) with the *HUD* button on the element screen (**K**), or in
`config/minebending-hud.properties`. In VR it sits on Vivecraft's HUD panel (which can be put on the wrist in
Vivecraft's settings). `/bending info` lists your moves with their gestures and default keys.

### Earth

**VR** (Vivecraft): bending uses the **grip** button of an **empty hand** (holding an item = normal Minecraft; the
grip then scrolls the hotbar as usual).

| Move | How |
|---|---|
| Lift | Point your hand at an earth block, hold grip, pull up calmly. The block flies to your hand and floats there. |
| Throw | While holding a block: punch, or swing and let go of grip. Faster swing = harder throw. |
| Drop | While holding a block: let go of grip without swinging. |
| Pillar | Hold grip, point at the ground, flick your hand up sharply. A 3-block pillar shoots up and launches whatever stands on it. |
| Wall | Hold both grips, sweep both hands up together. A 3x2 wall rises in front of you. |

Each hand can hold its own block. Controllers vibrate on lift, throw and impact.

**Keyboard/mouse** (aim with the crosshair, rebindable under Controls > Minebending): **R** lift / throw,
**X** drop, **V** pillar, **G** wall.

### Fire

`/bending choose fire`. Grip of an empty hand again; little flames flicker in your hand while you hold grip.

| Move | VR | Keyboard |
|---|---|---|
| Fire blast | Hold grip and punch. Alternate fists for a barrage (each fist once per second). | R |
| Flamethrower | Hold grip, stretch your arm out and hold it steady; aim by moving your hand. Up to 4 s, then it overheats briefly. Pull your arm in or let go to stop. | hold X |
| Fire jets | Hold both grips and point both hands at the ground. Tilt your hands to steer. 3 s of fuel, refills when you land; no fall damage while jetting. | hold V (steer with the mouse) |
| Fire nova | Hold both grips and slam both hands down. A ring of fire blasts everything around you away. | G |

Fire burns and knocks back mobs and players but **never sets blocks on fire** (no burned-down houses). Underwater it
just hisses into steam. All effects are particles generated on each player's own PC; turn *Particles* down in video
settings if VR frame rate suffers.

#### Lightning (firebenders, the hard move)

No unlocking, just skill: lightning is a precise sequence, like in the show.

1. **Gather**: hold both grips with your hands together in front of your stomach, then move them apart in slow,
   flowing circles. Real little lightning arcs crackle at your fingertips and jump between your hands, more and longer
   the further the charge gets (everyone around you sees them too). Moving jerkily or stopping breaks the flow
   (harmless fizzle).
2. **Charged**: after about 1.5 s of clean circling (each hand at least one full circle) fierce arcs wrap your
   striking hand. In a **thunderstorm** it charges twice as fast: you draw on the storm.
3. **Pull back** your shooting hand beside your head; keep the other hand forward as the guide.
4. **Strike**: jab the shooting hand forward fast, like poking the air. The bolt follows your fingers (40 blocks),
   hits hard, jumps to up to 3 nearby creatures and spreads through water.

Hold a full charge for more than 3 s, or fumble the pull-back/strike, and it **overloads**: the lightning goes
through *you*. Striking while standing in water shocks you too. 5 s cooldown after a strike.

Keyboard: hold **B** and swirl the mouse in circles to charge, then aim and let go (within 3 s).

**Masters' moves.** Still no unlocking, just more skill. A full charge can be spent in other ways than the strike:

| Move | VR | Keyboard |
|---|---|---|
| Call down lightning | **Thunderstorm only.** With a full charge (before or after pulling back), raise one hand straight up above your head and hold it there a moment (you feel a buzz), then slam it down fast, pointing at the spot. A huge bolt comes out of the sky there: heavy damage within 3.5 blocks, spreads through water. Not in a storm, or bringing the hand down slowly: the charge fizzles or overloads. 8 s cooldown. | charge with B, then **sneak while letting go** (aims at the crosshair; outside a storm it's a normal strike) |
| Lightning burst | With a full charge, slam **both** hands down together. A controlled discharge: arcs leap to every creature within 5 blocks that you can see (up to 10), weaker than a strike, never you. | charge with B, then press **G** while still holding B |
| Redirect lightning | Iroh's technique, no charge needed. Hold both grips, stretch your **catching hand** out in front at chest height towards the bender about to strike, the **other hand down by your hip**, and hold still. If their bolt hits you while you hold the stance and the catching hand faces it, it flows in through that hand and out of the other one, wherever it points, and you take no damage. The stance only holds the channel open for 3 s and needs a moment before you can take it again: time it to the strike. Turned away or too late = full damage. | **sneak + hold B** (catch facing the attacker; the bolt goes back out where you look) |

The redirection stance needs both grips (the flamethrower uses one) and a hand that isn't pointing at the ground
(that's the jets), so the poses don't get mixed up; it doesn't start while a flamethrower or jets are running.

### Air

`/bending choose air`. Grip of an empty hand again; wisps of air swirl around your hand while you hold grip.

| Move | VR | Keyboard |
|---|---|---|
| Air blast | Hold grip and shove your hand forward (the way you're looking). A gust knocks mobs and players back, blows out fire and sends arrows and fire blasts flying the way you pushed. Each hand ~2 per second. | R |
| Air shield | Hold both grips and spread your arms wide, hold still for a moment. A sphere of wind pushes everything away and bounces projectiles back. Up to 5 s, then you need a short breather. Let go or bring your hands together to stop. | hold X |
| Air jump | Hold both grips and push both hands down fast. Launches you up and the way you look; works once more in mid-air. No fall damage until you land. | V (jumps where you look) |
| Tornado | Hold both grips and stir: move both hands in horizontal circles, like stirring a big whirlwind. After about a second a tornado spawns in front of you. It lives as long as you keep circling and **follows where you look** (look down at a spot to bring it there), lifting and spinning mobs. Stop circling or let go and it flings them out and dies down. Uses the same air stamina as the shield (up to 10 s). | hold G, steer with your view |

Air pushes and lifts but does no direct damage (falls still hurt) and **never moves or breaks blocks**.

Earth blocks: dirt, grass, stone types, sand, gravel, clay, mud, terracotta, sandstone, netherrack, basalt, end
stone and similar (`data/minebending/tags/block/earthbendable.json`). Never chests or other block entities, never
unbreakable blocks, never in spawn protection or where you can't build. Thrown blocks land as blocks again (or drop
as an item if there's no room), so nothing is lost or duplicated.

### Aang's glider

The **Glider Staff** (`minebending:glider`) glides like an elytra, held in either hand, for everyone. Craft it from
orange wool, a phantom membrane, red wool and sticks (repair it with phantom membranes), or find one in an air temple.

```
O P O      O = orange wool, P = phantom membrane
R | R      R = red wool, | = stick
  |
```

| | VR | Keyboard |
|---|---|---|
| Open | Holding the glider, jump or fall and spread both arms wide like wings. (The jump button in mid-air works too.) | jump in mid-air (like an elytra), or use (right click) while falling |
| Steer | Look where you want to go: look down to dive and pick up speed, up to climb. | mouse |
| Close | Bring your arms in (hands together). | use (right click) again, or land |
| Gust boost (airbenders) | Push both hands back fast, like a swimming stroke: a gust behind you shoots you forward. About once a second. | V |

Airbenders are at home in the sky: they sink more slowly, can boost, and their glider never wears out. Everyone
else sinks a little faster, slows down a little sooner and wears the glider out like an elytra (one point per second
of gliding, 400 in total).

### Water

`/bending choose water`. Grip of an empty hand again; water drips from your hand while you hold grip.

| Move | VR | Keyboard |
|---|---|---|
| Draw / throw | Hold grip with **one** hand, point at water (also ice, snow, a water cauldron; or anywhere while standing in water or in the rain) and pull up calmly. An orb of water flies to your hand. Punch or swing-and-release to throw it; let go calmly to drop it. Each hand can hold an orb. | R draws, R again throws (at the crosshair) |
| Water shield | Hold both grips and hold your hands together (e.g. in front of your chest). Swirling water stops fire blasts and arrows, keeps you from burning and pushes mobs back. Standing in water or rain it slowly heals you. Up to 5 s, then a short rest. Move your hands apart or let go to stop. | hold X |
| Freeze | Hold both grips and slam both hands down. The water around you freezes over (walk on it!), mobs nearby are frozen and caged in ice for a moment. | V |
| Wave | Hold both grips and push both hands forward together. A wave rolls out in an arc and washes everything away. Much stronger and longer near water; standing in water it carries you along (surf!). | G |

Thrown water knocks back, puts out burning mobs and players, hurts blazes and endermen badly and douses fire blasts
in mid-air. **No permanent world changes**: drawing never removes water, orbs never place water, and all ice is
temporary (10 s on water, 4 s for the cages). Breaking the ice early just restores the original block (no drops),
and everything still frozen is reverted when the server stops.

### Air temples

Floating air temples drift high in the sky (island at about y=208) above mountain biomes (peaks, slopes, meadows,
groves, windswept hills). They are rare: look up while you explore the mountains, or use
`/locate structure minebending:air_temple`. Each temple has a central hall and towers on top, towers hanging upside
down beneath the rock (take the spiral stair in the hall down), and bridges out to smaller islets. Chests hold food,
arrows, gold, emeralds and sometimes a glider. Only new chunks get temples. The templates are generated by
`python tools/structures/gen_air_temple.py` (run it from the repository root).

## How builds reach the gaming PC

Development happens on the laptop. The gaming PC never needs Gradle, Git or Claude Code:

```
laptop: gradlew publishPack  ->  GitHub (pack/ folder)  ->  gaming PC: Minebending.bat syncs the mods, opens the launcher
```

`pack/` is a [packwiz](https://packwiz.infra.link/) modpack containing Vivecraft, the performance mods and
`mods/minebending.jar`. On the gaming PC, `Minebending.bat` (release `launcher`) fetches the newest
`tools/play/minebending-play.ps1`, which syncs the mods into the CurseForge custom profile *Minebending VR* (if
CurseForge is installed) and opens CurseForge, or otherwise adds a *Minebending VR* profile to the official Minecraft Launcher
(Fabric 26.2, game folder `%APPDATA%\.minebending`), syncs the mods with packwiz-installer and opens the launcher.
No Prism and no extra login needed. A Prism instance with the same auto-update (release `instance`) exists as an
alternative.

Changing the updater: edit `tools/play/minebending-play.ps1` and push; the .bat downloads the newest copy on every
run. Only re-upload the .bat itself if it changes (`gh release upload launcher tools/play/Minebending.bat --clobber`).
Test locally without touching the real launcher: set `MB_MC_DIR`, `MB_GAME_DIR` to temp folders and `MB_NO_LAUNCH=1`.

## Development (laptop)

```
gradlew runClient          # dev client, with Vivecraft in non-VR mode
gradlew runClient -PnoVivecraft
gradlew build              # compile + unit tests (gesture recognizer)
gradlew runGameTest        # game tests on a headless server (lift, throw, pillar, wall...), ~1 GB RAM
gradlew refreshPack        # copy jar into pack/ and refresh the index, no push
gradlew publishPack        # build, update pack, commit + push -> gaming PC updates on next launch
```

Gradle runs on JDK 25 automatically (`gradle/gradle-daemon-jvm.properties`), even though the default `java` is 21.

Manage the mod list with packwiz inside `pack/` (`%USERPROFILE%\go\bin\packwiz.exe`):

```
cd pack
packwiz modrinth add <slug>     # add a mod
packwiz remove <slug>           # remove a mod
packwiz update --all            # update all mods
```

then `gradlew publishPack`.

### Mods in the pack

Vivecraft, Fabric API, Mod Menu, and for performance: Sodium, Iris (shaders), Lithium, FerriteCore, ImmediatelyFast,
Entity Culling, More Culling, BadOptimizations, Krypton, C2ME, ScalableLux, Sodium Extra, Reese's Sodium Options
(+ Cloth Config, Placeholder API as dependencies).

Deliberately **not** included: Dynamic FPS (throttles the game when the desktop window is unfocused, which in VR it
usually is). Not available for 26.2: ModernFix, Noisium.

**Pinned versions** (`packwiz pin`, so `packwiz update --all` skips them): Sodium 0.9.2, Iris 1.11.4, Sodium Extra
0.9.5, Reese's Sodium Options 2.2.6, More Culling 1.8.2. The newer Sodium 0.9.4 beta declares itself incompatible
with Iris 1.11.4, and More Culling 1.8.3+ requires that Sodium beta. Unpin (`packwiz unpin <slug>`) once Iris
supports the newer Sodium. C2ME and ScalableLux are alpha builds; if something crashes, `packwiz remove` the suspect
and publish.

The whole pack was tested together in the dev client (Fabric loads all mods, the title screen is reached, no errors).
To repeat that test after changing the pack, sync the pack's mods into `run/mods` (everything except Fabric API,
Vivecraft and Minebending, which Gradle already provides) and run `gradlew runClient`.

## Gaming PC setup (once)

See [GAMING-PC-SETUP.md](GAMING-PC-SETUP.md). An AI agent on the gaming PC (opencode) can do it from
[AGENT-SETUP.md](AGENT-SETUP.md); it reports back through issues in the private repo `Schnickenpick/minebending-relay`.
