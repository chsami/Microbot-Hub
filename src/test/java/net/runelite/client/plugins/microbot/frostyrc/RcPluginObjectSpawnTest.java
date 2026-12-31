package net.runelite.client.plugins.microbot.frostyrc;

import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.ObjectComposition;
import net.runelite.api.events.GameObjectSpawned;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RcPluginObjectSpawnTest {

    @Test
    void objectWithoutActiveImpostorIsIgnored() throws Exception {
        Client client = mock(Client.class);
        GameObject object = mock(GameObject.class);
        ObjectComposition composition = mock(ObjectComposition.class);
        when(object.getId()).thenReturn(1);
        when(client.getObjectDefinition(1)).thenReturn(composition);
        when(composition.getImpostorIds()).thenReturn(new int[]{-1});
        when(composition.getImpostor()).thenReturn(null);
        RcPlugin plugin = new RcPlugin();
        Field field = RcPlugin.class.getDeclaredField("client");
        field.setAccessible(true);
        field.set(plugin, client);
        GameObjectSpawned event = new GameObjectSpawned();
        event.setGameObject(object);

        assertDoesNotThrow(() -> plugin.onGameObjectSpawned(event));

        assertNull(plugin.getPohPortal());
        assertNull(plugin.getPool());
    }
}
