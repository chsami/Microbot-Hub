package net.runelite.client.plugins.microbot.accountstarter.sim;

import net.runelite.api.Experience;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.FocusPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.LoopRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.NeedResolver;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.RewardItem;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;

import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The game as the planner sees it: levels, items, the bank, task flags and the focus varbits, plus what each Decision
 * does to them. Strict on purpose: redoing finished work or starting a blocked tier throws {@link SimViolation}.
 * Simplifications (named so nobody trusts them): inventory space is unlimited, supplies are not used up, Harlan's
 * 30-minute cooldown and the Jon dialogue are not modelled, members rewards carry no items (ApTask has no p2p data).
 */
public final class SimWorld {
    public static final int COINS = 995;
    static final int LAMP_XP = 500;
    static final int FOOD = 315;

    /** The sim refused a Decision the real game would not allow (finished work redone, tier skipped, nothing to spend). */
    public static final class SimViolation extends AssertionError {
        public SimViolation(String m) {
            super(m);
        }
    }

    public final Map<Skill, Integer> xp = new EnumMap<>(Skill.class);
    public final Map<Skill, Integer> xpGained = new EnumMap<>(Skill.class);
    public final Map<Integer, Integer> inventory = new HashMap<>();
    public final Map<Integer, Integer> equipment = new HashMap<>();
    public final Map<Integer, Integer> bank = new HashMap<>();
    public final Map<ApTask, TaskState> tasks = new EnumMap<>(ApTask.class);
    public final Map<ApPath, TaskState> paths = new EnumMap<>(ApPath.class);
    public final Set<VoucherReward> vouchers = EnumSet.noneOf(VoucherReward.class);
    public final Set<ApTask> membersClaimed = EnumSet.noneOf(ApTask.class);
    public final Set<ApPath> pathsMembersClaimed = EnumSet.noneOf(ApPath.class);
    public Set<Skill> protectedSkills = Collections.emptySet();
    public boolean bankKnown = true;
    public boolean kit;
    public boolean members;
    public boolean membersWorld;
    public boolean participating = true;
    public boolean ironman;
    public boolean optInAllowed;
    public boolean mudfootToDo = true;
    /** The combat activity ran out of food: food needs a stock again. */
    public boolean wantsFood;
    /** Varbit 9324 (0 Combat, 1 Gatherer, 2047 none) and the two task-focus varbits. */
    public int pathFocus = 2047;
    public int combatFocus;
    public int gatherFocus;
    public long nowMs = 10 * 3_600_000L;
    public int jonVisits;
    public int bankVisits;
    public int focusClicks;
    public int foodRuns;

    public SimWorld() {
        for (Skill s : Skill.values()) xp.put(s, 0);
        xp.put(Skill.HITPOINTS, Experience.getXpForLevel(10));
        inventory.put(COINS, 25);
    }

    // ---- reading ----

    public int level(Skill s) {
        return Experience.getLevelForXp(xp.get(s));
    }

    public TaskState state(ApTask t) {
        return tasks.getOrDefault(t, TaskState.NOT_DONE);
    }

    public int owned(int id) {
        return inventory.getOrDefault(id, 0) + equipment.getOrDefault(id, 0) + bank.getOrDefault(id, 0);
    }

    public int coins() {
        return inventory.getOrDefault(COINS, 0) + (bankKnown ? bank.getOrDefault(COINS, 0) : 0);
    }

    public Progress progress() {
        return new Progress(new EnumMap<>(tasks), new EnumMap<>(paths), EnumSet.copyOf(vouchers), participating,
                Collections.emptySet(), ironman, EnumSet.copyOf(membersClaimed), EnumSet.copyOf(pathsMembersClaimed));
    }

    public AccountSnapshot snapshot() {
        Map<Skill, Integer> levels = new EnumMap<>(Skill.class);
        for (Skill s : Skill.values()) levels.put(s, level(s));
        return AccountSnapshot.builder().loggedIn(true).levels(levels).xp(new EnumMap<>(xp))
                .inventory(new HashMap<>(inventory)).equipment(new HashMap<>(equipment))
                // the real reader leaves the bank empty until it has been opened
                .bank(bankKnown ? new HashMap<>(bank) : new HashMap<>()).bankKnown(bankKnown)
                .freeSlots(Math.max(0, 28 - inventory.size())).coins(coins()).progress(progress())
                .members(members).membersWorld(membersWorld).starterKitClaimed(kit).mudfootToDo(mudfootToDo)
                .harlanReady(!mudfootToDo).shopsAllowed(true).optInAllowed(optInAllowed)
                .protectedSkills(protectedSkills).wantsFood(wantsFood)
                .gameFocus(FocusPlan.focused(pathFocus, combatFocus, gatherFocus)).build();
    }

    /** Everything a decision can change, so the runner can tell a decision that did nothing. */
    public String stateKey() {
        return tasks + "|" + paths + "|" + vouchers + "|" + membersClaimed + pathsMembersClaimed + "|" + new java.util.TreeMap<>(inventory)
                + "|" + new java.util.TreeMap<>(bank) + "|" + xp + "|" + kit + mudfootToDo + participating + bankKnown;
    }

    // ---- acting ----

    /** Applies the decision the way the game would. Terminal kinds (WAIT, DONE, STOP) change nothing. */
    public void apply(Decision d, Choices c, boolean questLampPicked) {
        switch (d.getKind()) {
            case DO_TASK: doTask(d.getTask(), c); break;
            case CLAIM_AT_JON: claimAtJon(); break;
            case STARTER_KIT: starterKit(); break;
            case USE_LAMP: useLamp(c, questLampPicked); break;
            case REDEEM_VOUCHER: redeem(d.getVoucher()); break;
            case DO_QUEST: doQuest(); break;
            default: break;
        }
    }

    private void doTask(ApTask t, Choices c) {
        if (state(t) != TaskState.NOT_DONE) throw new SimViolation("redid " + t + " (" + state(t) + ")");
        for (ApTask o : ApTask.values()) {
            if (o != t && !o.alternative() && o.skill() == t.skill() && o.target() < t.target() && state(o) == TaskState.NOT_DONE) {
                throw new SimViolation("started " + t + " while " + o + " is still open: the game opens one tier per skill");
            }
        }
        if (t.alternative()) throw new SimViolation("alternative paths are not simulated: " + t);
        if (FocusPlan.needed(t, pathFocus, combatFocus, gatherFocus)) {
            focusClicks++;
            pathFocus = t.path() == ApPath.COMBAT ? 0 : 1;
            if (t.path() == ApPath.COMBAT) combatFocus = t.focusIndex(); else gatherFocus = t.focusIndex();
        }
        supply(t, c);
        gain(t.skill(), Math.max(0, Experience.getXpForLevel(t.target()) - xp.get(t.skill())));
        if (t.fights()) gain(Skill.HITPOINTS, 100);
        // the side XP the game gives, only for what the user switched on
        if (t.fights() && c.isBury()) gain(Skill.PRAYER, 20);
        if (t.skill() == Skill.WOODCUTTING && c.isFires()) gain(Skill.FIREMAKING, 20);
        if (t.skill() == Skill.FISHING && c.isCook()) gain(Skill.COOKING, 20);
        tasks.put(t, TaskState.DONE_UNCLAIMED);
        for (ApPath p : new ApPath[]{ApPath.COMBAT, ApPath.GATHERER}) {
            if (!paths.containsKey(p) && ApTask.of(p).stream().allMatch(x -> state(x) != TaskState.NOT_DONE)) {
                paths.put(p, TaskState.DONE_UNCLAIMED);
            }
        }
        // the game moves the focus on to the path's next open task
        Optional<ApTask> next = ApTask.of(t.path()).stream().filter(x -> state(x) == TaskState.NOT_DONE)
                .min(Comparator.comparingInt(x -> Math.floorMod(x.focusIndex() - t.focusIndex() - 1, 99)));
        next.ifPresent(n -> {
            if (n.path() == ApPath.COMBAT) combatFocus = n.focusIndex(); else gatherFocus = n.focusIndex();
        });
    }

    /** The bank visit and the free or shop supplies a task starts with. */
    private void supply(ApTask t, Choices c) {
        AccountSnapshot s = snapshot();
        List<Need> needs = Needs.forTask(t, s);
        if (!bankKnown || Planner.bankTrip(t, needs, s, c)) {
            bankVisits++;
            bankKnown = true;
            for (Need n : needs) {
                int want = n.getQuantity() - n.getAnyOf().stream().mapToInt(id -> inventory.getOrDefault(id, 0)).sum();
                for (int id : n.getAnyOf()) {
                    if (want <= 0) break;
                    want -= move(bank, inventory, id, want);
                }
            }
            for (int id : LoopRules.gearPicks(t, snapshot(), c)) move(bank, equipment, id, 1);
        }
        AccountSnapshot now = snapshot();
        for (Need n : needs) {
            int have = n.getAnyOf().stream().mapToInt(now::carried).sum();
            if (have >= n.getMinimum() || n.getFree() == null) continue;
            switch (n.getFree()) {
                case CATCH_AND_COOK:
                    if (!NeedResolver.canCatchAndCook(now)) break;
                    add(inventory, FOOD, n.getQuantity());
                    foodRuns++;
                    gain(Skill.FISHING, 10);
                    gain(Skill.COOKING, 10);
                    break;
                case LOWE:
                case AUBURY: {
                    int price = Needs.shopPrice(n.getBuyItemId());
                    int qty = Math.min(n.getQuantity() - have, coins() / price);
                    if (qty > 0) {
                        add(inventory, COINS, -qty * price);
                        add(inventory, n.getBuyItemId(), qty);
                    }
                    break;
                }
                case HARLAN:
                    add(inventory, n.getBuyItemId(), n.getQuantity() - have);
                    break;
                default:
                    add(inventory, n.getBuyItemId(), 1);
                    break;
            }
        }
    }

    private void claimAtJon() {
        jonVisits++;
        if (!participating) {
            if (!optInAllowed) throw new SimViolation("rejoin without the setting");
            participating = true;
            return;
        }
        Set<Integer> banked = new java.util.HashSet<>();
        for (ApTask t : ApTask.values()) {
            if (state(t) == TaskState.DONE_UNCLAIMED) {
                tasks.put(t, TaskState.CLAIMED);
                for (RewardItem ri : t.f2pRewards()) {
                    add(inventory, ri.getItemId(), ri.getQuantity());
                    banked.add(ri.getItemId());
                }
            }
            if (members && membersWorld && state(t) != TaskState.NOT_DONE) membersClaimed.add(t);
        }
        for (ApPath p : ApPath.values()) {
            if (paths.get(p) == TaskState.DONE_UNCLAIMED) {
                paths.put(p, TaskState.CLAIMED);
                add(inventory, p == ApPath.GATHERER ? ApTask.LAMP_ID : ApTask.VOUCHER_ID, 1);
            }
            if (members && membersWorld && paths.getOrDefault(p, TaskState.NOT_DONE) != TaskState.NOT_DONE) pathsMembersClaimed.add(p);
        }
        // the visit banks what the rewards brought (lamps and the voucher stay in hand); the bank is open, so it is known
        bankKnown = true;
        for (int id : banked) move(inventory, bank, id, inventory.getOrDefault(id, 0));
    }

    private void starterKit() {
        if (kit) throw new SimViolation("starter kit claimed twice");
        kit = true;
        add(inventory, 1277, 1);
        add(inventory, 1171, 1);
    }

    private void useLamp(Choices c, boolean questLampPicked) {
        Map<Skill, Integer> levels = new EnumMap<>(Skill.class);
        for (Skill s : Skill.values()) levels.put(s, level(s));
        Optional<Skill> g = Planner.lampSkill(c, levels);
        if (g.isPresent() && inventory.getOrDefault(ApTask.LAMP_ID, 0) > 0) {
            add(inventory, ApTask.LAMP_ID, -1);
            gain(g.get(), LAMP_XP);
            return;
        }
        int n = inventory.getOrDefault(ApTask.QUEST_LAMP_ID, 0);
        Optional<Skill> q = Planner.questLampSkill(c, levels);
        if (n == 0 || !(q.isPresent() || questLampPicked)) throw new SimViolation("used a lamp with nothing to spend it on");
        add(inventory, ApTask.QUEST_LAMP_ID, -n);
        gain(q.orElse(Skill.ATTACK), LAMP_XP * n);
    }

    private void redeem(VoucherReward v) {
        if (owned(ApTask.VOUCHER_ID) == 0) throw new SimViolation("redeemed without a voucher");
        if (!vouchers.add(v)) throw new SimViolation("redeemed " + v + " twice");
        for (RewardItem ri : v.rewards()) add(bank, ri.getItemId(), ri.getQuantity());
        if (vouchers.size() == VoucherReward.values().length) {
            add(inventory, ApTask.VOUCHER_ID, -inventory.getOrDefault(ApTask.VOUCHER_ID, 0));
            add(bank, ApTask.VOUCHER_ID, -bank.getOrDefault(ApTask.VOUCHER_ID, 0));
        }
    }

    private void doQuest() {
        if (!mudfootToDo) throw new SimViolation("quest done twice");
        mudfootToDo = false;
        gain(Skill.RANGED, 200);
        gain(Skill.MAGIC, 200);
        gain(Skill.HITPOINTS, 100);
        add(inventory, 841, 1);
        add(inventory, 882, 100);
        add(inventory, 1379, 1);
        add(inventory, 556, 100);
        add(inventory, 558, 100);
        add(inventory, COINS, 500);
        add(inventory, ApTask.QUEST_LAMP_ID, 2);
    }

    private void gain(Skill s, int amount) {
        if (amount <= 0) return;
        xp.merge(s, amount, Integer::sum);
        xpGained.merge(s, amount, Integer::sum);
    }

    private static void add(Map<Integer, Integer> m, int id, int n) {
        int v = m.getOrDefault(id, 0) + n;
        if (v <= 0) m.remove(id); else m.put(id, v);
    }

    private static int move(Map<Integer, Integer> from, Map<Integer, Integer> to, int id, int n) {
        int got = Math.min(n, from.getOrDefault(id, 0));
        if (got <= 0) return 0;
        add(from, id, -got);
        add(to, id, got);
        return got;
    }
}
