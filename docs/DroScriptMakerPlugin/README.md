# [Dro] Script Maker

Turn one or more **[Dro] Recorder** gameplay sessions into standalone, sideloadable Microbot State Machine plugin JARs — done 100% inside standard Microbot plugin settings with no pop-out windows, automatic `Rs2Walker` / `[Dro] Efficient Walker` routing, optional `Inventory Setup` (or currently worn gear), and a compact DRO status overlay.

![Overview](assets/card.png)

## Quick Start (Zero Coding, All in Settings)

1. **Record with `[Dro] Recorder` (default settings only):**
   - Enable **`[Dro] Recorder`** on its **default settings** (keep tick snapshots and inventory capture ON).
   - Play 1–3 clean loops (for example: bank → Green Dragons → loot bones → return to bank) or record a multi-stage progression. Press **`Ctrl+F8`** right after any mistake to auto-trim it.
   - Disable **`[Dro] Recorder`** so the recording saves cleanly into `~/.runelite/dro-recorder/`.
2. **Pick Your Recording (works even when `[Dro] Script Maker` is OFF):**
   - Open **`[Dro] Script Maker`** settings (click its gear icon — settings buttons work whether the plugin is toggled ON or OFF).
   - Click **`Use Latest Recording`** or **`Select Recording`** (selecting a recording folder or either `events.jsonl(.gz)` / `session.jsonl(.gz)` file pairs both streams automatically and shows the clean recording name).
   - Optionally open **`Combine Multiple Recordings`** to chain up to 5 clips in order (`Add Clip`, `Remove Last Clip`, live **`Clip Order`** summary, move up/down, and optional per-clip role).
3. **Optional Plain-English Instructions:**
   - Type what you want in **`Instructions (optional)`** — e.g. `only kill cows, don't cook, loot cowhides and drops over 5k, eat lobster below 60%, drop bones, bank at lumbridge` or `power drop, no bank, bury bones`.
   - Click **`Preview Plan`** to inspect the exact auto-detected + prompt-adjusted plan in **`Status`** (walking, banking, looting, eating, and humanization are auto-detected; open **`Gear, Bank, Food & Loot (Auto)`** or **`Advanced`** only if you want manual overrides).
4. **Click `Build & Sideload`:**
   - Compiles a verified, standalone **Java 11** `.jar` into `~/.runelite/dro-script-maker/builds/` (works on any JRE/JDK — zero external compiler needed) and hot-loads it straight into Microbot.
   - Turn on your new `[Dro]` plugin in Microbot's plugin list to run it!

## How the State Machine Works Internally

- **Automatic State Classification:** Compiles recordings into live condition-driven states (`GEAR_UP`, `START_ONCE`, `TRAVEL_TO_WORK`, `WORK`, `LOOT`, `DROP_INVENTORY`, `RETURN_TO_BANK`, `BANK_AND_RESUPPLY`) across Combat/Loot+Bank, Gather+Bank, Gather+Drop, Process+Bank, and Multi-Stage/Quest Progressions.
- **Smart Telemetry Cleanup:** Reconstructs walking destinations from tick snapshots, strips reactive eating/potion clicks into the survival supervisor, recovers keyboard-pressed dialogue options (`1`–`4`) and folds conversations into atomic dialogue drains, hoists mid-fight protection prayers before attacking, filters aborted misclicks/failed clicks, and matches charged jewellery (`(1)`–`(8)`) agnostically.
- **Safe Recovery:** Evaluates live game state every tick (inventory, food, inputs, worn gear, player coordinates/plane, and ground loot) so scripts resume cleanly after disconnects or `BreakHandler` breaks, and never silently overwrite existing builds or Hub plugins.
