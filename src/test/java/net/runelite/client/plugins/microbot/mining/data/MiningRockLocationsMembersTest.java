package net.runelite.client.plugins.microbot.mining.data;

import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class MiningRockLocationsMembersTest {

    private static final WorldPoint RIMMINGTON = new WorldPoint(2975, 3262, 0);
    private static final WorldPoint MINING_GUILD = new WorldPoint(3046, 9756, 0);
    private static final WorldPoint VARROCK_SOUTH_EAST = new WorldPoint(3287, 3368, 0);
    private static final WorldPoint RIMMINGTON_MINE = new WorldPoint(2977, 3240, 0);
    private static final WorldPoint ARDOUGNE = new WorldPoint(2662, 3305, 0);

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
        player.when(Rs2Player::getWorldLocation).thenReturn(RIMMINGTON);
    }

    @AfterEach
    void tearDown() {
        player.close();
        microbot.close();
    }

    @Test
    void membersOnlyLocationIsNotAccessibleOnFreeWorld() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));

        assertFalse(new LocationOption(RIMMINGTON, "members mine", true).hasRequirements());
        assertTrue(new LocationOption(RIMMINGTON, "free mine", false).hasRequirements());
    }

    @Test
    void membersOnlyLocationIsAccessibleOnMembersWorld() {
        when(client.getWorldType()).thenReturn(EnumSet.of(WorldType.MEMBERS));

        assertTrue(new LocationOption(RIMMINGTON, "members mine", true).hasRequirements());
    }

    @Test
    void bestIronLocationFromRimmingtonOnFreeWorldIsFreeToPlay() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));

        LocationOption best = MiningRockLocations.getBestAccessibleLocation(Rocks.IRON);

        assertFalse(best.isMembersOnly());
        assertTrue(MiningRockLocations.getAccessibleLocationsForRock(Rocks.IRON).stream().noneMatch(LocationOption::isMembersOnly));
    }

    @Test
    void bestIronLocationNearArdougneOnMembersWorldStaysNearest() {
        when(client.getWorldType()).thenReturn(EnumSet.of(WorldType.MEMBERS));
        player.when(Rs2Player::getWorldLocation).thenReturn(ARDOUGNE);

        LocationOption best = MiningRockLocations.getBestAccessibleLocation(Rocks.IRON);

        assertEquals("Ardougne South East Mine", best.getName());
    }

    @Test
    void freeToPlayMiningGuildStaysBestInsideGuildOnFreeWorld() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
        player.when(Rs2Player::getWorldLocation).thenReturn(MINING_GUILD);
        player.when(() -> Rs2Player.getSkillRequirement(Skill.MINING, 60)).thenReturn(true);

        for (Rocks rock : new Rocks[]{Rocks.IRON, Rocks.COAL, Rocks.MITHRIL, Rocks.ADAMANTITE}) {
            LocationOption best = MiningRockLocations.getBestAccessibleLocation(rock);
            assertEquals("Mining Guild", best.getName(), rock.name());
            assertFalse(best.isMembersOnly(), rock.name());
        }
    }

    @Test
    void tinAndCopperFromVarrockSouthEastStayAtVarrockSouthEast() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
        player.when(Rs2Player::getWorldLocation).thenReturn(VARROCK_SOUTH_EAST);

        assertEquals("Varrock South East Mine", MiningRockLocations.getBestAccessibleLocation(Rocks.TIN).getName());
        assertEquals("Varrock South East Mine", MiningRockLocations.getBestAccessibleLocation(Rocks.COPPER).getName());
    }

    @Test
    void rimmingtonOresFromRimmingtonMineStayAtRimmington() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
        player.when(Rs2Player::getWorldLocation).thenReturn(RIMMINGTON_MINE);

        for (Rocks rock : new Rocks[]{Rocks.TIN, Rocks.COPPER, Rocks.CLAY, Rocks.IRON, Rocks.GOLD}) {
            assertEquals("Rimmington Mine", MiningRockLocations.getBestAccessibleLocation(rock).getName(), rock.name());
        }
    }

    @Test
    void lumbridgeSwampWestIsListedForCoal() {
        assertTrue(hasLocation(Rocks.COAL, "Lumbridge Swamp West Mine", new WorldPoint(3149, 3148, 0)));
    }

    @Test
    void lumbridgeSwampMinesMatchTheirOres() {
        WorldPoint swampEast = new WorldPoint(3229, 3148, 0);
        WorldPoint swampWest = new WorldPoint(3149, 3148, 0);

        for (Rocks rock : new Rocks[]{Rocks.TIN, Rocks.COPPER}) {
            assertTrue(hasLocation(rock, "Lumbridge Swamp East Mine", swampEast), rock.name());
            assertTrue(lacksLocation(rock, "Lumbridge Swamp West Mine", swampWest), rock.name());
        }
        for (Rocks rock : new Rocks[]{Rocks.MITHRIL, Rocks.ADAMANTITE}) {
            assertTrue(hasLocation(rock, "Lumbridge Swamp West Mine", swampWest), rock.name());
            assertTrue(lacksLocation(rock, "Lumbridge Swamp East Mine", swampEast), rock.name());
        }
        for (Rocks rock : new Rocks[]{Rocks.TIN, Rocks.COPPER}) {
            assertTrue(MiningRockLocations.getResourceLocationsForRock(rock).stream()
                    .anyMatch(l -> l.getName().equals("Lumbridge Swamp East Mine") && l.getWorldPoint().equals(swampEast)), rock.name());
            assertTrue(MiningRockLocations.getResourceLocationsForRock(rock).stream()
                    .noneMatch(l -> l.getWorldPoint().equals(swampWest)), rock.name());
        }
    }

    private static boolean hasLocation(Rocks rock, String name, WorldPoint point) {
        return MiningRockLocations.getLocationsForRock(rock).stream()
                .anyMatch(l -> l.getName().equals(name) && l.getWorldPoint().equals(point));
    }

    private static boolean lacksLocation(Rocks rock, String name, WorldPoint point) {
        return MiningRockLocations.getLocationsForRock(rock).stream()
                .noneMatch(l -> l.getName().equals(name) || l.getWorldPoint().equals(point));
    }

    @Test
    void miningGuildRuniteStaysMembersOnly() {
        when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
        player.when(Rs2Player::getWorldLocation).thenReturn(MINING_GUILD);
        player.when(() -> Rs2Player.getSkillRequirement(Skill.MINING, 60)).thenReturn(true);

        LocationOption best = MiningRockLocations.getBestAccessibleLocation(Rocks.RUNITE);

        assertEquals("Lava Maze Runite Mine (Wilderness)", best.getName());
    }
}
