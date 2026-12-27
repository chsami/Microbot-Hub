package net.runelite.client.plugins.microbot.EnsouledHeadSlayer;

import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.Skill;
import net.runelite.api.Varbits;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.misc.Rs2Food;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EnsouledHeadSlayerLastReanimationTest {

    private final List<MockedStatic<?>> statics = new ArrayList<>();
    private final List<Rs2NpcModel> npcs = new ArrayList<>();
    private final Client client = mock(Client.class);
    private final EnsouledHeadSlayerConfig config = mock(EnsouledHeadSlayerConfig.class);
    private MockedStatic<Rs2Player> player;
    private EnsouledHeadSlayerScript script;

    @BeforeEach
    void setUp() {
        open(Rs2Antiban.class);
        open(Rs2Combat.class);
        open(Rs2Inventory.class);
        player = open(Rs2Player.class);
        player.when(Rs2Player::getHealthPercentage).thenReturn(100.0);

        Rs2NpcCache npcCache = mock(Rs2NpcCache.class);
        when(npcCache.getStream()).thenAnswer(i -> npcs.stream());
        when(npcCache.query()).thenAnswer(i -> new Rs2NpcQueryable());
        Rs2TileObjectCache objectCache = mock(Rs2TileObjectCache.class);
        Rs2TileObjectQueryable objects = mock(Rs2TileObjectQueryable.class, RETURNS_SELF);
        when(objects.nearest()).thenReturn(null);
        when(objectCache.query()).thenReturn(objects);

        MockedStatic<Microbot> microbot = open(Microbot.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getRs2NpcCache).thenReturn(npcCache);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(objectCache);
        microbot.when(() -> Microbot.getVarbitValue(Varbits.SPELLBOOK)).thenReturn(3);

        when(config.food()).thenReturn(Rs2Food.SHARK);
        when(client.getBoostedSkillLevel(Skill.HITPOINTS)).thenReturn(99);
        when(client.getRealSkillLevel(Skill.HITPOINTS)).thenReturn(99);

        script = new EnsouledHeadSlayerScript();
        script.BOT_STATE = EnsouledHeadSlayerStatus.REANIMATING;
    }

    @AfterEach
    void tearDown() {
        statics.forEach(MockedStatic::close);
    }

    @Test
    void attacksLastReanimatedMonsterInsteadOfBanking() {
        Rs2NpcModel dragon = npc("Reanimated dragon", true, false);
        npcs.add(dragon);

        script.handleReanimatingAndKilling(config);

        verify(dragon).click("Attack");
        assertEquals(EnsouledHeadSlayerStatus.REANIMATING, script.BOT_STATE);
    }

    @Test
    void waitsForLastMonsterThatIsStillSpawning() {
        script.lastReanimationAt = System.currentTimeMillis() - 18_000;

        script.handleReanimatingAndKilling(config);

        assertEquals(EnsouledHeadSlayerStatus.REANIMATING, script.BOT_STATE);
    }

    @Test
    void banksWhenLastMonsterNeverAppears() {
        script.lastReanimationAt = System.currentTimeMillis() - 60_000;

        script.handleReanimatingAndKilling(config);

        assertEquals(EnsouledHeadSlayerStatus.BANKING, script.BOT_STATE);
    }

    @Test
    void banksOnceTheLastMonsterIsKilled() {
        script.lastReanimationAt = System.currentTimeMillis();
        Rs2NpcModel target = npc("Reanimated dragon", true, false);
        player.when(Rs2Player::getInteracting).thenReturn(target);
        script.handleReanimatingAndKilling(config);
        assertEquals(EnsouledHeadSlayerStatus.REANIMATING, script.BOT_STATE);

        player.when(Rs2Player::getInteracting).thenReturn(null);
        npcs.add(npc("Reanimated dragon", true, true));
        script.handleReanimatingAndKilling(config);

        assertEquals(EnsouledHeadSlayerStatus.BANKING, script.BOT_STATE);
    }

    @Test
    void ignoresMonstersOfOtherPlayers() {
        Rs2NpcModel other = npc("Reanimated dragon", false, false);
        npcs.add(other);

        script.handleReanimatingAndKilling(config);

        verify(other, never()).click(anyString());
        assertEquals(EnsouledHeadSlayerStatus.BANKING, script.BOT_STATE);
    }

    @Test
    void banksOnLowHealthWithoutFoodWhileWaiting() {
        script.lastReanimationAt = System.currentTimeMillis();
        when(client.getBoostedSkillLevel(Skill.HITPOINTS)).thenReturn(20);

        script.handleReanimatingAndKilling(config);

        assertEquals(EnsouledHeadSlayerStatus.BANKING, script.BOT_STATE);
    }

    private <T> MockedStatic<T> open(Class<T> type) {
        MockedStatic<T> mocked = mockStatic(type);
        statics.add(mocked);
        return mocked;
    }

    private static Rs2NpcModel npc(String name, boolean targetsPlayer, boolean dead) {
        Rs2NpcModel model = mock(Rs2NpcModel.class);
        NPC npc = mock(NPC.class);
        when(npc.isDead()).thenReturn(dead);
        when(model.getNpc()).thenReturn(npc);
        when(model.getName()).thenReturn(name);
        when(model.isInteractingWithPlayer()).thenReturn(targetsPlayer);
        return model;
    }
}
