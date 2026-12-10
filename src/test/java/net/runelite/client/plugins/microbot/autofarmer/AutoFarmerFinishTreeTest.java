package net.runelite.client.plugins.microbot.autofarmer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class AutoFarmerFinishTreeTest {
    @Test
    public void finishTreeIgnoresTreeClearedByPluginStop() throws Exception {
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), mock(AutoFarmerConfig.class));
        Field currentTree = AutoFarmerScript.class.getDeclaredField("currentTree");
        currentTree.setAccessible(true);
        currentTree.set(script, null);

        Method finishTree = AutoFarmerScript.class.getDeclaredMethod("finishTree", String.class, int.class);
        finishTree.setAccessible(true);
        assertDoesNotThrow(() -> finishTree.invoke(script, "BRIMHAVEN_SUPPLIES_MISSING", 30));
        assertNull(currentTree.get(script));
    }

    @Test
    public void pluginStopMarksScriptAsStopping() throws Exception {
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), mock(AutoFarmerConfig.class));
        Field stopping = AutoFarmerScript.class.getDeclaredField("stopping");
        stopping.setAccessible(true);
        assertFalse(stopping.getBoolean(script));

        script.shutdown();

        assertTrue(stopping.getBoolean(script));
    }
}
