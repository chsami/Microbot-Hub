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
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Action;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankView;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Loadout;
import net.runelite.client.plugins.microbot.accountstarter.logic.PrepResult;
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
    private static final int MAX_STEPS = 40;
    private static final int MAX_SHOP_CLICKS = 30;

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

    private final Hands hands;
    /** Needs whose top-up came up short once with the minimum met: the bank is not visited again for them. */
    private final Set<String> settled = new HashSet<>();

    private int failures;
    private int bankTrips;
    private int steps;

    public Kit(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random) {
        this(task, choices, snapshots, pace, random, s -> List.of());
    }

    public Kit(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random,
               Function<AccountSnapshot, List<Integer>> carryAlso) {
        this(task, choices, snapshots, pace, random, carryAlso, () -> walletBudget.getAsInt(), n -> walletSpent.accept(n), Hands.live());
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
        this(task, choices, snapshots, pace, random, carryAlso, shopBudget, spent, Hands.live());
    }

    public Kit(ApTask task, Choices choices, Supplier<AccountSnapshot> snapshots, ApPace pace, Random random,
               Function<AccountSnapshot, List<Integer>> carryAlso, IntSupplier shopBudget, IntConsumer spent, Hands hands) {
        this.hands = hands;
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

    /**
     * A fresh attempt for a kit that is kept between bank visits: the step, trip and failure caps start again, while
     * what was learned (a top-up that came up short) is remembered, so the next visit is not a repeat of the last.
     */
    public void restart() {
        steps = 0;
        bankTrips = 0;
        failures = 0;
    }

    public Outcome prepare(List<Need> needs, Set<Integer> keep) {
        if (++steps > MAX_STEPS) return Outcome.parked("the kit did not finish in " + MAX_STEPS + " steps");
        AccountSnapshot s = snapshots.get();
        List<Need> candidates = new ArrayList<>();
        for (Need n : needs) {
            if (carried(n, s) >= n.getQuantity()) continue;
            // a need below its minimum is a fresh problem, whatever a top-up did earlier
            if (carried(n, s) < n.getMinimum()) settled.remove(n.getLabel());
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
                            if (shopSkippable(n.getAnyOf().stream().mapToInt(s::owned).sum(), n.getLeast())) {
                                // ... but what sits in the bank is carried, or the kit reports ready with none in hand
                                if (bankHolds(n, s)) candidates.add(n);
                                continue;
                            }
                            return Outcome.parked(NeedResolver.spendingLimit(n.getLabel(), left));
                        }
                        return shop(n, s, (int) needs.stream().filter(x -> x.getFree() == n.getFree()).count());
                    }
                    return tutor(n, s);
                default:
                    candidates.add(n);
            }
        }
        Loadout l = Loadout.forTask(task, s, choices, needs, extras(s), keep);
        boolean open = hands.bank().isOpen();
        // bury any leftover bones in the bag before banking or starting the next task
        if (!open && l.isBurying()) {
            int bone = s.getInventory().keySet().stream().filter(LootRules.BONES::contains).findFirst().orElse(0);
            if (bone != 0) {
                int before = hands.bag().quantity(bone);
                hands.waits().pause((int) pace.reactionMs(random));
                if (hands.bag().bury(bone)) {
                    hands.waits().until(() -> hands.bag().quantity(bone) < before, 2400);
                    return Outcome.cont();
                }
            }
        }
        // take off unwanted gear (metal for ranged/magic, arrows off-ranged) before opening the bank when the bag has room for all of it
        long toRemove = l.getTakeOff().stream().filter(s.getEquipment()::containsKey).count();
        if (!open && toRemove > 0 && s.getFreeSlots() >= toRemove) {
            Outcome took = takeOff(l, s);
            if (took != null) return took;
        }
        BankPlan plan = BankPlan.diff(l, candidates, s, open, open || hands.bank().nearBank(BANK_NEAR), settled);
        if (plan.needed()) return bank(l, candidates);
        // Jon's claim may have left the bank open: nothing to do there, so shut it before wearing anything
        if (open) {
            hands.bank().close();
            hands.waits().until(() -> !hands.bank().isOpen(), 2000);
            return Outcome.cont();
        }
        Outcome took = takeOff(l, s);
        if (took != null) return took;
        boolean wore = false;
        for (int id : l.getPicks()) {
            // a spare of what is already worn is not a reason to wear it again, or the kit never ends
            if (!s.getInventory().containsKey(id) || s.getEquipment().containsKey(id)) continue;
            Outcome o = equip(id);
            if (o.getKind() != Outcome.Kind.CONTINUE) return o;
            wore = true;
        }
        return wore ? Outcome.cont() : Outcome.done("kit ready for " + task.name());
    }

    /** Something this need could use waits in the bank, and not all of what can be carried is. */
    private static boolean bankHolds(Need n, AccountSnapshot s) {
        int owned = n.getAnyOf().stream().mapToInt(s::owned).sum();
        return n.getAnyOf().stream().anyMatch(id -> s.getBank().getOrDefault(id, 0) > 0) && carried(n, s) < Math.min(n.getMinimum(), owned);
    }

    private List<Integer> extras(AccountSnapshot s) {
        return new ArrayList<>(carryAlso.apply(s));
    }

    public static Map<Integer, Integer> extrasMissing(List<Integer> extras, Map<Integer, Integer> inventory) {
        return BankPlan.extrasMissing(extras, inventory);
    }

    /** One bank session: open and read it, deposit, withdraw, wear, close; every step checked against the bag and the worn items. */
    private Outcome bank(Loadout l, List<Need> candidates) {
        if (++bankTrips > MAX_BANK_TRIPS) {
            return Outcome.parked("could not sort the kit at the bank");
        }
        if (hands.bank().open() != BankView.LIVE) {
            return settle(PrepResult.bankUnknown("could not open a bank"), l);
        }
        // the walk changed what is carried, and the bank is read now: size everything from this snapshot
        AccountSnapshot before = snapshots.get();
        BankPlan plan = BankPlan.diff(l, candidates, before, true, true, settled);
        if (!depositUnwanted(l)) return finish(l, before);
        if (!plan.getWithdraw().isEmpty() && !itemMode()) {
            hands.bank().close();
            return fail("could not switch the bank to withdraw items, not notes");
        }
        // 1. Withdraw and equip gear first, then bank what it replaced so supplies come out into contiguous slots
        Set<Integer> pickIds = new HashSet<>(l.getPicks());
        for (BankPlan.Withdrawal w : plan.getWithdraw()) {
            if (!pickIds.contains(w.getId())) continue;
            if (!hands.bank().isOpen()) return finish(l, before);
            withdraw(w.getId(), w.getQuantity(), w.isAll());
        }
        for (int id : l.getPicks()) {
            if (!hands.bank().isOpen()) return finish(l, before);
            if (hands.bag().quantity(id) == 0 || hands.bag().wearing(id)) continue;
            hands.waits().pause((int) pace.reactionMs(random));
            // one miss does not end the visit (live 2026-12-08: the Magic kit reopened the bank for its robes)
            if (!hands.bank().wear(id) || !hands.waits().until(() -> hands.bag().wearing(id), 2000)) {
                log.info("Account Starter: kit: could not wear {} at the bank", id);
            }
        }
        if (hands.bank().isOpen() && !depositUnwanted(l)) return finish(l, before);
        // 2. If kept items are scattered with empty holes before them (e.g. Tutorial Island food), compact them neatly
        if (hands.bank().isOpen() && hands.bag().hasGaps()) compactBag(l);
        // 3. Withdraw tools/extras, then stackables, then food in clean order
        for (BankPlan.Withdrawal w : plan.getWithdraw()) {
            if (pickIds.contains(w.getId())) continue;
            if (!hands.bank().isOpen()) return finish(l, before);
            withdraw(w.getId(), w.getQuantity(), w.isAll());
        }
        if (hands.bank().isOpen()) depositUnwanted(l);
        return finish(l, before);
    }

    /** Deposits scattered bankable items and withdraws them back in clean order (non-food first, food last). */
    private void compactBag(Loadout l) {
        Map<Integer, Integer> carried = hands.bag().bankableCarried(l.isBurying());
        if (carried.isEmpty() || !itemMode()) return;
        List<Map.Entry<Integer, Integer>> nonFood = new ArrayList<>();
        List<Map.Entry<Integer, Integer>> food = new ArrayList<>();
        for (Map.Entry<Integer, Integer> e : carried.entrySet()) {
            if (!hands.bank().isOpen()) return;
            int id = e.getKey();
            hands.waits().pause((int) pace.reactionMs(random));
            hands.bank().depositItem(id);
            if (!hands.waits().until(() -> hands.bag().quantity(id) == 0, 2000)) continue;
            if (Needs.FOOD.contains(id)) food.add(e);
            else nonFood.add(e);
        }
        for (Map.Entry<Integer, Integer> e : nonFood) {
            if (!hands.bank().isOpen()) return;
            withdraw(e.getKey(), e.getValue(), false);
        }
        for (Map.Entry<Integer, Integer> e : food) {
            if (!hands.bank().isOpen()) return;
            withdraw(e.getKey(), e.getValue(), false);
        }
    }

    private Outcome takeOff(Loadout l, AccountSnapshot s) {
        boolean tookOff = false;
        for (int id : l.getTakeOff()) {
            if (!s.getEquipment().containsKey(id)) continue;
            hands.waits().pause((int) pace.reactionMs(random));
            if (!hands.bag().unequip(id) || !hands.waits().until(() -> !hands.bag().wearing(id), 2000)) {
                return fail("could not take off item " + id);
            }
            tookOff = true;
        }
        return tookOff ? Outcome.cont() : null;
    }

    /** Deposits the unwanted and checks the bag really emptied of them; false when the bank was not there to take them. */
    private boolean depositUnwanted(Loadout l) {
        if (!hands.bag().hasUnwanted(l.getWanted(), l.isBurying())) return true;
        hands.waits().pause((int) pace.reactionMs(random));
        hands.bank().depositUnwanted(l.getWanted(), l.isBurying());
        if (hands.waits().until(() -> !hands.bag().hasUnwanted(l.getWanted(), l.isBurying()), 3000)) return true;
        log.info("Account Starter: kit: loose items were not banked");
        return hands.bank().isOpen();
    }

    /** Shuts the bank (checked) and judges the session from what is carried and worn, not from the clicks. */
    private Outcome finish(Loadout l, AccountSnapshot before) {
        if (hands.bank().isOpen()) {
            hands.bank().close();
            if (!hands.waits().until(() -> !hands.bank().isOpen(), 2000)) log.info("Account Starter: kit: the bank did not close");
        }
        return settle(PrepResult.assess(l, before, snapshots.get()), l);
    }

    private Outcome settle(PrepResult r, Loadout l) {
        log.info("Account Starter: kit: {} {}", r.getStatus(), r.getReason());
        switch (r.getStatus()) {
            case READY:
                settled.addAll(r.getTopUpShort());
                return r.toOutcome();
            case SHORT:
                // the bank still holds what is missing: the withdrawal did not land, so try again before calling it a supply problem
                AccountSnapshot after = snapshots.get();
                boolean held = l.getNeeds().stream().filter(n -> r.getShortBy().containsKey(n.getLabel()))
                        .anyMatch(n -> n.getAnyOf().stream().anyMatch(id -> after.getBank().getOrDefault(id, 0) > 0));
                return held ? fail("the withdrawal did not land: " + r.getReason()) : r.toOutcome();
            default:
                return fail(r.getReason());
        }
    }

    /** Ids are canonical, so a noted item matches by its unnoted id (depositAll(int) would never match it). */
    static Predicate<Rs2ItemModel> depositable(Set<Integer> keep) {
        return depositable(keep, false);
    }

    static Predicate<Rs2ItemModel> depositable(Set<Integer> keep, boolean burying) {
        return item -> deposits(item.isNoted() ? item.getUnNotedId() : item.getId(), item.isNoted(), keep, burying);
    }

    public static boolean deposits(int id, boolean noted, Set<Integer> keep, boolean burying) {
        return Loadout.deposits(id, noted, keep, burying);
    }

    public static boolean withdrawReady(boolean bankOpen, boolean noteMode) {
        return bankOpen && !noteMode;
    }

    private boolean itemMode() {
        if (withdrawReady(hands.bank().isOpen(), hands.bank().noteMode())) return true;
        hands.bank().itemMode();
        return withdrawReady(hands.bank().isOpen(), hands.bank().noteMode());
    }

    /** Never withdraws with the bank shut or in note mode; true only once the unnoted quantity rose. */
    private boolean withdraw(int id, int quantity, boolean all) {
        if (!itemMode()) {
            log.info("Account Starter: kit: bank not open in item mode, skipped withdrawing item {}", id);
            return false;
        }
        hands.waits().pause((int) pace.reactionMs(random));
        int before = hands.bag().quantity(id);
        hands.bank().withdraw(id, quantity, all);
        return hands.waits().until(() -> hands.bag().quantity(id) > before, 2000);
    }

    private Outcome equip(int id) {
        hands.waits().pause((int) pace.reactionMs(random));
        if (!hands.bag().wield(id) || !hands.waits().until(() -> hands.bag().wearing(id), 2000)) {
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
        if (hands.bag().quantity(ItemID.COINS) < want * Needs.shopPrice(item)) {
            if (!hands.bank().isOpen() && hands.bank().open() != BankView.LIVE) {
                return fail("could not open a bank");
            }
            // the price climbs as stock falls: bring all the coins the trip could use
            int carriedCoins = hands.bag().quantity(ItemID.COINS);
            hands.bank().withdraw(ItemID.COINS, 0, true);
            boolean landed = hands.waits().until(() -> hands.bag().quantity(ItemID.COINS) > carriedCoins, 2000);
            hands.bank().close();
            hands.waits().until(() -> !hands.bank().isOpen(), 2000);
            // coins already carried still shop; none at all is a failed trip, not a purchase with an empty purse
            if (!landed && carriedCoins == 0) return fail("no coins came out of the bank for " + n.getLabel());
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
        if (!Rs2Walker.walkTo(MudfootActivity.HARLAN, 3)) {
            Events.emit("walk", "target", "Captain Harlan", "result", "failed");
            return fail("could not reach Captain Harlan", true);
        }
        Rs2NpcModel harlan = Microbot.getRs2NpcCache().query().fromWorldView().withNames("Captain Harlan").nearestOnClientThread();
        if (harlan == null) return fail("Captain Harlan is not here");
        Global.sleep((int) pace.reactionMs(random));
        if (!HumanClick.npc(harlan, "Talk-to") || !Global.sleepUntil(Rs2Dialogue::isInDialogue, 5000)) return fail("Captain Harlan did not answer");
        String set = n.getAnyOf().contains(GearPlan.AIR) || n.getAnyOf().contains(GearPlan.MIND)
                ? "Could I have a staff and some runes?" : "Could I have a shortbow and some arrows?";
        BreakLock.lock();
        try {
            converse(List.of("Do you have any weapons I could have?", set));
            // he offers the other sets next: the menu is closed, not answered
            Dialogs.close();
        } finally {
            BreakLock.unlock();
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
            Events.emit("walk", "target", skill + " tutor", "result", "failed");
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
        BreakLock.lock();
        try {
            converse(toolOptions(skill));
        } finally {
            BreakLock.unlock();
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
