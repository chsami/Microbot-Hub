package net.runelite.client.plugins.microbot.gotr;

import net.runelite.api.ChatMessageType;
import net.runelite.api.GameState;
import net.runelite.api.events.ChatMessage;
import net.runelite.client.plugins.microbot.Microbot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

class GotrPluginRoundEventTest
{
    @AfterEach
    void resetSharedState()
    {
        GotrScript.portalClock.reset();
        GotrScript.state = null;
        GotrScript.shouldMineGuardianRemains = true;
        GotrScript.nextGameStart = Optional.empty();
    }

    private static GotrScript receive(String message)
    {
        GotrPlugin plugin = new GotrPlugin();
        GotrScript script = new GotrScript();
        script.optimizedEssenceLoop = true;
        plugin.gotrScript = script;

        ChatMessage event = new ChatMessage();
        event.setType(ChatMessageType.GAMEMESSAGE);
        event.setMessage(message);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class))
        {
            plugin.onChatMessage(event);
        }
        return script;
    }

    @Test
    void roundEndMessagesAreRecognised()
    {
        assertTrue(GotrPlugin.isRoundEndMessage("The Great Guardian successfully closed the rift!"));
        assertTrue(GotrPlugin.isRoundEndMessage("The Great Guardian was defeated!"));
        assertTrue(GotrPlugin.isRoundEndMessage("<col=ef1020>The Great Guardian was defeated!</col>"));
    }

    @Test
    void otherRoundMessagesDoNotEndTheRound()
    {
        assertFalse(GotrPlugin.isRoundEndMessage("The rift becomes active!"));
        assertFalse(GotrPlugin.isRoundEndMessage("The rift will become active in 30 seconds."));
        assertFalse(GotrPlugin.isRoundEndMessage("The Portal Guardians will keep their rifts open for another 30 seconds."));
    }

    @Test
    void logoutAndHopEndTheSession()
    {
        assertTrue(GotrPlugin.endsSession(GameState.LOGIN_SCREEN));
        assertTrue(GotrPlugin.endsSession(GameState.HOPPING));
        assertFalse(GotrPlugin.endsSession(GameState.LOADING));
        assertFalse(GotrPlugin.endsSession(GameState.LOGGED_IN));
    }

    @Test
    void roundEndClearsTheEssenceLoop()
    {
        assertFalse(receive("The Great Guardian successfully closed the rift!").optimizedEssenceLoop);
        assertFalse(receive("<col=ef1020>The Great Guardian was defeated!</col>").optimizedEssenceLoop);
    }

    @Test
    void roundStartClearsTheEssenceLoop()
    {
        assertFalse(receive("The rift becomes active!").optimizedEssenceLoop);
    }

    @Test
    void midRoundMessagesKeepTheEssenceLoop()
    {
        assertTrue(receive("The Portal Guardians will keep their rifts open for another 30 seconds.").optimizedEssenceLoop);
        assertTrue(receive("The rift will become active in 30 seconds.").optimizedEssenceLoop);
    }
}
