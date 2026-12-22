package net.runelite.client.plugins.microbot.construction;

import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class ConstructionScriptTest {

    @Test
    void furnitureMenuIsOpenOnlyWhenBuildInterfaceIsVisible() {
        try (MockedStatic<Rs2Widget> widgets = mockStatic(Rs2Widget.class)) {
            widgets.when(() -> Rs2Widget.findWidget(any(String.class), any())).thenReturn(mock(Widget.class));
            widgets.when(() -> Rs2Widget.isWidgetVisible(anyInt())).thenReturn(false);
            ConstructionScript script = new ConstructionScript();
            assertFalse(script.hasFurnitureInterfaceOpen());

            widgets.when(() -> Rs2Widget.isWidgetVisible(InterfaceID.PohFurnitureCreation.CONTENTS)).thenReturn(true);
            assertTrue(script.hasFurnitureInterfaceOpen());
        }
    }

    @Test
    void objectCountsAsReplacedOnlyWhenTheTileShowsANewId() {
        assertFalse(ConstructionScript.isReplaced(15403, null));
        assertFalse(ConstructionScript.isReplaced(15403, objectWithId(15403)));
        assertTrue(ConstructionScript.isReplaced(15403, objectWithId(13566)));
        assertTrue(ConstructionScript.isReplaced(13566, objectWithId(15403)));
    }

    private static Rs2TileObjectModel objectWithId(int id) {
        Rs2TileObjectModel model = mock(Rs2TileObjectModel.class);
        when(model.getId()).thenReturn(id);
        return model;
    }
}
