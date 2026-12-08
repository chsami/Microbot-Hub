package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Skill;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.FreeSource;
import net.runelite.client.plugins.microbot.accountstarter.logic.HarlanClaim;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.LootRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.LoopRules;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.NeedResolver;
import net.runelite.client.plugins.microbot.accountstarter.logic.Resolution;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spots;
import net.runelite.client.plugins.microbot.accountstarter.logic.XpGuard;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.shop.Rs2Shop;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

@Slf4j
public final class Kit {
    private static final int MAX_FAILURES = 3;
    private static final int MAX_BANK_TRIPS = 4;
    private static final int MAX_DIALOGUE_STEPS = 15;
    /** walkToBankAndUseBank can click the booth while still walking: the bank may take a few seconds more to open. */
    static final int BANK_OPEN_MS = 8000;
    /**
     * Around Lumbridge the castle bank, never the "nearest" one: from the goblins that is Al Kharid through the
     * 10gp toll gate (live 2026-12-08). Null elsewhere: the walker's nearest bank.
     */
    static BankLocation bankFor(WorldPoint at) {
        if (at != null && at.getPlane() <= 2 && at.distanceTo2D(LUMBRIDGE) <= LUMBRIDGE_AREA) return BankLocation.LUMBRIDGE_TOP;
        return null;
    }

    private static final WorldPoint LUMBRIDGE = new WorldPoint(3222, 3218, 0);
    private static final int LUMBRIDGE_AREA = 100;

    /** Tiles from a bank at which a top-up is worth the detour. */
    private static final int BANK_NEAR = 15;
    /** Free slots below which loose loot alone is worth a bank trip. */
    private static final int JUNK_FULL = 4;

    /**
     * Walks to and opens a bank. A new account's first open shows the bank tutorial, which swallows every deposit
     * and withdraw click until closed; the client's BankTutorialEvent looks for "Close" text and misses its X.
     */
    static boolean openBank() {
        if (!Rs2Bank.isOpen()) {
            // the walker can report a failed walk after its last step already clicked the booth (live 2026-12-08)
            BankLocation bank = bankFor(Rs2Player.getWorldLocation());
            boolean clicked = bank != null ? Rs2Bank.walkToBankAndUseBank(bank) : Rs2Bank.walkToBankAndUseBank();
            if (!Global.sleepUntil(Rs2Bank::isOpen, clicked ? BANK_OPEN_MS : 3000)) return false;
        }
        if (Rs2Widget.clickWidget(InterfaceID.Screenhighlight.CLOSE)) {
            Global.sleepUntil(() -> Rs2Widget.isHidden(InterfaceID.Screenhighlight.CLOSE), 3000);
        }
        return true;
    }
    private static final Set<Integer> WHOLE_STACK = Set.of(ItemID.FISHING_BAIT, ItemID.FEATHER);
    private static final int MAX_STEPS = 40;
    private static final int MAX_SHOP_CLICKS = 30;
    private static final Set<Integer> NEVER_DEPOSIT = new HashSet<>(Set.of(ApTask.LAMP_ID, ApTask.QUEST_LAMP_ID, ApTask.VOUCHER_ID));

    static {
        NEVER_DEPOSIT.addAll(ApTask.STARTER_KIT_IDS);
    }

    private final ApTask task;
    private final Choices choices;
    private final Supplier<AccountSnapshot> snapshots;
    private final ApPace pace;
    private final Random random;
    private final Function<AccountSnapshot, List<Integer>> carryAlso;
    /** Coins the spending limit still allows for shops. */
    private final IntSupplier shopBudget;
    /** Told what a shop trip really spent, so the script adds it to the persisted coins-spent counter. */
    private final IntConsumer spent;

    private int failures;
    private int bankTrips;
    private int steps;

    public Kit(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random) {
        this(task, choices, snapshots, pace, random, s -> List.of());
    }

    public Kit(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random,
               Function<AccountSnapshot, List<Integer>> carryAlso) {
        this(task, choices, snapshots, pace, random, carryAlso, () -> walletBudget.getAsInt(), n -> walletSpent.accept(n));
    }

    // The script's spending limit, shared by every kit it builds. Unset (a test, a stopped script): shops stay shut.
    private static volatile IntSupplier walletBudget = () -> 0;
    private static volatile IntConsumer walletSpent = n -> { };

    /** Set at script start, cleared at stop, so a restart never inherits another account's budget. */
    public static void useWallet(IntSupplier budget, IntConsumer spent) {
        walletBudget = budget;
        walletSpent = spent;
    }

    public static void clearWallet() {
        useWallet(() -> 0, n -> { });
    }

    public Kit(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random,
               Function<AccountSnapshot, List<Integer>> carryAlso, IntSupplier shopBudget, IntConsumer spent) {
        this.shopBudget = shopBudget;
        this.spent = spent;
        this.carryAlso = carryAlso;
        this.task = task;
        this.choices = choices;
        this.snapshots = snapshots;
        this.pace = pace;
        this.random = random;
    }

    /** The shop is out of budget, but enough is owned for the planner's "all there is for now": no park. */
    static boolean shopSkippable(int owned, int least) {
        return owned >= least;
    }

    public Outcome prepare(List<Need> needs, Set<Integer> keep) {
        if (++steps > MAX_STEPS) return Outcome.parked("the kit did not finish in " + MAX_STEPS + " steps");
        AccountSnapshot s = snapshots.get();
        List<Need> fromBank = new ArrayList<>();
        for (Need n : needs) {
            if (carried(n, s) >= n.getQuantity()) continue;
            Resolution r = NeedResolver.resolve(n, s, false, shopBudget.getAsInt(), id -> 0, 1);
            switch (r.getKind()) {
                case PARK:
                    return Outcome.parked(r.getReason());
                case CLAIM_REWARD:
                    return Outcome.natural(r.getReason());
                case FREE:
                    if (n.getFree() == FreeSource.CATCH_AND_COOK) return Outcome.missing(r.getReason());
                    if (n.getFree() == FreeSource.HARLAN) return harlan(n);
                    if (n.getFree() == FreeSource.LOWE || n.getFree() == FreeSource.AUBURY) {
                        int left = shopBudget.getAsInt();
                        int price = Needs.shopPrice(n.getBuyItemId());
                        if (left < price) {
                            // the planner resolved this need as owned when it had enough: carry on with what is held
                            if (shopSkippable(n.getAnyOf().stream().mapToInt(s::owned).sum(), n.getLeast())) continue;
                            return Outcome.parked(NeedResolver.spendingLimit(n.getLabel(), left));
                        }
                        return shop(n, s, (int) needs.stream().filter(x -> x.getFree() == n.getFree()).count());
                    }
                    return tutor(n, s);
                default:
                    int owned = n.getAnyOf().stream().mapToInt(s::owned).sum();
                    // below the minimum the task cannot run; a top-up to the full amount waits until a bank is at hand,
                    // so a restart mid-task does not teleport home for one fish (live 2026-12-08)
                    boolean short_ = carried(n, s) < Math.min(n.getMinimum(), owned);
                    boolean topUp = carried(n, s) < Math.min(n.getQuantity(), owned) && (Rs2Bank.isOpen() || Rs2Bank.isNearBank(BANK_NEAR));
                    if (!s.isBankKnown() || short_ || topUp) fromBank.add(n);
            }
        }
        List<Integer> picks = LoopRules.gearPicks(task, s, choices);
        List<Integer> extras = extras(s);
        Set<Integer> wanted = new HashSet<>(keep);
        wanted.addAll(extras);
        wanted.addAll(NEVER_DEPOSIT);
        wanted.addAll(picks);
        if (burying()) wanted.addAll(LootRules.BONES);
        needs.forEach(n -> wanted.addAll(n.getAnyOf()));
        // loose loot (coins, drops) is banked on a trip that happens anyway, or when the bag is nearly full
        boolean junk = s.getInventory().keySet().stream().anyMatch(id -> !wanted.contains(id)) || !s.getNotedInventory().isEmpty();
        boolean deposit = junk && (Rs2Bank.isOpen() || Rs2Bank.isNearBank(BANK_NEAR) || s.getFreeSlots() < JUNK_FULL);
        boolean pickInBank = picks.stream().anyMatch(id -> !s.getInventory().containsKey(id) && !s.getEquipment().containsKey(id));
        boolean extraInBank = extrasMissing(extras, s.getInventory()).keySet().stream().anyMatch(s.getBank()::containsKey);
        // a bank already open (Jon's claim) is used to put the gear on too, rather than shut and reopened
        boolean wearAtOpenBank = Rs2Bank.isOpen()
                && picks.stream().anyMatch(id -> s.getInventory().containsKey(id) && !s.getEquipment().containsKey(id));
        if (deposit || pickInBank || extraInBank || !fromBank.isEmpty() || wearAtOpenBank) {
            return bank(s, wanted, fromBank, picks, extras);
        }
        // Jon's claim may have left the bank open: nothing to do there, so shut it before wearing anything
        if (Rs2Bank.isOpen()) {
            Rs2Bank.closeBank();
            Global.sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
            return Outcome.cont();
        }
        // metal lowers ranged and magic accuracy
        boolean tookOff = false;
        for (int id : GearPlan.takeOff(task.skill())) {
            if (!s.getEquipment().containsKey(id)) continue;
            Global.sleep((int) pace.reactionMs(random));
            if (!Rs2Equipment.unEquip(id) || !Global.sleepUntil(() -> !Rs2Equipment.isWearing(id), 2000)) {
                return fail("could not take off item " + id);
            }
            tookOff = true;
        }
        if (tookOff) return Outcome.cont();
        boolean wore = false;
        for (int id : picks) {
            // a spare of what is already worn is not a reason to wear it again, or the kit never ends
            if (!s.getInventory().containsKey(id) || s.getEquipment().containsKey(id)) continue;
            Outcome o = equip(id);
            if (o.getKind() != Outcome.Kind.CONTINUE) return o;
            wore = true;
        }
        return wore ? Outcome.cont() : Outcome.done("kit ready for " + task.name());
    }

    private List<Integer> extras(AccountSnapshot s) {
        return new ArrayList<>(carryAlso.apply(s));
    }

    public static Map<Integer, Integer> extrasMissing(List<Integer> extras, Map<Integer, Integer> inventory) {
        Map<Integer, Integer> out = new LinkedHashMap<>();
        extras.forEach(id -> out.merge(id, 1, Integer::sum));
        out.replaceAll((id, n) -> WHOLE_STACK.contains(id) ? (inventory.containsKey(id) ? 0 : 1) : n - inventory.getOrDefault(id, 0));
        out.values().removeIf(n -> n <= 0);
        return out;
    }

    private Outcome bank(AccountSnapshot s, Set<Integer> wanted, List<Need> fromBank, List<Integer> picks, List<Integer> extras) {
        if (++bankTrips > MAX_BANK_TRIPS) {
            return Outcome.parked("could not sort the kit at the bank");
        }
        if (!Rs2Bank.isOpen()
                && !openBank()) {
            return fail("could not open a bank");
        }
        Predicate<Rs2ItemModel> unwanted = depositable(wanted, burying());
        if (Rs2Inventory.items().anyMatch(unwanted)) {
            Global.sleep((int) pace.reactionMs(random));
            Rs2Bank.depositAll(unwanted);
            Global.sleepUntil(() -> Rs2Inventory.items().noneMatch(unwanted), 3000);
        }
        // the walk and the deposit changed what is carried: size the withdrawals from now, not from before
        AccountSnapshot fresh = snapshots.get();
        boolean withdraws = !fromBank.isEmpty() || picks.stream().anyMatch(Rs2Bank::hasItem) || extras.stream().anyMatch(Rs2Bank::hasItem);
        if (withdraws && !itemMode()) {
            Rs2Bank.closeBank();
            return fail("could not switch the bank to withdraw items, not notes");
        }
        for (Need n : fromBank) {
            int missing = n.getQuantity() - carried(n, fresh);
            if (missing <= 0) continue;
            n.getAnyOf().stream().filter(Rs2Bank::hasItem).findFirst().ifPresent(id -> withdraw(id, missing, false));
        }
        for (int id : picks) {
            if (!fresh.getInventory().containsKey(id) && !fresh.getEquipment().containsKey(id) && Rs2Bank.hasItem(id)) {
                withdraw(id, 1, false);
            }
        }
        extrasMissing(extras, fresh.getInventory()).forEach((id, missing) -> {
            if (Rs2Bank.hasItem(id)) withdraw(id, missing, WHOLE_STACK.contains(id));
        });
        // put the gear on from the bank screen and bank what it replaced, so the bank shuts once with the kit matching;
        // anything not worn here is worn from the bag after the close, as before
        boolean woreHere = false;
        for (int id : picks) {
            if (!Rs2Inventory.hasItem(id) || Rs2Equipment.isWearing(id)) continue;
            Global.sleep((int) pace.reactionMs(random));
            // one miss does not end the visit (live 2026-12-08: the Magic kit reopened the bank for its robes)
            if (Rs2Bank.wearItem(id) && Global.sleepUntil(() -> Rs2Equipment.isWearing(id), 2000)) woreHere = true;
            else log.info("Account Starter: kit: could not wear {} at the bank", id);
        }
        if (Rs2Inventory.items().anyMatch(unwanted)) {
            Global.sleep((int) pace.reactionMs(random));
            Rs2Bank.depositAll(unwanted);
            Global.sleepUntil(() -> Rs2Inventory.items().noneMatch(unwanted), 3000);
        }
        Rs2Bank.closeBank();
        Global.sleepUntil(() -> !Rs2Bank.isOpen(), 2000);
        return Outcome.cont();
    }

    /** Ids are canonical, so a noted item matches by its unnoted id (depositAll(int) would never match it). */
    static Predicate<Rs2ItemModel> depositable(Set<Integer> keep) {
        return depositable(keep, false);
    }

    static Predicate<Rs2ItemModel> depositable(Set<Integer> keep, boolean burying) {
        return item -> deposits(item.isNoted() ? item.getUnNotedId() : item.getId(), item.isNoted(), keep, burying);
    }

    public static boolean deposits(int id, boolean noted, Set<Integer> keep, boolean burying) {
        if (NEVER_DEPOSIT.contains(id)) return false;
        if (burying && LootRules.BONES.contains(id)) return false;
        return noted || !keep.contains(id);
    }

    public static boolean withdrawReady(boolean bankOpen, boolean noteMode) {
        return bankOpen && !noteMode;
    }

    private static boolean itemMode() {
        if (withdrawReady(Rs2Bank.isOpen(), Rs2Bank.hasWithdrawAsNote())) return true;
        Rs2Bank.setWithdrawAsItem();
        return withdrawReady(Rs2Bank.isOpen(), Rs2Bank.hasWithdrawAsNote());
    }

    private boolean burying() {
        return choices.isBury() && XpGuard.allowed(Action.BURY, choices.getProtectedSkills());
    }

    /** Never withdraws with the bank shut or in note mode; true only once the unnoted quantity rose. */
    private boolean withdraw(int id, int quantity, boolean all) {
        if (!itemMode()) {
            log.info("Account Starter: kit: bank not open in item mode, skipped withdrawing item {}", id);
            return false;
        }
        Global.sleep((int) pace.reactionMs(random));
        int before = Rs2Inventory.itemQuantity(id);
        if (all) Rs2Bank.withdrawAll(id);
        else if (quantity <= 1) Rs2Bank.withdrawOne(id);
        else Rs2Bank.withdrawX(id, quantity);
        return Global.sleepUntil(() -> Rs2Inventory.itemQuantity(id) > before, 2000);
    }

    private Outcome equip(int id) {
        Global.sleep((int) pace.reactionMs(random));
        if (!Rs2Inventory.wield(id) || !Global.sleepUntil(() -> Rs2Equipment.isWearing(id), 2000)) {
            return fail("could not wear item " + id);
        }
        return Outcome.cont();
    }

    static int stockUp(int missing, int canPay, int stack, boolean extra) {
        if (missing <= 0) return 0;
        int rounded = (missing + stack - 1) / stack * stack + (extra ? stack : 0);
        return Math.max(0, Math.min(rounded, canPay));
    }

    /** What is still to buy: the shop may sell fewer than the click asked for when its stock runs out. */
    static int shopLeft(int want, int bought) {
        return Math.max(0, want - bought);
    }

    static int shopClick(int left) {
        return left >= 50 ? 50 : left >= 10 ? 10 : left >= 5 ? 5 : 1;
    }

    private Outcome shop(Need n, AccountSnapshot s, int sharers) {
        String npc = n.getFree().tutorName();
        int item = n.getBuyItemId();
        int have = n.getAnyOf().stream().mapToInt(s::owned).sum();
        int canPay = Math.min(s.getCoins(), shopBudget.getAsInt()) / (Needs.shopPrice(item) * Math.max(1, sharers));
        int want = stockUp(n.getQuantity() - have, canPay, item == ItemID.BRONZE_ARROW ? 50 : 10, random.nextInt(3) == 0);
        if (want == 0) return Outcome.parked("no coins for " + n.getLabel() + " at " + npc);
        if (Rs2Inventory.itemQuantity(ItemID.COINS) < want * Needs.shopPrice(item)) {
            if (!Rs2Bank.isOpen()
                    && !openBank()) {
                return fail("could not open a bank");
            }
            // the price climbs as stock falls: bring all the coins the trip could use
            Rs2Bank.withdrawAll(ItemID.COINS);
            Global.sleepUntil(() -> Rs2Inventory.hasItem(ItemID.COINS), 2000);
            Rs2Bank.closeBank();
        }
        if (!Detour.walkTo(Spots.VARROCK.get(npc), 4)) return fail("could not reach " + npc, true);
        if (!Rs2Shop.openShop(npc, true) || !Global.sleepUntil(Rs2Shop::isOpen, 5000)) return fail(npc + "'s shop did not open");
        int before = Rs2Inventory.itemQuantity(item);
        int coinsBefore = Rs2Inventory.itemQuantity(ItemID.COINS);
        int cap = shopBudget.getAsInt();
        try {
            for (int i = 0, bought = 0; shopLeft(want, bought) > 0 && i < MAX_SHOP_CLICKS; i++) {
                int last = Rs2Inventory.itemQuantity(item);
                int size = shopClick(shopLeft(want, bought));
                // prices climb as stock falls: never let one more click pass the spending limit
                if (coinsBefore - Rs2Inventory.itemQuantity(ItemID.COINS) + size * Needs.shopPrice(item) * 2 > cap) size = 1;
                if (coinsBefore - Rs2Inventory.itemQuantity(ItemID.COINS) + Needs.shopPrice(item) * 2 > cap) break;
                Global.sleep((int) pace.reactionMs(random));
                if (!Rs2Shop.buyItem(item, String.valueOf(size)) || !Global.sleepUntil(() -> Rs2Inventory.itemQuantity(item) > last, 2400)) break;
                bought = Rs2Inventory.itemQuantity(item) - before;
            }
        } finally {
            spent.accept(Math.max(0, coinsBefore - Rs2Inventory.itemQuantity(ItemID.COINS)));
        }
        Rs2Shop.closeShop();
        return Rs2Inventory.itemQuantity(item) > before ? Outcome.cont() : fail(npc + " sold no " + n.getLabel());
    }

    /** Talk-to, not his Claim-weapons option: that gives nothing. */
    private Outcome harlan(Need n) {
        if (!Rs2Walker.walkTo(MudfootActivity.HARLAN, 3)) return fail("could not reach Captain Harlan", true);
        Rs2NpcModel harlan = Microbot.getRs2NpcCache().query().fromWorldView().withNames("Captain Harlan").nearestOnClientThread();
        if (harlan == null) return fail("Captain Harlan is not here");
        Global.sleep((int) pace.reactionMs(random));
        if (!HumanClick.npc(harlan, "Talk-to") || !Global.sleepUntil(Rs2Dialogue::isInDialogue, 5000)) return fail("Captain Harlan did not answer");
        String set = n.getAnyOf().contains(GearPlan.AIR) || n.getAnyOf().contains(GearPlan.MIND)
                ? "Could I have a staff and some runes?" : "Could I have a shortbow and some arrows?";
        BreakHandlerScript.setLockState(true);
        try {
            converse(List.of("Do you have any weapons I could have?", set));
            // he offers the other sets next: the menu is closed, not answered
            Dialogs.close();
        } finally {
            BreakHandlerScript.setLockState(false);
        }
        // counted even when he refuses, so a claim too soon is not repeated
        HarlanClaim.claimed(System.currentTimeMillis());
        return Outcome.cont();
    }

    private Outcome tutor(Need n, AccountSnapshot s) {
        Skill skill = task.skill();
        WorldPoint tile = Spots.TUTORS.get(skill);
        int npcId = tutorId(skill);
        if (tile == null || npcId == 0) {
            return Outcome.parked(n.getLabel() + ": no tutor for " + skill);
        }
        if (!Rs2Walker.walkTo(tile, 4)) {
            return fail("could not reach the " + skill + " tutor", true);
        }
        Rs2NpcModel npc = Microbot.getRs2NpcCache().query().fromWorldView().withId(npcId).nearestOnClientThread();
        if (npc == null) {
            return fail("the " + skill + " tutor is not here");
        }
        Global.sleep((int) pace.reactionMs(random));
        if (!HumanClick.npc(npc, "Talk-to") || !Global.sleepUntil(Rs2Dialogue::isInDialogue, 5000)) {
            return fail("the " + skill + " tutor did not answer");
        }
        BreakHandlerScript.setLockState(true);
        try {
            converse(toolOptions(skill));
        } finally {
            BreakHandlerScript.setLockState(false);
        }
        if (!Global.sleepUntil(() -> n.getAnyOf().stream().anyMatch(Rs2Inventory::hasItem), 3000)) {
            return fail("the " + skill + " tutor gave no " + n.getLabel());
        }
        return Outcome.cont();
    }

    private void converse(List<String> options) {
        for (int step = 0; step < MAX_DIALOGUE_STEPS; step++) {
            if (!Global.sleepUntil(Rs2Dialogue::isInDialogue, 2000)) break;
            if (Rs2Dialogue.hasSelectAnOption()) {
                String pick = options.stream().filter(Rs2Dialogue::hasDialogueOption).findFirst().orElse(null);
                if (pick == null) break;
                Global.sleep((int) pace.reactionMs(random));
                if (!Rs2Dialogue.clickOption(pick)) break;
                Global.sleepUntil(() -> !Rs2Dialogue.hasSelectAnOption(), 3000);
                continue;
            }
            String text = Rs2Dialogue.getDialogueText();
            if (text == null) break;
            Global.sleep((int) pace.readMs(text, random));
            Rs2Dialogue.clickContinue();
            Global.sleepUntil(() -> !Rs2Dialogue.isInDialogue() || !text.equals(Rs2Dialogue.getDialogueText()), 3000);
        }
    }

    private Outcome fail(String reason) {
        return fail(reason, false);
    }

    private Outcome fail(String reason, boolean walk) {
        log.info("Account Starter: kit: {}", reason);
        return ++failures >= MAX_FAILURES ? Outcome.parked(reason) : walk ? Outcome.navigationFailed(reason) : Outcome.interactionFailed(reason);
    }

    private static int carried(Need n, AccountSnapshot s) {
        return n.getAnyOf().stream().mapToInt(s::carried).sum();
    }

    private static int tutorId(Skill skill) {
        switch (skill) {
            case FISHING: return NpcID.FINLAY;
            case WOODCUTTING: return NpcID.WILFRED;
            case MINING: return NpcID.MONLUM;
            default: return 0;
        }
    }

    static List<String> toolOptions(Skill skill) {
        switch (skill) {
            case FISHING: return List.of("fishing tools");
            case WOODCUTTING: return List.of("any tools", "Both please", "An axe please", "A tinderbox please");
            default: return List.of("have a pickaxe");
        }
    }
}
