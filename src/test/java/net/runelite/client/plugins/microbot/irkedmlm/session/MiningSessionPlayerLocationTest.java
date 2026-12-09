package net.runelite.client.plugins.microbot.irkedmlm.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicLong;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.irkedmlm.SackState;
import net.runelite.client.plugins.microbot.irkedmlm.enums.MLMMiningSpot;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class MiningSessionPlayerLocationTest {

    @Test
    void aMissingPlayerLocationHoldsTheTickInsteadOfFailingTheSession() throws Exception {
        MiningSession session = new MiningSession(null, null);
        session.begin();
        setField(session, "subState", MiningSession.MiningSubState.MINING);
        setField(session, "targetVein", new WorldPoint(3731, 5659, 0));
        session.nextActionMs = 0L;

        long before = System.currentTimeMillis();
        try (MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            session.tick(MLMMiningSpot.WEST_LOWER, new SackState(), new AtomicLong());
        }

        assertTrue(session.isActive());
        assertEquals(MiningSession.MiningSubState.MINING, session.getSubState());
        assertTrue(session.nextActionMs > before);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = MiningSession.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
