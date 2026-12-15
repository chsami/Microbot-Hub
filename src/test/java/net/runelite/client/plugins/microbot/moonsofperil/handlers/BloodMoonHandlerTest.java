package net.runelite.client.plugins.microbot.moonsofperil.handlers;

import net.runelite.api.NPC;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilConfig;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilPlugin;
import net.runelite.client.plugins.microbot.moonsofperil.enums.Locations;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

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

class BloodMoonHandlerTest {
    private static final WorldPoint ATTACK = Locations.BLOOD_JAGUAR_ATK_2.getWorldPoint();
    private static final WorldPoint EVADE = Locations.BLOOD_JAGUAR_EVD_2.getWorldPoint();
    private static final WorldPoint SPAWN = Locations.BLOOD_JAGUAR_SW_2.getWorldPoint();
    private static final int ATTACK_TICK = 5;
    private static final int LOOP_POLLS = 2;

    @AfterEach
    void resetTick() {
        MoonsOfPerilPlugin.bloodPoolTick = 0;
    }

    private static Rs2NpcModel jaguarAt(WorldPoint location) {
        Rs2NpcModel jaguar = mock(Rs2NpcModel.class);
        NPC npc = mock(NPC.class);
        when(npc.getAnimation()).thenReturn(-1);
        when(jaguar.getNpc()).thenReturn(npc);
        when(jaguar.getWorldLocation()).thenReturn(location);
        return jaguar;
    }

    private static Rs2NpcCache cacheWith(Rs2NpcModel jaguar) {
        Rs2NpcModel sigil = mock(Rs2NpcModel.class);
        when(sigil.getWorldLocation()).thenReturn(ATTACK);
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.withId(anyInt())).thenReturn(queryable);
        when(queryable.where(any())).thenReturn(queryable);
        when(queryable.toList()).thenReturn(List.of(sigil));
        when(queryable.nearest()).thenReturn(jaguar);
        when(queryable.nearest(eq(SPAWN), anyInt())).thenReturn(jaguar);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        return cache;
    }

    @Test
    void jaguarPhaseFallsBackToEvadeTileAndStillAttacksWhenAttackTileIsMissed() {
        Rs2NpcModel jaguar = jaguarAt(new WorldPoint(SPAWN.getX() + 1, SPAWN.getY(), SPAWN.getPlane()));
        Rs2NpcCache cache = cacheWith(jaguar);
        AtomicInteger widgetPolls = new AtomicInteger();
        MoonsOfPerilPlugin.bloodPoolTick = ATTACK_TICK;

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Widget> widget = mockStatic(Rs2Widget.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(SPAWN);
            widget.when(() -> Rs2Widget.isWidgetVisible(anyInt())).thenAnswer(invocation -> widgetPolls.incrementAndGet() <= LOOP_POLLS);
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                    .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());

            new BloodMoonHandler(mock(MoonsOfPerilConfig.class), mock(Rs2InventorySetup.class)).specialAttack1Sequence();

            walker.verify(() -> Rs2Walker.walkFastCanvas(ATTACK, true), times(3));
            walker.verify(() -> Rs2Walker.walkFastCanvas(EVADE, true), times(1));
            global.verify(() -> Global.sleepUntil(any(BooleanSupplier.class), eq(5_000)), never());
            verify(jaguar, times(LOOP_POLLS)).click("Attack");
        }
    }

    @Test
    void jaguarPhaseRetriesAttackTileWithoutEvadeFallbackOnceArrived() {
        Rs2NpcModel jaguar = jaguarAt(SPAWN);
        Rs2NpcCache cache = cacheWith(jaguar);
        AtomicReference<WorldPoint> location = new AtomicReference<>(SPAWN);
        AtomicInteger walks = new AtomicInteger();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Widget> widget = mockStatic(Rs2Widget.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenAnswer(invocation -> location.get());
            widget.when(() -> Rs2Widget.isWidgetVisible(anyInt())).thenReturn(false);
            walker.when(() -> Rs2Walker.walkFastCanvas(ATTACK, true)).thenAnswer(invocation -> {
                if (walks.incrementAndGet() == 2) {
                    location.set(ATTACK);
                }
                return true;
            });
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                    .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());

            new BloodMoonHandler(mock(MoonsOfPerilConfig.class), mock(Rs2InventorySetup.class)).specialAttack1Sequence();

            walker.verify(() -> Rs2Walker.walkFastCanvas(ATTACK, true), times(2));
            walker.verify(() -> Rs2Walker.walkFastCanvas(EVADE, true), never());
            microbot.verify(() -> Microbot.log(anyString()), never());
        }
    }
}
