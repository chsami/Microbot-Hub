package net.runelite.client.plugins.microbot.irkedmlm.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.irkedmlm.IrkedMLMConfig;
import net.runelite.client.plugins.microbot.irkedmlm.SackState;
import net.runelite.client.plugins.microbot.util.depositbox.Rs2DepositBox;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class SackSessionPlayerLocationTest {

    @AfterEach
    void clearFloorCache() throws Exception {
        setStatic("lastFloorResult", Session.Floor.UNKNOWN);
        setStatic("lastUpperFloorCheckMs", 0L);
    }

    @Test
    void aMissingPlayerLocationWhileTheDepositBoxIsNotLoadedHoldsTheTick() throws Exception {
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
        when(query.where(any())).thenReturn(query);
        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        when(cache.query()).thenReturn(query);

        SackSession session = new SackSession(cache, mock(IrkedMLMConfig.class));
        session.begin(null);
        Field subState = SackSession.class.getDeclaredField("sackSubState");
        subState.setAccessible(true);
        subState.set(session, SackSession.SackSubState.DEPOSIT);
        session.nextActionMs = 0L;

        SackState sack = new SackState();
        sack.observe(40, 0, System.currentTimeMillis());

        long before = System.currentTimeMillis();
        setStatic("lastFloorResult", Session.Floor.LOWER);
        setStatic("lastUpperFloorCheckMs", before);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2DepositBox> depositBox = mockStatic(Rs2DepositBox.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::isLoggedIn).thenReturn(true);
            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            session.tick(sack);
        }

        assertTrue(session.isActive());
        assertEquals(SackSession.SackSubState.DEPOSIT, subState.get(session));
        assertTrue(session.nextActionMs > before);
    }

    private static void setStatic(String name, Object value) throws Exception {
        Field field = Session.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }
}
