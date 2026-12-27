package net.runelite.client.plugins.microbot.aiofighter.loot;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.grounditems.GroundItem;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.enums.DefaultLooterStyle;
import net.runelite.client.plugins.microbot.util.grounditem.LootingParameters;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2GroundItem;
import net.runelite.client.plugins.microbot.util.grounditem.Rs2LootEngine;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public final class LootScriptArrowStackTest {

    private static final int ADAMANT_ARROW = 890;
    private static final WorldPoint PLAYER = new WorldPoint(3200, 3200, 0);

    @Test
    void smallArrowStacksAreLooted() {
        assertEquals(List.of(2, 3, 4, 9, 10), lootedQuantities(true, 1, 2, 3, 4, 9, 10));
    }

    @Test
    void arrowsAreIgnoredWhenTheToggleIsOff() {
        assertEquals(List.of(), lootedQuantities(false, 1, 2, 3, 4, 9, 10));
    }

    private static List<Integer> lootedQuantities(boolean lootArrows, int... quantities) {
        Table<WorldPoint, Integer, GroundItem> ground = HashBasedTable.create();
        for (int i = 0; i < quantities.length; i++) {
            WorldPoint location = PLAYER.dx(i);
            ground.put(location, ADAMANT_ARROW, GroundItem.builder()
                    .id(ADAMANT_ARROW)
                    .name("Adamant arrow")
                    .quantity(quantities[i])
                    .location(location)
                    .gePrice(1)
                    .tradeable(true)
                    .stackable(true)
                    .build());
        }

        AIOFighterConfig config = mock(AIOFighterConfig.class);
        when(config.looterStyle()).thenReturn(DefaultLooterStyle.GE_PRICE_RANGE);
        when(config.toggleLootArrows()).thenReturn(lootArrows);

        try (MockedStatic<Rs2GroundItem> groundItems = mockStatic(Rs2GroundItem.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            groundItems.when(Rs2GroundItem::getGroundItems).thenReturn(ground);
            groundItems.when(() -> Rs2GroundItem.runWhilePaused(any())).thenCallRealMethod();
            player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER);
            inventory.when(Rs2Inventory::emptySlotCount).thenReturn(28);

            List<Integer> looted = new ArrayList<>();
            LootingParameters params = new LootingParameters(200, 10_000_000, 20, 1, 0, false, false);
            new LootScript().addIntents(Rs2LootEngine.with(params), config)
                    .withLootAction(gi -> looted.add(gi.getQuantity()))
                    .loot();
            return looted;
        }
    }
}
