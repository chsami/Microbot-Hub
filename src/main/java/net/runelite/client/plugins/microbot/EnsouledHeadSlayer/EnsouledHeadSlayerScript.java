package net.runelite.client.plugins.microbot.EnsouledHeadSlayer;

import net.runelite.api.Skill;
import net.runelite.api.Varbits;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.item.Rs2EnsouledHead;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Spell;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.slf4j.event.Level;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static net.runelite.client.plugins.microbot.EnsouledHeadSlayer.EnsouledHeadSlayerScript.*;
import static net.runelite.client.plugins.microbot.util.antiban.enums.ActivityIntensity.MODERATE;

public class EnsouledHeadSlayerScript extends Script {
    public static final int ENSOULED_GROUND_GRAPHICS = 1290;
    public EnsouledHeadSlayerStatus BOT_STATE = EnsouledHeadSlayerStatus.BANKING;
    public final WorldPoint ALTAR_LOCATION = new WorldPoint(1711, 3882, 0);
    private Rs2InventorySetup inventorySetup = null;
    private final WorldArea SUMMON_AREA = new WorldArea(ALTAR_LOCATION, 40, 40);
    private boolean firstRun = true;
    private static final long REANIMATION_TIMEOUT_MS = 30_000;
    private static final int ALTAR_TILE_RADIUS = 5;
    private static final int REACHABLE_TILE_DISTANCE = 20;
    long lastReanimationAt = 0;
    volatile boolean noRoomToReanimate = false;
    private final Set<WorldPoint> tilesWithoutRoom = new HashSet<>();

    {
        Microbot.enableAutoRunOn = false;
        Rs2Antiban.resetAntibanSettings();
        Rs2AntibanSettings.usePlayStyle = true;
        Rs2AntibanSettings.simulateFatigue = false;
        Rs2AntibanSettings.simulateAttentionSpan = true;
        Rs2AntibanSettings.behavioralVariability = true;
        Rs2AntibanSettings.nonLinearIntervals = true;
        Rs2AntibanSettings.dynamicActivity = true;
        Rs2AntibanSettings.profileSwitching = true;
        Rs2AntibanSettings.naturalMouse = true;
        Rs2AntibanSettings.simulateMistakes = true;
        Rs2AntibanSettings.moveMouseOffScreen = true;
        Rs2AntibanSettings.moveMouseRandomly = true;
        Rs2AntibanSettings.moveMouseRandomlyChance = 0.04;
        Rs2Antiban.setActivityIntensity(MODERATE);
    }

    public boolean run(EnsouledHeadSlayerConfig config) {
        BOT_STATE = config.startingState();
        noRoomToReanimate = false;
        tilesWithoutRoom.clear();
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!super.run()) return;
                if (!Microbot.isLoggedIn()) return;
                if (config.useInventorySetup()) {
                    if (config.inventorySetup() == null) {
                        Microbot.log("Inventory setup is null, please select an inventory setup. If one is already selected, please reselect it.");
                        return;
                    } else {
                        inventorySetup = new Rs2InventorySetup(config.inventorySetup(), mainScheduledFuture);
                    }
                }
                switch (BOT_STATE) {
                    case BANKING:
                        if (handleBanking(config)) {
                            if (!sleepUntil(() -> Rs2Inventory.count("Ensouled") > 0, 3000)) {
                                Microbot.log("No ensouled heads found in inventory, stopping script.");
                                shutdown();
                                return;
                            }
                            BOT_STATE = EnsouledHeadSlayerStatus.WALKING_TO_ALTAR;
                        }
                    case WALKING_TO_ALTAR:
                        if (Rs2Walker.walkTo(ALTAR_LOCATION)) {
                            BOT_STATE = EnsouledHeadSlayerStatus.REANIMATING;
                        }
                        break;
                    case REANIMATING:
                        handleReanimatingAndKilling(config);
                        break;
                }
            } catch (Exception ex) {
                System.out.println("Exception message: " + ex.getMessage());
                ex.printStackTrace();
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    void handleReanimatingAndKilling(EnsouledHeadSlayerConfig config) {
        if (Rs2Player.getHealthPercentage() < 50) {
            Rs2Player.eatAt(50);
        }
    /*
		0 = Standard
		1 = Ancient
		2 = Lunar
		3 = Arceuus
		4 = NONE
	*/
        if (Microbot.getVarbitValue(Varbits.SPELLBOOK) != 3) {
            Microbot.log("On wrong spellbook, switching to Arceuus...");
            Microbot.getClientThread().invoke(() -> Microbot.getRs2NpcCache().query().withName("Tyss").interact("Spellbook"));
        }
        Rs2Combat.enableAutoRetialiate();
        var ensouledHead = Rs2Inventory.count("ensouled");
        if (isFightingReanimated()) {
            lastReanimationAt = 0;
        }
        if (ensouledHead == 0 && !isAwaitingReanimation() && !isInFight()) {
            if (sleepUntil(this::isInFight, Rs2Random.between(1600, 2400))) {
                return;
            }
            Microbot.log("No ensouled heads found in inventory, banking...");
            BOT_STATE = EnsouledHeadSlayerStatus.BANKING;
            return;
        }
        if (Rs2Inventory.count(config.food().getName()) < 1 && Microbot.getClient().getBoostedSkillLevel(Skill.HITPOINTS) < Microbot.getClient().getRealSkillLevel(Skill.HITPOINTS) / 2) {
            ;
            Microbot.log("Not enough food & below half health, banking...");
            BOT_STATE = EnsouledHeadSlayerStatus.BANKING;
            return;
        }
        if (Rs2Player.getInteracting() != null) {
            return;
        }

        var enemy = findReanimatedEnemy();
        if (enemy == null && Rs2Player.getInteracting() == null && Microbot.getRs2TileObjectCache().query().withId(ENSOULED_GROUND_GRAPHICS).nearest() == null) {
            var ensouledHeadItem = Rs2Inventory.get("ensouled");
            var spell = ensouledHeadItem == null ? null : headForName(ensouledHeadItem.getName());
            if (spell != null) {
                if (!spell.hasRequirements()) {
                    if (spell.getMagicSpell().hasRequiredSpellbook()) {
                        Microbot.log("Missing runes or Magic level " + spell.getMagicLevelRequirement() + " to reanimate " + spell.getName() + ", stopping script.");
                        shutdown();
                    }
                    return;
                }
                if (leaveTileWithoutRoom(spell.getName())) {
                    return;
                }
                Rs2Magic.cast(spell.getMagicSpell());
                sleepUntil(() -> Rs2Tab.getCurrentTab() == InterfaceTab.INVENTORY, 1000);
                Rs2Inventory.interact(ensouledHeadItem);
                lastReanimationAt = System.currentTimeMillis();
                sleepUntil(() -> noRoomToReanimate || Microbot.getRs2TileObjectCache().query().withId(ENSOULED_GROUND_GRAPHICS).nearest() != null, 4000);
                if (noRoomToReanimate) {
                    leaveTileWithoutRoom(spell.getName());
                    return;
                }
                sleepUntil(() -> Microbot.getRs2TileObjectCache().query().withId(ENSOULED_GROUND_GRAPHICS).nearest() == null, 4000);
                if (sleepUntil(this::isFightingReanimated, Rs2Random.between(3500, 4500))) {
                    lastReanimationAt = 0;
                }
            }
        } else if (enemy != null) {
            enemy.click("Attack");
        }
    }

    private boolean leaveTileWithoutRoom(String headName) {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        boolean refused = noRoomToReanimate;
        if (refused) {
            noRoomToReanimate = false;
            lastReanimationAt = 0;
            tilesWithoutRoom.add(playerLocation);
        }
        if (!tilesWithoutRoom.contains(playerLocation)) {
            return false;
        }
        WorldPoint tile = nextReanimationTile(playerLocation);
        if (tile == null) {
            Microbot.log("No room to reanimate " + headName + " on any tile near the Dark Altar. Trying them all again."
                    + " If this keeps happening, stop the script, stand in a more open spot, set 'Override starting state' to Reanimating"
                    + " and start again, or pick a smaller head under 'Ensouled head'.", Level.WARN);
            tilesWithoutRoom.clear();
            Rs2Walker.walkTo(ALTAR_LOCATION, 0);
            return true;
        }
        if (refused) {
            Microbot.log("No room to reanimate here, trying another tile near the altar.");
        }
        if (Rs2Walker.walkWithState(tile, 0) == WalkerState.UNREACHABLE) {
            Microbot.log("Could not reach that tile, trying the next one.");
            tilesWithoutRoom.add(tile);
        }
        return true;
    }

    private WorldPoint nextReanimationTile(WorldPoint playerLocation) {
        return Rs2Tile.getReachableTilesFromTile(playerLocation, REACHABLE_TILE_DISTANCE).entrySet().stream()
                .filter(e -> e.getKey().distanceTo(ALTAR_LOCATION) <= ALTAR_TILE_RADIUS && !tilesWithoutRoom.contains(e.getKey()))
                .min(Comparator.<Map.Entry<WorldPoint, Integer>>comparingInt(e -> e.getKey().distanceTo(ALTAR_LOCATION))
                        .thenComparingInt(Map.Entry::getValue))
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private Rs2NpcModel findReanimatedEnemy() {
        return Microbot.getRs2NpcCache().query()
                .where(n -> isReanimated(n.getName()) && n.isInteractingWithPlayer() && !n.getNpc().isDead())
                .first();
    }

    private boolean isFightingReanimated() {
        var target = Rs2Player.getInteracting();
        return (target != null && isReanimated(target.getName())) || findReanimatedEnemy() != null;
    }

    private boolean isInFight() {
        return Rs2Combat.inCombat() || Rs2Player.getInteracting() != null || findReanimatedEnemy() != null;
    }

    private boolean isAwaitingReanimation() {
        return System.currentTimeMillis() - lastReanimationAt < REANIMATION_TIMEOUT_MS;
    }

    private static boolean isReanimated(String name) {
        return name != null && name.contains("Reanimated");
    }

    private int attempts = 0;

    private boolean handleBanking(EnsouledHeadSlayerConfig config) {
        // If first run, walk to any bank to prepare. If using a particular inventory setup, always use shortest path
        if (firstRun || config.useInventorySetup()) {
            Rs2Bank.walkToBank();
            firstRun = false;
        } else {
            Rs2Bank.walkToBank(BankLocation.WINTERTODT);
        }
        if (!Rs2Bank.openBank()) {
            return false;
        }
        if (Rs2Bank.count("Ensouled") < 1) {
            Microbot.log("No ensouled heads found in bank, stopping script.");
            shutdown();
            return false;
        }
        if (Rs2Inventory.emptySlotCount() < 28) {
            Rs2Bank.depositAll();
        }
        if (!useInventorySetup(config)) return false;
        if (!config.useInventorySetup()) {
            if (!getRunesAndEnsouledHeads(config)) {
                Microbot.log("Failed to withdraw runes or ensouled heads");
            }
            var foodAmount = config.foodAmount() - Rs2Inventory.count(config.food().getId());
            if (foodAmount > 0) {
                Microbot.log("Withdrawing " + foodAmount + " " + config.food().getName() + " from bank");
                Rs2Bank.withdrawX(config.food().getId(), foodAmount);
            }

            Rs2Bank.closeBank();
        }

        return true;
    }

    private boolean getRunesAndEnsouledHeads(EnsouledHeadSlayerConfig config) {
        if (config.ensouledHeads().getName().equals("All")) {
            Map<Integer, Integer> headCounts = new HashMap<>();
            for (var item : Rs2Bank.bankItems()) {
                if (item != null && item.getName() != null && item.getName().toLowerCase().contains("ensouled")) {
                    headCounts.put(item.getId(), headCounts.getOrDefault(item.getId(), 0) + item.getQuantity());
                }
            }
            if (headCounts.isEmpty()) {
                Microbot.log("No ensouled heads found in bank");
                return false;
            }
            int highestId = -1, highestCount = 0;
            for (Map.Entry<Integer, Integer> entry : headCounts.entrySet()) {
                if (entry.getValue() > highestCount) {
                    highestId = entry.getKey();
                    highestCount = entry.getValue();
                }
            }
            Rs2EnsouledHead primaryHead = null;
            for (Rs2EnsouledHead head : Rs2EnsouledHead.values()) {
                if (head.getItemId() == highestId) {
                    primaryHead = head;
                    break;
                }
            }
            if (primaryHead == null) {
                Microbot.log("Could not identify ensouled head type");
                return false;
            }

            extractRunes(config, primaryHead);
            int availableSlots = Rs2Inventory.emptySlotCount() - config.foodAmount();
            if (availableSlots <= 0) {
                Microbot.log("Not enough inventory space");
                return false;
            }
            Rs2Bank.withdrawX(primaryHead.getItemId(), availableSlots);
            int remainingSlots = Rs2Inventory.emptySlotCount();
            Spell requiredSpell = primaryHead.getMagicSpell();
            if (remainingSlots > 0) {
                for (Rs2EnsouledHead otherHead : Rs2EnsouledHead.values()) {
                    if (otherHead != primaryHead && otherHead.getMagicSpell() == requiredSpell) {
                        int count = headCounts.getOrDefault(otherHead.getItemId(), 0);
                        if (count > 0) {
                            int otherWithdraw = Math.min(count, remainingSlots);
                            Rs2Bank.withdrawX(otherHead.getItemId(), otherWithdraw);
                            remainingSlots -= otherWithdraw;
                            if (remainingSlots == 0) break;
                        }
                    }
                }
            }
        } else {
            Rs2EnsouledHead selectedHead = config.ensouledHeads();
            extractRunes(config, selectedHead);

            int headCount = Rs2Bank.count(selectedHead.getItemId());
            if (headCount == 0) {
                Microbot.log("No " + selectedHead.getName() + " found in bank");
                return false;
            }
            var headsToWithdraw = Rs2Inventory.emptySlotCount() - config.foodAmount();
            Microbot.log("Withdrawing " + headsToWithdraw + " " + selectedHead.getName() + " from bank");
            Rs2Bank.withdrawX(selectedHead.getName(), headsToWithdraw);
        }
        return true;
    }

    private void extractRunes(EnsouledHeadSlayerConfig config, Rs2EnsouledHead selectedHead) {
        withdrawRunesForSpell(selectedHead.getMagicSpell());
        if (config.useGamesNecklaceForBanking() && Rs2Inventory.count("Games necklace") < 1) {
            Rs2Bank.withdrawX("Games necklace", 1);
            sleep(600, 800);
        }
        if (config.useArcheusLibraryTeleport() && Rs2Inventory.count("earth rune") < 2 && Rs2Inventory.count("law rune") < 1) {
            Rs2Bank.withdrawX("earth rune", Rs2Random.between(4, 10));
            sleep(600, 800);
            Rs2Bank.withdrawX("law rune", Rs2Random.between(4, 10));
            sleep(600, 800);
        }
    }

    void withdrawRunesForSpell(Spell spell) {
        if (spell == null) return;

        spell.getRequiredRunes(28).forEach((rune, count) -> {
            int withdrawCount = Rs2Random.nextInt(count, count * 2, 0.5, true);
            Rs2Bank.withdrawX(rune.getItemId(), withdrawCount);
        });
    }

    static Rs2EnsouledHead headForName(String name) {
        if (name == null) return null;
        return Arrays.stream(Rs2EnsouledHead.values())
                .filter(x -> x != Rs2EnsouledHead.ALL_IN_BANK && Objects.equals(x.getName(), name))
                .findFirst()
                .orElse(null);
    }

    private boolean useInventorySetup(EnsouledHeadSlayerConfig config) {
        if (config.useInventorySetup()) {
            var successEq = inventorySetup.loadEquipment();
            var successInv = inventorySetup.loadInventory();
            if (!successEq || !successInv) {
                Microbot.log("Failed to load inventory setup, trying again...");
                attempts++;
                // Stupid failsafe to handle inventory setups failing the first time
                if (attempts > 2) {
                    Microbot.log("Failed to load inventory setup after 2 attempts, stopping script.");
                    shutdown();
                    return false;
                }
                return false;
            } else {
                attempts = 0;
                Microbot.log("Loaded inventory setup successfully.");
            }
            Rs2Bank.closeBank();
        }
        return true;
    }

    @Override
    public void shutdown() {
        BOT_STATE = EnsouledHeadSlayerStatus.BANKING;
        firstRun = true;
        lastReanimationAt = 0;
        super.shutdown();
    }


}
