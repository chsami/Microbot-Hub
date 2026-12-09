package net.runelite.client.plugins.microbot.sailing.features.trials;

import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.plugins.microbot.api.boat.Rs2BoatCache;
import net.runelite.client.plugins.microbot.api.boat.models.Rs2BoatModel;
import net.runelite.client.plugins.microbot.sailing.SailingConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TrialsScriptTrimTest {

    private TrialsScript script;

    @BeforeEach
    void setUp() {
        script = new TrialsScript(mock(Client.class), mock(Rs2BoatCache.class), mock(EventBus.class), mock(SailingConfig.class));
    }

    @Test
    void gustMarksSailsForTrimming() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        assertTrue(script.needsTrim());
    }

    @Test
    void successfulTrimClearsPendingGust() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");
        var boat = mock(Rs2BoatModel.class);
        when(boat.trimSails()).thenReturn(true);

        assertTrue(script.trimSails(boat));

        verify(boat).trimSails();
        assertFalse(script.needsTrim());
    }

    @Test
    void unconfirmedTrimKeepsGustPendingForRetry() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");
        var boat = mock(Rs2BoatModel.class);
        when(boat.trimSails()).thenReturn(false);

        assertFalse(script.trimSails(boat));

        assertTrue(script.needsTrim());
    }

    @Test
    void missingBoatKeepsGustPending() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");

        assertFalse(script.trimSails(null));

        assertTrue(script.needsTrim());
    }

    @Test
    void trimOrWindDyingDownMessageClearsPendingGust() {
        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");
        chat(ChatMessageType.SPAM, "You trim the sails, catching the wind for a burst of speed!");
        assertFalse(script.needsTrim());

        chat(ChatMessageType.GAMEMESSAGE, "You feel a gust of wind.");
        chat(ChatMessageType.GAMEMESSAGE, "The wind dies down and your sails with it.");
        assertFalse(script.needsTrim());
    }

    private void chat(ChatMessageType type, String message) {
        var event = new ChatMessage();
        event.setType(type);
        event.setMessage(message);
        script.onChatMessage(event);
    }
}
