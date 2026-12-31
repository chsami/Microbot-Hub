package net.runelite.client.plugins.microbot.woodcutting.Forestry;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.BlockingEvent;
import net.runelite.client.plugins.microbot.BlockingEventPriority;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingPlugin;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingScript;
import net.runelite.client.plugins.microbot.woodcutting.enums.ForestryEvents;
import org.slf4j.event.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static net.runelite.client.plugins.microbot.util.Global.sleepGaussian;
import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;

@Slf4j
public class RitualEvent implements BlockingEvent {

    private final AutoWoodcuttingPlugin plugin;

    public RitualEvent(AutoWoodcuttingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean validate() {
        return findDryad(Rs2Player.getWorldLocation()) != null;
    }

    private net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel findDryad(WorldPoint center) {
        try{
            if (plugin == null || !Microbot.isPluginEnabled(plugin)) return null;
            if (Microbot.getClient() == null || !Microbot.isLoggedIn()) return null;
            return Microbot.getRs2NpcCache().query()
                    .withId(NpcID.GATHERING_EVENT_ENCHANTED_RITUAL_DRYAD)
                    .within(center, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                    .nearest();
        } catch (Exception e) {
            log.error("RitualEvent: Exception while looking for the dryad", e);
            return null;
        }
    }

    @Override
    public boolean execute() {
        var dryad = findDryad(Rs2Player.getWorldLocation());
        if (dryad == null) return true;
        WorldPoint eventLocation = dryad.getWorldLocation();

        plugin.currentForestryEvent = ForestryEvents.RITUAL_CIRCLES;
        Rs2Walker.setTarget(null); // stop walking, stop moving to bank for example
        
        // ensure inventory space for potential petal garland (1/30 chance)
        if (!plugin.ensureInventorySpace(1)) {
            log.warn("Cannot make inventory space for ritual rewards, ending event.");
            return true;
        }
        
        while (findDryad(eventLocation) != null) {
            var targetCircle = this.solveCircles(circlesNear(eventLocation));
            if (targetCircle == null) {
                Microbot.log("RitualEvent: No target circle found, cannot proceed with the ritual.", Level.INFO);
                sleepGaussian(600, 150);
                continue; // If no target circle is found, we cannot proceed with the event
            }

            WorldPoint playerLocation = Rs2Player.getWorldLocation();
            if (playerLocation == null) {
                sleepUntil(() -> Rs2Player.getWorldLocation() != null, 1200);
                continue;
            }

            WorldPoint circleLocation = targetCircle.getWorldLocation();
            if (playerLocation.equals(circleLocation)) {
                //Microbot.log("RitualEvent: Already at the target circle, performing the ritual.", Level.INFO);
                sleepGaussian(600, 150);
                continue; // TODO find some condition to wait for here
            }

            // Move to the target circle
            Microbot.log("RitualEvent: Moving to the target circle to perform the ritual.", Level.INFO);
            Rs2Walker.walkFastCanvas(circleLocation);
            sleepUntil(() -> circleLocation.equals(Rs2Player.getWorldLocation()), 5000);
        }
        Microbot.log("RitualEvent: Finished executing the ritual event.", Level.INFO);
        plugin.incrementForestryEventCompleted();
        return true;
    }

    @Override
    public BlockingEventPriority priority() {
        return BlockingEventPriority.NORMAL;
    }

    private List<Rs2NpcModel> circlesNear(WorldPoint center) {
        return new ArrayList<>(plugin.ritualCircles).stream()
                .filter(circle -> {
                    WorldPoint location = circle.getWorldLocation();
                    return location != null && location.distanceTo(center) <= AutoWoodcuttingScript.FORESTRY_DISTANCE;
                })
                .collect(Collectors.toList());
    }

    private Rs2NpcModel solveCircles(List<Rs2NpcModel> ritualCircles) {
        if (ritualCircles.size() != 5) {
            return null;
        }

        int s = 0;
        for (Rs2NpcModel npc : ritualCircles) {
            int off = npc.getId() - NpcID.GATHERING_EVENT_ENCHANTED_RITUAL_A_1;
            int shape = off / 4;
            int color = off % 4;
            int id = (16 << shape) | (1 << color);
            s = s ^ id; // XOR operation
        }

        for (Rs2NpcModel npc : ritualCircles) {
            int off = npc.getId() - NpcID.GATHERING_EVENT_ENCHANTED_RITUAL_A_1;
            int shape = off / 4;
            int color = off % 4;
            int id = (16 << shape) | (1 << color);
            if ((id & s) == id) { // Bitwise AND
                return npc;
            }
        }

        return null;
    }
}
