# TV Horror (Forge 1.20.1)

An old CRT television that plays any video through WaterMedia. If you leave it on too long (2 minutes by default), the screen switches to the summon video: the creature presses against the glass until it cracks. Then it smashes out of the TV and hunts you.

## What happens
1. **Place the TV**: it's called **Old Television**, in the **TV Horror** creative tab (or `/give @s tvhorror:tv`). It's a big old CRT, about 1.75 blocks wide.
2. **Right-click** it to switch it on. With no video set it shows static.
3. **Crouch + right-click it with an empty hand** to paste any video link (YouTube, a direct .mp4 link or a file path). `/tvhorror play <url>` does the same.
4. While it plays, a timer counts. Before it runs out you can still switch the TV off. That's the only way to survive.
5. When the timer hits the delay (**120 s by default**, change it with `/tvhorror delay <seconds>`), the TV switches to the **summon video** (26 s). From then on **it won't turn off and can't be broken**: not by hand, not in creative, not with explosions or pistons.
6. When the video ends, the creature's hands punch through the glass. It **crawls slowly out of the screen**, upper body hanging over the edge of the TV, and lifts its head to look at you. When it's half-way out, it **leaps at the nearest player**.
7. If the leap catches you, you get a **jumpscare**: its face fills your screen, it screams, and your camera locks onto it. It pulls you into a slow **embrace**, lifts you to its face and **eats you**.
8. If it misses, it lands and **stalks** you: slow, hunched, blades dragging, head twitching. Any time it reaches you, it eats you.
9. While it's in the world, every player within 64 blocks has **Slowness III**. While it's crawling out or hunting you, a **black fog** closes in and your screen gets a **VHS filter** (scanlines, snow, tracking bands, "PLAY"). These effects are client-side only.

## Since day 6...
From the 6th Minecraft day on (change it with `/tvhorror eventday <day>`, or switch it off with `/tvhorror events false`):
- **TV ambush.** Every now and then a TV flickers on **behind you**. Your camera is forced to turn slowly round to face it, then a long arm smashes through the screen and grabs you. **Mash SPACE** to break free before it drags you in. If you fail, you're pulled through the glass and killed. If you win, the TV is simply gone.
- **The mirror.** Place an **Old Mirror** (TV Horror tab). It really reflects: the room, you, other players and mobs. While you look into one, the creature may appear **standing right behind you, in the reflection only**. Turn round and nothing's there. **Look back into the mirror** and it reaches out through the glass. Same struggle: mash SPACE or be dragged in. The mirror stays cracked afterwards.

## The creature
- **It can't be hurt.** Only `/kill`, the void or `/tvhorror banish` remove it.
- It moves a little faster than a slowed player can sprint.
- After it kills someone, it **walks back to its TV and crawls back in** through the screen. Then the TV **repairs itself** and goes dark, as if nothing happened.
- While it's in the world the **sky turns grey**.

## Commands
Anyone can use these, so they work in single-player worlds without cheats. Type `/tvhorror` for the list. They act on the TV you're looking at, or the nearest TV within 16 blocks.

| Command | Does |
|---|---|
| `/tvhorror delay` | Show the current delay |
| `/tvhorror delay <seconds>` | Set how long a TV plays before the summon video starts (0–86400). Saved per world. |
| `/tvhorror play <url>` | Play any video on the TV |
| `/tvhorror trigger` | Skip the wait and start the summon video now |
| `/tvhorror off` | Switch it off (only before the summon video starts) |
| `/tvhorror repair` | Fix a smashed TV |
| `/tvhorror status` | Show what the TV is doing and for how long |
| `/tvhorror ambush [player]` | A TV appears behind them and an arm comes through |
| `/tvhorror mirror [player]` | It appears behind them in the nearest mirror |
| `/tvhorror retreat` | Every creature nearby goes back into its TV |
| `/tvhorror banish` | Remove every creature nearby instantly |
| `/tvhorror events [true/false]` | Show or toggle the random day-6+ events |
| `/tvhorror eventday <day>` | The day the random events start (default 6) |

There's also a **Screen Dweller Spawn Egg** for testing the creature on its own.

## Requirements
- Minecraft **1.20.1**, Forge **47.x**
- **GeckoLib 4.4.9** for Forge 1.20.1 (both client and server)
- For video: **WATERMeDIA** and **WATERMeDIA: Binaries** on the client (3.0 recommended; 2.1 also works). They're **optional**: without them the mod still loads, and TVs show static instead of video.

## Getting the .jar
**Easiest, no install needed:** let GitHub build it.
1. Create a new repository on github.com and upload everything in this folder, including the hidden `.github` folder.
2. Open the repo's **Actions** tab. The **Build mod jar** run starts by itself and takes about 5 minutes.
3. Open the finished run and download **tvhorror-jar** under *Artifacts*, then unzip it. Or switch to the **builds** branch on the repo page and download `tvhorror-0.1.0.jar` directly.
4. Put it in your `.minecraft/mods` folder with GeckoLib 4.4.9 (Forge 1.20.1). For video, add WATERMeDIA and WATERMeDIA: Binaries too.

**Don't** put `tvhorror_mod.zip`, or a renamed copy of it, in your mods folder. It's source code, and Minecraft ignores it.

If the build fails, the run's log shows exactly which line broke. Send it to me and I'll fix it.

## Building on your own computer
This folder holds the mod's `src/` plus `build.gradle`, `settings.gradle` and `gradle.properties`.
1. Download the **Forge 1.20.1 MDK** and copy its `gradlew`, `gradlew.bat` and `gradle/` folder into this folder.
2. Run `./gradlew build` (or `gradlew.bat build` on Windows). The mod jar ends up in `build/libs/`.
3. For video in `./gradlew runClient`, put the **WATERMeDIA** and **WATERMeDIA: Binaries** jars in `run/mods/`.

## How the video works
WaterMedia isn't needed to build the mod. `client/TvVideoManager.java` finds it while the game is running and works with WaterMedia 3.x and 2.1.x. If WaterMedia is missing, or one of its methods has been renamed, the TV logs a message and shows static. It won't crash, and the blocks, commands, timer and creature all keep working.

When the mod loads, `logs/latest.log` contains the line `TV Horror loaded. Don't leave the TV on.`. If that line isn't there, the mod jar isn't in your `mods` folder or didn't load.

If videos show **upside down**, swap the `uv(…, 0)` and `uv(…, 1)` values in `client/TvRenderer.java`.

## The summon video
It's bundled at `assets/tvhorror/videos/summon.mp4`. On first use it's copied to `<game folder>/tvhorror/summon.mp4`, because the decoder can't read from inside a jar. To use a different video, replace that file, then set `SUMMON_VIDEO_TICKS` in `block/TvBlockEntity.java` to its length × 20.

## Where things are
```
src/main/java/com/tvhorror/
  TvHorror.java, ModRegistry.java      mod entry point and registration
  block/TvBlock.java                    the TV block (facing, lit, broken)
  block/TvBlockEntity.java              timer, summon video, spawning the creature, shattering the glass
  block/TvPhase.java                    OFF → PLAYING → SUMMONING → BREAKING → BROKEN
  data/TvHorrorSettings.java            the per-world delay
  command/TvCommands.java               /tvhorror
  entity/ScreenEntity.java              the creature (GeckoLib)
  client/TvVideoManager.java            all the WaterMedia code (found at runtime)
  client/TvRenderer.java                draws the video / static on the glass
  client/TvStatic.java                  animated static
  client/ScreenEntityModel/Renderer     creature rendering + glowing eyes
src/main/resources/assets/tvhorror/
  models/block/tv.json, tv_broken.json  the TV (intact and smashed)
  textures/block/tv.png, tv_broken.png
  geo/, animations/, textures/entity/   the creature
  videos/summon.mp4                     your summon video
```

## Blockbench files
`blockbench/` has the editable projects:
- `screen_entity_preview.bbmodel`: the creature with all animations. It opens in any Blockbench, including web.blockbench.net.
- `screen_entity.bbmodel`: the same creature in GeckoLib format, for exporting (needs the GeckoLib Animation Utils plugin).
- `tv.bbmodel` and `tv_broken.bbmodel`: the TV, in Java Block format.

`previews/` has renders of the TV, the breakout sequence and every creature animation.
