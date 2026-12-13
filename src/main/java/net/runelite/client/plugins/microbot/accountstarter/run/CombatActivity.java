package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.Collections;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.AttackerRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.Habits;
import net.runelite.client.plugins.microbot.accountstarter.logic.LootRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.NeedResolver;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spots;
import net.runelite.client.plugins.microbot.accountstarter.logic.XpGuard;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

@Slf4j
public final class CombatActivity extends WalkingActivity {
    public enum OutOfFood { BANK, FOOD_RUN, REST }

    public static final String OUT_OF_FOOD = "out of food";

    private static final long REST_MS = 6 * 60_000L;
    private static final long SHUFFLE_MIN_MS = 60_000;
    private static final long SHUFFLE_SPAN_MS = 60_000;
    private static final double NEARLY_DEAD_PERCENT = 34;
    private static final long SEARCH_MS = 10_000;
    /** A drop lands 5 ticks after death (goblins 6), on the death tile. */
    private static final long LOOT_MS = 4_800;
    private static final long LOST_MS = 3_000;
    private static final long MAX_FIGHT_MS = 90_000;
    private static final int MAX_REPICKS = 3;
    private static final int MAX_FAILURES = 5;
    private static final int MAX_BANK_VISITS = 8;
    private static final int MAX_LOOT_PICKS = 6;
    private static final int LOOT_REACH = 2;
    private static final String OUT_OF_ARROWS = "out of arrows";
    /** Own arrows land under the target where each one hit: looted this far from the kill tile. */
    private static final int ARROW_REACH = 8;
    private static final int BUSY_GAP_MIN_MS = 450;
    private static final int BUSY_GAP_SPAN_MS = 350;
    /** Per-activity chance to right-click bones buried under a multi-item pile; usually left-click top-of-pile only. */
    private static final double BONE_RC_MIN = 0.10;
    private static final double BONE_RC_SPAN = 0.12;
    private static final int BONE_BATCH_MIN = 3;
    private static final int BONE_BATCH_SPAN = 4;
    private static final int TICK_MS = 600;
    private static final int PICK_AMONG = 3;
    private static final int FIGHT_CASTS = 10;
    private static final Set<Integer> REAL_ARROWS = Set.of(ItemID.BRONZE_ARROW, ItemID.IRON_ARROW);
    private static final Set<Integer> TRAINING_ARROWS = Set.of(GearPlan.TRAINING_ARROWS);
    private static final Set<Integer> ARROWS = Set.of(ItemID.BRONZE_ARROW, ItemID.IRON_ARROW, GearPlan.TRAINING_ARROWS);

    private final ApTask task;
    private final Skill skill;
    private Action style;
    private boolean styleChosen;
    private final Choices choices;
    private final Supplier<AccountSnapshot> snapshots;
    private final ApPace pace;
    private final Random random;
    private final Habits habits;
    private double eatPoint;
    private int buryAt;
    private boolean buryingBatch;
    private final double boneRightClickChance;
    private final long spotSeed;
    private final AtomicReference<String> sessionSpot;

    private Kit kit;
    /** One kit for the whole activity: what it learned at one bank visit (a short top-up) must reach the next. */
    private final Kit supplyKit;
    private boolean styleSet;
    private int bankVisits;
    private boolean fled;
    private Spot spot;
    private List<Spot> spotChoices = List.of();
    private final Set<String> triedSpots = new HashSet<>();
    private final Set<Integer> refused = new HashSet<>();
    private int repicks;
    private long searchStart;
    private int lastLevel = -1;
    private long reachedAt;
    private Rs2NpcModel target;
    private long lastBusyAt;
    private long fightSince;
    private long lastAttackAt;
    private WorldPoint killTile;
    private WorldPoint lastTargetTile;
    private final Set<WorldPoint> fightTiles = new HashSet<>();
    private final Set<WorldPoint> lootTiles = new HashSet<>();
    private final boolean pickUpArrows;
    private long lootUntil;
    private int lootPicks;
    private final Set<Long> lootSeen = new HashSet<>();
    private int failures;
    private int ammoFails;
    private int eatFails;
    private boolean breaksLocked;
    private volatile boolean aborted;
    private long restUntil;
    private long nextShuffleAt;

    public CombatActivity(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random,
                          Habits habits, long spotSeed, AtomicReference<String> sessionSpot, boolean pickUpArrows) {
        this.pickUpArrows = pickUpArrows;
        if (!task.fights()) {
            throw new IllegalArgumentException("CombatActivity cannot run " + task);
        }
        this.task = task;
        this.skill = task.skill();
        this.choices = choices;
        this.snapshots = snapshots;
        this.pace = pace;
        this.random = random;
        this.habits = habits;
        this.spotSeed = spotSeed;
        this.sessionSpot = sessionSpot;
        this.supplyKit = newKit();
        this.kit = supplyKit;
        this.buryAt = BONE_BATCH_MIN + random.nextInt(BONE_BATCH_SPAN);
        this.boneRightClickChance = BONE_RC_MIN + random.nextDouble() * BONE_RC_SPAN;
    }

    @Override
    public String describe() {
        return "Training " + skill.getName() + " to " + task.target();
    }

    @Override
    public Outcome tick(AccountSnapshot s) {
        Outcome o = run(s);
        // anything but CONTINUE can end this activity without abort() being called
        lockBreaks(target != null && o.getKind() == Outcome.Kind.CONTINUE);
        return o;
    }

    private Outcome run(AccountSnapshot s) {
        if (s.getProgress().of(task) != TaskState.NOT_DONE) {
            return Outcome.done(task.name() + " marked complete");
        }
        int level = s.getLevels().getOrDefault(skill, 1);
        if (lastLevel < 0) lastLevel = level;
        if (level > lastLevel) {
            lastLevel = level;
            return Outcome.natural(skill.getName() + " level " + level);
        }
        long now = System.currentTimeMillis();
        if (unmarkedTooLong(level, task.target(), now)) {
            return Outcome.parked(GatherActivity.UNMARKED);
        }
        if (!styleChosen) {
            style = XpGuard.styleFor(skill, level, choices.getProtectedSkills()).orElse(null);
            styleChosen = true;
        }
        if (style == null || choices.getProtectedSkills().contains(skill)) {
            return Outcome.unavailable("no combat style trains " + skill.getName() + " without a protected skill");
        }
        if (kit != null) {
            Outcome o = whileWalking(null, () -> kit.prepare(Needs.forTask(task, s), keep(s)));
            if (o.getKind() != Outcome.Kind.DONE) return o;
            kit = null;
            spot = null;
            styleSet = false;
            if (fled && lowHp() && food() == 0) startRest(now);
            fled = false;
        }
        // food before the level-up message: reading it can take seconds
        if (restUntil == 0 && lowHp()) {
            Outcome o = eatOrFlee(s, now);
            if (o != null) return o;
        }
        if (Rs2Dialogue.hasContinue()) {
            Global.sleep((int) pace.levelUpMs(random, habits.getGlanceAfterLevel()));
            Rs2Dialogue.clickContinue();
            return Outcome.cont();
        }
        if (restUntil > 0) return rest(now);
        if (!styleSet) {
            // a bow's styles read the same without ammo, but an attack without it does nothing
            if (skill == Skill.RANGED && wieldArrows(s)) return Outcome.cont();
            String why = CombatStyle.ensure(style, choices.getProtectedSkills(), spell(s));
            if (why != null) return Outcome.parked(why);
            styleSet = true;
        }
        if (target != null) {
            Outcome o = fighting(s, now);
            if (o != null) return o;
        }
        if (lootUntil > now) {
            if (loot(s)) return Outcome.cont();
        } else {
            lootSeen.clear();
        }
        if (busy()) return Outcome.cont();
        if (buryNow(s)) return bury(s);
        if (skill == Skill.RANGED && wieldArrows(s)) return Outcome.cont();
        if (s.getFreeSlots() == 0) return bank(s);
        Outcome supplies = supplies(s);
        if (supplies != null) return supplies;
        return attack(s, now);
    }

    boolean unmarkedTooLong(int level, int target, long now) {
        if (level < target) {
            reachedAt = 0;
            return false;
        }
        if (reachedAt == 0) reachedAt = now;
        return now - reachedAt > GatherActivity.UNMARKED_MS;
    }

    @Override
    public void abort() {
        // shutdown() aborts from the Swing thread while a tick may still be running
        aborted = true;
        lockBreaks(false);
        super.abort();
    }

    /** A break mid-fight would leave the player standing there being hit, with nobody eating. */
    private synchronized void lockBreaks(boolean lock) {
        if (aborted) lock = false;
        if (lock == breaksLocked) return;
        breaksLocked = lock;
        if (lock) BreakLock.lock();
        else BreakLock.unlock();
    }

    private Outcome fighting(AccountSnapshot s, long now) {
        // runes running out mid-fight clears autocast and the staff falls back to a melee style
        if (!CombatStyle.activeSafe(style, choices.getProtectedSkills())) {
            target = null;
            stopAttacking();
            if (skill == Skill.MAGIC && casts(s, s.getInventory()) == 0) {
                Outcome o = supplies(s);
                if (o != null) return o;
            }
            return Outcome.parked("the combat style left " + style + " mid-fight; stopped attacking");
        }
        if (skill == Skill.RANGED && quiverEmpty(s.getEquipment())) {
            // arrows in the bag do not fire: the attack stops until they are in the quiver
            if (wieldArrows(s)) return Outcome.cont();
            target = null;
            stopAttacking();
            return Outcome.missing(OUT_OF_ARROWS);
        }
        WorldPoint at = target.getWorldLocation();
        if (at != null) {
            lastTargetTile = at;
            fightTiles.add(at);
        }
        // a killed NPC often despawns before it ever reports dead
        int idx = target.getIndex();
        boolean gone = Microbot.getRs2NpcCache().query().fromWorldView().where(n -> n.getIndex() == idx).firstOnClientThread() == null;
        if (gone || target.isDead() || target.getHealthRatio() == 0) {
            killTile = lastTargetTile;
            lootTiles.clear();
            lootTiles.addAll(fightTiles);
            lootUntil = expectsLoot(choices, skill, pickUpArrows, spot) ? now + LOOT_MS : 0;
            lootPicks = 0;
            target = null;
            failures = 0;
            repicks = 0;
            triedSpots.clear();
            AntiBan.afterAction();
            return Outcome.cont();
        }
        if (now - fightSince > MAX_FIGHT_MS) {
            // a stuck "can't reach" can keep the player interacting forever
            refused.add(target.getIndex());
            target = null;
            return fail("a fight ran past " + MAX_FIGHT_MS / 1000 + " s");
        }
        Rs2NpcModel other = Attackers.onUs(target.getIndex());
        if (other != null && (spot == null || !spot.getTargets().contains(other.getName()))
                && !AttackerRules.fightBack(other.getName(), other.getCombatLevel())) {
            target = null;
            return escape(other);
        }
        if (busy() || target.isInteractingWithPlayer()) {
            lastBusyAt = now;
            // only a fight that is really on: both sides on each other, nobody else on us, not looting, not low
            if (!lowHp() && other == null && lootUntil <= now && target.isInteractingWithPlayer()
                    && Attackers.engaged(target)) {
                AntiBan.fighting();
            }
            return Outcome.cont();
        }
        if (now - lastBusyAt > LOST_MS) {
            refused.add(target.getIndex());
            target = null;
        }
        return Outcome.cont();
    }

    private Outcome attack(AccountSnapshot s, long now) {
        if (Rs2Inventory.isItemSelected()) Rs2Inventory.deselect();
        if (spot == null) {
            spotChoices = Spots.usable(task, s.getLevels(), false, Needs.edible(s));
            String stay = sessionSpot.get();
            spot = spotChoices.stream().filter(sp -> sp.getName().equals(stay) && !triedSpots.contains(stay)).findFirst()
                    .orElseGet(() -> {
                        Spot here = GatherActivity.standingIn(spotChoices, s.getLocation(), triedSpots);
                        return here != null ? here : GatherActivity.pickSpot(spotChoices, spotSeed, random, triedSpots);
                    });
            if (spot == null) {
                // the level's spots are busy: any safe spot of the skill beats parking
                spotChoices = Spots.usable(task, s.getLevels(), false, Needs.edible(s), false);
                spot = GatherActivity.pickSpot(spotChoices, spotSeed, random, triedSpots);
            }
            if (spot != null && stay == null) sessionSpot.set(spot.getName());
            refused.clear();
            searchStart = 0;
            if (spot == null) return Outcome.parked("no " + skill.getName() + " spot has anything to fight");
            log.info("Account Starter: fighting at {}", spot.getName());
        }
        Rs2NpcModel attacker = Attackers.onUs(-1);
        if (attacker != null && !spot.getTargets().contains(attacker.getName())
                && !AttackerRules.fightBack(attacker.getName(), attacker.getCombatLevel())) {
            return escape(attacker);
        }
        Set<WorldPoint> reach = Reach.tiles();
        boolean far = s.getLocation().distanceTo2D(spot.getCenter()) > spot.getRadius() + 2;
        Rs2NpcModel npc = attacker;
        if (npc == null) {
            List<Rs2NpcModel> free = freeTargets(spot.getRadius() + 4, reach);
            if (!far && leaveCrowd(free.size())) return Outcome.cont();
            npc = free.isEmpty() ? null : free.get(random.nextInt(Math.min(PICK_AMONG, free.size())));
        }
        if (npc != null) {
            Rs2NpcModel picked = npc;
            String npcName = npc.getName();
            if (!CombatStyle.activeSafe(style, choices.getProtectedSkills())) {
                return Outcome.parked("the combat style no longer matches " + style + "; not attacking");
            }
            Global.sleep((int) pace.reactionMs(random));
            // another player can take it during the reaction delay
            if (!stillAvailable(npc)) {
                return Outcome.cont();
            }
            int dist = s.getLocation().distanceTo2D(npc.getWorldLocation());
            lastAttackAt = System.currentTimeMillis();
            boolean ok = HumanClick.npc(npc, "Attack") && Global.sleepUntil(
                    () -> picked.isInteractingWithPlayer() || Rs2Player.getInteracting() != null,
                    Math.min(8000, 1800 + 600 * dist));
            searchStart = 0;
            if (ok) {
                target = npc;
                fightTiles.clear();
                lastBusyAt = System.currentTimeMillis();
                fightSince = lastBusyAt;
                return Outcome.cont();
            }
            if (!stillAvailable(npc)) {
                return Outcome.cont();
            }
            refused.add(npc.getIndex());
            return fail("the " + npcName + " did not fight back");
        }
        // the pen and the field are fenced: standing by them outside is not being there
        boolean outside = !reach.contains(spot.getCenter());
        if (far || outside) {
            return walk(spot.getCenter(), 2, outside ? 0 : spot.getRadius(), spot.getName());
        }
        if (searchStart == 0) {
            searchStart = now;
            return Outcome.cont();
        }
        if (now - searchStart < SEARCH_MS) return Outcome.cont();
        triedSpots.add(spot.getName());
        spot = null;
        if (++repicks > MAX_REPICKS) {
            return Outcome.parked("found nothing to fight at " + String.join(", ", triedSpots));
        }
        return Outcome.cont();
    }

    private static boolean stillAvailable(Rs2NpcModel npc) {
        return Microbot.getClientThread().runOnClientThreadOptional(
                () -> stillAvailable(npc.getNpc(), Microbot.getClient().getLocalPlayer())).orElse(false);
    }

    /** The same live NPC in our world view, not dead, and not taken by another player or actor. */
    static boolean stillAvailable(NPC npc, Player me) {
        if (npc == null || me == null || me.getWorldView() == null || npc.getWorldView() != me.getWorldView()
                || me.getWorldView().npcs().byIndex(npc.getIndex()) != npc) {
            return false;
        }
        if (npc.isDead() || npc.getHealthRatio() == 0) {
            return false;
        }
        // our own interaction is not checked: a stuck "can't reach" fight leaves it on the old NPC, and the click retargets
        Actor theirs = npc.getInteracting();
        if (theirs != null && theirs != me) {
            return false;
        }
        for (Player p : me.getWorldView().players()) {
            if (p != me && p.getInteracting() == npc) {
                return false;
            }
        }
        return me.getInteracting() == npc || theirs == me || npc.getHealthRatio() == -1;
    }

    private List<Rs2NpcModel> freeTargets(int within, Set<WorldPoint> reach) {
        WorldPoint me = Rs2Player.getWorldLocation();
        if (me == null) return List.of();
        Set<Actor> others = othersTargets();
        WorldPoint centre = me.distanceTo(spot.getCenter()) <= spot.getRadius() + 8 ? me : spot.getCenter();
        return Microbot.getRs2NpcCache().query().fromWorldView()
                .withNames(spot.getTargets().toArray(new String[0]))
                .within(centre, Math.max(within, 10))
                .where(n -> !refused.contains(n.getIndex()) && notTaken(n, others) && reach.contains(n.getWorldLocation()))
                .toListOnClientThread().stream()
                // a live position read per comparison moves mid-sort and breaks TimSort's contract (live 2026-12-08):
                // read each distance once, then sort
                .map(n -> {
                    WorldPoint at = n.getWorldLocation();
                    return new java.util.AbstractMap.SimpleImmutableEntry<>(n, at == null ? Integer.MAX_VALUE : at.distanceTo(me));
                })
                .sorted(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());
    }

    private boolean leaveCrowd(int freeTargets) {
        if (spot.getName().equals(sessionSpot.get())) return false;
        boolean another = spotChoices.stream().anyMatch(o -> !o.getName().equals(spot.getName()) && !triedSpots.contains(o.getName()));
        if (!another) return false;
        int players = playersNear(spot.getCenter(), spot.getRadius() + 4);
        if (!Spots.crowded(players, freeTargets)) return false;
        log.info("Account Starter: {} is crowded ({} players, {} free targets); moving on", spot.getName(), players, freeTargets);
        triedSpots.add(spot.getName());
        spot = null;
        return true;
    }

    private static int playersNear(WorldPoint at, int r) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me = Microbot.getClient().getLocalPlayer();
            int n = 0;
            for (Player p : Microbot.getClient().getTopLevelWorldView().players()) {
                if (p != me && p.getWorldLocation().distanceTo(at) <= r) n++;
            }
            return n;
        }).orElse(0);
    }

    /** A health bar means it was hit recently: someone is fighting it between hits. */
    private static boolean notTaken(Rs2NpcModel n, Set<Actor> othersTargets) {
        if (n.isDead() || n.getHealthRatio() == 0) return false;
        if (othersTargets.contains(n.getNpc())) return false;
        Actor with = n.getInteracting();
        Player me = Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().getLocalPlayer()).orElse(null);
        if (with == null || me == null) return with == null && n.getHealthRatio() == -1;
        return with == me;
    }

    private static Set<Actor> othersTargets() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Player me = Microbot.getClient().getLocalPlayer();
            Set<Actor> targets = new HashSet<>();
            for (Player p : Microbot.getClient().getTopLevelWorldView().players()) {
                if (p != me && p.getInteracting() != null) targets.add(p.getInteracting());
            }
            return targets;
        }).orElse(Collections.emptySet());
    }

    private Outcome escape(Rs2NpcModel from) {
        String name = from.getName();
        log.info("Account Starter: combat: walking away from a level {} {}", from.getCombatLevel(), name);
        whileWalking("away from the " + name, () -> Attackers.escape(from, pace, random));
        return fail("a " + name + " kept attacking");
    }

    private boolean busy() {
        return Rs2Player.isAnimating(BUSY_GAP_MIN_MS + random.nextInt(BUSY_GAP_SPAN_MS))
                || Rs2Player.isMoving() || Rs2Player.getInteracting() != null;
    }

    private boolean lowHp() {
        int max = Rs2Player.getRealSkillLevel(Skill.HITPOINTS);
        if (max <= 0) return false;
        double hp = (double) Rs2Player.getBoostedSkillLevel(Skill.HITPOINTS) / max;
        if (eatPoint == 0 || hp > eatPoint + 0.2) eatPoint = habits.getEatAtFraction() + random.nextGaussian() * 0.04;
        return hp <= eatPoint;
    }

    public static OutOfFood outOfFood(boolean bankKnown, boolean foodBanked, boolean catchAllowed) {
        if (!bankKnown || foodBanked) return OutOfFood.BANK;
        return catchAllowed ? OutOfFood.FOOD_RUN : OutOfFood.REST;
    }

    private Outcome eatOrFlee(AccountSnapshot s, long now) {
        int food = food();
        if (food == 0) {
            if (task.target() <= 5 && target != null && Rs2Player.getBoostedSkillLevel(Skill.HITPOINTS) > 2) {
                double hp = target.getHealthPercentage();
                if (hp > 0 && hp <= NEARLY_DEAD_PERCENT) return null;
            }
            boolean banked = Needs.FOOD.stream().anyMatch(id -> s.getBank().getOrDefault(id, 0) > 0
                    || s.getNotedInventory().getOrDefault(id, 0) > 0);
            switch (outOfFood(s.isBankKnown(), banked, NeedResolver.canCatchAndCook(s))) {
                case BANK: {
                    Outcome parked = flee(OUT_OF_FOOD);
                    return parked != null ? parked : Outcome.outOfFood(OUT_OF_FOOD, false);
                }
                case FOOD_RUN:
                    log.info("Account Starter: out of food; catching and cooking more");
                    target = null;
                    stopAttacking();
                    return Outcome.outOfFood(OUT_OF_FOOD, true);
                default:
                    log.info("Account Starter: no food and none can be made; resting");
                    startRest(now);
                    return Outcome.cont();
            }
        }
        // the server drops an inventory click made in the same tick as an attack
        if (now - lastAttackAt < TICK_MS) return Outcome.cont();
        // HP can hide the heal when a hit lands the same tick; the food leaving the bag cannot
        int before = Rs2Inventory.itemQuantity(food);
        Global.sleep((int) pace.reactionMs(random));
        if (!Rs2Inventory.interact(food, "Eat")
                || !Global.sleepUntil(() -> eaten(before, Rs2Inventory.itemQuantity(food)), 2400)) {
            log.info("Account Starter: combat: could not eat");
            if (++eatFails < MAX_FAILURES) return Outcome.cont();
            flee("could not eat");
            return Outcome.parked("could not eat " + MAX_FAILURES + " times");
        }
        eatFails = 0;
        return Outcome.cont();
    }

    /** Null once at the bank with the kit rearmed; a park once the bank-visit budget is spent (still walked to safety). */
    private Outcome flee(String why) {
        log.info("Account Starter: {}; leaving the fight", why);
        target = null;
        fled = true;
        whileWalking("the bank", () -> {
            BankLocation bank = Kit.bankFor(Rs2Player.getWorldLocation());
            return bank != null ? Rs2Bank.walkToBank(bank) : Rs2Bank.walkToBank();
        });
        // a flee is a bank visit too: without the cap here, fight -> flee -> rearm looped forever
        String spent = bankVisitsSpent(++bankVisits, task, why);
        if (spent != null) return Outcome.parked(spent);
        kit = rearmedKit();
        return null;
    }

    static String bankVisitsSpent(int visits, ApTask task, String why) {
        if (visits <= MAX_BANK_VISITS) return null;
        return "left the fight for the bank " + MAX_BANK_VISITS + " times without finishing " + task.name() + " (last: " + why
                + "); bank more food or lower the target";
    }

    /** Only a drop in the food's count proves the eat; HP misses it when a hit lands the same tick. */
    static boolean eaten(int foodBefore, int foodNow) {
        return foodNow < foodBefore;
    }

    /** Nothing the bow fires is worn, whatever the bag holds. */
    static boolean quiverEmpty(Map<Integer, Integer> equipment) {
        return ownArrows(equipment).stream().noneMatch(equipment::containsKey);
    }

    private void startRest(long now) {
        log.info("Account Starter: no food to be had; resting until Hitpoints recover");
        target = null;
        stopAttacking();
        restUntil = now + REST_MS;
        nextShuffleAt = 0;
    }

    private Outcome rest(long now) {
        int max = Rs2Player.getRealSkillLevel(Skill.HITPOINTS);
        if (Rs2Player.getBoostedSkillLevel(Skill.HITPOINTS) >= Math.ceil(max * (habits.getEatAtFraction() + habits.getRestMargin()))) {
            log.info("Account Starter: rested; back to the fight");
            restUntil = 0;
            spot = null;
            return Outcome.cont();
        }
        if (now > restUntil) return Outcome.parked("no food and HP not recovering");
        Rs2NpcModel on = Attackers.onUs(-1);
        if (on != null) {
            whileWalking("away from the " + on.getName(), () -> Attackers.escape(on, pace, random));
            return Outcome.cont();
        }
        if (now < nextShuffleAt) return Outcome.cont();
        // a small move also keeps the stuck watchdog from reading the rest as a hang
        nextShuffleAt = now + SHUFFLE_MIN_MS + (long) (random.nextDouble() * SHUFFLE_SPAN_MS);
        WorldPoint me = Rs2Player.getWorldLocation();
        if (me == null) return Outcome.cont();
        int dx = random.nextInt(3) - 1;
        int dy = random.nextInt(3) - 1;
        if (dx == 0 && dy == 0) dx = random.nextBoolean() ? 1 : -1;
        WorldPoint p = me.dx(dx).dy(dy);
        if (Rs2Tile.isWalkable(p)) {
            Global.sleep((int) pace.reactionMs(random));
            Rs2Walker.walkFastCanvas(p);
        }
        return Outcome.cont();
    }

    /** A walk click cancels the attack. */
    private void stopAttacking() {
        WorldPoint me = Rs2Player.getWorldLocation();
        if (me == null) return;
        List<int[]> offsets = new ArrayList<>(List.of(new int[]{1, 0}, new int[]{-1, 0}, new int[]{0, 1}, new int[]{0, -1},
                new int[]{1, 1}, new int[]{-1, -1}, new int[]{1, -1}, new int[]{-1, 1}));
        Collections.shuffle(offsets, random);
        for (int[] o : offsets) {
            WorldPoint p = me.dx(o[0]).dy(o[1]);
            if (Rs2Tile.isWalkable(p)) {
                Rs2Walker.walkFastCanvas(p);
                Global.sleepUntil(() -> Rs2Player.getInteracting() == null, 1800);
                return;
            }
        }
    }

    private static int food() {
        return Rs2Inventory.items().filter(i -> !i.isNoted() && Needs.FOOD.contains(i.getId())).map(Rs2ItemModel::getId)
                .findFirst().orElse(0);
    }

    private boolean loot(AccountSnapshot s) {
        if (killTile == null || lootPicks >= MAX_LOOT_PICKS) {
            lootUntil = 0;
            return false;
        }
        Set<Integer> own = ownArrows(s);
        Set<WorldPoint> fought = new HashSet<>(lootTiles);
        WorldPoint kill = killTile;
        Set<WorldPoint> reach = Reach.tiles();
        // own kills and arrows read OWNERSHIP_SELF; public piles do not
        List<Rs2TileItemModel> here = Microbot.getRs2TileItemCache().query().fromWorldView()
                .where(i -> i.isOwned() && i.getWorldLocation() != null && reach.contains(i.getWorldLocation())
                        && lootTile(i.getId(), i.getWorldLocation(), kill, own, fought))
                .toListOnClientThread();
        if (here.isEmpty()) return true;
        Rs2TileItemModel item = null;
        boolean moreWanted = false;
        for (Rs2TileItemModel i : here) {
            long key = lootKey(i.getId(), i.getWorldLocation());
            if (lootSeen.contains(key)) continue;
            if (!fits(i, s) || !LootRules.take(i.getId(), i.getQuantity(), choices,
                    own.contains(i.getId())) || i.isMembers()) {
                lootSeen.add(key);
                continue;
            }
            if (item == null) {
                lootSeen.add(key);
                if (LootRules.BONES.contains(i.getId()) && random.nextDouble() < habits.getLootSkip()) continue;
                item = i;
            } else {
                moreWanted = true;
                break;
            }
        }
        if (item == null) {
            if (lootPicks == 0) return true;
            lootUntil = 0;
            return false;
        }
        lootPicks++;
        int id = item.getId();
        boolean isBone = LootRules.BONES.contains(id);
        boolean allowRightClick = !isBone || random.nextDouble() < boneRightClickChance;
        // Skip hovering multi-item piles (e.g. Raw chicken + Feather + Bones) when we only want a clean left-click
        if (isBone && !allowRightClick && item.getWorldLocation() != null && pileCount(item.getWorldLocation()) > 1) {
            if (!moreWanted) {
                lootUntil = 0;
                return false;
            }
            return true;
        }
        int before = Rs2Inventory.itemQuantity(id);
        Global.sleep((int) pace.reactionMs(random));
        if (HumanClick.groundItem(item, "Take", allowRightClick)) {
            Global.sleepUntil(() -> Rs2Inventory.itemQuantity(id) > before, 3000);
        }
        if (!moreWanted && !own.contains(id)) {
            lootUntil = 0;
            return false;
        }
        return true;
    }

    private static int pileCount(WorldPoint tile) {
        return Microbot.getRs2TileItemCache().query().fromWorldView()
                .where(i -> tile.equals(i.getWorldLocation()))
                .toListOnClientThread().size();
    }

    /** True when the current kill could drop something we actually want to wait for. */
    static boolean expectsLoot(Choices c, Skill skill, boolean pickUpArrows, Spot spot) {
        if (c.isBury() && XpGuard.allowed(Action.BURY, c.getProtectedSkills())) return true;
        if (skill == Skill.RANGED && pickUpArrows) return true;
        if (spot == null) return false;
        // Chickens and cows never drop coins or runes; other targets (e.g. goblins) can
        return spot.getTargets().stream().anyMatch(t -> !t.equalsIgnoreCase("Chicken")
                && !t.equalsIgnoreCase("Cow") && !t.equalsIgnoreCase("Cow calf"));
    }

    /** getHash() is the scene node's, shared by a whole pile, so it cannot key one item. */
    public static long lootKey(int itemId, WorldPoint at) {
        return ((long) itemId << 32) | (at.hashCode() & 0xffffffffL);
    }

    public static boolean lootTile(int itemId, WorldPoint at, WorldPoint kill, Set<Integer> ownArrows, Set<WorldPoint> fought) {
        int d = at.distanceTo(kill);
        return d <= LOOT_REACH || (ownArrows.contains(itemId) && d <= ARROW_REACH && fought.contains(at));
    }

    private static boolean fits(Rs2TileItemModel i, AccountSnapshot s) {
        return s.getFreeSlots() > 0 || (i.isStackable() && s.getInventory().containsKey(i.getId()));
    }

    private boolean buryNow(AccountSnapshot s) {
        if (!choices.isBury() || !XpGuard.allowed(Action.BURY, choices.getProtectedSkills())) return false;
        int bones = s.getInventory().entrySet().stream().filter(e -> LootRules.BONES.contains(e.getKey())).mapToInt(Map.Entry::getValue).sum();
        if (bones == 0) {
            buryingBatch = false;
            return false;
        }
        if (buryingBatch || bones >= buryAt || s.getFreeSlots() < 3) {
            buryingBatch = true;
            return true;
        }
        return false;
    }

    private Outcome bury(AccountSnapshot s) {
        int id = s.getInventory().keySet().stream().filter(LootRules.BONES::contains).findFirst().orElse(0);
        int before = Rs2Inventory.itemQuantity(id);
        Global.sleep((int) pace.reactionMs(random));
        if (!Rs2Inventory.interact(id, "Bury") || !Global.sleepUntil(() -> Rs2Inventory.itemQuantity(id) < before, 2400)) {
            return fail("could not bury the bones");
        }
        int totalLeft = LootRules.BONES.stream().mapToInt(Rs2Inventory::itemQuantity).sum();
        if (totalLeft <= 0) {
            buryingBatch = false;
            buryAt = BONE_BATCH_MIN + random.nextInt(BONE_BATCH_SPAN);
        }
        return Outcome.cont();
    }

    private boolean wieldArrows(AccountSnapshot s) {
        int worn = wornArrow(s);
        Set<Integer> fires = ammoFor(s);
        int carried = s.getInventory().keySet().stream().filter(id -> worn == 0 ? fires.contains(id) : id == worn)
                .findFirst().orElse(0);
        if (carried == 0 || ammoFails >= MAX_FAILURES) return false;
        Global.sleep((int) pace.reactionMs(random));
        // Rs2Inventory.wield skips an id already worn, so picked-up arrows would never rejoin the quiver
        if (Rs2Inventory.interact(carried, "Wield") && Global.sleepUntil(() -> !Rs2Inventory.hasItem(carried), 2000)) {
            ammoFails = 0;
        } else {
            ammoFails++;
        }
        return true;
    }

    private static int wornArrow(AccountSnapshot s) {
        Set<Integer> fires = ammoFor(s);
        return s.getEquipment().keySet().stream().filter(fires::contains).findFirst().orElse(0);
    }

    private Set<Integer> ownArrows(AccountSnapshot s) {
        return skill == Skill.RANGED && pickUpArrows ? ownArrows(s.getEquipment()) : Collections.emptySet();
    }

    /** The training bow fires only training arrows. */
    public static Set<Integer> ownArrows(Map<Integer, Integer> equipment) {
        return equipment.containsKey(GearPlan.TRAINING_BOW) ? TRAINING_ARROWS : REAL_ARROWS;
    }

    private static Set<Integer> ammoFor(AccountSnapshot s) {
        return ownArrows(s.getEquipment());
    }

    private Outcome supplies(AccountSnapshot s) {
        if (skill == Skill.RANGED) {
            if (wornArrow(s) != 0) return null;
            Set<Integer> fires = ammoFor(s);
            boolean banked = s.getBank().keySet().stream().anyMatch(fires::contains);
            return banked || !s.isBankKnown() ? bank(s) : replan("out of arrows");
        }
        if (skill != Skill.MAGIC) return null;
        int carried = casts(s, s.getInventory());
        // not Rs2Magic.canCast: it opens the Magic tab on every call
        if (stocked(carried, GearPlan.castsLeft(spell(s), GearPlan.xpNeeded(s, task.target())))) return null;
        if (!s.isBankKnown() || casts(s, GearPlan.ownedMap(s)) > carried) return bank(s);
        return carried > 0 ? null : replan("out of runes");
    }

    /** Enough runes in hand: a full fight's worth, or all the casts the task still needs. */
    static boolean stocked(int carried, int castsLeft) {
        return carried >= Math.min(FIGHT_CASTS, castsLeft);
    }

    private Outcome replan(String why) {
        target = null;
        return Outcome.missing(why);
    }

    private int casts(AccountSnapshot s, Map<Integer, Integer> runes) {
        int casts = Integer.MAX_VALUE;
        for (Map.Entry<Integer, Integer> e : GearPlan.cost(spell(s)).entrySet()) {
            int staff = GearPlan.staffFor(e.getKey());
            if (staff != 0 && s.getEquipment().containsKey(staff)) continue;
            casts = Math.min(casts, runes.getOrDefault(e.getKey(), 0) / e.getValue());
        }
        return casts;
    }

    private Rs2CombatSpells spell(AccountSnapshot s) {
        Map<Integer, Integer> owned = GearPlan.ownedMap(s);
        for (int rune : new int[]{GearPlan.AIR, GearPlan.WATER, GearPlan.EARTH, GearPlan.FIRE}) {
            int staff = GearPlan.staffFor(rune);
            if (!s.getEquipment().containsKey(staff)) owned.remove(staff);
        }
        return GearPlan.bestStrike(s.getLevels().getOrDefault(Skill.MAGIC, 1), owned);
    }

    private Outcome bank(AccountSnapshot s) {
        if (choices.isBury() && XpGuard.allowed(Action.BURY, choices.getProtectedSkills())
                && s.getInventory().keySet().stream().anyMatch(LootRules.BONES::contains)) {
            return bury(s);
        }
        if (++bankVisits > MAX_BANK_VISITS) {
            return Outcome.parked("banked " + MAX_BANK_VISITS + " times without finishing " + task.name());
        }
        target = null;
        kit = rearmedKit();
        return Outcome.cont();
    }

    private Outcome walk(WorldPoint to, int distance, int arriveWithin, String place) {
        return whileWalking(place, () -> {
            if (Detour.walkTo(to, distance)) return Outcome.cont();
            // spot centres can be water or a busy tile: stopping inside the spot's area is arriving
            WorldPoint at = Rs2Player.getWorldLocation();
            return at != null && at.getPlane() == to.getPlane() && at.distanceTo(to) <= arriveWithin ? Outcome.cont() : fail("could not reach " + place, true);
        });
    }

    private Kit rearmedKit() {
        supplyKit.restart();
        return supplyKit;
    }

    private Kit newKit() {
        return new Kit(task, choices, snapshots, pace, random);
    }

    private Set<Integer> keep(AccountSnapshot s) {
        Set<Integer> keep = new HashSet<>(Needs.FOOD);
        if (skill == Skill.RANGED) keep.addAll(ARROWS);
        for (Need n : Needs.forTask(task, s)) keep.addAll(n.getAnyOf());
        return keep;
    }

    private Outcome fail(String reason) {
        return fail(reason, false);
    }

    private Outcome fail(String reason, boolean walk) {
        log.info("Account Starter: combat: {}", reason);
        return ++failures >= MAX_FAILURES ? Outcome.parked(reason) : walk ? Outcome.navigationFailed(reason) : Outcome.interactionFailed(reason);
    }
}
