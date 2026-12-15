package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import org.junit.jupiter.api.Test;

class BankPlanTest {
    static final Need ARROWS = new Need("arrows", Set.of(882), 100, FreeSource.LOWE, 882, "arrows", 50, 1);

    static AccountSnapshot.AccountSnapshotBuilder snap() {
        return AccountSnapshot.builder().bankKnown(true);
    }

    static Loadout loadout(List<Need> needs, List<Integer> extras) {
        return Loadout.forTask(ApTask.FISHING_5, snap().build(), Choices.questOnly(), needs, extras, Set.of());
    }

    static BankPlan diff(AccountSnapshot s, boolean open, boolean near, Set<String> settled) {
        return BankPlan.diff(loadout(List.of(ARROWS), List.of()), List.of(ARROWS), s, open, near, settled);
    }

    @Test
    void carriedInFullNeedsNoBank() {
        assertFalse(diff(snap().inventory(Map.of(882, 100)).build(), true, true, Set.of()).needed());
    }

    @Test
    void belowTheMinimumGoesToTheBankWhereverItIs() {
        assertTrue(diff(snap().bank(Map.of(882, 100)).build(), false, false, Set.of()).needed());
    }

    @Test
    void topUpWaitsForABankAtHand() {
        AccountSnapshot s = snap().inventory(Map.of(882, 60)).bank(Map.of(882, 40)).build();
        assertFalse(diff(s, false, false, Set.of()).needed());
        assertTrue(diff(s, false, true, Set.of()).needed());
    }

    @Test
    void settledTopUpIsNotChasedButAMissingMinimumStillIs() {
        AccountSnapshot top = snap().inventory(Map.of(882, 60)).bank(Map.of(882, 40)).build();
        assertFalse(diff(top, true, true, Set.of("arrows")).needed());
        AccountSnapshot low = snap().inventory(Map.of(882, 20)).bank(Map.of(882, 40)).build();
        assertTrue(diff(low, false, false, Set.of("arrows")).needed());
    }

    @Test
    void notedStockIsNotATopUp() {
        AccountSnapshot s = snap().inventory(Map.of(882, 100)).notedInventory(Map.of()).build();
        AccountSnapshot noted = snap().inventory(Map.of(882, 100)).notedInventory(Map.of(882, 40)).build();
        assertFalse(diff(s, true, true, Set.of()).getFromBank().size() > 0);
        assertFalse(diff(noted, true, true, Set.of()).getFromBank().size() > 0);
    }

    @Test
    void unknownBankSendsEveryCandidate() {
        AccountSnapshot s = AccountSnapshot.builder().build();
        assertEquals(1, diff(s, false, false, Set.of()).getFromBank().size());
    }

    @Test
    void unknownBankSkipsNeedAlreadyCarriedInFull() {
        AccountSnapshot s = AccountSnapshot.builder().inventory(Map.of(882, 100)).build();
        assertTrue(diff(s, false, false, Set.of()).getFromBank().isEmpty());
    }

    @Test
    void withdrawalsAreSizedFromTheBankAndCapped() {
        AccountSnapshot s = snap().bank(Map.of(882, 10)).build();
        List<BankPlan.Withdrawal> w = diff(s, true, true, Set.of()).getWithdraw();
        assertEquals(1, w.size());
        assertEquals(10, w.get(0).getQuantity());
    }

    @Test
    void looseLootIsBankedOnlyWhenABankIsAtHandOrTheBagIsNearlyFull() {
        AccountSnapshot loot = snap().inventory(Map.of(995, 50, 882, 100)).freeSlots(20).build();
        assertFalse(diff(loot, false, false, Set.of()).isDeposit());
        assertTrue(diff(loot, false, true, Set.of()).isDeposit());
        assertTrue(diff(snap().inventory(Map.of(995, 50, 882, 100)).freeSlots(2).build(), false, false, Set.of()).isDeposit());
    }

    @Test
    void anOpenBankPutsTheGearOnToo() {
        AccountSnapshot s = snap().inventory(Map.of(1291, 1)).build();
        Loadout l = Loadout.forTask(ApTask.ATTACK_5, s, Choices.questOnly(), List.of(), List.of(), Set.of());
        assertTrue(BankPlan.diff(l, List.of(), s, true, true, Set.of()).isWearAtOpenBank());
        assertFalse(BankPlan.diff(l, List.of(), s, false, true, Set.of()).isWearAtOpenBank());
    }

    @Test
    void withdrawalsOrderGearThenExtrasThenStackablesThenFood() {
        Need food = new Need("food", Set.of(315), 5, null, 315, "shrimps", 1, 0);
        AccountSnapshot s = snap().levels(Map.of(Skill.ATTACK, 1))
                .bank(Map.of(1291, 1, 590, 1, 882, 50, 315, 5)).build();
        Loadout l = Loadout.forTask(ApTask.ATTACK_5, s, Choices.questOnly(), List.of(food, ARROWS), List.of(590), Set.of());
        List<BankPlan.Withdrawal> w = BankPlan.diff(l, List.of(food, ARROWS), s, true, true, Set.of()).getWithdraw();
        assertEquals(List.of(1291, 590, 882, 315), w.stream().map(BankPlan.Withdrawal::getId).collect(java.util.stream.Collectors.toList()));
    }

    @Test
    void bankViewMapping() {
        assertEquals(BankView.UNKNOWN, BankView.of(false, true, true));
        assertEquals(BankView.REMEMBERED, BankView.of(true, false, true));
        assertEquals(BankView.LIVE, BankView.of(true, true, true));
        assertTrue(snap().build().isBankKnown());
        assertFalse(AccountSnapshot.builder().build().isBankKnown());
    }
}
