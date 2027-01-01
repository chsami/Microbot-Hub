# Fletching Plugin


The **Fletching Plugin** provides an automated way to train fletching.

---

## Feature Overview

| Feature          | Description                           |
|------------------|---------------------------------------|
| **Mode**         | Choose your mode of fletching. Can be changed while running; it applies after the current inventory. |
| **Material**     | Choose your material                  |
| **Item**         | Choose your item                      |
| **AFK randomly** | Randomy afks between 3 and 60 seconds |

---

## Requirements
- Microbot RuneLite client
- Required Ingredients to smelt Cannonballs (Ammo mould, Steel bars)
- Plugin enabled in the Microbot plugin list

---

## How It Works

1. Go to any Bank, make sure to have the required levels and the required materials (like logs) in the bank.
2. Activate the plugin.
3. Enjoy! :)

---

## Bow String Spool

While stringing, if your bank or inventory contains a **bow string spool** with string on it, the plugin uses it automatically (before any loose bow strings):

- It withdraws the spool and **27 unstrung bows** per trip instead of 14 bows and 14 bow strings.
- It keeps the spool, deposits only the strung bows, and withdraws as many unstrung bows as fit (or as many as the bank has left).
- If you have no spool, or Use bow string spool is turned off, stringing uses bow strings as before.
- When the spool runs out, it withdraws banked bow strings as notes, refills the spool to capacity, and returns any leftovers to the bank.
- If the spool runs out and there are no bow strings in the bank, the script stops. Fill the spool or bank more bow strings.
- If the spool cannot be refilled, the script uses bow strings for the rest of the session.
- To keep using loose bow strings, turn off Use bow string spool in the plugin's General settings.
- If using the spool does not open the stringing menu, the script switches to bow strings for the rest of the session.

---

## Limitations
- X

---

## Disclaimer & Waiver of Liability

**The Plugin is provided for educational purposes only.** By using this Plugin, you acknowledge and agree to the following:

### 1. Educational Use Only
- The Plugin is intended solely for research, learning, and understanding botting mechanics.
- It is **not** meant for active use in *Old School RuneScape (OSRS)* or any live game environment.

### 2. No Warranty
- The Plugin is provided **"as-is"** without warranties of any kind.
- Developers disclaim all liability for damages, losses, or penalties incurred through its use.

### 3. User Responsibility
- You assume **all risks** (e.g., account bans, progress loss) from using this Plugin.
- Any penalties imposed by Jagex or third parties are **your sole responsibility**.

### 4. Waiver of Claims
- You **waive all rights** to hold developers/contributors liable for any damages (direct, indirect, or consequential).

### 5. Compliance with Jagex Terms
- Automation tools violate [Jagex’s Terms of Service](https://www.jagex.com/en-GB/terms).
- Use may result in **permanent account bans**. This Plugin does **not** endorse rule-breaking.

### 6. No Affiliation
- This Plugin is **not affiliated with** Jagex Ltd. or *Old School RuneScape*.

**By using this Plugin, you confirm you have read and agreed to this disclaimer. If you disagree, cease use immediately.**

---

## Feedback
Open an issue or feel free to contribute improvements.

