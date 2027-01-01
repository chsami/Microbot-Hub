# [AnM] Hellrat Hunter

<img src="assets/anonnymaus-logo.png" alt="AnonnyMaus hooded mouse logo" width="180">

Send your cat into a Hell-Rat Behemoth pen in Evil Dave’s basement and collect four-dose spices. The script feeds your cat during the fight and banks spices in Edgeville.

## Setup

1. Use Microbot 2.6.81 or later and complete the Evil Dave subquest of Recipe for Disaster.
2. Start near Edgeville bank or in Evil Dave’s basement. Have the selected adult cat following you, in your inventory, or in your bank. Bring raw karambwanji or stock it in the bank. The script requires at least five before starting a fight.
3. Pick a **Pen** and **Cat type**, then enable the plugin. Pick the pen by its spice color.

| Pen | Spice |
| --- | --- |
| North | Red |
| Northwest | Orange |
| Southwest | Yellow |
| South | Brown |

## Run settings

- **Cat type** supports adult cats and Hellcats. The Wily, Overgrown, and Lazy choices also accept their Hellcat variants.
- **Target spices** counts four-dose spices collected this run. Set a positive target to deposit the spices and stop once you reach it. Set it to `0` for an unlimited run.
- **One fight** stops after the next reward when toggled on during a run. The fight already in progress counts. Turning it off before the reward cancels the stop. A configured spice target takes priority at startup, and a reward that meets the target is banked before the script stops.

The overlay shows each combatant’s HP, elapsed time, spice totals by color, food remaining, the last observed heal, and errors. The script feeds through the curtain at or below half health. It banks when the inventory fills or food runs low, then resumes the selected pen unless the target has been met.

## Known limitations

- The script supports an adult cat, one pen per run, and raw karambwanji.
- Current HP is derived from RuneLite’s health bars. It is unavailable when the bars are hidden.
- If the script stops during combat and asks you to leave, walk away from the curtain to end the fight before restarting.
