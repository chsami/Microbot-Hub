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

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;

@Slf4j
public class EntlingsEvent implements BlockingEvent {

    private final AutoWoodcuttingPlugin plugin;
    public EntlingsEvent(AutoWoodcuttingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean validate() {
        return findEntling(Rs2Player.getWorldLocation()) != null;
    }

    private Rs2NpcModel findEntling(WorldPoint center) {
        try{
            if (plugin == null || !Microbot.isPluginEnabled(plugin)) return null;
            if (Microbot.getClient() == null || !Microbot.isLoggedIn()) return null;
            return Microbot.getRs2NpcCache().query()
                    .where(npc -> npc.getId() == NpcID.GATHERING_EVENT_ENTLINGS_NPC_01)
                    .within(center, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                    .nearest();
        } catch (Exception e) {
            log.error("EntlingsEvent: Exception while looking for entlings", e);
            return null;
        }
    }

    @Override
    public boolean execute() {
        var nearestEntling = findEntling(Rs2Player.getWorldLocation());
        if (nearestEntling == null) return true;
        WorldPoint eventLocation = nearestEntling.getWorldLocation();

        Microbot.log("EntlingsEvent: Starting Entlings event execution");
        plugin.currentForestryEvent = ForestryEvents.ENTLING;
        Rs2Walker.setTarget(null); // stop walking, stop moving to bank for example
        
        // ensure inventory space for tree leaves and potential egg nest (20% chance)
        if (!plugin.ensureInventorySpace(2)) {
            Microbot.log("EntlingsEvent: Cannot make enough inventory space, ending event.");
            return true;
        }
        
        while (findEntling(eventLocation) != null) {
            WorldPoint playerLocation = Rs2Player.getWorldLocation();
            if (playerLocation == null) {
                sleepUntil(() -> Rs2Player.getWorldLocation() != null, 1200);
                continue;
            }
            var entlings = sortByDistance(Microbot.getRs2NpcCache().query()
                    .where(npc -> npc.getId() == NpcID.GATHERING_EVENT_ENTLINGS_NPC_01)
                    .within(eventLocation, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                    .toList(), playerLocation);

            for (Rs2NpcModel entling : entlings) {
                String request = entling.getOverheadText();
                String action;

                if (request == null || request.isEmpty()) {
                    continue; // Skip if no overhead text is present
                }
                switch (request) {
                    case "Breezy at the back!":
                    case "Short back and sides!":
                        action = "Prune-back";
                        break;
                    case "A leafy mullet!":
                    case "Short on top!":
                        action = "Prune-top";
                        break;
                    default:
                        continue;
                }

                Microbot.log("EntlingsEvent: Interacting with entling: with action: " + action);
                entling.click(action);
                Rs2Player.waitForAnimation(1000); // Wait for the pruning animation to finish
            }
        }
        Microbot.log("EntlingsEvent: Ending event execution");
        plugin.incrementForestryEventCompleted();
        return true;
    }

    static List<Rs2NpcModel> sortByDistance(List<Rs2NpcModel> entlings, WorldPoint playerLocation) {
        return entlings.stream()
                .filter(e -> e.getWorldLocation() != null)
                .sorted(Comparator.comparingInt(e -> e.getWorldLocation().distanceTo(playerLocation)))
                .collect(Collectors.toList());
    }

    @Override
    public BlockingEventPriority priority() {
        return BlockingEventPriority.NORMAL;
    }
}
