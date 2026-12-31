# Auto Mixology

![Auto Mixology](assets/card.png)

By **Syd**.

Plays the **Mastering Mixology** Herblore minigame in Aldarin from start to finish. It refines your herbs (or their unfinished potions) into paste and keeps the hoppers filled. Each round it mixes the 3 ordered potions, processes each one at the right station and hands all three in together for the resin bonus.

## Features

- **Herbs or unfinished potions**, or either one with a fallback when the bank runs out. Optional cleaning lets you use grimy herbs too. Huasca is supported for aga paste.
- **Strict rounds:** exactly the 3 ordered potions, processed and handed in together. No spare potions piling up in your bag.
- **Shortest route:** each round it picks the station order with the least walking, and it only ever left-clicks the stations.
- **Tick-perfect levers:** one lever pull per tick, then straight to the vessel on the tick the mix is ready.
- **Bonus clicks timed to the game's cues** on the agitator and the alembic, and optional fast clicking on the refiner and the retort (285-310 clicks a minute with natural variation).
- **Digweed:** picks it after a random 4-33 tick delay and adds it to a potion for double XP and resin.
- **Restocking** refines whichever paste is lowest in the hopper and stops with a clear message when you run out.
- **Antiban, micro breaks and the break handler** all supported. Breaks only happen between orders.
- **Focused / relaxed pacing:** alternates tick-perfect stretches with calmer ones, so it doesn't play at one speed all session.

## Requirements

- **Microbot client 2.6.72 or newer.**
- **60 Herblore** (not boostable) and **Children of the Sun**. More recipes unlock up to 81 Herblore; the game only gives you orders you can make.
- **Herbs or unfinished potions in the bank.** Enable herb cleaning to use grimy herbs. Each herb requires its usual Herblore level to clean.
- **A few free bag slots:** 3 for potions, plus 1 for digweed.

## Setup

1. Go to the Mastering Mixology lab under Aldarin, with your herbs or unfinished potions in the bank.
2. In the plugin settings, pick a herb for each paste (mox, aga, lye) and choose what to refine from.
3. Turn the plugin on anywhere in the lab.

On start it sets the camera so the levers, vessel, stations and conveyor are all on screen. It then works out what's in the hoppers and the current orders and carries on from there.

## Settings

| Setting | What it does |
|---|---|
| **Refine from** | Herbs, unfinished potions, herbs then unfinished, or unfinished then herbs. |
| **Clean the herbs if out of clean herbs** | When using herbs, withdraws the selected grimy herb after its clean form runs out. Starts cleaning and waits for the batch to finish before refining. Off by default. |
| **Mox / Aga / Lye herb** | The herb (or its unfinished potion) for each paste. |
| **Click the refiner every tick** | Clicks the refiner fast (285-310 clicks a minute) to refine twice as quickly. The mouse stays almost still. |
| **Restock below** | Goes refining when any hopper drops below this amount (default 150). |
| **Restock to** | Refines each paste up to this amount (default 2000; a hopper holds 3000). |
| **Agitator bonus clicks** | Clicks the agitator on its cue, at most twice, and stops once the bonus lands. |
| **Alembic bonus click** | Clicks the alembic once on its cue. |
| **Click the retort every tick** | Clicks the retort fast until the potion is done, for faster concentrating and bonus XP. |
| **Pick digweed** | Picks digweed when it grows and adds it to a potion. |
| **Switch pace** | Alternates focused and relaxed stretches (see Pacing). Off: always focused. |
| **Focused / Relaxed: min / max minutes** | How long each stretch lasts (defaults 8-25 and 2-6 minutes). |

## How it plays

- **Reads the game, not the screen:** the orders, the vessel, each station, the hoppers and your resin all come from the game's own values. Every click is checked against what the game then shows, and three failures in a row stop the plugin with the reason on the overlay.
- **Making potions:** it makes all 3 potions in one visit to the levers, in route order, so they sit in your bag in the order the stations need them.
- **Processing:** a left-click on a station takes the first unfinished potion in your bag, so it simply clicks each order's station in turn. Concentrate (retort) orders always go last, and the fast retort clicking only runs while a late click can't pull the wrong potion in.
- **Hand-in:** once all 3 are done it hands them in together and goes straight back to the levers.

## Pacing

With **Switch pace** on (the default), it plays like someone whose focus comes and goes:

- **Focused:** levers one per tick, straight from the last lever to the vessel, the next click in the same tick or one tick after a station finishes, and straight back to the levers after a hand-in.
- **Relaxed:** one lever at a time with short pauses, 1-3 ticks before moving on from a station, a breather after each hand-in, and antiban pauses more often.

Each stretch lasts a random time between the minimum and maximum you set. The overlay's **Pace** line shows the current pace and the time left in it.

## Antiban and breaks

- **Antiban:** on start it applies Microbot's herblore antiban profile (play style, attention span, fatigue, natural mouse) and turns on micro breaks and occasional mouse-off-screen moves. If you've ticked **Overwrite script settings** in the Antiban panel, your own settings are used instead. Settings are reset when the plugin stops.
- **When pauses happen:** action cooldowns and micro breaks only happen between orders, never with a potion in a station.
- **Break handler (v1 and v2):** breaks are held back while a potion is in a station or a mix is half made, so they land between orders. Fast clicking stops the moment a break or pause starts, or when you move the mouse.

## Overlay

The overlay shows the state and what it's doing, the pace, the 3 orders, the hopper amounts, resin gained and per hour, hand-ins, and the antiban status.

## Known limitations

- **Use a throwaway account** and watch the first few rounds after each update.
- **Camera:** it tilts the camera to near top-down and zooms out until everything it clicks is on screen. If something still can't be shown, it carries on and doesn't try again for 10 minutes.
- **Finished potions in your bag at start** are handed in first, because it can't tell which orders they belong to.
- **Out of supplies:** when the bank runs out of a herb for a paste below *Restock below*, it stops and names the herb. It doesn't keep brewing on what's left in the hopper.
- **Moving the character mid-process:** if you walk off a station while it's working, the plugin clicks the station to carry on. A click on the alembic outside its bonus timing can lose some progress.
- **Logs:** every decision is logged with an `[AutoMixology]` prefix in the client log, which helps when reporting a problem.
