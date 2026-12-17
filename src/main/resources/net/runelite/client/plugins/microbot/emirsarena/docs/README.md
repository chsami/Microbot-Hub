# Emir's Arena

Fast imbues. Ranked 1v1 duels at Emir's Arena are by far the quickest way to Arena Reward Points: a full set of imbues is an evening, not a week. The plugin queues, takes every offer, leaves the duel at once, and stops at your points goal. Short sessions by design; the goal is the stop, so set it to what the account needs and no more.

**Needs:** membership (ranked duels are members only).

**Setup:** start at the Grand Exchange (it banks, takes a charged ring of dueling and a ring of wealth, and teleports in) or standing at Emir's Arena. It detects which.

**Settings**
- Points goal: stop after gaining this many points this session (0 = no goal).
- Fight region: the game's preferred fight location (USA, UK, Australia, or leave as is). Checked once per session before the first Find.
- Wait limit (sec): how long to wait in staging for an opponent before signing up again.
- Points overlay: show points gained this session.
- Camp strolls: every 20-50 seconds while waiting, take a few steps inside a small area of the camp. Paused while an offer is handled.
- Idle fidgets: small, occasional actions while waiting for a match.
- Log out at goal: at the points goal, leave the groups, return to the GE if you started there, then log out.
- Run log: a plain text diary of each session in .runelite/emirs-logs (expected vs actual, no names).

**Known limits**
- Does not buy rewards yet.

**Acknowledgements:** built on the Microbot client and its utilities (Rs2Bank, Rs2GrandExchange, Rs2Walker, LoginManager). Thanks to the Microbot team.
