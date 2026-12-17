# Emir's Arena

Fast imbues. Ranked 1v1 duels at Emir's Arena are by far the quickest way to Arena Reward Points: a full set of imbues is an evening, not a week. The plugin queues, takes every offer, leaves the duel at once, and stops at your points goal. Short sessions by design; the goal is the stop, so set it to what the account needs and no more.

**Needs:** membership (ranked duels are members only).

**Setup:** start at the Grand Exchange (it banks, takes a charged ring of dueling and a ring of wealth, and teleports in) or standing at Emir's Arena. It detects which. A Grand Exchange start buys rings with your coins until the bank holds the set number of each (default 10, see Rings to keep in bank). Partly used rings are taken first.

**Logging in:** logs back in by itself after a disconnect, using your active Microbot profile. It does not log in while scripts are paused or during a Break Handler break. To stop for good, turn the plugin off.

**Settings**
- Points goal: stop after gaining this many points this session (0 = no goal).
- Fight region: the game's preferred fight location (USA, UK, Australia, or leave as is). Checked once per session before the first Find.
- Wait limit (sec): how long to wait in staging for an opponent before signing up again.
- Rings to keep in bank: at a Grand Exchange start, buy rings of dueling and rings of wealth until the bank holds this many of each, counting every charge level (0 = never buy). Price is capped.
- Points overlay: show points gained this session.
- Camp strolls: every 20-50 seconds while waiting, take a few steps inside a small area of the camp. Paused while an offer is handled.
- Idle fidgets: small, occasional actions while waiting for a match.
- Log out at goal: at the points goal, leave the groups, return to the GE if you started there, then log out.
- Run log: a plain text diary of each session in .runelite/emirs-logs (expected vs actual, no names).

**Known limits**
- Does not buy rewards yet.

**Acknowledgements:** built on the Microbot client and its utilities (Rs2Bank, Rs2GrandExchange, Rs2Walker, LoginManager). Thanks to the Microbot team.
