package net.runelite.client.plugins.microbot.droefficientwalker;

import java.lang.reflect.Method;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClimbingBootsRequirementTest {
    private static final String ENGINE_CATALOG = "net.runelite.client.plugins.microbot.droefficientwalker.engine.TransportCatalog";

    @Test
    void climbingBootsAndClimbingBootsGAreBothAccepted() {
        assertArrayEquals(new int[]{3105, 23413}, TravelEquipment.CLIMBING_BOOTS_IDS);
    }

    @Test
    void bothCatalogsCountCarriedClimbingBootsById() throws Exception {
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            inventory.when(() -> Rs2Inventory.hasItem(3105, 23413)).thenReturn(true);
            assertTrue(invoke(TransportCatalog.class, "hasInventoryEquipmentRequirement"));
            assertTrue(invoke(Class.forName(ENGINE_CATALOG), "hasInventoryEquipmentRequirement"));
            inventory.verify(() -> Rs2Inventory.count(anyString(), anyBoolean()), never());
        }
    }

    @Test
    void bothCatalogsWearClimbingBootsById() throws Exception {
        try (MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class)) {
            inventory.when(() -> Rs2Inventory.wield(3105, 23413)).thenReturn(true);
            assertTrue(TransportCatalog.equipRequirement("CLIMBING_BOOTS"));
            assertTrue(invoke(Class.forName(ENGINE_CATALOG), "equipRequirement"));
            inventory.verify(() -> Rs2Inventory.wield(3105, 23413), times(2));
        }
    }

    private static boolean invoke(Class<?> catalog, String name) throws Exception {
        Method method = catalog.getDeclaredMethod(name, String.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(null, "CLIMBING_BOOTS");
    }
}
