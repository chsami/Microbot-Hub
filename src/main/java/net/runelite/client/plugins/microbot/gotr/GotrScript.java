package net.runelite.client.plugins.microbot.gotr;

import com.google.common.collect.ImmutableList;
import net.runelite.api.*;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.models.TileObjectType;
import net.runelite.client.plugins.microbot.gotr.data.CellType;
import net.runelite.client.plugins.microbot.gotr.data.GuardianPortalInfo;
import net.runelite.client.plugins.microbot.gotr.data.Mode;
import net.runelite.client.plugins.microbot.gotr.data.RuneType;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spellbook;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.api.npc.models.Rs2NpcModel;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static net.runelite.client.plugins.microbot.Microbot.log;


public class GotrScript extends Script {

    public static long totalTime = 0;
    public static boolean shouldMineGuardianRemains = true;
    public static final String rewardPointRegex = "Total elemental energy:[^>]+>([\\d,]+).*Total catalytic energy:[^>]+>([\\d,]+).";
    public static final Pattern rewardPointPattern = Pattern.compile(rewardPointRegex);

    public static boolean isInMiniGame = false;
    public static final int portalId = ObjectID.PORTAL_43729;
    public static final int greatGuardianId = 11403;
    public static final Map<Integer, GuardianPortalInfo> guardianPortalInfo = new HashMap<>();
    public static Optional<Instant> nextGameStart = Optional.empty();
    public static final GotrPortalClock portalClock = new GotrPortalClock();
    public static final Set<GameObject> guardians = new HashSet<>();
    public static final List<GameObject> activeGuardianPortals = new ArrayList<>();
    public static NPC greatGuardian;
    public static int elementalRewardPoints;
    public static int catalyticRewardPoints;
    public static GotrState state;
    static GotrConfig config;
    String GUARDIAN_FRAGMENTS = "guardian fragments";
    String GUARDIAN_ESSENCE = "guardian essence";
    static final String UNCHARGED_CELL = "Uncharged cell";
    static final int MAX_UNCHARGED_CELLS = 10;
    static final long POWER_UP_RETRY_DELAY_MS = 5000;
    static final int PORTAL_ARROW_TOLERANCE = 1;

    boolean initCheck = false;
    boolean optimizedEssenceLoop = false;
    boolean cellTopUpFailed = false;
    long powerUpRetryAtMs = 0;

    static boolean useNpcContact = true;
    private final List<Integer> runeIds = ImmutableList.of(
            ItemID.NATURE_RUNE,
            ItemID.LAW_RUNE,
            ItemID.BODY_RUNE,
            ItemID.DUST_RUNE,
            ItemID.LAVA_RUNE,
            ItemID.STEAM_RUNE,
            ItemID.SMOKE_RUNE,
            ItemID.SOUL_RUNE,
            ItemID.WATER_RUNE,
            ItemID.AIR_RUNE,
            ItemID.EARTH_RUNE,
            ItemID.FIRE_RUNE,
            ItemID.MIND_RUNE,
            ItemID.CHAOS_RUNE,
            ItemID.DEATH_RUNE,
            ItemID.BLOOD_RUNE,
            ItemID.COSMIC_RUNE,
            ItemID.ASTRAL_RUNE,
            ItemID.MIST_RUNE,
            ItemID.MUD_RUNE,
            ItemID.WRATH_RUNE);

    private void initializeGuardianPortalInfo() {
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_AIR, new GuardianPortalInfo("AIR", 1, ItemID.AIR_RUNE, 26887, 4353, RuneType.ELEMENTAL, CellType.WEAK, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_MIND, new GuardianPortalInfo("MIND", 2, ItemID.MIND_RUNE, 26891, 4354, RuneType.CATALYTIC, CellType.WEAK, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_WATER, new GuardianPortalInfo("WATER", 5, ItemID.WATER_RUNE, 26888, 4355, RuneType.ELEMENTAL, CellType.MEDIUM, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_EARTH, new GuardianPortalInfo("EARTH", 9, ItemID.EARTH_RUNE, 26889, 4356, RuneType.ELEMENTAL, CellType.STRONG, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_FIRE, new GuardianPortalInfo("FIRE", 14, ItemID.FIRE_RUNE, 26890, 4357, RuneType.ELEMENTAL, CellType.OVERCHARGED, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_BODY, new GuardianPortalInfo("BODY", 20, ItemID.BODY_RUNE, 26895, 4358, RuneType.CATALYTIC, CellType.WEAK, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_COSMIC, new GuardianPortalInfo("COSMIC", 27, ItemID.COSMIC_RUNE, 26896, 4359, RuneType.CATALYTIC, CellType.MEDIUM, Microbot.getClientThread().runOnClientThreadOptional(() -> Quest.LOST_CITY.getState(Microbot.getClient())).orElse(null)));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_CHAOS, new GuardianPortalInfo("CHAOS", 35, ItemID.CHAOS_RUNE, 26892, 4360, RuneType.CATALYTIC, CellType.MEDIUM, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_NATURE, new GuardianPortalInfo("NATURE", 44, ItemID.NATURE_RUNE, 26897, 4361, RuneType.CATALYTIC, CellType.STRONG, QuestState.FINISHED));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_LAW, new GuardianPortalInfo("LAW", 54, ItemID.LAW_RUNE, 26898, 4362, RuneType.CATALYTIC, CellType.STRONG, Microbot.getClientThread().runOnClientThreadOptional(() -> Quest.TROLL_STRONGHOLD.getState(Microbot.getClient())).orElse(null)));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_DEATH, new GuardianPortalInfo("DEATH", 65, ItemID.DEATH_RUNE, 26893, 4363, RuneType.CATALYTIC, CellType.OVERCHARGED, Microbot.getClientThread().runOnClientThreadOptional(() -> Quest.MOURNINGS_END_PART_II.getState(Microbot.getClient())).orElse(null)));
        guardianPortalInfo.put(ObjectID.GUARDIAN_OF_BLOOD, new GuardianPortalInfo("BLOOD", 77, ItemID.BLOOD_RUNE, 26894, 4364, RuneType.CATALYTIC, CellType.OVERCHARGED, Microbot.getClientThread().runOnClientThreadOptional(() -> Quest.SINS_OF_THE_FATHER.getState(Microbot.getClient())).orElse(null)));
    }

    public boolean run(GotrConfig config) {
        this.config = config;
        // Static (and singleton-instance) state persists for the whole JVM session and leaks
        // across plugin disable/re-enable (see docs/PLUGIN_DEBUGGING_NOTES.md §5). Reset it here
        // so a restart behaves like a first start instead of inheriting a stale state machine.
        shouldMineGuardianRemains = true;
        isInMiniGame = false;
        state = null;
        nextGameStart = Optional.empty();
        portalClock.reset();
        elementalRewardPoints = 0;
        catalyticRewardPoints = 0;
        useNpcContact = true;
        initCheck = false;
        optimizedEssenceLoop = false;
        cellTopUpFailed = false;
        powerUpRetryAtMs = 0;
        guardians.clear();
        activeGuardianPortals.clear();
        greatGuardian = null;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!Microbot.isLoggedIn()) return;
                if (!super.run()) return;
                if (!isPlayerLocationKnown()) return;
                long startTime = System.currentTimeMillis();

                if (!initCheck) {
                    initializeGuardianPortalInfo();
                    if (!Rs2Magic.isSpellbook(Rs2Spellbook.LUNAR)) {
                        Microbot.log("Lunar spellbook not found...disabling npc contact");
                        useNpcContact = false;
                    }
                    initCheck = true;
                }

                if (!Rs2Inventory.hasItem("pickaxe") && !Rs2Equipment.isWearing("pickaxe")) {
                    log("You need to have a pickaxe before you can participate in this minigame.");
                    return;
                }

                checkPouches(Rs2Inventory.anyPouchUnknown(), 1500, 300);

                //IS INSIDE THE MINIGAME
                int timeToStart = 0;
                if (nextGameStart.isPresent()) {
                    timeToStart = ((int) ChronoUnit.SECONDS.between(Instant.now(), nextGameStart.get()));
                }

                if (Rs2Inventory.hasItem("portal talisman") && !Rs2Inventory.hasItem(GUARDIAN_ESSENCE) && !Rs2Inventory.anyPouchFull()) {
                    Rs2Inventory.drop("portal talisman");
                    log("Dropping portal talisman...");
                }
                //Repair colossal pouch asap to avoid disintegrate completely
                if (Rs2Inventory.hasItem("colossal pouch") && Rs2Inventory.hasDegradedPouch()) {
                    if (!repairPouches()) {
                        return;
                    }
                }

                GotrScript.isInMiniGame = !isOutsideBarrier() && isInMainRegion();


                if (isInMiniGame) {

                    if (usePortal()) return;

                    if (waitingForGameToStart(timeToStart)) return;
                    cellTopUpFailed = false;


                    if (!Rs2Inventory.hasItem("Uncharged cell") && !isInLargeMine() && !isInHugeMine()) {
                        takeUnchargedCells();
                        return;
                    }

                    //mine huge guardian remains
                    if (mineHugeGuardianRemain()) return;

                    if (powerUpGreatGuardian()) return;
                    if (repairCells()) return;


                    if (!shouldMineGuardianRemains) {
                        //Create fragments into whatever
                        if (isOutOfFragments()) return;

                        //deposit runes
                        if (depositRunesIntoPool()) return;

                        if (fillPouches()) {
                            craftGuardianEssences();
                            return;
                        }
                        if (!Rs2Inventory.isFull() && !optimizedEssenceLoop) {
                            if (leaveLargeMine()) return;

                            if (state == GotrState.CRAFT_GUARDIAN_ESSENCE && (Rs2Player.isAnimating() || Rs2Player.isMoving())) return;

                            if (craftGuardianEssences()) return;

                        } else if (Rs2Inventory.hasItem(GUARDIAN_ESSENCE)) {
                            if (leaveLargeMine()) return;
                            if (enterAltar()) return;
                        }
                    } else {
                        if (getGuardiansPower() > 70) {
                            if (Rs2Inventory.hasItemAmount(GUARDIAN_FRAGMENTS, Rs2Random.between(Rs2Inventory.emptySlotCount()+Rs2Inventory.getRemainingCapacityInPouches(), Rs2Inventory.emptySlotCount()+Rs2Inventory.getRemainingCapacityInPouches()+3))) {
                                shouldMineGuardianRemains = false;
                            }
                        } else {
                            if (Rs2Inventory.hasItemAmount(GUARDIAN_FRAGMENTS, config.maxFragmentAmount())) {
                                shouldMineGuardianRemains = false;
                            }
                        }
                        mineGuardianRemains();
                    }
                    return;
                }


                //IS NOT IN THE MINIGAME

                if (craftRunes()) return;

                if (enterMinigame()) return;

                if (waitForMinigameToStart()) return;


                long endTime = System.currentTimeMillis();
                totalTime = endTime - startTime;
                System.out.println("Total time for loop " + totalTime);

            } catch (Exception ex) {
                Microbot.log("Something went wrong in the GOTR Script: " + ex.getMessage() + ". If the script is stuck, please contact us on discord with this log.");
                ex.printStackTrace();
            }
        }, 0, 100, TimeUnit.MILLISECONDS);
        return true;
    }

    private boolean waitingForGameToStart(int timeToStart) {
        if (isInHugeMine() || portalClock.isRoundRunning()) return false;

        if (getStartTimer() > Rs2Random.randomGaussian(35, Rs2Random.between(1, 5)) || getStartTimer() == -1 || timeToStart > 10) {

            // A round just ended (or hasn't started yet) and this path runs instead of the
            // craft branch — bank any crafted runes into the pool before prepping for the next
            // game, so we never carry runes over.
            if (depositRunesIntoPool()) return true;

            if (shouldRestockCells(Rs2Inventory.itemQuantity(UNCHARGED_CELL), isInLargeMine(), cellTopUpFailed)) {
                // If in large mine and need cells, leave first
                if (isInLargeMine()) {
                    if (leaveLargeMine()) return true;
                }
                takeUnchargedCells();
                // Return to large mine if we were there before
                if (!isInLargeMine() && shouldMineGuardianRemains) {
                    if (Rs2Walker.walkTo(new WorldPoint(3632, 9503, 0), 20)) {
                        interactObject(ObjectID.RUBBLE_43724);
                        return true;
                    }
                }
            }

            repairPouches();
    
            if (!shouldMineGuardianRemains) return true;
    
            mineGuardianRemains();
            return true;
        }
        return false;
    }

    private boolean repairCells() {
        Rs2ItemModel cell = Rs2Inventory.get(CellType.PoweredCellList().stream().mapToInt(i -> i).toArray());
        if (cell == null || !isInMainRegion() || !isInMiniGame() || shouldMineGuardianRemains || isInLargeMine() || isInHugeMine()) {
            return false;
        }
        int cellTier = CellType.GetCellTier(cell.getId());
        // Identify the shield pylons by object id (CellType.GetShieldTier knows them all and
        // returns -1 for anything else). The previous filter matched on a name containing
        // "cell_tile", but the real pylon objects aren't named that, so the query always came
        // back empty — yet the method still returned true unconditionally below. That made the
        // main loop short-circuit at `if (repairCells()) return;` on every tick whenever a
        // powered cell was held, leaving the bot standing idle until the next game start. Match
        // by id, and only claim the tick when we actually place/use a cell.
        List<Rs2TileObjectModel> shieldCells = Microbot.getRs2TileObjectCache().query()
            .where(o -> CellType.GetShieldTier(o.getId()) >= 0)
            .toListOnClientThread();

        if (Rs2Inventory.hasItemAmount(GUARDIAN_ESSENCE, 10)) {
            for (Rs2TileObjectModel shieldCell : shieldCells) {
                if (CellType.GetShieldTier(shieldCell.getId()) < cellTier) {
                    Microbot.log("Upgrading power cell at " + shieldCell.getWorldLocation());
                    shieldCell.click("Place-cell");
                    sleepUntil(() -> !Rs2Player.isMoving());
                    return true;
                }
            }
        }
        Rs2TileObjectModel cellToUse = shieldCells.stream()
            .filter(o -> CellType.GetShieldTier(o.getId()) > 0)
            .findFirst().orElse(null);
        if (cellToUse != null) {
            cellToUse.click();
            log("Using cell with id " + cellToUse.getId());
            sleep(Rs2Random.randomGaussian(1000, 300));
            sleepUntil(() -> !Rs2Player.isMoving());
            return true;
        }
        // Nothing to place — don't pretend we handled the tick, or the loop will never craft.
        return false;
    }

    private boolean powerUpGreatGuardian() {
        if (!Rs2Inventory.hasItem("guardian stone") || shouldMineGuardianRemains || isInLargeMine() || isInHugeMine()) {
            return false;
        }

        Rs2NpcModel guardian = Microbot.getRs2NpcCache().query().withName("The great guardian").nearest();
        if (guardian == null) {
            return false;
        }

        if (!Rs2Npc.canWalkTo(guardian.getNpc(), 10)) {
            if (System.currentTimeMillis() < powerUpRetryAtMs) {
                return false;
            }
            log("Walking to the great guardian...");
            if (!Rs2Walker.walkUntil(guardian.getWorldLocation(), 10, () -> Rs2Npc.canWalkTo(guardian.getNpc(), 10))) {
                powerUpRetryAtMs = System.currentTimeMillis() + POWER_UP_RETRY_DELAY_MS;
                log("Could not reach the Great Guardian to use Power-up. Your guardian stones are kept and the bot will try again shortly.");
                return false;
            }
        }

        state = GotrState.POWERING_UP;
        if (!guardian.click("power-up")) {
            return false;
        }

        log("Powering up the great guardian...");
        int stonesBefore = Rs2Inventory.count("guardian stone");
        Global.sleepUntil(Rs2Player::isAnimating, 3000);
        Global.sleepUntil(() -> !Rs2Player.isAnimating(), 5000);
        sleep(Rs2Random.randomGaussian(Rs2Random.between(1000, 2000), Rs2Random.between(100, 300)));

        // Only hold the tick if we actually consumed a stone; otherwise let the loop continue.
        return Rs2Inventory.count("guardian stone") < stonesBefore;
    }


    private void takeUnchargedCells() {
        int heldCells = Rs2Inventory.itemQuantity(UNCHARGED_CELL);
        if (heldCells >= MAX_UNCHARGED_CELLS) {
            return;
        }
        // Drop one guardian essence if inventory is full
        if (heldCells == 0 && Rs2Inventory.isFull()) {
            if (Rs2Inventory.drop(ItemID.GUARDIAN_ESSENCE)) {
                Microbot.log("Dropped one Guardian essence to make space for Uncharged cell");
            }
        }

        boolean clicked = interactObject(ObjectID.UNCHARGED_CELLS_43732, "Take-10");
        if (heldCells == 0) {
            log("Taking uncharged cells...");
        } else {
            log("Topping up Uncharged cells (" + heldCells + " -> " + MAX_UNCHARGED_CELLS + ")...");
        }
        Rs2Player.waitForAnimation();
        if (!clicked || heldCells == 0) {
            return;
        }
        if (!sleepUntil(() -> Rs2Inventory.itemQuantity(UNCHARGED_CELL) > heldCells, 3000)) {
            cellTopUpFailed = true;
            log("The cell table did not top up your " + heldCells + " Uncharged cells. Continuing with " + heldCells + ".");
        }
    }

    static boolean shouldRestockCells(int heldCells, boolean inLargeMine, boolean topUpFailed) {
        if (heldCells >= MAX_UNCHARGED_CELLS) {
            return false;
        }
        if (heldCells == 0) {
            return true;
        }
        return !inLargeMine && !topUpFailed;
    }

    private boolean usePortal() {
        if (isInHugeMine() || !shouldTakePortal(Rs2Inventory.count(GUARDIAN_ESSENCE), config.maxAmountEssence())) return false;
        Rs2TileObjectModel portal = findHintedPortal();
        if (portal == null) return false;
        if (leaveLargeMine()) return true;
        WorldPoint portalPoint = portal.getWorldLocation();
        if (portalPoint == null) return false;
        Rs2Walker.walkFastCanvas(portalPoint);
        sleepUntil(Rs2Player::isMoving);
        if (!portal.click()) return false;
        log("Found a portal spawn...interacting with it...");
        Rs2Player.waitForWalking();
        sleepUntil(() -> isInHugeMine());
        sleepUntil(() -> getGuardiansPower() > 0);
        return true;
    }

    private Rs2TileObjectModel findHintedPortal() {
        if (!Microbot.getClient().hasHintArrow()) return null;
        WorldPoint arrowPoint = Microbot.getClient().getHintArrowPoint();
        Rs2TileObjectModel portal = Microbot.getRs2TileObjectCache().query().withId(portalId).nearest(arrowPoint, PORTAL_ARROW_TOLERANCE);
        WorldPoint portalPoint = portal == null ? null : portal.getWorldLocation();
        return isLivePortalArrow(arrowPoint, portalPoint, portalClock.isRoundRunning()) ? portal : null;
    }

    static boolean isLivePortalArrow(WorldPoint arrowPoint, WorldPoint portalPoint, boolean roundRunning) {
        return roundRunning
                && arrowPoint != null
                && portalPoint != null
                && arrowPoint.distanceTo(portalPoint) <= PORTAL_ARROW_TOLERANCE;
    }

    static boolean shouldTakePortal(int essenceHeld, int maxEssence) {
        return essenceHeld < maxEssence;
    }

    static boolean isOutOfFragments(boolean hasFragments, boolean inventoryFull) {
        return !hasFragments && !inventoryFull;
    }

    static boolean hasFragmentsToFillInventory(int fragments, int emptySlots, int pouchCapacity) {
        return fragments >= emptySlots + pouchCapacity;
    }

    static boolean shouldMineLargeRemains(int fragments, int maxFragments, boolean roundRunning, int secondsSincePortal) {
        if (fragments >= maxFragments) {
            return false;
        }
        if (secondsSincePortal == -1) {
            return !roundRunning;
        }
        return secondsSincePortal < 85;
    }

    private boolean depositRunesIntoPool() {
        if (!config.shouldDepositRunes()
                || !Rs2Inventory.hasItem(runeIds.stream().mapToInt(i -> i).toArray())
                || isInLargeMine() || isInHugeMine()) {
            return false;
        }
        if (Rs2Player.isMoving()) return true;
        // Walk-first interaction, but only claim the tick when the pool actually exists — otherwise
        // return false so we never lock the loop standing around holding runes. Dropped the old
        // !isFull / !optimizedEssenceLoop guards: they skipped exactly the end-of-round case, where
        // a full inventory of crafted runes would otherwise never be deposited and carried into the
        // next round.
        Rs2TileObjectModel pool = Microbot.getRs2TileObjectCache().query().withId(ObjectID.DEPOSIT_POOL).nearest();
        if (pool == null) return false;
        if (interactObject(pool, null)) {
            log("Deposit runes into pool...");
            sleep(600, 2400);
        }
        return true;
    }

    private boolean enterAltar() {
        GameObject availableAltar = getAvailableAltars().stream().findFirst().orElse(null);
        if (availableAltar != null && !Rs2Player.isMoving()) {
            log("Entering with altar " + availableAltar.getId());
            new Rs2TileObjectModel(availableAltar).click();
            state = GotrState.ENTER_ALTAR;
            Global.sleepUntil(() -> !isInMainRegion() || !Objects.equals(getAvailableAltars().stream().findFirst().orElse(null), availableAltar), 5000);
            sleep(Rs2Random.randomGaussian(1000, 300));

            return true;
        }
        return false;
    }

    private boolean craftGuardianEssences() {
        if (interactObject(ObjectID.WORKBENCH_43754)) {
            state = GotrState.CRAFT_GUARDIAN_ESSENCE;
            sleep(Rs2Random.randomGaussian(Rs2Random.between(600, 900), Rs2Random.between(150, 300)));
            log("Crafting guardian essences...");
            return true;
        }
       return false;
    }

    private boolean leaveLargeMine() {
        if (isInLargeMine()) {
            interactObject(ObjectID.RUBBLE_43726);
            Rs2Player.waitForAnimation();
            log("Leaving large mine...");
            state = GotrState.LEAVING_LARGE_MINE;
            return true;
        }
        return false;
    }

    private boolean fillPouches() {
        if (Rs2Inventory.isFull() && Rs2Inventory.anyPouchEmpty() && getGuardiansPower() < 90) {
            Rs2Inventory.fillPouches();
            sleep(Rs2Random.randomGaussian(600, 300));
            return true;
        }
        return false;
    }

    private boolean isOutOfFragments() {
        if (isOutOfFragments(Rs2Inventory.hasItem(GUARDIAN_FRAGMENTS), Rs2Inventory.isFull())) {
            shouldMineGuardianRemains = true;
            if(!Rs2Inventory.hasItem(GUARDIAN_FRAGMENTS))
                log("Memorize that we no longer have guardian fragments...");

            return true;
        }
        shouldMineGuardianRemains = false;
        return false;
    }

    private boolean craftRunes() {
        if (!isInMainRegion() && isInMiniGame()) {
            Rs2TileObjectModel rcAltar = findRcAltar();
            if (rcAltar != null) {
                if (Rs2Player.isMoving()) return true;
                if (Rs2Inventory.anyPouchFull() && !Rs2Inventory.isFull()) {
                    Rs2Inventory.emptyPouches();
                    Rs2Inventory.waitForInventoryChanges(5000);
                    sleep(Rs2Random.randomGaussian(350, 150));
                }
                if (Rs2Inventory.hasItem(GUARDIAN_ESSENCE)) {
                    state = GotrState.CRAFTING_RUNES;
                    optimizedEssenceLoop = false;
                    interactObject(rcAltar, null);
                    log("Crafting runes on altar " + rcAltar.getId());
                    sleep(Rs2Random.randomGaussian(Rs2Random.between(1000, 1500), 300));
                } else if (!Rs2Player.isMoving()) {
                    state = GotrState.LEAVING_ALTAR;
                    Rs2TileObjectModel rcPortal = findPortalToLeaveAltar();
                    if (interactObject(rcPortal, null)) {
                        log("Leaving the altar...");
                        sleepUntilTrue(GotrScript::isInMainRegion,100,10000);
                        sleep(Rs2Random.randomGaussian(750, 150));
                    }
                }
                return true;
            }
        }
        return false;
    }

    private static boolean waitForMinigameToStart() {
        if (!isInMainRegion()) {
            Rs2TileObjectModel rcPortal = findPortalToLeaveAltar();
            if (rcPortal != null && interactObject(rcPortal, null)) {
                state = GotrState.LEAVING_ALTAR;
                return true;
            }
        }
        resetPlugin();
        if (state != GotrState.WAITING) {
            state = GotrState.WAITING;
            log("Make sure to start the script near the minigame barrier.");
            interactObject(ObjectID.BARRIER_43849, "Peek");
        }
        return state == GotrState.WAITING;
    }

    private static boolean enterMinigame() {
        if (interactObject(ObjectID.BARRIER_43700, "quick-pass")) {
            Rs2Player.waitForWalking();
            state = GotrState.ENTER_GAME;
            GotrScript.shouldMineGuardianRemains = true;
            portalClock.reset();
            log("Entering game...");
            return true;
        }
        return false;
    }

    private void checkPouches(boolean anyPouchUnknown, int mean, int stddev) {
        if (anyPouchUnknown) {
            Rs2Inventory.checkPouches();
            sleep(Rs2Random.randomGaussian(mean, stddev));
        }
    }

    private boolean mineHugeGuardianRemain() {
        if (isInHugeMine()) {
            if (getGuardiansPower() == 0) {
                repairPouches();
                leaveHugeMine();
                optimizedEssenceLoop = false;
                return false;
            }
            if (!Rs2Inventory.isFull()) {
                if (!Rs2Player.isAnimating()) {
                    interactObject(ObjectID.HUGE_GUARDIAN_REMAINS);
                    Rs2Player.waitForAnimation();
                    if (!Rs2Player.isAnimating())
                        interactObject(ObjectID.HUGE_GUARDIAN_REMAINS);
                }
            } else {
                if (Rs2Inventory.allPouchesFull()) {
                    if(Rs2Inventory.hasItem("guardian stone"))
                        optimizedEssenceLoop = true;
                    leaveHugeMine();
                } else {
                    Rs2Inventory.fillPouches();
                    sleep(Rs2Random.randomGaussian(Rs2Random.between(600, 1200), Rs2Random.between(100, 300)));
                    if (!Rs2Inventory.isFull()) {
                        interactObject(ObjectID.HUGE_GUARDIAN_REMAINS);
                    }
                }
            }
            return true;
        }
        return false;
    }

    private void mineGuardianRemains() {
        if (findHintedPortal() != null)
            return;
        if (Rs2Inventory.isFull()) {
            shouldMineGuardianRemains = false;
            return;
        }
        state = GotrState.MINE_LARGE_GUARDIAN_REMAINS;
        if (isInHugeMine()) {
            leaveHugeMine();
            return;
        }
        if (Rs2Player.getSkillRequirement(Skill.AGILITY, 56)
                && shouldMineLargeRemains(Rs2Inventory.itemQuantity(GUARDIAN_FRAGMENTS), config.maxFragmentAmount(), portalClock.isRoundRunning(), portalClock.secondsSincePortal(Instant.now()))
                && !Rs2Inventory.hasItem(GUARDIAN_ESSENCE)) {
            if (!isInLargeMine() && !isInHugeMine() && (!Rs2Inventory.hasItem(GUARDIAN_FRAGMENTS) || getStartTimer() == -1)) {
                if (Rs2Walker.walkTo(new WorldPoint(3632, 9503, 0), 20)) {
                    log("Traveling to large mine...");
                    interactObject(ObjectID.RUBBLE_43724);
                    if (sleepUntil(Rs2Player::isAnimating)) {
                        sleepUntil(GotrScript::isInLargeMine);
                        if (isInLargeMine()) {
                            sleep(Rs2Random.randomGaussian(Rs2Random.between(2000, 2400), Rs2Random.between(100, 300)));
                            log("Interacting with large guardian remains...");
                            interactObject(ObjectID.LARGE_GUARDIAN_REMAINS);
                            sleepGaussian(1200, 150);
                        }
                    }
                }
                sleepGaussian(600, 150);
            } else {
                if (!Rs2Player.isAnimating() && getStartTimer() != -1) {
                    if (Rs2Equipment.isWearing("dragon pickaxe")) {
                        Rs2Combat.setSpecState(true, 1000);
                    }
                    checkPouches(Rs2Random.between(1, 20) == 2, Rs2Random.between(100, 600), Rs2Random.between(100, 300));

                    repairPouches();
                    interactObject(ObjectID.LARGE_GUARDIAN_REMAINS);
                    sleepGaussian(1200, 150);
                }
            }
        } else {
            //guardian parts
            if (isInLargeMine()) {
                shouldMineGuardianRemains = false;
                leaveLargeMine();
                return;
            }
            if (hasFragmentsToFillInventory(Rs2Inventory.itemQuantity(GUARDIAN_FRAGMENTS), Rs2Inventory.emptySlotCount(), Rs2Inventory.getRemainingCapacityInPouches())) {
                shouldMineGuardianRemains = false;
                return;
            }
            if (!Rs2Player.isAnimating() && getStartTimer() != -1) {
                if (Rs2Equipment.isWearing("dragon pickaxe")) {
                    Rs2Combat.setSpecState(true, 1000);
                }
                repairPouches();
                interactObject(ObjectID.GUARDIAN_PARTS_43716);
                sleepGaussian(1200, 150);
                // we can assume that if the player is mining within the startTimer range, he will get enough guardian remains for the game
                shouldMineGuardianRemains = false;
            }
        }
    }

    private void leaveHugeMine() {
        interactObject(38044);
        log("Leave huge mine...");
        Global.sleepUntil(() -> !isInHugeMine(), 5000);

    }

    private static boolean repairPouches() {
        if (!useNpcContact) {
            repairWithCordelia();
            return true;
        }
        if (Rs2Inventory.hasDegradedPouch()) {
            return Rs2Magic.repairPouchesWithLunar();
        }
        return false;
    }

    /**
     * Repair pouch by talking to cordelia
     * make sure to have the repair unlocked for 25 pearls
     */
    private static void repairWithCordelia() {
        if (!Rs2Inventory.hasDegradedPouch()) return;
        if (!Rs2Inventory.hasItem(ItemID.ABYSSAL_PEARLS)) return;
        Rs2NpcModel pouchRepairNpc = Microbot.getRs2NpcCache().query().withId(NpcID.APPRENTICE_CORDELIA_12180).nearest();
        if (pouchRepairNpc == null) return;
        if (!Rs2Npc.hasAction(pouchRepairNpc.getId(), "Repair")) return;
        if (!Rs2Npc.canWalkTo(pouchRepairNpc.getNpc(), 10)) return;
        if (!pouchRepairNpc.click("Repair")) return;

        Microbot.log("Repairing pouches...");

        Global.sleepUntil(() -> {
            Rs2Dialogue.clickContinue();
            return !Rs2Inventory.hasDegradedPouch();
        }, 10000);

    }

    @Override
    public void shutdown() {
        state = null;
        super.shutdown();
    }

    public static boolean isOutsideBarrier() {
        int outsideBarrierY = 9482;
        WorldPoint location = Rs2Player.getWorldLocation();
        return location != null
                && location.getY() <= outsideBarrierY
                && location.getRegionID() == 14484;
    }

    public  static boolean isInLargeMine() {
        int largeMineX = 3637;
        WorldPoint location = Rs2Player.getWorldLocation();
        return location != null
                && location.getRegionID() == 14484
                && location.getX() >= largeMineX;
    }

    public  boolean isInHugeMine() {
        int hugeMineX = 3594;
        WorldPoint location = Rs2Player.getWorldLocation();
        return location != null
                && location.getRegionID() == 14484
                && location.getX() <= hugeMineX;
    }

    static boolean isActiveAltarRenderable(Renderable renderable) {
        if (!(renderable instanceof DynamicObject)) {
            return false;
        }
        Animation animation = ((DynamicObject) renderable).getAnimation();
        return animation != null && animation.getId() == 9363;
    }

    public static boolean isGuardianPortal(GameObject gameObject) {
        return guardianPortalInfo.containsKey(gameObject.getId());
    }

    public ItemManager getItemManager() {
        return Microbot.getItemManager();
    }

    public boolean isInMiniGame() {
        int parentWidgetId = 48889857;
        Widget elementalRuneWidget = Microbot.getClient().getWidget(parentWidgetId);
        return elementalRuneWidget != null;
    }

    static boolean isPlayerLocationKnown() {
        return Rs2Player.getWorldLocation() != null;
    }

    public static boolean isInMainRegion() {
        WorldPoint location = Rs2Player.getWorldLocation();
        return location != null && location.getRegionID() == 14484;
    }

    public static int getStartTimer() {
        Widget timerWidget = Rs2Widget.getWidget(48889861);
        if (timerWidget != null) {
            String timer = timerWidget.getText();
            if (timer == null) return -1;
            // Split the timer string into minutes and seconds
            String[] timeParts = timer.split(":");

            // Ensure there are two parts (minutes and seconds)
            if (timeParts.length == 2) {
                int minutes = Integer.parseInt(timeParts[0]);
                int seconds = Integer.parseInt(timeParts[1]);

                // Convert the timer to total seconds
                int totalSeconds = (minutes * 60) + seconds;
                return totalSeconds;
            }
        }
        return -1;
    }

    public static int getTimeSincePortal() {
        if(getStartTimer() == -1) {
            return -1;
        }
        return portalClock.secondsSincePortal(Instant.now());

    }

    public static List<GameObject> getAvailableAltars() {
        int elementalPoints = elementalRewardPoints;
        int catalyticPoints = catalyticRewardPoints;
        List<GameObject> availableAltars = gameObjectsNearPlayer().stream()
                .filter(x -> {

                    if (!guardianPortalInfo.containsKey(x.getId())) return false;

                    GuardianPortalInfo portalInfo = GotrScript.guardianPortalInfo.get(x.getId());

                    if (portalInfo.getRequiredLevel()
                            > Microbot.getClient().getBoostedSkillLevel(Skill.RUNECRAFT)) {
                        Microbot.log("Filtered altar " + portalInfo.getName() + " – insufficient RC level");
                        return false;
                    }
                    if (portalInfo.getQuestState() != QuestState.FINISHED) {
                        Microbot.log("Filtered altar " + portalInfo.getName() + " – quest not complete");
                        return false;
                    }

                    if (!isActiveAltarRenderable(x.getRenderable())) {
                        return false;
                    }
                    Microbot.log("Adding " + portalInfo.getName() + " to list of available altars");
                    return true;

                })
                .collect(Collectors.toList());

        Microbot.log("Found " + availableAltars.size() + " active altars after filtering.");

        return sortAltarsByMode(availableAltars, config.Mode(), elementalPoints, catalyticPoints);
    }

    static List<GameObject> sortAltarsByMode(List<GameObject> availableAltars, Mode mode, int elementalPoints, int catalyticPoints) {
        if (mode == Mode.POINTS) {
            // Sort by strongest → weakest CellType; if equal, fall back to balancing points
            Microbot.log("Sorting by CellType (strongest→weakest) for POINTS mode...");
            return availableAltars.stream()
                    .sorted(
                            Comparator.<GameObject>comparingInt(
                                            o -> GotrScript.guardianPortalInfo.get(o.getId()).getCellType().ordinal()
                                    ).reversed()
                                    .thenComparingInt(o -> {
                                        RuneType rt = GotrScript.guardianPortalInfo.get(o.getId()).getRuneType();
                                        boolean preferElemental = elementalPoints < catalyticPoints;
                                        return ((preferElemental && rt == RuneType.ELEMENTAL) ||
                                                (!preferElemental && rt == RuneType.CATALYTIC)) ? 0 : 1;
                                    })
                    )
                    .peek(o -> Microbot.log("Altar " +
                            GotrScript.guardianPortalInfo.get(o.getId()).getName() + " – " +
                            GotrScript.guardianPortalInfo.get(o.getId()).getCellType()))
                    .collect(Collectors.toList());
        }

        RuneType preferredRuneType = preferredRuneType(mode, elementalPoints, catalyticPoints);
        if (preferredRuneType == null) {
            Microbot.log("Returning unsorted altars (default mode).");
            return availableAltars;
        }

        Microbot.log("We have " + elementalPoints + " elemental and " + catalyticPoints
                + " catalytic points, sorting for " + mode + " mode (" + preferredRuneType + " priority)");

        return availableAltars.stream()
                .sorted(Comparator.comparingInt(
                        o -> GotrScript.guardianPortalInfo.get(o.getId()).getRuneType() == preferredRuneType ? 0 : 1))
                .collect(Collectors.toList());
    }

    static RuneType preferredRuneType(Mode mode, int elementalPoints, int catalyticPoints) {
        if (mode == null) {
            return null;
        }
        switch (mode) {
            case ELEMENTAL:
                return RuneType.ELEMENTAL;
            case CATALYTIC:
                return RuneType.CATALYTIC;
            case BALANCED:
                return elementalPoints < catalyticPoints ? RuneType.ELEMENTAL : RuneType.CATALYTIC;
            default:
                return null;
        }
    }

    private int getGuardiansPower() {
        Widget pWidget = Rs2Widget.getWidget(48889874);
        if (pWidget == null) {
            return 0;
        }

        Matcher matcher = Pattern.compile("(\\d+)%").matcher(pWidget.getText());

        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    public static void resetPlugin() {
        guardians.clear();
        activeGuardianPortals.clear();
        greatGuardian = null;
        Microbot.getClient().clearHintArrow();
    }

    /**
     * Walk-first object interaction.
     *
     * <p>The migrated Queryable API ({@code cache.query().interact(id, action)}) resolves
     * {@code nearestReachable()} and clicks at the player's current tile — it does NOT walk into
     * range. The legacy {@code interact(id, action)} auto-walked when the target was
     * more than 51 tiles away. After the query-API migration GOTR lost that auto-walk, so any
     * interaction issued while out of range silently no-ops every tick and the bot just stands
     * there (see docs/PLUGIN_DEBUGGING_NOTES.md §3). This restores the legacy behaviour: web-walk
     * when far, hand off to the game's click-to-walk once close.
     */
    private static boolean interactObject(int id) {
        return interactObject(id, null);
    }

    private static boolean interactObject(int id, String action) {
        return interactObject(Microbot.getRs2TileObjectCache().query().withId(id).nearest(), action);
    }

    private static boolean interactObject(Rs2TileObjectModel obj, String action) {
        if (obj == null) return false;
        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        WorldPoint objLoc = obj.getWorldLocation();
        if (playerLoc != null && objLoc != null && playerLoc.distanceTo(objLoc) > 51) {
            log("Object " + obj.getId() + " is " + playerLoc.distanceTo(objLoc) + " tiles away, walking into range...");
            Rs2Walker.walkTo(objLoc);
            return false;
        }
        // In click range: drop any lingering web-walk target so the game's click-to-walk drives
        // the final approach, then interact.
        Rs2Walker.setTarget(null);
        return (action == null || action.isEmpty()) ? obj.click() : obj.click(action);
    }

    public static Rs2TileObjectModel findRcAltar() {
        return Microbot.getRs2TileObjectCache().query().withIds(
                ObjectID.ALTAR_34760, ObjectID.ALTAR_34761, ObjectID.ALTAR_34762, ObjectID.ALTAR_34763, ObjectID.ALTAR_34764,
                ObjectID.ALTAR_34765, ObjectID.ALTAR_34766, ObjectID.ALTAR_34767, ObjectID.ALTAR_34768, ObjectID.ALTAR_34769, ObjectID.ALTAR_34770,
                ObjectID.ALTAR_34771, ObjectID.ALTAR_34772, ObjectID.ALTAR_43479).nearest();
    }

    public static Rs2TileObjectModel findPortalToLeaveAltar() {
        return Microbot.getRs2TileObjectCache().query().withIds(
                ObjectID.PORTAL_34748, ObjectID.PORTAL_34749, ObjectID.PORTAL_34750, ObjectID.PORTAL_34751, ObjectID.PORTAL_34752,
                ObjectID.PORTAL_34753, ObjectID.PORTAL_34754, ObjectID.PORTAL_34755, ObjectID.PORTAL_34756, ObjectID.PORTAL_34757, ObjectID.PORTAL_34758,
                ObjectID.PORTAL_34758, ObjectID.PORTAL_34759, ObjectID.PORTAL_43478).nearest();
    }
    public static boolean leaveMinigame() {
        GotrScript.isInMiniGame = !isOutsideBarrier() && isInMainRegion(); 
        if (!isInMiniGame) {
            return true;    // Already outside the minigame, successfully left     
        }
        if(isInLargeMine()) {
            interactObject(ObjectID.RUBBLE_43726);
            Rs2Player.waitForAnimation();
            sleepUntil(()-> !isInLargeMine());
            if (isInLargeMine()){
                log("Failed to leave large mine, retrying...");
                return false;
            }

        }
        interactObject(ObjectID.BARRIER_43700, "quick-pass");
        Rs2Player.waitForWalking();
        sleepUntil( ()-> {return !(!isOutsideBarrier() && isInMainRegion());}, 200);
        GotrScript.isInMiniGame  = !isOutsideBarrier() && isInMainRegion();
        return !GotrScript.isInMiniGame;// Successfully left the minigame
    }

    private static List<GameObject> gameObjectsNearPlayer() {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        if (playerLocation == null) return Collections.emptyList();
        LocalPoint anchorLocal = LocalPoint.fromWorld(Microbot.getClient().getTopLevelWorldView(), playerLocation);
        if (anchorLocal == null) {
            Player player = Microbot.getClient().getLocalPlayer();
            anchorLocal = player != null ? player.getLocalLocation() : null;
            if (anchorLocal == null) return Collections.emptyList();
        }
        LocalPoint anchor = anchorLocal;
        int maxDistance = (Constants.SCENE_SIZE / 2) * Perspective.LOCAL_TILE_SIZE;
        return Microbot.getRs2TileObjectCache().query()
                .fromWorldView()
                .ofType(TileObjectType.GAME)
                .toList().stream()
                .map(o -> (GameObject) o.getTileObject())
                .filter(o -> o.getLocalLocation().distanceTo(anchor) <= maxDistance)
                .sorted(Comparator.comparingInt(o -> o.getLocalLocation().distanceTo(anchor)))
                .collect(Collectors.toList());
    }
}
