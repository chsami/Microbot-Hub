package net.runelite.client.plugins.microbot.woodcutting.Forestry;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.BlockingEvent;
import net.runelite.client.plugins.microbot.BlockingEventPriority;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingPlugin;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingScript;
import net.runelite.client.plugins.microbot.woodcutting.enums.ForestryEvents;
import org.slf4j.event.Level;

@Slf4j
public class FoxEvent implements BlockingEvent {

    private final AutoWoodcuttingPlugin plugin;
    public FoxEvent(AutoWoodcuttingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean validate() {
        return findFox(Rs2Player.getWorldLocation()) != null;
    }

    private Rs2NpcModel findFox(WorldPoint center) {
        try{
            if (plugin == null || !Microbot.isPluginEnabled(plugin)) return null;
            if (Microbot.getClient() == null || !Microbot.isLoggedIn()) return null;
            return Microbot.getRs2NpcCache().query()
                    .withIds(NpcID.GATHERING_EVENT_POACHERS_FOX_OUTDOORS, NpcID.GATHERING_EVENT_POACHERS_FOX_INDOORS)
                    .within(center, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                    .nearest();
        } catch (Exception e) {
            log.error("FoxEvent: Exception while looking for the fox", e);
            return null;
        }
    }

    @Override
    public boolean execute() {
        var fox = findFox(Rs2Player.getWorldLocation());
        if (fox == null) return true;
        WorldPoint eventLocation = fox.getWorldLocation();

        Microbot.log("FoxEvent: Executing Fox event");
        plugin.currentForestryEvent = ForestryEvents.FOX_TRAP;
        Rs2Walker.setTarget(null); // stop walking
        
        // ensure inventory space for potential fox whistle (1/30 chance)
        if (!plugin.ensureInventorySpace(1)) {
            Microbot.log("FoxEvent: Cannot make inventory space for potential rewards, ending event.");
            return true;
        }
        
        while (findFox(eventLocation) != null) {
            var trap = Microbot.getRs2NpcCache().query().withId(NpcID.GATHERING_EVENT_POACHERS_TRAP)
                    .within(eventLocation, AutoWoodcuttingScript.FORESTRY_DISTANCE).nearest();
            if (trap == null) {
                continue; // If the trap is not found, we cannot proceed with the event
            }
            Microbot.log("FoxEvent: Interacting with the trap to disarm it.", Level.INFO);
            // Interact with the trap if it exists
            trap.click("Disarm");
            Rs2Player.waitForAnimation(1000);
        }
        Microbot.log("FoxEvent: Finished executing the Fox event.", Level.INFO);
        plugin.incrementForestryEventCompleted();
        return true;
    }

    @Override
    public BlockingEventPriority priority() {
        return BlockingEventPriority.NORMAL;
    }
}
