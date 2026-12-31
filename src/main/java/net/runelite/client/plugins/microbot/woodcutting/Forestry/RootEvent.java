package net.runelite.client.plugins.microbot.woodcutting.Forestry;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.BlockingEvent;
import net.runelite.client.plugins.microbot.BlockingEventPriority;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingPlugin;
import net.runelite.client.plugins.microbot.woodcutting.AutoWoodcuttingScript;
import net.runelite.client.plugins.microbot.woodcutting.enums.ForestryEvents;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import static net.runelite.client.plugins.microbot.util.Global.sleepUntil;
@Slf4j
public class RootEvent implements BlockingEvent {

    private static final int MAX_FAILED_CLICKS = 3;
    private static final int CHOP_START_TIMEOUT_MS = 5000;

    private final AutoWoodcuttingPlugin plugin;
    private volatile boolean gaveUp = false;
    LongSupplier nanoClock = System::nanoTime;

    public RootEvent(AutoWoodcuttingPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean validate() {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        if (playerLocation == null) return false;
        if (findRoot(playerLocation) == null) {
            gaveUp = false;
            return false;
        }
        return !gaveUp;
    }

    private Rs2TileObjectModel findRoot(WorldPoint center) {
        try{
            if (plugin == null || !Microbot.isPluginEnabled(plugin)) return null;
            if (Microbot.getClient() == null || !Microbot.isLoggedIn()) return null;
            var specialRoot = nearestRoot(ObjectID.GATHERING_EVENT_RISING_ROOTS_SPECIAL, center);
            var root = specialRoot != null ? specialRoot : nearestRoot(ObjectID.GATHERING_EVENT_RISING_ROOTS, center);
            return root != null && root.hasAction("Chop down") ? root : null;
        } catch (Exception e) {
            log.error("RootEvent: Exception while looking for roots", e);
            return null;
        }
    }

    private Rs2TileObjectModel nearestRoot(int id, WorldPoint center) {
        return plugin.rs2TileObjectCache.query()
                .where(x -> x.getId() == id)
                .within(center, AutoWoodcuttingScript.FORESTRY_DISTANCE)
                .nearest();
    }

    @Override
    public boolean execute() {
        var root = findRoot(Rs2Player.getWorldLocation());
        if (root == null || gaveUp) return true;
        WorldPoint eventLocation = root.getWorldLocation();

        Microbot.log("RootEvent: Executing Root event");
        plugin.currentForestryEvent = ForestryEvents.TREE_ROOT;
        Rs2Walker.setTarget(null); // stop walking, stop moving to bank for example
        int failedClicks = 0;
        while ((root = findRoot(eventLocation)) != null) {
            // Use special attack if available
            if ( Rs2Equipment.isWearing(ItemID.DRAGON_AXE) || Rs2Equipment.isWearing(ItemID.DRAGON_AXE_2H) || Rs2Equipment.isWearing(ItemID.CRYSTAL_AXE) ||
                    Rs2Equipment.isWearing(ItemID.CRYSTAL_AXE_2H) || Rs2Equipment.isWearing(ItemID.INFERNAL_AXE) ||
                    Rs2Equipment.isWearing(ItemID.TRAILBLAZER_AXE))
                Rs2Combat.setSpecState(true, 1000);

            WorldPoint locationBeforeClick = Rs2Player.getWorldLocation();
            Microbot.log("RootEvent: Interacting with root at " + root.getWorldLocation());
            root.click("Chop down");
            long waitStart = nanoClock.getAsLong();
            boolean chopped = waitForChoppingToFinish(eventLocation);
            boolean waitedFully = nanoClock.getAsLong() - waitStart >= TimeUnit.MILLISECONDS.toNanos(CHOP_START_TIMEOUT_MS);
            if (chopped || locationBeforeClick == null
                    || !locationBeforeClick.equals(Rs2Player.getWorldLocation())) {
                failedClicks = 0;
            } else if (waitedFully && ++failedClicks >= MAX_FAILED_CLICKS) {
                Microbot.log("RootEvent: Clicking the roots did nothing " + MAX_FAILED_CLICKS + " times, skipping this event and carrying on.");
                gaveUp = true;
                plugin.currentForestryEvent = ForestryEvents.NONE;
                return true;
            }
        }
        plugin.incrementForestryEventCompleted();
        return true;
    }

    private boolean waitForChoppingToFinish(WorldPoint eventLocation) {
        if (!sleepUntil(Rs2Player::isAnimating, CHOP_START_TIMEOUT_MS)) return false;
        sleepUntil(() -> !Rs2Player.isAnimating() || findRoot(eventLocation) == null, 40000);
        return true;
    }

    @Override
    public BlockingEventPriority priority() {
        return BlockingEventPriority.NORMAL;
    }
}
