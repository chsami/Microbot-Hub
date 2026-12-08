# Edgeville Jewelry & Alch

All-in-one F2P-friendly Crafting, Magic, and money-making plugin that automates the full amulet production and liquidation loop between the **Grand Exchange** and **Edgeville**:

1. **Restock at the Grand Exchange** — quotes base supplies (`Gold bar`, `Ball of wool`, `Nature rune`), computes a hard maximum buy price for the cut gem based on High Alchemy value and your minimum profit target, caps the batch size, buys missing supplies/tools (`Amulet mould`, `Staff of fire`), and re-prices stalled offers (+5% every 45 seconds) without ever exceeding the gem ceiling.
2. **Smelt at Edgeville Furnace** — withdraws `1 Amulet mould`, `13 Gold bar`, and `13` cut gems per trip, smelts all unstrung amulets in the bank, and gracefully recovers from level-up dialogues.
3. **String at Edgeville Bank** — withdraws `14` unstrung amulets and `14 Balls of wool` per trip and strings the entire batch before moving on.
4. **High Alch or Sell** — equips a `Staff of fire`, withdraws `Nature runes` and all finished amulets as **bank notes**, and casts **High Level Alchemy** with humanized Gaussian delays (or walks back to the Grand Exchange to sell finished amulets when High Alch is disabled).
5. **Reinvest & Repeat** — once a cycle finishes, returns to the Grand Exchange to reinvest accumulated GP into the next batch.

---

## Requirements

- **Crafting level & High Alchemy values:**
  - `24` — Sapphire Amulet (`540` gp HA)
  - `31` — Emerald Amulet (`765` gp HA)
  - `50` — Ruby Amulet (`1,215` gp HA) *(default)*
  - `70` — Diamond Amulet (`2,115` gp HA)
- **Magic level (when `High Alch Finished` is enabled):** `55` on the **Standard Spellbook**.
- **Starting GP or materials:** either enough coins in your bank/inventory to purchase at least one complete set (plus a small safety buffer), or existing bars/gems/amulets already in your bank.
- **Grand Exchange:** at least 4 open GE slots recommended for parallel supply purchases (and no F2P trade restrictions if using GE restocking).
- **Tools:** `Amulet mould` and `Staff of fire` (automatically equipped from inventory/bank, or purchased on the GE if missing).

---

## Configuration

| Option | Default | Description |
| --- | --- | --- |
| **Jewelry Type** | `Ruby Amulet` | Target amulet tier (`Sapphire`, `Emerald`, `Ruby`, or `Diamond`). |
| **High Alch Finished** | `true` | High Alchs finished strung amulets in noted form; if disabled, sells them on the Grand Exchange instead. |
| **Auto Calculate Batch** | `true` | Dynamically computes the largest complete batch affordable with available GP (reserving a safety buffer for re-offers). |
| **Manual Batch Size** | `200` | Fixed number of sets per cycle when `Auto Calculate Batch` is disabled (still capped by available GP). |
| **GE Overpay (%)** | `5` | Percentage added over real-time GE buy price (or subtracted on sell) for fast fills. |
| **Profit Target** (`profitTarget`) | `Medium (~150 gp/amulet)` | Minimum net profit tier (`Low` = 80 gp, `Medium` = 150 gp, `High` = 210 gp) after deducting all material and rune costs. |
| **Enforce Min Profit** (`enforceMinProfit`) | `true` | Enforces a hard maximum buy price on cut gems based on High Alchemy value minus base supplies and the selected profit target. |
| **Auto Step-Down Profit** (`autoStepDown`) | `true` | Automatically steps down `Profit Target` (`High` → `Medium` → `Low`) if a capped gem limit order gets zero fills for the configured wait time. |
| **Step-Down Wait (min)** (`stepDownMinutes`) | `10` | Minutes with zero gem fills before stepping down one tier (`1–60`). |
| **Max Batch Size** (`maxBatchSize`) | `500` | Maximum amulets per cycle (`14–2000`) regardless of available GP to prevent oversized slow-filling GE orders. |
| **Min Delay (ms)** | `1800` | Lower bound for humanized Gaussian delays between High Alchemy casts. |
| **Max Delay (ms)** | `2600` | Upper bound for humanized Gaussian delays between High Alchemy casts. |

---

## State Machine Flow

```text
CHECK_SUPPLIES
   ├── Has Gold bars + Cut gems + Mould ──► WALK_TO_EDGEVILLE ──► SMELT_JEWELRY
   ├── Has Unstrung amulets + Wool ───────► WALK_TO_EDGEVILLE ──► STRING_JEWELRY
   ├── Has Strung amulets:
   │      ├── High Alch enabled (+ Staff & Nats) ───────────────► HIGH_ALCH ──┐
   │      └── Sell on GE (or missing Staff/Nats) ──► WALK_TO_GE               │
   └── Out of supplies ───────────────────────────► WALK_TO_GE ──► BUY_SUPPLIES_GE
                                                                        │
                                             ◄──────────────────────────┘
                                             (Loops continuously, reinvesting profit)
```

---

## Overlay & Diagnostic Logs

- **In-game Overlay:** displays current FSM state, live status detail, target amulet & mode, runtime, completed cycles, crafted/strung/alched counts, active gem price ceiling, projected profit per unit, Crafting & Magic XP gained (+ XP/hr), and estimated total profit (+ gp/hr).
- **Detailed Log File:** written automatically to:
  `~/.runelite/microbot-logs/edgeville-jewelry-alcher.log`
  *(rotates automatically at 5 MB; records config snapshots, bank/inventory counts, GE pricing/offers, furnace interactions, level-up handling, alch casts, and stack traces).*
