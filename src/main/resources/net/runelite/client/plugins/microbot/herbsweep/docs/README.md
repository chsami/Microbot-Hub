# Herb Sweep

Sweeps your bank through Herblore in one go. It grinds secondaries, cleans herbs (by hand or with Degrime), makes unfinished potions, and brews the potion you picked for each herb. Then it runs the upgrades you ticked (stamina, extended antifire, divines, anti-venom, super combat...). It plans each bank trip from what is actually in the bank, so it never gets stuck on a missing item. A herb with no secondaries still gets cleaned and made into unf, and then the sweep moves on.

## Setup

1. Enable the plugin. A **Herb Sweep** button (a green vial) appears in the client toolbar.
2. Stand next to any bank (booth, chest or banker).
3. In the panel:
   - **Herbs**: tick each herb you want and pick what to make from its dropdown: *Clean only*, *Unfinished only*, or any potion that herb makes. The cards show bank counts (Grimy · Clean · Unf · 2nd) after the first bank visit.
   - **Upgrades**: tick the potion-from-potion steps you want. They run after the herbs, top to bottom.
   - **Grind**: tick the secondaries to grind first; all off by default, so nothing is ground unless you tick it. Needs a pestle and mortar in the bank.
   - **Options**: Degrime, prescription goggles, brewing amulet, reagent pouch, herb order, log out when done.
4. Press **Start sweep**. Your setup is saved to your profile.

## What it covers

| Herb | Potions |
|---|---|
| Guam | Attack |
| Marrentill | Antipoison |
| Tarromin | Strength |
| Harralander | Restore, Compost, Energy, Combat, Goading |
| Ranarr | Defence, Prayer |
| Toadflax | Agility, Antidote+ (coconut milk), Saradomin brew |
| Irit | Super attack, Superantipoison, Antidote++ (coconut milk) |
| Avantoe | Fishing, Super energy, Hunter |
| Kwuarm | Super strength, Weapon poison |
| Huasca | Prayer regeneration |
| Snapdragon | Super restore |
| Cadantine | Super defence, Bastion and Battlemage (vial of blood) |
| Lantadyme | Antifire, Magic |
| Dwarf weed | Ranging, Ancient brew, Menaphite remedy |
| Torstol | Zamorak brew, Surge |
| Elkhorn / Pillar / Umbral coral | Haemostatic poultice / Super fishing, Super hunter / Armadyl brew |

**Upgrades:** stamina, extended stamina, super antifire, extended antifire, extended super antifire, anti-venom, anti-venom+, extended anti-venom+, super combat, and every divine potion. Per-dose upgrades accept any dose. Super antifire, anti-venom+ and super combat need 4-dose bases, as the game requires.

**Grinding** (all off by default; only what you tick): unicorn horn, chocolate bar, desert goat horn, kebbit teeth, blue dragon scale, empty bird nest, lava scale, superior dragon bones, crystal shard. Only **empty** bird nests are crushed. Nests holding seeds, rings or eggs are never withdrawn, because bank lookups match the exact item, not the shared "Bird nest" name.

## Options

- **Degrime**: needs the Arceuus spellbook, 70 Magic and A Kingdom Divided. Runes come from your rune pouch, an earth staff, or the bank. If it can't cast, the plugin cleans by hand and tells you why.
- **Prescription goggles**: worn while brewing and upgrading. It withdraws and wears them if they're in the bank. Secondaries the goggles save are counted ("Saved" in the panel, "Goggles saved" in the overlay). With the reagent pouch, saved secondaries stay in the pouch, so the plugin reads how much Fill leaves behind instead of assuming the pouch was empty.
- **Brewing amulet**: wears a charged **alchemist's amulet** first, and swaps it in over a chemistry amulet. If you don't have one, it uses an **amulet of chemistry**. A crumbled chemistry amulet, or an alchemist's amulet that has run out of charges, is replaced at the next bank. The plugin doesn't recharge the alchemist's amulet: use amulets of chemistry on it yourself.
- **Reagent pouch**: makes 26 potions a trip instead of 14, following the wiki's Methods cycle. The pouch is kept open. Each trip it withdraws the secondaries, uses **Fill**, keeps exactly one in the bag, withdraws 26 unf, and makes 26. At the start and end of the sweep it uses **Empty to bank**, so the bank counts tell the whole story. Stackable secondaries skip the pouch because they already give 27 a trip. If a secondary turns out not to be storable, the plugin notices and goes back to 14 a trip for it.

- **Quick bank sequences** (on by default): each bank trip is a fast run of clicks, like a practised player. It deposits, withdraws, uses Fill and closes back to back with short random gaps, and only waits where the next click needs the server's answer on screen. Amounts are Withdraw-All or a fixed X (14, or 26 with the pouch), so the typed-amount prompt only appears when a stage changes. The make menu's "All" is clicked once and then remembered. If a quick sequence doesn't leave the right items in the bag, that trip finishes step by step. Turn it off for one checked action per game tick.

## Requirements

- Members. A bank you can stand at.
- The Herblore levels for what you tick. Anything above your level is skipped and listed in the panel.
- Vials of water, coconut milk or vials of blood for the unf steps. A pestle and mortar for grinding.

## Known limitations

- Brewing makes 3-dose potions. Super antifire, anti-venom+ and super combat only use 4-dose stock you already have, because there's no decanting.
- Torstol is both a herb and a secondary. With the Torstol row on, your torstol becomes unf first. Anti-venom+ and super combat accept torstol unf too.
- Upgrades use whatever matches in the bank. If you tick both, super antifire runs before extended antifire, so 4-dose antifires become super antifire first.
- Set the amulet of chemistry to keep brewing when it crumbles. If it's set to stop, the plugin just clicks again, which wastes a second.
- Not covered: sanfew serum (multi-step), Guthix rest, serum 207, weapon poison+/++, barbarian mixes, Mastering Mixology pastes.
- If a step makes no progress twice in a row (for example a level requirement the wiki has wrong), it is skipped for the rest of the sweep and listed in the panel.

- **Full bank:** each bank trip starts by depositing what the bag holds. If a deposit doesn't go through three times in a row (the bank is full, or has no slot for an item it doesn't already hold), the sweep stops. The panel names the items that wouldn't go in. Free some bank space and press Start.

## Debugging

The script is a `StateMachineScript` (IDLE → BANK → PROCESS → BANK … → DONE). Each trip is logged as `[HerbSweep] trip: ...`, and every skip reason is printed once to the Microbot log. The live state is at `GET /statemachine/HerbSweepScript` on the agent server.
