package net.runelite.client.plugins.microbot.sailing.features.trials;

import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.boat.Rs2BoatCache;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.sailing.SailingConfig;
import net.runelite.client.plugins.microbot.sailing.features.trials.data.TrialInfo;
import net.runelite.client.plugins.microbot.sailing.features.trials.data.TrialLocations;
import net.runelite.client.plugins.microbot.sailing.features.trials.data.TrialRanks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TrialsScriptTrimTest {

    private final Client client = mock(Client.class);
    private final Rs2BoatCache boatCache = mock(Rs2BoatCache.class);
    private final SailingConfig config = mock(SailingConfig.class);
    private final Rs2TileObjectModel sail = mock(Rs2TileObjectModel.class);
    private final AtomicReference<Rs2TileObjectModel> visibleSail = new AtomicReference<>(sail);
    private final AtomicInteger tick = new AtomicInteger(100);
    private MockedStatic<Microbot> microbot;
    private MockedStatic<TrialInfo> trialInfo;
    private MockedStatic<BoatLocation> boatLocation;
    private TrialsScript script;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        ClientThread thread = mock(ClientThread.class);
        when(thread.invoke(any(Supplier.class))).thenAnswer(call -> ((Supplier<?>) call.getArgument(0)).get());
        when(client.getLocalPlayer()).thenReturn(mock(Player.class));
        when(client.getTickCount()).thenAnswer(call -> tick.get());
        when(config.autoNavigate()).thenReturn(true);
        when(sail.click("Trim")).thenReturn(true);

        TrialInfo info = new TrialInfo();
        info.Location = TrialLocations.TemporTantrum;
        info.Rank = TrialRanks.Swordfish;

        microbot = mockStatic(Microbot.class);
        microbot.when(Microbot::getClientThread).thenReturn(thread);
        trialInfo = mockStatic(TrialInfo.class);
        trialInfo.when(() -> TrialInfo.getCurrent(client)).thenReturn(info);
        boatLocation = mockStatic(BoatLocation.class);
        boatLocation.when(() -> BoatLocation.fromLocal(any(), any())).thenReturn(new WorldPoint(3000, 2800, 0));

        script = new TrialsScript(client, boatCache, mock(EventBus.class), config) {
            @Override
            Rs2TileObjectModel findSailToTrim() {
                return visibleSail.get();
            }
        };
    }

    @AfterEach
    void tearDown() {
        boatLocation.close();
        trialInfo.close();
        microbot.close();
    }

    @Test
    void gustTrimsSailsAndKeepsSteeringInTheSamePass() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        script.run(config);

        verify(sail).click("Trim");
        verify(boatCache).getLocalBoat();
        assertTrue(script.needsTrim());
    }

    @Test
    void noTrimWithoutGust() {
        script.run(config);

        verify(sail, never()).click(any());
    }

    @Test
    void manualSteeringNeverTrims() {
        when(config.autoNavigate()).thenReturn(false);
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        script.run(config);

        verify(sail, never()).click(any());
    }

    @Test
    void retriesOnlyAfterRetryTicksWhileGustLasts() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        script.run(config);
        script.run(config);
        tick.set(101);
        script.run(config);
        verify(sail, times(1)).click("Trim");

        tick.set(102);
        script.run(config);
        verify(sail, times(2)).click("Trim");
    }

    @Test
    void trimOrWindDyingDownMessageStopsTrimming() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");
        script.run(config);
        chat(ChatMessageType.SPAM, "You trim the sails, catching the wind and storing a wind mote in your helm.");
        assertFalse(script.needsTrim());
        tick.set(110);
        script.run(config);
        verify(sail, times(1)).click("Trim");

        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");
        script.run(config);
        chat(ChatMessageType.GAMEMESSAGE, "The wind dies down and your sails with it.");
        assertFalse(script.needsTrim());
        tick.set(120);
        script.run(config);
        verify(sail, times(2)).click("Trim");
    }

    @Test
    void newGustTrimsWithoutWaitingForRetryTicks() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");
        script.run(config);
        chat(ChatMessageType.GAMEMESSAGE, "The wind dies down and your sails with it.");
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        script.run(config);

        verify(sail, times(2)).click("Trim");
    }

    @Test
    void missingSailKeepsGustPendingUntilSailIsFound() {
        visibleSail.set(null);
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        script.run(config);
        assertTrue(script.needsTrim());

        visibleSail.set(sail);
        script.run(config);
        verify(sail).click("Trim");
    }

    @Test
    void failedClickRetriesAfterRetryTicks() {
        when(sail.click("Trim")).thenReturn(false);
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        script.run(config);
        tick.set(102);
        script.run(config);

        verify(sail, times(2)).click("Trim");
        assertTrue(script.needsTrim());
    }

    private void chat(ChatMessageType type, String message) {
        var event = new ChatMessage();
        event.setType(type);
        event.setMessage(message);
        script.onChatMessage(event);
    }
}
