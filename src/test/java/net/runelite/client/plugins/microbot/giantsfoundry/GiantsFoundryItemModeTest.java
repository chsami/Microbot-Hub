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

import java.awt.event.KeyEvent;
import java.util.function.BooleanSupplier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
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

        script = spy(new GiantsFoundryScript());
        doReturn(false).when(script).canPour();
        doNothing().when(script).shutdown();
    }

    @AfterEach
    void tearDown() {
        keyboard.close();
        widgets.close();
        inventory.close();
        microbot.close();
        global.close();
    }

    private void showAmountPrompt() {
        when(client.getWidget(GiantsFoundryScript.CHATBOX_OPTIONS_WIDGET)).thenReturn(mock(Widget.class));
        widgets.when(() -> Rs2Widget.findWidget(GiantsFoundryScript.ADD_AMOUNT_PROMPT, null)).thenReturn(mock(Widget.class));
        widgets.when(() -> Rs2Widget.findWidget(GiantsFoundryScript.FILL_METAL_PROMPT, null)).thenReturn(null);
    }

    private void showMetalMenu() {
        when(client.getWidget(GiantsFoundryScript.CHATBOX_OPTIONS_WIDGET)).thenReturn(mock(Widget.class));
        widgets.when(() -> Rs2Widget.findWidget(GiantsFoundryScript.FILL_METAL_PROMPT, null)).thenReturn(mock(Widget.class));
    }

    @Test
    void doesNotClickTheCrucibleWhenTheItemIsNotSelected() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(false);
        when(client.getWidget(GiantsFoundryScript.CHATBOX_OPTIONS_WIDGET)).thenReturn(mock(Widget.class));

        script.addBarsWithInventoryUse(ITEM);

        verify(crucibleQuery, never()).interact();
        keyboard.verify(() -> Rs2Keyboard.keyPress(anyChar()), never());
        microbot.verify(() -> Microbot.log(GiantsFoundryScript.couldNotUseItemMessage(ITEM)));
    }

    @Test
    void closesTheFillMetalMenuInsteadOfAnsweringIt() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        showMetalMenu();

        script.addBarsWithInventoryUse(ITEM);

        verify(crucibleQuery).interact();
        keyboard.verify(() -> Rs2Keyboard.keyPress(anyChar()), never());
        keyboard.verify(() -> Rs2Keyboard.keyPress(KeyEvent.VK_ESCAPE));
        microbot.verify(() -> Microbot.log(GiantsFoundryScript.metalMenuOpenedMessage(ITEM)));
    }

    @Test
    void reportsAFailedCrucibleClick() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        when(crucibleQuery.interact()).thenReturn(false);

        script.addBarsWithInventoryUse(ITEM);

        keyboard.verify(() -> Rs2Keyboard.keyPress(anyChar()), never());
        microbot.verify(() -> Microbot.log(GiantsFoundryScript.couldNotUseItemMessage(ITEM)));
    }

    @Test
    void logsOnceAndStopsAfterRepeatedFailures() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        showMetalMenu();
        String message = GiantsFoundryScript.metalMenuOpenedMessage(ITEM);

        for (int i = 1; i < GiantsFoundryScript.MAX_ITEM_MODE_FAILURES; i++) {
            script.addBarsWithInventoryUse(ITEM);
        }
        verify(script, never()).shutdown();
        microbot.verify(() -> Microbot.showMessage(anyString()), never());

        script.addBarsWithInventoryUse(ITEM);

        microbot.verify(() -> Microbot.log(message), times(1));
        microbot.verify(() -> Microbot.showMessage(message));
        verify(script).shutdown();
    }

    @Test
    void aSuccessfulAddResetsTheFailureCount() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        showMetalMenu();
        for (int i = 1; i < GiantsFoundryScript.MAX_ITEM_MODE_FAILURES; i++) {
            script.addBarsWithInventoryUse(ITEM);
        }

        showAmountPrompt();
        script.addBarsWithInventoryUse(ITEM);

        showMetalMenu();
        for (int i = 1; i < GiantsFoundryScript.MAX_ITEM_MODE_FAILURES; i++) {
            script.addBarsWithInventoryUse(ITEM);
        }

        verify(script, never()).shutdown();
        microbot.verify(() -> Microbot.log(GiantsFoundryScript.metalMenuOpenedMessage(ITEM)), times(2));
    }

    @Test
    void answersTheAmountPromptOnceTheItemIsUsedOnTheCrucible() {
        inventory.when(Rs2Inventory::isItemSelected).thenReturn(true);
        showAmountPrompt();

        script.addBarsWithInventoryUse(ITEM);

        verify(crucibleQuery).interact();
        keyboard.verify(() -> Rs2Keyboard.keyPress('4'));
        microbot.verify(() -> Microbot.log(anyString()), never());
    }
}
