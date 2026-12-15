package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.Locale;
import java.util.ArrayList;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.api.Skill;
import net.runelite.api.EquipmentInventorySlot;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.accountstarter.AccountStarterConfig;
import net.runelite.client.plugins.microbot.accountstarter.ResumeStore;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankView;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.JonReply;
import net.runelite.client.plugins.microbot.accountstarter.logic.ResumeState;
import net.runelite.client.plugins.microbot.accountstarter.logic.RewardSpace;
import net.runelite.client.plugins.microbot.accountstarter.logic.StepCheck;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

@Slf4j
public final class JonActivity implements Activity {
    public static final String OPTED_OUT = "account opted out of Adventure Paths";
    public static final String NOT_REJOINED = "Adventurer Jon did not take the account back into Adventure Paths; rejoin by hand";
    static final String REJOINED = "rejoined Adventure Paths";
    // the participation varbit can lag the dialogue by a tick or two
    static final long REJOIN_CONFIRM_MS = 5000;
    static final String TOO_FULL = "inventory too full for Jon's rewards";
    private static final int MAX_FAILURES = 3;
    private static final int MAX_UNKNOWN = 2;
    private static final int MAX_SPACE_TRIPS = 2;
    /** Each part claim gave something, so these are not failures; the bound only stops a loop that never ends. */
    private static final int MAX_PART_CLAIMS = 10;
    private static final int MAX_DIALOGUE_STEPS = 20;
    // the kit opens into 12 items
    private static final int KIT_SLOTS = 12;

    private final boolean kit;
    private final List<ApTask> unclaimed;
    private final ResumeStore store;
    private final String accountKey;
    private final ResumeState state;
    private final ApPace pace;
    private final Random random;
    private final AccountStarterConfig config;
    private final boolean burying;

    private boolean started;
    private boolean rejoin;
    private long rejoinAskedAt;
    private boolean needBank;
    private JonReply claimed;
    private final Set<Integer> usedLater;
    private int failures;
    private int unknowns;
    private int spaceTrips;
    private int partClaims;
    private boolean saidNoSpace;
    /** Members world and membership at the first tick: only then does "members rewards left" mean claim again. */
    private boolean membersClaim;
    private final IntSupplier membersClaimedNow;
    private int membersSeen;
    private boolean membersGraced;
    /** Jon did not hand over a members reward: the script stops asking for them this session. */
    private boolean membersStalled;
    private final Hands hands;

    public JonActivity(Decision.Kind kind, List<ApTask> unclaimed, ResumeStore store, String accountKey,
                       ResumeState state, ApPace pace, Random random, AccountStarterConfig config, boolean burying,
                       Set<Integer> usedLater, IntSupplier membersClaimedNow) {
        this.hands = Hands.live();
        this.membersClaimedNow = membersClaimedNow;
        if (kind != Decision.Kind.STARTER_KIT && kind != Decision.Kind.CLAIM_AT_JON) {
            throw new IllegalArgumentException("JonActivity cannot run " + kind);
        }
        this.kit = kind == Decision.Kind.STARTER_KIT;
        this.unclaimed = List.copyOf(unclaimed);
        this.usedLater = Set.copyOf(usedLater);
        this.store = store;
        this.accountKey = accountKey;
        this.state = state;
        this.pace = pace;
        this.random = random;
        this.config = config;
        this.burying = burying;
    }

    @Override
    public String describe() {
        return kit ? "Getting the starter kit from Adventurer Jon" : "Claiming rewards from Adventurer Jon";
    }

    @Override
    public Outcome tick(AccountSnapshot s) {
        if (!started) {
            started = true;
            rejoin = !s.getProgress().isParticipating();
            membersClaim = s.isMembersWorld() && s.isMembers();
            membersSeen = StepCheck.membersClaims(s);
            needBank = !rejoin && s.getFreeSlots() < slotsWanted(s);
        }
        if (rejoinAskedAt > 0) {
            return confirmRejoin(s.getProgress().isParticipating(), rejoinAskedAt, System.currentTimeMillis());
        }
        if (needBank) {
            return bank(s);
        }
        if (claimed != null) {
            return bankRewards(s);
        }
        if (kit && carriedKit(Rs2Inventory::hasItem) != 0) {
            Outcome o = openKit();
            if (o.getKind() == Outcome.Kind.DONE) {
                state.setStarterKitClaimed(true);
                store.save(accountKey, state);
            }
            return o;
        }
        Rs2NpcModel jon = Microbot.getRs2NpcCache().query().fromWorldView().withId(ApTask.JON_NPC_ID).nearestOnClientThread();
        boolean close = jon != null && s.getLocation() != null && jon.getWorldLocation() != null
                && s.getLocation().getPlane() == jon.getWorldLocation().getPlane()
                && s.getLocation().distanceTo2D(jon.getWorldLocation()) <= 8;
        if (!close && !Rs2Walker.walkTo(ApTask.JON_TILE, 4)) {
            Events.emit("walk", "target", "Adventurer Jon", "result", "failed");
            return fail("could not reach Adventurer Jon", true);
        }
        if (jon == null) {
            jon = Microbot.getRs2NpcCache().query().fromWorldView().withId(ApTask.JON_NPC_ID).nearestOnClientThread();
        }
        if (jon == null) {
            return fail("Adventurer Jon not found");
        }
        Global.sleep((int) pace.reactionMs(random));
        // an opted-out account is only offered to rejoin through Talk-to
        if (!HumanClick.npc(jon, kit || rejoin ? "Talk-to" : "Claim")) {
            return fail("could not click Adventurer Jon");
        }
        if (!Global.sleepUntil(Rs2Dialogue::isInDialogue, 5000)) {
            return fail("Adventurer Jon did not answer");
        }
        JonReply reply;
        BreakLock.lock();
        try {
            reply = converse();
            // Jon reopens his menu after answering; close it so the next step does not read it
            Dialogs.close();
        } finally {
            BreakLock.unlock();
        }
        store.save(accountKey, state);
        return settle(reply);
    }

    /** Stops only once the participation varbit has had time to update and still reads 0. */
    static Outcome confirmRejoin(boolean participating, long askedAt, long now) {
        if (participating) {
            return Outcome.done(REJOINED);
        }
        return now - askedAt < REJOIN_CONFIRM_MS ? Outcome.cont() : Outcome.unavailable(NOT_REJOINED);
    }

    @Override
    public void abort() {
        Rs2Walker.setTarget(null);
        BreakLock.unlock();
    }

    Outcome settle(JonReply reply) {
        switch (reply) {
            case KIT_GIVEN:
            case KIT_ALREADY_CLAIMED:
                state.setStarterKitClaimed(true);
                store.save(accountKey, state);
                return reply == JonReply.KIT_GIVEN ? openKit() : Outcome.done("starter kit already claimed");
            case ALL_GIVEN_MEMBERS_LEFT:
                if (membersClaim && ++partClaims <= MAX_PART_CLAIMS && membersProgress(membersClaimedNow.getAsInt())) {
                    return Outcome.cont();
                }
                membersStalled |= membersClaim;
                // on a free world, past the bound, or with no members claim gained, it is as good as ALL_GIVEN
            case ALL_GIVEN:
                if (!rewardsCarried().isEmpty()) {
                    claimed = reply;
                    return Outcome.cont();
                }
                return Outcome.done("Jon: " + reply);
            case MEMBERS_LEFT_ONLY:
                membersStalled = true;
                return Outcome.done("Jon: " + reply);
            case NO_REWARDS:
                return Outcome.done("Jon: " + reply);
            case NEED_SPACE_PART_GIVEN:
                // Jon handed over what fitted: bank it and claim again, so a claim never needs an empty bag
                if (++partClaims > MAX_PART_CLAIMS) {
                    return Outcome.parked(TOO_FULL);
                }
                needBank = true;
                saidNoSpace = true;
                return Outcome.cont();
            case NEED_SPACE_NOTHING_GIVEN:
                if (++spaceTrips > MAX_SPACE_TRIPS) {
                    return Outcome.parked(TOO_FULL);
                }
                needBank = true;
                saidNoSpace = true;
                return Outcome.cont();
            case NOT_PARTICIPATING:
                if (!config.allowOptIn()) {
                    return Outcome.unavailable(OPTED_OUT);
                }
                // the dialogue answered "Yes please" and confirmed; check the varbit before going on
                rejoinAskedAt = System.currentTimeMillis();
                return Outcome.cont();
            default:
                return ++unknowns >= MAX_UNKNOWN ? Outcome.parked("Adventurer Jon's reply was not recognised") : Outcome.cont();
        }
    }

    /** Another claim only pays when the members-claimed count rose since the last reply; one reply of grace for a late varbit. */
    boolean membersProgress(int now) {
        if (now > membersSeen) {
            membersSeen = now;
            return true;
        }
        if (membersGraced) return false;
        membersGraced = true;
        return true;
    }

    public boolean isMembersStalled() {
        return membersStalled;
    }

    private JonReply converse() {
        JonReply last = JonReply.UNKNOWN;
        for (int step = 0; step < MAX_DIALOGUE_STEPS; step++) {
            if (!Global.sleepUntil(Rs2Dialogue::isInDialogue, 2000)) {
                break;
            }
            if (Rs2Dialogue.hasSelectAnOption()) {
                // Jon reopens his menu after answering: stop instead of asking again
                if (last != JonReply.UNKNOWN && last != JonReply.NOT_PARTICIPATING) {
                    break;
                }
                if (!answer()) {
                    break;
                }
                Global.sleepUntil(() -> !Rs2Dialogue.hasSelectAnOption(), 3000);
                continue;
            }
            String text = readText();
            JonReply r = JonReply.parse(text);
            if (r != JonReply.UNKNOWN && r != JonReply.OPT_OUT_PROMPT) {
                last = r;
            }
            if (!text.isEmpty()) {
                state.setLastJonReply(text);
            }
            Global.sleep((int) pace.readMs(text, random));
            Rs2Dialogue.clickContinue();
            Global.sleepUntil(() -> !Rs2Dialogue.isInDialogue() || !text.equals(readText()), 3000);
        }
        return last;
    }

    private boolean answer() {
        Global.sleep((int) pace.reactionMs(random));
        if (Rs2Dialogue.hasDialogueOption("Yes please")) {
            return Rs2Dialogue.clickOption(config.allowOptIn() ? "Yes please" : "No thanks");
        }
        String question = Rs2Dialogue.getQuestion();
        // "Yes please" is followed by a second "Opt into Adventure Paths?" menu that needs a plain "Yes"
        if (config.allowOptIn() && question != null && question.toLowerCase().contains("opt into adventure paths")) {
            return Rs2Dialogue.clickOption("Yes", true);
        }
        if (JonReply.parse(question) == JonReply.OPT_OUT_PROMPT) {
            return Rs2Dialogue.clickOption("No", true);
        }
        return Rs2Dialogue.clickOption(kit ? "starter kits" : "claim my Adventure Path rewards");
    }

    private Outcome bank(AccountSnapshot s) {
        if (hands.bank().open() != BankView.LIVE) {
            return fail("the bank did not open");
        }
        int want = RewardSpace.bankTarget(slotsWanted(s), Rs2Inventory.emptySlotCount(), saidNoSpace, heldForGood());
        hands.waits().pause((int) pace.reactionMs(random));
        // a player clears the bag in one go, not exactly the slots needed; held items (lamps, kits) stay
        needBank = !freeSpace(hands, burying, want, Rs2Inventory::emptySlotCount);
        return needBank ? fail("could not free inventory space") : Outcome.cont();
    }

    /** One checked deposit of everything that may be banked, then the bank shut: true once {@code want} slots are free. */
    static boolean freeSpace(Hands h, boolean burying, int want, IntSupplier emptySlots) {
        if (h.bag().hasUnwanted(Set.of(), burying)) {
            h.bank().depositUnwanted(Set.of(), burying);
            if (!h.waits().until(() -> !h.bag().hasUnwanted(Set.of(), burying), 3000)) log.info("Account Starter: claim at Jon: the bag was not banked");
        }
        boolean free = emptySlots.getAsInt() >= want;
        h.bank().close();
        h.waits().until(() -> !h.bank().isOpen(), 2000);
        return free;
    }

    private Outcome bankRewards(AccountSnapshot s) {
        if (hands.bank().open() != BankView.LIVE) {
            return fail("the bank did not open");
        }
        Set<Integer> rewards = RewardSpace.toBank(unclaimed, usedLater);
        // what is carried now and is not a reward stays; what a worn upgrade replaces is banked with the rewards
        Set<Integer> keep = Rs2Inventory.items().map(i -> i.isNoted() ? i.getUnNotedId() : i.getId())
                .filter(id -> !rewards.contains(id)).collect(Collectors.toSet());
        keep.addAll(usedLater);
        String missed = wearAndBank(hands, upgrades(s), keep, burying, () -> rewardsCarried().isEmpty(), (int) pace.reactionMs(random));
        boolean left = !rewardsCarried().isEmpty();
        // the next task's kit sorts at this same open bank; a lamp, voucher or kit in the bag is used next, so close for it
        if (left || usedNext()) {
            hands.bank().close();
            hands.waits().until(() -> !hands.bank().isOpen(), 2000);
        }
        if (left) return fail("could not bank the rewards");
        return Outcome.done("Jon: " + claimed + ", rewards banked" + (missed == null ? "" : "; " + missed));
    }

    /**
     * A claimed reward that beats what is worn for the style in use goes on at this open bank, as a player would wear
     * a new sword or chainbody (live 2026-12-08: mithril was banked while the quest was fought in bronze).
     */
    private static List<Integer> upgrades(AccountSnapshot s) {
        Rs2ItemModel weapon = Rs2Equipment.get(EquipmentInventorySlot.WEAPON);
        String name = weapon == null || weapon.getName() == null ? "" : weapon.getName().toLowerCase(Locale.ENGLISH);
        Skill style = name.contains("staff") ? Skill.MAGIC : name.contains("bow") ? Skill.RANGED : Skill.ATTACK;
        List<Integer> picks = new ArrayList<>(GearPlan.bestArmour(s, style));
        GearPlan.bestWeapon(style, s).ifPresent(picks::add);
        return picks;
    }

    /**
     * Wears each carried upgrade at the open bank and banks everything not kept, each step checked. Null when every
     * upgrade went on; else which did not (a missed wear is reported, the rewards are banked all the same).
     */
    static String wearAndBank(Hands h, List<Integer> upgrades, Set<Integer> keep, boolean burying, BooleanSupplier banked, int reactionMs) {
        List<Integer> notWorn = new ArrayList<>();
        for (int id : upgrades) {
            if (h.bag().quantity(id) == 0 || h.bag().wearing(id)) continue;
            h.waits().pause(reactionMs);
            if (!h.bank().wear(id) || !h.waits().until(() -> h.bag().wearing(id), 2000)) notWorn.add(id);
        }
        if (h.bag().hasUnwanted(keep, burying)) {
            h.waits().pause(reactionMs);
            h.bank().depositUnwanted(keep, burying);
            h.waits().until(banked, 3000);
        }
        if (notWorn.isEmpty()) return null;
        log.info("Account Starter: claim at Jon: could not wear {}", notWorn);
        return "could not wear " + notWorn;
    }

    private static boolean usedNext() {
        return Rs2Inventory.hasItem(ApTask.LAMP_ID) || Rs2Inventory.hasItem(ApTask.QUEST_LAMP_ID)
                || Rs2Inventory.hasItem(ApTask.VOUCHER_ID) || carriedKit(Rs2Inventory::hasItem) != 0;
    }

    private List<Integer> rewardsCarried() {
        Set<Integer> rewards = RewardSpace.toBank(unclaimed, usedLater);
        return Rs2Inventory.items().filter(Kit.depositable(Set.of(), burying))
                .filter(i -> rewards.contains(i.isNoted() ? i.getUnNotedId() : i.getId()))
                .map(Rs2ItemModel::getId).distinct().collect(Collectors.toList());
    }

    /** The id of whichever starter kit is carried (the Combat kit or an alternative path's), 0 when none. */
    static int carriedKit(IntPredicate has) {
        return ApTask.STARTER_KIT_IDS.stream().mapToInt(Integer::intValue).filter(has).findFirst().orElse(0);
    }

    /** The Combat kit's option is "Search" (live 2026-12-08); "Open" is kept for any kit that still says it. */
    private static String kitAction(int id) {
        Rs2ItemModel kit = Rs2Inventory.get(id);
        String[] actions = kit == null ? null : kit.getInventoryActions();
        return actions != null && java.util.Arrays.asList(actions).contains("Open") ? "Open" : "Search";
    }

    private Outcome openKit() {
        Global.sleep((int) pace.reactionMs(random));
        int id = carriedKit(Rs2Inventory::hasItem);
        if (id == 0 || !Rs2Inventory.interact(id, kitAction(id))
                || !Global.sleepUntil(() -> !Rs2Inventory.hasItem(id), 3000)) {
            return fail("could not open the starter kit");
        }
        return Outcome.done("starter kit opened");
    }

    /** Slots to free: items that can never be banked (bones being buried, vouchers, lamps, kits) stay in the bag. */
    private int slotsWanted(AccountSnapshot s) {
        return RewardSpace.freeTarget(kit ? KIT_SLOTS
                : RewardSpace.slotsNeeded(unclaimed, s.getInventory(), s.getProgress().getPaths(), RewardSpace.membersPending(s)), heldForGood());
    }

    private int heldForGood() {
        return (int) Rs2Inventory.items().filter(Kit.depositable(Set.of(), burying).negate()).count();
    }

    private Outcome fail(String reason) {
        return fail(reason, false);
    }

    private Outcome fail(String reason, boolean walk) {
        log.info("Account Starter: claim at Jon: {}", reason);
        return ++failures >= MAX_FAILURES ? Outcome.parked(reason) : walk ? Outcome.navigationFailed(reason) : Outcome.interactionFailed(reason);
    }

    private static String readText() {
        String text = Rs2Dialogue.getDialogueText();
        if (!text.isEmpty()) {
            return text;
        }
        // item boxes ("gives you a ... starter kit") are not read by getDialogueText
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Widget w = Microbot.getClient().getWidget(InterfaceID.Objectbox.TEXT);
            return w == null || w.isHidden() ? null : w.getText();
        }).orElse("");
    }
}
