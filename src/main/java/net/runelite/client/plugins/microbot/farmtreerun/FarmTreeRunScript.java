package net.runelite.client.plugins.microbot.farmtreerun;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.runelite.api.*;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.TileObjectType;
import net.runelite.client.plugins.microbot.Rs2Leprechaun;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.farmtreerun.enums.CompostType;
import net.runelite.client.plugins.microbot.farmtreerun.enums.HardTreeEnums;
import net.runelite.client.plugins.microbot.farmtreerun.enums.FruitTreeEnum;
import net.runelite.client.plugins.microbot.farmtreerun.enums.TreeEnums;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.antiban.enums.ActivityIntensity;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spellbook;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.util.Text;
import org.slf4j.event.Level;

import javax.inject.Inject;
import javax.swing.SwingUtilities;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;


/**
 * There are two tree types:
 * 1. 'Tree' refers to regular trees (e.g., maple, yew).
 * 2. 'Fruit Tree' refers to fruit trees (e.g., apple, banana).
 */
public class FarmTreeRunScript extends Script {
    public static net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState botStatus;
    public static boolean test = false;
    public static Integer compostItemId = null;
    private final FarmTreeRunPlugin plugin;
    private final FarmTreeRunConfig config;

    private enum TreeKind {
        FRUIT_TREE,
        TREE,
        HARD_TREE
    }

    private enum PaymentKind {
        PROTECT,
        CLEAR
    }


    @Inject
    public FarmTreeRunScript(FarmTreeRunPlugin plugin, FarmTreeRunConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    @Getter
    @RequiredArgsConstructor
    public enum Patch {
        GNOME_STRONGHOLD_FRUIT_TREE_PATCH(7962, new WorldPoint(2473, 3446, 0), TreeKind.FRUIT_TREE, 1, 0),
        GNOME_STRONGHOLD_TREE_PATCH(19147, new WorldPoint(2437, 3417, 0), TreeKind.TREE, 1, 0),
        TREE_GNOME_VILLAGE_FRUIT_TREE_PATCH(7963, new WorldPoint(2490, 3181, 0), TreeKind.FRUIT_TREE, 1, 0),
        FARMING_GUILD_TREE_PATCH(33732, new WorldPoint(1234, 3734, 0), TreeKind.TREE, 65, 0),
        FARMING_GUILD_FRUIT_TREE_PATCH(34007, new WorldPoint(1244, 3757, 0), TreeKind.FRUIT_TREE, 85, 0),
        TAVERLEY_TREE_PATCH(8388, new WorldPoint(2936, 3440, 0), TreeKind.TREE, 1, 0),
        FALADOR_TREE_PATCH(8389, new WorldPoint(3001, 3374, 0), TreeKind.TREE, 1, 0),
        LUMBRIDGE_TREE_PATCH(8391, new WorldPoint(3195, 3228, 0), TreeKind.TREE, 1, 0),
        VARROCK_TREE_PATCH(8390, new WorldPoint(3226, 3458, 0), TreeKind.TREE, 1, 0),
        BRIMHAVEN_FRUIT_TREE_PATCH(7964, new WorldPoint(2765, 3213, 0), TreeKind.FRUIT_TREE, 1, 0),
        CATHERBY_FRUIT_TREE_PATCH(7965, new WorldPoint(2858, 3432, 0), TreeKind.FRUIT_TREE, 1, 0),
        LLETYA_FRUIT_TREE_PATCH(26579, new WorldPoint(2345, 3163, 0), TreeKind.FRUIT_TREE, 1, 0),
        FOSSIL_TREE_PATCH_A(30482, new WorldPoint(3718, 3835, 0), TreeKind.HARD_TREE, 1, 0),
        FOSSIL_TREE_PATCH_B(30480, new WorldPoint(3709, 3836, 0), TreeKind.HARD_TREE, 1, 0),
        FOSSIL_TREE_PATCH_C(30481, new WorldPoint(3701, 3840, 0), TreeKind.HARD_TREE, 1, 0),
        AUBURNVALE_TREE_PATCH(56953, new WorldPoint(1365, 3320, 0), TreeKind.TREE, 1, 0),
        KASTORI_FRUIT_TREE_PATCH(56955, new WorldPoint(1349, 3058, 0), TreeKind.FRUIT_TREE, 1, 12765),
        PRIFFDDINAS_CRYSTAL_TREE_PATCH(34906, new WorldPoint(3291, 6117, 0), TreeKind.TREE, 74, 0),
        AVIUM_SAVANNAH_HARDWOOD_PATCH(50692, new WorldPoint(1684, 2974, 0), TreeKind.HARD_TREE,1,0),
        ANGLERS_RETREAT_HARDWOOD_PATCH(58834, new WorldPoint(2472, 2705, 0), TreeKind.HARD_TREE,1,0);

        private final int id;
        private final WorldPoint location;
        private final TreeKind kind;
        private final int farmingLevel;
        private final int leprechaunId;

        public boolean hasRequiredLevel() {
            if (Rs2Player.getSkillRequirement(Skill.FARMING, this.farmingLevel))
                return true;
            Microbot.showMessage(this.name() + " requires level " + this.farmingLevel + " farming.");
            return false;
        }
    }

    public boolean run(FarmTreeRunConfig config) {
        preferHouseTravel = config.preferHouseTravel();
        houseAttemptTarget = null;
        compostPatch = null;
        gardenerPatch = null;
        Microbot.log("[FarmTreeRun] Starting diagnostic build; banking=" + config.banking());
        Microbot.enableAutoRunOn = false;
        Rs2Antiban.resetAntibanSettings();
        Rs2AntibanSettings.naturalMouse = true;
        Rs2Antiban.setActivityIntensity(ActivityIntensity.LOW);

        botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.BANKING;

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) {
                    reportLoopStatus("Waiting for login");
                    return;
                }
                if (!super.run()) {
                    reportLoopStatus("Blocked by client guard; paused=" + Microbot.pauseAllScripts.get()
                            + " interrupted=" + Thread.currentThread().isInterrupted());
                    return;
                }

                long startTime = System.currentTimeMillis();
                if (Rs2AntibanSettings.actionCooldownActive) {
                    reportLoopStatus("Waiting for action cooldown");
                    return;
                }
                reportLoopStatus("Running state=" + botStatus);
                String spellbookStopReason = spellbookStopReason(config.travelTablets(), config.preferHouseTravel(),
                        () -> Rs2Magic.isSpellbook(Rs2Spellbook.MODERN));
                if (spellbookStopReason != null) {
                    Microbot.log(spellbookStopReason);
                    Microbot.showMessage(spellbookStopReason);
                    shutdown();
                    return;
                }
                calculatePatches(config);
                checkSaplingLevelRequirement(config);
                if (!validateSpecialPatches(config)) return;

                dropCrap();
                Patch patch = null;
                boolean handledPatch = false;

				switch (botStatus) {
					case BANKING:
						if (config.banking()) {
							bank(config);
						} else {
							if (isCompostEnabled(config)) {
								compostItemId = config.compostType().getItemId();
							}
							botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_GNOME_STRONGHOLD_FRUIT_PATCH;
						}
						break;
					case HANDLE_GNOME_STRONGHOLD_FRUIT_PATCH:
						patch = Patch.GNOME_STRONGHOLD_FRUIT_TREE_PATCH;
						if (config.enableFruitTrees() && config.gnomeStrongholdFruitTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_GNOME_STRONGHOLD_TREE_PATCH;
						break;
					case HANDLE_GNOME_STRONGHOLD_TREE_PATCH:
						patch = Patch.GNOME_STRONGHOLD_TREE_PATCH;
						if (config.enableTrees() && config.gnomeStrongholdTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_TREE_GNOME_VILLAGE_FRUIT_TREE_PATCH;
						break;
					case HANDLE_FARMING_GUILD_TREE_PATCH:
						patch = Patch.FARMING_GUILD_TREE_PATCH;
						if (config.enableTrees() && config.farmingGuildTreePatch() && patch.hasRequiredLevel()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_FARMING_GUILD_FRUIT_PATCH;
						break;
					case HANDLE_FARMING_GUILD_FRUIT_PATCH:
						patch = Patch.FARMING_GUILD_FRUIT_TREE_PATCH;
						if (config.enableFruitTrees() && config.farmingGuildFruitTreePatch() && patch.hasRequiredLevel()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_TAVERLEY_TREE_PATCH;
						break;
					case HANDLE_BRIMHAVEN_FRUIT_TREE_PATCH:
						patch = Patch.BRIMHAVEN_FRUIT_TREE_PATCH;
						if (config.enableFruitTrees() && config.brimhavenFruitTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_CATHERBY_FRUIT_TREE_PATCH;
						break;
					case HANDLE_TREE_GNOME_VILLAGE_FRUIT_TREE_PATCH:
						patch = Patch.TREE_GNOME_VILLAGE_FRUIT_TREE_PATCH;
						if (config.enableFruitTrees() && config.treeGnomeVillageFruitTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_FARMING_GUILD_TREE_PATCH;
						break;
					case HANDLE_TAVERLEY_TREE_PATCH:
						patch = Patch.TAVERLEY_TREE_PATCH;
						if (config.enableTrees() && config.taverleyTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch) return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_FALADOR_TREE_PATCH;
						break;
					case HANDLE_FALADOR_TREE_PATCH:
						patch = Patch.FALADOR_TREE_PATCH;
						if (config.enableTrees() && config.faladorTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch) return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_LUMBRIDGE_TREE_PATCH;
						break;
					case HANDLE_LUMBRIDGE_TREE_PATCH:
						patch = Patch.LUMBRIDGE_TREE_PATCH;
						if (config.enableTrees() && config.lumbridgeTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_VARROCK_TREE_PATCH;
						break;
					case HANDLE_VARROCK_TREE_PATCH:
						patch = Patch.VARROCK_TREE_PATCH;
						if (config.enableTrees() && config.varrockTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_BRIMHAVEN_FRUIT_TREE_PATCH;
						break;
					case HANDLE_CATHERBY_FRUIT_TREE_PATCH:
						patch = Patch.CATHERBY_FRUIT_TREE_PATCH;
						if (config.enableFruitTrees() && config.catherbyFruitTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_FOSSIL_TREE_PATCH_A;
						break;
					case HANDLE_FOSSIL_TREE_PATCH_A:
						patch = Patch.FOSSIL_TREE_PATCH_A;
						if (config.enableHardTrees() && config.fossilTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_FOSSIL_TREE_PATCH_B;
						break;
					case HANDLE_FOSSIL_TREE_PATCH_B:
						patch = Patch.FOSSIL_TREE_PATCH_B;
						if (config.enableHardTrees() && config.fossilTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_FOSSIL_TREE_PATCH_C;
						break;
					case HANDLE_FOSSIL_TREE_PATCH_C:
						patch = Patch.FOSSIL_TREE_PATCH_C;
						if (config.enableHardTrees() && config.fossilTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_LLETYA_FRUIT_TREE_PATCH;
						break;
					case HANDLE_LLETYA_FRUIT_TREE_PATCH:
						patch = Patch.LLETYA_FRUIT_TREE_PATCH;
						if (config.enableFruitTrees() && config.lletyaFruitTreePatch()) {
							if (walkToLocation(patch.getLocation())) {
								handledPatch = handlePatch(config, patch);
							}
							if (!handledPatch)
								return;
						}
						botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_AUBURNVALE_TREE_PATCH;
						break;

                    case HANDLE_AUBURNVALE_TREE_PATCH: {
                        patch = Patch.AUBURNVALE_TREE_PATCH;
                        if (config.enableTrees() && config.auburnTreePatch()) {
                            if (walkToLocation(patch.getLocation())) {
                                handledPatch = handlePatch(config, patch);
                            }
                            if (!handledPatch) return;  // stay in this state until done
                        }
                        botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_KASTORI_FRUIT_TREE_PATCH;
                        break;
                    }
                    case HANDLE_KASTORI_FRUIT_TREE_PATCH: {
                        patch = Patch.KASTORI_FRUIT_TREE_PATCH;
                        if (config.enableFruitTrees() && config.kastoriFruitTreePatch()) {
                            if (walkToLocation(patch.getLocation())) {
                                handledPatch = handlePatch(config, patch);
                            }
                            if (!handledPatch) return;
                        }
                        botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_PRIFFDDINAS_CRYSTAL_TREE_PATCH;
                        break;
                    }
                    case HANDLE_PRIFFDDINAS_CRYSTAL_TREE_PATCH: {
                        patch = Patch.PRIFFDDINAS_CRYSTAL_TREE_PATCH;
                        if (config.enableTrees() && config.priffddinasCrystalTreePatch() && patch.hasRequiredLevel()) {
                            if (walkToLocation(patch.getLocation())) {
                                handledPatch = handlePatch(config, patch);
                            }
                            if (!handledPatch) return;
                        }
                        botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_AVIUM_SAVANNAH_HARDWOOD_PATCH;
                        break;
                    }

                    case HANDLE_AVIUM_SAVANNAH_HARDWOOD_PATCH: {
                        patch = Patch.AVIUM_SAVANNAH_HARDWOOD_PATCH;
                        if (config.enableHardTrees() && config.aviumSavannahHardwoodPatch()) {
                            if (walkToLocation(patch.getLocation())) {
                                handledPatch = handlePatch(config, patch);
                            }
                            if (!handledPatch) return;
                        }
                        botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_ANGLERS_RETREAT_HARDWOOD_PATCH;
                        break;
                    }


                    case HANDLE_ANGLERS_RETREAT_HARDWOOD_PATCH:
                        patch = Patch.ANGLERS_RETREAT_HARDWOOD_PATCH;
                        if (config.enableHardTrees() && config.anglersRetreatHardwoodPatch()) {
                            if (!walkToLocation(patch.getLocation())) return;
                            if (!handlePatch(config, patch)) return;
                        }
                        botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.FINISHED;
                        break;

                    case FINISHED:
						if (!Rs2Bank.isOpen()) {
							if (!Rs2Bank.walkToBank()) return;
							if (!Rs2Bank.openBank()) return;
						}
						Rs2Bank.depositAll();
						sleepUntil(() -> Rs2Inventory.isEmpty(), 3000);
						Rs2Bank.closeBank();
						Microbot.getClientThread().runOnClientThreadOptional(() -> {
								Microbot.getClient().addChatMessage(ChatMessageType.ENGINE, "", "Tree run completed.", "Acun", false);
								Microbot.getClient().addChatMessage(ChatMessageType.ENGINE, "", "Made with love by Acun.", "Acun", false);
								return null;
							}
						);
						shutdown();
						break;
				}

                long endTime = System.currentTimeMillis();
                long totalTime = endTime - startTime;
                System.out.println("Total time for loop " + totalTime);

            } catch (Exception ex) {
                if (isInterruption(ex)) {
                    Thread.currentThread().interrupt();
                    return;
                }
                Microbot.logStackTrace(this.getClass().getSimpleName(), ex);
            } catch (Error error) {
                String message = internalErrorStopReason(error);
                Microbot.log(message, Level.ERROR);
                SwingUtilities.invokeLater(() -> Microbot.showMessage(message));
                shutdown();
            }
        }, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    static final String SPELLBOOK_STOP_REASON = "Farm tree runner teleports with runes from the standard spellbook. "
            + "Switch to the standard spellbook, or enable 'Tablets instead of runes' or 'Prefer Nexus / house fairy ring' under Travel supplies. Shut down.";

    static String spellbookStopReason(boolean travelTablets, boolean preferHouseTravel, BooleanSupplier onStandardSpellbook) {
        if (travelTablets || preferHouseTravel || onStandardSpellbook.getAsBoolean()) {
            return null;
        }
        return SPELLBOOK_STOP_REASON;
    }

    private void calculatePatches(FarmTreeRunConfig config) {
        if (getSelectedTreePatches(config).isEmpty() && getSelectedFruitTreePatches(config).isEmpty() && getSelectedHardTreePatches(config).isEmpty()) {
            Microbot.showMessage("You must select at least one patch. Shut down.");
            shutdown();

        }
    }

    private boolean validateSpecialPatches(FarmTreeRunConfig config) {
        if (!getSelectedHardTreePatches(config).isEmpty()) {
            String missing = null;
            if (Rs2Player.getRealSkillLevel(Skill.FARMING) < config.selectedHardTree().getFarmingLevel()) {
                missing = config.selectedHardTree().getFarmingLevel() + " Farming for " + config.selectedHardTree();
            } else if (config.fossilTreePatch() && Rs2Player.getQuestState(Quest.BONE_VOYAGE) != QuestState.FINISHED) {
                missing = "Bone Voyage for Fossil Island";
            } else if (config.aviumSavannahHardwoodPatch() && Rs2Player.getQuestState(Quest.THE_RIBBITING_TALE_OF_A_LILY_PAD_LABOUR_DISPUTE) != QuestState.FINISHED) {
                missing = "The Ribbiting Tale of a Lily Pad Labour Dispute for Locus Oasis";
            } else if (config.anglersRetreatHardwoodPatch() && Rs2Player.getRealSkillLevel(Skill.SAILING) < 51) {
                missing = "51 Sailing for Anglers' Retreat";
            }
            if (missing != null) {
                Microbot.showMessage("Requires " + missing + ". Change the hardwood selection or disable the patch before starting.");
                shutdown();
                return false;
            }
        }
        if (config.enableTrees() && config.priffddinasCrystalTreePatch()) {
            int farmingLevel = Rs2Player.getRealSkillLevel(Skill.FARMING);
            if (farmingLevel < 74) {
                Microbot.showMessage("Prifddinas Crystal tree requires 74 Farming (you have " + farmingLevel + "). Disable the Prifddinas patch or train Farming before starting. Shutting down.");
                shutdown();
                return false;
            }
            if (Rs2Player.getQuestState(Quest.SONG_OF_THE_ELVES) != QuestState.FINISHED) {
                Microbot.showMessage("Prifddinas Crystal tree requires Song of the Elves to be completed. Disable the Prifddinas patch before starting. Shutting down.");
                shutdown();
                return false;
            }
        }
        return true;
    }

    private void checkSaplingLevelRequirement(FarmTreeRunConfig config) {
        if (!getSelectedTreePatches(config).isEmpty())
            config.selectedTree().hasRequiredLevel();

        if (!getSelectedFruitTreePatches(config).isEmpty())
            config.selectedFruitTree().hasRequiredLevel();
    }

    private void dropCrap() {
        int[] junk = {ItemID.EMPTY_PLANT_POT, ItemID.BUCKET};
        for (int id : junk) {
            if (Rs2Inventory.hasItem(id)) {
                Rs2Inventory.dropAll(id);
                sleepUntil(() -> !Rs2Inventory.hasItem(id), 8000);
            }
        }
    }

    private boolean walkToLocation(WorldPoint location) {
        if (!canContinueInteraction()) return false;
        if (!isNearPatch(Rs2Player.getWorldLocation(), location)) {
            tryPreferredHouseTravel(location);
            if (!canContinueInteraction()) return false;
            reportLoopStatus("Walking to patch=" + location);
            if (!Rs2Walker.walkTo(location, 3)) return false;
        }
        return canContinueInteraction() && isNearPatch(Rs2Player.getWorldLocation(), location);
    }

    private static boolean isNearPatch(WorldPoint player, WorldPoint patch) {
        // Route length can be zero for a missing route or short for a teleport.
        // Neither means the player is physically close enough to interact.
        return player != null && patch != null && player.getPlane() == patch.getPlane()
                && player.distanceTo(patch) < 16;
    }

    private boolean preferHouseTravel;
    private WorldPoint houseAttemptTarget;

    private void tryPreferredHouseTravel(WorldPoint target) {
        if (!preferHouseTravel || target.equals(houseAttemptTarget)) return;
        houseAttemptTarget = target;
        if (!Rs2Inventory.hasItem(net.runelite.api.ItemID.TELEPORT_TO_HOUSE)) return;
        var pathConfig = net.runelite.client.plugins.microbot.util.walker.Rs2PathApi.getPathfinderConfig();
        if (pathConfig == null) return;
        var saved = net.runelite.client.plugins.microbot.shortestpath.PohPanel.getAvailableTransports(pathConfig.getAllTransports());
        if (saved == pathConfig.getAllTransports()) return;
        Set<WorldPoint> houseOrigins = new HashSet<>();
        for (var transports : saved.values()) for (var transport : transports) {
            if (transport instanceof net.runelite.client.plugins.microbot.util.poh.PohTransport)
                houseOrigins.add(transport.getOrigin());
        }
        net.runelite.client.plugins.microbot.shortestpath.Transport best = null;
        int bestScore = Integer.MAX_VALUE;
        for (var transports : saved.values()) for (var transport : transports) {
            boolean nexus = transport instanceof net.runelite.client.plugins.microbot.util.poh.PohTransport
                    && ((net.runelite.client.plugins.microbot.util.poh.PohTransport) transport).getTeleport()
                    instanceof net.runelite.client.plugins.microbot.util.poh.data.NexusPortal;
            boolean ring = transport.getType() == net.runelite.client.plugins.microbot.shortestpath.TransportType.FAIRY_RING
                    && houseOrigins.contains(transport.getOrigin());
            if (!nexus && !ring) continue;
            int distance = transport.getDestination().distanceTo(target);
            if (distance > 120) continue;
            int score = distance + (nexus ? 0 : 1000);
            if (score < bestScore) { best = transport; bestScore = score; }
        }
        if (best == null) return;
        Microbot.log("[FarmTreeRun] Preferred house exit=" + best.getDestination());
        if (!net.runelite.client.plugins.microbot.util.poh.PohTeleports.isInHouse()) {
            if (!Rs2Inventory.interact(net.runelite.api.ItemID.TELEPORT_TO_HOUSE, "Break")) return;
            sleepUntil(net.runelite.client.plugins.microbot.util.poh.PohTeleports::isInHouse, 8000);
        }
    }

    static int houseTabletCount(int selectedPatchCount) {
        return selectedPatchCount + 3;
    }

    private boolean canContinueInteraction() {
        boolean ready = !Thread.currentThread().isInterrupted() && isRunning() && Microbot.isLoggedIn();
        if (!ready) reportLoopStatus("Interaction blocked; running=" + isRunning()
                + " interrupted=" + Thread.currentThread().isInterrupted());
        return ready;
    }

    private String lastLoopStatus;
    private long lastLoopStatusTime;

    private void reportLoopStatus(String status) {
        long now = System.currentTimeMillis();
        if (!status.equals(lastLoopStatus) || now - lastLoopStatusTime >= 15000) {
            Microbot.log("[FarmTreeRun] " + status);
            lastLoopStatus = status;
            lastLoopStatusTime = now;
        }
    }

    private static boolean isInterruption(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof InterruptedException) return true;
            if (cause == cause.getCause()) break;
        }
        return false;
    }

    private void bank(FarmTreeRunConfig config) {
        List<FarmingItem> items = new ArrayList<>();
        if (Rs2Bank.openBank() || Rs2Bank.walkToBank()) {
            sleepUntil(Rs2Bank::isOpen, 5000);
            if (!Rs2Bank.isOpen())
                return;
            sleep(600, 2200);

            if (config.useGraceful() && !alreadyWearingGraceful() && Rs2Equipment.isWearing()) {
                Rs2Bank.depositEquipment();
                sleepUntil(() -> !Rs2Equipment.isWearing());
                sleep(500, 2200);
            }

            if (config.useGraceful())
                equipGraceful();


            // Add must have items
            items.add(new FarmingItem(ItemID.COINS_995, 10000));
            items.add(new FarmingItem(ItemID.SPADE, 1));
            items.add(new FarmingItem(ItemID.RAKE, 1));

            if(config.useEnergyPotion()) {
                if (Rs2Bank.hasItem(ItemID.ENERGY_POTION4)) {
                    items.add(new FarmingItem(ItemID.ENERGY_POTION4, 1));
                } else if (Rs2Bank.hasItem(ItemID.ENERGY_POTION3)) {
                    items.add(new FarmingItem(ItemID.ENERGY_POTION3, 1));
                } else if (Rs2Bank.hasItem(ItemID.ENERGY_POTION2)) {
                    items.add(new FarmingItem(ItemID.ENERGY_POTION2, 1));
                } else if (Rs2Bank.hasItem(ItemID.ENERGY_POTION1)) {
                    items.add(new FarmingItem(ItemID.ENERGY_POTION1, 2));
                }
            }

            if (isCompostEnabled(config)) {
                CompostType compostType = config.compostType();
                compostItemId = compostType.getItemId();
                if (compostType.isReusable()) {
                    if (Rs2Bank.hasItem(compostItemId)) {
                        items.add(new FarmingItem(compostItemId, 1));
                    } else {
                        Microbot.log("Bottomless compost bucket not found in bank. Skipping composting.");
                        compostItemId = null;
                    }
                }
            }

            if(config.enableHardTrees() && config.fossilTreePatch()){
                if (Rs2Bank.hasItem(ItemID.DIGSITE_PENDANT_5)) {
                    items.add(new FarmingItem(ItemID.DIGSITE_PENDANT_5, 1));
                } else if (Rs2Bank.hasItem(ItemID.DIGSITE_PENDANT_4)) {
                    items.add(new FarmingItem(ItemID.DIGSITE_PENDANT_4, 1));
                } else if (Rs2Bank.hasItem(ItemID.DIGSITE_PENDANT_3)) {
                    items.add(new FarmingItem(ItemID.DIGSITE_PENDANT_3, 1));
                } else if (Rs2Bank.hasItem(ItemID.DIGSITE_PENDANT_2)) {
                    items.add(new FarmingItem(ItemID.DIGSITE_PENDANT_2, 1));
                } else if (Rs2Bank.hasItem(ItemID.DIGSITE_PENDANT_1)) {
                    items.add(new FarmingItem(ItemID.DIGSITE_PENDANT_1, 1));
                }
            }

            // Construction cape (99 Construction): useful for POH/teleport options
            if (Rs2Player.getRealSkillLevel(Skill.CONSTRUCTION) >= 99) {
                if (Rs2Bank.hasItem(ItemID.CONSTRUCT_CAPET)) {
                    items.add(new FarmingItem(ItemID.CONSTRUCT_CAPET, 1, false, true));
                } else if (Rs2Bank.hasItem(ItemID.CONSTRUCT_CAPE)) {
                    items.add(new FarmingItem(ItemID.CONSTRUCT_CAPE, 1, false, true));
                }
            }

            if (config.useSkillsNecklace() && ((config.enableTrees() && config.farmingGuildTreePatch()) || (config.enableFruitTrees() && config.farmingGuildFruitTreePatch()))) {
                if (Rs2Bank.hasItem(ItemID.SKILLS_NECKLACE6)) {
                    items.add(new FarmingItem(ItemID.SKILLS_NECKLACE6, 1, false, true));
                } else if (Rs2Bank.hasItem(ItemID.SKILLS_NECKLACE5)) {
                    items.add(new FarmingItem(ItemID.SKILLS_NECKLACE5, 1, false, true));
                } else if (Rs2Bank.hasItem(ItemID.SKILLS_NECKLACE4)) {
                    items.add(new FarmingItem(ItemID.SKILLS_NECKLACE4, 1, false, true));
                } else if (Rs2Bank.hasItem(ItemID.SKILLS_NECKLACE3)) {
                    items.add(new FarmingItem(ItemID.SKILLS_NECKLACE3, 1, false, true));
                } else if (Rs2Bank.hasItem(ItemID.SKILLS_NECKLACE2)) {
                    items.add(new FarmingItem(ItemID.SKILLS_NECKLACE2, 1, false, true));
                } else if (Rs2Bank.hasItem(ItemID.SKILLS_NECKLACE1)) {
                    items.add(new FarmingItem(ItemID.SKILLS_NECKLACE1, 1, false, true));
                } else {
                    Microbot.log("No skills necklace found in bank. Skipping.");
                }
            }

            TreeEnums selectedTree = config.selectedTree();
            FruitTreeEnum selectedFruitTree = config.selectedFruitTree();
            HardTreeEnums selectedHardTree = config.selectedHardTree();


            int treeSaplingsCount = getSelectedTreePatches(config).size();
            int fruitTreeSaplingsCount = getSelectedFruitTreePatches(config).size();
            int hardTreeSaplingsCount = getSelectedHardTreePatches(config).size();

            // Crystal tree patch uses its own sapling, not the selected regular tree sapling
            boolean priffEnabled = config.priffddinasCrystalTreePatch()
                    && Patch.PRIFFDDINAS_CRYSTAL_TREE_PATCH.hasRequiredLevel();
            int regularTreeSaplingsCount = priffEnabled ? treeSaplingsCount - 1 : treeSaplingsCount;

            if (regularTreeSaplingsCount > 0)
                items.add(new FarmingItem(selectedTree.getSaplingId(), regularTreeSaplingsCount));

            if (priffEnabled)
                items.add(new FarmingItem(ItemID.CRYSTAL_SAPLING, 1));

            int woodcuttingLevel = Rs2Player.getRealSkillLevel(Skill.WOODCUTTING);
            if (priffEnabled && config.enableTrees() && chooseAxe(woodcuttingLevel, id -> Rs2Equipment.isWearing(id)) == null) {
                Integer axe = chooseAxe(woodcuttingLevel, id -> Rs2Inventory.hasItem(id) || Rs2Bank.hasItem(id));
                if (axe == null) {
                    Microbot.showMessage(NO_AXE_STOP_REASON);
                    shutdown();
                    return;
                }
                items.add(new FarmingItem(axe, 1));
            }

            if (fruitTreeSaplingsCount > 0)
                items.add(new FarmingItem(selectedFruitTree.getSaplingId(), fruitTreeSaplingsCount));

            if (hardTreeSaplingsCount > 0)
                items.add(new FarmingItem(selectedHardTree.getSaplingId(), hardTreeSaplingsCount));

            if (config.enableTrees() && config.protectTrees() && regularTreeSaplingsCount > 0)
                items.add(new FarmingItem(selectedTree.getPaymentId(), selectedTree.getPaymentAmount() * regularTreeSaplingsCount, true));

            if (config.enableHardTrees() && config.protectHardTrees())
                items.add(new FarmingItem(selectedHardTree.getPaymentId(), selectedHardTree.getPaymentAmount() * hardTreeSaplingsCount, true));

            if (config.enableFruitTrees() && config.protectFruitTrees())
                items.add(new FarmingItem(selectedFruitTree.getPaymentId(), selectedFruitTree.getPaymentAmount() * fruitTreeSaplingsCount, true));

            if (config.enableTrees() && config.taverleyTreePatch())
                items.add(new FarmingItem(ItemID.TAVERLEY_TELEPORT, 1, false, true));

            if (config.enableFruitTrees() && config.lletyaFruitTreePatch()) {
                if (Rs2Bank.hasItem(ItemID.ETERNAL_TELEPORT_CRYSTAL)) {
                    items.add(new FarmingItem(ItemID.ETERNAL_TELEPORT_CRYSTAL, 1));
                } else if (Rs2Bank.hasItem(ItemID.TELEPORT_CRYSTAL_1)) {
                    items.add(new FarmingItem(ItemID.TELEPORT_CRYSTAL_1, 1));
                } else if (Rs2Bank.hasItem(ItemID.TELEPORT_CRYSTAL_2)) {
                    items.add(new FarmingItem(ItemID.TELEPORT_CRYSTAL_2, 1));
                } else if (Rs2Bank.hasItem(ItemID.TELEPORT_CRYSTAL_3)) {
                    items.add(new FarmingItem(ItemID.TELEPORT_CRYSTAL_3, 1));
                } else if (Rs2Bank.hasItem(ItemID.TELEPORT_CRYSTAL_4)) {
                    items.add(new FarmingItem(ItemID.TELEPORT_CRYSTAL_4, 1));
                } else if (Rs2Bank.hasItem(ItemID.TELEPORT_CRYSTAL_5)) {
                    items.add(new FarmingItem(ItemID.TELEPORT_CRYSTAL_5, 1));
                } else {
                    Microbot.showMessage("Would not be able to teleport to Lleyta");
                    shutdown();
                }
            }

            if (config.travelTablets()) {
                addAvailableTravelItem(items, net.runelite.api.ItemID.VARROCK_TELEPORT, 2);
                addAvailableTravelItem(items, net.runelite.api.ItemID.LUMBRIDGE_TELEPORT, 1);
                addAvailableTravelItem(items, net.runelite.api.ItemID.FALADOR_TELEPORT, 2);
                addAvailableTravelItem(items, net.runelite.api.ItemID.CAMELOT_TELEPORT, 1);
                if (!config.preferHouseTravel()) addAvailableTravelItem(items, net.runelite.api.ItemID.TELEPORT_TO_HOUSE, 3);
            } else {
            items.add(new FarmingItem(ItemID.LAW_RUNE, 10));
            items.add(new FarmingItem(ItemID.FIRE_RUNE, 30));
            items.add(new FarmingItem(ItemID.AIR_RUNE, 30));
            items.add(new FarmingItem(ItemID.EARTH_RUNE, 30));
            items.add(new FarmingItem(ItemID.WATER_RUNE, 30));
            }
            if (config.travelKourendBook()) {
                addFirstTravelItem(items, net.runelite.api.ItemID.BOOK_OF_THE_DEAD, net.runelite.api.ItemID.KHAREDSTS_MEMOIRS);
            }
            if (config.preferHouseTravel()) {
                items.add(new FarmingItem(net.runelite.api.ItemID.TELEPORT_TO_HOUSE,
                        houseTabletCount(treeSaplingsCount + fruitTreeSaplingsCount + hardTreeSaplingsCount)));
            }
            if (config.travelQuetzal()) {
                addFirstTravelItem(items, net.runelite.api.ItemID.PERFECTED_QUETZAL_WHISTLEI,
                        net.runelite.api.ItemID.PERFECTED_QUETZAL_WHISTLE,
                        net.runelite.api.ItemID.ENHANCED_QUETZAL_WHISTLE,
                        net.runelite.api.ItemID.BASIC_QUETZAL_WHISTLE);
            }
            if (config.travelFairyStaff()) {
                addFirstTravelItem(items, net.runelite.api.ItemID.DRAMEN_STAFF, net.runelite.api.ItemID.LUNAR_STAFF);
            }

//              TODO: Need to handle what happens if a required item does not exist

            // Merge entries with the same itemId + noted flag so withdrawal doesn't under-count
            items = mergeItems(items);

            // Deposit only what we don't need: keep desired ids and their noted variants
            Set<Integer> keepIds = new HashSet<>();
            for (FarmingItem item : items) {
                keepIds.add(item.getItemId());
                Integer linked = getLinkedId(item.getItemId());
                if (linked != null) keepIds.add(linked);
            }
            if (!keepIds.isEmpty()) {
                Rs2Bank.depositAllExcept(keepIds.toArray(new Integer[0]));
                Rs2Inventory.waitForInventoryChanges(1500);
            }

            List<FarmingItem> unnotedItems = items.stream()
                    .filter(i -> !i.isNoted())
                    .collect(Collectors.toList());
            List<FarmingItem> notedItems = items.stream()
                    .filter(FarmingItem::isNoted)
                    .collect(Collectors.toList());

            {
                boolean toggled = Rs2Bank.setWithdrawAsItem();
                if (!toggled || !Rs2Bank.hasWithdrawAsItem()) {
                    Microbot.log("Failed to toggle bank to item mode");
                    shutdown();
                    return;
                }
            }
            for (FarmingItem item : new ArrayList<>(unnotedItems)) {
                int itemId = item.getItemId();
                int desiredQty = item.getQuantity();
                int haveQty = Rs2Inventory.itemQuantity(itemId);
                int needQty = Math.max(0, desiredQty - haveQty);
                if (needQty <= 0) continue;
                checkIfPlayerHasItem(itemId, needQty, item.isOptional());
                if (!isRunning()) return;
                if (needQty == 1) Rs2Bank.withdrawOne(itemId); else Rs2Bank.withdrawX(itemId, needQty);
                sleep(250, 1200);
            }

            if (!notedItems.isEmpty()) {
                boolean toggled = Rs2Bank.setWithdrawAsNote();
                if (!toggled || !Rs2Bank.hasWithdrawAsNote()) {
                    Microbot.log("Failed to toggle bank to noted mode");
                    shutdown();
                    return;
                }
                sleep(300, 900);
                for (FarmingItem item : new ArrayList<>(notedItems)) {
                    int itemId = item.getItemId();
                    int desiredQty = item.getQuantity();
                    int haveQty = getInventoryQuantityIncludingLinked(itemId);
                    int needQty = Math.max(0, desiredQty - haveQty);
                    if (needQty <= 0) continue;
                    checkIfPlayerHasItem(itemId, needQty, item.isOptional());
                    if (!isRunning()) return;
                    if (needQty == 1) Rs2Bank.withdrawOne(itemId); else Rs2Bank.withdrawX(itemId, needQty);
                    sleep(250, 1200);
                }
            }

            Rs2Bank.closeBank();
            botStatus = net.runelite.client.plugins.microbot.farmtreerun.enums.FarmTreeRunState.HANDLE_GNOME_STRONGHOLD_FRUIT_PATCH;
        }
    }

    private void checkIfPlayerHasItem(FarmingItem item) {
        if (!Rs2Bank.hasItem(new int[]{item.getItemId()}, item.getQuantity()) && !item.isOptional()) {
            Microbot.showMessage("Not enough items: " + Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().getItemDefinition(item.getItemId()).getName()) + ". " +
                    "Need " + item.getQuantity() + ". Shut down.");
            shutdown();

        }
    }

    private void checkIfPlayerHasItem(int itemId, int quantity, boolean optional) {
        if (!Rs2Bank.hasItem(new int[]{itemId}, quantity) && !optional) {
            Microbot.showMessage("Not enough items: " + Microbot.getClientThread().runOnClientThreadOptional(() -> Microbot.getClient().getItemDefinition(itemId).getName()) + ". Need " + quantity + ". Shut down.");
            shutdown();
        }
    }

    static List<FarmingItem> mergeItems(List<FarmingItem> items) {
        Map<Long, FarmingItem> merged = new LinkedHashMap<>();
        for (FarmingItem item : items) {
            long key = ((long) item.getItemId() << 1) | (item.isNoted() ? 1 : 0);
            merged.merge(key, item, (a, b) ->
                new FarmingItem(a.getItemId(), a.getQuantity() + b.getQuantity(), a.isNoted(), a.isOptional()));
        }
        return new ArrayList<>(merged.values());
    }

    private void addAvailableTravelItem(List<FarmingItem> items, int id, int quantity) {
        int available = Rs2Inventory.itemQuantity(id) + Rs2Bank.count(id);
        if (available > 0) items.add(new FarmingItem(id, Math.min(quantity, available), false, true));
    }

    private void addFirstTravelItem(List<FarmingItem> items, int... ids) {
        for (int id : ids) {
            if (Rs2Equipment.isWearing(id)) return;
            if (Rs2Inventory.hasItem(id) || Rs2Bank.hasItem(id)) {
                addAvailableTravelItem(items, id, 1);
                return;
            }
        }
        Microbot.log("[FarmTreeRun] Optional travel item unavailable; leaving route selection to WebWalker.");
    }

    private boolean handlePatch(FarmTreeRunConfig config, Patch patch) {
        if (!canContinueInteraction()) return false;
        String[] possibleActions = {"Check", "Chop", "Pick", "Rake", "Clear", "Inspect"};
        Rs2TileObjectModel treePatch = null;
        String foundAction = null;
        String exactAction = null;

        // Loop through the possible actions and try to find the tree patch with any valid action
        for (String action : possibleActions) {
            if (!canContinueInteraction()) return false;
            treePatch = Microbot.getRs2TileObjectCache().query()  // Find object by patchId and action
                    .ofType(TileObjectType.GAME)
                    .withId(patch.getId())
                    .withActionContains(action)
                    .nearest();
            if (treePatch != null) {
                foundAction = action;
                if (!foundAction.contains("Inspect")) {
                    break;
                }
            }
        }

        if (treePatch == null) {
            return false;
        }

        // Gagex named actions differently, sometimes it's Pick-fruit and sometimes Pick-banana.
        // Also seen "Chop down" and "Chop-down".
        ObjectComposition treeComposition = visibleComposition(treePatch.getId());
        if (treeComposition == null || treeComposition.getActions() == null) {
            return false;
        }
        List<String> exactTreeActions = Arrays.stream(treeComposition.getActions()).collect(Collectors.toList());
        for (String action : exactTreeActions) {
            if (action == null)
                continue;
            if (action.startsWith(foundAction) || action.equals(foundAction)) {
                exactAction = action;
                break;
            }
        }

        // If no tree patch is, print an error and return
        if (treePatch == null) {
            System.out.println("Tree patch not found with any of the possible actions. Report this in Discord: " + patch.getId());
            return false;
        }

        boolean done = false;
        boolean treePlanted = false;
        boolean protectionHandled = false;

        Microbot.log("[FarmTreeRun] patch=" + patch + " action=" + exactAction);
        // Handle the patch based on the action found
        switch (foundAction) {
            case "Check":
                handleCheckHealth(treePatch);
                break;
            case "Chop":
                if (hasGardener(patch))
                    handlePayment(config, patch, PaymentKind.CLEAR);
                else
                    handleChoppingTree(treePatch, exactAction);
                break;
            case "Pick":
                handlePickingFruit(treePatch, patch, exactAction);
                break;
            case "Rake":
                handleRakeAction(treePatch);
                break;
            case "Clear":
                handleClearAction(treePatch);
                break;
            case "Inspect":
                if (handlePlantingTree(treePatch, patch, config))
                    treePlanted = true;
                if (treePlanted && handlePayment(config, patch, PaymentKind.PROTECT))
                    protectionHandled = true;
                if (treePlanted && protectionHandled)
                    done = true;
                break;
            default:
                System.out.println("Unexpected action found on tree patch: " + foundAction);
                break;
        }
        return done;
    }

    private void handleNotingFruit(Patch patch) {
        // Array of fruit item IDs
        int[] fruitIds = {
                ItemID.COOKING_APPLE,
                ItemID.BANANA,
                ItemID.ORANGE,
                ItemID.CURRY_LEAF,
                ItemID.PINEAPPLE,
                ItemID.PAPAYA_FRUIT,
                ItemID.COCONUT,
                ItemID.DRAGONFRUIT
        };

        if (!Rs2Inventory.hasItem(fruitIds)) return;

        // Iterate through the fruit IDs
        for (int fruitId : fruitIds) {
            if (Rs2Inventory.hasItem(fruitId)) {
                // Interact with the specific fruit found
                Rs2Inventory.useItemOnNpc(fruitId, patch.getLeprechaunId());
                Rs2Inventory.waitForInventoryChanges(3000);
                return; // Return false if any fruit is found and interacted with
            }
        }
    }

    /**
     * Handles tree clearing and protecting payments
     *
     * @param config
     * @return {@code true} if payment was successful, else {@code false}
     */
    private boolean handlePayment(FarmTreeRunConfig config, Patch patch, PaymentKind action) {
        if (!hasGardener(patch))
            return action == PaymentKind.PROTECT;

        if (isTreePatch(patch) && !shouldProtectTree(config) && action != PaymentKind.CLEAR)
            return true;

        if (isFruitTreePatch(patch) && !shouldProtectFruitTree(config) && action != PaymentKind.CLEAR)
            return true;

        if (isHardTreePatch(patch) && !shouldProtectHardTree(config) && action != PaymentKind.CLEAR)
            return true;

        int paymentId = isHardTreePatch(patch) ? config.selectedHardTree().getPaymentId()
                : isFruitTreePatch(patch) ? config.selectedFruitTree().getPaymentId()
                : config.selectedTree().getPaymentId();
        int before = getInventoryQuantityIncludingLinked(paymentId);
        Rs2NpcModel treeGardener = Rs2Npc.getNearestNpcWithAction("Pay");
        if (treeGardener != null) {
            gardenerPatch = null;
            if (!Rs2Npc.interact(treeGardener, "Pay")) return false;
        } else if (isFarmingGuildPatch(patch)) {
            if (!handleExoticGardeners()) {
                handleGardenerFailure(config, patch, action, false);
                return false;
            }
            gardenerPatch = null;
        } else {
            var transformedGardener = findTransformedGardener(patch);
            if (transformedGardener == null) {
                handleGardenerFailure(config, patch, action, false);
                return false;
            }
            if (!transformedGardener.click("Pay")) {
                handleGardenerFailure(config, patch, action, true);
                return false;
            }
            gardenerPatch = null;
        }

        long deadline = System.currentTimeMillis() + 8000;
        boolean selected = false;
        while (isRunning() && Microbot.isLoggedIn() && System.currentTimeMillis() < deadline) {
            if (action == PaymentKind.CLEAR && isPatchEmpty(patch)) return true;
            if (action == PaymentKind.PROTECT && (getInventoryQuantityIncludingLinked(paymentId) < before
                    || Rs2Dialogue.hasDialogueText("Leave it with me")
                    || Rs2Dialogue.hasDialogueText("already looking after that patch"))) {
                Rs2Dialogue.clickContinue();
                return true;
            }
            if (Rs2Dialogue.hasSelectAnOption()) {
                if (!selected) {
                    selected = action == PaymentKind.PROTECT && Rs2Dialogue.clickOption("don't ask");
                    if (!selected) selected = Rs2Dialogue.clickOption("Yes");
                    if (!selected) break;
                }
            } else if (Rs2Dialogue.isInDialogue()) {
                Rs2Dialogue.clickContinue();
            }
            sleep(200);
        }
        Microbot.log("[FarmTreeRun] Payment not confirmed: patch=" + patch + " type=" + action);
        return false;
    }

    static final int MAX_GARDENER_ATTEMPTS = 10;
    private static final int GARDENER_SEARCH_DISTANCE = 20;
    private Patch gardenerPatch;
    private int gardenerAttempts;

    private static boolean isFarmingGuildPatch(Patch patch) {
        return patch == Patch.FARMING_GUILD_TREE_PATCH || patch == Patch.FARMING_GUILD_FRUIT_TREE_PATCH;
    }

    private static net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel findTransformedGardener(Patch patch) {
        return Microbot.getRs2NpcCache().query()
                .where(npc -> offersPayment(npc.getNpc().getTransformedComposition()))
                .nearestOnClientThread(patch.getLocation(), GARDENER_SEARCH_DISTANCE);
    }

    static boolean offersPayment(NPCComposition composition) {
        return composition != null && composition.getActions() != null
                && Arrays.asList(composition.getActions()).contains("Pay");
    }

    private void handleGardenerFailure(FarmTreeRunConfig config, Patch patch, PaymentKind action, boolean found) {
        if (patch != gardenerPatch) {
            gardenerPatch = patch;
            gardenerAttempts = 0;
        }
        gardenerAttempts++;
        if (gardenerAttempts < MAX_GARDENER_ATTEMPTS) {
            if (gardenerAttempts == 1) {
                Microbot.log("[FarmTreeRun] " + (found
                        ? "Could not click Pay on the gardener at the " + patchName(patch) + " yet. Trying for a few more seconds."
                        : "Gardener not found at the " + patchName(patch) + " yet. Looking for a few more seconds."));
            }
            return;
        }
        boolean protecting = isHardTreePatch(patch) ? shouldProtectHardTree(config)
                : isFruitTreePatch(patch) ? shouldProtectFruitTree(config)
                : shouldProtectTree(config);
        String message = gardenerStopReason(patch, found, action == PaymentKind.CLEAR, protecting);
        Microbot.log(message);
        SwingUtilities.invokeLater(() -> Microbot.showMessage(message));
        shutdown();
    }

    static String gardenerStopReason(Patch patch, boolean found, boolean clearing, boolean protecting) {
        String problem = found
                ? "Found the gardener at the " + patchName(patch) + " but could not click Pay"
                : "Could not find the gardener at the " + patchName(patch);
        String patchSetting = "'" + patchSettingName(patch) + "' under " + patchSettingSection(patch);
        if (clearing) {
            return problem + " to pay for clearing the tree. Turn off " + patchSetting + " to skip it, or clear the tree yourself"
                    + (protecting ? " and turn off '" + protectSettingName(patch) + "' under Protection" : "")
                    + ", then start again. Shut down.";
        }
        return problem + " to pay for protecting the tree. If it is not protected yet, pay the gardener yourself. "
                + "Then turn off " + patchSetting + " for this run and start again. Shut down.";
    }

    static String patchSettingName(Patch patch) {
        switch (patch) {
            case GNOME_STRONGHOLD_FRUIT_TREE_PATCH:
            case GNOME_STRONGHOLD_TREE_PATCH:
                return "Gnome Stronghold";
            case TREE_GNOME_VILLAGE_FRUIT_TREE_PATCH:
                return "Tree gnome village";
            case FARMING_GUILD_TREE_PATCH:
            case FARMING_GUILD_FRUIT_TREE_PATCH:
                return "Farming Guild";
            case TAVERLEY_TREE_PATCH:
                return "Taverley";
            case FALADOR_TREE_PATCH:
                return "Falador";
            case LUMBRIDGE_TREE_PATCH:
                return "Lumbridge";
            case VARROCK_TREE_PATCH:
                return "Varrock";
            case BRIMHAVEN_FRUIT_TREE_PATCH:
                return "Brimhaven";
            case CATHERBY_FRUIT_TREE_PATCH:
                return "Catherby";
            case LLETYA_FRUIT_TREE_PATCH:
                return "Lletya";
            case FOSSIL_TREE_PATCH_A:
            case FOSSIL_TREE_PATCH_B:
            case FOSSIL_TREE_PATCH_C:
                return "Fossil Island";
            case AUBURNVALE_TREE_PATCH:
                return "Auburnvale";
            case KASTORI_FRUIT_TREE_PATCH:
                return "Kastori";
            case PRIFFDDINAS_CRYSTAL_TREE_PATCH:
                return "Prifddinas (Crystal)";
            case AVIUM_SAVANNAH_HARDWOOD_PATCH:
                return "Locus Oasis (Avium Savannah)";
            case ANGLERS_RETREAT_HARDWOOD_PATCH:
                return "Anglers' Retreat";
            default:
                return patchName(patch);
        }
    }

    static String patchSettingSection(Patch patch) {
        return patch.kind == TreeKind.HARD_TREE ? "Hardwood patches"
                : patch.kind == TreeKind.FRUIT_TREE ? "Fruit tree patches"
                : "Tree patches";
    }

    static String protectSettingName(Patch patch) {
        return patch.kind == TreeKind.HARD_TREE ? "Protect Hard trees"
                : patch.kind == TreeKind.FRUIT_TREE ? "Protect fruit trees"
                : "Protect trees";
    }

    private static String patchName(Patch patch) {
        return Text.titleCase(patch).replace("Priffddinas", "Prifddinas");
    }

    private boolean handlePlantingTree(Rs2TileObjectModel treePatch, Patch patch, FarmTreeRunConfig config) {
        // Skip if patch is not empty
        if (!isPatchEmpty(patch))
            return true;

        int saplingToUse = getSaplingToUse(patch, config);

        if (useCompostOnPatch(config, patch) && needsCompost(patch)) {
            boolean hasCompost = Rs2Inventory.hasItem(compostItemId);
            if (!hasCompost && !config.compostType().isReusable()) {
                hasCompost = withdrawCompostFromLeprechaun(config.compostType());
                if (!hasCompost) {
                    String message = leprechaunCompostStopReason(config.compostType());
                    Microbot.log(message);
                    SwingUtilities.invokeLater(() -> Microbot.showMessage(message));
                    shutdown();
                    return false;
                }
            }
            if (hasCompost && !applyCompost(treePatch.getId())) {
                Rs2Inventory.deselect();
                return false;
            }
        }

        if (!hasAction(patch.id, "Rake")) {
            Rs2Inventory.useItemOnObject(saplingToUse, treePatch.getId());
            sleepUntil(() -> !isPatchEmpty(patch), 5000);
            return !isPatchEmpty(patch);
        }
        Rs2Inventory.deselect();
        return false;
    }

    static final int MAX_COMPOST_ATTEMPTS = 3;
    private static final int COMPOST_TIMEOUT_MS = 10000;
    private Patch compostPatch;
    private int compostAttempts;
    private boolean compostApplied;

    private boolean needsCompost(Patch patch) {
        if (patch != compostPatch) {
            compostPatch = patch;
            compostAttempts = 0;
            compostApplied = false;
        }
        return !compostApplied && compostAttempts < MAX_COMPOST_ATTEMPTS;
    }

    private boolean applyCompost(int patchObjectId) {
        compostAttempts++;
        int compostBefore = Rs2Inventory.itemQuantity(compostItemId);
        int xpBefore = Microbot.getClient().getSkillExperience(Skill.FARMING);
        compostApplied = Rs2Inventory.useItemOnObject(compostItemId, patchObjectId)
                && sleepUntil(() -> Rs2Inventory.itemQuantity(compostItemId) < compostBefore
                || Microbot.getClient().getSkillExperience(Skill.FARMING) > xpBefore, COMPOST_TIMEOUT_MS);
        if (!compostApplied) {
            Microbot.log("[FarmTreeRun] " + compostNotConfirmedMessage(config.compostType(), compostPatch, compostAttempts));
        }
        return compostApplied;
    }

    static String compostNotConfirmedMessage(CompostType compostType, Patch patch, int attempt) {
        String patchName = patchName(patch);
        if (attempt < MAX_COMPOST_ATTEMPTS) {
            return compostType + " not confirmed on the " + patchName
                    + " (try " + attempt + " of " + MAX_COMPOST_ATTEMPTS + "). Trying again.";
        }
        return "Could not confirm " + compostType + " on the " + patchName + " after " + MAX_COMPOST_ATTEMPTS
                + " tries. Planting the sapling anyway. If the patch was already composted, you can ignore this; "
                + "otherwise this tree may grow without compost.";
    }

    private void handlePickingFruit(Rs2TileObjectModel fruitTreePatch, Patch patch, String exactAction) {
        System.out.println("Picking fruit...");
        if (!fruitTreePatch.click(exactAction)) return;
        // Wait for the picking to complete (player stops animating and patch no longer has the "Pick" action)
        sleepUntil(() -> !hasAction(fruitTreePatch.getId(), exactAction), 12000);
        handleNotingFruit(patch);
    }

    private void handleCheckHealth(Rs2TileObjectModel treePatch) {
        System.out.println("Checking health...");

        // Rake the patch
        if (!treePatch.click("Check-health")) return;
        sleepUntil(() -> !hasAction(treePatch.getId(), "Check-health"), 5000);
    }

    private void handleRakeAction(Rs2TileObjectModel treePatch) {
        System.out.println("Raking the patch...");

        if (!treePatch.click("Rake")) return;
        sleepUntil(() -> !hasAction(treePatch.getId(), "Rake"), 30000);
        sleep(400, 1200);
        if (Rs2Inventory.hasItem(ItemID.WEEDS)) {
            Rs2Inventory.dropAll(ItemID.WEEDS);
            sleepUntil(() -> !Rs2Inventory.hasItem(ItemID.WEEDS), 5000);
        }
    }

    private void handleChoppingTree(Rs2TileObjectModel treePatch, String exactAction) {
        if (exactAction == null) return;
        if (chooseAxe(Rs2Player.getRealSkillLevel(Skill.WOODCUTTING), id -> Rs2Inventory.hasItem(id) || Rs2Equipment.isWearing(id)) == null) {
            Microbot.log(NO_AXE_STOP_REASON);
            SwingUtilities.invokeLater(() -> Microbot.showMessage(NO_AXE_STOP_REASON));
            shutdown();
            return;
        }
        if (!treePatch.click(exactAction)) return;
        sleepUntil(Rs2Player::isAnimating, 5000);
        sleepUntil(() -> !hasAction(treePatch.getId(), exactAction) || !Rs2Player.isAnimating(3000), 60000);
    }

    private void handleClearAction(Rs2TileObjectModel treePatch) {
        System.out.println("Clearing dead tree...");

        boolean interactionSuccess = treePatch.click("Clear");
        if (!interactionSuccess) {
            System.out.println("Failed to interact with the tree patch to clear it.");
            return;
        }
        sleepUntil(() -> !hasAction(treePatch.getId(), "Clear"), 6000);
    }

    private void equipGraceful() {
        checkBeforeWithdrawAndEquip("GRACEFUL GLOVES");
        checkBeforeWithdrawAndEquip("GRACEFUL LEGS");
        checkBeforeWithdrawAndEquip("GRACEFUL CAPE");
        checkBeforeWithdrawAndEquip("GRACEFUL BOOTS");
        checkBeforeWithdrawAndEquip("GRACEFUL HOOD");
        checkBeforeWithdrawAndEquip("GRACEFUL TOP");
    }

    private void checkBeforeWithdrawAndEquip(String itemName) {
        if (!Rs2Equipment.isWearing(itemName)) {
            Rs2Bank.withdrawAndEquip(itemName);
            sleep(500, 1000);
        }
    }

    private boolean alreadyWearingGraceful() {
        return Rs2Equipment.isWearing("GRACEFUL LEGS")
                && Rs2Equipment.isWearing("GRACEFUL TOP")
                && Rs2Equipment.isWearing("GRACEFUL HOOD")
                && Rs2Equipment.isWearing("GRACEFUL BOOTS")
                && Rs2Equipment.isWearing("GRACEFUL GLOVES")
                && Rs2Equipment.isWearing("GRACEFUL CAPE");
    }

    private boolean shouldProtectTree(FarmTreeRunConfig config) {
        return config.protectTrees();
    }
    private boolean shouldProtectHardTree(FarmTreeRunConfig config) {
        return config.protectHardTrees();
    }
    private boolean shouldProtectFruitTree(FarmTreeRunConfig config) {
        return config.protectFruitTrees();
    }

    static boolean hasGardener(Patch patch) {
        return patch != Patch.PRIFFDDINAS_CRYSTAL_TREE_PATCH;
    }

    private static final int[][] AXES = {
            {ItemID.CRYSTAL_AXE, 71},
            {ItemID.CRYSTAL_AXE_INACTIVE, 71},
            {ItemID.CRYSTAL_FELLING_AXE, 71},
            {ItemID.CRYSTAL_FELLING_AXE_INACTIVE, 71},
            {ItemID._3RD_AGE_AXE, 61},
            {ItemID._3RD_AGE_FELLING_AXE, 61},
            {ItemID.INFERNAL_AXE, 61},
            {ItemID.INFERNAL_AXE_OR, 61},
            {ItemID.INFERNAL_AXE_OR_30347, 61},
            {ItemID.INFERNAL_AXE_UNCHARGED, 61},
            {ItemID.INFERNAL_AXE_UNCHARGED_25371, 61},
            {ItemID.INFERNAL_AXE_UNCHARGED_30348, 61},
            {ItemID.DRAGON_AXE, 61},
            {ItemID.DRAGON_AXE_OR, 61},
            {ItemID.DRAGON_AXE_OR_30352, 61},
            {ItemID.DRAGON_FELLING_AXE, 61},
            {ItemID.GILDED_AXE, 41},
            {ItemID.RUNE_AXE, 41},
            {ItemID.RUNE_FELLING_AXE, 41},
            {ItemID.ADAMANT_AXE, 31},
            {ItemID.ADAMANT_FELLING_AXE, 31},
            {ItemID.MITHRIL_AXE, 21},
            {ItemID.MITHRIL_FELLING_AXE, 21},
            {ItemID.BLACK_AXE, 11},
            {ItemID.BLACK_FELLING_AXE, 11},
            {ItemID.STEEL_AXE, 6},
            {ItemID.STEEL_FELLING_AXE, 6},
            {ItemID.IRON_AXE, 1},
            {ItemID.IRON_FELLING_AXE, 1},
            {ItemID.BRONZE_AXE, 1},
            {ItemID.BRONZE_FELLING_AXE, 1}
    };

    static Integer chooseAxe(int woodcuttingLevel, IntPredicate owned) {
        for (int[] axe : AXES) {
            if (woodcuttingLevel >= axe[1] && owned.test(axe[0])) return axe[0];
        }
        return null;
    }

    static final String NO_AXE_STOP_REASON = "Prifddinas crystal tree needs an axe to chop. "
            + "Bring, bank or wear any woodcutting axe you have the Woodcutting level for, or disable 'Prifddinas (Crystal)', then start again. Shut down.";

    private boolean isTreePatch(Patch patch) {
        return patch.kind == TreeKind.TREE;
    }

    private boolean isHardTreePatch(Patch patch) {
        return patch.kind == TreeKind.HARD_TREE;
    }

    private boolean isFruitTreePatch(Patch patch) {
        return patch.kind == TreeKind.FRUIT_TREE;
    }

    private boolean withdrawCompostFromLeprechaun(CompostType compostType) {
        return Rs2Leprechaun.withdrawCompost(compostType.getItemId());
    }

    static String leprechaunCompostStopReason(CompostType compostType) {
        return "Could not take " + compostType + " from the Tool Leprechaun. "
                + "Store " + compostType + " with the leprechaun, bring it in your inventory, or set 'Compost type' to None, then start again. Shut down.";
    }

    static String internalErrorStopReason(Throwable error) {
        return "Farm Tree Run stopped because of an internal error. Update the plugin from the Plugin Hub and start again. "
                + "If it happens again, report it with this detail: " + error;
    }

    private boolean useCompostOnPatch(FarmTreeRunConfig config, Patch patch) {
        if (config.compostType() == CompostType.NONE || compostItemId == null)
            return false;

        if (!hasGardener(patch))
            return true;

        if (!config.protectTrees() && patch.kind == TreeKind.TREE)
            return true;

        if (!config.protectHardTrees() && patch.kind == TreeKind.HARD_TREE)
            return true;

        return !config.protectFruitTrees() && patch.kind == TreeKind.FRUIT_TREE;
    }

    private List<BooleanSupplier> getSelectedTreePatches(FarmTreeRunConfig config) {
        if (!config.enableTrees()) return Collections.emptyList();
        List<BooleanSupplier> allTreePatches = List.of(
                config::faladorTreePatch,
                config::gnomeStrongholdTreePatch,
                config::lumbridgeTreePatch,
                config::taverleyTreePatch,
                config::varrockTreePatch,
                config::farmingGuildTreePatch,
                config::auburnTreePatch,
                config::priffddinasCrystalTreePatch
        );

        // Filter the patches to include only those that return true
        return allTreePatches.stream()
                .filter(BooleanSupplier::getAsBoolean) // Filter patches that return true
                .collect(Collectors.toList()); // Collect into a new list
    }

    private List<BooleanSupplier> getSelectedHardTreePatches(FarmTreeRunConfig config) {
        if (!config.enableHardTrees()) return Collections.emptyList();
        List<BooleanSupplier> allHardTreePatches = List.of(
                config::fossilTreePatch,
                config::fossilTreePatch,
                config::fossilTreePatch,
                config::aviumSavannahHardwoodPatch,
                config::anglersRetreatHardwoodPatch
        );

        // Filter the patches to include only those that return true
        return allHardTreePatches.stream()
                .filter(BooleanSupplier::getAsBoolean) // Filter patches that return true
                .collect(Collectors.toList()); // Collect into a new list
    }

    private List<BooleanSupplier> getSelectedFruitTreePatches(FarmTreeRunConfig config) {
        if (!config.enableFruitTrees()) return Collections.emptyList();
        List<BooleanSupplier> allFruitTreePatches = List.of(
                config::brimhavenFruitTreePatch,
                config::catherbyFruitTreePatch,
                config::farmingGuildFruitTreePatch,
                config::lletyaFruitTreePatch,
                config::gnomeStrongholdFruitTreePatch,
                config::treeGnomeVillageFruitTreePatch,
                config::kastoriFruitTreePatch
        );

        // Filter the patches to include only those that return true
        return allFruitTreePatches.stream()
                .filter(BooleanSupplier::getAsBoolean)
                .collect(Collectors.toList());
    }

    /**
     * Method to check whether player wants to use compost
     *
     * @param config
     * @return true if configured by player, else false
     */
    private boolean isCompostEnabled(FarmTreeRunConfig config) {
        if (config.compostType() == CompostType.NONE)
            return false;

        if (config.enableTrees() && config.priffddinasCrystalTreePatch()
                && Rs2Player.getSkillRequirement(Skill.FARMING, Patch.PRIFFDDINAS_CRYSTAL_TREE_PATCH.farmingLevel))
            return true;

        if (!getSelectedTreePatches(config).isEmpty() && !config.protectTrees())
            return true;

        if (!getSelectedHardTreePatches(config).isEmpty() && !config.protectHardTrees())
            return true;

        return !getSelectedFruitTreePatches(config).isEmpty() && !config.protectFruitTrees();
    }

    private boolean isPatchEmpty(Patch patch) {
        return isEmptyPatchComposition(visibleComposition(patch.getId()));
    }

    private static ObjectComposition visibleComposition(int objectId) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            ObjectComposition composition = Microbot.getClient().getObjectDefinition(objectId);
            if (composition == null) return null;
            return composition.getImpostorIds() == null ? composition : composition.getImpostor();
        }).orElse(null);
    }

    private static boolean hasAction(int objectId, String action) {
        ObjectComposition composition = visibleComposition(objectId);
        if (composition == null || composition.getActions() == null) return false;
        return Arrays.stream(composition.getActions()).anyMatch(a -> a != null && a.equalsIgnoreCase(action));
    }

    static boolean isEmptyPatchComposition(ObjectComposition composition) {
        if (composition == null || composition.getName() == null) return true;
        return composition.getName().toLowerCase().endsWith("patch");
    }

    private Integer getLinkedId(int id) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            ItemComposition comp = Microbot.getItemManager().getItemComposition(id);
            int linked = comp.getLinkedNoteId();
            return linked > 0 ? linked : null;
        }).orElse(null);
    }

    private int getInventoryQuantityIncludingLinked(int id) {
        int qty = Rs2Inventory.itemQuantity(id);
        Integer linked = getLinkedId(id);
        if (linked != null) qty += Rs2Inventory.itemQuantity(linked);
        return qty;
    }

    

    private static int getSaplingToUse(Patch patch, FarmTreeRunConfig config) {
        if (patch.getKind() == TreeKind.HARD_TREE) {
            return config.selectedHardTree().getSaplingId();

        } else if (patch == Patch.PRIFFDDINAS_CRYSTAL_TREE_PATCH) {
            return ItemID.CRYSTAL_SAPLING;

        } else return patch.kind == TreeKind.TREE ?
                config.selectedTree().getSaplingId() :
                config.selectedFruitTree().getSaplingId();
    }

    /**
     * Handles gardeners at new location because Gagex is not consistent,
     * and they introduce new action for each new gardener.
     * TODO: This method can be replaced/improved if we hardcode each gardener's id inside patch enum.
     * Note that Gagex is also not consistent with action names
     *
     * @return true if a farming guild gardener was found, else false
     */
    private boolean handleExoticGardeners() {
        var nikkie = Microbot.getRs2NpcCache().query().withName("Nikkie").nearestOnClientThread();

        var rosie = Microbot.getRs2NpcCache().query().withName("Rosie").nearestOnClientThread();

        String paymentAction = "";
        net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel npcToInteract = null;

        if (rosie == null && nikkie == null) {
            return false;
        } else if (nikkie != null && Rs2Player.distanceTo(nikkie.getWorldLocation()) <= 10) {
            npcToInteract = nikkie;
            paymentAction = "Pay (Fruit tree)";
        } else if (rosie != null && Rs2Player.distanceTo(rosie.getWorldLocation()) <= 10) {
            npcToInteract = rosie;
            paymentAction = "Pay (tree patch)";
        }

        if (npcToInteract != null) npcToInteract.click(paymentAction);
        return true;
    }

    @Override
    public void shutdown() {
        if(isRunning()) {
            super.shutdown();
            Microbot.stopPlugin(plugin);
        }
    }
}

/**
 * Tracks the farming patches from TimeTrackingPlugin.
 * Checks if specified patches are fully grown before going for run.
 * specified in the {@code ikiFarmConfig} object.
 *
 * @param config Configurations for this plugin. It should not be {@code null}.
 * @return {@code true} if all specified farming patches are fully grown and to check health,
 * {@code false} otherwise.
 */
//    private boolean trackFarmingPatches(ikiFarmConfig config) {
/// /        If fruit tree patch -> use compost (Can we use compost on weeded patch???)
/// /        If !weed on patch -> Use sapling on tree patch
/// /        Check if patch contains the planted tree. Can we use Runelite time tracking plugin?
//
//
//        TimeTrackingPlugin timeTrackingPlugin = (TimeTrackingPlugin) Microbot.getPlugin(TimeTrackingPlugin.class.getName());
//
//        FarmingWorld farmingWorld = timeTrackingPlugin.farmingTracker.farmingWorld;
//        WorldPoint location = client.getLocalPlayer().getWorldLocation();
//        Collection<FarmingRegion> newRegions = farmingWorld.getRegionsForLocation(location);
//        for (FarmingRegion region : newRegions) {
//            for (FarmingPatch patch : region.getPatches()) {
//                PatchPrediction prediction = timeTrackingPlugin.farmingTracker.predictPatch(patch);
//                Microbot.log(String.valueOf(prediction.getProduce()));
//                Microbot.log(String.valueOf(prediction.getCropState()));
//                Microbot.log(prediction.getStage() + "/" + prediction.getStages());
//            }
//        }
//
//        return true;
//    }
