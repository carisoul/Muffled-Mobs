<p align="center">
  <img src="icon.png" alt="Muffled Mobs icon" width="128">
</p>

<h1 align="center">Muffled Mobs</h1>

<p align="center"><b>Hear the walls.</b> A client-side Minecraft mod by <b>carisoul</b>.</p>

Muffled Mobs makes mob sounds behave like they're actually coming through stone, wood and dirt. A zombie groaning on the other side of your wall sounds quieter and duller. When you're shut inside your base or deep in a cave, the mobs outside go quiet.

It's client-side only. Nothing is needed on the server, and it works in singleplayer and on any multiplayer server.

---

## What it does

### 🧱 Muffling through walls
Each solid block between you and a mob makes its sound quieter and cuts some of the high end, so it sounds like it's coming through the wall.

| Blocks in the way | Volume (default) |
|---|---|
| 0 | 100% |
| 1 | 65% |
| 2 | 42% |
| 3 | 27% |
| 4 | 18% |
| 5+ | 12% (floor: muffled, never silent) |

- **The path is checked at feet, body and head height.** A sound counts as clear if any of those three lines is clear, so a mob peeking over a half-wall isn't muffled. A raised check can't skip over a floor or ceiling.
- **Only real obstacles count.** Leaves, open doors and trapdoors, and thin blocks such as slabs, carpets and fences let sound through. Closed doors and trapdoors, glass panes and iron bars block it.
- **Looping sounds update as things move.** They're re-checked while they play, so they fade in and out as the mob or you move around walls.

### 🏠 Silence when you're sealed in
When you're inside a fully enclosed room, mobs outside that room are **silenced**. A sealed room is a small air space you've closed off with doors shut and no gaps to the outside. Lock the door and go to sleep in peace.

- A mob **inside** the room with you still sounds normal.
- A mob **breaking your door** or scratching at the wall stays audible, but muffled. You'll still know something is trying to get in.

### ⛏️ Cave detection
Big caves and leaky buildings are never perfectly sealed, so there's a second check. When there's no sky above you and almost every direction hits rock nearby, you count as "surrounded". Mobs with at least 2 blocks between you and them go silent. Mobs closer to open air are only muffled.

### 🔊 Low-pass "through the wall" filter
The muffling uses a real OpenAL low-pass filter, not only a volume change. If **Dynamic Sound Filters** or **Sound Physics Remastered** is installed, Muffled Mobs leaves filtering to that mod by default (`AUTO`) so the two don't fight. Volume muffling and silencing keep working either way.

---

## Configuration

The config lives at `config/muffledmobs.json` and is created with the defaults on first launch. **Changes apply while the game is running.** Save the file and they take effect within a couple of seconds. Every option has a comment in the file explaining it.

### `general`
| Option | Default | Description |
|---|---|---|
| `enabled` | `true` | Master switch. |
| `categories` | `["hostile", "neutral"]` | Sound categories treated as mob sounds. Valid: `master`, `music`, `record`, `weather`, `block`, `hostile`, `neutral`, `player`, `ambient`, `voice`. |
| `maxDistance` | `48` | Sounds farther than this (in blocks) are left alone. Range 4–256. |

### `muffling`
| Option | Default | Description |
|---|---|---|
| `absorptionPerBlock` | `0.35` | Fraction of volume each blocking block removes (multiplicative). |
| `minMuffledVolume` | `0.12` | Muffled sounds never drop below this volume. |
| `maxCountedBlocks` | `8` | Stop counting blocks after this many. |
| `lowPassFilter` | `"AUTO"` | `AUTO`, `ON` or `OFF`. `AUTO` turns it off when another sound-filter mod is present. |
| `highFrequencyPerBlock` | `0.3` | High-frequency gain kept per block (lower = more muffled). |

### `enclosure`
| Option | Default | Description |
|---|---|---|
| `silenceWhenEnclosed` | `true` | Silence mobs outside when you're sealed in or surrounded. |
| `enclosedVolume` | `0.0` | Volume used instead of silence when enclosed (0 = fully silent). |
| `maxRoomSize` | `4096` | Largest air space (in blocks) still counted as a sealed room. |
| `maxRoomRadius` | `32` | Farthest a sealed room may extend from you. |
| `caveDetection` | `true` | Also treat you as enclosed in caves with no sky above. |
| `caveSurroundFraction` | `0.88` | Fraction of probe rays that must hit a block to count as a cave. |
| `caveRayLength` | `12` | Length (in blocks) of the cave probe rays. |
| `caveSilenceMinBlocks` | `2` | In a cave, mobs are silenced only with at least this many blocks in the way. |
| `debugMessages` | `false` | Show your current enclosure state (open / cave / sealed room) above the hotbar. |

Out-of-range values are clamped, invalid values fall back to the default, and unknown sound categories are dropped.

> **Upgrading from 1.x (NeoForge)?** If `muffledmobs.json` doesn't exist but the old `muffledmobs-client.toml` does, your settings are copied over once automatically.

---

## Requirements

- Minecraft **1.21.1**
- Fabric Loader **0.17.2+**
- Fabric API
- Java 21

**NeoForge:** it runs through [Sinytra Connector](https://modrinth.com/mod/connector). That's how the *Cobblemon Undead* modpack, which it was made for, loads it.

---

## Building

Built with Gradle and Fabric Loom (Mojang mappings) on Java 21. It only needs Minecraft, Fabric Loader and Fabric API.

```sh
./gradlew build
```

The jar ends up in `build/libs/`.

```sh
./gradlew runGametest
```

This starts a headless Fabric gametest server in `build/gametest/` and runs the tests in `src/gametest/`, which aren't part of the mod jar. They cover config defaults, clamping and TOML migration, plus the block geometry: wall counting, sealed-room detection and cave probing. The sound engine hooks are client-only, so the tests don't cover them.

## Disclosure

This mod was created using Claude Opus 5.5, an AI model by Anthropic.

## License

Copyright 2026 carisoul. Licensed under the [Apache License, Version 2.0](LICENSE).
