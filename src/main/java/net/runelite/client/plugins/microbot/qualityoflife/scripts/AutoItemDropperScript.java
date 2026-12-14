package net.runelite.client.plugins.microbot.qualityoflife.scripts;

import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.qualityoflife.QoLConfig;
import net.runelite.client.plugins.microbot.util.inventory.InteractOrder;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class AutoItemDropperScript extends Script {

    public boolean run(QoLConfig config) {
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (config.autoDrop()) {
                    handleAutoDropItems(config);
                }
            } catch (Exception ex) {
                Microbot.logStackTrace(this.getClass().getSimpleName(), ex);
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
        return true;
    }

    public void shutdown() {
        super.shutdown();
    }

    private void handleAutoDropItems(QoLConfig config) {
        if (Rs2Inventory.isFull()) {
            List<String> itemsToDrop = parseItemNames(config.autoDropItems());
            if (itemsToDrop.isEmpty()) return;
            InteractOrder dropOrder = InteractOrder.RANDOM;
            Rs2Inventory.dropAll(dropFilter(itemsToDrop, config.excludeItems()), dropOrder);
        }
    }

    static Predicate<Rs2ItemModel> dropFilter(List<String> itemNames, boolean exclude) {
        if (exclude) {
            return x -> x.getName() != null && !itemNames.contains(x.getName().toLowerCase());
        }
        return x -> x.getName() != null && itemNames.contains(x.getName().toLowerCase());
    }

    static List<String> parseItemNames(String raw) {
        if (raw == null) return Collections.emptyList();
        return Arrays.stream(raw.toLowerCase().split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }
}
