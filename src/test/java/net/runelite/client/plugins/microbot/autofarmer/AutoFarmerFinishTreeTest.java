package net.runelite.client.plugins.microbot.autofarmer;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

public class AutoFarmerFinishTreeTest {
    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    public void captureLogs() {
        logger = (Logger) LoggerFactory.getLogger(AutoFarmerScript.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        AutoFarmerPlugin.status = null;
    }

    @AfterEach
    public void releaseLogs() {
        logger.detachAppender(appender);
        AutoFarmerPlugin.status = null;
    }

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

    @Test
    public void actionAfterPluginStopLeavesNoErrorInLog() throws Exception {
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), mock(AutoFarmerConfig.class));
        script.shutdown();

        Method pauseBeforeAction = AutoFarmerScript.class.getDeclaredMethod("pauseBeforeAction");
        pauseBeforeAction.setAccessible(true);
        InvocationTargetException thrown = assertThrows(InvocationTargetException.class, () -> pauseBeforeAction.invoke(script));

        handleLoopFailure(script, thrown.getCause());

        assertTrue(appender.list.stream().noneMatch(event -> event.getLevel() == Level.ERROR));
        assertNull(AutoFarmerPlugin.status);
    }

    @Test
    public void loopFailureWhileRunningIsReported() throws Exception {
        AutoFarmerScript script = new AutoFarmerScript(mock(AutoFarmerPlugin.class), mock(AutoFarmerConfig.class));

        handleLoopFailure(script, new IllegalArgumentException("bad patch"));

        assertTrue(appender.list.stream().anyMatch(event -> event.getLevel() == Level.ERROR));
        assertEquals("Error: IllegalArgumentException; see client log", AutoFarmerPlugin.status);
    }

    private static void handleLoopFailure(AutoFarmerScript script, Throwable failure) throws Exception {
        Method handleLoopFailure = AutoFarmerScript.class.getDeclaredMethod("handleLoopFailure", Throwable.class);
        handleLoopFailure.setAccessible(true);
        handleLoopFailure.invoke(script, failure);
    }
}
