package net.runelite.client.plugins.microbot.aiofighter.combat;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.model.InventorySetupUtil;
import net.runelite.client.plugins.microbot.util.npc.MonsterLocation;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public final class SlayerScriptMissingLocationTest {

    private static final String TASK = "Custodian stalkers";
    private static final List<String> TASK_NPCS = Collections.singletonList("Juvenile custodian stalker");
    private static final WorldPoint PLAYER = new WorldPoint(1323, 9734, 0);

    private ConfigManager configManager;
    private SlayerScript script;

    @BeforeEach
    void setUp() {
        SlayerScript.cachedMonsterLocation = null;
        SlayerScript.cachedMonsterLocationName = null;
        SlayerScript.unresolvedTaskWarned = false;
        configManager = mock(ConfigManager.class);
        AIOFighterConfig config = mock(AIOFighterConfig.class);
        when(config.centerLocation()).thenReturn(new WorldPoint(0, 0, 0));
        script = new SlayerScript();
        script.config = config;
    }

    @AfterEach
    void tearDown() {
        SlayerScript.cachedMonsterLocation = null;
        SlayerScript.cachedMonsterLocationName = null;
        SlayerScript.unresolvedTaskWarned = false;
    }

    @Test
    void taskWithoutKnownLocationFallsBackToPlayerPositionOnce() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Slayer> slayer = mockStatic(Rs2Slayer.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::getConfigManager).thenReturn(configManager);
            stubTask(slayer, TASK_NPCS);
            slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean())).thenReturn(null);
            player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER);

            assertDoesNotThrow(script::handleSlayerTask);
            assertDoesNotThrow(script::handleSlayerTask);

            assertEquals(PLAYER, SlayerScript.cachedMonsterLocation);
            assertEquals(SlayerScript.UNKNOWN_LOCATION_NAME, SlayerScript.cachedMonsterLocationName);
            slayer.verify(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean()), times(1));
            verify(configManager, times(2)).setConfiguration(eq(AIOFighterConfig.GROUP), eq("monster"), eq((Object) TASK_NPCS.get(0)));
            verify(configManager, times(2)).setConfiguration(eq(AIOFighterConfig.GROUP), eq("centerLocation"), eq(PLAYER));
            microbot.verify(() -> Microbot.log(anyString()), times(1));
        }
    }

    @Test
    void locationWithoutCoordsAlsoFallsBackToPlayerPosition() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Slayer> slayer = mockStatic(Rs2Slayer.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::getConfigManager).thenReturn(configManager);
            stubTask(slayer, TASK_NPCS);
            slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean())).thenReturn(new MonsterLocation());
            player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER);

            assertDoesNotThrow(script::handleSlayerTask);

            assertEquals(PLAYER, SlayerScript.cachedMonsterLocation);
        }
    }

    @Test
    void missingPlayerPositionRetriesNextTickWithoutThrowing() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Slayer> slayer = mockStatic(Rs2Slayer.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::getConfigManager).thenReturn(configManager);
            stubTask(slayer, TASK_NPCS);
            slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean())).thenReturn(null);
            player.when(Rs2Player::getWorldLocation).thenReturn(null);

            assertDoesNotThrow(script::handleSlayerTask);

            assertNull(SlayerScript.cachedMonsterLocation);
            verify(configManager, never()).setConfiguration(eq(AIOFighterConfig.GROUP), eq("centerLocation"), any(WorldPoint.class));
        }
    }

    @Test
    void knownLocationUsesClusterCenter() {
        MonsterLocation location = new MonsterLocation();
        location.setLocationName("Stalker cave");
        WorldPoint spawn = new WorldPoint(1330, 9740, 0);
        location.getCoords().add(spawn);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Slayer> slayer = mockStatic(Rs2Slayer.class);
             MockedStatic<InventorySetupUtil> setup = mockStatic(InventorySetupUtil.class)) {
            microbot.when(Microbot::getConfigManager).thenReturn(configManager);
            stubTask(slayer, TASK_NPCS);
            slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean())).thenReturn(location);

            assertDoesNotThrow(script::handleSlayerTask);

            assertEquals(spawn, SlayerScript.cachedMonsterLocation);
            assertEquals("Stalker cave", SlayerScript.cachedMonsterLocationName);
        }
    }

    @Test
    void unresolvedTaskNamesSkipTheTickWithoutThrowing() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Slayer> slayer = mockStatic(Rs2Slayer.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            microbot.when(Microbot::getConfigManager).thenReturn(configManager);
            stubTask(slayer, null);

            assertDoesNotThrow(script::handleSlayerTask);
            assertDoesNotThrow(script::handleSlayerTask);

            assertNull(SlayerScript.cachedMonsterLocation);
            slayer.verify(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean()), never());
            verify(configManager, never()).setConfiguration(eq(AIOFighterConfig.GROUP), eq("monster"), ArgumentMatchers.<Object>any());
            microbot.verify(() -> Microbot.log(anyString()), times(1));
        }
    }

    private static void stubTask(MockedStatic<Rs2Slayer> slayer, List<String> npcNames) {
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn(TASK);
        slayer.when(Rs2Slayer::getSlayerTaskSize).thenReturn(50);
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(true);
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(npcNames);
        slayer.when(Rs2Slayer::hasSlayerTaskWeakness).thenReturn(false);
    }
}
