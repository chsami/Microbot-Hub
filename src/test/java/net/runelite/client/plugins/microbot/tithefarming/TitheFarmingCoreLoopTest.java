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
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);

            method("coreLoop", TitheFarmingConfig.class).invoke(new TitheFarmingScript(), mock(TitheFarmingConfig.class));

            walker.verify(() -> Rs2Walker.walkMiniMap(any(WorldPoint.class), anyDouble()));
            global.verify(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()));
        }
    }

    @Test
    void coreLoopSeedsTheNextEmptyPatchWhileADryPlantStillHasTimeToBeWatered() throws Exception {
        TitheFarmPlant empty = patch(2, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmPlant dry = patch(1, 40);
        when(dry.isStage1()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dry));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;

        assertEquals(35, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopBreaksOffPlantingForAPlantWhoseWateringWindowIsClosing() throws Exception {
        TitheFarmPlant empty = patch(1, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmPlant dry = patch(2, 40);
        when(dry.isStage1()).thenReturn(true);
        when(dry.isWateringWindowClosing(any(Duration.class))).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dry));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;

        assertEquals(40, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopWatersAPlantDueWithinThePlantingMarginBeforeSeedingAnotherPatch() throws Exception {
        TitheFarmPlant empty = patch(1, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmPlant dry = patch(2, 40);
        when(dry.isStage1()).thenReturn(true);
        when(dry.isWateringWindowClosing(TitheFarmPlant.PLANTING_MARGIN)).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dry));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;

        assertEquals(40, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopWatersTheUrgentPlantWithTheEarliestDeadlineFirst() throws Exception {
        Instant now = Instant.now();
        TitheFarmPlant later = patch(1, 35);
        when(later.isStage1()).thenReturn(true);
        when(later.isWateringWindowClosing(any(Duration.class))).thenReturn(true);
        when(later.getWateringDeadline()).thenReturn(now.plusSeconds(20));
        TitheFarmPlant sooner = patch(2, 40);
        when(sooner.isStage2()).thenReturn(true);
        when(sooner.isWateringWindowClosing(any(Duration.class))).thenReturn(true);
        when(sooner.getWateringDeadline()).thenReturn(now.plusSeconds(5));
        TitheFarmingScript.plants = new ArrayList<>(List.of(later, sooner));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        assertEquals(40, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopUsesTheShortWateringMarginOnceThePlantingPassIsOver() throws Exception {
        TitheFarmPlant notYet = patch(1, 35);
        when(notYet.isStage1()).thenReturn(true);
        when(notYet.isWateringWindowClosing(TitheFarmPlant.PLANTING_MARGIN)).thenReturn(true);
        TitheFarmPlant closing = patch(2, 40);
        when(closing.isStage2()).thenReturn(true);
        when(closing.isWateringWindowClosing(TitheFarmPlant.WATERING_MARGIN)).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(notYet, closing));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        assertEquals(40, walkTargetOfOneLoop().getRegionX());
    }

    @Test
    void coreLoopRecordsThePlantingTimeWhenItSeedsAPatch() throws Exception {
        Rs2TileObjectModel patchObject = objectAt(SACK);
        TitheFarmPlant empty = patch(1, 35);
        when(empty.getGameObject()).thenReturn(patchObject);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        when(empty.isValidToWater()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;

        runOneLoopNextToThePatch();

        verify(empty).setPlanted(any(Instant.class));
    }

    @Test
    void coreLoopRecordsThePlantingTimeWhenTheSeedIsClickedEvenIfItHasNotLandedYet() throws Exception {
        Rs2TileObjectModel patchObject = objectAt(SACK);
        TitheFarmPlant empty = patch(1, 35);
        when(empty.getGameObject()).thenReturn(patchObject);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        Instant beforeClick = Instant.now();

        runOneLoopNextToThePatch();

        ArgumentCaptor<Instant> planted = ArgumentCaptor.forClass(Instant.class);
        verify(empty).setPlanted(planted.capture());
        assertFalse(planted.getValue().isBefore(beforeClick));
        verify(patchObject).click();
        verify(patchObject, never()).click(any(String.class));
    }

    @Test
    void coreLoopAnnouncesAnEarlyWateringOncePerPlantAndGrowthStage() throws Exception {
        Rs2TileObjectModel patchObject = objectAt(SACK);
        TitheFarmPlant dry = patch(-2, 35);
        when(dry.getGameObject()).thenReturn(patchObject);
        when(dry.isStage1()).thenReturn(true);
        when(dry.isValidToWater()).thenReturn(true);
        when(dry.isWateringWindowClosing(any(Duration.class))).thenReturn(true);
        TitheFarmPlant notSeededYet = patch(-1, 40);
        when(notSeededYet.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(dry, notSeededYet));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        TitheFarmingScript script = new TitheFarmingScript();
        Client client = clientWithPlayerAt(SACK);
        ClientThread clientThread = runsOnCaller();
        String announcement = "Watering a plant early so it doesn't die, then going back to planting";

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            microbot.when(Microbot::getClient).thenReturn(client);
            Method coreLoop = method("coreLoop", TitheFarmingConfig.class);
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));

            microbot.verify(() -> Microbot.log(announcement), times(1));
            verify(patchObject, times(2)).click("water");

            when(dry.isStage1()).thenReturn(false);
            when(dry.isStage2()).thenReturn(true);
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));

            microbot.verify(() -> Microbot.log(announcement), times(2));
        }
    }

    @Test
    void coreLoopKeepsThePlantingTimeOfAWateredGrowingPlant() throws Exception {
        Rs2TileObjectModel patchObject = objectAt(SACK);
        TitheFarmPlant dry = patch(1, 35);
        when(dry.getGameObject()).thenReturn(patchObject);
        when(dry.isStage1()).thenReturn(true);
        when(dry.isValidToWater()).thenReturn(true);
        when(dry.getPlanted()).thenReturn(Instant.now().minusSeconds(70));
        TitheFarmingScript.plants = new ArrayList<>(List.of(dry));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        runOneLoopNextToThePatch();

        verify(dry, never()).setPlanted(any(Instant.class));
    }

    @Test
    void coreLoopKeepsWalkingToTheSamePatchUntilThePlayerArrives() throws Exception {
        TitheFarmPlant empty = patch(1, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmPlant dry = patch(2, 40);
        when(dry.isStage1()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dry));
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

            when(dry.isWateringWindowClosing(TitheFarmPlant.PLANTING_MARGIN)).thenReturn(true);
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));

            ArgumentCaptor<WorldPoint> targets = ArgumentCaptor.forClass(WorldPoint.class);
            walker.verify(() -> Rs2Walker.walkMiniMap(targets.capture(), anyDouble()), times(2));
            assertEquals(35, targets.getAllValues().get(0).getRegionX());
            assertEquals(35, targets.getAllValues().get(1).getRegionX());
            inventory.verifyNoInteractions();
        }
    }

    @Test
    void coreLoopDropsTheWalkTargetWhenAnotherPlantIsAboutToDie() throws Exception {
        TitheFarmPlant empty = patch(1, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        when(empty.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmPlant dry = patch(2, 40);
        when(dry.isStage1()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dry));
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

            when(dry.isWateringWindowClosing(any(Duration.class))).thenReturn(true);
            coreLoop.invoke(script, mock(TitheFarmingConfig.class));

            ArgumentCaptor<WorldPoint> targets = ArgumentCaptor.forClass(WorldPoint.class);
            walker.verify(() -> Rs2Walker.walkMiniMap(targets.capture(), anyDouble()), times(2));
            assertEquals(35, targets.getAllValues().get(0).getRegionX());
            assertEquals(40, targets.getAllValues().get(1).getRegionX());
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
    void coreLoopStartsTheNextRoundWhenOnlyEmptyAndDeadPatchesRemain() throws Exception {
        TitheFarmPlant empty = patch(1, 35);
        when(empty.isEmptyPatch()).thenReturn(true);
        TitheFarmPlant dead = patch(2, 40);
        when(dead.isDead()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(empty, dead));
        TitheFarmingScript.state = TitheFarmState.HARVEST;

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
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

    private static TitheFarmPlant plantToVisit() {
        TitheFarmPlant plant = mock(TitheFarmPlant.class);
        when(plant.isEmptyPatchOrSeedling()).thenReturn(true);
        TitheFarmingScript.plants = new ArrayList<>(List.of(plant));
        TitheFarmingScript.state = TitheFarmState.PLANTING_SEEDS;
        return plant;
    }

    private static TitheFarmPlant patch(int index, int regionX) {
        TitheFarmPlant plant = mock(TitheFarmPlant.class);
        when(plant.getIndex()).thenReturn(index);
        plant.regionX = regionX;
        plant.regionY = 25;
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

            ArgumentCaptor<WorldPoint> target = ArgumentCaptor.forClass(WorldPoint.class);
            walker.verify(() -> Rs2Walker.walkMiniMap(target.capture(), anyDouble()));
            inventory.verifyNoInteractions();
            return target.getValue();
        }
    }

    private static void runOneLoopNextToThePatch() throws Exception {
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

            walker.verifyNoInteractions();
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
