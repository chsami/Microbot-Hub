package net.runelite.client.plugins.microbot.frostyrc;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.frostyrc.enums.State;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class RcScriptPohFairyRingTest {

    private final RcPlugin plugin = mock(RcPlugin.class);
    private final Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
    private final Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
    private State previousState;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Global> global;
    private MockedStatic<Rs2Player> player;

    @BeforeEach
    void setUp() {
        previousState = RcScript.state;
        microbot = mockStatic(Microbot.class);
        global = mockStatic(Global.class);
        player = mockStatic(Rs2Player.class);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
        when(cache.query()).thenReturn(query);
        when(query.withId(anyInt())).thenReturn(query);
        when(query.where(any())).thenReturn(query);
        when(query.within(anyInt())).thenReturn(query);
        when(query.nearest()).thenReturn(null);
    }

    @AfterEach
    void tearDown() {
        player.close();
        global.close();
        microbot.close();
        RcScript.state = previousState;
    }

    @Test
    void nullPlayerLocationWhileRegionLoadsSkipsTick() throws Exception {
        player.when(Rs2Player::getWorldLocation).thenReturn(null);
        RcScript.state = State.GOING_HOME;

        assertDoesNotThrow(this::handlePohFairyRing);

        assertEquals(State.BANKING, RcScript.state);
    }

    @Test
    void arrivingAtCaveFairyRingStartsWalking() throws Exception {
        player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3447, 9824, 0));
        RcScript.state = State.GOING_HOME;

        handlePohFairyRing();

        assertEquals(State.WALKING_TO, RcScript.state);
    }

    private void handlePohFairyRing() throws Exception {
        RcScript script = new RcScript(plugin);
        try {
            Method method = RcScript.class.getDeclaredMethod("handlePohFairyRing");
            method.setAccessible(true);
            method.invoke(script);
        } finally {
            script.shutdown();
        }
    }
}
