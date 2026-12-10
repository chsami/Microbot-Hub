package net.runelite.client.plugins.microbot.crafting.scripts;

import net.runelite.api.Client;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.crafting.CraftingConfig;
import net.runelite.client.plugins.microbot.crafting.enums.FlaxSpinLocations;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Optional;
import java.util.concurrent.Callable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class FlaxSpinScriptTest {

    @Test
    void picksBowStringInsteadOfOtherSpinningProducts() {
        Widget linenYarn = option("Linen yarn");
        Widget crossbowString = option("Crossbow string");
        Widget bowString = option("Bow string");
        Widget makeInterface = makeInterface(linenYarn, crossbowString, bowString);
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            stubClient(microbot, makeInterface);
            assertSame(bowString, FlaxSpinScript.findBowStringOption());
        }
    }

    @Test
    void noBowStringOptionWhenWheelDoesNotOfferIt() {
        Widget makeInterface = makeInterface(option("Linen yarn"), option("Crossbow string"));
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            stubClient(microbot, makeInterface);
            assertNull(FlaxSpinScript.findBowStringOption());
        }
    }

    @Test
    void noBowStringOptionWhenMakeInterfaceIsClosed() {
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            stubClient(microbot, null);
            assertNull(FlaxSpinScript.findBowStringOption());
        }
    }

    private static Widget option(String name) {
        Widget widget = mock(Widget.class);
        when(widget.getName()).thenReturn("<col=ff9040>" + name + "</col>");
        when(widget.getText()).thenReturn("");
        when(widget.getActions()).thenReturn(new String[]{"Spin"});
        return widget;
    }

    private static Widget makeInterface(Widget... options) {
        Widget root = mock(Widget.class);
        when(root.getName()).thenReturn("");
        when(root.getText()).thenReturn("How many do you wish to make?");
        when(root.getStaticChildren()).thenReturn(options);
        return root;
    }

    private static void stubClient(MockedStatic<Microbot> microbot, Widget makeInterface) {
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenAnswer(invocation ->
                Optional.ofNullable(((Callable<?>) invocation.getArgument(0)).call()));
        Client client = mock(Client.class);
        when(client.getWidget(InterfaceID.SKILLMULTI, 0)).thenReturn(makeInterface);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::getClient).thenReturn(client);
    }

    @Test
    void noneLocationHasNoSpinLocation() {
        CraftingConfig config = mock(CraftingConfig.class);
        when(config.flaxSpinLocation()).thenReturn(FlaxSpinLocations.NONE);
        assertNull(FlaxSpinScript.getSpinLocation(config));
    }

    @Test
    void missingLocationHasNoSpinLocation() {
        CraftingConfig config = mock(CraftingConfig.class);
        when(config.flaxSpinLocation()).thenReturn(null);
        assertNull(FlaxSpinScript.getSpinLocation(config));
    }

    @Test
    void selectedLocationReturnsItsWorldPoint() {
        CraftingConfig config = mock(CraftingConfig.class);
        when(config.flaxSpinLocation()).thenReturn(FlaxSpinLocations.FALADOR);
        assertEquals(FlaxSpinLocations.FALADOR.getWorldPoint(), FlaxSpinScript.getSpinLocation(config));
    }

    @Test
    void unknownSpinLocationIsNotNear() {
        assertFalse(FlaxSpinScript.isNearSpinningWheel(new WorldPoint(2982, 3314, 0), FlaxSpinLocations.NONE.getWorldPoint(), 4));
    }

    @Test
    void unknownPlayerLocationIsNotNear() {
        assertFalse(FlaxSpinScript.isNearSpinningWheel(null, FlaxSpinLocations.FALADOR.getWorldPoint(), 4));
    }

    @Test
    void playerNextToSpinLocationIsNear() {
        assertTrue(FlaxSpinScript.isNearSpinningWheel(new WorldPoint(2984, 3314, 0), FlaxSpinLocations.FALADOR.getWorldPoint(), 4));
    }

    @Test
    void playerFarFromSpinLocationIsNotNear() {
        assertFalse(FlaxSpinScript.isNearSpinningWheel(new WorldPoint(3000, 3314, 0), FlaxSpinLocations.FALADOR.getWorldPoint(), 4));
    }
}
