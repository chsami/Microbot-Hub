package net.runelite.client.plugins.microbot.aiofighter.combat;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.aiofighter.model.InventorySetupUtil;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.event.Level;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class SlayerScriptLocationTest {

    private static final WorldPoint PLAYER = new WorldPoint(1323, 9734, 0);

    private MockedStatic<Rs2Slayer> slayer;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Microbot> microbot;
    private MockedStatic<AIOFighterPlugin> plugin;
    private MockedStatic<InventorySetupUtil> setups;
    private SlayerScript script;

    @BeforeEach
    void setUp() {
        slayer = mockStatic(Rs2Slayer.class);
        player = mockStatic(Rs2Player.class);
        microbot = mockStatic(Microbot.class);
        plugin = mockStatic(AIOFighterPlugin.class);
        setups = mockStatic(InventorySetupUtil.class);
        slayer.when(Rs2Slayer::hasSlayerTask).thenReturn(true);
        slayer.when(Rs2Slayer::getSlayerTask).thenReturn("Custodian stalkers");
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(Collections.singletonList("Juvenile custodian stalker"));
        slayer.when(() -> Rs2Slayer.getSlayerTaskLocation(anyInt(), anyBoolean())).thenReturn(null);
        player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER);
        script = new SlayerScript();
        script.config = mock(AIOFighterConfig.class);
        SlayerScript.cachedMonsterLocation = null;
    }

    @AfterEach
    void tearDown() {
        SlayerScript.cachedMonsterLocation = null;
        SlayerScript.cachedMonsterLocationName = null;
        setups.close();
        plugin.close();
        microbot.close();
        player.close();
        slayer.close();
    }

    @Test
    void unknownTaskLocationFightsAroundThePlayerAndWarnsOnce() {
        script.handleSlayerTask();
        script.handleSlayerTask();

        assertEquals(PLAYER, SlayerScript.cachedMonsterLocation);
        assertEquals(SlayerScript.PLAYER_POSITION, SlayerScript.cachedMonsterLocationName);
        plugin.verify(() -> AIOFighterPlugin.setCenter(PLAYER), times(2));
        microbot.verify(() -> Microbot.log(anyString(), any(Level.class)), times(1));
    }

    @Test
    void missingMonsterListDoesNotThrow() {
        slayer.when(Rs2Slayer::getSlayerMonsters).thenReturn(null);

        script.handleSlayerTask();

        plugin.verify(() -> AIOFighterPlugin.setAttackableNpcs(anyString()), never());
    }
}
