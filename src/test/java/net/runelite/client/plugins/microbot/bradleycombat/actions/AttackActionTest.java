package net.runelite.client.plugins.microbot.bradleycombat.actions;

import net.runelite.api.Actor;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.plugins.microbot.bradleycombat.BradleyCombatPlugin;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.player.Rs2PlayerModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class AttackActionTest {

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

    @Test
    public void npcTargetIsAttackedThroughRs2Npc() {
        NPC cow = inScene(NPC.class);
        BradleyCombatPlugin.setTarget(cow);
        try (MockedStatic<Rs2Npc> npcs = mockStatic(Rs2Npc.class);
             MockedStatic<Rs2Player> players = mockStatic(Rs2Player.class)) {
            assertDoesNotThrow(() -> new AttackAction(true).execute());
            ArgumentCaptor<Rs2NpcModel> attacked = ArgumentCaptor.forClass(Rs2NpcModel.class);
            npcs.verify(() -> Rs2Npc.interact(attacked.capture(), eq("attack")));
            assertSame(cow, attacked.getValue().getRuneliteNpc());
            players.verifyNoInteractions();
        }
    }

    @Test
    public void playerTargetIsAttackedThroughRs2Player() {
        Player opponent = inScene(Player.class);
        BradleyCombatPlugin.setTarget(opponent);
        try (MockedStatic<Rs2Npc> npcs = mockStatic(Rs2Npc.class);
             MockedStatic<Rs2Player> players = mockStatic(Rs2Player.class)) {
            assertDoesNotThrow(() -> new AttackAction(true).execute());
            ArgumentCaptor<Rs2PlayerModel> attacked = ArgumentCaptor.forClass(Rs2PlayerModel.class);
            players.verify(() -> Rs2Player.attack(attacked.capture()));
            assertSame(opponent, attacked.getValue().getPlayer());
            npcs.verifyNoInteractions();
        }
    }

    @Test
    public void disabledAttackLeavesTargetAlone() {
        BradleyCombatPlugin.setTarget(inScene(NPC.class));
        try (MockedStatic<Rs2Npc> npcs = mockStatic(Rs2Npc.class);
             MockedStatic<Rs2Player> players = mockStatic(Rs2Player.class)) {
            new AttackAction(false).execute();
            npcs.verifyNoInteractions();
            players.verifyNoInteractions();
        }
    }
}
