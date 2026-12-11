package net.runelite.client.plugins.microbot.woodcutting.enums;

import net.runelite.api.Client;
import net.runelite.api.WorldType;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.woodcutting.LocationOption;
import net.runelite.client.plugins.microbot.woodcutting.ResourceLocationOption;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class WoodcuttingTreeLocationsMembersTest {

    private static final WorldPoint LUMBRIDGE = new WorldPoint(3220, 3219, 0);

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;
    private Client client;

    @BeforeEach
    void setUp() {
        microbot = mockStatic(Microbot.class);
        player = mockStatic(Rs2Player.class);
        client = mock(Client.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        player.when(Rs2Player::getWorldLocation).thenReturn(LUMBRIDGE);
    }

    @AfterEach
    void tearDown() {
        player.close();
        microbot.close();
    }

    @Test
    void membersOnlyLocationIsNotAccessibleOnFreeWorld() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));

        assertFalse(new LocationOption(LUMBRIDGE, "members trees", true).hasRequirements());
        assertTrue(new LocationOption(LUMBRIDGE, "free trees", false).hasRequirements());
    }

    @Test
    void membersOnlyLocationIsAccessibleOnMembersWorld() {
        when(client.getWorldType()).thenReturn(EnumSet.of(WorldType.MEMBERS));

        assertTrue(new LocationOption(LUMBRIDGE, "members trees", true).hasRequirements());
    }

    @Test
    void castleWarsTeaksAreNotOfferedOnFreeWorld() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));

        assertTrue(WoodcuttingTreeLocations.getAccessibleLocationsForTree(WoodcuttingTree.TEAK_TREE).isEmpty());
        assertNull(WoodcuttingTreeLocations.getBestAccessibleLocation(WoodcuttingTree.TEAK_TREE));
    }

    @Test
    void castleWarsTeaksStayOnMembersWorld() {
        when(client.getWorldType()).thenReturn(EnumSet.of(WorldType.MEMBERS));

        ResourceLocationOption best = WoodcuttingTreeLocations.getBestAccessibleLocation(WoodcuttingTree.TEAK_TREE);

        assertEquals("Castle Wars Teak Trees", best.getName());
    }

    @Test
    void bestYewFromLumbridgeOnFreeWorldIsFreeToPlay() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));

        assertTrue(WoodcuttingTreeLocations.getAccessibleLocationsForTree(WoodcuttingTree.YEW).stream()
                .noneMatch(LocationOption::isMembersOnly));
        assertFalse(WoodcuttingTreeLocations.getBestAccessibleLocation(WoodcuttingTree.YEW).isMembersOnly());
    }
}
