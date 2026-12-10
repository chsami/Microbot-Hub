package net.runelite.client.plugins.microbot.thievingstalls.model;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class FortisGemStallThievingSpotTest {

    private static final WorldPoint SAFESPOT = new WorldPoint(1671, 3101, 0);
    private static final WorldPoint WALKER_ARRIVAL = new WorldPoint(1670, 3102, 0);
    private static final WorldPoint BANK = new WorldPoint(1647, 3118, 0);

    @Test
    void nearbyTilesNeedExactStep() {
        assertTrue(FortisGemStallThievingSpot.isNearSafespot(WALKER_ARRIVAL));
        assertTrue(FortisGemStallThievingSpot.isNearSafespot(new WorldPoint(1670, 3104, 0)));
    }

    @Test
    void safespotFarTilesAndOtherPlanesDoNot() {
        assertFalse(FortisGemStallThievingSpot.isNearSafespot(SAFESPOT));
        assertFalse(FortisGemStallThievingSpot.isNearSafespot(BANK));
        assertFalse(FortisGemStallThievingSpot.isNearSafespot(new WorldPoint(1670, 3102, 1)));
        assertFalse(FortisGemStallThievingSpot.isNearSafespot(null));
    }

    @Test
    void walkerArrivalOffTheSafespotClicksTheExactTile() {
        try (MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(BANK, BANK, WALKER_ARRIVAL);
            walker.when(() -> Rs2Walker.walkTo(SAFESPOT, 0)).thenReturn(true);
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenReturn(false);

            new FortisGemStallThievingSpot().thieve();

            walker.verify(() -> Rs2Walker.walkTo(SAFESPOT, 0));
            walker.verify(() -> Rs2Walker.walkTo(SAFESPOT), never());
            walker.verify(() -> Rs2Walker.walkFastCanvas(SAFESPOT));
        }
    }

    @Test
    void standingNextToTheSafespotSkipsTheWalker() {
        try (MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            player.when(Rs2Player::getWorldLocation).thenReturn(WALKER_ARRIVAL);
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenReturn(false);

            new FortisGemStallThievingSpot().thieve();

            walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt()), never());
            walker.verify(() -> Rs2Walker.walkFastCanvas(SAFESPOT));
        }
    }
}
