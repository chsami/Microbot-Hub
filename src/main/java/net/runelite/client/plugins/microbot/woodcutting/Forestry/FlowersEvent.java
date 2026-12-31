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

import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;
@Slf4j
public class FlowersEvent implements BlockingEvent {

    private final AutoWoodcuttingPlugin plugin;
    public FlowersEvent(AutoWoodcuttingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean validate() {
        return findFlower(Rs2Player.getWorldLocation()) != null;
    }

    private Rs2NpcModel findFlower(WorldPoint center) {
        try{
            if (plugin == null || !Microbot.isPluginEnabled(plugin)) return null;
            if (Microbot.getClient() == null || !Microbot.isLoggedIn()) return null;
            return Microbot.getRs2NpcCache().query()
                    .where(npc -> npc.getName() != null && isFloweringBush(npc.getId()))
                    .within(center, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                    .nearest();
        } catch (Exception e) {
            log.error("FlowersEvent: Exception while looking for flowers", e);
            return null;
        }
    }

    @Override
    public boolean execute() {
        var nearestFlower = findFlower(Rs2Player.getWorldLocation());
        if (nearestFlower == null) return true;
        WorldPoint eventLocation = nearestFlower.getWorldLocation();

        plugin.currentForestryEvent = ForestryEvents.FLOWERING_TREE;
        Rs2Walker.setTarget(null); // stop walking, stop moving to bank for example
        
        // ensure inventory space for strange pollen and fruits/seeds
        if (!plugin.ensureInventorySpace(3)) {
            log.warn("Cannot make enough inventory space for flowering tree rewards, ending event.");
            return true;
        }
        log.info("FlowersEvent: Executing Flowers event");
        while (findFlower(eventLocation) != null) {
            var flowers = Microbot.getRs2NpcCache().query()
                    .where(npc -> npc.getName() != null && isFloweringBush(npc.getId()))
                    .within(eventLocation, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                    .toList();
            
            if (flowers.isEmpty()) {
                break;
            }
            
            // find a flower that hasn't been pollinated yet
            var availableFlower = flowers.stream()
                .filter(flower -> flower.getAnimation() == -1)
                .findFirst()
                .orElse(null);
                
            if (availableFlower == null) {
                // all flowers are being worked on, wait a bit
                sleepUntil(() -> false, 1000);
                continue;
            }

            if (availableFlower.click("Tend-to")) {
                Rs2Player.waitForAnimation();
                sleepUntil(() -> !Rs2Player.isInteracting(), 8000);
            }
        }
        
        plugin.incrementForestryEventCompleted();
        return true;
    }

    @Override
    public BlockingEventPriority priority() {
        return BlockingEventPriority.NORMAL; // Set appropriate priority for this event
    }

    private static boolean isFloweringBush(int npcId)
    {
        return npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL01 ||
                npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL02 ||
                npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL03 ||
                npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL04 ||
                npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL05 ||
                npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL06 ||
                npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL07 ||
                npcId == NpcID.GATHERING_EVENT_FLOWERING_TREE_BUSH_COL08;
    }
}
