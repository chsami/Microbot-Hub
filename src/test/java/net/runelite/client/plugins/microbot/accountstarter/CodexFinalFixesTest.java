package net.runelite.client.plugins.microbot.accountstarter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.lang.reflect.Field;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayManager;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** Capped stop shares the plugin's cleanup, once; an old run's retaliate restore yields to any live Account Starter. */
class CodexFinalFixesTest {
    @Test
    void cleanUpRunsOnceInShutDownOrder() throws Exception {
        AccountStarterPlugin plugin = new AccountStarterPlugin();
        AccountStarterScript script = mock(AccountStarterScript.class);
        EventBus bus = mock(EventBus.class);
        OverlayManager overlays = mock(OverlayManager.class);
        AccountStarterOverlay overlay = mock(AccountStarterOverlay.class);
        set(plugin, "script", script);
        set(plugin, "eventBus", bus);
        set(plugin, "overlayManager", overlays);
        set(plugin, "overlay", overlay);
        set(plugin, "tickSubscriber", mock(EventBus.Subscriber.class));
        ((AtomicBoolean) get(plugin, "started")).set(true);

        plugin.cleanUp(); // the capped-stop path
        plugin.shutDown(); // the plugin manager catching up later
        plugin.cleanUp();

        InOrder order = inOrder(bus, overlays, script);
        order.verify(bus).unregister(any(EventBus.Subscriber.class));
        order.verify(overlays).remove(overlay);
        order.verify(script).shutdown();
        verify(script, times(1)).shutdown();
        verify(overlays, times(1)).remove(any(Overlay.class));
    }

    @Test
    void neverStartedMeansNothingToCleanUp() throws Exception {
        AccountStarterPlugin plugin = new AccountStarterPlugin();
        AccountStarterScript script = mock(AccountStarterScript.class);
        set(plugin, "script", script);
        plugin.shutDown();
        verify(script, times(0)).shutdown();
    }

    @Test
    void retaliateRestoreYieldsToAnotherLiveAccountStarter() {
        Plugin self = new AccountStarterPlugin();
        Plugin other = new AccountStarterPlugin();
        Plugin unrelated = mock(Plugin.class);
        assertTrue(AccountStarterScript.anotherRunLive(List.of(self, other, unrelated), self, p -> true));
        assertFalse(AccountStarterScript.anotherRunLive(List.of(self, other), self, p -> p == self), "other is off");
        assertFalse(AccountStarterScript.anotherRunLive(List.of(self, unrelated), self, p -> true), "only ourselves and others");
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static Object get(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }
}
