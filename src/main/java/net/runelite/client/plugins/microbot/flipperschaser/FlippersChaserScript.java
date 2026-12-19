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
    static final long LOGOUT_TIMEOUT_MS = 120_000;
    static final String MINIQUEST_MISSING_MESSAGE = "why would I want to explode it?";
    static final String MINIQUEST_MISSING_REASON = "Flippers Chaser stopped: finish the Skippy and the Mogres miniquest first, then start the plugin again.";
    static final String NO_EXPLOSIVES_REASON = "Flippers Chaser stopped: no Fishing explosives left. Buy more from a Slayer master and start the plugin again.";
    static final String NO_FOOD_REASON = "Flippers Chaser stopped: no food in your inventory. Bring food and start the plugin again.";
    static final String OUT_OF_FOOD_LOGGED_OUT_REASON = "Flippers Chaser stopped: ran out of food, so you were logged out to stay safe. Bring more food and start the plugin again.";
    static final String OUT_OF_FOOD_LOGOUT_FAILED_REASON = "Flippers Chaser stopped: ran out of food during a fight and could not log out. Check your character now.";
    static final String FLIPPERS_TELEPORTED_REASON = "Flippers Chaser stopped: Flippers obtained! Teleported to your house.";
    static final String FLIPPERS_LOGGED_OUT_REASON = "Flippers Chaser stopped: Flippers obtained! Logged out (no house teleport tablet in inventory).";
    static final String FLIPPERS_LOGOUT_FAILED_REASON = "Flippers Chaser stopped: Flippers obtained, but could not log out. Check your character now.";
    static final String WAITING_FOR_SPOT_STATUS = "Waiting for an Ominous Fishing Spot - stand next to one at Mudskipper Point";

    private FlippersChaserPlugin plugin;
    private volatile boolean miniquestMissing;
    private boolean hadFood;
    private volatile boolean stopping;
    private long logoutStartedAt;
    private String loggedOutReason;
    private String logoutFailedReason;

    public boolean run(FlippersChaserPlugin plugin) {
        bind(plugin);
        miniquestMissing = false;
        hadFood = false;
        stopping = false;
        logoutStartedAt = 0;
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
            if (plugin.handleSuccess()) {
                stop(FLIPPERS_TELEPORTED_REASON);
                return;
            }
            plugin.logOut();
            startLogout(FLIPPERS_LOGGED_OUT_REASON, FLIPPERS_LOGOUT_FAILED_REASON);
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
            startLogout(OUT_OF_FOOD_LOGGED_OUT_REASON, OUT_OF_FOOD_LOGOUT_FAILED_REASON);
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

    private void startLogout(String loggedOut, String failed) {
        loggedOutReason = loggedOut;
        logoutFailedReason = failed;
        logoutStartedAt = now();
        Microbot.status = "Logging out";
        sleepUntil(() -> !Microbot.isLoggedIn(), 3000);
    }

    private void keepLoggingOut() {
        if (now() - logoutStartedAt > LOGOUT_TIMEOUT_MS) {
            stop(logoutFailedReason);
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
}
