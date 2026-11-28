# Monkey Madness II Caves Plugin

The **Monkey Madness II Caves Plugin** provides an automated way to **throw chins** or **cast AOE magic spells** in the Monkey Madness II caverns.

---

## 📍 Starting Position & Aggro reset Location

Hole 2 is the currently mapped route. The plugin now tries to webwalk to the
Jungle Grass entrance on Ape Atoll, follow the recorded middle passage, and
reach the tile marked **`2`**. This end-to-end trip still needs a live test.
The aggro reset area is highlighted with yellow lines.

![Maniacal_Monkey_Spot](./assets/Maniacal_Monkey_Spot.png)

---

## ✨ Features

- Supports **Chinning** and **Bursting/Barraging**, with optional **Custom Attack Delay**
- Ranged chinning defaults to stacking monkeys and letting auto-retaliate attack;
  **Click ranged attack targets** restores explicit target clicks. Magic still
  uses explicit attack/cast actions.
- Automatically resets aggro
- Attack delay handling:
    - **Custom delay** (user-defined)
    - **Mode-based defaults**:
        - Chinning → `1800ms` (~3 ticks)
        - Bursting → `3000ms` (~5 ticks)
- Auto-casting or manual spell casting depending on configuration

---

## ⚙️ Configuration

| Setting              | Description                                                                 |
|-----------------------|-----------------------------------------------------------------------------|
| **Use Custom Delay**  | Enable to set your own attack delay (ms).                                   |
| **Custom Delay**      | Milliseconds between attacks (e.g., `3100`).                               |
| **Mode**              | `MAGIC` or `RANGE` – sets the default delay.                               |
| **Auto Cast**         | If enabled, the plugin will cast the configured spell on the target.        |
| **Magic Spell**       | Spell to be used when auto casting.                                         |
| **Dungeon route**     | Numbered hole to use. Hole 2 is mapped; Holes 1, 3, 4 and 5 stop safely.  |
| **Click ranged attack targets** | Off by default for auto-retaliate chinning; on restores the earlier explicit ranged attack clicks. Magic is unaffected. |

---

## 🗺️ How It Works

1. Webwalk to the Jungle Grass entrance at `(2714,2788,0)` and investigate it.
2. Follow the selected recorded route to its numbered hole. Route 2 was recorded
   on one character; dungeon paths can differ between characters.
3. Check the cavern through the hole; world-hop if occupied, then enter.
4. Walk to the training area and attack using chinchompas or magic.
5. Move between the recorded tiles to stack monkeys. If required supplies run
   out, the plugin attempts to exit and log out.

### Adding another route

The selector lists all five numbered holes, but only `DungeonRoute.HOLE_2` has a
verified waypoint list and hole object ID. For another character/route, record
the Jungle Grass arrival, each safe turn/obstacle, and the target hole with the
Action Recorder. Add the observed path and hole ID to `DungeonRoute`, then
verify the lower-level approach and combat tiles rather than assuming Hole 2's
targets apply. Unmapped selections intentionally stop before moving.

---

## 📋 Requirements

- A **lit light source** in your inventory or equipped: Lit torch, Lit candle, Oil lamp, Oil lantern, Bullseye lantern, Sapphire/Emerald lantern, Bruma torch, Abyssal lantern, Kandarin headgear (any tier) or Firemaking cape. Unlit torches and candles are not accepted.
- **Monkey Madness II** quest completed (access to caves)
- Proper gear equipped:
    - Chinchompas or runes for your spell
    - At least **1 prayer potion**
    - (No gear management is handled by the plugin)

---

## ⚠️ Notes

- Do **not** run this plugin unattended for extended periods.
- Always monitor for unexpected behavior or issues.  

---

## Changelog
### 1.0.5
- Hole 2: the route now jumps the gap, swings on the vine, walks across the second vine and the log balance. Before, it stopped at the gap and left you standing in the dungeon. These crossings follow the recorded route but have not been run in game yet, so watch your first run.
- The overlay's "Next action" now names every crossing in plain words (for example "Jump across gap" or "Walk across log"), and the waiting message names the obstacle once instead of repeating an object id.
- A crossing that is not confirmed is tried up to 3 times, each with its own wait, before the plugin stops with a plain message such as "Stopped: could not walk across the vine on Hole 2 - middle route. Cross it yourself, then start MM Caves again."
- If you fall during a crossing (for example "You missed the rope!" on the vine), the plugin tells you and walks back to the Kruk's Dungeon entrance to start the route again. If you stand still for 60 seconds on the way back, or fall 3 times in a row, it stops.
- When the route gets stuck, a crossing keeps failing or the walk back after a fall gives up, the plugin keeps Protect from Melee on, drinks a prayer potion when needed and logs you out, instead of leaving you standing among the monkeys.

### 1.0.4
- Kandarin headgear (any tier) and the Abyssal lantern now count as a light source.
- Torches and candles must be lit: an unlit Torch or Candle no longer counts, so light it before you start.
- When no light source is found, the stop message now lists every accepted item.
