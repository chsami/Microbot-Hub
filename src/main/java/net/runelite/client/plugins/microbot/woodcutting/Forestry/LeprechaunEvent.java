package net.runelite.client.plugins.microbot.woodcutting.Forestry;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.BlockingEvent;
import net.runelite.client.plugins.microbot.BlockingEventPriority;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingPlugin;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingScript;
import net.runelite.client.plugins.microbot.woodcutting.enums.ForestryEvents;
import org.slf4j.event.Level;

import static net.runelite.client.plugins.microbot.util.Global.sleepGaussian;
@Slf4j
public class LeprechaunEvent implements BlockingEvent {

    private final AutoWoodcuttingPlugin plugin;

    public LeprechaunEvent(AutoWoodcuttingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean validate() {
        return findLeprechaun(Rs2Player.getWorldLocation()) != null;
    }

    private Rs2NpcModel findLeprechaun(WorldPoint center) {
        try{
            if (plugin == null || !Microbot.isPluginEnabled(plugin)) return null;
            if (Microbot.getClient() == null || !Microbot.isLoggedIn()) return null;
            return Microbot.getRs2NpcCache().query()
                    .withId(NpcID.GATHERING_EVENT_WOODCUTTING_LEPRECHAUN)
                    .within(center, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                    .nearest();
        } catch (Exception e) {
            log.error("LeprechaunEvent: Exception while looking for the leprechaun", e);
            return null;
        }
    }

    @Override
    public boolean execute() {
        var leprechaun = findLeprechaun(Rs2Player.getWorldLocation());
        if (leprechaun == null) return true;
        WorldPoint eventLocation = leprechaun.getWorldLocation();

        Microbot.log("LeprechaunEvent: Executing Leprechaun event");
        plugin.currentForestryEvent = ForestryEvents.RAINBOW;
        Rs2Walker.setTarget(null); // stop walking, stop moving to bank for example
        while (findLeprechaun(eventLocation) != null) {
            log.info("LeprechaunEvent: Leprechaun event still valid, continuing execution get opbject");
            var endOfRainbow = Microbot.getRs2TileObjectCache().query().withId(ObjectID.GATHERING_EVENT_WOODCUTTING_LEPRECHAUN_RAINBOW)
                    .within(eventLocation, AutoWoodcuttingScript.FORESTRY_DISTANCE).nearest();
            if (endOfRainbow == null) {
                log.warn("LeprechaunEvent: End of the rainbow not found, retrying...");
                sleepGaussian(900, 300);
                continue; // If the end of the rainbow is not found, we cannot proceed with the event
            }
            // Move to the end of the rainbow
            var location = endOfRainbow.getWorldLocation();
            WorldPoint playerLocation = Rs2Player.getWorldLocation();
            if (playerLocation == null) {
                Global.sleepUntil(() -> Rs2Player.getWorldLocation() != null, 1200);
                continue;
            }
            if (!playerLocation.equals(location)) {
                Microbot.log("LeprechaunEvent: Walking to the end of the rainbow at " + location, Level.INFO);
                Rs2Walker.walkFastCanvas(location);
                Global.sleepUntil(() -> location.equals(Rs2Player.getWorldLocation()), 5000);
            }
        }
        plugin.incrementForestryEventCompleted();
        return true;

        //TODO: Implement interaction with the leprechaun for banking
    }

    @Override
    public BlockingEventPriority priority() {
        return BlockingEventPriority.NORMAL;
    }
}
