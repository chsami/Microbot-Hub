package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.game.ItemStats;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankView;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.HarlanClaim;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.XpGuard;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

/** The step follows VarbitID.MBA when it reads a known value; the saved step and dialogue text are only the fallback. */
@Slf4j
public final class MudfootActivity implements Activity {
    /** Saved by ordinal: keep the order. */
    public enum Step { START, MEET_MUDFOOT, CONFRONT, WEAPON, RANGER, MAGE, WARRIOR, FINISH }

    public static final int MIN_FOOD = 5;
    private static final int FOOD_TRIP = 10;

    static final WorldPoint HARLAN = new WorldPoint(3219, 3239, 0);
    static final WorldPoint MUDFOOT = new WorldPoint(3249, 3249, 0);
    static final WorldPoint STORE = new WorldPoint(3214, 3245, 0);
    static final WorldPoint RANGER_AT = new WorldPoint(3166, 3288, 0);
    static final WorldPoint MAGE_AT = new WorldPoint(3172, 3240, 0);
    static final WorldPoint WARRIOR_AT = new WorldPoint(3243, 3197, 0);
    /** Where Mudfoot waits after each fight. */
    static final WorldPoint RANGER_MUDFOOT = new WorldPoint(3170, 3287, 0);
    static final WorldPoint MAGE_MUDFOOT = new WorldPoint(3174, 3240, 0);
    static final WorldPoint WARRIOR_MUDFOOT = new WorldPoint(3243, 3198, 0);
    private static final int AREA = 12;
    private static final int MAX_FAILURES = 3;
    private static final int MAX_DIALOGUE_STEPS = 40;
    private static final int MAX_KIT_TRIES = 8;
    private static final int KIT_SLOTS = 12;
    private static final List<String> WHERE_TO = List.of("Where to, Mudfoot?", "What now, Mudfoot?");
    /** Mudfoot waits by the H.A.M hideout when left behind. */
    private static final long NO_OUTLAW_MS = 25_000;
    /** Standing at an NPC's spot without seeing it this long gives up: ticks are not a measure of time. */
    static final long NOT_FOUND_MS = 10_000;
    /** A fight's instance ends with the post-fight lines; the walker cannot path out of it meanwhile. */
    static final long INSTANCE_WAIT_MS = 30_000;
    private static final int SHORTBOW = ItemID.SHORTBOW, STAFF = GearPlan.STAFF, SCIMITAR = ItemID.IRON_SCIMITAR;
    private static final Set<Integer> STAB = Set.of(ItemID.BRONZE_SWORD, ItemID.IRON_SWORD, ItemID.BRONZE_DAGGER, ItemID.IRON_DAGGER);
    private static final Set<Integer> RANGER_DROP = Set.of(SHORTBOW, ItemID.BRONZE_ARROW);
    private static final Set<Integer> MAGE_DROP = Set.of(STAFF, ItemID.AIRRUNE, ItemID.MINDRUNE);
    private static final Set<Integer> WARRIOR_DROP = Set.of(SCIMITAR, ItemID.IRON_KITESHIELD);
    private static final int STAFF_OF_AIR = ItemID.STAFF_OF_AIR;
    private static final int[] CLAIMABLE = {SHORTBOW, STAFF, ItemID.BRONZE_ARROW, ItemID.AIRRUNE, ItemID.MINDRUNE};
    /** Stackables that need no new slot when one is already held. */
    private static final Set<Integer> STACKS = Set.of(ItemID.BRONZE_ARROW, ItemID.AIRRUNE, ItemID.MINDRUNE);
    private static final Set<Integer> COMBAT_OUTLAWS = Set.of(NpcID.MBA_OUTLAW_RANGED_COMBAT, NpcID.MBA_OUTLAW_MAGIC_COMBAT, NpcID.MBA_OUTLAW_MELEE_COMBAT);

    private final Choices choices;
    private final ApPace pace;
    private final Random random;
    private final IntConsumer saveStep;

    private volatile Step step;
    private int failures;
    private static final int MAX_FOOD_MISSES = 3;
    private int foodMisses;
    private int foodBeforeFetch = -1;
    private int lootFails;
    private boolean fought;
    private boolean styleSet;
    private boolean prepared;
    private volatile int mba = -1;
    /** The progress varbit read a stage: only then is it the truth, and the text heuristics must not move the step. */
    private boolean known;
    private long notFoundSince;
    private long instanceSince;
    /** Loot of the last fight, picked up even after the quest step has moved on. */
    private Set<Integer> pendingDrop;
    private long noOutlawSince;
    private int fetches;
    private String lastRead = "";
    private Object progressMark;
    /** The progress mark when the last talk was made. */
    private Object markAtLastTalk;
    private boolean talked;
    private boolean claimed;
    /** Set by talk() when the NPC actually spoke, so a claim is only counted once Harlan answered. */
    private boolean answered;
    private boolean triedHarlan;
    private volatile boolean walking;
    private volatile String walkPlace;

    private final double eatAt;

    private final boolean magicKit;
    private GearPlan.QuestKit kit;
    private boolean kitChecked;
    private boolean deposited;
    private int kitTries;
    private final Hands hands;

    public MudfootActivity(Choices choices, ApPace pace, Random random, boolean magicKit, int savedStep, IntConsumer saveStep) {
        this(choices, pace, random, magicKit, savedStep, saveStep, Hands.live());
    }

    MudfootActivity(Choices choices, ApPace pace, Random random, boolean magicKit, int savedStep, IntConsumer saveStep, Hands hands) {
        this.hands = hands;
        this.choices = choices;
        this.magicKit = magicKit;
        this.pace = pace;
        this.random = random;
        this.saveStep = saveStep;
        this.eatAt = 0.55 + random.nextDouble() * 0.15;
        Step[] all = Step.values();
        this.step = all[Math.max(0, Math.min(savedStep, all.length - 1))];
    }

    @Override
    public String describe() {
        return "Mudfoot's Big Adventure: " + step.name().toLowerCase(Locale.ENGLISH).replace('_', ' ');
    }

    @Override
    public void abort() {
        if (walking) Rs2Walker.setTarget(null);
    }

    @Override
    public boolean walking() {
        return walking;
    }

    @Override
    public String walkingTo() {
        return walking ? walkPlace : null;
    }

    @Override
    public Outcome tick(AccountSnapshot s) {
        // read direct: Rs2Player's cache only refreshes quests QuestHelperQuest lists
        QuestState qs = Microbot.getClientThread().runOnClientThreadOptional(
                () -> Quest.MUDFOOTS_BIG_ADVENTURE.getState(Microbot.getClient())).orElse(null);
        if (qs == null) return Outcome.cont();
        if (qs == QuestState.FINISHED) {
            save(Step.FINISH);
            return Outcome.done("Mudfoot's Big Adventure complete");
        }
        int raw = Microbot.getVarbitValue(VarbitID.MBA);
        if (raw != mba) {
            log.info("Account Starter: quest progress {} -> {}", mba, raw);
            mba = raw;
            forgetTalk();
        }
        // 0 while the quest is under way is a varbit that has not loaded, not a restart
        Step derived = qs == QuestState.IN_PROGRESS && mba == 0 ? null : stepFor(mba);
        known = derived != null;
        if (known) save(derived);
        else {
            if (qs == QuestState.NOT_STARTED && step != Step.START) save(Step.START);
            if (qs == QuestState.IN_PROGRESS && step == Step.START) save(Step.MEET_MUDFOOT);
        }
        observe(progressMark(mba, s));
        Outcome eat = eatIfLow(s);
        if (eat != null) return eat;
        if (!magicKit && step == Step.START && Needs.edible(s) < MIN_FOOD && s.getFreeSlots() > 0 && Needs.bankedFood(s) != 0) return fetchFood(s);
        // only the warrior takes magic: the stab and bow fights must keep their weapons
        if (magicKit && step == Step.WARRIOR && kitPending(s)) return loadKit(s);
        kitTries = 0;
        if (known) pendingDrop = dropFor(mba);
        if (pendingDrop != null && !Rs2Dialogue.isInDialogue()) {
            if (loot(pendingDrop)) return Outcome.cont();
            pendingDrop = null;
        }
        switch (step) {
            case START:
                return talk("Captain Harlan", HARLAN, List.of("Do you need help with anything?", "Yes."), null);
            case MEET_MUDFOOT:
                // Mudfoot will not follow while a pet is out
                return pickUpFollower() ? Outcome.cont() : talk("Mudfoot", MUDFOOT, List.of(), "behind you");
            case CONFRONT:
                return confront();
            case WEAPON:
                return weapon(s);
            case RANGER:
                // only a stab attack hurts him
                return fight(s, RANGER_AT, "the chicken field by the windmill", Step.MAGE, List.of(Style.MELEE));
            case MAGE:
                return fight(s, MAGE_AT, "the H.A.M hideout", Step.WARRIOR, List.of(Style.RANGED));
            case WARRIOR:
                // only magic hurts him
                return fight(s, WARRIOR_AT, "the Lumbridge graveyard", Step.FINISH, List.of(Style.MAGIC));
            default:
                return finish();
        }
    }

    /** Harlan only offers the closing line once all three are dead: without it the last fight is not over. */
    private Outcome finish() {
        WorldPoint mudfoot = mudfootAt(mba, followsWithSpear(Microbot.getVarbitPlayerValue(VarPlayerID.FOLLOWER_NPC)));
        if (mudfoot != null) return talk("Mudfoot", mudfoot, WHERE_TO, null);
        boolean there = npc("Captain Harlan", HARLAN) != null;
        Outcome o = talk("Captain Harlan", HARLAN, List.of("All of those thieves have been dealt with."), null);
        if (!known && there && !lastRead.contains("all of those thieves")) save(Step.WARRIOR);
        return o;
    }

    private Outcome talk(String name, WorldPoint at, List<String> options, String advanceOn) {
        Rs2NpcModel npc = npc(name, at);
        if (npc == null) {
            Outcome o = walkTo(at, "to " + name);
            WorldPoint me = Rs2Player.getWorldLocation();
            long now = System.currentTimeMillis();
            // walkTo reports success once there: arriving without ever seeing him must not loop
            notFoundSince = since(notFoundSince, me != null && me.distanceTo2D(at) <= AREA, now);
            if (notFoundSince != 0 && now - notFoundSince >= NOT_FOUND_MS) {
                notFoundSince = 0;
                return fail(name + " is not at " + at);
            }
            return o;
        }
        notFoundSince = 0;
        answered = false;
        settle();
        Global.sleep((int) pace.reactionMs(random));
        // a conversation still open is carried on: Talk-to again would restart it from the top
        if (!Rs2Dialogue.isInDialogue()
                && (!HumanClick.npc(npc, "Talk-to") || !Global.sleepUntil(Rs2Dialogue::isInDialogue, 6000))) {
            return fail(name + " did not answer");
        }
        String read = converse(options);
        answered = !read.trim().isEmpty();
        if (advanceOn != null && read.contains(advanceOn.toLowerCase(Locale.ENGLISH))) next();
        else if (step == Step.MEET_MUDFOOT && read.contains("where to, mudfoot")) next();
        if (outlawDone(step, read)) markFought();
        return heard(read, name);
    }

    private Outcome confront() {
        Rs2NpcModel outlaw = outlaw(STORE, "Confront");
        if (outlaw == null) {
            WorldPoint me = Rs2Player.getWorldLocation();
            if (me == null || me.distanceTo2D(STORE) > AREA) return walkTo(STORE, "to the General Store");
            // he only roams here before the cutscene: gone means the confront already happened
            long now = System.currentTimeMillis();
            if (noOutlawSince == 0) noOutlawSince = now;
            if (now - noOutlawSince >= NO_OUTLAW_MS) {
                if (!known) next();
                else {
                    noOutlawSince = 0;
                    return fail("the outlaw never showed at the General Store");
                }
            }
            return Outcome.cont();
        }
        noOutlawSince = 0;
        settle();
        Global.sleep((int) pace.reactionMs(random));
        if (!HumanClick.npc(outlaw, "Confront") || !Global.sleepUntil(Rs2Dialogue::isInDialogue, 8000)) return fail("the outlaw could not be confronted");
        String read = converse(List.of());
        if (read.contains("time to go now") || read.contains("grab poker")) next();
        return heard(read, "the outlaw");
    }

    /** At 8 Harlan's quest line comes first; after that a stab weapon has to be wielded before the ranger. */
    private Outcome weapon(AccountSnapshot s) {
        if (mba == 8) {
            // the quest line must go through even on cooldown: only ask for the sword when he can give it
            boolean owned = STAB.stream().anyMatch(id -> s.carried(id) > 0 || worn(s, id) > 0) || !HarlanClaim.ready(System.currentTimeMillis());
            Outcome o = talk("Captain Harlan", HARLAN, owned ? List.of("So, about those thieves...", "Thanks. I'd best get going.")
                    : List.of("So, about those thieves...", "Could I have a weapon for stabbing?", "Thanks. I'd best get going."), null);
            // lastRead holds our own picked option: only a weapon in hand shows Harlan gave one
            if (!owned && hasStabNow()) HarlanClaim.claimed(System.currentTimeMillis());
            return o;
        }
        Outcome o = stabWeapon(s);
        if (o != null) return o;
        next();
        return Outcome.cont();
    }

    /** Null once a stab weapon is wielded: a longsword or an unarmed hit does nothing to the ranger. */
    private Outcome stabWeapon(AccountSnapshot s) {
        if (STAB.stream().anyMatch(id -> worn(s, id) > 0)) return null;
        int stab = STAB.stream().filter(id -> s.carried(id) > 0).findFirst().orElse(0);
        if (stab == 0) {
            long now = System.currentTimeMillis();
            if (!HarlanClaim.ready(now)) return Outcome.blocked("quest: Harlan gives a stab weapon again in " + HarlanClaim.minutesLeft(now) + " min", HarlanClaim.minutesLeft(now) * 60_000L);
            Outcome o = talk("Captain Harlan", HARLAN, List.of("So, about those thieves...", "Could I have a weapon for stabbing?",
                    "Thanks. I'd best get going."), null);
            if (hasStabNow()) HarlanClaim.claimed(now);
            return o;
        }
        settle();
        Global.sleep((int) pace.reactionMs(random));
        int id = stab;
        if (!Rs2Inventory.wield(id) || !Global.sleepUntil(() -> Rs2Equipment.isWearing(id), 2400)) return fail("could not wield the stab weapon");
        if (Rs2Inventory.hasItem(ItemID.WOODEN_SHIELD)) Rs2Inventory.wield(ItemID.WOODEN_SHIELD);
        styleSet = false;
        return Outcome.cont();
    }

    private static boolean hasStabNow() {
        return STAB.stream().anyMatch(id -> Rs2Inventory.hasItem(id) || Rs2Equipment.isWearing(id));
    }

    /** Inventory plus equipped: an auto-quiver puts arrows in the ammo slot. */
    private static int held(int id) {
        return Rs2Inventory.itemQuantity(id) + Rs2Equipment.items().stream().filter(i -> i.getId() == id).mapToInt(Rs2ItemModel::getQuantity).sum();
    }

    private static Map<Integer, Integer> heldCounts() {
        Map<Integer, Integer> out = new HashMap<>();
        for (int id : CLAIMABLE) out.put(id, held(id));
        return out;
    }

    /** Harlan's cooldown only starts when he really handed something over. */
    static boolean itemsArrived(Map<Integer, Integer> before, Map<Integer, Integer> after) {
        return after.entrySet().stream().anyMatch(e -> e.getValue() > before.getOrDefault(e.getKey(), 0));
    }

    /** Mudfoot waits where he was left: the other fight's spot. */
    static WorldPoint mudfootWaitSpot(Step step) {
        return step == Step.MAGE ? RANGER_AT : MAGE_AT;
    }

    /** Staff of air stands in for air runes. */
    static boolean airCovered(boolean airStaff, int airRunes) {
        return airStaff || airRunes > 0;
    }

    /** A drop needs a free slot unless it is a stack already held. */
    static boolean needsFreeSlot(int id, boolean held, boolean full) {
        return full && !(held && STACKS.contains(id));
    }

    /** The food run: banked food rules it out; before the fights an unopened bank is fine (fishing beats starting with none), later steps need a known bank and no fight on. */
    public static boolean foodRunWanted(int step, boolean fighting, boolean bankKnown, int edible, int bankedFood, boolean canCatchAndCook) {
        boolean start = step == Step.START.ordinal();
        if (!start && (fighting || !bankKnown)) return false;
        return edible < MIN_FOOD && bankedFood == 0 && canCatchAndCook;
    }

    enum Style { MELEE, RANGED, MAGIC }

    private Outcome fight(AccountSnapshot s, WorldPoint at, String place, Step after, List<Style> prefer) {
        if (Rs2Dialogue.isInDialogue()) {
            String read = converse(WHERE_TO);
            if (outlawDone(step, read)) markFought();
            // outlaws refuse a confront without him; he waits where he was left
            if (read.contains("mudfoot first")) return talk("Mudfoot", mudfootWaitSpot(step), WHERE_TO, null);
            return Outcome.cont();
        }
        if (step == Step.RANGER && !fought) {
            Outcome o = stabWeapon(s);
            if (o != null) return o;
            if (!styleSet) {
                String why = style(s, prefer);
                if (why != null) return fail(why);
                styleSet = true;
                return Outcome.cont();
            }
        }
        if (kit == null && step == Step.WARRIOR && !fought && !hasRunes(s)) return restock(s);
        // the mage fight is shot with the bow: no arrows carried or worn means fetch or claim more
        if (step == Step.MAGE && !fought && s.carried(ItemID.BRONZE_ARROW) + worn(s, ItemID.BRONZE_ARROW) < 1) return restock(s);
        if (step == Step.WARRIOR && !fought && !prepared) {
            Outcome o = prepareWarrior(s);
            if (o != null) return o;
        }
        if (step != Step.RANGER && !fought) {
            WorldPoint mudfoot = mudfootAt(mba, followsWithSpear(Microbot.getVarbitPlayerValue(VarPlayerID.FOLLOWER_NPC)));
            if (mudfoot != null) return talk("Mudfoot", mudfoot, WHERE_TO, null);
        }
        // mid-fight the outlaw reports a far-off location, so "none near the spot" must not end the fight
        if (Rs2Player.getInteracting() != null || Rs2Player.isAnimating(1800)) return Outcome.cont();
        // once the fight starts the outlaw is a new NPC at instanced coordinates: check it first, or the old one gets Confront
        Rs2NpcModel outlaw = fought ? null : fightingOutlaw();
        if (outlaw == null) outlaw = outlaw(at, null);
        if (outlaw == null) {
            if (fought) {
                // an outlaw out of view is not a kill: only Mudfoot's words end the fight
                fought = false;
                styleSet = false;
                noOutlawSince = 0;
                if (!known) save(after);
                return Outcome.cont();
            }
            if (Rs2Player.getWorldLocation() == null || Rs2Player.getWorldLocation().distanceTo2D(at) > AREA) {
                return walkTo(at, place);
            }
            return noOutlaw(at);
        }
        noOutlawSince = 0;
        if (!styleSet) {
            String why = style(s, prefer);
            if (why != null) {
                if (claimed) return Outcome.parked("quest: " + why);
                return claimWeapons();
            }
            styleSet = true;
            return Outcome.cont();
        }
        settle();
        String op = firstAction(outlaw, "Attack", "Confront");
        if (op == null) {
            // no fight option yet: the fight starts by talking to Mudfoot nearby
            return talk("Mudfoot", at, WHERE_TO, null);
        }
        Global.sleep((int) pace.reactionMs(random));
        BreakLock.lock();
        try {
            if (!HumanClick.npc(outlaw, op)) return fail("the outlaw could not be clicked");
            Global.sleepUntil(() -> Rs2Player.getInteracting() != null || Rs2Dialogue.isInDialogue(), 5000);
        } finally {
            BreakLock.unlock();
        }
        return Outcome.cont();
    }

    /** Before the walk to the graveyard: armour that weakens magic comes off and Wind Strike is set, away from the outlaw. */
    private Outcome prepareWarrior(AccountSnapshot s) {
        List<Integer> off = wornNegativeMagic();
        if (!off.isEmpty()) {
            if (s.getFreeSlots() < off.size()) return Outcome.parked("quest: need " + off.size() + " free inventory slots to take off armour that weakens magic");
            int id = off.get(0);
            Global.sleep((int) pace.reactionMs(random));
            if (!Rs2Equipment.unEquip(id) || !Global.sleepUntil(() -> !Rs2Equipment.isWearing(id), 2400)) return fail("could not take off armour that weakens magic");
            return Outcome.cont();
        }
        String why = style(s, List.of(Style.MAGIC));
        if (why != null) return claimed ? Outcome.parked("quest: " + why) : claimWeapons();
        prepared = true;
        styleSet = true;
        return null;
    }

    private static List<Integer> wornNegativeMagic() {
        Map<Integer, Integer> bonus = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Map<Integer, Integer> out = new HashMap<>();
            for (Rs2ItemModel it : Rs2Equipment.items()) {
                if (it.getSlot() == EquipmentInventorySlot.WEAPON.getSlotIdx()) continue;
                ItemStats st = Microbot.getItemManager().getItemStats(it.getId());
                if (st != null && st.getEquipment() != null) out.put(it.getId(), st.getEquipment().getAmagic());
            }
            return out;
        }).orElse(Collections.emptyMap());
        return negativeMagic(bonus);
    }

    private Outcome claimWeapons() {
        Outcome wait = harlanCooldown(System.currentTimeMillis());
        if (wait != null) return wait;
        if (npc("Captain Harlan", HARLAN) == null) return walkTo(HARLAN, "to Captain Harlan");
        Map<Integer, Integer> before = heldCounts();
        Outcome o = talk("Captain Harlan", HARLAN, weaponOptions(step), null);
        if (answered) claimed = true;
        if (itemsArrived(before, heldCounts())) HarlanClaim.claimed(System.currentTimeMillis());
        return o;
    }

    /** Null when Harlan can hand out a set; else a block that waits out his cooldown. */
    static Outcome harlanCooldown(long now) {
        if (HarlanClaim.ready(now)) return null;
        long left = HarlanClaim.minutesLeft(now);
        return Outcome.blocked("quest: Harlan gives weapons again in " + left + " min", left * 60_000L);
    }

    /** The set the stage needs: converse() takes the first option on screen, so a staff must not be listed ahead of the bow. */
    static List<String> weaponOptions(Step step) {
        String ask = "Do you have any weapons I could have?";
        String staff = "Could I have a staff and some runes?";
        String bow = "Could I have a shortbow and some arrows?";
        if (step == Step.MAGE) return List.of(ask, bow);
        if (step == Step.WARRIOR) return List.of(ask, staff);
        return List.of(ask, staff, bow);
    }

    private Outcome noOutlaw(WorldPoint at) {
        long now = System.currentTimeMillis();
        if (noOutlawSince == 0) noOutlawSince = now;
        if (npc("Mudfoot", at) != null) return talk("Mudfoot", at, WHERE_TO, null);
        if (now - noOutlawSince < NO_OUTLAW_MS) return Outcome.cont();
        // no warrior and no Mudfoot: he may be dead already, and Harlan's menu says so
        if (step == Step.WARRIOR && !triedHarlan && !known) {
            triedHarlan = true;
            save(Step.FINISH);
            return Outcome.cont();
        }
        if (++fetches > MAX_FAILURES) return Outcome.parked("quest: no outlaw and no Mudfoot at " + at);
        noOutlawSince = 0;
        return talk("Mudfoot", mudfootWaitSpot(step), WHERE_TO, null);
    }

    private String style(AccountSnapshot s, List<Style> prefer) {
        Set<Skill> prot = choices.getProtectedSkills();
        if (kit != null && prefer.contains(Style.MAGIC)) {
            String why = CombatStyle.ensure(Action.MAGIC_CAST, prot, kit.getSpell());
            if (why == null) return null;
            log.info("Account Starter: quest: magic kit dropped: {}", why);
            kit = null;
        }
        for (Style st : prefer) {
            switch (st) {
                case MAGIC:
                    if (!XpGuard.allowed(Action.MAGIC_CAST, prot)) continue;
                    if (!airCovered(hasAirStaff(s), s.carried(ItemID.AIRRUNE)) || s.carried(ItemID.MINDRUNE) < 1) continue;
                    if (s.carried(STAFF) > 0) {
                        if (Rs2Inventory.wield(STAFF)) Global.sleepUntil(() -> Rs2Equipment.isWearing(STAFF), 2400);
                    } else if (s.carried(STAFF_OF_AIR) > 0 && Rs2Inventory.wield(STAFF_OF_AIR)) {
                        Global.sleepUntil(() -> Rs2Equipment.isWearing(STAFF_OF_AIR), 2400);
                    }
                    return CombatStyle.ensure(Action.MAGIC_CAST, prot, Rs2CombatSpells.WIND_STRIKE);
                case RANGED:
                    if (!XpGuard.allowed(Action.RANGED_ACCURATE, prot)) continue;
                    if (s.carried(SHORTBOW) + worn(s, SHORTBOW) < 1 || s.carried(ItemID.BRONZE_ARROW) + worn(s, ItemID.BRONZE_ARROW) < 1) continue;
                    if (s.carried(SHORTBOW) > 0) {
                        Rs2Inventory.wield(SHORTBOW);
                        if (!Global.sleepUntil(() -> Rs2Equipment.isWearing(SHORTBOW), 2400)) return "could not wield the shortbow";
                    }
                    if (s.carried(ItemID.BRONZE_ARROW) > 0) {
                        // wield() skips an id that is already worn: Wield adds to the worn stack
                        Rs2Inventory.interact(ItemID.BRONZE_ARROW, "Wield");
                        Global.sleepUntil(() -> !Rs2Inventory.hasItem(ItemID.BRONZE_ARROW), 2400);
                        if (!Rs2Equipment.isWearing(ItemID.BRONZE_ARROW)) return "could not wield the arrows";
                    }
                    return CombatStyle.ensure(Action.RANGED_ACCURATE, prot, null);
                default:
                    return CombatStyle.ensureStab(prot);
            }
        }
        return "no combat style this build allows has its gear (bow and arrows, or staff and air/mind runes)";
    }

    private static int worn(AccountSnapshot s, int id) {
        return s.getEquipment().getOrDefault(id, 0);
    }

    private boolean loot(Set<Integer> drop) {
        if (lootFails >= MAX_FAILURES) return false;
        Rs2TileItemModel item = Microbot.getRs2TileItemCache().query().fromWorldView()
                .where(i -> drop.contains(i.getId()) && i.isLootAble()).within(10).nearestOnClientThread();
        if (item == null) return false;
        int id = item.getId();
        if (needsFreeSlot(id, held(id) > 0, Rs2Inventory.isFull())) {
            // eating one frees the slot the drop needs
            int food = carriedFood();
            if (food != 0) {
                Global.sleep((int) pace.reactionMs(random));
                Rs2Inventory.interact(food, "Eat");
                Global.sleepUntil(() -> !Rs2Inventory.isFull(), 2400);
                return true;
            }
        }
        int before = held(id);
        Global.sleep((int) pace.reactionMs(random));
        boolean got = HumanClick.groundItem(item, "Take") && Global.sleepUntil(() -> held(id) > before, 4000);
        lootFails = got ? 0 : lootFails + 1;
        return true;
    }

    private static boolean hasAirStaff(AccountSnapshot s) {
        return s.carried(STAFF_OF_AIR) + worn(s, STAFF_OF_AIR) > 0;
    }

    private static boolean hasRunes(AccountSnapshot s) {
        return airCovered(hasAirStaff(s), s.carried(ItemID.AIRRUNE)) && s.carried(ItemID.MINDRUNE) > 0;
    }

    /** Harlan gives his free set only every 30 minutes. */
    private Outcome restock(AccountSnapshot s) {
        styleSet = false;
        // the bank reads empty until it has been opened this session: look before spending Harlan's 30 minutes
        if (!s.isBankKnown()) {
            if (!openBank()) return fail("could not open a bank");
            closeBank();
            return Outcome.cont();
        }
        Map<Integer, Integer> bank = s.getBank();
        boolean airBanked = bank.getOrDefault(ItemID.AIRRUNE, 0) > 0;
        boolean runes = step == Step.WARRIOR && bank.getOrDefault(ItemID.MINDRUNE, 0) > 0 && (airBanked || hasAirStaff(s));
        boolean arrows = step != Step.WARRIOR && bank.getOrDefault(ItemID.BRONZE_ARROW, 0) > 0;
        if (!runes && !arrows) {
            if (claimed) return Outcome.blocked("quest: out of runes and arrows", HarlanClaim.minutesLeft(System.currentTimeMillis()) * 60_000L);
            return claimWeapons();
        }
        List<Integer> ids = !runes ? List.of(ItemID.BRONZE_ARROW)
                : airBanked ? List.of(ItemID.AIRRUNE, ItemID.MINDRUNE) : List.of(ItemID.MINDRUNE);
        if (s.getFreeSlots() == 0 && ids.stream().anyMatch(id -> s.carried(id) == 0)) return fail("no free inventory slot to restock into");
        if (!openBank()) return fail("could not open a bank");
        if (!itemMode()) {
            closeBank();
            return fail("could not switch the bank to withdraw items, not notes");
        }
        hands.waits().pause((int) pace.reactionMs(random));
        boolean landed = true;
        for (int id : ids) landed &= withdraw(id, 0, true);
        if (runes && s.carried(STAFF) == 0 && bank.getOrDefault(STAFF, 0) > 0) landed &= withdraw(STAFF, 1, false);
        int food = Needs.bankedFood(s);
        int foodWanted = Math.min(FOOD_TRIP - Needs.edible(s), s.getFreeSlots());
        // food is a top-up here: a miss is logged, not a failed restock
        if (food != 0 && foodWanted > 0 && !withdraw(food, foodWanted, false)) log.info("Account Starter: quest: no food came out of the bank");
        closeBank();
        return landed ? Outcome.cont() : fail("the runes or arrows did not come out of the bank");
    }

    private boolean kitPending(AccountSnapshot s) {
        return !kitChecked || kit != null && !(s.getEquipment().containsKey(kit.getStaff()) && kit.hasCast(s));
    }

    Outcome loadKit(AccountSnapshot s) {
        styleSet = false;
        if (++kitTries > MAX_KIT_TRIES) {
            log.info("Account Starter: quest: magic kit could not be loaded");
            return dropKit();
        }
        if (kit != null && s.carried(kit.getStaff()) > 0 && kit.hasCast(s)) {
            closeBank();
            int staff = kit.getStaff();
            hands.waits().pause((int) pace.reactionMs(random));
            if (hands.bag().wield(staff)) hands.waits().until(() -> hands.bag().wearing(staff), 2400);
            return Outcome.cont();
        }
        if (!hands.bank().isOpen()) {
            if (!openBank()) return fail("could not open a bank");
            return Outcome.cont();
        }
        // this snapshot was read before the open landed: wait for one read with the bank LIVE, where empty means empty
        if (s.getBankView() != BankView.LIVE) return Outcome.cont();
        if (kit == null) kit = GearPlan.questKit(s.getLevels().getOrDefault(Skill.MAGIC, 1), s.getLevels().getOrDefault(Skill.ATTACK, 1), GearPlan.ownedMap(s));
        if (kit == null) {
            log.info("Account Starter: quest: no staff and runes for the magic kit");
            return dropKit();
        }
        kitChecked = true;
        if (!deposited && s.getFreeSlots() < KIT_SLOTS) {
            deposited = true;
            hands.waits().pause((int) pace.reactionMs(random));
            hands.bank().depositUnwanted(Set.of(), false);
            if (!hands.waits().until(() -> !hands.bag().hasUnwanted(Set.of(), false), 2400)) {
                closeBank();
                return fail("the bag was not banked for the magic kit");
            }
            return Outcome.cont();
        }
        hands.waits().pause((int) pace.reactionMs(random));
        if (!itemMode()) {
            closeBank();
            return fail("could not switch the bank to withdraw items, not notes");
        }
        boolean landed = s.carried(kit.getStaff()) > 0 || withdraw(kit.getStaff(), 1, false);
        for (Map.Entry<Integer, Integer> e : kit.runes().entrySet()) {
            int missing = e.getValue() - s.carried(e.getKey());
            if (missing > 0) landed &= withdraw(e.getKey(), missing, false);
        }
        if (!landed) closeBank();
        return landed ? Outcome.cont() : fail("the magic kit did not come out of the bank");
    }

    private Outcome dropKit() {
        kit = null;
        kitChecked = true;
        closeBank();
        return Outcome.cont();
    }

    boolean kitDropped() {
        return kitChecked && kit == null;
    }

    private boolean pickUpFollower() {
        Integer index = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            NPC follower = Microbot.getClient().getFollower();
            return follower == null ? null : follower.getIndex();
        }).orElse(null);
        if (index == null) return false;
        Rs2NpcModel pet = Microbot.getRs2NpcCache().query().fromWorldView().where(n -> n.getIndex() == index).nearestOnClientThread();
        if (pet == null || firstAction(pet, "Pick-up") == null) return false;
        Global.sleep((int) pace.reactionMs(random));
        return HumanClick.npc(pet, "Pick-up") && Global.sleepUntil(() -> Microbot.getClientThread()
                .runOnClientThreadOptional(() -> Microbot.getClient().getFollower() == null).orElse(false), 4000);
    }

    private static int carriedFood() {
        return Rs2Inventory.items().filter(i -> !i.isNoted() && Needs.FOOD.contains(i.getId())).map(Rs2ItemModel::getId)
                .findFirst().orElse(0);
    }

    /** The walk to the bank is flagged so abort() can cancel it. */
    private boolean openBank() {
        walkPlace = "to a bank";
        walking = true;
        try {
            return hands.bank().open() == BankView.LIVE;
        } finally {
            walking = false;
        }
    }

    private void closeBank() {
        if (!hands.bank().isOpen()) return;
        hands.bank().close();
        if (!hands.waits().until(() -> !hands.bank().isOpen(), 2000)) log.info("Account Starter: quest: the bank did not close");
    }

    private boolean itemMode() {
        if (hands.bank().noteMode()) hands.bank().itemMode();
        return Kit.withdrawReady(hands.bank().isOpen(), hands.bank().noteMode());
    }

    /** True only once the carried quantity rose: a click is not a withdrawal. */
    private boolean withdraw(int id, int quantity, boolean all) {
        int before = hands.bag().quantity(id);
        hands.bank().withdraw(id, quantity, all);
        boolean landed = hands.waits().until(() -> hands.bag().quantity(id) > before, 2400);
        if (!landed) log.info("Account Starter: quest: item {} did not come out of the bank", id);
        return landed;
    }

    /** Trips in a row that did not raise the edible food (a bank that never has it, a full bag). */
    static int foodMisses(int misses, int edibleBefore, int edibleNow) {
        return edibleBefore < 0 || edibleNow > edibleBefore ? 0 : misses + 1;
    }

    private Outcome fetchFood(AccountSnapshot s) {
        foodMisses = foodMisses(foodMisses, foodBeforeFetch, Needs.edible(s));
        foodBeforeFetch = Needs.edible(s);
        if (foodMisses >= MAX_FOOD_MISSES) return Outcome.parked("quest: fetching food from the bank did not raise the food carried");
        if (!openBank()) return fail("could not open a bank");
        if (!itemMode()) {
            closeBank();
            return fail("could not switch the bank to withdraw items, not notes");
        }
        int id = Needs.bankedFood(s);
        hands.waits().pause((int) pace.reactionMs(random));
        boolean landed = withdraw(id, Math.min(FOOD_TRIP, s.getFreeSlots()), false);
        closeBank();
        return landed ? Outcome.cont() : fail("no food came out of the bank");
    }

    private Outcome eatIfLow(AccountSnapshot s) {
        int max = s.getLevels().getOrDefault(Skill.HITPOINTS, 10);
        int hp = Rs2Player.getBoostedSkillLevel(Skill.HITPOINTS);
        if (hp >= max * eatAt) return null;
        int food = carriedFood();
        if (food == 0) {
            if (Needs.bankedFood(s) != 0 && s.getFreeSlots() > 0) return fetchFood(s);
            if (hp * 3 > max) return null;
            walkPlace = "to Captain Harlan";
            walking = true;
            try {
                Rs2Walker.walkTo(HARLAN, 3);
            } finally {
                walking = false;
            }
            return Outcome.parked("quest: out of food at " + hp + " Hitpoints");
        }
        Global.sleep((int) pace.reactionMs(random));
        Rs2Inventory.interact(food, "Eat");
        Global.sleepUntil(() -> Rs2Player.getBoostedSkillLevel(Skill.HITPOINTS) > hp, 2400);
        return Outcome.cont();
    }

    private Rs2NpcModel npc(String name, WorldPoint at) {
        return near(Microbot.getRs2NpcCache().query().fromWorldView().withNames(name), at).nearestOnClientThread();
    }

    private Rs2NpcModel outlaw(WorldPoint at, String action) {
        return near(Microbot.getRs2NpcCache().query().fromWorldView()
                .where(n -> n.getName() != null && n.getName().toLowerCase(Locale.ENGLISH).contains("outlaw")
                        && (action == null || firstAction(n, action) != null))
                , at).nearestOnClientThread();
    }

    /**
     * NPCs near an overworld spot. In an instance an NPC reports instance coordinates while the spot is overworld, so
     * within(at) finds nothing: once we stand there (template vs template), measure from the player instead (raw vs raw).
     */
    private static net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable near(net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable q, WorldPoint at) {
        WorldPoint me = Rs2Player.getWorldLocation();
        boolean there = me != null && me.distanceTo2D(at) <= AREA;
        return there ? q.within(AREA) : q.within(at, AREA);
    }

    /** Only the fight's outlaw offers Attack, wherever its instance puts it. */
    private Rs2NpcModel fightingOutlaw() {
        return Microbot.getRs2NpcCache().query().fromWorldView()
                .where(n -> n.getName() != null && n.getName().toLowerCase(Locale.ENGLISH).contains("outlaw") && firstAction(n, "Attack") != null || combatOutlaw(n.getId()))
                .within(AREA).nearestOnClientThread();
    }

    private static String firstAction(Rs2NpcModel npc, String... wanted) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            NPCComposition c = npc.getNpc() == null ? null : npc.getNpc().getTransformedComposition();
            if (c == null || c.getActions() == null) return null;
            List<String> has = Arrays.asList(c.getActions());
            for (String w : wanted) if (has.contains(w)) return w;
            return null;
        }).orElse(null);
    }

    static boolean questStartGone(String question) {
        return question == null || !question.toLowerCase(Locale.ENGLISH).startsWith("start the ");
    }

    private String converse(List<String> options) {
        StringBuilder read = new StringBuilder();
        BreakLock.lock();
        try {
            for (int i = 0; i < MAX_DIALOGUE_STEPS; i++) {
                // cutscenes pause between lines
                if (!Global.sleepUntil(Rs2Dialogue::isInDialogue, 6000)) break;
                // "Start the Mudfoot's Big Adventure quest?" is its own Yes/No prompt, not a "Select an option" box
                // (live 2026-12-08: unhandled, Harlan's start looped); "Yes." in the options is our consent to it
                if (options.contains("Yes.") && Rs2Dialogue.acceptQuestStartDialogue()) {
                    read.append("yes. ");
                    Global.sleepUntil(() -> !Rs2Dialogue.isInDialogue() || questStartGone(Rs2Dialogue.getQuestion()), 3000);
                    continue;
                }
                if (Rs2Dialogue.hasSelectAnOption()) {
                    String pick = options.stream().filter(Rs2Dialogue::hasDialogueOption).findFirst().orElse(null);
                    if (pick == null) {
                        Dialogs.close();
                        break;
                    }
                    Global.sleep((int) pace.reactionMs(random));
                    if (!Rs2Dialogue.clickOption(pick)) break;
                    read.append(pick).append(' ');
                    Global.sleepUntil(() -> !Rs2Dialogue.hasSelectAnOption(), 3000);
                    continue;
                }
                String text = dialogueText();
                if (text.isEmpty()) {
                    // an unread box (our own reply line): move it on and keep reading, or the next Talk-to restarts
                    // the conversation from the top (live 2026-12-08: Harlan's "hello again" loop)
                    Rs2Dialogue.clickContinue();
                    Global.sleepUntil(() -> !Rs2Dialogue.isInDialogue() || !dialogueText().isEmpty()
                            || Rs2Dialogue.hasSelectAnOption(), 3000);
                    continue;
                }
                read.append(text).append(' ');
                Global.sleep((int) pace.readMs(text, random));
                Rs2Dialogue.clickContinue();
                Global.sleepUntil(() -> !Rs2Dialogue.isInDialogue() || !text.equals(dialogueText()), 4000);
            }
        } finally {
            BreakLock.unlock();
        }
        String all = plain(read.toString());
        if (stabComplaint(all)) styleSet = false;
        log.info("Account Starter: quest {}: {}", step, all.length() > 200 ? all.substring(0, 200) + "..." : all);
        return all;
    }

    /** getDialogueText() is "" for an item box ("Harlan gives you ..."): read its widget instead, as JonActivity does. */
    private static String dialogueText() {
        String text = Rs2Dialogue.getDialogueText();
        if (!text.isEmpty()) return text;
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Widget w = Microbot.getClient().getWidget(InterfaceID.Objectbox.TEXT);
            return w == null || w.isHidden() || w.getText() == null ? "" : w.getText();
        }).orElse("");
    }

    static boolean outlawDone(Step step, String read) {
        switch (step) {
            case RANGER:
                return read.contains("making them dead") || read.contains("next thief by ruined building");
            case MAGE:
                return read.contains("another nasty thief go dead");
            case WARRIOR:
                return read.contains("last of those thieves") || read.contains("crossed mudfoot") || read.contains("go tell guard man");
            default:
                return false;
        }
    }

    /** MBA is the quest's server-side progress: even values are the stages, null means unknown. */
    /** The step for the food-run choice: the stage varbit when it reads a known stage, else the saved step. */
    public static int stepOrdinal(int questStage, int savedStep) {
        Step known = questStage > 0 ? stepFor(questStage) : null;
        return known != null ? known.ordinal() : savedStep;
    }

    public static Step stepFor(int mba) {
        if (mba < 0 || mba > 30 || mba % 2 != 0) return null;
        if (mba <= 2) return Step.START;
        if (mba == 4) return Step.MEET_MUDFOOT;
        if (mba == 6) return Step.CONFRONT;
        if (mba == 8) return Step.WEAPON;
        if (mba <= 12) return Step.RANGER;
        if (mba <= 18) return Step.MAGE;
        if (mba <= 24) return Step.WARRIOR;
        return Step.FINISH;
    }

    /** Where Mudfoot has to be spoken to at this stage; the three "unless he follows" stages skip it once he carries the spear. */
    static WorldPoint mudfootAt(int mba, boolean followingWithSpear) {
        switch (mba) {
            case 14: return RANGER_MUDFOOT;
            case 16: return followingWithSpear ? null : RANGER_MUDFOOT;
            case 20: return MAGE_MUDFOOT;
            case 22: return followingWithSpear ? null : MAGE_MUDFOOT;
            case 26: return WARRIOR_MUDFOOT;
            case 28: return followingWithSpear ? null : WARRIOR_MUDFOOT;
            default: return null;
        }
    }

    static boolean followsWithSpear(int followerVarp) {
        return followerVarp >>> 16 == NpcID.MBA_MUDFOOT_FOLLOWER_SPEAR;
    }

    /** The ranger only takes stab damage; Mudfoot says so for any other attack. */
    static boolean stabComplaint(String plainRead) {
        return plainRead.contains("do stab") || plainRead.contains("stabby");
    }

    static boolean combatOutlaw(int npcId) {
        return COMBAT_OUTLAWS.contains(npcId);
    }

    /** Worn item id -> magic attack bonus; the ones below zero make spells splash. */
    static List<Integer> negativeMagic(Map<Integer, Integer> magicBonusById) {
        return magicBonusById.entrySet().stream().filter(e -> e.getValue() < 0).map(Map.Entry::getKey).collect(Collectors.toList());
    }

    /** What the last outlaw left, by progress: the step has usually moved on by the time it is picked up. */
    static Set<Integer> dropFor(int mba) {
        switch (mba) {
            case 14: case 16: return RANGER_DROP;
            case 20: case 22: return MAGE_DROP;
            case 26: return WARRIOR_DROP;
            default: return null;
        }
    }

    private void markFought() {
        fought = true;
        if (!known) pendingDrop = step == Step.RANGER ? RANGER_DROP : step == Step.MAGE ? MAGE_DROP : step == Step.WARRIOR ? WARRIOR_DROP : null;
    }

    /** After a near arrival the walker can still be moving and cancel the next click. */
    private static void settle() {
        Global.sleepUntil(() -> !Rs2Player.isMoving(), 3000);
    }

    /** Dialogue text holds line breaks that read as spaces ("grab<br>poker"). */
    static String plain(String text) {
        return text.replace("<br>", " ").toLowerCase(Locale.ENGLISH);
    }

    /** Quest progress the game shows: the stage varbit, XP, or what is carried or worn. */
    static Object progressMark(int stage, AccountSnapshot s) {
        long xp = s.getXp().values().stream().mapToLong(Integer::longValue).sum();
        return Arrays.asList(stage, xp, s.getInventory(), s.getEquipment());
    }

    /** Only confirmed progress resets the failure count; a different reply alone does not (U1). */
    void observe(Object mark) {
        if (!Objects.equals(mark, progressMark)) failures = 0;
        progressMark = mark;
    }

    /** A second talk with no progress since the last one counts as a failure, whatever the reply said. */
    Outcome heard(String read, String who) {
        boolean same = read.equals(lastRead);
        boolean moved = !talked || !Objects.equals(progressMark, markAtLastTalk);
        lastRead = read;
        markAtLastTalk = progressMark;
        talked = true;
        if (same) return fail(who + " said the same again");
        if (!moved) return fail(who + " answered but the quest did not move on");
        return Outcome.cont();
    }

    private Outcome walkTo(WorldPoint to, String place) {
        long now = System.currentTimeMillis();
        instanceSince = since(instanceSince, inInstance(), now);
        if (instanceSince != 0) {
            // the walker cannot path out of the fight's instance: wait for it to end rather than spend walk failures
            if (now - instanceSince < INSTANCE_WAIT_MS) return Outcome.cont();
            instanceSince = 0;
            return Outcome.parked("quest: still inside the fight's instance after " + INSTANCE_WAIT_MS / 1000
                    + "s, so the walk " + place + " cannot start; talk to Mudfoot or leave the instance by hand");
        }
        walkPlace = place;
        walking = true;
        try {
            if (Rs2Walker.walkTo(to, 3)) return Outcome.cont();
        } finally {
            walking = false;
        }
        return fail("could not reach " + place, true);
    }

    private static boolean inInstance() {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            net.runelite.api.WorldView wv = Microbot.getClient().getTopLevelWorldView();
            return wv != null && wv.getScene() != null && wv.getScene().isInstance();
        }).orElse(false);
    }

    private void next() {
        if (known) return;
        save(Step.values()[Math.min(step.ordinal() + 1, Step.values().length - 1)]);
    }

    /** The same words at another stage are not a repeat: what was heard last belongs to the stage it was heard at. */
    void forgetTalk() {
        lastRead = "";
        talked = false;
        markAtLastTalk = null;
    }

    /** When a condition was first seen holding; 0 while it does not. */
    static long since(long since, boolean holds, long now) {
        return !holds ? 0 : since == 0 ? now : since;
    }

    private void save(Step to) {
        if (to == step) return;
        log.info("Account Starter: quest step {} -> {}", step, to);
        step = to;
        forgetTalk();
        fought = false;
        styleSet = false;
        prepared = false;
        failures = 0;
        lootFails = 0;
        noOutlawSince = 0;
        fetches = 0;
        saveStep.accept(to.ordinal());
    }

    private Outcome fail(String why) {
        return fail(why, false);
    }

    private Outcome fail(String why, boolean walk) {
        log.info("Account Starter: quest: {}", why);
        return ++failures >= MAX_FAILURES ? Outcome.parked("quest: " + why) : walk ? Outcome.navigationFailed(why) : Outcome.interactionFailed(why);
    }
}
