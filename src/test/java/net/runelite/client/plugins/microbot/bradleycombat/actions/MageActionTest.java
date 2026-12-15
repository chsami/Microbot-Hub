package net.runelite.client.plugins.microbot.bradleycombat.actions;

import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.plugins.microbot.bradleycombat.BradleyCombatConfig;
import net.runelite.client.plugins.microbot.bradleycombat.BradleyCombatPlugin;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class MageActionTest {

    @AfterEach
    public void clearTarget() {
        BradleyCombatPlugin.clearTarget();
    }

    private static <T extends Actor> T inScene(Class<T> type) {
        T actor = mock(type);
        LocalPoint location = mock(LocalPoint.class);
        when(location.isInScene()).thenReturn(true);
        when(actor.getLocalLocation()).thenReturn(location);
        return actor;
    }

    private static BradleyCombatConfig config() {
        BradleyCombatConfig config = mock(BradleyCombatConfig.class);
        when(config.gearIDsMagePrimary()).thenReturn("");
        when(config.selectedCombatSpellPrimary()).thenReturn(Rs2CombatSpells.FIRE_STRIKE);
        return config;
    }

    @Test
    public void npcTargetIsCastOnAsRs2NpcModel() {
        NPC cow = inScene(NPC.class);
        BradleyCombatPlugin.setTarget(cow);
        try (MockedStatic<Rs2Magic> magic = mockStatic(Rs2Magic.class)) {
            new MageAction(config(), 1).execute();
            ArgumentCaptor<Actor> castOn = ArgumentCaptor.forClass(Actor.class);
            magic.verify(() -> Rs2Magic.castOn(eq(Rs2CombatSpells.FIRE_STRIKE.getMagicAction()), castOn.capture()));
            assertTrue(castOn.getValue() instanceof Rs2NpcModel);
            assertSame(cow, ((Rs2NpcModel) castOn.getValue()).getRuneliteNpc());
        }
    }

    @Test
    public void playerTargetIsCastOnDirectly() {
        Player opponent = inScene(Player.class);
        BradleyCombatPlugin.setTarget(opponent);
        try (MockedStatic<Rs2Magic> magic = mockStatic(Rs2Magic.class)) {
            new MageAction(config(), 1).execute();
            magic.verify(() -> Rs2Magic.castOn(eq(Rs2CombatSpells.FIRE_STRIKE.getMagicAction()), eq(opponent)));
        }
    }
}
