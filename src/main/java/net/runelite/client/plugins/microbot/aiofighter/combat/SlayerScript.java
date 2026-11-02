package net.runelite.client.plugins.microbot.aiofighter.combat;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterConfig;
import net.runelite.client.plugins.microbot.aiofighter.AIOFighterPlugin;
import net.runelite.client.plugins.microbot.aiofighter.enums.State;
import net.runelite.client.plugins.microbot.aiofighter.model.InventorySetupUtil;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.npc.MonsterLocation;
import net.runelite.client.plugins.microbot.util.npc.Rs2NpcManager;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.skills.slayer.Rs2Slayer;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
@Slf4j
public class SlayerScript extends Script {

    static WorldPoint cachedMonsterLocation = null;
    static String cachedMonsterLocationName = null;
    static boolean unresolvedTaskWarned = false;
    static final String UNKNOWN_LOCATION_NAME = "Current position";
    AIOFighterConfig config;

    @SneakyThrows
    public boolean run(AIOFighterConfig config) {
        this.config = config;
        Microbot.enableAutoRunOn = false;
        Rs2NpcManager.loadJson();
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (!config.slayerMode()) return;


                handleSlayerTask();


            } catch (Exception ex) {
                log.error("Error: " + ex);
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
        return true;
    }


    // set attackableNpcs
    public boolean setAttackableNpcs() {
        List<String> npcNames = Rs2Slayer.getSlayerMonsters();
        if (npcNames == null) {
            if (!unresolvedTaskWarned) {
                Microbot.log("Could not resolve the current slayer task, waiting before fighting");
                unresolvedTaskWarned = true;
            }
            return false;
        }
        unresolvedTaskWarned = false;
        String npcNamesString = Arrays.toString(npcNames.toArray()).replace("[", "").replace("]", "");
         AIOFighterPlugin.setAttackableNpcs(npcNamesString);
        return true;
    }

    // handle slayer task
    public void handleSlayerTask() {
        String slayerTask = Rs2Slayer.getSlayerTask();
         AIOFighterPlugin.setSlayerTask(slayerTask);
         AIOFighterPlugin.setRemainingSlayerKills(Rs2Slayer.getSlayerTaskSize());
        if (Rs2Slayer.hasSlayerTask()) {
            if (!setAttackableNpcs()) {
                return;
            }
            if(Rs2Slayer.hasSlayerTaskWeakness()){
                 AIOFighterPlugin.setSlayerHasTaskWeakness(true);
                 AIOFighterPlugin.setSlayerTaskWeaknessItem(Rs2Slayer.getSlayerTaskWeaknessName());
                 AIOFighterPlugin.setSlayerTaskWeaknessThreshold(Rs2Slayer.getSlayerTaskWeaknessThreshold());
            }
            else {
                 AIOFighterPlugin.setSlayerHasTaskWeakness(false);
                 AIOFighterPlugin.setSlayerTaskWeaknessItem("");
                 AIOFighterPlugin.setSlayerTaskWeaknessThreshold(0);
            }
            if (cachedMonsterLocation == null) {
                MonsterLocation monsterLocation = Rs2Slayer.getSlayerTaskLocation(3, true);
                WorldPoint slayerTaskLocation = monsterLocation == null ? null : monsterLocation.getBestClusterCenter();
                if (slayerTaskLocation == null) {
                    WorldPoint playerLocation = Rs2Player.getWorldLocation();
                    if (playerLocation == null) {
                        return;
                    }
                    Microbot.log("No known location for slayer task " + slayerTask
                            + ", fighting task monsters within the attack radius of your current position");
                    cachedMonsterLocation = playerLocation;
                    cachedMonsterLocationName = UNKNOWN_LOCATION_NAME;
                    AIOFighterPlugin.setSlayerLocationName(cachedMonsterLocationName);
                } else {
                    log.info("Monster location: " + slayerTaskLocation);
                    InventorySetupUtil.config = config;
                    InventorySetupUtil.determineInventorySetup(Rs2Slayer.slayerTaskMonsterTarget);

                    cachedMonsterLocation = slayerTaskLocation;
                    cachedMonsterLocationName = monsterLocation.getLocationName();
                    AIOFighterPlugin.setSlayerLocationName(cachedMonsterLocationName);
                }
            }
            if (cachedMonsterLocation != null && config.centerLocation() != cachedMonsterLocation) {
                 AIOFighterPlugin.setCenter(cachedMonsterLocation);
            }

        }
        else {
            Microbot.log("No slayer task");
            reset();
            AIOFighterPlugin.setState(State.GETTING_TASK);
            if(Rs2Slayer.walkToSlayerMaster(config.slayerMaster())) {
                // Preserve legacy partial-name match (Rs2Npc.getNpc uses contains, not equals).
                // Single getName() fetch per NPC — each call is a client-thread invoke.
                final String masterName = config.slayerMaster().getName().toLowerCase();
                Rs2NpcModel npc = Microbot.getRs2NpcCache().query()
                        .where(n -> {
                            String name = n.getName();
                            return name != null && name.toLowerCase().contains(masterName);
                        })
                        .nearest();
                if(npc != null) {
                    npc.click("Assignment");
                    sleepUntil(Rs2Slayer::hasSlayerTask, 5000);
                }
            }
        }
    }

    public static void reset() {
        cachedMonsterLocation = null;
        cachedMonsterLocationName = null;
        unresolvedTaskWarned = false;
         AIOFighterPlugin.setSlayerLocationName("None");
         AIOFighterPlugin.setSlayerTask("None");
         AIOFighterPlugin.setSlayerHasTaskWeakness(false);
         AIOFighterPlugin.setSlayerTaskWeaknessItem("");
         AIOFighterPlugin.setSlayerTaskWeaknessThreshold(0);
         AIOFighterPlugin.resetLocation();
         AIOFighterPlugin.setAttackableNpcs("");
         Rs2Slayer.blacklistedSlayerMonsters = AIOFighterPlugin.getBlacklistedSlayerNpcs();
    }


    @Override
    public void shutdown() {
        cachedMonsterLocation = null;
        super.shutdown();
    }
}
