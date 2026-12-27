# [Dro] Script Maker

Turn one or more **[Dro] Recorder** gameplay sessions into standalone, sideloadable Microbot State Machine plugin JARs — done 100% inside standard Microbot plugin settings with no pop-out windows, automatic `Rs2Walker` / `[Dro] Efficient Walker` routing, optional `Inventory Setup` (or currently worn gear), and a compact DRO status overlay.

![Overview](assets/card.png)

## Quick Start (Zero Coding, All in Settings)

1. **Record with `[Dro] Recorder` (default settings only):**
   - Enable **`[Dro] Recorder`** on its **default settings** (no crazy settings — keep tick snapshots and inventory capture ON).
   - Play 1–3 clean loops (for example: bank → Green Dragons → loot bones → return to bank) or record a multi-stage progression. Press **`Ctrl+F8`** right after any mistake to auto-trim it.
   - Disable **`[Dro] Recorder`** so the recording saves cleanly into `~/.runelite/dro-recorder/`.
2. **Pick Your Recording (or Stack Multiple Recordings):**
   - Enable **`[Dro] Script Maker`** and click its gear icon.
   - Click **`Select Recording`** (or **`Use Latest Recording`**, or leave blank to use your newest recording).
   - Optionally expand **`Stack & Order Recordings`** to chain up to 5 recordings in exact order (e.g. `1. Travel` → `2. Activity Loop` → `3. Return & Bank`), move slots up/down, and set each clip's role (`Auto-detect`, `Start once`, `Travel to spot`, `Activity loop`, or `Return & bank`).
3. **Choose Gear & Walker Options:**
   - **`Use Inventory Setup`**: Check to gear up & resupply with a saved Microbot **Inventory Setup**; leave unchecked to simply use your **currently worn gear**.
   - **`Use Efficient Walker`**: Checked uses **`[Dro] Efficient Walker`** if installed and automatically falls back to built-in **`Rs2Walker`** for all recorded walking.
   - **`Human-like mouse & timing`**: Automatically uses `NaturalMouse`, recording-calibrated delays, off-screen idle rests, tile variation, and `BreakHandler` combat safety.
4. **Click `Build & Sideload JAR`:**
   - Compiles a verified, standalone **Java 11** `.jar` into `~/.runelite/dro-script-maker/builds/` (works on any JRE/JDK — zero external compiler needed) and hot-loads it straight into Microbot.
   - Turn on your new `[Dro]` plugin in Microbot's plugin list to run it!

## How the State Machine Works Internally

- **Automatic State Classification:** Compiles recordings into live condition-driven states (`GEAR_UP`, `START_ONCE`, `TRAVEL_TO_WORK`, `WORK`, `LOOT`, `DROP_INVENTORY`, `RETURN_TO_BANK`, `BANK_AND_RESUPPLY`) across Combat/Loot+Bank, Gather+Bank, Gather+Drop, Process+Bank, and Multi-Stage/Quest Progressions.
- **Smart Telemetry Cleanup:** Reconstructs walking destinations from tick snapshots, strips reactive eating/potion clicks into the survival supervisor, recovers keyboard-pressed dialogue options (`1`–`4`) and folds conversations into atomic dialogue drains, hoists mid-fight protection prayers before attacking, filters aborted misclicks/failed clicks, and matches charged jewellery (`(1)`–`(8)`) agnostically.
- **Safe Recovery:** Evaluates live game state every tick (inventory, food, inputs, worn gear, player coordinates/plane, and ground loot) so scripts resume cleanly after disconnects or `BreakHandler` breaks, and never silently overwrite existing builds or Hub plugins.
