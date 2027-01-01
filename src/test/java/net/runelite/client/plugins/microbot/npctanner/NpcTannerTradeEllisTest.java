package net.runelite.client.plugins.microbot.npctanner;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NpcTannerTradeEllisTest {

    private static final WorldPoint TANNER = new WorldPoint(3273, 3192, 0);
    private static final WorldPoint BANK = new WorldPoint(3269, 3166, 0);
    private static final WorldPoint APPROACH = new WorldPoint(3275, 3177, 0);
    private static final WorldPoint INSIDE = new WorldPoint(3275, 3191, 0);

    private boolean tanningOpen;

    @Test
    void tradesEllisAsSoonAsHeIsInRange() {
        runFrom(APPROACH, true, true, (walker, ellis) -> {
            verify(ellis, times(1)).click("Trade");
            walker.verify(() -> Rs2Walker.walkTo(any(WorldPoint.class), anyInt()), never());
        });
    }

    @Test
    void keepsWalkingWhileEllisIsOutOfRange() {
        runFrom(BANK, true, true, (walker, ellis) -> {
            walker.verify(() -> Rs2Walker.walkUntil(eq(TANNER), eq(5), any(BooleanSupplier.class)), times(1));
            verify(ellis, never()).click(anyString());
        });
    }

    @Test
    void keepsWalkingWhileEllisIsNotLoaded() {
        runFrom(APPROACH, false, true, (walker, ellis) -> {
            walker.verify(() -> Rs2Walker.walkUntil(eq(TANNER), eq(5), any(BooleanSupplier.class)), times(1));
            verify(ellis, never()).click(anyString());
        });
    }

    @Test
    void walksAllTheWayWhenTheDistantTradeFails() {
        runFrom(APPROACH, true, false, (walker, ellis) -> {
            verify(ellis, times(1)).click("Trade");
            walker.verify(() -> Rs2Walker.walkTo(TANNER, 5), times(1));
        });
    }

    @Test
    void tradesWithoutWalkingWhenAlreadyInside() {
        runFrom(INSIDE, true, true, (walker, ellis) -> {
            verify(ellis, times(1)).click("Trade");
            walker.verifyNoInteractions();
        });
    }

    private void runFrom(WorldPoint location, boolean ellisLoaded, boolean tradeWorks, Check check) {
        Rs2NpcModel ellis = mock(Rs2NpcModel.class);
        when(ellis.isWithinDistance(any(WorldPoint.class), anyInt())).thenAnswer(invocation ->
                TANNER.distanceTo((WorldPoint) invocation.getArgument(0)) <= (int) invocation.getArgument(1));
        when(ellis.click("Trade")).thenAnswer(invocation -> {
            tanningOpen = tradeWorks;
            return true;
        });
        Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
        when(query.withName("Ellis")).thenReturn(query);
        when(query.nearestOnClientThread()).thenReturn(ellisLoaded ? ellis : null);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(query);
        Widget tanning = mock(Widget.class);

        try (MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Widget> widget = mockStatic(Rs2Widget.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(location);
            widget.when(() -> Rs2Widget.getWidget(anyInt())).thenAnswer(invocation -> tanningOpen ? tanning : null);
            global.when(() -> Global.sleepUntilTrue(any(BooleanSupplier.class), any(BooleanSupplier.class), anyInt(), anyInt()))
                    .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());
            walker.when(() -> Rs2Walker.walkUntil(any(WorldPoint.class), anyInt(), any(BooleanSupplier.class)))
                    .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(2)).getAsBoolean());

            new npcTannerScript().WalkToandTan(mock(npcTannerConfig.class));

            check.verify(walker, ellis);
            assertEquals(ellisLoaded && tradeWorks && !location.equals(BANK), tanningOpen);
        }
    }

    private interface Check {
        void verify(MockedStatic<Rs2Walker> walker, Rs2NpcModel ellis);
    }
}
