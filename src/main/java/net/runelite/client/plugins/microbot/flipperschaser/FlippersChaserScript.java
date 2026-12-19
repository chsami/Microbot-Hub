package net.runelite.client.plugins.microbot.flipperschaser;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.NPC;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;

import java.util.concurrent.TimeUnit;

@Slf4j
public class FlippersChaserScript extends Script {
    static final int[] FISHING_EXPLOSIVE_IDS = {
            ItemID.FISHING_EXPLOSIVE,
            ItemID.SLAYERGUIDE_FISHING_EXPLOSIVE
    };
    static final int[] OMINOUS_FISHING_SPOT_IDS = {
            ObjectID.OMINOUS_FISHING_SPOT_A,
            ObjectID.OMINOUS_FISHING_SPOT_B,
            ObjectID.OMINOUS_FISHING_SPOT_C
    };
    static final String MINIQUEST_MISSING_MESSAGE = "why would I want to explode it?";
    static final String MINIQUEST_MISSING_REASON = "Flippers Chaser stopped: finish the Skippy and the Mogres miniquest first, then start the plugin again.";
    static final String NO_EXPLOSIVES_REASON = "Flippers Chaser stopped: no Fishing explosives left. Buy more from a Slayer master and start the plugin again.";
    static final String NO_FOOD_REASON = "Flippers Chaser stopped: no food left in the inventory.";
    static final String FLIPPERS_OBTAINED_REASON = "Flippers Chaser stopped: Flippers obtained.";

    private FlippersChaserPlugin plugin;
    private volatile boolean miniquestMissing;
    private boolean hadFood;
    private boolean stopping;

    public boolean run(FlippersChaserPlugin plugin) {
        bind(plugin);
        miniquestMissing = false;
        hadFood = false;
        stopping = false;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!super.run()) return;
                tick();
            } catch (Exception ex) {
                log.warn("Flippers Chaser loop error", ex);
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    void bind(FlippersChaserPlugin plugin) {
        this.plugin = plugin;
    }

    void onGameMessage(String message) {
        if (message != null && message.contains(MINIQUEST_MISSING_MESSAGE)) {
            miniquestMissing = true;
        }
    }

    void tick() {
        if (stopping) return;

        if (plugin.isFlippersObtained()) {
            plugin.handleSuccess();
            stop(FLIPPERS_OBTAINED_REASON);
            return;
        }

        if (miniquestMissing) {
            stop(MINIQUEST_MISSING_REASON);
            return;
        }

        if (Rs2Inventory.getInventoryFood().isEmpty()) {
            if (hadFood) {
                plugin.handleFailure();
            }
            stop(NO_FOOD_REASON);
            return;
        }
        hadFood = true;

        Rs2Player.drinkPrayerPotionAt(5);
        Rs2Player.eatAt(20);

        NPC mogre = plugin.getMogre();
        if (mogre != null) {
            fightMogre(mogre);
            return;
        }

        Rs2ItemModel explosive = Rs2Inventory.get(FISHING_EXPLOSIVE_IDS);
        if (explosive == null) {
            stop(NO_EXPLOSIVES_REASON);
            return;
        }

        if (throwExplosive(explosive)) {
            sleepUntil(() -> plugin.getMogre() != null || miniquestMissing, 5000);
        }
    }

    boolean throwExplosive(Rs2ItemModel explosive) {
        Rs2TileObjectModel spot = Microbot.getRs2TileObjectCache().query().withIds(OMINOUS_FISHING_SPOT_IDS).nearest();
        if (spot == null) {
            Microbot.status = "Waiting for an Ominous Fishing Spot";
            return false;
        }
        Microbot.status = "Throwing Fishing explosive";
        if (!Rs2Inventory.use(explosive)) return false;
        if (!sleepUntil(Rs2Inventory::isItemSelected, 1000)) return false;
        if (spot.click()) return true;
        Rs2Inventory.deselect();
        return false;
    }

    private void fightMogre(NPC mogre) {
        Microbot.status = "Fighting Mogre";
        if (Rs2Player.hasPrayerPoints() && !Rs2Prayer.isPrayerActive(Rs2PrayerEnum.PROTECT_MELEE)) {
            Rs2Prayer.toggle(Rs2PrayerEnum.PROTECT_MELEE, true);
        }
        if (Rs2Player.isInteracting()) return;
        Rs2NpcModel target = Microbot.getRs2NpcCache().query().where(n -> mogre.equals(n.getNpc())).nearest();
        if (target != null && !target.isDead()) {
            target.click("Attack");
        }
    }

    private void stop(String reason) {
        stopping = true;
        Microbot.status = reason;
        Microbot.log(reason);
        Microbot.showMessage(reason, 8000);
        plugin.stop();
    }
}
