package net.runelite.client.plugins.microbot.drorecorder;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ExternalPluginsChanged;
import net.runelite.client.plugins.PluginManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DroRecorderProfileActionsTest
{
    @Test
    void openOutputFolderWorksWhenPluginIsDisabledAndInstalled()
    {
        EventBus eventBus = new EventBus();
        AtomicInteger opened = new AtomicInteger();
        var actions = new DroRecorderPlugin.SettingsActions(eventBus, () -> true, () -> true, opened::incrementAndGet);
        eventBus.register(actions);

        var event = buttonEvent("previous-profile-uuid", "new-button-click-uuid");
        eventBus.post(event);

        assertEquals(1, opened.get(), "Open Output Folder must fire even while DroRecorderPlugin is stopped");
    }

    @Test
    void openOutputFolderDoesNotDoubleFireWhenPluginIsAlsoEnabled()
    {
        EventBus eventBus = new EventBus();
        DroRecorderPlugin recorder = new DroRecorderPlugin();
        PluginManager pm = mock(PluginManager.class);
        when(pm.getPlugins()).thenReturn(List.of(recorder));

        AtomicInteger opened = new AtomicInteger();
        var actions = new DroRecorderPlugin.SettingsActions(
            eventBus,
            () -> pm.getPlugins().contains(recorder),
            () -> true,
            opened::incrementAndGet);
        eventBus.register(actions);
        eventBus.register(recorder);

        eventBus.post(buttonEvent("uuid-1", "uuid-2"));

        assertEquals(1, opened.get(), "Open Output Folder must only fire once when plugin is enabled");
    }

    @Test
    void ignoresNullUnchangedProfileScopedAndNonEdtEvents()
    {
        EventBus eventBus = new EventBus();
        AtomicInteger opened = new AtomicInteger();
        AtomicBoolean edt = new AtomicBoolean(true);
        var actions = new DroRecorderPlugin.SettingsActions(eventBus, () -> true, edt::get, opened::incrementAndGet);
        eventBus.register(actions);

        // Unchanged
        eventBus.post(buttonEvent("same-uuid", "same-uuid"));
        // Reset unset (newValue == null)
        eventBus.post(buttonEvent("previous-uuid", null));
        // Startup default / Reset recreate (oldValue == null)
        eventBus.post(buttonEvent(null, "default-uuid"));
        // RSProfile-scoped config event
        var scoped = buttonEvent("uuid-1", "uuid-2");
        scoped.setProfile("rsprofile.abc");
        eventBus.post(scoped);
        // Non-EDT (e.g. background profile switch)
        edt.set(false);
        eventBus.post(buttonEvent("uuid-1", "uuid-2"));

        assertEquals(0, opened.get());
    }

    @Test
    void unregistersItselfWhenPluginIsRemoved()
    {
        EventBus eventBus = new EventBus();
        AtomicBoolean installed = new AtomicBoolean(true);
        AtomicInteger opened = new AtomicInteger();
        var actions = new DroRecorderPlugin.SettingsActions(eventBus, installed::get, () -> true, opened::incrementAndGet);
        eventBus.register(actions);

        installed.set(false);
        eventBus.post(new ExternalPluginsChanged());
        eventBus.post(buttonEvent("uuid-1", "uuid-2"));

        assertEquals(0, opened.get());
    }

    @Test
    void macOpensFolderDirectlyFirstThenFallsBackToDesktopRevealAndAppleScript(@TempDir Path dir)
    {
        List<List<String>> commands = new ArrayList<>();
        AtomicInteger desktopCalls = new AtomicInteger();

        boolean ok = DroRecorderPlugin.openFolder(
            dir.resolve("dro-recorder"),
            "Mac OS X",
            p -> desktopCalls.incrementAndGet(),
            (cmd, detached) ->
            {
                commands.add(cmd);
                return true;
            });

        assertTrue(ok);
        assertEquals(1, commands.size());
        assertEquals("/usr/bin/open", commands.get(0).get(0));
        assertEquals(2, commands.get(0).size(), "macOS should open the folder directly instead of -R parent reveal");
        assertEquals(0, desktopCalls.get());
    }

    @Test
    void windowsFallsBackToExplorerAndCmdWhenDesktopOpenThrows(@TempDir Path dir)
    {
        List<List<String>> commands = new ArrayList<>();
        List<Boolean> detachedFlags = new ArrayList<>();

        boolean ok = DroRecorderPlugin.openFolder(
            dir.resolve("dro-recorder"),
            "Windows 11",
            p -> { throw new IOException("Desktop open blocked"); },
            (cmd, detached) ->
            {
                commands.add(cmd);
                detachedFlags.add(detached);
                return "explorer.exe".equals(cmd.get(0));
            });

        assertTrue(ok);
        assertEquals(1, commands.size());
        assertEquals("explorer.exe", commands.get(0).get(0));
        assertTrue(detachedFlags.get(0), "Windows explorer.exe fallback must allow detached launch / exit code 1");
    }

    private static ConfigChanged buttonEvent(String oldValue, String newValue)
    {
        var event = new ConfigChanged();
        event.setGroup(DroRecorderConfig.GROUP);
        event.setKey("openOutputFolder");
        event.setOldValue(oldValue);
        event.setNewValue(newValue);
        return event;
    }
}
