# Sailing Plugin — Changelog

All notable changes to this plugin are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.0.0/).

---

## [2.2.69]

### Fixed
- **Boat circles a supply crate it already collected**: On Tempor Tantrum Marlin, the boat now sails on as soon as it picks up the supply crate on the first lap approach or the last supply crate of the final lap. Before, it could keep turning around that spot and get reported as stuck.

---

## [2.2.68]

### Fixed
- **Salvaging station not used when the cargo hold is full**: With Use Cargo Hold on and a salvaging station on your boat, the script now sorts the salvage it takes out of the cargo hold at the station. Before, it could put that salvage straight back in the hold and repeat this over and over.

---

## [2.2.67]

### Fixed
- **Salvage moved in and out of the cargo hold**: With Use Cargo Hold on and no salvaging station on your boat, the script no longer takes the salvage it just put in the cargo hold straight back out. It keeps the salvage in the hold and keeps salvaging while the hold has room. Once the hold and your inventory are both full, it drops the salvage on your Drop items list, or tells you to add it there or build a salvaging station.

---

## [2.2.66]

### Fixed
- **Barracuda Trials never trims sails**: When you feel a gust of wind during a trial, the script now trims the sails again, so you store a wind mote instead of letting the wind die down. It keeps trying until the sails are trimmed or the gust ends, and steering keeps running while it trims. This only happens while Auto Navigate is enabled; with Auto Navigate off you trim the sails yourself.

---

## [2.2.65]

### Fixed
- **Salvaging stuck on inventory cleanup**: The script now only cleans up your inventory before salvaging when an item's full name is on your Drop items list, the same way it drops items. Before, a list entry like plank also matched items such as Sawmill coupon (wood plank), which it never drops, so it repeated the cleanup every tick and never salvaged.

---

## [2.2.64]

### Fixed
- **Barracuda Trials boat stuck**: With Auto Navigate on, the script now notices when the boat has not got closer to the next waypoint for about 9 seconds, for example when it sits against a rock with the heading already pointing at the waypoint. It posts a chat line saying the boat looks stuck, lowers and raises the sails, turns away from the obstacle for a few ticks and then heads for the nearest waypoint ahead. After 3 failed tries in a row it stops and tells you in chat that the boat is stuck and your trial is still running, so you can steer it free and turn the plugin on again, instead of idling until you stop it.

---

## [2.2.62]

### Fixed
- **Full inventory at sea**: The script only uses a salvaging station on your own boat. On a boat without one it now drops the items in your Drop items list instead of trying to walk or teleport to the port salvaging station. If nothing in your inventory is on that list, it waits: the overlay shows Status: Waiting in orange and the log shows one message telling you to add the exact salvage names (e.g. Small salvage) to Drop items, turn on Use Cargo Hold if it is off, or build a salvaging station. The port salvaging station is no longer used, even when docked next to it; build a station on your boat to process salvage.

---

## [2.2.61]

### Fixed
- **Cargo hold deposit and withdraw**: The script now waits for the Deposit inventory and salvage stack clicks to finish before deciding whether they worked, so it no longer closes the cargo hold while the click is still on its way and repeats the click on the next loop.

---

## [2.2.58]

### Added
- **Barracuda Trials start**: Auto Navigate starts the configured Target Rank from Rum-dashed Ralph's trial selection.
- **Trials camera**: Auto Navigate turns the camera toward the next waypoint while sailing.

### Fixed
- **Tempor Tantrum Marlin supplies**: Supply waypoints, including the final lap supply point at 3037, 2761, must be reached within one tile and are never skipped.
- **Trials stability**: Boat location lookups tolerate missing world views, decorations are removed only from their own scene, and salvaging is paused while Trials is enabled.

---

## [2.2.57]

### Added
- **Tempor Tantrum rum automation**: Auto Navigate now collects and delivers rum as the boat passes each Barracuda boat.

### Fixed
- **Tempor Tantrum course recovery**: Auto Navigate limits rum retries until the HUD state changes and follows the remaining forward route after a rum action changes the boat heading.

---

## [2.2.34]

### Fixed
- **Shipwreck highlight overlay**: Wreck lists are refreshed on the client each game tick and read by the overlay from that snapshot, so highlights draw reliably instead of depending on cache queries from the overlay render path.
- **Cargo hold + full inventory**: With **Use Cargo Hold** enabled, a full inventory that is only salvage is handled by depositing into the hold or entering hold processing; the script no longer tries to deploy the hook in that situation.

### Added
- **Idle inventory cleanup**: When there is no salvage in your inventory but **Open Caskets**, **Drop Items**, or **Enable Alching** would change the inventory, the plugin can run one drop / casket / alch pass before salvaging so leftover loot does not sit in the way.

### Changed
- **Cargo hold behaviour**:
  - Opens the hold and uses **Deposit inventory** in the cargo UI (not the salvaging station) when banking salvage from a full inventory.
  - Tracks **total occupied slots** and **salvage stacks** separately from the hold item grid so “full” and **processing** decisions match how the hold actually behaves (non-salvage items can occupy slots while salvage remains to process).
  - Re-reads the grid periodically while the hold flow is active; when you are idle (no nearby wreck and no salvage in inventory), the script avoids opening the hold on a timer just to resync counts.
  - Initialises the hold as soon as cargo-hold mode is active, before the “already salvaging” wait, so boarding or toggling the option is not blocked by animation checks.
  - Resolves the hold game object using the player world view first, with a fallback lookup if needed.

---

## [2.2.0]

### Added
- **Use Cargo Hold** (config checkbox, default: off)
  When enabled while salvaging, shipwreck salvage is deposited into your boat cargo hold via the hold interface (**Deposit inventory**) instead of using the salvaging station. Capacity and occupied slots are read from the cargo hold interface on first use; if the hold is full or would overflow the next deposit (using the same conservative rule as the design spec: zero free slots, or hold free slots below current empty inventory slots), the script enters a **processing** phase: it withdraws salvage from the hold in batches, closes the UI, and reuses the existing full-inventory routine (drop junk, open caskets, high alch) until salvage stacks in the hold reach zero, then resumes hook deployment. Manual hold interactions can desync the internal count; the script re-reads the interface when the hold object ID switches between no-cargo and cargo visuals. If the cargo UI fails to open repeatedly during processing, processing mode stops to avoid an infinite loop.

---

## [2.1.0]

### Fixed
- **Alch loop exhausts all stacks**: Previously the plugin alched one of each named
  item per loop pass (e.g. one gold ring, then one diamond ring, then moved on).
  The loop now continues alching each item name until none remain in the inventory
  before moving to the next entry on the list.
- **Inventory check before wreck detection**: The plugin previously located a nearby
  shipwreck first, then checked whether inventory was full. The check order has been
  corrected — inventory is now evaluated on every tick before any decision to salvage
  is made, preventing the hook from being deployed when the inventory is already full.

### Added
- **Open Caskets** (config checkbox, default: off)
  When enabled, all caskets in the inventory are opened as part of the full-inventory
  routine. The order of operations ensures loot always has space to land:
  1. Drop configured junk items (frees slots)
  2. Open all caskets
  3. High alch configured items, including any loot from the caskets
  4. Drop again to catch any casket loot that is also on the drop list

- **Alch Order** (config dropdown, default: LIST_ORDER)
  Controls the order in which alchable items are targeted across the inventory.
  Useful for making the alching behaviour look more natural and less robotic.

  | Option | Behaviour |
  |---|---|
  | `LIST_ORDER` | Alches by item name order in the Alch Items config list (original behaviour) |
  | `LEFT_TO_RIGHT` | Sweeps inventory row by row, left to right (slot 0 → 27) |
  | `RIGHT_TO_LEFT` | Sweeps inventory row by row, right to left (slot 3 → 24) |
  | `TOP_TO_BOTTOM` | Sweeps inventory column by column, top to bottom (0, 4, 8... then 1, 5, 9...) |
  | `BOTTOM_TO_TOP` | Sweeps inventory column by column, bottom to top (24, 20, 16... then 25, 21...) |

---

## [2.0.1] — Original Release

### Added
- Automatic shipwreck detection and salvaging within a 15-tile radius
- Hook deployment on nearby active shipwrecks
- Inventory management: high alching configured items and dropping configured junk
  when inventory is full
- Salvaging station support: deposits salvage at the station on your boat if present,
  otherwise falls back to dropping junk
- Shipwreck highlighting overlay with configurable colours for active wrecks,
  inactive stumps, and wrecks above the player's sailing level
- Barracuda Trials automation support
