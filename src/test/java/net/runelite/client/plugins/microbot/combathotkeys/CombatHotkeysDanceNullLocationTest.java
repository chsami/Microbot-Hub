package net.runelite.client.plugins.microbot.combathotkeys;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.SessionFatigue;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class CombatHotkeysDanceNullLocationTest {

    private static final WorldPoint TILE_1 = new WorldPoint(3200, 3200, 0);
    private static final WorldPoint TILE_2 = new WorldPoint(3201, 3200, 0);
    private static final WorldPoint ELSEWHERE = new WorldPoint(3210, 3210, 0);

    private final CombatHotkeysConfig config = mock(CombatHotkeysConfig.class);
    private final AtomicReference<Runnable> loop = new AtomicReference<>();
    private final AtomicReference<BooleanSupplier> condition = new AtomicReference<>();
    private boolean enableAutoRunOn;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Antiban> antiban;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<SessionFatigue> fatigue;
    private MockedStatic<Rs2Walker> walker;
    private MockedStatic<Global> global;

    @BeforeEach
    void setUp() {
        enableAutoRunOn = Microbot.enableAutoRunOn;
        microbot = mockStatic(Microbot.class);
        antiban = mockStatic(Rs2Antiban.class);
        player = mockStatic(Rs2Player.class);
        fatigue = mockStatic(SessionFatigue.class);
        walker = mockStatic(Rs2Walker.class);
        global = mockStatic(Global.class);
        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenAnswer(invocation -> {
            condition.set(invocation.getArgument(0));
            return false;
        });
        when(config.tile1()).thenReturn(TILE_1);
        when(config.tile2()).thenReturn(TILE_2);
    }

    @AfterEach
    void tearDown() {
        global.close();
        walker.close();
        fatigue.close();
        player.close();
        antiban.close();
        microbot.close();
        Microbot.enableAutoRunOn = enableAutoRunOn;
    }

    @Test
    void waitConditionIsFalseInsteadOfThrowingWhenTheLocationTurnsNullMidWalk() throws Exception {
        player.when(Rs2Player::getWorldLocation).thenReturn(ELSEWHERE);
        startLoop().run();

        walker.verify(() -> Rs2Walker.walkFastCanvas(TILE_1));
        assertNotNull(condition.get());
        player.when(Rs2Player::getWorldLocation).thenReturn(null);
        assertFalse(condition.get().getAsBoolean());
        player.when(Rs2Player::getWorldLocation).thenReturn(TILE_1);
        assertTrue(condition.get().getAsBoolean());
    }

    @Test
    void walksToTheOtherTileAndWaitsNullSafely() throws Exception {
        player.when(Rs2Player::getWorldLocation).thenReturn(TILE_1);
        startLoop().run();

        walker.verify(() -> Rs2Walker.walkFastCanvas(TILE_2));
        player.when(Rs2Player::getWorldLocation).thenReturn(null);
        assertFalse(condition.get().getAsBoolean());
        player.when(Rs2Player::getWorldLocation).thenReturn(TILE_2);
        assertTrue(condition.get().getAsBoolean());
    }

    private Runnable startLoop() throws Exception {
        CombatHotkeysScript script = new CombatHotkeysScript();
        script.dance = true;
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        doAnswer(invocation -> {
            loop.set(invocation.getArgument(0));
            return mock(ScheduledFuture.class);
        }).when(executor).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        ((ScheduledExecutorService) read(script, "scheduledExecutorService")).shutdownNow();
        write(script, "scheduledExecutorService", executor);
        script.run(config);
        return loop.get();
    }

    private static Object read(Object owner, String name) throws Exception {
        Field field = Script.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void write(Object owner, String name, Object value) throws Exception {
        Field field = Script.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
