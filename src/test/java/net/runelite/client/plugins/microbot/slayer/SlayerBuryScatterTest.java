package net.runelite.client.plugins.microbot.slayer;

import net.runelite.api.Client;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class SlayerBuryScatterTest {

    private static final int BIG_BONES = 532;
    private static final int INFERNAL_ASHES = 25778;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Combat> combat;
    private SlayerConfig config;
    private SlayerScript script;
    private Rs2ItemModel bones;
    private Rs2ItemModel ashes;

    @BeforeEach
    void setUp() throws Exception {
        microbot = mockStatic(Microbot.class);
        inventory = mockStatic(Rs2Inventory.class);
        combat = mockStatic(Rs2Combat.class);
        Client client = mock(Client.class);
        when(client.isClientThread()).thenReturn(false);
        microbot.when(Microbot::getClient).thenReturn(client);
        combat.when(Rs2Combat::inCombat).thenReturn(false);

        bones = item(BIG_BONES, "Big bones");
        ashes = item(INFERNAL_ASHES, "Infernal ashes");
        inventory.when(Rs2Inventory::getBones).thenReturn(List.of(bones));
        inventory.when(Rs2Inventory::getAshes).thenReturn(List.of(ashes));
        inventory.when(() -> Rs2Inventory.count(anyInt())).thenReturn(1, 0);
        inventory.when(() -> Rs2Inventory.interact(any(Rs2ItemModel.class), anyString())).thenReturn(true);

        config = mock(SlayerConfig.class);
        when(config.lootBones()).thenReturn(true);
        when(config.buryBones()).thenReturn(true);
        when(config.scatterAshes()).thenReturn(true);

        script = new SlayerScript();
        Field field = SlayerScript.class.getDeclaredField("config");
        field.setAccessible(true);
        field.set(script, config);
    }

    @AfterEach
    void tearDown() {
        combat.close();
        inventory.close();
        microbot.close();
    }

    @Test
    void buriesBonesFromTheInventoryWhenBuryBonesIsOn() throws Exception {
        assertTrue(buryAndScatter());

        inventory.verify(() -> Rs2Inventory.interact(bones, "Bury"));
        inventory.verify(() -> Rs2Inventory.interact(any(Rs2ItemModel.class), eq("Scatter")), never());
    }

    @Test
    void scattersAshesWhenNoBonesAreLeft() throws Exception {
        inventory.when(Rs2Inventory::getBones).thenReturn(Collections.emptyList());

        assertTrue(buryAndScatter());

        inventory.verify(() -> Rs2Inventory.interact(ashes, "Scatter"));
    }

    @Test
    void leavesBonesAloneWhenBuryBonesIsOff() throws Exception {
        when(config.buryBones()).thenReturn(false);
        when(config.scatterAshes()).thenReturn(false);

        assertFalse(buryAndScatter());

        inventory.verify(() -> Rs2Inventory.interact(any(Rs2ItemModel.class), anyString()), never());
    }

    @Test
    void waitsUntilOutOfCombatUnlessForceLootIsOn() throws Exception {
        combat.when(Rs2Combat::inCombat).thenReturn(true);

        assertFalse(buryAndScatter());
        inventory.verify(() -> Rs2Inventory.interact(any(Rs2ItemModel.class), anyString()), never());

        when(config.forceLoot()).thenReturn(true);

        assertTrue(buryAndScatter());
        inventory.verify(() -> Rs2Inventory.interact(bones, "Bury"));
    }

    private Rs2ItemModel item(int id, String name) {
        Rs2ItemModel item = mock(Rs2ItemModel.class);
        when(item.getId()).thenReturn(id);
        when(item.getName()).thenReturn(name);
        return item;
    }

    private boolean buryAndScatter() throws Exception {
        Method method = SlayerScript.class.getDeclaredMethod("handleBuryAndScatter");
        method.setAccessible(true);
        return (Boolean) method.invoke(script);
    }
}
