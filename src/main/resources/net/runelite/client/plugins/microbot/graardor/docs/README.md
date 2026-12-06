# GraarDoor-Altar

General Graardor with the **door-altar method**: shoot only when your true tile is on a lane mark, run between the altar and the Big door with a red-X click at each end, and Graardor never gets an attack in. Works with any **4-tick ranged or magic weapon** (bow of faerdhinen / crystal bow on Rapid, magic shortbow, 4-tick powered staves). Melee weapons are refused.

It also does the minions, loot, kill count and, with an Inventory setup, banking and the walk back, so a whole session runs on its own.

## Modes

| Mode | What it does |
|---|---|
| **Killcount** | Sweeps the goblin spots in the Bandos stronghold (east camp, west side, south-west pens) until your kill count target. |
| **Boss** | Graardor from the Big door: enter, the door-altar cycle, minions, loot, restock, repeat. |
| **Killcount & Boss** | The whole loop: kill count, then the boss, then bank and back when supplies run out. |

Turn the plugin on to start (anywhere: it walks or teleports to where it needs to be), turn it off to stop. An optional pause key is in General.

## Requirements

- God Wars Dungeon access (rope tied at the entrance), the Bandos kill count (or an ecumenical key), 70 Strength for the Big door.
- A **4-tick ranged or magic weapon** worn. A ranged weapon that's 5-tick on its current style (the bowfa on Accurate) is switched to Rapid for you.
- **Saradomin brews** and **prayer restores** (super restores, prayer potions, sanfew serums or moonlight moths).
- 40 Prayer (Protect from Missiles), F-keys bound for the Prayer and Inventory tabs.
- Alone in the room (a public room with other players breaks the method; a private instance avoids it).

It checks all of this when it starts and shows a popup with anything missing, plus what it's going to use.

## Recommended setup

Make a Microbot **Inventory setup** for the trip and pick it under General. For example: bowfa + crystal armour, Saradomin brews, super restores (one per 3 brews), prayer potions, a ranging potion, a stamina potion, a Blue Moon spear + Imbued Saradomin cape (Ancients, Blood Barrage runes), a toxic blowpipe, a Ghommal's hilt, and a teleport that lands near a bank as the **Panic teleport**.

Set your **quick prayers** to Protect from Missiles + your best ranged prayer: then it's one click on the orb.

## Your setup decides how it fights

From the setup (or what you wear and carry if you don't pick one), your spellbook and your Magic level it works out:

- **Graardor:** your worn 4-tick weapon. Healing during the cycle is brews only, never on a shot or red-X tick (hard food would break the cycle).
- **Minions:** Steelwill first, then the best blood spell you can cast with the magic weapon in your setup (Blood Barrage / Burst on the clumped pair, Blitz / Rush one at a time; autocast is set for you), switching to the main weapon once you're healed. Without a blood spell: a heal special (toxic blowpipe, Saradomin godsword) when hurt, otherwise the main weapon. If the minions still have a lot of HP 20 seconds before Graardor respawns, it finishes them with the main weapon.
- **Healing once Graardor is dead:** hard food from the bag, then off the floor (putting something cheap down first if the bag is full, and picking it back up), then **Bones to Peaches** (tabs, or the spell on the standard spellbook, from picked-up bones), and brews only when there's no food anywhere.
- **Prayer:** prayer potions and super restores as needed, and the **Bandos altar** between kills (a full recharge every 10 minutes). During the minions it skips a sip when the altar is ready and your prayer will last until they're dead.
- **Extras:** High Alchemy on loot when the bag fills (standard spellbook), a ghost thrall before each spawn (Arceuus + Book of the dead), blood fury works on its own.

## Trips

With an Inventory setup chosen:

1. If your bag doesn't match the setup it walks to a bank (Microbot's webwalker) and loads it.
2. To get to God Wars it teleports first: **Ghommal's hilt** (its Trollheim option), the **Trollheim Teleport** spell, a **Trollheim teleport** tab, then a **games necklace** (Burthorpe), and webwalks the rest. When the hilt is out of teleports for the day it banks the hilt and takes the Trollheim Teleport runes (or a tab, or a games necklace) for the rest of the session.
3. On the way up it prays Protect from Missiles near the rock-throwing trolls and Protect from Melee if a wolf gets within 2 tiles, and turns prayer off once they're left behind.
4. In the stronghold it gets the kill count (keeping away from aviansies and other monsters of gods you aren't wearing an item for, and killing anything that attacks it anyway), then does Graardor.
5. When it can't heal or restore any more it picks up the best loot, uses the **Panic teleport**, banks and goes back.

It stops with a popup if the bank is out of something in your setup, it can't find a way to God Wars, or a step takes over 10 minutes.

## Private instance

Turn on **Private instance** (Hard Combat Achievements; 75-150k coins a visit). Drops last much longer there, so the bot leaves supplies and regular loot on the floor until it needs them (keeping the bag free), grabs anything above **Grab at once** straight away, and sweeps up the most valuable loot before leaving.

## Settings

- **General:** Mode, Inventory setup, Show overlay, Pause / resume key.
- **Kill count:** the kill count to get, which monsters.
- **Supplies:** Heal below HP % (55-60% recommended: Graardor hits up to 60), Restore below prayer %, Stamina at run %.
- **Boss:** Private instance, Panic teleport.
- **Loot:** minimum value, always-loot names, grab at once above.

## Logs

Every session writes `%USERPROFILE%\.runelite\graardor\graardor-<date>-<time>.log` (the newest 30 are kept). Please send it with any bug report.

## Known limitations

- The panic teleport uses the item's first inventory option: use a tablet, seed pod, ectophial or similar, not jewellery that opens a menu. A teleport that lands near a bank works best (the webwalker can't always find its way out of a house).
- The off-tick step that splits Grimspike and Strongstack is experimental.
