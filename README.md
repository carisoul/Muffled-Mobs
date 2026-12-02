# Muffled Mobs

Are you peeved by the sounds of dozens of mobs outside the room or cave? This mod solves that problem. Now, being in an enclosed room or behind a wall actually shuts those mobs up. 

**Client-side only.**

---

## ✨ Features

### 🧱 Muffling through walls
Each solid block between you and a mob makes its sound quieter and cuts some of the high end, so it sounds like it's coming through the wall.

| Blocks in the way | Volume (default) |
|---|---|
| 0 | 100% |
| 1 | 65% |
| 2 | 42% |
| 3 | 27% |
| 4 | 18% |
| 5+ | 12% (muffled, never silent) |

- **The path is checked at feet, body and head height.** A mob peeking over a half-wall isn't muffled.
- **Only real obstacles count.** Leaves, open doors and trapdoors, slabs, carpets and fences let sound through. Closed doors and trapdoors, glass panes and iron bars block it.
- **Looping sounds update as things move.** They fade in and out as you or the mob move around walls.

### 🏠 Silence when you're sealed in
Close yourself into a room with the doors shut and no gaps to the outside, and mobs outside that room are **silenced**. Lock the door and go to sleep in peace.

- A mob **inside** the room with you still sounds normal.
- A mob **breaking your door** stays audible, but muffled. You'll still know something is trying to get in.

### ⛏️ Cave detection
Big caves are never perfectly sealed, so there's a second check. When there's no sky above you and you're surrounded by rock, mobs behind 2 or more blocks go silent. Mobs closer to open air are only muffled.

### 🔊 Real low-pass filter
The muffling uses an OpenAL low-pass filter, not only a volume change, so mobs really sound like they're behind a wall.

---

## ⚙️ Configuration

The config is at `config/muffledmobs.json`. **Changes apply while the game is running.** Save the file and they take effect within a couple of seconds, with no restart needed. Every option has a comment in the file explaining it.

You can change:
- which sound categories count as mob sounds (hostile and neutral by default)
- the maximum distance
- how much each block muffles
- the minimum muffled volume
- how strong the low-pass filter is
- whether sealed rooms and caves silence mobs, and how big a room can be
- a debug overlay that shows whether you count as open, in a cave or in a sealed room

Upgrading from 1.x (NeoForge)? Your old `muffledmobs-client.toml` settings are copied over automatically.

The full option list is on [GitHub](https://github.com/carisoul/Muffled-Mobs#configuration).

---

## 🔌 Compatibility

- **Fabric** 1.21.1, which needs **Fabric API**
- **NeoForge** 1.21.1 through **Sinytra Connector**
- **Dynamic Sound Filters / Sound Physics Remastered:** compatible. Muffled Mobs detects them and leaves filtering to them. Its volume muffling and silencing still work.

Made for the **Cobblemon Undead** modpack.

---

## 🔗 Links

- [Source code (GitHub)](https://github.com/carisoul/Muffled-Mobs)
- [Report an issue](https://github.com/carisoul/Muffled-Mobs/issues)

---

## Disclosure

This mod was created using Claude Opus 5.5, an AI model by Anthropic.

## License

Apache License 2.0. Copyright 2026 carisoul.
