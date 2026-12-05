# Minebending

Bending in Minecraft, built for VR with [Vivecraft](https://www.vivecraft.org/).

| | Version |
|---|---|
| Minecraft | 26.2 (newest Vivecraft version below 26.3, which is avoided on purpose) |
| Fabric Loader | 0.20.1 |
| Fabric API | 0.161.1+26.2 |
| Vivecraft | 26.2-1.3.15 |
| Java | 25 |

## How builds reach the gaming PC

Development happens on the laptop. The gaming PC never needs Gradle, Git or Claude Code:

```
laptop: gradlew publishPack  ->  GitHub (pack/ folder)  ->  gaming PC: Prism downloads updates on every game launch
```

`pack/` is a [packwiz](https://packwiz.infra.link/) modpack containing Vivecraft, the performance mods and
`mods/minebending.jar`. The Prism instance on the gaming PC runs `packwiz-installer-bootstrap.jar` as a pre-launch
command, which syncs the instance to whatever is on GitHub (new, updated and removed mods).

## Development (laptop)

```
gradlew runClient          # dev client, with Vivecraft in non-VR mode
gradlew runClient -PnoVivecraft
gradlew build              # just compile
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

See [GAMING-PC-SETUP.md](GAMING-PC-SETUP.md).
