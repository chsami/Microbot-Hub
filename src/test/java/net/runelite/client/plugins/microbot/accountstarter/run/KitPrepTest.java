package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import java.util.Set;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.FreeSource;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Kit.prepare against an in-memory game: every bank step must be confirmed from the bag, never assumed. */
class KitPrepTest {
    static final int ARROWS = 882;
    static final int FOOD = 315;
    static final int SWORD = 1291;
    FakeHands game;
    Kit kit;

    /** Arrows from Lowe: 50 to start, 100 for the trip, 1 is "all there is for now". */
    static Need arrows() {
        return new Need("arrows", Set.of(ARROWS), 100, FreeSource.LOWE, ARROWS, "bronze arrows", 50, 1);
    }

    @BeforeEach
    void setUp() {
        game = new FakeHands();
        game.bankRead = true;
        kit = kitFor(ApTask.FISHING_5, 0);
    }

    Kit kitFor(ApTask task, int budget) {
        return new Kit(task, Choices.questOnly(), game::snapshot, ApPace.draw(1), new Random(1), s -> List.of(), () -> budget, n -> { }, game.hands());
    }

    @Test
    void everythingCarriedOpensNoBank() {
        game.inv.put(ARROWS, 100);
        assertEquals(Outcome.Kind.DONE, kit.prepare(List.of(arrows()), Set.of()).getKind());
        assertEquals(0, game.bankCalls);
    }

    @Test
    void bankOnlyArrowsAreWithdrawnWhenTheSpendingLimitIsUsedUp() {
        game.bank.put(ARROWS, 10);
        Outcome first = kit.prepare(List.of(arrows()), Set.of());
        assertEquals(10, game.inv.get(ARROWS), "the arrows left the bank");
        assertEquals(Outcome.Kind.CONTINUE, first.getKind(), "not ready on the visit that fetched them");
        assertEquals(Outcome.Kind.DONE, kit.prepare(List.of(arrows()), Set.of()).getKind());
        assertEquals(1, game.opens);
        assertEquals(1, game.closes);
    }

    @Test
    void kitNeverReadyWithNoneCarriedWhenTheWithdrawalIsIgnored() {
        game.bank.put(ARROWS, 10);
        game.ignoreWithdraw.add(ARROWS);
        Outcome o = kit.prepare(List.of(arrows()), Set.of());
        assertEquals(Outcome.Cause.INTERACTION_FAILED, o.getCause());
        assertTrue(game.inv.isEmpty());
        // keeps failing until the cap parks it: never DONE
        Outcome last = o;
        for (int i = 0; i < 4 && last.getKind() != Outcome.Kind.PARKED; i++) last = kit.prepare(List.of(arrows()), Set.of());
        assertEquals(Outcome.Kind.PARKED, last.getKind());
    }

    @Test
    void emptyBankOnAFreshAccountIsReadAndKnown() {
        game.bankRead = false;
        Need net = new Need("a small fishing net", Set.of(303), 1, FreeSource.FISHING_TUTOR, 303, "net");
        Outcome o = kit.prepare(List.of(net), Set.of());
        assertEquals(1, game.opens, "an unknown bank is opened");
        assertEquals(Outcome.Kind.CONTINUE, o.getKind(), "nothing owned is not a shortage: the tutor is next");
        // read and empty: known, so the planner no longer waits on it
        assertTrue(game.snapshot().isBankKnown());
        assertTrue(game.snapshot().getBank().isEmpty());
    }

    @Test
    void unopenableBankIsAFailedAttemptNotASupplyProblem() {
        game.bankRead = false;
        game.openFails = true;
        Outcome o = kit.prepare(List.of(arrows()), Set.of());
        assertEquals(Outcome.Cause.INTERACTION_FAILED, o.getCause());
    }

    @Test
    void fullInventoryCannotTakeTheWithdrawal() {
        for (int id = 5000; id < 5028; id++) game.inv.put(id, 1);
        game.bank.put(ARROWS, 100);
        Set<Integer> keep = new java.util.HashSet<>(game.inv.keySet());
        Outcome o = kit.prepare(List.of(arrows()), keep);
        assertEquals(Outcome.Cause.INTERACTION_FAILED, o.getCause());
        assertEquals(0, game.inv.getOrDefault(ARROWS, 0));
    }

    @Test
    void wearFailureAtTheBankFallsBackToTheBag() {
        game.bank.put(SWORD, 1);
        game.wearFails.add(SWORD);
        Kit melee = kitFor(ApTask.ATTACK_5, 0);
        Need none = new Need("food", Set.of(FOOD), 0, null, 0, "food", 0, 0);
        assertEquals(Outcome.Kind.CONTINUE, melee.prepare(List.of(none), Set.of()).getKind());
        assertTrue(game.inv.containsKey(SWORD) && game.worn.isEmpty(), "carried, not worn");
        assertEquals(Outcome.Kind.CONTINUE, melee.prepare(List.of(none), Set.of()).getKind());
        assertTrue(game.worn.containsKey(SWORD));
        assertEquals(Outcome.Kind.DONE, melee.prepare(List.of(none), Set.of()).getKind());
        assertEquals(1, game.opens);
    }

    @Test
    void bankClosingMidPlanIsRetriedNotAssumedDone() {
        game.bank.put(ARROWS, 100);
        game.bank.put(FOOD, 10);
        game.closeAfterWithdrawals = 1;
        Need food = new Need("food", Set.of(FOOD), 10, FreeSource.LOWE, FOOD, "food", 5, 0);
        List<Need> needs = List.of(arrows(), food);
        Outcome o = kit.prepare(needs, Set.of());
        assertEquals(Outcome.Cause.INTERACTION_FAILED, o.getCause(), "the second need never came out");
        game.closeAfterWithdrawals = -1;
        assertEquals(Outcome.Kind.CONTINUE, kit.prepare(needs, Set.of()).getKind());
        assertEquals(Outcome.Kind.DONE, kit.prepare(needs, Set.of()).getKind());
        assertEquals(100, game.inv.get(ARROWS));
        assertEquals(10, game.inv.get(FOOD));
    }

    @Test
    void withdrawAsNoteIsSwitchedOffFirst() {
        game.noteMode = true;
        game.bank.put(ARROWS, 100);
        kit.prepare(List.of(arrows()), Set.of());
        assertEquals(100, game.inv.get(ARROWS));
    }

    @Test
    void noteModeThatWillNotSwitchFailsTheVisit() {
        game.noteMode = true;
        game.canSwitchMode = false;
        game.bank.put(ARROWS, 100);
        assertEquals(Outcome.Cause.INTERACTION_FAILED, kit.prepare(List.of(arrows()), Set.of()).getCause());
        assertTrue(game.inv.isEmpty());
        assertEquals(1, game.closes);
    }

    @Test
    void shortTopUpAfterTheMinimumIsReadyWithoutAnotherTrip() {
        game.bank.put(ARROWS, 100);
        game.withdrawCap.put(ARROWS, 60);
        game.near = true;
        kit.prepare(List.of(arrows()), Set.of());
        assertEquals(60, game.inv.get(ARROWS), "a stack is counted by quantity, not slots");
        // the bank still holds 40: the top-up is not chased again
        assertEquals(Outcome.Kind.DONE, kit.prepare(List.of(arrows()), Set.of()).getKind());
        assertEquals(1, game.opens);
    }

    @Test
    void notedStockCannotBeWithdrawnSoItIsNotATrip() {
        game.inv.put(ARROWS, 60);
        game.notedInv.put(ARROWS, 40);
        game.near = true;
        // the notes are banked once as loose items, then nothing more is asked of the bank
        assertEquals(Outcome.Kind.CONTINUE, kit.prepare(List.of(arrows()), Set.of()).getKind());
        assertEquals(Outcome.Kind.DONE, kit.prepare(List.of(arrows()), Set.of()).getKind());
    }

    @Test
    void restartedKitOnAFinishedStateDoesNotBankAgain() {
        game.bank.put(ARROWS, 100);
        kit.prepare(List.of(arrows()), Set.of());
        int opens = game.opens;
        Kit restarted = kitFor(ApTask.FISHING_5, 0);
        assertEquals(Outcome.Kind.DONE, restarted.prepare(List.of(arrows()), Set.of()).getKind());
        assertEquals(opens, game.opens);
    }

    @Test
    void wornArrowsAreTakenOffAndBankedOnNonRangedTask() {
        game.worn.put(ARROWS, 40);
        game.bank.put(SWORD, 1);
        Kit melee = kitFor(ApTask.ATTACK_5, 0);
        Need none = new Need("food", Set.of(FOOD), 0, null, 0, "food", 0, 0);
        // Step 1: unequips arrows into bag before opening bank
        assertEquals(Outcome.Kind.CONTINUE, melee.prepare(List.of(none), Set.of()).getKind());
        assertTrue(!game.worn.containsKey(ARROWS) && game.inv.containsKey(ARROWS));
        // Step 2: opens bank once, deposits arrows, withdraws & wears sword
        assertEquals(Outcome.Kind.CONTINUE, melee.prepare(List.of(none), Set.of()).getKind());
        assertEquals(40, game.bank.get(ARROWS));
        assertTrue(!game.inv.containsKey(ARROWS) && game.worn.containsKey(SWORD));
        assertEquals(Outcome.Kind.DONE, melee.prepare(List.of(none), Set.of()).getKind());
        assertEquals(1, game.opens);
    }

    @Test
    void scatteredKeptFoodIsCompactedAtOpenBank() {
        game.inv.put(FOOD, 1);
        game.inv.put(2309, 1); // bread
        game.inv.put(1351, 1); // unwanted bronze axe triggers bank visit
        game.near = true;
        game.gaps = true;
        Kit melee = kitFor(ApTask.DEFENCE_5, 0);
        Need none = new Need("food", Set.of(FOOD), 0, null, 0, "food", 0, 0);
        assertEquals(Outcome.Kind.CONTINUE, melee.prepare(List.of(none), Set.of(FOOD, 2309)).getKind());
        assertTrue(!game.gaps, "gaps compacted in the same bank session");
        assertEquals(1, game.inv.get(FOOD));
        assertEquals(1, game.inv.get(2309));
        assertEquals(1, game.opens);
    }

    @Test
    void preBankTakeOffWaitsForBankWhenFreeSlotsCannotFitAllWornItems() {
        // 2 worn metal items to take off for Magic, but only 1 free slot (27 junk items in bag)
        game.worn.put(1137, 1); // iron med helm
        game.worn.put(1101, 1); // iron chainbody
        for (int i = 0; i < 27; i++) game.inv.put(6000 + i, 1);
        game.near = true;
        Kit magic = kitFor(ApTask.MAGIC_5, 0);
        Need none = new Need("food", Set.of(FOOD), 0, null, 0, "food", 0, 0);
        // Step 1: banks junk first instead of failing pre-bank takeOff
        assertEquals(Outcome.Kind.CONTINUE, magic.prepare(List.of(none), Set.of()).getKind());
        assertEquals(1, game.opens);
        assertTrue(game.inv.isEmpty(), "junk banked first");
        // Step 2: now unequips both metal items cleanly
        assertEquals(Outcome.Kind.CONTINUE, magic.prepare(List.of(none), Set.of()).getKind());
        assertTrue(game.worn.isEmpty());
    }
}
