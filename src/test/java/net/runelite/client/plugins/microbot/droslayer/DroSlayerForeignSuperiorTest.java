package net.runelite.client.plugins.microbot.droslayer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class DroSlayerForeignSuperiorTest {
    private static Rs2NpcModel superior(int index, Object interacting) {
        Rs2NpcModel npc = mock(Rs2NpcModel.class);
        when(npc.getName()).thenReturn("Nechryarch");
        when(npc.getIndex()).thenReturn(index);
        when(npc.getHealthRatio()).thenReturn(-1);
        when(npc.getWorldLocation()).thenReturn(new WorldPoint(3200 + index, 3200, 0));
        when(npc.getInteracting()).thenReturn((net.runelite.api.Actor) interacting);
        return npc;
    }

    private static Object findNearbySuperior(DroSlayerScript script) throws Exception {
        Method method = DroSlayerScript.class.getDeclaredMethod("findNearbySuperior");
        method.setAccessible(true);
        return method.invoke(script);
    }

    private static void recentAttack(DroSlayerScript script, int index) throws Exception {
        Field attackIndex = DroSlayerScript.class.getDeclaredField("lastAttackIndex");
        attackIndex.setAccessible(true);
        attackIndex.setInt(script, index);
        Field attackMs = DroSlayerScript.class.getDeclaredField("lastAttackMs");
        attackMs.setAccessible(true);
        attackMs.setLong(script, System.currentTimeMillis());
    }

    @Test
    public void skipsSuperiorsOfOtherPlayersAndOnesTheGameRefused() throws Exception {
        Client client = mock(Client.class);
        Player me = mock(Player.class);
        Player other = mock(Player.class);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(client.getLocalPlayer()).thenReturn(me);
        Rs2NpcModel fightingOther = superior(1, other);
        Rs2NpcModel refused = superior(2, null);
        Rs2NpcModel mine = superior(3, me);
        List<Rs2NpcModel> scene = new ArrayList<>(Arrays.asList(fightingOther, refused, mine));
        when(cache.query()).thenAnswer(call -> {
            Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
            List<Predicate<Rs2NpcModel>> filters = new ArrayList<>();
            when(query.where(any())).thenAnswer(filter -> {
                filters.add(filter.getArgument(0));
                return query;
            });
            when(query.toListOnClientThread()).thenAnswer(ignored -> scene.stream()
                    .filter(npc -> filters.stream().allMatch(predicate -> predicate.test(npc)))
                    .collect(Collectors.toList()));
            return query;
        });
        try (MockedStatic<Microbot> dro = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            dro.when(Microbot::getClient).thenReturn(client);
            dro.when(Microbot::getRs2NpcCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3200, 3200, 0));
            DroSlayerScript script = new DroSlayerScript();

            assertSame(refused, findNearbySuperior(script));

            recentAttack(script, 2);
            script.onForeignSuperiorMessage();
            assertSame(mine, findNearbySuperior(script));

            scene.remove(mine);
            assertNull(findNearbySuperior(script));
        }
    }

    @Test
    public void refusalWithoutRecentAttackSetsNothingAside() throws Exception {
        Client client = mock(Client.class);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        Rs2NpcModel unclaimed = superior(4, null);
        when(cache.query()).thenAnswer(call -> {
            Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
            List<Predicate<Rs2NpcModel>> filters = new ArrayList<>();
            when(query.where(any())).thenAnswer(filter -> {
                filters.add(filter.getArgument(0));
                return query;
            });
            when(query.toListOnClientThread()).thenAnswer(ignored -> filters.stream()
                    .allMatch(predicate -> predicate.test(unclaimed))
                    ? Collections.singletonList(unclaimed) : Collections.emptyList());
            return query;
        });
        try (MockedStatic<Microbot> dro = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            dro.when(Microbot::getClient).thenReturn(client);
            dro.when(Microbot::getRs2NpcCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(new WorldPoint(3200, 3200, 0));
            DroSlayerScript script = new DroSlayerScript();
            script.onForeignSuperiorMessage();
            assertSame(unclaimed, findNearbySuperior(script));
        }
    }

    @Test
    public void missingPlayerLocationFindsNoSuperior() throws Exception {
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        try (MockedStatic<Microbot> dro = mockStatic(Microbot.class);
             MockedStatic<Rs2Player> player = mockStatic(Rs2Player.class)) {
            dro.when(Microbot::getRs2NpcCache).thenReturn(cache);
            player.when(Rs2Player::getWorldLocation).thenReturn(null);
            assertDoesNotThrow(() -> assertNull(findNearbySuperior(new DroSlayerScript())));
            verify(cache, never()).query();
        }
    }
}
