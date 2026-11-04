package net.runelite.client.plugins.microbot.giantsfoundry;

import net.runelite.api.Client;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.function.BooleanSupplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GiantsFoundryItemModeTest {

    private static final String ITEM = "Mithril plateskirt";

    private MockedStatic<Global> global;
    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Widget> widgets;
    private MockedStatic<Rs2Keyboard> keyboard;
    private Rs2TileObjectQueryable crucibleQuery;
    private Client client;
    private GiantsFoundryScript script;

    @BeforeEach
    void setUp() {
        global = mockStatic(Global.class);
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());
        microbot = mockStatic(Microbot.class);
        inventory = mockStatic(Rs2Inventory.class);
        widgets = mockStatic(Rs2Widget.class);
        keyboard = mockStatic(Rs2Keyboard.class);

        Rs2TileObjectCache cache = mock(Rs2TileObjectCache.class);
        crucibleQuery = mock(Rs2TileObjectQueryable.class);
        when(cache.query()).thenReturn(crucibleQuery);
        when(crucibleQuery.withId(GiantsFoundryScript.CRUCIBLE)).thenReturn(crucibleQuery);
        when(crucibleQuery.interact()).thenReturn(true);
        microbot.when(Microbot::getRs2TileObjectCache).thenReturn(cache);
        client = mock(Client.class);
        microbot.when(Microbot::getClient).thenReturn(client);

        inventory.when(() -> Rs2Inventory.hasItem(ITEM)).thenReturn(true);
        inventory.when(() -> Rs2Inventory.use(ITEM)).thenReturn(true);

        script = mock(GiantsFoundryScript.class, CALLS_REAL_METHODS);
        doReturn(false).when(script).canPour();
    }

    @AfterEach
    void tearDown() {
        keyboard.close();
        widgets.close();
        inventory.close();
        microbot.close();
        global.close();
    }

    @Test
    void doesNotClickTheCrucibleWhenTheItemIsNotSelected() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(false);
        when(client.getWidget(GiantsFoundryScript.CHATBOX_OPTIONS_WIDGET)).thenReturn(mock(Widget.class));

        script.addBarsWithInventoryUse(ITEM);

        verify(crucibleQuery, never()).interact();
        keyboard.verify(() -> Rs2Keyboard.keyPress(anyChar()), never());
    }

    @Test
    void doesNotAnswerTheFillMetalMenuInItemMode() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        when(client.getWidget(GiantsFoundryScript.CHATBOX_OPTIONS_WIDGET)).thenReturn(mock(Widget.class));
        widgets.when(() -> Rs2Widget.findWidget(GiantsFoundryScript.FILL_METAL_PROMPT, null)).thenReturn(mock(Widget.class));

        script.addBarsWithInventoryUse(ITEM);

        verify(crucibleQuery).interact();
        keyboard.verify(() -> Rs2Keyboard.keyPress(anyChar()), never());
    }

    @Test
    void answersTheAmountPromptOnceTheItemIsUsedOnTheCrucible() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        when(client.getWidget(GiantsFoundryScript.CHATBOX_OPTIONS_WIDGET)).thenReturn(mock(Widget.class));
        widgets.when(() -> Rs2Widget.findWidget(GiantsFoundryScript.ADD_AMOUNT_PROMPT, null)).thenReturn(mock(Widget.class));

        script.addBarsWithInventoryUse(ITEM);

        verify(crucibleQuery).interact();
        keyboard.verify(() -> Rs2Keyboard.keyPress('4'));
    }
}
