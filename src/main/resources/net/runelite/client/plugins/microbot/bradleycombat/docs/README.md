# Bradley Combat Plugin

The **Bradley Combat Plugin** is a hotkey helper for PvM and PvP switching. It does not fight on its own: nothing happens until you press one of your configured hotkeys with Caps Lock turned on. Each hotkey swaps gear, toggles prayers, casts spells or uses special attacks, and can then attack your current target.

---

## Quick Start

1. Enable **Bradley Combat** in the Microbot plugin list. A chat message confirms the plugin is in hotkey mode.
2. Open the plugin config and set at least one hotkey, for example **Melee: Primary > Hotkey for Melee** = `1`.
3. Fill in **Gear IDs** with item IDs (numbers, comma-separated), for example `4151,8850`. Names are ignored.
4. Turn on **Attack Target** for that hotkey if you want it to attack after swapping.
5. Right-click an NPC or player and choose **Set Target**. The target tile is highlighted. Choosing **Set Target** on the same NPC or player again clears it. Clicking **Attack** or **Follow** on someone also makes them the target.
6. Turn on **Caps Lock** and press your hotkey.

Example: at the Lumbridge cows, set **Hotkey for Melee** to `1`, turn on **Attack Target**, right-click a cow and choose **Set Target**, turn on Caps Lock, then press `1`. Your melee gear is equipped and you attack the cow.

---

## Hotkey Actions

- **Melee / Range (Primary, Secondary, Tertiary):** switch to the matching offensive prayer, equip the listed gear from your inventory, optionally cast Vengeance, then attack the target if **Attack Target** is on.
- **Mage (Primary, Secondary, Tertiary):** switch to the offensive magic prayer, equip the listed gear and cast the selected spell on the target.
- **Special Attack (Primary, Secondary, Tertiary):** when you have enough special attack energy, set the chosen prayer, equip the spec weapon, enable the special attack (single or double), optionally cast Vengeance and attack the target if **Attack Target** is on.
- **Tank:** equip tank gear. Tanking also triggers automatically when you play one of the listed animation IDs.
- **Prayers:** toggle Protect from Magic, Missiles or Melee.
- **Walk Under:** walk under the target player.

Hotkeys only work while you are logged in and Caps Lock is on. With Caps Lock off, the keys type normally.

---

## Not Yet Active

The potion, food and Clear Target hotkeys in the config are not used yet.

---

## Troubleshooting

- **Nothing happens when I press a hotkey:** check that Caps Lock is on, that the key is set in the config, and that you have a target set with **Set Target**.
- **Gear does not swap:** the Gear IDs fields only accept item IDs, not item names.
- **The target is not attacked:** make sure **Attack Target** is enabled for that hotkey and the target is still nearby.

---

## Requirements

- Microbot RuneLite client
- The gear, runes and stats needed for your configured switches
