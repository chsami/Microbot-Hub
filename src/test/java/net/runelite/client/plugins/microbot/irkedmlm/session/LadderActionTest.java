package net.runelite.client.plugins.microbot.irkedmlm.session;

import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class LadderActionTest {

    @Test
    public void asksTheLadderForClimb() {
        Rs2TileObjectModel ladder = mock(Rs2TileObjectModel.class);
        when(ladder.findAction("Climb")).thenReturn("Climb");

        assertEquals("Climb", Session.ladderAction(ladder));
        verify(ladder).findAction("Climb");
    }

    @Test
    public void usesTheDirectionalFormWhenThatIsWhatTheLadderOffers() {
        Rs2TileObjectModel ladder = mock(Rs2TileObjectModel.class);
        when(ladder.findAction("Climb")).thenReturn("Climb-down");

        assertEquals("Climb-down", Session.ladderAction(ladder));
    }

    @Test
    public void fallsBackToClimbWhenTheActionsCannotBeRead() {
        Rs2TileObjectModel ladder = mock(Rs2TileObjectModel.class);
        when(ladder.findAction("Climb")).thenReturn(null);

        assertEquals("Climb", Session.ladderAction(ladder));
    }
}
