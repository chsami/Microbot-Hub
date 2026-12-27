package net.runelite.client.plugins.microbot.roguesden;

import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RoguesDenClickObstacleTest {

    private static final Obstacles.Obstacle ENTRANCE = new Obstacles.Obstacle(3048, 4997, 7251);
    private static final Obstacles.Obstacle NEXT = new Obstacles.Obstacle(3039, 4999, "Stand");
    private static final WorldPoint OUTSIDE_ENTRANCE = new WorldPoint(3050, 4997, 0);
    private static final Obstacles.Obstacle WALL_STAND = new Obstacles.Obstacle(2992, 5088, "Stand");
    private static final Obstacles.Obstacle WALL_SEARCH = new Obstacles.Obstacle(2992, 5088, "Search", 7249, 750);
    private static final Obstacles.Obstacle AFTER_WALL = new Obstacles.Obstacle(2993, 5088, "Stand");
    private static final Obstacles.Obstacle[] GRILL_MAZE = {
            new Obstacles.Obstacle(3040, 5070, "Stand"),
            new Obstacles.Obstacle(3039, 5070, "Open", 7255, 0),
            new Obstacles.Obstacle(3038, 5069, "Stand"),
            new Obstacles.Obstacle(3038, 5068, "Open", 7255, 0),
            new Obstacles.Obstacle(3037, 5052, "Run")
    };

    private Obstacles.Obstacle[] previousObstacles;

    @BeforeEach
    void setUp() {
        previousObstacles = Obstacles.OBSTACLES;
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, NEXT};
    }

    @AfterEach
    void tearDown() {
        Obstacles.OBSTACLES = previousObstacles;
    }

    @Test
    void nullPlayerLocationSkipsTick() throws Exception {
        RoguesDenScript script = new RoguesDenScript();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(null);

            assertTrue(clickObstacle(script));

            microbot.verifyNoInteractions();
        }
    }

    @Test
    void entranceWaitToleratesNullPlayerLocation() throws Exception {
        RoguesDenScript script = new RoguesDenScript();
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(mock(Rs2TileObjectQueryable.class));

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(OUTSIDE_ENTRANCE);

            assertTrue(clickObstacle(script));

            ArgumentCaptor<BooleanSupplier> predicate = ArgumentCaptor.forClass(BooleanSupplier.class);
            global.verify(() -> Global.sleepUntil(predicate.capture()));

            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            assertDoesNotThrow(() -> assertFalse(predicate.getValue().getAsBoolean()));

            player.when(Rs2Player::getWorldLocation).thenReturn(ENTRANCE.getTile());
            assertTrue(predicate.getValue().getAsBoolean());
        }
    }

    @Test
    void flashPowderNullPlayerLocationSkipsTick() throws Exception {
        RoguesDenScript script = new RoguesDenScript();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Npc> npc = mockStatic(Rs2Npc.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            inventory.when(() -> Rs2Inventory.hasItem(ItemID.ROGUESDEN_FLASH_POWDER)).thenReturn(true);

            assertTrue(invoke(script, "useFlashPowder"));

            microbot.verifyNoInteractions();
            npc.verifyNoInteractions();
        }
    }

    @Test
    void searchesTrappedWallFromAdjacentTile() throws Exception {
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, WALL_STAND, WALL_SEARCH, AFTER_WALL};
        RoguesDenScript script = new RoguesDenScript();
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(2991, 5087, 1));
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);

            assertFalse(clickObstacle(script));

            verify(query).interact(WALL_SEARCH.getObjectId(), "search");
            walker.verifyNoInteractions();
        }
    }

    @Test
    void walksToWallStandTileWhenFarFromWall() throws Exception {
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, WALL_STAND, WALL_SEARCH, AFTER_WALL};
        RoguesDenScript script = new RoguesDenScript();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(2988, 5087, 1));
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            walker.when(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile())).thenReturn(true);

            assertFalse(clickObstacle(script));

            walker.verify(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile()));
            microbot.verify(Microbot::getRs2TileObjectCache, never());
        }
    }

    @Test
    void turnsCameraWhenStandStepIsNotReached() throws Exception {
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, WALL_STAND, WALL_SEARCH, AFTER_WALL};
        RoguesDenScript script = new RoguesDenScript();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Camera> camera = mockStatic(Rs2Camera.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(2988, 5087, 1));
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            walker.when(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile())).thenReturn(true);

            for (int i = 0; i < RoguesDenScript.STUCK_WALK_ATTEMPTS; i++) {
                clickObstacle(script);
            }
            camera.verifyNoInteractions();

            clickObstacle(script);
            camera.verify(() -> Rs2Camera.angleToTile(WALL_STAND.getTile()));
            microbot.verify(() -> Microbot.log(anyString()));
            walker.verify(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile()), times(RoguesDenScript.STUCK_WALK_ATTEMPTS + 1));
        }
    }

    @Test
    void logsStuckStandStepOnlyTwicePerTile() throws Exception {
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, WALL_STAND, WALL_SEARCH, AFTER_WALL};
        RoguesDenScript script = new RoguesDenScript();
        int firings = RoguesDenScript.STUCK_WALK_REPORTS;

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Camera> camera = mockStatic(Rs2Camera.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(2988, 5087, 1));
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            walker.when(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile())).thenReturn(true);

            for (int i = 0; i < (RoguesDenScript.STUCK_WALK_ATTEMPTS + 1) * firings; i++) {
                clickObstacle(script);
            }

            camera.verify(() -> Rs2Camera.angleToTile(WALL_STAND.getTile()), times(firings));
            microbot.verify(() -> Microbot.log(startsWith("Can't reach")), times(1));
            microbot.verify(() -> Microbot.log(startsWith("Still can't reach")), times(1));
            microbot.verify(() -> Microbot.showMessage(anyString()), never());

            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(2989, 5087, 1));
            for (int i = 0; i <= RoguesDenScript.STUCK_WALK_ATTEMPTS; i++) {
                clickObstacle(script);
            }

            microbot.verify(() -> Microbot.log(startsWith("Can't reach")), times(2));
        }
    }

    @Test
    void doesNotTurnCameraWhilePlayerKeepsMoving() throws Exception {
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, WALL_STAND, WALL_SEARCH, AFTER_WALL};
        RoguesDenScript script = new RoguesDenScript();
        AtomicInteger calls = new AtomicInteger();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Camera> camera = mockStatic(Rs2Camera.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation)
                    .thenAnswer(invocation -> new WorldPoint(2980 + calls.getAndIncrement() % 8, 5087, 1));
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            walker.when(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile())).thenReturn(true);

            for (int i = 0; i < RoguesDenScript.STUCK_WALK_ATTEMPTS * 3; i++) {
                clickObstacle(script);
            }

            camera.verifyNoInteractions();
            microbot.verify(() -> Microbot.log(anyString()), never());
        }
    }

    @Test
    void stopsWithReasonWhenStandStepStaysUnreachable() throws Exception {
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, WALL_STAND, WALL_SEARCH, AFTER_WALL};
        RoguesDenScript script = new RoguesDenScript();
        int ticks = (RoguesDenScript.STUCK_WALK_ATTEMPTS + 1) * (RoguesDenScript.STUCK_WALK_REPORTS + 1);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Rs2Camera> camera = mockStatic(Rs2Camera.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(2988, 5087, 1));
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            walker.when(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile())).thenReturn(true);

            for (int i = 0; i < ticks - 1; i++) {
                clickObstacle(script);
            }
            microbot.verify(() -> Microbot.showMessage(anyString()), never());

            clickObstacle(script);

            microbot.verify(() -> Microbot.log(
                    "Can't reach the maze tile marked '1: Stand' on the overlay (2992, 5088)."
                            + " Turning the camera and trying again."));
            microbot.verify(() -> Microbot.log(
                    "Still can't reach the maze tile marked '1: Stand' (2992, 5088)."
                            + " Click that tile yourself within a few seconds, or the script will stop."));
            microbot.verify(() -> Microbot.showMessage(
                    "Rogues' Den stopped: your character couldn't reach the maze tile marked '1: Stand'"
                            + " on the overlay (2992, 5088). Walk onto that marked tile yourself,"
                            + " opening any grill or door in the way, then start the script again."));
            walker.verify(() -> Rs2Walker.walkFastCanvas(WALL_STAND.getTile()), times(ticks - 1));
            camera.verify(() -> Rs2Camera.angleToTile(WALL_STAND.getTile()), times(RoguesDenScript.STUCK_WALK_REPORTS));
        }
    }

    @Test
    void closestObstacleTieOnDifferentTilesGoesForward() {
        Obstacles.Obstacle[] folded = {
                new Obstacles.Obstacle(2992, 5067, "Stand"),
                new Obstacles.Obstacle(2992, 5075, "Run"),
                new Obstacles.Obstacle(3009, 5063, "Take")
        };
        assertEquals(1, RoguesDenScript.closestObstacleIndex(folded, 0, new WorldPoint(3000, 5071, 1)));
    }

    @Test
    void closestObstacleSkipsPassedGrillOnDistanceTie() {
        assertEquals(2, RoguesDenScript.closestObstacleIndex(GRILL_MAZE, 0, new WorldPoint(3038, 5070, 1)));
    }

    @Test
    void closestObstacleKeepsStandStepBeforeWallSearchOnSameTile() {
        Obstacles.Obstacle[] obstacles = {ENTRANCE, WALL_STAND, WALL_SEARCH, AFTER_WALL};

        assertEquals(1, RoguesDenScript.closestObstacleIndex(obstacles, 0, WALL_STAND.getTile()));
    }

    @Test
    void closestObstacleKeepsFirstWhenPlayerIsOnAnotherPlane() {
        assertEquals(0, RoguesDenScript.closestObstacleIndex(new Obstacles.Obstacle[]{ENTRANCE, NEXT}, 0, OUTSIDE_ENTRANCE));
    }

    @Test
    void staysOnStepAfterDoorMazeInsteadOfJumpingToFoldedLeg() throws Exception {
        loadRoute(66);
        int runStep = stepAt(3037, 5052);
        RoguesDenScript script = new RoguesDenScript();
        script.currentObstacleIndex = runStep;

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3038, 5068, 1));
            player.when(Rs2Player::getRunEnergy).thenReturn(100);
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            walker.when(() -> Rs2Walker.walkFastCanvas(new WorldPoint(3037, 5052, 1))).thenReturn(true);

            assertFalse(clickObstacle(script));

            assertEquals(runStep, script.currentObstacleIndex);
            walker.verify(() -> Rs2Walker.walkFastCanvas(new WorldPoint(3037, 5052, 1)));
        }
    }

    @Test
    void keepsNextStepWhilePlayerHasNotLeftPreviousTile() throws Exception {
        for (int thieving : new int[]{66, 80}) {
            loadRoute(thieving);
            for (int i = 1; i < Obstacles.OBSTACLES.length - 1; i++) {
                assertEquals(i, RoguesDenScript.targetObstacleIndex(
                        Obstacles.OBSTACLES, i, Obstacles.OBSTACLES[i - 1].getTile()));
            }
        }
    }

    @Test
    void advancesOneStepOncePlayerPassedCurrentStep() throws Exception {
        loadRoute(66);
        int take = stepAt(3009, 5063);

        assertEquals(take + 1, RoguesDenScript.targetObstacleIndex(Obstacles.OBSTACLES, take, new WorldPoint(3020, 5058, 1)));
        assertEquals(2, RoguesDenScript.targetObstacleIndex(GRILL_MAZE, 1, new WorldPoint(3038, 5070, 1)));
    }

    @Test
    void midMazeStartFindsNearestStepOnWholeRoute() throws Exception {
        loadRoute(66);

        assertEquals(stepAt(3037, 5052), RoguesDenScript.targetObstacleIndex(Obstacles.OBSTACLES, 0, new WorldPoint(3036, 5057, 1)));
        assertEquals(stepAt(2992, 5045), RoguesDenScript.targetObstacleIndex(Obstacles.OBSTACLES, 0, new WorldPoint(2993, 5044, 1)));
    }

    @Test
    void walksToStandStepInsteadOfReopeningPassedGrill() throws Exception {
        Obstacles.OBSTACLES = GRILL_MAZE;
        RoguesDenScript script = new RoguesDenScript();
        script.currentObstacleIndex = 1;

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3038, 5070, 1));
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            walker.when(() -> Rs2Walker.walkFastCanvas(GRILL_MAZE[2].getTile())).thenReturn(true);

            assertFalse(clickObstacle(script));

            walker.verify(() -> Rs2Walker.walkFastCanvas(GRILL_MAZE[2].getTile()));
            microbot.verify(Microbot::getRs2TileObjectCache, never());
        }
    }

    @Test
    void opensGrillAtObstacleTileNotNearestGrill() throws Exception {
        Obstacles.OBSTACLES = GRILL_MAZE;
        RoguesDenScript script = new RoguesDenScript();
        script.currentObstacleIndex = 1;
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(GRILL_MAZE[2].getTile());
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            Rs2TileObjectModel routeGrill = grillAt(new WorldPoint(3038, 5068, 1));
            Rs2TileObjectModel sideGrill = grillAt(new WorldPoint(3037, 5068, 1));
            when(routeGrill.click()).thenReturn(true);
            when(query.toList()).thenReturn(Arrays.asList(sideGrill, routeGrill));

            assertFalse(clickObstacle(script));

            microbot.verify(() -> Microbot.log(anyString()), never());
            verify(query).withId(7255);
            verify(query).within(GRILL_MAZE[3].getTile(), RoguesDenScript.GRILL_SEARCH_RANGE);
            verify(routeGrill).click();
            verify(sideGrill, never()).click();
            verify(query, never()).interact(7255);
            walker.verifyNoInteractions();
        }
    }

    @Test
    void opensGrillBesideObstacleTileWhenNoneIsOnIt() throws Exception {
        Obstacles.Obstacle runStep = new Obstacles.Obstacle(3029, 5003, "Run");
        Obstacles.Obstacle grillStep = new Obstacles.Obstacle(3023, 5001, "Open", 7255, 0);
        Obstacles.OBSTACLES = new Obstacles.Obstacle[]{ENTRANCE, runStep, grillStep, new Obstacles.Obstacle(3011, 5005, "Run")};
        RoguesDenScript script = new RoguesDenScript();
        script.currentObstacleIndex = 1;
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(runStep.getTile());
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);
            Rs2TileObjectModel grill = grillAt(new WorldPoint(3024, 5001, 1));
            when(grill.click()).thenReturn(true);
            when(query.toList()).thenReturn(Collections.singletonList(grill));

            assertFalse(clickObstacle(script));

            verify(query).within(grillStep.getTile(), RoguesDenScript.GRILL_SEARCH_RANGE);
            verify(grill).click();
            microbot.verify(() -> Microbot.log(anyString()), never());
            walker.verifyNoInteractions();
        }
    }

    @Test
    void routeGrillPrefersObstacleTileThenPlayerSide() {
        WorldPoint obstacleTile = new WorldPoint(3039, 5070, 1);
        Rs2TileObjectModel onTile = grillAt(obstacleTile);
        Rs2TileObjectModel playerSide = grillAt(new WorldPoint(3040, 5070, 1));
        Rs2TileObjectModel farSide = grillAt(new WorldPoint(3038, 5070, 1));
        WorldPoint player = new WorldPoint(3040, 5070, 1);

        assertSame(onTile, RoguesDenScript.routeGrill(Arrays.asList(farSide, playerSide, onTile), obstacleTile, player));
        assertSame(playerSide, RoguesDenScript.routeGrill(Arrays.asList(farSide, playerSide), obstacleTile, player));
        assertNull(RoguesDenScript.routeGrill(Collections.emptyList(), obstacleTile, player));
    }

    @Test
    void logsOnceWhenGrillAtObstacleTileIsNotFound() throws Exception {
        Obstacles.OBSTACLES = GRILL_MAZE;
        RoguesDenScript script = new RoguesDenScript();
        script.currentObstacleIndex = 1;
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Random> random = mockStatic(Rs2Random.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(GRILL_MAZE[2].getTile());
            random.when(() -> Rs2Random.between(1, 10)).thenReturn(1);

            for (int i = 0; i < 3; i++) {
                clickObstacle(script);
            }

            microbot.verify(() -> Microbot.log(anyString()), times(1));
            microbot.verify(() -> Microbot.log(
                    "Can't find the grill at 3038, 5068 (overlay step '3: Open')."
                            + " If the script doesn't continue, open it yourself and stop on the next marked tile."
                            + " If you walked further than that, stand on a marked tile and turn the plugin off and on"
                            + " so it continues from there."));
            verify(query, times(3)).toList();
            walker.verifyNoInteractions();
        }
    }

    private static void loadRoute(int thievingLevel) throws Exception {
        Client client = mock(Client.class);
        when(client.getRealSkillLevel(Skill.THIEVING)).thenReturn(thievingLevel);
        Method method = RoguesDenScript.class.getDeclaredMethod("initObstacles");
        method.setAccessible(true);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            method.invoke(new RoguesDenScript());
        }
    }

    private static int stepAt(int x, int y) {
        for (int i = 0; i < Obstacles.OBSTACLES.length; i++) {
            if (Obstacles.OBSTACLES[i].getTile().equals(new WorldPoint(x, y, 1))) return i;
        }
        throw new AssertionError("No step at " + x + ", " + y);
    }

    private static Rs2TileObjectModel grillAt(WorldPoint location) {
        Rs2TileObjectModel grill = mock(Rs2TileObjectModel.class);
        when(grill.getWorldLocation()).thenReturn(location);
        return grill;
    }

    private static boolean clickObstacle(RoguesDenScript script) throws Exception {
        return invoke(script, "clickObstacle");
    }

    private static boolean invoke(RoguesDenScript script, String name) throws Exception {
        Method method = RoguesDenScript.class.getDeclaredMethod(name);
        method.setAccessible(true);
        return (boolean) method.invoke(script);
    }
}
