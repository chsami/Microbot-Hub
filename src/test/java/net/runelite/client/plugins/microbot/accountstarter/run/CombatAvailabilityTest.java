package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@SuppressWarnings("unchecked")
class CombatAvailabilityTest {
    private WorldView view;
    private Player me;
    private NPC npc;
    private Player other;
    private IndexedObjectSet<NPC> npcs;

    @BeforeEach
    void setUp() {
        view = mock(WorldView.class);
        me = mock(Player.class);
        npc = mock(NPC.class);
        other = mock(Player.class);
        npcs = mock(IndexedObjectSet.class);
        doReturn(npcs).when(view).npcs();
        doReturn(npc).when(npcs).byIndex(7);
        doReturn(mockPlayers()).when(view).players();
        when(me.getWorldView()).thenReturn(view);
        when(npc.getWorldView()).thenReturn(view);
        when(npc.getIndex()).thenReturn(7);
        when(npc.getHealthRatio()).thenReturn(-1);
    }

    private IndexedObjectSet<Player> mockPlayers() {
        IndexedObjectSet<Player> players = mock(IndexedObjectSet.class);
        when(players.iterator()).thenAnswer(i -> List.of(me, other).iterator());
        return players;
    }

    @Test
    void aFreshIdleNpcIsAvailable() {
        assertTrue(CombatActivity.stillAvailable(npc, me));
    }

    @Test
    void anNpcAnotherPlayerTookIsNot() {
        when(other.getInteracting()).thenReturn(npc);
        assertFalse(CombatActivity.stillAvailable(npc, me));
    }

    @Test
    void anNpcFightingSomeoneElseIsNot() {
        when(npc.getInteracting()).thenReturn(other);
        assertFalse(CombatActivity.stillAvailable(npc, me));
    }

    @Test
    void anNpcWithAHealthBarAndNoOneOnUsIsNot() {
        when(npc.getHealthRatio()).thenReturn(5);
        assertFalse(CombatActivity.stillAvailable(npc, me));
    }

    @Test
    void anNpcAlreadyFightingUsIsStillOurs() {
        when(npc.getInteracting()).thenReturn(me);
        when(npc.getHealthRatio()).thenReturn(5);
        assertTrue(CombatActivity.stillAvailable(npc, me));
    }

    @Test
    void deadOrDespawnedIsNot() {
        when(npc.isDead()).thenReturn(true);
        assertFalse(CombatActivity.stillAvailable(npc, me));
        when(npc.isDead()).thenReturn(false);
        doReturn(null).when(npcs).byIndex(7);
        assertFalse(CombatActivity.stillAvailable(npc, me));
    }

    @Test
    void aStuckInteractionWithAnotherNpcDoesNotBlockANewTarget() {
        NPC else_ = mock(NPC.class);
        when(me.getInteracting()).thenReturn(else_);
        assertTrue(CombatActivity.stillAvailable(npc, me));
    }
}
