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
    static String lastSlayerNotice = null;
    static final String CURRENT_POSITION = "Current position";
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
    public boolean setAttackableNpcs(String slayerTask) {
        List<String> npcNames = Rs2Slayer.getSlayerMonsters();
        if (npcNames == null) {
            notifyOnce("AIO Fighter: could not read your slayer task yet, waiting before fighting.");
            return false;
        }
        // convert npcNames array to string, remove brackets
        String npcNamesString = Arrays.toString(npcNames.toArray()).replace("[", "").replace("]", "");
         AIOFighterPlugin.setAttackableNpcs(npcNamesString);
        if (npcNames.isEmpty()) {
            notifyOnce("AIO Fighter: no known monsters for slayer task " + slayerTask + ", so there is nothing to fight. Skip the task or turn off slayer mode.");
            return false;
        }
        return true;
    }

    // handle slayer task
    public void handleSlayerTask() {
        String slayerTask = Rs2Slayer.getSlayerTask();
         AIOFighterPlugin.setSlayerTask(slayerTask);
         AIOFighterPlugin.setRemainingSlayerKills(Rs2Slayer.getSlayerTaskSize());
        if (Rs2Slayer.hasSlayerTask()) {
            if (slayerTask == null) {
                notifyOnce("AIO Fighter: could not read your slayer task yet, waiting before fighting.");
                return;
            }
            if (!setAttackableNpcs(slayerTask)) {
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
                String slayerTaskLocationName;
                if (slayerTaskLocation != null) {
                    slayerTaskLocationName = monsterLocation.getLocationName();
                } else {
                    slayerTaskLocation = Rs2Player.getWorldLocation();
                    if (slayerTaskLocation == null) {
                        return;
                    }
                    slayerTaskLocationName = CURRENT_POSITION;
                    notifyOnce("AIO Fighter: no known location for slayer task " + slayerTask + ", fighting around your current position instead.");
                }
                log.info("Monster location: " + slayerTaskLocation);
                InventorySetupUtil.config = config;
                InventorySetupUtil.determineInventorySetup(Rs2Slayer.slayerTaskMonsterTarget);

                cachedMonsterLocation = slayerTaskLocation;
                cachedMonsterLocationName = slayerTaskLocationName;
                 AIOFighterPlugin.setSlayerLocationName(cachedMonsterLocationName);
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

    static void notifyOnce(String message) {
        if (message.equals(lastSlayerNotice)) {
            return;
        }
        lastSlayerNotice = message;
        Microbot.log(message);
    }

    public static void reset() {
        cachedMonsterLocation = null;
        cachedMonsterLocationName = null;
        lastSlayerNotice = null;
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
        lastSlayerNotice = null;
        super.shutdown();
    }
}
