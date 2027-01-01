package net.runelite.client.plugins.microbot.moonsofperil.handlers;

import net.runelite.api.Client;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilConfig;
import net.runelite.client.plugins.microbot.moonsofperil.enums.Locations;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.coords.Rs2LocalPoint;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EclipseMoonHandlerTest {
    private static final int BOSS_ID = NpcID.PMOON_BOSS_ECLIPSE_MOON_VIS;
    private static final int ACTIVE_POLLS = 5;

    private static Rs2NpcCache npcCacheWithClonePhasePolls(int activePolls) {
        Rs2NpcModel sigil = mock(Rs2NpcModel.class);
        Rs2NpcModel boss = mock(Rs2NpcModel.class);
        when(boss.getLocalLocation()).thenReturn(new LocalPoint(64, 64, -1));
        AtomicInteger lastId = new AtomicInteger();
        AtomicInteger sigilLookups = new AtomicInteger();
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.withId(anyInt())).thenAnswer(invocation -> {
            lastId.set(invocation.getArgument(0));
            return queryable;
        });
        when(queryable.where(any())).thenReturn(queryable);
        when(queryable.toList()).thenReturn(Collections.emptyList());
        when(queryable.nearest()).thenAnswer(invocation -> {
            if (lastId.get() == BOSS_ID) {
                return boss;
            }
            return sigilLookups.incrementAndGet() <= activePolls ? null : sigil;
        });
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        return cache;
    }

    @Test
    void clonePhaseEquipsOnEntryAndNotOnEveryPoll() {
        MoonsOfPerilConfig config = mock(MoonsOfPerilConfig.class);
        Rs2InventorySetup normal = mock(Rs2InventorySetup.class);
        Rs2InventorySetup clones = mock(Rs2InventorySetup.class);
        when(clones.doesEquipmentMatch()).thenReturn(false);
        Rs2NpcCache cache = npcCacheWithClonePhasePolls(ACTIVE_POLLS);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2LocalPoint> localPoint = mockStatic(Rs2LocalPoint.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            player.when(Rs2Player::getWorldLocation).thenReturn(Locations.ECLIPSE_ARENA_CENTER.getWorldPoint());
            player.when(Rs2Player::getAnimation).thenReturn(-1);

            EclipseMoonHandler handler = new EclipseMoonHandler(config, normal, clones);

            assertTrue(handler.isSpecialAttack2Sequence());
            handler.specialAttack2Sequence();

            verify(clones, times(1)).wearEquipment();
            prayer.verify(() -> Rs2Prayer.toggle(any(Rs2PrayerEnum.class), anyBoolean()), times(1));
            global.verify(() -> Global.sleepUntilNextTick(anyLong()), times(2));
            global.verify(() -> Global.sleep(anyInt()), never());
            walker.verify(() -> Rs2Walker.walkCanvas(any()), never());
            verifyNoInteractions(normal);
        }
    }

    @Test
    void clonePhaseChecksTreatMissingPlayerLocationAsOffCenter() {
        MoonsOfPerilConfig config = mock(MoonsOfPerilConfig.class);
        Rs2InventorySetup normal = mock(Rs2InventorySetup.class);
        Rs2InventorySetup clones = mock(Rs2InventorySetup.class);
        Rs2NpcCache cache = npcCacheWithClonePhasePolls(ACTIVE_POLLS);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2LocalPoint> localPoint = mockStatic(Rs2LocalPoint.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            player.when(Rs2Player::getAnimation).thenReturn(-1);

            EclipseMoonHandler handler = new EclipseMoonHandler(config, normal, clones);

            assertFalse(handler.isClonePhaseActive());
            assertFalse(handler.isSpecialAttack2Sequence());
            verifyNoInteractions(clones);
        }
    }

    @Test
    void shieldLapWaitsTreatMissingPlayerLocationAsNotArrived() {
        MoonsOfPerilConfig config = mock(MoonsOfPerilConfig.class);
        when(config.healthPercentage()).thenReturn(60);
        when(config.prayerPercentage()).thenReturn(50);
        Rs2NpcModel shield = mock(Rs2NpcModel.class);
        when(shield.getWorldLocation()).thenReturn(Locations.ECLIPSE_SHIELD_SPAWN_TILE.getWorldPoint());
        AtomicInteger lastId = new AtomicInteger();
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.withId(anyInt())).thenAnswer(invocation -> {
            lastId.set(invocation.getArgument(0));
            return queryable;
        });
        when(queryable.nearest()).thenAnswer(invocation -> lastId.get() == NpcID.PMOON_BOSS_ECLIPSE_MOON_SHIELD ? shield : null);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        AtomicReference<WorldPoint> location = new AtomicReference<>();
        List<WorldPoint> lap = List.of(
                new WorldPoint(1483, 9627, 0),
                new WorldPoint(1483, 9637, 0),
                new WorldPoint(1493, 9637, 0),
                new WorldPoint(1493, 9627, 0));
        AtomicInteger lapIndex = new AtomicInteger();
        List<Boolean> knockbackResults = new ArrayList<>();
        List<Boolean> lapResults = new ArrayList<>();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            player.when(Rs2Player::getWorldLocation).thenAnswer(invocation -> location.get());
            player.when(Rs2Player::getAnimation).thenReturn(-1);
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenAnswer(invocation -> {
                if ((int) invocation.getArgument(1) != 5_000) {
                    return true;
                }
                BooleanSupplier condition = invocation.getArgument(0);
                location.set(null);
                knockbackResults.add(condition.getAsBoolean());
                location.set(new WorldPoint(1491, 9627, 0));
                knockbackResults.add(condition.getAsBoolean());
                return true;
            });
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), any(Runnable.class), anyLong(), anyInt())).thenAnswer(invocation -> {
                BooleanSupplier condition = invocation.getArgument(0);
                location.set(null);
                lapResults.add(condition.getAsBoolean());
                location.set(lap.get(lapIndex.getAndIncrement()));
                lapResults.add(condition.getAsBoolean());
                return true;
            });

            new EclipseMoonHandler(config, mock(Rs2InventorySetup.class), mock(Rs2InventorySetup.class)).specialAttack1Sequence();

            assertEquals(List.of(false, true), knockbackResults);
            assertEquals(List.of(false, true, false, true, false, true, false, true), lapResults);
            for (WorldPoint tile : lap) {
                walker.verify(() -> Rs2Walker.walkFastCanvas(tile, false));
            }
            walker.verify(() -> Rs2Walker.walkFastCanvas(Locations.ECLIPSE_ATTACK_6.getWorldPoint(), true));
        }
    }

    private static List<Boolean> autoRunDuringShieldLap(boolean shieldStaysUp, RuntimeException walkFailure) {
        MoonsOfPerilConfig config = mock(MoonsOfPerilConfig.class);
        Rs2NpcModel shield = mock(Rs2NpcModel.class);
        when(shield.getWorldLocation()).thenReturn(Locations.ECLIPSE_SHIELD_SPAWN_TILE.getWorldPoint());
        AtomicInteger lastId = new AtomicInteger();
        AtomicInteger shieldLookups = new AtomicInteger();
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.withId(anyInt())).thenAnswer(invocation -> {
            lastId.set(invocation.getArgument(0));
            return queryable;
        });
        when(queryable.nearest()).thenAnswer(invocation -> {
            if (lastId.get() != NpcID.PMOON_BOSS_ECLIPSE_MOON_SHIELD) {
                return null;
            }
            return shieldStaysUp || shieldLookups.incrementAndGet() == 1 ? shield : null;
        });
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        List<Boolean> autoRun = new ArrayList<>();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            player.when(() -> Rs2Player.toggleRunEnergy(false)).thenAnswer(invocation -> {
                autoRun.add(Microbot.enableAutoRunOn);
                return true;
            });
            walker.when(() -> Rs2Walker.walkFastCanvas(any(WorldPoint.class), anyBoolean())).thenAnswer(invocation -> {
                autoRun.add(Microbot.enableAutoRunOn);
                if (walkFailure != null) {
                    throw walkFailure;
                }
                return true;
            });

            new EclipseMoonHandler(config, mock(Rs2InventorySetup.class), mock(Rs2InventorySetup.class)).specialAttack1Sequence();
        } catch (RuntimeException e) {
            assertSame(walkFailure, e);
        }
        return autoRun;
    }

    @Test
    void shieldLapKeepsAutoRunOffAndRestoresItOnEveryExit() {
        boolean original = Microbot.enableAutoRunOn;
        try {
            Microbot.enableAutoRunOn = true;
            assertEquals(List.of(false, false, false, false, false, true), autoRunDuringShieldLap(true, null));
            assertTrue(Microbot.enableAutoRunOn);

            assertEquals(List.of(false, false), autoRunDuringShieldLap(false, null));
            assertTrue(Microbot.enableAutoRunOn);

            assertEquals(List.of(false, false), autoRunDuringShieldLap(true, new IllegalStateException("walk failed")));
            assertTrue(Microbot.enableAutoRunOn);

            Microbot.enableAutoRunOn = false;
            autoRunDuringShieldLap(true, null);
            assertFalse(Microbot.enableAutoRunOn);
        } finally {
            Microbot.enableAutoRunOn = original;
        }
    }
}
