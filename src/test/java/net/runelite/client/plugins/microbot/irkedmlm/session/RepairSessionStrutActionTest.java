package net.runelite.client.plugins.microbot.irkedmlm.session;

import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RepairSessionStrutActionTest {

    @Test
    public void usesHammerWhenTheStrutOffersIt() {
        Rs2TileObjectModel strut = mock(Rs2TileObjectModel.class);
        when(strut.findAction("Hammer")).thenReturn("Hammer");

        assertEquals("Hammer", RepairSession.strutAction(strut));
        verify(strut, never()).findAction("Repair");
    }

    @Test
    public void fallsBackToRepairWhenOnlyThatIsOffered() {
        Rs2TileObjectModel strut = mock(Rs2TileObjectModel.class);
        when(strut.findAction("Hammer")).thenReturn(null);
        when(strut.findAction("Repair")).thenReturn("Repair");

        assertEquals("Repair", RepairSession.strutAction(strut));
    }

    @Test
    public void defaultsToHammerWhenTheActionsCannotBeRead() {
        Rs2TileObjectModel strut = mock(Rs2TileObjectModel.class);
        when(strut.findAction("Hammer")).thenReturn(null);
        when(strut.findAction("Repair")).thenReturn(null);

        assertEquals("Hammer", RepairSession.strutAction(strut));
    }
}
