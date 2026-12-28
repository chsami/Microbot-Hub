package net.runelite.client.plugins.microbot.moonsofperil.handlers;

import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilConfig;
import net.runelite.client.plugins.microbot.moonsofperil.MoonsOfPerilPlugin;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BossHandlerTest {
    private static final int SIGIL_ID = 1;
    private static final int BOSS_ID = 2;
    private static final WorldPoint SIGIL_TILE = new WorldPoint(1500, 9600, 0);
    private static final WorldPoint NEXT_TO_SIGIL_TILE = new WorldPoint(1501, 9600, 0);
    private static final WorldPoint MOVED_SIGIL_TILE = new WorldPoint(1505, 9600, 0);

    private static MoonsOfPerilConfig config() {
        return config(10);
    }

    private static MoonsOfPerilConfig config(int cookedBreamMinimum) {
        MoonsOfPerilConfig config = mock(MoonsOfPerilConfig.class);
        when(config.healthPercentage()).thenReturn(60);
        when(config.cookedBreamMinimum()).thenReturn(cookedBreamMinimum);
        when(config.prayerPercentage()).thenReturn(50);
        when(config.debugLogging()).thenReturn(false);
        return config;
    }

    private static Rs2NpcCache npcCacheWithSigilLookups(int lookups) {
        Rs2NpcModel sigil = mock(Rs2NpcModel.class);
        when(sigil.getWorldLocation()).thenReturn(SIGIL_TILE);
        Rs2NpcModel boss = mock(Rs2NpcModel.class);
        AtomicInteger lastId = new AtomicInteger();
        AtomicInteger sigilLookups = new AtomicInteger();
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.withId(anyInt())).thenAnswer(invocation -> {
            lastId.set(invocation.getArgument(0));
            return queryable;
        });
        when(queryable.nearest()).thenAnswer(invocation -> {
            if (lastId.get() == BOSS_ID) {
                return boss;
            }
            return sigilLookups.incrementAndGet() <= lookups ? sigil : null;
        });
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        return cache;
    }

    @Test
    void normalAttackSequenceTopsUpHealthAndPrayerWhileFighting() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(true);
        Rs2NpcCache cache = npcCacheWithSigilLookups(4);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            combat.when(Rs2Combat::inCombat).thenReturn(true);
            player.when(Rs2Player::getWorldLocation).thenReturn(SIGIL_TILE);
            player.when(() -> Rs2Player.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
            player.when(Rs2Player::hasMoonlightActive).thenReturn(true);
            player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);

            new BossHandler(config()).normalAttackSequence(SIGIL_ID, BOSS_ID, new WorldPoint[]{SIGIL_TILE}, setup);

            player.verify(() -> Rs2Player.eatAt(60));
            player.verify(() -> Rs2Player.drinkPrayerPotionAt(35));
            player.verify(Rs2Player::drinkPrayerPotion, never());
        }
    }

    @Test
    void normalAttackSequenceAttacksWithoutWalkingWhenOnTheAttackTile() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(true);
        Rs2NpcCache cache = npcCacheWithSigilLookups(4);
        Rs2NpcQueryable queryable = cache.query();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            combat.when(Rs2Combat::inCombat).thenReturn(false);
            player.when(Rs2Player::getWorldLocation).thenReturn(SIGIL_TILE);
            player.when(() -> Rs2Player.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
            player.when(Rs2Player::hasMoonlightActive).thenReturn(true);
            player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);

            new BossHandler(config()).normalAttackSequence(SIGIL_ID, BOSS_ID, new WorldPoint[]{SIGIL_TILE}, setup);

            walker.verify(() -> Rs2Walker.walkFastCanvas(any(WorldPoint.class), anyBoolean()), never());
            verify(queryable).interact("Attack");
        }
    }

    @Test
    void normalAttackSequenceWalksAndHoldsTheAttackWhileOffTheAttackTile() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(true);
        Rs2NpcCache cache = npcCacheWithSigilLookups(9);
        Rs2NpcQueryable queryable = cache.query();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            combat.when(Rs2Combat::inCombat).thenReturn(false);
            player.when(Rs2Player::getWorldLocation).thenReturn(NEXT_TO_SIGIL_TILE);
            player.when(() -> Rs2Player.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
            player.when(Rs2Player::hasMoonlightActive).thenReturn(true);
            player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);
            walker.when(() -> Rs2Walker.walkFastCanvas(SIGIL_TILE, true)).thenReturn(false);

            new BossHandler(config()).normalAttackSequence(SIGIL_ID, BOSS_ID, new WorldPoint[]{SIGIL_TILE}, setup);

            walker.verify(() -> Rs2Walker.walkFastCanvas(SIGIL_TILE, true), times(3));
            verify(queryable, never()).interact("Attack");
            player.verify(() -> Rs2Player.eatAt(60), times(3));
        }
    }

    @Test
    void normalAttackSequenceAttacksInTheSamePassOnceTheWalkLands() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(true);
        Rs2NpcCache cache = npcCacheWithSigilLookups(4);
        Rs2NpcQueryable queryable = cache.query();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            combat.when(Rs2Combat::inCombat).thenReturn(false);
            player.when(Rs2Player::getWorldLocation).thenReturn(NEXT_TO_SIGIL_TILE, SIGIL_TILE);
            player.when(() -> Rs2Player.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
            player.when(Rs2Player::hasMoonlightActive).thenReturn(true);
            player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);
            walker.when(() -> Rs2Walker.walkFastCanvas(SIGIL_TILE, true)).thenReturn(true);

            new BossHandler(config()).normalAttackSequence(SIGIL_ID, BOSS_ID, new WorldPoint[]{SIGIL_TILE}, setup);

            walker.verify(() -> Rs2Walker.walkFastCanvas(SIGIL_TILE, true), times(1));
            verify(queryable).interact("Attack");
        }
    }

    private static Rs2NpcCache npcCacheWithSigilAt(AtomicReference<WorldPoint> sigilTile) {
        Rs2NpcModel sigil = mock(Rs2NpcModel.class);
        when(sigil.getWorldLocation()).thenAnswer(invocation -> sigilTile.get());
        Rs2NpcModel boss = mock(Rs2NpcModel.class);
        AtomicInteger lastId = new AtomicInteger();
        Rs2NpcQueryable queryable = mock(Rs2NpcQueryable.class);
        when(queryable.withId(anyInt())).thenAnswer(invocation -> {
            lastId.set(invocation.getArgument(0));
            return queryable;
        });
        when(queryable.nearest()).thenAnswer(invocation -> {
            if (lastId.get() == BOSS_ID) {
                return boss;
            }
            return sigilTile.get() == null ? null : sigil;
        });
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenReturn(queryable);
        return cache;
    }

    private static void runWithMovingSigil(AtomicReference<WorldPoint> sigilTile, Rs2NpcCache cache, WorldPoint startTile,
                                           Runnable onEat, Runnable onDrink, Runnable onWalkWait, Runnable onPassWait, List<String> events) {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(true);
        Rs2NpcQueryable queryable = cache.query();
        AtomicReference<WorldPoint> playerTile = new AtomicReference<>(startTile);
        when(queryable.interact("Attack")).thenAnswer(invocation -> {
            events.add("attack from " + playerTile.get().getX());
            return true;
        });

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            combat.when(Rs2Combat::inCombat).thenReturn(false);
            player.when(Rs2Player::getWorldLocation).thenAnswer(invocation -> playerTile.get());
            player.when(() -> Rs2Player.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
            player.when(Rs2Player::hasMoonlightActive).thenReturn(true);
            player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);
            player.when(() -> Rs2Player.eatAt(60)).thenAnswer(invocation -> {
                onEat.run();
                return false;
            });
            player.when(() -> Rs2Player.drinkPrayerPotionAt(35)).thenAnswer(invocation -> {
                events.add("drink");
                onDrink.run();
                return false;
            });
            walker.when(() -> Rs2Walker.walkFastCanvas(any(WorldPoint.class), anyBoolean())).thenAnswer(invocation -> {
                WorldPoint target = invocation.getArgument(0);
                events.add("walk to " + target.getX());
                if (onWalkWait == null || events.size() > 1) {
                    playerTile.set(target);
                }
                return true;
            });
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), eq(3_000))).thenAnswer(invocation -> {
                BooleanSupplier condition = invocation.getArgument(0);
                if (!condition.getAsBoolean() && onWalkWait != null) {
                    onWalkWait.run();
                    assertTrue(condition.getAsBoolean());
                }
                return true;
            });
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), eq(300))).thenAnswer(invocation -> {
                BooleanSupplier condition = invocation.getArgument(0);
                if (condition.getAsBoolean()) {
                    return true;
                }
                onPassWait.run();
                assertTrue(condition.getAsBoolean());
                return true;
            });

            new BossHandler(config()).normalAttackSequence(SIGIL_ID, BOSS_ID, new WorldPoint[]{SIGIL_TILE, MOVED_SIGIL_TILE}, setup);
        }
    }

    @Test
    void normalAttackSequenceSkipsDrinkAndAttackWhenTheSigilMovesWhileEating() {
        AtomicReference<WorldPoint> sigilTile = new AtomicReference<>(SIGIL_TILE);
        List<String> events = new ArrayList<>();

        runWithMovingSigil(sigilTile, npcCacheWithSigilAt(sigilTile), SIGIL_TILE,
                () -> sigilTile.set(MOVED_SIGIL_TILE), () -> { }, null, () -> sigilTile.set(null), events);

        assertEquals(List.of("walk to 1505", "drink", "attack from 1505"), events);
    }

    @Test
    void normalAttackSequenceSkipsTheAttackWhenTheSigilMovesWhileDrinking() {
        AtomicReference<WorldPoint> sigilTile = new AtomicReference<>(SIGIL_TILE);
        List<String> events = new ArrayList<>();

        runWithMovingSigil(sigilTile, npcCacheWithSigilAt(sigilTile), SIGIL_TILE,
                () -> { }, () -> sigilTile.set(MOVED_SIGIL_TILE), null, () -> sigilTile.set(null), events);

        assertEquals(List.of("drink", "walk to 1505", "drink", "attack from 1505"), events);
    }

    @Test
    void normalAttackSequenceEndsThePassWaitWhenTheSigilMoves() {
        AtomicReference<WorldPoint> sigilTile = new AtomicReference<>(SIGIL_TILE);
        List<String> events = new ArrayList<>();

        runWithMovingSigil(sigilTile, npcCacheWithSigilAt(sigilTile), SIGIL_TILE,
                () -> { }, () -> { }, null,
                () -> sigilTile.set(SIGIL_TILE.equals(sigilTile.get()) ? MOVED_SIGIL_TILE : null), events);

        assertEquals(List.of("drink", "attack from 1500", "walk to 1505", "drink", "attack from 1505"), events);
    }

    @Test
    void normalAttackSequenceTurnsToTheNewTileWhenTheSigilMovesDuringTheWalk() {
        AtomicReference<WorldPoint> sigilTile = new AtomicReference<>(SIGIL_TILE);
        List<String> events = new ArrayList<>();

        runWithMovingSigil(sigilTile, npcCacheWithSigilAt(sigilTile), NEXT_TO_SIGIL_TILE,
                () -> { }, () -> { }, () -> sigilTile.set(MOVED_SIGIL_TILE), () -> sigilTile.set(null), events);

        assertEquals(List.of("walk to 1500", "walk to 1505", "drink", "attack from 1505"), events);
    }

    @Test
    void equipInventorySetupDropsFishingToolsBeforeWearingIntoAFullInventory() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(false);

        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            inventory.when(Rs2Inventory::isFull).thenReturn(true);
            inventory.when(() -> Rs2Inventory.contains(ItemID.BIG_NET)).thenReturn(true);
            inventory.when(() -> Rs2Inventory.contains(ItemID.KNIFE)).thenReturn(true);
            inventory.when(() -> Rs2Inventory.drop(anyInt())).thenReturn(true);

            new BossHandler(config()).equipInventorySetup(setup);

            inventory.verify(() -> Rs2Inventory.drop(ItemID.BIG_NET));
            inventory.verify(() -> Rs2Inventory.drop(ItemID.KNIFE));
            verify(setup).wearEquipment();
        }
    }

    @Test
    void equipInventorySetupKeepsFishingToolsWhenThereIsRoomForTheSwap() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(false);

        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            inventory.when(Rs2Inventory::isFull).thenReturn(false);

            new BossHandler(config()).equipInventorySetup(setup);

            inventory.verify(() -> Rs2Inventory.drop(anyInt()), never());
            verify(setup).wearEquipment();
        }
    }

    @Test
    void eatIfNeededClicksFoodOncePerFoodDelay() {
        Client client = mock(Client.class);
        when(client.getTickCount()).thenReturn(100, 100, 101, 102, 103);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            player.when(() -> Rs2Player.eatAt(60)).thenReturn(true);
            BossHandler handler = new BossHandler(config());

            handler.eatIfNeeded();
            handler.eatIfNeeded();
            handler.eatIfNeeded();
            handler.eatIfNeeded();
            player.verify(() -> Rs2Player.eatAt(60), times(1));

            handler.eatIfNeeded();
            player.verify(() -> Rs2Player.eatAt(60), times(2));
        }
    }

    @Test
    void isOutOfFoodOnlyWhenHitpointsAreLowAndNoFoodIsLeft() {
        try (MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            BossHandler handler = new BossHandler(config());

            player.when(Rs2Player::getHealthPercentage).thenReturn(40.0);
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of());
            assertTrue(handler.isOutOfFood());

            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of(mock(Rs2ItemModel.class)));
            assertFalse(handler.isOutOfFood());

            player.when(Rs2Player::getHealthPercentage).thenReturn(80.0);
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of());
            assertFalse(handler.isOutOfFood());
        }
    }

    @Test
    void normalAttackSequenceStopsAttackingWhenOutOfFoodWithLowHitpoints() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(true);
        Rs2NpcCache cache = npcCacheWithSigilLookups(9);
        Rs2NpcQueryable queryable = cache.query();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            combat.when(Rs2Combat::inCombat).thenReturn(false);
            player.when(Rs2Player::getWorldLocation).thenReturn(SIGIL_TILE);
            player.when(() -> Rs2Player.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
            player.when(Rs2Player::hasMoonlightActive).thenReturn(true);
            player.when(Rs2Player::getHealthPercentage).thenReturn(40.0);
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of());

            new BossHandler(config()).normalAttackSequence(SIGIL_ID, BOSS_ID, new WorldPoint[]{SIGIL_TILE}, setup);

            verify(queryable, never()).interact("Attack");
            player.verify(() -> Rs2Player.eatAt(60), times(1));
        }
    }

    @Test
    void normalAttackSequenceHoldsTheAttackWhenASpecialStartsMidPass() {
        Rs2InventorySetup setup = mock(Rs2InventorySetup.class);
        when(setup.doesEquipmentMatch()).thenReturn(true);
        Rs2NpcCache cache = npcCacheWithSigilLookups(9);
        Rs2NpcQueryable queryable = cache.query();
        AtomicInteger specialChecks = new AtomicInteger();

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class);
             MockedStatic<Rs2Combat> combat = mockStatic(Rs2Combat.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
            microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
            prayer.when(Rs2Prayer::getBestMeleePrayer).thenReturn(Rs2PrayerEnum.PIETY);
            combat.when(Rs2Combat::inCombat).thenReturn(false);
            player.when(Rs2Player::getWorldLocation).thenReturn(SIGIL_TILE);
            player.when(() -> Rs2Player.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
            player.when(Rs2Player::hasMoonlightActive).thenReturn(true);
            player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);

            new BossHandler(config()).normalAttackSequence(SIGIL_ID, BOSS_ID, new WorldPoint[]{SIGIL_TILE}, setup, () -> specialChecks.incrementAndGet() > 1);

            verify(queryable, never()).interact("Attack");
            player.verify(() -> Rs2Player.eatAt(60), times(1));
        }
    }

    @Test
    void escapeIfOutOfFoodTakesTheQuickEscapeStairs() {
        Rs2TileObjectQueryable objects = mock(Rs2TileObjectQueryable.class);
        when(objects.interact(53003)).thenReturn(true);
        Rs2TileObjectCache objectCache = mock(Rs2TileObjectCache.class);
        when(objectCache.query()).thenReturn(objects);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Global> global = mockStatic(Global.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Widget> widget = mockStatic(Rs2Widget.class);
             MockedStatic<Rs2Walker> walker = mockStatic(Rs2Walker.class)) {
            microbot.when(Microbot::getRs2TileObjectCache).thenReturn(objectCache);
            player.when(Rs2Player::getHealthPercentage).thenReturn(40.0);
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of());
            widget.when(() -> Rs2Widget.isWidgetVisible(anyInt())).thenReturn(false);
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                    .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());

            assertTrue(new BossHandler(config()).escapeIfOutOfFood("Blood Moon", SIGIL_TILE));

            verify(objects, times(1)).interact(53003);
            walker.verify(() -> Rs2Walker.walkFastCanvas(any(WorldPoint.class), anyBoolean()), never());
            microbot.verify(() -> Microbot.stopPlugin(MoonsOfPerilPlugin.class), never());
        }
    }

    @Test
    void escapeIfOutOfFoodStopsThePluginWhenResupplyWouldNotRestock() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            player.when(Rs2Player::getHealthPercentage).thenReturn(40.0);
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of());
            BossHandler handler = spy(new BossHandler(config(0)));
            doReturn(true).when(handler).bossBailOut(SIGIL_TILE);

            assertTrue(handler.escapeIfOutOfFood("Blood Moon", SIGIL_TILE));

            microbot.verify(() -> Microbot.showMessage(contains("Cooked Bream Minimum is 0"), anyInt()));
            microbot.verify(() -> Microbot.stopPlugin(MoonsOfPerilPlugin.class));
        }
    }

    @Test
    void escapeIfOutOfFoodAnnouncesOnceAndReportsAFailedEscape() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            player.when(Rs2Player::getHealthPercentage).thenReturn(40.0);
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of());
            BossHandler handler = spy(new BossHandler(config()));
            doReturn(false).when(handler).bossBailOut(SIGIL_TILE);

            assertFalse(handler.escapeIfOutOfFood("Blood Moon", SIGIL_TILE));
            assertFalse(handler.escapeIfOutOfFood("Blood Moon", SIGIL_TILE));

            microbot.verify(() -> Microbot.log("No food left and HP below 60%, leaving the Blood Moon fight to get more food"), times(1));
            microbot.verify(() -> Microbot.log("Could not reach the Quick-escape stairs, trying again"), times(2));
            microbot.verify(() -> Microbot.stopPlugin(MoonsOfPerilPlugin.class), never());
        }
    }

    @Test
    void escapeIfOutOfFoodStaysInTheFightWhileFoodIsLeft() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            player.when(Rs2Player::getHealthPercentage).thenReturn(40.0);
            inventory.when(Rs2Inventory::getInventoryFood).thenReturn(List.of(mock(Rs2ItemModel.class)));

            assertFalse(new BossHandler(config()).escapeIfOutOfFood("Blood Moon", SIGIL_TILE));

            microbot.verify(Microbot::getRs2TileObjectCache, never());
        }
    }
}
