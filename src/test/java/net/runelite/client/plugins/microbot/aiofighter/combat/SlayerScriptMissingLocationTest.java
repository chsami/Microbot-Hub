package net.runelite.client.plugins.microbot.aiofighter.combat;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.aiofighter.model.InventorySetupUtil;
import net.runelite.client.plugins.microbot.util.npc.MonsterLocation;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class SlayerScriptMissingLocationTest {

    private static final String TASK = "Custodian stalkers";
    private static final WorldPoint PLAYER_POSITION = new WorldPoint(1323, 9734, 0);

    private MockedStatic<Rs2Slayer> slayer;
    private MockedStatic<AIOFighterPlugin> plugin;
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<InventorySetupUtil> inventorySetup;
    private SlayerScript script;

    @BeforeEach
    void setUp() {
        SlayerScript.cachedMonsterLocation = null;
        SlayerScript.cachedMonsterLocationName = null;
        SlayerScript.lastSlayerNotice = null;
        slayer = mockStatic(Rs2Slayer.class);
        plugin = mockStatic(AIOFighterPlugin.class);
        microbot = mockStatic(Microbot.class);
        player = mockStatic(Rs2Player.class);
        inventorySetup = mockStatic(InventorySetupUtil.class);
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(true);
        script = mock(SlayerScript.class, CALLS_REAL_METHODS);
        script.config = mock(AIOFighterConfig.class);
    }

    @AfterEach
    void tearDown() {
        inventorySetup.close();
        player.close();
        microbot.close();
        plugin.close();
        slayer.close();
        SlayerScript.cachedMonsterLocation = null;
        SlayerScript.cachedMonsterLocationName = null;
        SlayerScript.lastSlayerNotice = null;
    }

    private void tickTwice() {
        assertDoesNotThrow(script::handleSlayerTask);
        assertDoesNotThrow(script::handleSlayerTask);
    }

    @Test
    void unreadableTaskNameSkipsTheTickAndTellsThePlayerOnce() {
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn(null);

        tickTwice();

        slayer.verify(Rs2Slayer::getSlayerMonsters, never());
        slayer.verify(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean()), never());
        microbot.verify(() -> Microbot.log(anyString()), times(1));
        assertNull(SlayerScript.cachedMonsterLocation);
    }

    @Test
    void nullMonsterListSkipsTheTickAndTellsThePlayerOnce() {
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn(TASK);
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(null);

        tickTwice();

        slayer.verify(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean()), never());
        plugin.verify(() -> AIOFighterPlugin.setAttackableNpcs(anyString()), never());
        microbot.verify(() -> Microbot.log(anyString()), times(1));
        assertNull(SlayerScript.cachedMonsterLocation);
    }

    @Test
    void emptyMonsterListSkipsTheTickAndTellsThePlayerOnce() {
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn(TASK);
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(Collections.emptyList());

        tickTwice();

        slayer.verify(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean()), never());
        microbot.verify(() -> Microbot.log(anyString()), times(1));
        assertNull(SlayerScript.cachedMonsterLocation);
    }

    @Test
    void missingTaskLocationFallsBackToThePlayerPositionOnce() {
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn(TASK);
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(List.of("Juvenile custodian stalker"));
        slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(3, true)).thenReturn(null);
        player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER_POSITION);

        tickTwice();

        assertEquals(PLAYER_POSITION, SlayerScript.cachedMonsterLocation);
        assertEquals(SlayerScript.CURRENT_POSITION, SlayerScript.cachedMonsterLocationName);
        slayer.verify(() -> Rs2Slayer.getSlayerTaskLocation(3, true), times(1));
        plugin.verify(() -> AIOFighterPlugin.setSlayerLocationName(SlayerScript.CURRENT_POSITION));
        plugin.verify(() -> AIOFighterPlugin.setCenter(PLAYER_POSITION), times(2));
        microbot.verify(() -> Microbot.log(anyString()), times(1));
    }

    @Test
    void missingTaskLocationWithoutPlayerPositionRetriesNextTick() {
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn(TASK);
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(List.of("Juvenile custodian stalker"));
        slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(3, true)).thenReturn(null);
        player.when(Rs2Player::getWorldLocation).thenReturn(null);

        tickTwice();

        assertNull(SlayerScript.cachedMonsterLocation);
        plugin.verify(() -> AIOFighterPlugin.setCenter(any()), never());
    }

    private void givenTaskWithoutKnownLocation() {
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn(TASK);
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(List.of("Juvenile custodian stalker"));
        slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(3, true)).thenReturn(null);
        player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER_POSITION);
    }

    @Test
    void missingLocationNoticeIsNotRepeatedAfterAReset() {
        givenTaskWithoutKnownLocation();

        assertDoesNotThrow(script::handleSlayerTask);
        SlayerScript.reset();
        assertDoesNotThrow(script::handleSlayerTask);

        slayer.verify(() -> Rs2Slayer.getSlayerTaskLocation(3, true), times(2));
        microbot.verify(() -> Microbot.log(anyString()), times(1));
    }

    @Test
    void missingLocationNoticeComesBackForTheNextTask() {
        givenTaskWithoutKnownLocation();

        assertDoesNotThrow(script::handleSlayerTask);
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(false);
        assertDoesNotThrow(script::handleSlayerTask);
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(true);
        assertDoesNotThrow(script::handleSlayerTask);

        microbot.verify(() -> Microbot.log(argThat((String m) -> m.startsWith("AIO Fighter: no known location"))), times(2));
    }

    @Test
    void knownTaskLocationUsesTheClusterCenter() {
        WorldPoint clusterCenter = new WorldPoint(2710, 9440, 0);
        MonsterLocation location = mock(MonsterLocation.class);
        when(location.getBestClusterCenter()).thenReturn(clusterCenter);
        when(location.getLocationName()).thenReturn("Brimhaven Dungeon");
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn("Steel dragons");
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(List.of("Steel dragon"));
        slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(3, true)).thenReturn(location);

        tickTwice();

        assertEquals(clusterCenter, SlayerScript.cachedMonsterLocation);
        assertEquals("Brimhaven Dungeon", SlayerScript.cachedMonsterLocationName);
        player.verify(Rs2Player::getWorldLocation, never());
        microbot.verify(() -> Microbot.log(anyString()), never());
    }
}
