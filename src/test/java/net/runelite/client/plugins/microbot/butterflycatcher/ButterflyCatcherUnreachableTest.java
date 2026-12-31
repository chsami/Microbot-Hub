package net.runelite.client.plugins.microbot.butterflycatcher;

import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcCache;
import net.runelite.client.plugins.microbot.api.npc.Rs2NpcQueryable;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ButterflyCatcherUnreachableTest {

    private static final String CANT_REACH_ANY = "Can't reach any Moonlight Moth from here";
    private static final String NONE_NEARBY = "No Moonlight Moth found nearby";

    private final List<Rs2NpcModel> nearby = new ArrayList<>();
    private final ButterflyCatcherScript script = new ButterflyCatcherScript();
    private final ButterflyCatcherPlugin plugin = new ButterflyCatcherPlugin();
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Player> player;

    @BeforeEach
    void setUp() throws Exception {
        setField(script, "targetButterfly", ButterflyType.MOONLIGHT_MOTH);
        setField(plugin, "script", script);

        Client client = mock(Client.class);
        when(client.isClientThread()).thenReturn(true);
        Rs2NpcCache cache = mock(Rs2NpcCache.class);
        when(cache.query()).thenAnswer(invocation -> query());

        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getRs2NpcCache).thenReturn(cache);
        player = mockStatic(Rs2Player.class);
    }

    @AfterEach
    void tearDown() {
        player.close();
        microbot.close();
    }

    @Test
    void cantReachMessageMakesTheNextTickClickAnotherMoth() {
        Rs2NpcModel stuck = moth(4651);
        Rs2NpcModel other = moth(4660);

        script.tickCatching();
        cantReach();
        script.tickCatching();

        verify(stuck, times(1)).click("Catch");
        verify(other, times(1)).click("Catch");
    }

    @Test
    void allMothsUnreachableIsLoggedOncePerWait() {
        Rs2NpcModel stuck = moth(4651);

        script.tickCatching();
        cantReach();
        script.tickCatching();
        script.tickCatching();

        verify(stuck, times(1)).click("Catch");
        microbot.verify(() -> Microbot.log(contains(CANT_REACH_ANY)), times(1));
        microbot.verify(() -> Microbot.log(contains(NONE_NEARBY)), never());

        moth(4660);
        script.tickCatching();
        cantReach();
        script.tickCatching();

        microbot.verify(() -> Microbot.log(contains(CANT_REACH_ANY)), times(2));
    }

    @Test
    void noMothNearbyKeepsTheNotFoundMessage() {
        script.tickCatching();

        microbot.verify(() -> Microbot.log(contains(NONE_NEARBY)), times(1));
        microbot.verify(() -> Microbot.log(contains(CANT_REACH_ANY)), never());
    }

    private void cantReach() {
        ChatMessage event = new ChatMessage();
        event.setType(ChatMessageType.ENGINE);
        event.setMessage("I can't reach that!");
        plugin.onChatMessage(event);
    }

    private Rs2NpcModel moth(int index) {
        NPC npc = mock(NPC.class);
        when(npc.getIndex()).thenReturn(index);
        Rs2NpcModel model = mock(Rs2NpcModel.class);
        when(model.getNpc()).thenReturn(npc);
        when(model.click("Catch")).thenReturn(true);
        nearby.add(model);
        return model;
    }

    private Rs2NpcQueryable query() {
        List<Rs2NpcModel> matches = new ArrayList<>(nearby);
        Rs2NpcQueryable query = mock(Rs2NpcQueryable.class);
        when(query.withIds(ButterflyType.MOONLIGHT_MOTH.getNpcIds())).thenReturn(query);
        when(query.where(any())).thenAnswer(invocation -> {
            Predicate<Rs2NpcModel> predicate = invocation.getArgument(0);
            matches.removeIf(predicate.negate());
            return query;
        });
        when(query.nearest()).thenAnswer(invocation -> matches.isEmpty() ? null : matches.get(0));
        return query;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
