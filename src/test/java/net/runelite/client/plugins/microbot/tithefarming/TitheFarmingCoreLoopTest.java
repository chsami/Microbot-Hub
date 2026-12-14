package net.runelite.client.plugins.microbot.tithefarming;

import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.tithefarming.enums.TitheFarmLanes;
import net.runelite.client.plugins.microbot.tithefarming.enums.TitheFarmState;
import net.runelite.client.plugins.microbot.tithefarming.models.TitheFarmPlant;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TitheFarmingCoreLoopTest {

    private static final WorldPoint SACK = new WorldPoint(1805, 3501, 0);
    private static final WorldPoint FAR_AWAY = new WorldPoint(1835, 3501, 0);
    private static final WorldPoint NORTH_END = new WorldPoint(1832, 3505, 0);
    private static final WorldPoint LANE_MIDDLE = new WorldPoint(1832, 3490, 0);
    private static final WorldPoint OUT_OF_REACH = new WorldPoint(1700, 3400, 0);
    private static final WorldPoint INSTANCE_DOOR = new WorldPoint(12253, 3941, 0);

    private List<TitheFarmPlant> savedPlants;
    private TitheFarmState savedState;

    @BeforeEach
    void saveStatics() {
        savedPlants = TitheFarmingScript.plants;
        savedState = TitheFarmingScript.state;
    }

    @AfterEach
    void restoreStatics() {
        TitheFarmingScript.plants = savedPlants;
        TitheFarmingScript.state = savedState;
    }

    @Test
    void coreLoopSkipsTheTickWhenTheLocalPlayerIsNotLoaded() {
        TitheFarmPlant plant = plantToVisit();
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(null);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);

            assertDoesNotThrow(() -> method("coreLoop", TitheFarmingConfig.class).invoke(new TitheFarmingScript(), mock(TitheFarmingConfig.class)));

            walker.verify(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble()), never());
            inventory.verifyNoInteractions();
            verify(plant, never()).isValidToWater();
            verify(plant, never()).isValidToHarvest();
        }
    }

    @Test
    void coreLoopWalksToThePatchWhenTheLocalPlayerIsLoaded() throws Exception {
        plantToVisit();
        Player localPlayer = mock(Player.class);
        when(localPlayer.getWorldLocation()).thenReturn(new WorldPoint(1805, 3501, 0));
        WorldView worldView = mock(WorldView.class);
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(localPlayer);
        when(client.getTopLevelWorldView()).thenReturn(worldView);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            walker.when(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble())).thenReturn(true);

            method("coreLoop", TitheFarmingConfig.class).invoke(new TitheFarmingScript(), mock(TitheFarmingConfig.class));

            walker.verify(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble()));
        }
    }

    @Test
    void coreLoopWatersADryPlantAboutToGrowBeforeSeedingTheNextEmptyPatch() throws Exception {
        TitheFarmPlant empty = patch(1, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmPlant dry = patch(2, 40);
        when(dry.isStage1()).thenReturn(true);
        when(dry.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(5));
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dry));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;

        assertEquals(40, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopKeepsSeedingTheLaneWhileTheFirstDryPlantHasTimeLeft() throws Exception {
        TitheFarmPlant dry = patch(1, 35, 34);
        when(dry.isStage1()).thenReturn(true);
        when(dry.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(40));
        TitheFarmPlant empty = patch(10, 40, 49);
        when(empty.isEmptyPatch()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(dry, empty));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePosition = 1;

        WorldPoint target = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(40, target.getRegionX());
        assertEquals(49, target.getRegionY());
    }

    @Test
    void coreLoopSavesTheDryPlantAboutToGrowBeforeLowerIndexDryPlantsWithTimeLeft() throws Exception {
        TitheFarmPlant relaxed = patch(1, 35, 34);
        when(relaxed.isStage2()).thenReturn(true);
        TitheFarmPlant urgent = patch(12, 45, 46);
        when(urgent.isStage1()).thenReturn(true);
        when(urgent.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(3));
        TitheFarmingScript.plants = new ArrayList<>(List.of(relaxed, urgent));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        assertEquals(45, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopFinishesTheWateringPassBeforeWrappingToTheStartOfTheLane() throws Exception {
        TitheFarmPlant first = patch(1, 35, 34);
        TitheFarmPlant middle = patch(5, 35, 43);
        TitheFarmPlant next = patch(6, 40, 43);
        TitheFarmingScript.plants = new ArrayList<>(List.of(first, middle, next));
        TitheFarmingScript.state = TitheFarmState.HARVEST;
        TitheFarmingScript script = new TitheFarmingScript();

        when(middle.isStage1()).thenReturn(true);
        assertEquals(43, walkTargetOfOneLoop(script, NORTH_END).getRegionY());

        when(middle.isStage1()).thenReturn(false);
        when(first.isStage2()).thenReturn(true);
        when(next.isStage1()).thenReturn(true);
        WorldPoint continued = walkTargetOfOneLoop(script, NORTH_END);
        assertEquals(40, continued.getRegionX());
        assertEquals(43, continued.getRegionY());

        when(next.isStage1()).thenReturn(false);
        assertEquals(34, walkTargetOfOneLoop(script, NORTH_END).getRegionY());
    }

    @Test
    void coreLoopKeepsPlantingTheLaneWhenARipePlantComesUpDuringAnEarlyWateringPass() throws Exception {
        TitheFarmPlant urgent = patch(1, 35, 34);
        TitheFarmPlant ripe = patch(2, 40, 34);
        TitheFarmPlant dry = patch(3, 35, 40);
        TitheFarmPlant empty = patch(4, 40, 40);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(urgent, ripe, dry, empty));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();

        when(urgent.isStage1()).thenReturn(true);
        assertEquals(34, walkTargetOfOneLoop(script, NORTH_END).getRegionY());

        when(urgent.isStage1()).thenReturn(false);
        when(ripe.isValidToHarvest()).thenReturn(true);
        when(dry.isStage1()).thenReturn(true);
        WorldPoint harvested = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(40, harvested.getRegionX());
        assertEquals(34, harvested.getRegionY());
        assertEquals(TitheFarmState.PLANTING_SEEDS, TitheFarmingScript.state);

        when(ripe.isValidToHarvest()).thenReturn(false);
        when(ripe.isHarvested()).thenReturn(true);
        when(ripe.isEmptyPatch()).thenReturn(true);
        when(ripe.isEmptyPatchOrSeedling()).thenReturn(true);
        when(dry.isStage1()).thenReturn(false);
        WorldPoint resumed = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(40, resumed.getRegionX());
        assertEquals(40, resumed.getRegionY());
    }

    @Test
    void coreLoopGoesBackToPlantingWhenALowerIndexPlantDriesAfterTheEarlyPassMovedPastIt() throws Exception {
        TitheFarmPlant first = patch(1, 35, 34);
        TitheFarmPlant urgent = patch(5, 35, 43);
        TitheFarmPlant empty = patch(6, 40, 43);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(first, urgent, empty));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();

        when(urgent.isStage1()).thenReturn(true);
        assertEquals(43, walkTargetOfOneLoop(script, NORTH_END).getRegionY());

        when(urgent.isStage1()).thenReturn(false);
        when(first.isStage1()).thenReturn(true);
        WorldPoint resumed = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(40, resumed.getRegionX());
        assertEquals(43, resumed.getRegionY());
    }

    @Test
    void coreLoopMarksAPatchAsHarvestedWhenItHarvestsIt() throws Exception {
        Rs2TileObjectModel patchObject = objectAt(SACK);
        TitheFarmPlant ripe = patch(1, 35);
        when(ripe.getGameObject()).thenReturn(patchObject);
        when(ripe.isValidToHarvest()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(ripe));
        TitheFarmingScript.state = TitheFarmState.HARVEST;
        Client client = clientWithPlayerAt(SACK);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);

            method("coreLoop", TitheFarmingConfig.class).invoke(new TitheFarmingScript(), mock(TitheFarmingConfig.class));

            verify(patchObject).click("harvest");
            verify(ripe).setHarvested(true);
        }
    }

    @Test
    void coreLoopKeepsWateringDryPlantsWhileHarvesting() throws Exception {
        TitheFarmPlant dry = patch(1, 40);
        when(dry.isStage2()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(dry));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        assertEquals(40, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopWatersInIndexOrderEvenWhenAHigherIndexDryPlantIsNearer() throws Exception {
        TitheFarmPlant farStage1 = patch(1, 35, 25);
        when(farStage1.isStage1()).thenReturn(true);
        TitheFarmPlant nearStage2 = patch(10, 40, 46);
        when(nearStage2.isStage2()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(nearStage2, farStage1));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        WorldPoint target = walkTargetOfOneLoop(NORTH_END);

        assertEquals(35, target.getRegionX());
        assertEquals(25, target.getRegionY());
    }

    @Test
    void coreLoopHarvestsInIndexOrderEvenWhenAHigherIndexRipePlantIsNearer() throws Exception {
        TitheFarmPlant farRipe = patch(1, 35, 25);
        when(farRipe.isValidToHarvest()).thenReturn(true);
        TitheFarmPlant nearRipe = patch(9, 35, 49);
        when(nearRipe.isValidToHarvest()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(nearRipe, farRipe));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        WorldPoint target = walkTargetOfOneLoop(NORTH_END);

        assertEquals(35, target.getRegionX());
        assertEquals(25, target.getRegionY());
    }

    @Test
    void coreLoopPrefersTheLowerIndexWhenTwoDuePlantsAreEquallyNear() throws Exception {
        TitheFarmPlant higher = patch(8, 35, 46);
        when(higher.isStage1()).thenReturn(true);
        TitheFarmPlant lower = patch(7, 45, 46);
        when(lower.isStage2()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(higher, lower));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        assertEquals(45, walkTargetOfOneLoop(NORTH_END).getRegionX());
    }

    @Test
    void coreLoopKeepsThePatternOrderWhenPlantingEvenIfAHigherIndexPatchIsNearer() throws Exception {
        TitheFarmPlant nearEmpty = patch(10, 40, 49);
        when(nearEmpty.isEmptyPatch()).thenReturn(true);
        when(nearEmpty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmPlant farEmpty = patch(1, 35, 34);
        when(farEmpty.isEmptyPatch()).thenReturn(true);
        when(farEmpty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(nearEmpty, farEmpty));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;

        WorldPoint target = walkTargetOfOneLoop(NORTH_END);

        assertEquals(35, target.getRegionX());
        assertEquals(34, target.getRegionY());
    }

    @Test
    void coreLoopStartsTheNextRoundWhenOnlyEmptyAndDeadPatchesRemain() throws Exception {
        TitheFarmPlant empty = patch(1, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        TitheFarmPlant dead = patch(2, 40);
        when(dead.isDead()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dead));
        TitheFarmingScript.state = TitheFarmState.HARVEST;
        Client client = clientWithPlayerAt(SACK);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            method("coreLoop", TitheFarmingConfig.class).invoke(new TitheFarmingScript(), mock(TitheFarmingConfig.class));

            assertEquals(TitheFarmState.STARTING, TitheFarmingScript.state);
            walker.verifyNoInteractions();
            inventory.verifyNoInteractions();
        }
    }

    @Test
    void coreLoopDoesNotReplantAPatchWhosePlantDiedMidCycle() throws Exception {
        Rs2TileObjectModel patchObject = objectAt(SACK);
        TitheFarmPlant growing = patch(1, 35);
        when(growing.getGameObject()).thenReturn(patchObject);
        TitheFarmPlant dead = patch(2, 40);
        when(dead.getGameObject()).thenReturn(patchObject);
        when(dead.isDead()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(growing, dead));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        Client client = clientWithPlayerAt(SACK);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            Method coreLoop = method("coreLoop", TitheFarmingConfig.class);
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));

            when(dead.isDead()).thenReturn(false);
            when(dead.isEmptyPatch()).thenReturn(true);
            when(dead.isEmptyPatchOrSeedling()).thenReturn(true);
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));

            assertEquals(TitheFarmState.PLANTING_SEEDS, TitheFarmingScript.state);
            walker.verifyNoInteractions();
            inventory.verifyNoInteractions();
            verify(patchObject, never()).click();

            when(growing.isDead()).thenReturn(true);
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));

            assertEquals(TitheFarmState.STARTING, TitheFarmingScript.state);
        }
    }

    @Test
    void coreLoopWatersADryPlantBehindTheLaneInsteadOfIdlingAtTheGrowingNextPatch() throws Exception {
        TitheFarmPlant behind = patch(1, 35, 34);
        when(behind.isStage2()).thenReturn(true);
        when(behind.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(40));
        TitheFarmPlant next = patch(2, 40, 34);
        when(next.wateredStage()).thenReturn(1);
        TitheFarmingScript.plants = new ArrayList<>(List.of(behind, next));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePosition = 1;
        script.routePass = 1;

        WorldPoint target = walkTargetOfOneLoop(script, LANE_MIDDLE);

        assertEquals(35, target.getRegionX());
        assertEquals(34, target.getRegionY());
        assertEquals(1, script.routePosition);
        assertEquals(1, script.routePass);
    }

    @Test
    void coreLoopPicksTheNearestDuePlantWhileTheNextPatchIsGrowing() throws Exception {
        TitheFarmPlant far = patch(1, 35, 25);
        when(far.isStage2()).thenReturn(true);
        when(far.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(40));
        TitheFarmPlant near = patch(2, 35, 34);
        when(near.isStage2()).thenReturn(true);
        when(near.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(40));
        TitheFarmPlant next = patch(5, 40, 34);
        when(next.wateredStage()).thenReturn(1);
        TitheFarmingScript.plants = new ArrayList<>(List.of(far, near, next));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePosition = 2;
        script.routePass = 1;

        WorldPoint target = walkTargetOfOneLoop(script, LANE_MIDDLE);

        assertEquals(35, target.getRegionX());
        assertEquals(34, target.getRegionY());
        assertEquals(2, script.routePosition);
    }

    @Test
    void coreLoopRescuesAFarDryPlantEarlierToCoverTheRunThere() throws Exception {
        TitheFarmPlant current = patch(1, 40, 49);
        when(current.isStage1()).thenReturn(true);
        TitheFarmPlant between = patch(2, 35, 49);
        TitheFarmPlant between2 = patch(3, 35, 46);
        TitheFarmPlant far = patch(4, 35, 25);
        when(far.isStage1()).thenReturn(true);
        when(far.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(14));
        TitheFarmingScript.plants = new ArrayList<>(List.of(current, between, between2, far));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePass = 1;

        WorldPoint target = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(35, target.getRegionX());
        assertEquals(25, target.getRegionY());
        assertEquals(0, script.routePosition);
    }

    @Test
    void coreLoopWaitsAtTheNextPatchInTheLaneWhenNoPlantNeedsAction() throws Exception {
        Rs2TileObjectModel behindObject = objectAt(OUT_OF_REACH);
        TitheFarmPlant behind = patch(1, 35, 34);
        when(behind.getGameObject()).thenReturn(behindObject);
        when(behind.wateredStage()).thenReturn(3);
        Rs2TileObjectModel nextObject = objectAt(LANE_MIDDLE);
        TitheFarmPlant next = patch(2, 40, 34);
        when(next.getGameObject()).thenReturn(nextObject);
        when(next.wateredStage()).thenReturn(1);
        TitheFarmingScript.plants = new ArrayList<>(List.of(behind, next));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePosition = 1;
        script.routePass = 1;
        Client client = clientWithPlayerAt(LANE_MIDDLE);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);

            method("coreLoop", TitheFarmingConfig.class).invoke(script, mock(TitheFarmingConfig.class));

            walker.verifyNoInteractions();
            inventory.verifyNoInteractions();
            verify(behindObject, never()).click(any(String.class));
            verify(nextObject, never()).click(any(String.class));
            assertEquals(1, script.routePosition);
            assertEquals(1, script.routePass);
        }
    }

    @Test
    void coreLoopGoesBackForADryPlantOnlyWhenTheLaneWouldReachItTooLate() throws Exception {
        TitheFarmPlant behind = patch(1, 35, 34);
        when(behind.isStage2()).thenReturn(true);
        when(behind.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(6));
        TitheFarmPlant next = patch(2, 40, 34);
        when(next.wateredStage()).thenReturn(1);
        TitheFarmingScript.plants = new ArrayList<>(List.of(behind, next));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePosition = 1;
        script.routePass = 1;

        WorldPoint target = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(35, target.getRegionX());
        assertEquals(34, target.getRegionY());
        assertEquals(1, script.routePosition);
    }

    @Test
    void coreLoopKeepsToTheLaneWhenADryPlantFarAheadIsNotAboutToDie() throws Exception {
        TitheFarmPlant current = patch(1, 35, 34);
        when(current.isStage1()).thenReturn(true);
        TitheFarmPlant between = patch(2, 40, 34);
        TitheFarmPlant ahead = patch(3, 40, 46);
        when(ahead.isStage1()).thenReturn(true);
        when(ahead.timeUntilGrowth(any(Instant.class))).thenReturn(Duration.ofSeconds(11));
        TitheFarmingScript.plants = new ArrayList<>(List.of(current, between, ahead));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePass = 1;

        WorldPoint target = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(35, target.getRegionX());
        assertEquals(34, target.getRegionY());
    }

    @Test
    void coreLoopStartsTheHarvestPassAtTheFirstPatchOnceTheLastStage2PlantIsWatered() throws Exception {
        TitheFarmPlant first = patch(1, 35, 34);
        when(first.wateredStage()).thenReturn(3);
        TitheFarmPlant last = patch(2, 40, 34);
        when(last.wateredStage()).thenReturn(3);
        TitheFarmingScript.plants = new ArrayList<>(List.of(first, last));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        script.routePosition = 1;
        script.routePass = 2;

        when(first.wateredStage()).thenReturn(0);
        when(first.isValidToHarvest()).thenReturn(true);
        WorldPoint target = walkTargetOfOneLoop(script, NORTH_END);

        assertEquals(35, target.getRegionX());
        assertEquals(0, script.routePosition);
        assertEquals(3, script.routePass);
        assertEquals(TitheFarmState.HARVEST, TitheFarmingScript.state);
    }

    @Test
    void routeStepWaitsForAPlantWateredForThisPassAndSkipsOnesAlreadyDone() {
        TitheFarmPlant seedlingWatered = mock(TitheFarmPlant.class);
        when(seedlingWatered.wateredStage()).thenReturn(1);
        TitheFarmPlant emptyPatch = mock(TitheFarmPlant.class);
        when(emptyPatch.isEmptyPatch()).thenReturn(true);
        TitheFarmPlant harvested = mock(TitheFarmPlant.class);
        when(harvested.isEmptyPatch()).thenReturn(true);
        when(harvested.isHarvested()).thenReturn(true);
        TitheFarmPlant dead = mock(TitheFarmPlant.class);
        when(dead.isDead()).thenReturn(true);

        assertEquals(TitheFarmingScript.RouteStep.SKIP, TitheFarmingScript.routeStep(seedlingWatered, 0));
        assertEquals(TitheFarmingScript.RouteStep.WAIT, TitheFarmingScript.routeStep(seedlingWatered, 1));
        assertEquals(TitheFarmingScript.RouteStep.SKIP, TitheFarmingScript.routeStep(seedlingWatered, 2));
        assertEquals(TitheFarmingScript.RouteStep.ACT, TitheFarmingScript.routeStep(emptyPatch, 0));
        assertEquals(TitheFarmingScript.RouteStep.SKIP, TitheFarmingScript.routeStep(emptyPatch, 1));
        assertEquals(TitheFarmingScript.RouteStep.SKIP, TitheFarmingScript.routeStep(harvested, 0));
        assertEquals(TitheFarmingScript.RouteStep.SKIP, TitheFarmingScript.routeStep(dead, 1));
    }

    @Test
    void randomizeAlwaysPicksARealLaneAndKeepsItForTheWholeRun() {
        TitheFarmingConfig config = mock(TitheFarmingConfig.class);
        when(config.Lanes()).thenReturn(TitheFarmLanes.Randomize);
        for (int run = 0; run < 50; run++) {
            TitheFarmingScript script = new TitheFarmingScript();
            script.init(config);
            List<TitheFarmPlant> first = TitheFarmingScript.plants;
            assertFalse(first.isEmpty());
            script.init(config);
            assertEquals(first.get(0).regionX, TitheFarmingScript.plants.get(0).regionX);
            assertEquals(first.get(0).regionY, TitheFarmingScript.plants.get(0).regionY);
        }
    }

    @Test
    void walkToBarrelDoesNotWalkWhenTheLocalPlayerIsNotLoaded() {
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(null);
        Rs2TileObjectCache cache = cacheWithNearest(objectAt(SACK));
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);

            assertDoesNotThrow(() -> method("walkToBarrel").invoke(new TitheFarmingScript()));

            walker.verify(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble()), never());
            global.verify(() -> Global.sleepUntil(any(BooleanSupplier.class)), never());
        }
    }

    @Test
    void depositSackWaitsWithoutClickingWhenTheLocalPlayerIsNotLoaded() throws Exception {
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(null);
        Rs2TileObjectModel sack = objectAt(SACK);
        Rs2TileObjectCache cache = cacheWithNearest(sack);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            inventory.when(() -> Rs2Inventory.hasItem(anyInt())).thenReturn(true);

            Object handled = method("depositSack").invoke(new TitheFarmingScript());

            assertEquals(true, handled);
            verify(sack, never()).click();
            walker.verify(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble()), never());
        }
    }

    @Test
    void depositSackTreatsALostLocalPlayerAsNotArrivedWhileWalking() throws Exception {
        Player localPlayer = mock(Player.class);
        when(localPlayer.getWorldLocation()).thenReturn(FAR_AWAY);
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(localPlayer);
        Rs2TileObjectModel sack = objectAt(SACK);
        Rs2TileObjectCache cache = cacheWithNearest(sack);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            inventory.when(() -> Rs2Inventory.hasItem(anyInt())).thenReturn(true);

            method("depositSack").invoke(new TitheFarmingScript());

            walker.verify(() -> Rs2Walker.walkMiniMap(SACK, 1));
            ArgumentCaptor<BooleanSupplier> waits = ArgumentCaptor.forClass(BooleanSupplier.class);
            global.verify(() -> Global.sleepUntil(waits.capture()), times(2));
            BooleanSupplier arrived = waits.getAllValues().get(1);

            when(client.getLocalPlayer()).thenReturn(null);
            assertFalse(arrived.getAsBoolean());

            when(localPlayer.getWorldLocation()).thenReturn(SACK);
            when(client.getLocalPlayer()).thenReturn(localPlayer);
            assertTrue(arrived.getAsBoolean());
        }
    }

    @Test
    void interactWithObjectClicksTheFarmDoorInsideTheInstanceWithoutWalking() throws Exception {
        Rs2TileObjectModel door = objectAt(INSTANCE_DOOR);
        Client client = clientWithPlayerAt(new WorldPoint(12249, 3941, 0));
        Rs2TileObjectCache cache = cacheWithNearest(door);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(1809, 3501, 0));
            when(door.click()).thenReturn(true);

            Object clicked = method("interactWithObject", int.class, String.class).invoke(null, 27445, null);

            assertEquals(true, clicked);
            verify(door).click();
            walker.verifyNoInteractions();
        }
    }

    @Test
    void interactWithObjectWalksTheMinimapTowardsAFarObjectInTheSameSpace() throws Exception {
        Rs2TileObjectModel door = objectAt(INSTANCE_DOOR);
        WorldPoint farInside = new WorldPoint(INSTANCE_DOOR.getX() - 60, INSTANCE_DOOR.getY(), 0);
        Client client = clientWithPlayerAt(farInside);
        Rs2TileObjectCache cache = cacheWithNearest(door);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            walker.when(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble())).thenReturn(true);

            Object clicked = method("interactWithObject", int.class, String.class).invoke(null, 27445, null);

            assertEquals(false, clicked);
            walker.verify(() -> Rs2Walker.walkMiniMap(INSTANCE_DOOR, 1));
            walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class)), never());
            verify(door, never()).click();
        }
    }

    @Test
    void interactWithObjectClicksAFarObjectWhenTheMinimapCannotReachIt() throws Exception {
        Rs2TileObjectModel door = objectAt(INSTANCE_DOOR);
        WorldPoint farInside = new WorldPoint(INSTANCE_DOOR.getX() - 60, INSTANCE_DOOR.getY(), 0);
        Client client = clientWithPlayerAt(farInside);
        Rs2TileObjectCache cache = cacheWithNearest(door);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            walker.when(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble())).thenReturn(false);

            method("interactWithObject", int.class, String.class).invoke(null, 27445, null);

            verify(door).click();
            walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class)), never());
        }
    }

    private static TitheFarmPlant plantToVisit() {
        TitheFarmPlant plant = mock(TitheFarmPlant.class);
        Rs2TileObjectModel patchObject = objectAt(OUT_OF_REACH);
        when(plant.getGameObject()).thenReturn(patchObject);
        when(plant.isEmptyPatch()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(plant));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        return plant;
    }

    private static TitheFarmPlant patch(int index, int regionX) {
        return patch(index, regionX, 25);
    }

    private static TitheFarmPlant patch(int index, int regionX, int regionY) {
        TitheFarmPlant plant = mock(TitheFarmPlant.class);
        Rs2TileObjectModel patchObject = objectAt(OUT_OF_REACH);
        when(plant.getGameObject()).thenReturn(patchObject);
        when(plant.timeUntilGrowth(any(Instant.class))).thenReturn(null);
        when(plant.getIndex()).thenReturn(index);
        plant.regionX = regionX;
        plant.regionY = regionY;
        return plant;
    }

    private static Client clientWithPlayerAt(WorldPoint location) {
        Player localPlayer = mock(Player.class);
        when(localPlayer.getWorldLocation()).thenReturn(location);
        WorldView worldView = mock(WorldView.class);
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(localPlayer);
        when(client.getTopLevelWorldView()).thenReturn(worldView);
        return client;
    }

    private static WorldPoint walkTargetOfOneLoop() throws Exception {
        return walkTargetOfOneLoop(SACK);
    }

    private static WorldPoint walkTargetOfOneLoop(WorldPoint playerLocation) throws Exception {
        return walkTargetOfOneLoop(new TitheFarmingScript(), playerLocation);
    }

    private static WorldPoint walkTargetOfOneLoop(TitheFarmingScript script, WorldPoint playerLocation) throws Exception {
        Client client = clientWithPlayerAt(playerLocation);
        ClientThread clientThread = runsOnCaller();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            walker.when(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble())).thenReturn(true);

            method("coreLoop", TitheFarmingConfig.class).invoke(script, mock(TitheFarmingConfig.class));

            ArgumentCaptor<WorldPoint> target = ArgumentCaptor.forClass(WorldPoint.class);
            walker.verify(() -> Rs2Walker.walkMiniMap(target.capture(), anyDouble()));
            inventory.verifyNoInteractions();
            return target.getValue();
        }
    }

    private static Rs2TileObjectModel objectAt(WorldPoint location) {
        Rs2TileObjectModel model = mock(Rs2TileObjectModel.class);
        when(model.getWorldLocation()).thenReturn(location);
        return model;
    }

    private static Rs2TileObjectCache cacheWithNearest(Rs2TileObjectModel model) {
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
        when(query.withId(anyInt())).thenReturn(query);
        when(query.nearest()).thenReturn(model);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);
        return cache;
    }

    @SuppressWarnings("unchecked")
    private static ClientThread runsOnCaller() {
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.invoke(any(Supplier.class))).thenAnswer(call -> ((Supplier<Object>) call.getArgument(0)).get());
        return clientThread;
    }

    private static Method method(String name, Class<?>... parameterTypes) throws NoSuchMethodException {
        Method method = TitheFarmingScript.class.getDeclaredMethod(name, parameterTypes);
        method.setAccessible(true);
        return method;
    }
}
