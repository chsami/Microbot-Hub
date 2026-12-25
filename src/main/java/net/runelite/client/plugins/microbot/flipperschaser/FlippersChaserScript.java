package net.runelite.client.plugins.microbot.flipperschaser;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.NPC;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileitem.models.Rs2TileItemModel;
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
    static final long LOGOUT_TIMEOUT_MS = 120_000;
    static final long FLIPPERS_PICKUP_TIMEOUT_MS = 15_000;
    static final String MINIQUEST_MISSING_MESSAGE = "why would I want to explode it?";
    static final String MINIQUEST_MISSING_REASON = "Flippers Chaser stopped: finish the Skippy and the Mogres miniquest first, then start the plugin again.";
    static final String NO_EXPLOSIVES_REASON = "Flippers Chaser stopped: no Fishing explosives in your inventory. Buy some from a Slayer master and start the plugin again.";
    static final String NO_FOOD_REASON = "Flippers Chaser stopped: no food in your inventory. Bring food and start the plugin again.";
    static final String OUT_OF_FOOD_LOGGED_OUT_REASON = "Flippers Chaser stopped: ran out of food, so you were logged out to stay safe. Bring more food and start the plugin again.";
    static final String OUT_OF_FOOD_LOGOUT_FAILED_REASON = "Flippers Chaser stopped: ran out of food during a fight and could not log out. Check your character now.";
    static final String OUT_OF_FOOD_LOGOUT_FAILED_DISCORD = "ran out of food and could not log out - check the character now.";
    static final String FLIPPERS_PICKUP_FAILED_REASON = "Flippers Chaser stopped: Flippers dropped but could not be picked up. Pick them up from the ground now.";
    static final String FLIPPERS_PICKUP_FAILED_DISCORD = "got a Flippers drop but could not pick it up - pick it up from the ground now.";
    static final String FLIPPERS_TELEPORTED_REASON = "Flippers Chaser stopped: Flippers obtained! Teleported to your house.";
    static final String FLIPPERS_LOGGED_OUT_REASON = "Flippers Chaser stopped: Flippers obtained! Logged out (no house teleport tablet in inventory).";
    static final String FLIPPERS_TABLET_FAILED_LOGGED_OUT_REASON = "Flippers Chaser stopped: Flippers obtained! Logged out (the house teleport tablet could not be broken).";
    static final String FLIPPERS_LOGOUT_FAILED_REASON = "Flippers Chaser stopped: Flippers obtained, but could not log out. Check your character now.";
    static final String FLIPPERS_LOGOUT_FAILED_DISCORD = "obtained Flippers but could not log out - check the character now.";
    static final String WAITING_FOR_SPOT_STATUS = "Go to an Ominous Fishing Spot (Mudskipper Point)";
    static final String PICKING_UP_FLIPPERS_STATUS = "Picking up Flippers";

    private FlippersChaserPlugin plugin;
    private volatile boolean miniquestMissing;
    private boolean hadFood;
    private volatile boolean stopping;
    private volatile long logoutStartedAt;
    private long flippersDroppedAt;
    private String loggedOutReason;
    private String logoutFailedReason;
    private String logoutFailedDiscord;

    public boolean run(FlippersChaserPlugin plugin) {
        bind(plugin);
        miniquestMissing = false;
        hadFood = false;
        stopping = false;
        logoutStartedAt = 0;
        flippersDroppedAt = 0;
        Microbot.status = "Starting";
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (finishedLoggingOut()) return;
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

    long now() {
        return System.currentTimeMillis();
    }

    void onGameMessage(String message) {
        if (message != null && message.contains(MINIQUEST_MISSING_MESSAGE)) {
            miniquestMissing = true;
        }
    }

    boolean isLoggingOut() {
        return stopping || logoutStartedAt != 0;
    }

    boolean finishedLoggingOut() {
        if (stopping) return true;
        if (logoutStartedAt == 0 || Microbot.isLoggedIn()) return false;
        stop(loggedOutReason);
        return true;
    }

    void tick() {
        if (stopping) return;

        if (logoutStartedAt != 0) {
            keepLoggingOut();
            return;
        }

        if (plugin.isFlippersObtained()) {
            if (pickUpFlippers()) {
                leaveWithFlippers();
            }
            return;
        }

        if (miniquestMissing) {
            stop(MINIQUEST_MISSING_REASON);
            return;
        }

        if (Rs2Inventory.getInventoryFood().isEmpty()) {
            if (!hadFood) {
                stop(NO_FOOD_REASON);
                return;
            }
            plugin.handleFailure();
            startLogout(OUT_OF_FOOD_LOGGED_OUT_REASON, OUT_OF_FOOD_LOGOUT_FAILED_REASON, OUT_OF_FOOD_LOGOUT_FAILED_DISCORD);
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
            Microbot.status = WAITING_FOR_SPOT_STATUS;
            return false;
        }
        Microbot.status = "Throwing Fishing explosive";
        if (!Rs2Inventory.use(explosive)) return false;
        if (!sleepUntil(Rs2Inventory::isItemSelected, 1000)) return false;
        if (spot.click()) return true;
        Rs2Inventory.deselect();
        return false;
    }

    boolean pickUpFlippers() {
        if (Rs2Inventory.hasItem(ItemID.MUDSKIPPER_FLIPPERS)) return true;
        if (flippersDroppedAt == 0) flippersDroppedAt = now();
        boolean full = Rs2Inventory.isFull();
        if (now() - flippersDroppedAt > FLIPPERS_PICKUP_TIMEOUT_MS || (full && !Rs2Player.useFood())) {
            stopUrgently(FLIPPERS_PICKUP_FAILED_REASON, FLIPPERS_PICKUP_FAILED_DISCORD);
            return false;
        }
        Microbot.status = PICKING_UP_FLIPPERS_STATUS;
        if (full && !sleepUntil(() -> !Rs2Inventory.isFull(), 2000)) return false;
        Rs2TileItemModel flippers = Microbot.getRs2TileItemCache().query().withId(ItemID.MUDSKIPPER_FLIPPERS).nearest();
        if (flippers == null || !flippers.pickup()) return false;
        return sleepUntil(() -> Rs2Inventory.hasItem(ItemID.MUDSKIPPER_FLIPPERS), 5000);
    }

    private void leaveWithFlippers() {
        plugin.handleSuccess();
        boolean hasTablet = Rs2Inventory.hasItem(ItemID.POH_TABLET_TELEPORTTOHOUSE);
        if (hasTablet && plugin.teleportHome()) {
            stop(FLIPPERS_TELEPORTED_REASON);
            return;
        }
        plugin.logOut();
        startLogout(hasTablet ? FLIPPERS_TABLET_FAILED_LOGGED_OUT_REASON : FLIPPERS_LOGGED_OUT_REASON,
                FLIPPERS_LOGOUT_FAILED_REASON, FLIPPERS_LOGOUT_FAILED_DISCORD);
    }

    private void startLogout(String loggedOut, String failed, String failedDiscord) {
        loggedOutReason = loggedOut;
        logoutFailedReason = failed;
        logoutFailedDiscord = failedDiscord;
        logoutStartedAt = now();
        Microbot.status = "Logging out";
        sleepUntil(() -> !Microbot.isLoggedIn(), 3000);
    }

    private void keepLoggingOut() {
        if (now() - logoutStartedAt > LOGOUT_TIMEOUT_MS) {
            stopUrgently(logoutFailedReason, logoutFailedDiscord);
            return;
        }
        Rs2Player.drinkPrayerPotionAt(5);
        NPC mogre = plugin.getMogre();
        if (mogre != null) {
            fightMogre(mogre);
        }
        Microbot.status = "Logging out";
        plugin.logOut();
        sleepUntil(() -> !Microbot.isLoggedIn(), 3000);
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

    private void stopUrgently(String reason, String discordText) {
        stopping = true;
        Microbot.status = reason;
        Microbot.log(reason);
        plugin.notifyFailure(discordText);
        Microbot.showMessage(reason);
        plugin.stop();
    }
}
