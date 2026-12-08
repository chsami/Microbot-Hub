package net.runelite.client.plugins.microbot.accountstarter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Field;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayManager;
import org.junit.jupiter.api.Test;

class LifecycleAuditFixesTest {
    @Test
    void aFailedStartUpShutsTheScriptDown() throws Exception {
        AccountStarterPlugin plugin = new AccountStarterPlugin();
        AccountStarterScript script = mock(AccountStarterScript.class);
        OverlayManager overlays = mock(OverlayManager.class);
        IllegalStateException boom = new IllegalStateException("overlay");
        doThrow(boom).when(overlays).add(any(Overlay.class));
        set(plugin, "config", mock(AccountStarterConfig.class));
        set(plugin, "script", script);
        set(plugin, "itemManager", mock(ItemManager.class));
        set(plugin, "eventBus", mock(EventBus.class));
        set(plugin, "overlayManager", overlays);
        set(plugin, "overlay", mock(AccountStarterOverlay.class));

        assertSame(boom, assertThrows(IllegalStateException.class, plugin::startUp));
        verify(script).shutdown();
    }

    @Test
    void aStopIsAskedAgainEveryThirtySeconds() {
        assertFalse(AccountStarterScript.stopRetryDue(29_999, 0));
        assertTrue(AccountStarterScript.stopRetryDue(AccountStarterScript.STOP_RETRY_MS, 0));
    }

    @Test
    void autoRetaliateIsOnWhileTheVarpIsZero() {
        assertTrue(AccountStarterScript.retaliateOn(0));
        assertFalse(AccountStarterScript.retaliateOn(1));
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }
}
