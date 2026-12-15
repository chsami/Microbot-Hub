# Account Starter

I wrote this to set up a fresh account for me, free or members. It works through the Combat and Gatherer **Adventure Paths**, claims every reward, and does **Mudfoot's Big Adventure** along the way. On a main account, turn on **Quest only** and it just does the quest.

![Info panel](assets/panel.png)

## Credits
- chsami and the Microbot contributors, for the client and the APIs this is built on.
- The OSRS Wiki, for the task, reward and quest details.
- KSPOG, whose unofficial 1.1.1 build found several of the bugs fixed in 1.0.3 (lamp skill, banking quantities, walls next to rocks and trees).

## What you need
- An account that told the Gielinor Guide it is new or returning (so Adventure Paths are on). Not an ironman.
  - An account that opted out, or told the Guide it is experienced, is not taking part. It stops with the reason, unless **Rejoin Adventure Paths** is on and it can ask Adventurer Jon to put it back in (an experienced account is never eligible).
  - An ironman can't use Adventure Paths, so it stops. **Quest only** skips that check and works for an ironman too.
- Start in Lumbridge if you can. Adventurer Jon stands there.
- Quest only has neither limit: it works on any account that hasn't done the quest, members worlds included.
- A members account can use members worlds. A free account stays on free worlds and the plugin stops, with the reason, if it ends up on a members world.

## What it does
- Gets the Combat path starter kit from Adventurer Jon and opens it.
- Trains Attack, Strength, Defence, Ranged, Magic, Fishing, Woodcutting and Mining to the task levels (5, 10 and 20 for combat, 5 for gathering) at spots around Lumbridge: chickens until the skill is 5, then goblins or cows, and the trees east of Lumbridge while the Mugger can still attack you.
- Picks up free tools from the Lumbridge tutors (Finlay, Wilfred and Monlum), equips gear and sorts supplies neatly at the bank (unequipping and banking arrows off-Ranged), and, with **Bury bones** on, loots and batch-buries bones (off by default: the bones and Prayer stay untouched).
- Does Mudfoot's Big Adventure after the chosen melee tasks, once Attack, Strength and Defence are 5 or more, and before Ranged and Magic (Warrior, Wizard and Ranger path accounts too). The quest gives a bow, arrows, a staff, runes, 500 coins and four combat lamps. Its fights need a stab melee style, Ranged and Magic, so it is skipped (and logged) when Ranged or Magic is protected or no melee style can train an allowed skill.
- Claims finished task rewards from Jon (members rewards too, on a members world with a members account), uses the Lamp of the Gatherer on the skill you pick in **Lamp of the Gatherer** (or your lowest chosen gathering skill), claims the Combat path voucher rewards from the Varrock NPCs and banks them. It can log out when it's finished (**Log out when finished**).
- Sets the task it's working on as the in-game focus, like you would.
- Remembers where each account got to, so it carries on when you turn it back on.
- Works with either break handler: it finishes a fight or a conversation first, then lets the break start. If you get logged out and Auto Login is off, it logs back in with your Microbot profile.

## Paths
- **Everything**: every Combat and Gatherer task.
- **Skiller (gathering only)**: Fishing, Woodcutting and Mining only. Hitpoints and the combat skills stay untouched.
- **Combat only**: just the combat tasks.
- **Choose skills**: set a target for each skill in the Choose skills section, or Off to leave it alone.

## Path variants
It follows the path your account has: the standard Combat and Gatherer paths, or the Warrior, Wizard and Ranger A/B variants. The panel shows which variant it found.

## Spending limit
**Spending limit** is the most coins it may spend in total in shops. There is no Grand Exchange code, shops only. The default is 0: it never spends coins, and supplies come only from tutors, kits, rewards and your bank. Raise it if you want it to buy things.

## Debug recording
**Debug recording** is off by default. Turn it on to write a JSONL session file and tagged log lines for troubleshooting. Every meaningful moment is also a `[AS] event=...` line in the log (config, outcome, verdict, park, claim, task_done, stop), with anything that could identify the account left out.

## Start-time config checks
When it starts, it checks what you set and logs one `[AS] event=config` line. Notes show on the panel and change nothing:
- **Choose skills** with every skill Off stops straight away as Blocked, with "every skill is Off, nothing to do".
- Mudfoot's Big Adventure can't run with this skill setup (Ranged or Magic left out, or no stab style allowed).
- **Quest only** ignores Paths and the skill settings.
- A lamp skill you left out: where the lamps go instead, or that they stay unused.

## How a run ends
- **Finished**: everything chosen is done and claimed.
- **Blocked**: it did what it could and something is parked, or the start-time check found nothing to do.
- **Stopped**: it ended on purpose: an unsafe state, a Wilderness exit, a members world on a free account, opted out, ironman.
- **Failed**: a step failed too often or the loop kept erroring.
- **Cancelled**: you turned it off.

A parked task, and a failed claim at Jon, are tried again after 20 to 40 minutes. Where it got to is saved in `.runelite/microbot/irked-adventurepaths`, so it carries on from there.

## Task order
- **Smart order**: picks the cheapest next step, rolls whether each account starts with Combat or Gatherer, and naturally weaves paths together instead of staying locked in one path.
- **Whole set**: finishes one skill before starting the next.
- **Path by path**: gathering first, then combat.
- **Mix it up**: switches skills in timed blocks.

## Quest only (main account)
Skips Adventure Paths and works on members worlds. It checks the bank, takes a staff and runes for the best strike spell the account can cast, does Mudfoot's Big Adventure with magic, and stops. Quest lamps are only used if you pick a skill in **Quest lamps**.

## Settings
- **Rejoin Adventure Paths**: if the account has opted out, ask Adventurer Jon to rejoin. Off stops it instead.
- **Do Mudfoot's Big Adventure**: do the quest once melee is done (Attack, Strength and Defence 10+), before Ranged and Magic. A melee skill you switch Off no longer holds the quest back.
- **Lamp of the Gatherer** and **Quest lamps**: the skill each lamp goes to. A skill you left out falls back to the lowest chosen one, or the lamps stay unused.
- **Recover when stuck**: when nothing changes for a few minutes it chooses again, and parks a task that got stuck three times. Off only logs it.
- **Log out when finished**: log out instead of standing idle.
- **Compact panel**: shrink the panel to one line (or right-click it).

## Food
When a fight needs food and there's none cooked, it takes raw fish from the bank or catches some (by level and the tools you own), then cooks it beside the fishing spot on a fire it lights, or on the Lumbridge kitchen range once Cook's Assistant is done. With **Cook food** off it only uses cooked food, and Cooking and Firemaking stay untouched.

## Arrows and runes
After Mudfoot's Big Adventure, Captain Harlan hands out a shortbow and 40 bronze arrows, or a staff with air and mind runes, every 30 minutes. Between claims, **Buy at Varrock shops** walks to Lowe's Archery Emporium for arrows or Aubury's Rune Shop for runes and pays with your coins.

**Pick up arrows** collects your own arrows near each Ranged kill.

## Panel
Shows the current task, progress, what it's doing, the next step and why, parked tasks and why, rewards waiting at Jon, the session time and the version. It also shows your path variant, rewards achieved versus claimed, the next reward and the supplies it has. Right-click it to switch between full and compact.

## Safety rules
- Never goes into the Wilderness. Unsafe routes are refused, and if it ever ends up there it walks out and stops.
- Never spends more than the Spending limit (0 by default), never trades with other players, and closes trade windows.
- Skills you leave out never get XP. If one ever does, it stops and tells you which.
- When a combat skill is left out, auto-retaliate is turned off so a hit back can't give XP, and put back to how it was when it stops.
- It starts every fight itself, in a safe style.
- When something fails a few times it parks that task with the reason and moves on, or stops and says why.
- Antiban: it sets its own settings while it runs and puts yours back when it stops. If **Overwrite script settings** is on, yours are left alone.
- Never banks the Lamp of the Gatherer or uses it on a skill you didn't choose.
- Never picks a dialogue option it doesn't recognise.

## Known limits
- A free account only works on free worlds; members rewards wait until a members account is on a members world.
