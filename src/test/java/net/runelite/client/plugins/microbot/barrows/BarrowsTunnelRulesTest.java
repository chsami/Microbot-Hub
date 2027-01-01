package net.runelite.client.plugins.microbot.barrows;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BarrowsTunnelRulesTest
{
    @Test
    void cryptPlaneCheckToleratesAMissingPlayerLocation()
    {
        assertFalse(BarrowsTunnelRules.isOnCryptPlane(null));
        assertFalse(BarrowsTunnelRules.isOnCryptPlane(new WorldPoint(3565, 3289, 0)));
        assertTrue(BarrowsTunnelRules.isOnCryptPlane(new WorldPoint(3557, 9703, 3)));

        assertFalse(BarrowsTunnelRules.isOffCryptPlane(null));
        assertFalse(BarrowsTunnelRules.isOffCryptPlane(new WorldPoint(3557, 9703, 3)));
        assertTrue(BarrowsTunnelRules.isOffCryptPlane(new WorldPoint(3565, 3289, 0)));
    }

    @Test
    void tunnelExitCheckToleratesAMissingPlayerLocation()
    {
        assertFalse(BarrowsTunnelRules.isOutsideTunnelRows(null));
        assertFalse(BarrowsTunnelRules.isOutsideTunnelRows(new WorldPoint(3552, 9694, 0)));
        assertTrue(BarrowsTunnelRules.isOutsideTunnelRows(new WorldPoint(3565, 3289, 0)));
    }

    @Test
    void failedChestWalkClearsTheRouteForAFreshPlan()
    {
        assertTrue(BarrowsTunnelRules.shouldReplanChestWalk(WalkerState.EXIT));
        assertTrue(BarrowsTunnelRules.shouldReplanChestWalk(WalkerState.UNREACHABLE));
        assertTrue(BarrowsTunnelRules.shouldReplanChestWalk(null));
    }

    @Test
    void arrivedOrMovingChestWalkKeepsTheRoute()
    {
        assertFalse(BarrowsTunnelRules.shouldReplanChestWalk(WalkerState.ARRIVED));
        assertFalse(BarrowsTunnelRules.shouldReplanChestWalk(WalkerState.MOVING));
    }

    @Test
    void tunnelKillsAreOnlyWantedWhileRewardPotentialIsNeededAndTheRoomCapIsOpen()
    {
        assertFalse(BarrowsTunnelRules.wantsAnotherTunnelKill(false, 0, 2));
        assertFalse(BarrowsTunnelRules.wantsAnotherTunnelKill(true, 2, 2));
        assertTrue(BarrowsTunnelRules.wantsAnotherTunnelKill(true, 1, 2));
    }

    @Test
    void onlyItemsWithAnEatOptionPauseTheWalkForFood()
    {
        assertTrue(BarrowsTunnelRules.hasEatOption(new String[]{"Eat", null, "Drop"}));
        assertFalse(BarrowsTunnelRules.hasEatOption(new String[]{"Drink", null, "Drop"}));
        assertFalse(BarrowsTunnelRules.hasEatOption(null));
    }

    @Test
    void refusedTargetIsNotAnAggressorEvenWhileThePlayerStillFacesIt()
    {
        Map<String, Integer> distances = new HashMap<>();
        distances.put("skeleton", 1);
        distances.put("crypt rat", 3);
        List<String> aggressors = Arrays.asList("skeleton", "crypt rat");

        assertEquals("skeleton", BarrowsTunnelRules.pickCombatLockAggressor(
                aggressors, "crypt rat"::equals, "crypt rat"::equals, a -> true, distances::get, 8));
    }

    @Test
    void gameAnswersThatRefuseAnAttackAreRecognised()
    {
        assertTrue(BarrowsTunnelRules.isAttackRejectedMessage("I'm already under attack."));
        assertTrue(BarrowsTunnelRules.isAttackRejectedMessage("I can't reach that!"));
        assertFalse(BarrowsTunnelRules.isAttackRejectedMessage("Your prayers have been drained!"));
        assertFalse(BarrowsTunnelRules.isAttackRejectedMessage(null));
    }

    @Test
    void refusalOnlyCountsForARecentAttackClick()
    {
        assertTrue(BarrowsTunnelRules.isRejectionForAttack(10_000, 11_200));
        assertFalse(BarrowsTunnelRules.isRejectionForAttack(10_000,
                10_001 + BarrowsTunnelRules.ATTACK_REJECTION_WINDOW_MS));
        assertFalse(BarrowsTunnelRules.isRejectionForAttack(0, 1_000));
    }

    @Test
    void refusedTargetIsSkippedUntilTheCooldownEnds()
    {
        assertTrue(BarrowsTunnelRules.isAttackRejectionActive(20_000L, 19_999));
        assertFalse(BarrowsTunnelRules.isAttackRejectionActive(20_000L, 20_000));
        assertFalse(BarrowsTunnelRules.isAttackRejectionActive(null, 1_000));
    }

    @Test
    void aggressorPickSkipsRefusedTargetsAndKeepsTheCurrentFight()
    {
        Map<String, Integer> distances = new HashMap<>();
        distances.put("skeleton behind door", 1);
        distances.put("crypt rat", 3);
        distances.put("bloodworm", 5);
        distances.put("far skeleton", 12);
        List<String> aggressors = Arrays.asList("skeleton behind door", "crypt rat", "bloodworm", "far skeleton");

        assertEquals("skeleton behind door", BarrowsTunnelRules.pickCombatLockAggressor(
                aggressors, a -> false, a -> false, a -> true, distances::get, 8));
        assertEquals("crypt rat", BarrowsTunnelRules.pickCombatLockAggressor(
                aggressors, a -> false, "skeleton behind door"::equals, a -> true, distances::get, 8));
        assertEquals("bloodworm", BarrowsTunnelRules.pickCombatLockAggressor(
                aggressors, "bloodworm"::equals, a -> false, a -> true, distances::get, 8));
        assertNull(BarrowsTunnelRules.pickCombatLockAggressor(
                aggressors, a -> false, a -> !a.equals("far skeleton"), a -> true, distances::get, 8));
        assertNull(BarrowsTunnelRules.pickCombatLockAggressor(
                null, a -> false, a -> false, a -> true, distances::get, 8));
    }

    @Test
    void aggressorBehindAClosedDoorIsIgnoredUntilItCanBeReached()
    {
        Map<String, Integer> distances = new HashMap<>();
        distances.put("skeleton behind door", 1);
        distances.put("crypt rat", 3);
        List<String> both = Arrays.asList("skeleton behind door", "crypt rat");
        List<String> onlyBehindDoor = Arrays.asList("skeleton behind door");

        assertEquals("crypt rat", BarrowsTunnelRules.pickCombatLockAggressor(
                both, a -> false, a -> false, "crypt rat"::equals, distances::get, 8));
        assertNull(BarrowsTunnelRules.pickCombatLockAggressor(
                onlyBehindDoor, a -> false, a -> false, a -> false, distances::get, 8));
        assertEquals("skeleton behind door", BarrowsTunnelRules.pickCombatLockAggressor(
                onlyBehindDoor, a -> false, a -> false, a -> true, distances::get, 8));
        assertEquals("skeleton behind door", BarrowsTunnelRules.pickCombatLockAggressor(
                onlyBehindDoor, "skeleton behind door"::equals, a -> false, a -> false, distances::get, 8));
    }

    @Test
    void openChestSkipsTheOpenClickAndGoesToSearch()
    {
        assertTrue(BarrowsTunnelRules.isChestAlreadyOpen(new String[]{"Search", "Close", null, null, null}));
        assertTrue(BarrowsTunnelRules.isChestAlreadyOpen(new String[]{null, "search", null}));
        assertFalse(BarrowsTunnelRules.isChestAlreadyOpen(new String[]{"Open", null, null, null, null}));
        assertFalse(BarrowsTunnelRules.isChestAlreadyOpen(new String[]{"Open", "Search"}));
        assertFalse(BarrowsTunnelRules.isChestAlreadyOpen(new String[]{null, null, null, null, null}));
        assertFalse(BarrowsTunnelRules.isChestAlreadyOpen(new String[0]));
        assertFalse(BarrowsTunnelRules.isChestAlreadyOpen(null));
    }

    @Test
    void tunnelMonsterProtectionNeverReplacesTheBrotherPrayer()
    {
        assertTrue(BarrowsTunnelRules.shouldProtectFromTunnelMonster(false, 43));
        assertFalse(BarrowsTunnelRules.shouldProtectFromTunnelMonster(true, 99));
        assertFalse(BarrowsTunnelRules.shouldProtectFromTunnelMonster(false, 42));
    }

    @Test
    void tunnelMonsterFightsNeverDrinkBelowTheMinimumRestores()
    {
        assertTrue(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster("Prayer potion(4)", 4, 4));
        assertTrue(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster("Moonlight moth mix (2)", 4, 4));
        assertTrue(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster("Prayer potion(1)", 5, 4));
        assertFalse(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster("Prayer potion(1)", 4, 4));
        assertFalse(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster("Moonlight moth mix (1)", 4, 4));
        assertTrue(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster("Moonlight moth", 5, 4));
        assertFalse(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster("Moonlight moth", 4, 4));
        assertFalse(BarrowsTunnelRules.canDrinkRestoreForTunnelMonster(null, 0, 1));
    }

    @Test
    void tunnelMonsterFightsSkipAHeldBackLastDoseForAFullerPotion()
    {
        List<String> mixed = Arrays.asList(
                "Prayer potion(1)", "Prayer potion(4)", "Prayer potion(4)", "Prayer potion(4)");
        List<String> lastDoses = Arrays.asList("Prayer potion(1)", "Prayer potion(1)");

        assertEquals("Prayer potion(4)", BarrowsTunnelRules.pickRestoreForTunnelMonster(
                mixed, name -> name, 4, 4));
        assertEquals("Prayer potion(1)", BarrowsTunnelRules.pickRestoreForTunnelMonster(
                mixed, name -> name, 4, 3));
        assertNull(BarrowsTunnelRules.pickRestoreForTunnelMonster(lastDoses, name -> name, 2, 2));
    }

    @Test
    void chestWalkPausesOnlyWhenTheProtectionCanBeCorrected()
    {
        assertTrue(BarrowsTunnelRules.shouldPauseWalkForTunnelProtection(true, false, true));
        assertFalse(BarrowsTunnelRules.shouldPauseWalkForTunnelProtection(true, false, false));
        assertFalse(BarrowsTunnelRules.shouldPauseWalkForTunnelProtection(true, true, false));
        assertTrue(BarrowsTunnelRules.shouldPauseWalkForTunnelProtection(false, true, false));
        assertFalse(BarrowsTunnelRules.shouldPauseWalkForTunnelProtection(false, false, false));
    }

    @Test
    void tunnelMonstersCountAsCombatLockAggressors()
    {
        assertTrue(BarrowsTunnelRules.isCombatLockAggressorName("Skeleton"));
        assertTrue(BarrowsTunnelRules.isCombatLockAggressorName("Giant crypt rat"));
        assertTrue(BarrowsTunnelRules.isCombatLockAggressorName("Bloodworm"));
        assertFalse(BarrowsTunnelRules.isCombatLockAggressorName("Dharok the Wretched"));
        assertFalse(BarrowsTunnelRules.isCombatLockAggressorName(null));
    }
}
