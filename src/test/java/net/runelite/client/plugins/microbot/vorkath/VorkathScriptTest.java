package net.runelite.client.plugins.microbot.vorkath;

import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.Deque;
import net.runelite.api.NPC;
import net.runelite.api.Projectile;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsStackCompareID;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.vorkath.enums.Teleport;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class VorkathScriptTest {

    @Test
    void crumbleUndeadIsCastOnTheLegacyNpcModelOfTheSpawn() {
        NPC npc = mock(NPC.class);
        Rs2NpcModel spawn = mock(Rs2NpcModel.class);
        when(spawn.getNpc()).thenReturn(npc);

        try (MockedStatic<Rs2Magic> magic = mockStatic(Rs2Magic.class)) {
            magic.when(() -> Rs2Magic.castOn(eq(MagicAction.CRUMBLE_UNDEAD), argThat((Actor actor) ->
                    actor instanceof net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel
                            && ((net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel) actor).getRuneliteNpc() == npc)))
                    .thenReturn(true);

            assertTrue(VorkathScript.castCrumbleUndead(spawn));
        }
    }

    @Test
    void crumbleUndeadIsNotCastWithoutAnNpc() {
        try (MockedStatic<Rs2Magic> magic = mockStatic(Rs2Magic.class)) {
            assertFalse(VorkathScript.castCrumbleUndead(null));
            assertFalse(VorkathScript.castCrumbleUndead(mock(Rs2NpcModel.class)));
            magic.verifyNoInteractions();
        }
    }

    @Test
    void deathDuringTheFightGoesToDeadWalk() {
        assertEquals(State.DEAD_WALK, VorkathScript.stateAfterDeath(State.PREPARE_FIGHT));
        assertEquals(State.DEAD_WALK, VorkathScript.stateAfterDeath(State.FIGHT_VORKATH));
        assertEquals(State.DEAD_WALK, VorkathScript.stateAfterDeath(State.ZOMBIE_SPAWN));
        assertEquals(State.DEAD_WALK, VorkathScript.stateAfterDeath(State.ACID));
        assertEquals(State.DEAD_WALK, VorkathScript.stateAfterDeath(State.LOOT_ITEMS));
    }

    private static final WorldPoint VORKATH = new WorldPoint(2269, 4062, 0);

    @Test
    void wooxWalkFromTheLaneGoesToTheFarEndInsteadOfStandingStill() {
        VorkathScript script = new VorkathScript(null);

        assertEquals(new WorldPoint(2274, 4054, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2270, 4054, 0), null));
        assertEquals(new WorldPoint(2270, 4054, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2274, 4055, 0), null));
    }

    @Test
    void wooxWalkKeepsTheCurrentTargetWhileWalkingTheLane() {
        VorkathScript script = new VorkathScript(null);
        WorldPoint west = new WorldPoint(2270, 4054, 0);

        assertEquals(west, script.wooxWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), west));
    }

    @Test
    void wooxWalkNeverCrossesAcidInTheLane() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2274, 4054, 0));

        assertEquals(new WorldPoint(2270, 4054, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), new WorldPoint(2274, 4054, 0)));
    }

    @Test
    void acidPredictedBeforeThePhaseStartsStillSteersTheWalk() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2274, 4054, 0));

        script.resetAcidWalk();

        assertTrue(script.getAcidPools().contains(new WorldPoint(2274, 4054, 0)));
        assertEquals(new WorldPoint(2270, 4054, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), null));
    }

    @Test
    void standingOnAcidInTheLaneWalksToASafeTile() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2270, 4054, 0));

        assertEquals(new WorldPoint(2271, 4054, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2270, 4054, 0), null));
    }

    @Test
    void standingOnAcidThatSplitsTheLaneWalksToALongerRunOffTheLane() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2272, 4054, 0));
        script.getAcidPools().add(new WorldPoint(2271, 4055, 0));

        assertEquals(new WorldPoint(2272, 4056, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), null));
    }

    @Test
    void shortSafeRunIsNotLeftByWalkingThroughAcid() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2271, 4055, 0));
        script.getAcidPools().add(new WorldPoint(2270, 4056, 0));

        assertEquals(new WorldPoint(2270, 4054, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2270, 4054, 0), null));
    }

    @Test
    void shortSafeRunInTheLaneMovesToALongerRunInsteadOfCyclingThreeTiles() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2273, 4054, 0));

        assertEquals(new WorldPoint(2272, 4056, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), null));
        assertEquals(new WorldPoint(2271, 4056, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2271, 4055, 0), null));
    }

    @Test
    void wooxWalkKeepsWalkingTheLongerRunItMovedTo() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2273, 4054, 0));

        assertEquals(new WorldPoint(2274, 4056, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2270, 4056, 0), null));
        assertEquals(new WorldPoint(2270, 4056, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2272, 4056, 0), new WorldPoint(2270, 4056, 0)));
    }

    @Test
    void shortSafeRunIsStillWalkedWhenNoLongerRunExists() {
        VorkathScript script = new VorkathScript(null);
        for (int y = 4054; y <= 4059; y++) {
            script.getAcidPools().add(new WorldPoint(2273, y, 0));
        }

        assertEquals(new WorldPoint(2270, 4054, 0), script.wooxWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), null));
    }

    @Test
    void acidPhaseAttacksOnlyFromALongSafeRunInTheLane() {
        VorkathScript script = new VorkathScript(null);

        assertTrue(script.canAttackDuringAcid(VORKATH, new WorldPoint(2270, 4054, 0), false));
        assertFalse(script.canAttackDuringAcid(VORKATH, new WorldPoint(2270, 4056, 0), false));

        script.getAcidPools().add(new WorldPoint(2273, 4054, 0));

        assertFalse(script.canAttackDuringAcid(VORKATH, new WorldPoint(2270, 4054, 0), false));
        assertEquals(3, script.safeRunLength(VORKATH, new WorldPoint(2270, 4054, 0)));
    }

    @Test
    void acidPhaseNeverAttacksWhileRapidDragonfireIsInFlight() {
        VorkathScript script = new VorkathScript(null);

        assertFalse(script.canAttackDuringAcid(VORKATH, new WorldPoint(2270, 4054, 0), true));
        assertFalse(script.canAttackDuringAcid(VORKATH, new WorldPoint(2274, 4054, 0), true));
    }

    @Test
    void rapidDragonfireTurnsTheWalkOneTileBeforeEitherLaneEnd() {
        VorkathScript script = new VorkathScript(null);
        WorldPoint west = new WorldPoint(2270, 4054, 0);
        WorldPoint east = new WorldPoint(2274, 4054, 0);

        assertEquals(west, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2273, 4054, 0), east, true));
        assertEquals(east, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2271, 4054, 0), west, true));
    }

    @Test
    void earlyTurnKeepsTheNewTargetOnTheFollowingTicks() {
        VorkathScript script = new VorkathScript(null);
        WorldPoint west = new WorldPoint(2270, 4054, 0);
        WorldPoint east = new WorldPoint(2274, 4054, 0);

        WorldPoint target = script.nextAcidWalkTarget(VORKATH, new WorldPoint(2273, 4054, 0), east, true);

        assertEquals(west, target);
        assertEquals(west, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2273, 4054, 0), target, true));
        assertEquals(west, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2274, 4054, 0), target, true));
        assertEquals(west, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), target, true));
    }

    @Test
    void walkGoesToTheLaneEndWhenNoRapidDragonfireIsInFlight() {
        VorkathScript script = new VorkathScript(null);
        WorldPoint east = new WorldPoint(2274, 4054, 0);

        assertEquals(east, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2273, 4054, 0), east, false));
    }

    @Test
    void shortRunIsWalkedToItsEndDuringRapidDragonfire() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2274, 4054, 0));
        WorldPoint west = new WorldPoint(2270, 4054, 0);
        WorldPoint east = new WorldPoint(2273, 4054, 0);

        assertEquals(east, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2272, 4054, 0), east, true));
        assertEquals(west, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2271, 4054, 0), west, true));
    }

    @Test
    void walkOntoTheLaneIsNotTurnedEarly() {
        VorkathScript script = new VorkathScript(null);
        WorldPoint east = new WorldPoint(2274, 4054, 0);

        assertEquals(east, script.nextAcidWalkTarget(VORKATH, new WorldPoint(2273, 4055, 0), east, true));
    }

    private static List<String> acidWalkActions(VorkathScript script, boolean rapidFireInFlight, int... playerXs) {
        List<String> actions = new ArrayList<>();
        Client client = mock(Client.class);
        ClientThread clientThread = mock(ClientThread.class);
        script.vorkath = mock(Rs2NpcModel.class);
        when(script.vorkath.click("Attack")).thenAnswer(invocation -> actions.add("attack"));

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<LocalPoint> localPoint = mockStatic(LocalPoint.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            player.when(() -> Rs2Player.eatAt(60)).thenAnswer(invocation -> actions.add("eat"));
            localPoint.when(() -> LocalPoint.fromWorld(eq(client), any(WorldPoint.class))).thenAnswer(invocation -> {
                WorldPoint tile = invocation.getArgument(1);
                return new LocalPoint(tile.getX(), tile.getY(), 0);
            });
            walker.when(() -> Rs2Walker.walkFastLocal(any(LocalPoint.class))).thenAnswer(invocation -> {
                LocalPoint tile = invocation.getArgument(0);
                actions.add("walk " + tile.getX());
                return null;
            });

            for (int i = 0; i < playerXs.length; i++) {
                Object[] clientState = {true, rapidFireInFlight, new ArrayList<WorldPoint>(), new WorldPoint(playerXs[i], 4054, 0), VORKATH};
                when(clientThread.invoke(ArgumentMatchers.<Supplier<Object[]>>any())).thenReturn(clientState);
                when(client.getTickCount()).thenReturn(100 + i);
                script.handleAcidWalk();
            }
        }
        return actions;
    }

    @Test
    void acidWalkTurnsEarlyDuringRapidDragonfireAndClicksTheTurnBeforeEating() {
        assertEquals(List.of("walk 2274", "eat", "walk 2270"),
                acidWalkActions(new VorkathScript(null), true, 2272, 2273));
        assertEquals(List.of("walk 2274", "eat", "walk 2270", "eat"),
                acidWalkActions(new VorkathScript(null), true, 2270, 2271, 2272, 2273));
    }

    @Test
    void shortRunTurnsAtItsEndBeforeEating() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2274, 4054, 0));

        assertEquals(List.of("walk 2273", "eat", "walk 2270", "eat"),
                acidWalkActions(script, true, 2270, 2271, 2272, 2273));
    }

    @Test
    void acidWalkEatsBeforeAttackingAtTheLaneEnd() {
        assertEquals(List.of("walk 2274", "eat", "eat", "attack"),
                acidWalkActions(new VorkathScript(null), false, 2271, 2272, 2273, 2274));
    }

    @Test
    void acidPhaseEatsOnceAndWaitsForTheFoodDelayBeforeEatingAgain() {
        assertTrue(VorkathScript.acidEatReady(100, -1));
        assertFalse(VorkathScript.acidEatReady(101, 100));
        assertFalse(VorkathScript.acidEatReady(102, 100));
        assertTrue(VorkathScript.acidEatReady(103, 100));
    }

    @Test
    void teleportAwayNeedsTheConfiguredTeleportCarried() {
        assertFalse(VorkathScript.canTeleportAway(Teleport.VARROCK_TAB, name -> false, true));
        assertTrue(VorkathScript.canTeleportAway(Teleport.VARROCK_TAB, "Varrock teleport"::equals, false));
        assertFalse(VorkathScript.canTeleportAway(Teleport.CRAFTING_CAPE, "Varrock teleport"::equals, true));
        assertTrue(VorkathScript.canTeleportAway(Teleport.CRAFTING_CAPE, "crafting cape"::equals, false));
        assertTrue(VorkathScript.canTeleportAway(Teleport.JEWELLERY_BOX, name -> false, true));
        assertTrue(VorkathScript.canTeleportAway(Teleport.JEWELLERY_BOX, "Teleport to house"::equals, false));
        assertFalse(VorkathScript.canTeleportAway(Teleport.JEWELLERY_BOX, name -> false, false));
    }

    @Test
    void missingTeleportMessageNamesTheSettingAndTheSetup() {
        String message = VorkathScript.noTeleportAwayMessage(Teleport.VARROCK_TAB);

        assertTrue(message.contains("'Teleport' setting is Varrock teleport"));
        assertTrue(message.contains("Varrock teleport tabs"));
        assertTrue(message.contains("'vorkath' inventory setup"));
        assertTrue(VorkathScript.noTeleportAwayMessage(Teleport.CRAFTING_CAPE).contains("but you do not have a crafting cape, so"));
        assertTrue(VorkathScript.noTeleportAwayMessage(Teleport.JEWELLERY_BOX).contains("40 Magic to cast Teleport to House"));
    }

    @Test
    void shortSupplyMessageNamesTheItemAndBothCounts() {
        String message = VorkathScript.missingSupplyMessage("Nature rune", 7234, 0, 7344);

        assertTrue(message.startsWith("Vorkath stopped: not enough Nature rune in the bank"));
        assertTrue(message.contains("you have 7234"));
        assertTrue(message.contains("'vorkath' inventory setup needs 7344"));
        assertTrue(message.contains("Get 110 more Nature rune"));
        assertTrue(message.contains("start the script again at a bank"));
    }

    @Test
    void shortSupplyMessageCountsWhatIsAlreadyCarried() {
        String message = VorkathScript.missingSupplyMessage("Shark", 3, 4, 10);

        assertTrue(message.contains("not enough Shark (bank 3, carried 4, your 'vorkath' inventory setup needs 10)"));
        assertTrue(message.contains("Get 3 more Shark"));
    }

    @Test
    void shortSupplyMessageFallsBackWhenTheShortfallIsUnknown() {
        String message = VorkathScript.missingSupplyMessage("Prayer potion(4)", 6, 0, 6);

        assertTrue(message.contains("Get more Prayer potion(4)"));
    }

    @Test
    void missingItemMessagePicksGearWordingOnlyForWornItems() {
        List<InventorySetupsItem> inventory = List.of(
                new InventorySetupsItem(561, "Nature rune", 7344, false, InventorySetupsStackCompareID.None, false, 25));
        List<InventorySetupsItem> worn = List.of(
                new InventorySetupsItem(13197, "Serpentine helm", 1, false, InventorySetupsStackCompareID.None, false, 0));

        assertEquals(VorkathScript.missingGearMessage("Serpentine helm"),
                VorkathScript.missingItemMessage("Serpentine helm", inventory, worn, 0, 0));
        assertEquals(VorkathScript.missingSupplyMessage("Nature rune", 7234, 0, 7344),
                VorkathScript.missingItemMessage("Nature rune", inventory, worn, 7234, 0));
    }

    @Test
    void missingGearMessageDoesNotAskToBuyMoreOrLowerTheAmount() {
        String message = VorkathScript.missingGearMessage("Serpentine helm");

        assertTrue(message.startsWith("Vorkath stopped: your 'vorkath' inventory setup wears Serpentine helm"));
        assertTrue(message.contains("not in your bank or inventory"));
        assertTrue(message.contains("charged or repaired"));
        assertTrue(message.contains("start the script again at a bank"));
        assertFalse(message.contains("Get more"));
        assertFalse(message.contains("lower the amount"));
    }

    @Test
    void setupQuantityAddsEveryRowOfTheShortItem() {
        List<InventorySetupsItem> setup = List.of(
                new InventorySetupsItem(561, "Nature rune", 7344, false, InventorySetupsStackCompareID.None, false, 25),
                new InventorySetupsItem(397, "Sea turtle", 1, false, InventorySetupsStackCompareID.None, false, 3),
                new InventorySetupsItem(397, "Sea turtle", 1, false, InventorySetupsStackCompareID.None, false, 4));

        assertEquals(7344, VorkathScript.setupQuantity(setup, "Nature rune"));
        assertEquals(2, VorkathScript.setupQuantity(setup, "sea turtle"));
        assertEquals(0, VorkathScript.setupQuantity(setup, "Divine rune pouch"));
    }

    @Test
    void missingTeleportMidFightMessageSaysTheScriptKeepsFighting() {
        String message = VorkathScript.noTeleportMidFightMessage(Teleport.VARROCK_TAB);

        assertTrue(message.contains("you do not have Varrock teleport tabs"));
        assertTrue(message.contains("keep fighting"));
        assertTrue(message.contains("Do not stop the script now"));
        assertFalse(message.contains("start the script again"));
    }

    @Test
    void safeTileIsReachedWithoutWalkingThroughAcid() {
        VorkathScript script = new VorkathScript(null);
        script.getAcidPools().add(new WorldPoint(2272, 4056, 0));

        assertFalse(script.isPathSafe(new WorldPoint(2272, 4058, 0), new WorldPoint(2272, 4054, 0)));
        assertTrue(script.isPathSafe(new WorldPoint(2272, 4058, 0), new WorldPoint(2270, 4054, 0)));
        assertEquals(new WorldPoint(2271, 4054, 0), script.findSafeTile(VORKATH, new WorldPoint(2272, 4058, 0)));
    }

    @Test
    void deadWalkWithPohInRellekkaWithdrawsAHouseTabInsteadOfLoopingForRellekkaTabs() {
        assertEquals("Teleport to house", VorkathScript.deadWalkTeleportItem(true, "Teleport to house"::equals));
        assertEquals("Teleport to house", VorkathScript.deadWalkTeleportItem(true, name -> true));
    }

    @Test
    void deadWalkFallsBackToRellekkaTabs() {
        assertEquals("Rellekka teleport", VorkathScript.deadWalkTeleportItem(true, "Rellekka teleport"::equals));
        assertEquals("Rellekka teleport", VorkathScript.deadWalkTeleportItem(false, name -> true));
    }

    @Test
    void deadWalkWithoutAnyRellekkaTeleportInTheBankHasNothingToWithdraw() {
        assertNull(VorkathScript.deadWalkTeleportItem(true, name -> false));
        assertNull(VorkathScript.deadWalkTeleportItem(false, "Teleport to house"::equals));
    }

    @Test
    void noRellekkaTeleportStopMessageNamesThePohSettingAsThePanelShowsIt() throws NoSuchMethodException {
        String label = VorkathConfig.class.getMethod("pohInRellekka").getAnnotation(ConfigItem.class).name();

        assertTrue(VorkathScript.NO_RELLEKKA_TELEPORT_MESSAGE.contains("'" + label + "'"));
        assertTrue(VorkathScript.NO_RELLEKKA_TELEPORT_MESSAGE.contains("start the script again at a bank"));
    }

    @Test
    void matchedBankVisitWithoutBoltsInTheAmmoSlotStopsInsteadOfStartingATrip() {
        String blocker = VorkathScript.tripStartBlocker(false, true, false);

        assertEquals(VorkathScript.NO_AMMO_IN_SETUP_MESSAGE, blocker);
        assertTrue(blocker.startsWith("Vorkath stopped:"));
        assertTrue(blocker.contains("ammo slot of the 'vorkath' inventory setup"));
        assertTrue(blocker.contains("start the script again at a bank"));
    }

    @Test
    void matchedBankVisitWithoutRellekkaTabsStopsInsteadOfBouncingToTeleportToRellekka() {
        boolean canTravel = VorkathScript.canTravelToRellekka(false, "Teleport to house"::equals, () -> true);
        String blocker = VorkathScript.tripStartBlocker(true, canTravel, false);

        assertEquals(VorkathScript.noRellekkaTravelMessage(false), blocker);
        assertTrue(blocker.startsWith("Vorkath stopped:"));
        assertTrue(blocker.contains("Add Rellekka teleport tabs to your 'vorkath' inventory setup"));
        assertTrue(blocker.contains("start the script again at a bank"));
    }

    @Test
    void matchedBankVisitWithPohInRellekkaButNoHouseTeleportStopsAndNamesTheSetting() throws NoSuchMethodException {
        String label = VorkathConfig.class.getMethod("pohInRellekka").getAnnotation(ConfigItem.class).name();
        boolean canTravel = VorkathScript.canTravelToRellekka(true, "Rellekka teleport"::equals, () -> false);
        String blocker = VorkathScript.tripStartBlocker(true, canTravel, true);

        assertEquals(VorkathScript.noRellekkaTravelMessage(true), blocker);
        assertTrue(blocker.contains("Teleport to house tabs or the runes for Teleport to House"));
        assertTrue(blocker.contains("'" + label + "'"));
    }

    @Test
    void matchedBankVisitWithBoltsAndRellekkaTravelStartsTheTrip() {
        assertNull(VorkathScript.tripStartBlocker(true, VorkathScript.canTravelToRellekka(false, "Rellekka teleport"::equals, () -> false), false));
        assertNull(VorkathScript.tripStartBlocker(true, VorkathScript.canTravelToRellekka(true, name -> false, () -> true), true));
        assertNull(VorkathScript.tripStartBlocker(true, VorkathScript.canTravelToRellekka(true, "Teleport to house"::equals, () -> false), true));
    }

    @Test
    void firebombSideStepGoesTwoTilesToTheChosenSide() {
        WorldPoint player = new WorldPoint(2273, 4057, 0);

        assertEquals(new WorldPoint(2271, 4057, 0), VorkathScript.sideStepTile(player, true, tile -> true));
        assertEquals(new WorldPoint(2275, 4057, 0), VorkathScript.sideStepTile(player, false, tile -> true));
    }

    @Test
    void firebombSideStepAvoidsABlockedTile() {
        WorldPoint player = new WorldPoint(2273, 4057, 0);
        WorldPoint west = new WorldPoint(2271, 4057, 0);

        assertEquals(new WorldPoint(2275, 4057, 0), VorkathScript.sideStepTile(player, true, tile -> !tile.equals(west)));
        assertEquals(west, VorkathScript.sideStepTile(player, true, tile -> false));
    }

    @Test
    void firebombAlreadyDodgedIsNotDodgedAgain() {
        Projectile bomb = mock(Projectile.class);
        when(bomb.getId()).thenReturn(1481);

        assertSame(bomb, VorkathScript.undodgedProjectile(List.of(bomb), 1481, null));
        assertNull(VorkathScript.undodgedProjectile(List.of(bomb), 1481, bomb));
    }

    @Test
    void nextFirebombIsDodgedAfterThePreviousOne() {
        Projectile previous = mock(Projectile.class);
        Projectile next = mock(Projectile.class);
        Projectile acid = mock(Projectile.class);
        when(previous.getId()).thenReturn(1481);
        when(next.getId()).thenReturn(1481);
        when(acid.getId()).thenReturn(1483);

        assertSame(next, VorkathScript.undodgedProjectile(List.of(acid, previous, next), 1481, previous));
        assertNull(VorkathScript.undodgedProjectile(List.of(acid), 1481, null));
    }

    @SuppressWarnings("unchecked")
    private static Client clientWithProjectiles(int... ids) {
        List<Projectile> list = new ArrayList<>();
        for (int id : ids) {
            Projectile projectile = mock(Projectile.class);
            when(projectile.getId()).thenReturn(id);
            list.add(projectile);
        }
        Deque<Projectile> projectiles = mock(Deque.class);
        when(projectiles.iterator()).thenAnswer(invocation -> list.iterator());
        Client client = mock(Client.class);
        when(client.getProjectiles()).thenReturn(projectiles);
        return client;
    }

    @Test
    void acidLaunchedDuringTheFightSwitchesToTheAcidWalk() {
        VorkathScript script = new VorkathScript(null);
        script.state = State.FIGHT_VORKATH;
        Client client = clientWithProjectiles(1481, 1483);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);

            assertTrue(script.switchToAcidIfStarting());
        }
        assertEquals(State.ACID, script.state);
    }

    @Test
    void redAcidLaunchedDuringTheFightSwitchesToTheAcidWalk() {
        VorkathScript script = new VorkathScript(null);
        script.state = State.FIGHT_VORKATH;
        Client client = clientWithProjectiles(1482);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);

            assertTrue(script.switchToAcidIfStarting());
        }
        assertEquals(State.ACID, script.state);
    }

    @Test
    void firebombAloneKeepsFighting() {
        VorkathScript script = new VorkathScript(null);
        script.state = State.FIGHT_VORKATH;
        Client client = clientWithProjectiles(1481);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);

            assertFalse(script.switchToAcidIfStarting());
        }
        assertEquals(State.FIGHT_VORKATH, script.state);
    }

    @Test
    void deathAwayFromVorkathKeepsTheCurrentState() {
        assertEquals(State.BANKING, VorkathScript.stateAfterDeath(State.BANKING));
        assertEquals(State.DEAD_WALK, VorkathScript.stateAfterDeath(State.DEAD_WALK));
        assertEquals(State.TELEPORT_AWAY, VorkathScript.stateAfterDeath(State.TELEPORT_AWAY));
    }
}
