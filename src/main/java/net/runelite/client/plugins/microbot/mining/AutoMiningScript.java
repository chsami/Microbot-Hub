package net.runelite.client.plugins.microbot.mining;

import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Constants;
import net.runelite.api.GameObject;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.Tile;
import net.runelite.api.WorldType;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.TileObjectType;
import net.runelite.client.plugins.microbot.mining.data.LocationOption;
import net.runelite.client.plugins.microbot.mining.data.MiningRockLocations;
import net.runelite.client.plugins.microbot.mining.data.Rocks;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.coords.Rs2WorldPoint;
import net.runelite.client.plugins.microbot.util.depositbox.Rs2DepositBox;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.player.Rs2Pvp;
import net.runelite.client.plugins.microbot.util.security.Login;
import net.runelite.client.plugins.microbot.util.walker.Rs2PathApi;
import net.runelite.client.plugins.microbot.util.walker.Rs2RouteRequest;
import net.runelite.client.plugins.microbot.util.walker.Rs2RouteResult;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.slf4j.event.Level;

import java.util.ArrayList;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;

enum State {
    MINING,
    RESETTING,
}

@Slf4j
public class AutoMiningScript extends Script {

    private static final int GEM_MINE_UNDERGROUND = 11410;
    private static final int PROGRESSIVE_ARRIVAL_DISTANCE = 3;
    static final long NO_ROCK_GRACE_MILLIS = 5000;
    State state = State.MINING;
    private static final List<Rocks> PROGRESSIVE_ROCKS = buildProgressiveRocks();
    private Rocks activeRock;
    private LocationOption activeLocation;
    private boolean minedAtAnchor;
    private boolean rockSeenAtAnchor;
    private long noRockSince;
    private boolean noRocksInRange;
    private BankLocation walkBackBank;
    private WorldPoint walkBackBankAnchor;

    public boolean run(AutoMiningConfig config) {
        initialPlayerLocation = null;
        walkBackBank = null;
        walkBackBankAnchor = null;
        minedAtAnchor = false;
        rockSeenAtAnchor = false;
        noRockSince = 0;
        noRocksInRange = false;
        activeRock = null;
        activeLocation = null;
        Rs2Antiban.resetAntibanSettings();
        Rs2Antiban.antibanSetupTemplates.applyMiningSetup();
        Rs2AntibanSettings.actionCooldownChance = 0.1;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!super.run()) return;
                if (!Microbot.isLoggedIn()) return;
                if (config.leagueMode() && Rs2Player.checkIdleLogout(Rs2Random.between(500, 1500))) {
                    int[] arrowKeys = { KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN };
                    Rs2Keyboard.keyPress(arrowKeys[Rs2Random.between(0, arrowKeys.length - 1)]);
                }
                if (Rs2AntibanSettings.actionCooldownActive) return;
                if (initialPlayerLocation == null) {
                    initialPlayerLocation = Rs2Player.getWorldLocation();
                }

                // Skip cycle if we don't have a valid location
                if (initialPlayerLocation == null) {
                    return;
                }

                updateActiveRock(config);

                if (config.progressiveMode() && state == State.MINING && ensureProgressiveLocation(config)) {
                    return;
                }

                if (activeRock == null || !activeRock.hasRequiredLevel()) {
                    Microbot.log("You do not have the required mining level to mine this ore.");
                    return;
                }

                if (Rs2Equipment.isWearing("Dragon pickaxe"))
                    Rs2Combat.setSpecState(true, 1000);

                if (Rs2Player.isMoving() || Rs2Player.isAnimating()) return;

                if (Rs2Player.getWorldLocation() == null) return;

                switch (state) {
                    case MINING:
                        if (Rs2Inventory.isFull()) {
                            state = State.RESETTING;
                            return;
                        }

                        if (activeRock == null) {
                            return;
                        }

                        // Check if we're too far from mining location - walk back first
                        if (initialPlayerLocation != null) {
                            int distanceFromStart = Rs2Player.getWorldLocation().distanceTo(initialPlayerLocation);
                            if (distanceFromStart > config.distanceToStray()) {
                                Microbot.status = "Walking back to mining location...";
                                Rs2Walker.walkTo(initialPlayerLocation, config.distanceToStray());
                                return;
                            }
                        }

                        if (handleNearbyPlayers(config)) return;

                        GameObject rock = findRock(config.distanceToStray());

                        if (rock != null) {
                            rockSeenAtAnchor = true;
                            noRockSince = 0;
                            noRocksInRange = false;
                        } else if (noRockSince == 0) {
                            noRockSince = System.currentTimeMillis();
                        }
                        long noRockMillis = rock != null ? 0 : System.currentTimeMillis() - noRockSince;

                        if (shouldReturnToAnchor(config.progressiveMode(), rock != null, minedAtAnchor, noRockMillis, Rs2Player.getWorldLocation().distanceTo(initialPlayerLocation))) {
                            Microbot.status = "No rocks in reach, walking to mining location...";
                            noRockSince = 0;
                            Rs2Walker.walkTo(initialPlayerLocation, PROGRESSIVE_ARRIVAL_DISTANCE);
                            return;
                        }

                        if (!noRocksInRange && shouldWarnNoRocksInRange(config.progressiveMode(), rock != null, rockSeenAtAnchor, noRockMillis)) {
                            noRocksInRange = true;
                            warnNoRocksInRange(config.distanceToStray());
                            updateStatus(config.progressiveMode());
                        }

                        if (rock != null) {
                            if (new Rs2TileObjectModel(rock).click()) {
                                minedAtAnchor = true;
                                waitForOreOrDepletion(rock);
                                Rs2Antiban.actionCooldown();
                                Rs2Antiban.takeMicroBreakByChance();
                            }
                        }
                        break;
                    case RESETTING:
                        List<String> itemNames = MiningBankRule.parseItemNames(config.itemsToBank());

                        if (config.useBank()) {
                            if (config.clayBracelet() && config.ORE() == Rocks.CLAY) {
                                if (!Rs2Bank.walkToBankAndUseBank(bankForWalkBack())) {
                                    return;
                                }

                                // deposit everything except a carried pickaxe to make room for bracelet of clay
                                if (Rs2Inventory.contains("pickaxe", false)) {
                                    Rs2Bank.depositAllExcept("pickaxe");
                                } else {
                                    Rs2Bank.depositAll();
                                }
                                sleepUntil(() -> !Rs2Inventory.isFull(), 3000);
                                if (Rs2Bank.hasItem(11074)) {
                                    Rs2Bank.withdrawAndEquip(11074);
                                }
                                else {
                                    log.info("You don't have any more bracelet of clays");
                                }
                                Rs2Bank.bankItemsAndWalkBackToOriginalPosition(itemNames, initialPlayerLocation, 0, config.distanceToStray());
                            }
                            else if (activeRock == Rocks.GEM && Rs2Player.getWorldLocation().getRegionID() == GEM_MINE_UNDERGROUND) {
                                if (Rs2DepositBox.openDepositBox()) {
                                    boolean hasGemBag = Rs2Inventory.contains("Open gem bag");
                                    if (hasGemBag) {
                                        Rs2Inventory.interact("Open gem bag", "Empty");
                                    }
                                    if (!itemNames.isEmpty()) {
                                        Rs2DepositBox.depositAll(i -> MiningBankRule.shouldBank(i.getName(), Arrays.asList(activeRock), itemNames));
                                    } else if (hasGemBag || Rs2Inventory.contains("pickaxe", false)) {
                                        Rs2DepositBox.depositAllExcept(Arrays.asList("pickaxe", "open gem bag"), false);
                                    } else {
                                        Rs2DepositBox.depositAll();
                                    }
                                    Rs2DepositBox.closeDepositBox();
                                }
                            } else if (Rocks.BASALT == activeRock) {
                                if (Rs2Walker.walkTo(2872, 3935, 0)) {
                                    Rs2Inventory.useItemOnNpc(ItemID.BASALT, NpcID.MY2ARM_SNOWFLAKE);
                                    Rs2Walker.walkTo(2841, 10339, 0);
                                }
                            } else {
                                if (!Rs2Bank.isOpen()) {
                                    if (!Rs2Bank.walkToBankAndUseBank(bankForWalkBack())) {
                                        return;
                                    }
                                    return;
                                }

                                if (itemNames.isEmpty()) {
                                    if (Rs2Inventory.contains("pickaxe", false)) {
                                        Rs2Bank.depositAllExcept("pickaxe");
                                    } else {
                                        Rs2Bank.depositAll();
                                    }
                                } else {
                                    List<Rocks> bankRocks = config.progressiveMode() ? PROGRESSIVE_ROCKS : Arrays.asList(activeRock);
                                    Rs2Bank.depositAll(i -> MiningBankRule.shouldBank(i.getName(), bankRocks, itemNames));
                                }

                                if (!Rs2Bank.closeBank())
                                    return;

                                Rs2Walker.walkTo(initialPlayerLocation, config.distanceToStray());
                            }

                        } else {
                            Rs2Inventory.dropAllExcept(false, config.interactOrder(), MiningBankRule.parseItemsToKeep(config.itemsToKeep()).toArray(new String[0]));
                        }

                        if (config.useBank()) {
                            minedAtAnchor = false;
                        }
                        noRockSince = 0;
                        state = State.MINING;
                        break;
                }
            } catch (Exception ex) {
                Microbot.log(ex.getMessage());
            }
        }, 0, 100, TimeUnit.MILLISECONDS);
        return true;
    }

    @Override
    public void shutdown() {
        super.shutdown();
        Rs2Antiban.resetAntibanSettings();
    }

    boolean handleNearbyPlayers(AutoMiningConfig config) {
        //code to change worlds if there are too many players in the distance to stray tiles
        int maxPlayers = config.maxPlayersInArea();
        if (maxPlayers <= 0) {
            return false;
        }
        WorldPoint localLocation = Rs2Player.getWorldLocation();
        if (localLocation == null) {
            return true;
        }
        long nearbyPlayers = Microbot.getClientThread().runOnClientThreadOptional(() ->
                        Microbot.getClient().getTopLevelWorldView().players().stream()
                                .filter(p -> p != null && p != Microbot.getClient().getLocalPlayer())
                                .filter(p -> {
                                    if (config.distanceToStray() == 0) {
                                        // Only count players standing on the same exact tile
                                        return p.getWorldLocation().equals(localLocation);
                                    }
                                    // Count players within distanceToStray
                                    return p.getWorldLocation().distanceTo(localLocation) <= config.distanceToStray();
                                })
                                // filter if players are using mining animation
                                .filter(p -> p.getAnimation() != -1)
                                .count())
                .orElse(0L);

        if (nearbyPlayers >= maxPlayers) {
            Microbot.status = "Too many players nearby. Hopping...";
            Rs2Random.waitEx(3200, 800); // Delay to avoid UI locking

            int world = Login.getRandomWorld(Rs2Player.isMember());
            boolean hopped = Microbot.hopToWorld(world);
            if (hopped) {
                Microbot.status = "Hopped to world: " + world;
                return true; // Exit current cycle after hop
            }
        }
        return false;
    }

    private BankLocation bankForWalkBack() {
        WorldPoint anchor = initialPlayerLocation;
        if (anchor == null) {
            return Rs2Bank.getNearestBank();
        }
        if (!anchor.equals(walkBackBankAnchor)) {
            walkBackBankAnchor = anchor;
            walkBackBank = nearestBankOnFoot(anchor);
            if (walkBackBank != null) {
                Microbot.log("Auto Mining: banking at " + walkBackBank + ", the closest bank on foot, so the walk back stays short.");
            } else {
                Microbot.log("Auto Mining: no bank within walking distance of the mining spot, using the nearest bank including teleports.");
            }
        }
        return walkBackBank != null ? walkBackBank : Rs2Bank.getNearestBank();
    }

    private static BankLocation nearestBankOnFoot(WorldPoint anchor) {
        List<BankLocation> banks = Arrays.stream(BankLocation.values())
                .filter(BankLocation::hasRequirements)
                .collect(Collectors.toList());
        if (banks.isEmpty()) {
            return null;
        }
        Set<WorldPoint> targets = banks.stream()
                .map(BankLocation::getWorldPoint)
                .collect(Collectors.toSet());
        Rs2RouteResult route = Rs2PathApi.plan(Rs2RouteRequest.toAny(anchor, targets)
                .withRefreshPolicy(Rs2RouteRequest.RefreshPolicy.ALWAYS)
                .withoutTeleports());
        return bankAtPathEnd(route.getPath(), banks);
    }

    static BankLocation bankAtPathEnd(List<WorldPoint> path, Collection<BankLocation> banks) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        WorldArea end = new WorldArea(path.get(path.size() - 1), 2, 2);
        return banks.stream()
                .filter(bank -> new WorldArea(bank.getWorldPoint(), 2, 2).intersectsWith2D(end))
                .findFirst()
                .orElse(null);
    }

    private GameObject findRock(int distance) {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        WorldPoint anchor = initialPlayerLocation;
        if (playerLocation == null || anchor == null || activeRock == null) {
            return null;
        }
        String rockName = activeRock.getName();
        List<GameObject> rocks = Microbot.getClientThread().runOnClientThreadOptional(() ->
                        gameObjectsNear(anchor, distance, rock -> rockName.equalsIgnoreCase(new Rs2TileObjectModel(rock).getName())))
                .orElse(Collections.emptyList());
        return RockSelector.nearestReachable(rocks,
                rock -> Rs2WorldPoint.quickDistance(playerLocation, rock.getWorldLocation()),
                rock -> Microbot.getClientThread().runOnClientThreadOptional(() -> new Rs2TileObjectModel(rock).isReachable()).orElse(false));
    }

    private void waitForOreOrDepletion(GameObject rock) {
        int startXp = Microbot.getClient().getSkillExperience(Skill.MINING);
        int rockId = rock.getId();
        WorldPoint rockLocation = rock.getWorldLocation();
        sleepUntil(() -> Microbot.getClient().getSkillExperience(Skill.MINING) != startXp
                || Rs2Inventory.isFull()
                || !isRockPresent(rockId, rockLocation), 5000);
    }

    private static boolean isRockPresent(int rockId, WorldPoint rockLocation) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> {
            WorldView worldView = Microbot.getClient().getTopLevelWorldView();
            LocalPoint localPoint = worldView == null ? null : LocalPoint.fromWorld(worldView, rockLocation);
            if (localPoint == null) {
                return false;
            }
            Tile tile = worldView.getScene().getTiles()[rockLocation.getPlane()][localPoint.getSceneX()][localPoint.getSceneY()];
            if (tile == null || tile.getGameObjects() == null) {
                return false;
            }
            for (GameObject gameObject : tile.getGameObjects()) {
                if (gameObject != null && gameObject.getId() == rockId) {
                    return true;
                }
            }
            return false;
        }).orElse(false);
    }

    private static List<Rocks> buildProgressiveRocks() {
        List<Rocks> rocks = new ArrayList<>(Arrays.asList(
                Rocks.TIN,
                Rocks.IRON,
                Rocks.COAL,
                Rocks.GOLD,
                Rocks.MITHRIL,
                Rocks.ADAMANTITE,
                Rocks.RUNITE
        ));
        return rocks;
    }

    private void updateActiveRock(AutoMiningConfig config) {
        Rocks rock = config.progressiveMode()
                ? PROGRESSIVE_ROCKS.stream()
                        .filter(Rocks::hasRequiredLevel)
                        .max(Comparator.comparingInt(Rocks::getMiningLevel))
                        .orElse(PROGRESSIVE_ROCKS.get(0))
                : config.ORE();

        if (rock != activeRock) {
            activeRock = rock;
            activeLocation = MiningRockLocations.getBestAccessibleLocation(rock);
            minedAtAnchor = false;
            rockSeenAtAnchor = false;
            noRockSince = 0;
            noRocksInRange = false;
            if (config.progressiveMode()) {
                warnIfWildernessLocation(rock, activeLocation);
            }
        } else if (activeLocation == null && config.progressiveMode()) {
            activeLocation = MiningRockLocations.getBestAccessibleLocation(rock);
            if (activeLocation != null) {
                warnIfWildernessLocation(rock, activeLocation);
            }
        }

        updateStatus(config.progressiveMode());
    }

    static String wildernessWarning(Rocks rock, LocationOption location, boolean membersWorld, boolean membersAccount) {
        if (location == null || location.getWorldPoint() == null) {
            return null;
        }
        int wildernessLevel = Rs2Pvp.getWildernessLevelFrom(location.getWorldPoint());
        if (wildernessLevel <= 0) {
            return null;
        }
        String advice = !membersWorld && membersAccount
                ? "If you don't want to go there, stop the script, then log in to a members world or turn off Progressive mode before you start it again."
                : "If you don't want to go there, stop the script, then turn off Progressive mode before you start it again.";
        return "Auto Mining: the nearest place to mine " + rock.getName()
                + (membersWorld ? "" : " on this free world")
                + " is " + location.getName().replace(" (Wilderness)", "")
                + ", in level " + wildernessLevel + " Wilderness. " + advice;
    }

    private void warnIfWildernessLocation(Rocks rock, LocationOption location) {
        boolean membersWorld = Microbot.getClient().getWorldType().contains(WorldType.MEMBERS);
        String warning = wildernessWarning(rock, location, membersWorld, membersWorld || Rs2Player.isMember());
        if (warning == null) {
            return;
        }
        Microbot.log(warning, Level.WARN);
        Microbot.getClientThread().invokeLater(() ->
                Microbot.getClient().addChatMessage(ChatMessageType.GAMEMESSAGE, "", "<col=ff0000>" + warning + "</col>", null));
    }

    private boolean ensureProgressiveLocation(AutoMiningConfig config) {
        if (activeLocation == null || activeLocation.getWorldPoint() == null) {
            return false;
        }

        WorldPoint targetPoint = activeLocation.getWorldPoint();

        if (!targetPoint.equals(initialPlayerLocation)) {
            initialPlayerLocation = targetPoint;
        }

        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        if (playerLocation == null) {
            return true;
        }

        int acceptableDistance = progressiveLeash(config.distanceToStray());
        int distanceToTarget = playerLocation.distanceTo(targetPoint);
        if (distanceToTarget > acceptableDistance) {
            if (Rs2Player.isMoving()) {
                return true;
            }

            Rs2Walker.walkTo(targetPoint, progressiveArrivalDistance(acceptableDistance));
            return true;
        }

        return false;
    }

    static int progressiveLeash(int distanceToStray) {
        return Math.max(1, distanceToStray);
    }

    static int progressiveArrivalDistance(int leash) {
        return Math.min(PROGRESSIVE_ARRIVAL_DISTANCE, leash);
    }

    static boolean shouldReturnToAnchor(boolean progressiveMode, boolean rockFound, boolean minedAtAnchor, long noRockMillis, int distanceFromAnchor) {
        return progressiveMode
                && !rockFound
                && !minedAtAnchor
                && noRockMillis >= NO_ROCK_GRACE_MILLIS
                && distanceFromAnchor > PROGRESSIVE_ARRIVAL_DISTANCE;
    }

    static boolean shouldWarnNoRocksInRange(boolean progressiveMode, boolean rockFound, boolean rockSeenAtAnchor, long noRockMillis) {
        return !progressiveMode
                && !rockFound
                && !rockSeenAtAnchor
                && noRockMillis >= NO_ROCK_GRACE_MILLIS;
    }

    static String noRocksInRangeMessage(String oreName, int distanceToStray) {
        String range = distanceToStray <= 0
                ? "next to the tile you started on (Distance to Stray is 0)"
                : "within " + distanceToStray + " tiles of where you started";
        return "Auto Mining: no " + oreName + " to mine " + range
                + ". If the rocks here are just mined out, it will carry on when they respawn."
                + " If there are none nearby, stop the script, stand next to the rocks and start it again, or turn on Progressive mode to let it walk to a mine for your Mining level.";
    }

    static String statusText(String oreName, String locationName, boolean progressiveMode, boolean noRocksInRange) {
        if (!progressiveMode && noRocksInRange) {
            return "Waiting for " + oreName + " - none in range. Stand at the rocks or turn on Progressive mode";
        }
        String place = progressiveMode && locationName != null ? locationName : "current area";
        return "Mining " + oreName + " @ " + place;
    }

    private void warnNoRocksInRange(int distanceToStray) {
        String warning = noRocksInRangeMessage(activeRock.getName(), distanceToStray);
        Microbot.log(warning, Level.WARN);
        Microbot.getClientThread().invokeLater(() ->
                Microbot.getClient().addChatMessage(ChatMessageType.GAMEMESSAGE, "", "<col=ff0000>" + warning + "</col>", null));
    }

    private void updateStatus(boolean progressiveMode) {
        String oreName = activeRock != null ? activeRock.getName() : "Unknown";
        String locationName = activeLocation != null ? activeLocation.getName() : null;
        Microbot.status = statusText(oreName, locationName, progressiveMode, noRocksInRange);
    }

    private static List<GameObject> gameObjectsNear(WorldPoint anchor, int distance, Predicate<GameObject> predicate) {
        LocalPoint anchorLocal = LocalPoint.fromWorld(Microbot.getClient().getTopLevelWorldView(), anchor);
        if (anchorLocal == null) {
            Player player = Microbot.getClient().getLocalPlayer();
            anchorLocal = player != null ? player.getLocalLocation() : null;
            if (anchorLocal == null) return Collections.emptyList();
        }
        LocalPoint from = anchorLocal;
        int maxDistance = Math.min(distance, Constants.SCENE_SIZE) * Perspective.LOCAL_TILE_SIZE;
        return Microbot.getRs2TileObjectCache().query()
                .fromWorldView()
                .ofType(TileObjectType.GAME)
                .toList().stream()
                .map(o -> (GameObject) o.getTileObject())
                .filter(o -> isWithin(from, o.getLocalLocation(), maxDistance))
                .filter(predicate)
                .sorted(Comparator.comparingInt(o -> o.getLocalLocation().distanceTo(from)))
                .collect(Collectors.toList());
    }

    private static boolean isWithin(LocalPoint anchor, LocalPoint location, int maxDistance) {
        if (maxDistance == 0) {
            int dx = Math.abs(anchor.getX() - location.getX());
            int dy = Math.abs(anchor.getY() - location.getY());
            return (dx == Perspective.LOCAL_TILE_SIZE && dy == 0) || (dy == Perspective.LOCAL_TILE_SIZE && dx == 0);
        }
        return location.distanceTo(anchor) <= maxDistance;
    }
}
