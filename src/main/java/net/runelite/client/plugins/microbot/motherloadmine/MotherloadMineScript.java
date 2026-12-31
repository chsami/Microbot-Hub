package net.runelite.client.plugins.microbot.motherloadmine;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.GameObject;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.TileObject;
import net.runelite.api.WallObject;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.player.Rs2PlayerCache;
import net.runelite.client.plugins.microbot.api.player.models.Rs2PlayerModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.inventorysetups.InventorySetupsItem;
import net.runelite.client.plugins.microbot.motherloadmine.enums.MLMMiningSpot;
import net.runelite.client.plugins.microbot.motherloadmine.enums.MLMStatus;
import net.runelite.client.plugins.microbot.motherloadmine.enums.Pickaxe;
import net.runelite.client.plugins.microbot.util.Rs2InventorySetup;
import net.runelite.client.plugins.microbot.util.antiban.AntibanPlugin;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.antiban.enums.Activity;
import net.runelite.client.plugins.microbot.util.antiban.enums.ActivityIntensity;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.combat.Rs2Combat;
import net.runelite.client.plugins.microbot.util.depositbox.Rs2DepositBox;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Gembag;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

@Slf4j
public class MotherloadMineScript extends Script
{

    private static final WorldArea WEST_UPPER_AREA = new WorldArea(3748, 5676, 7, 9, 0);
    private static final WorldArea EAST_UPPER_AREA = new WorldArea(3756, 5667, 8, 8, 0);
    // Static areas for lower floor to avoid getting stuck behind rockfall
    private static final WorldArea WEST_LOWER_AREA = new WorldArea(3729, 5653, 10, 22, 0);
    private static final WorldArea SOUTH_LOWER_AREA = new WorldArea(3740, 5640, 20, 20, 0);

	private static final WorldPoint HOPPER_DEPOSIT_DOWN = new WorldPoint(3748, 5672, 0);
	private static final WorldPoint HOPPER_DEPOSIT_UP = new WorldPoint(3755, 5677, 0);

	private static final WorldArea CRATE_AREA = new WorldArea(new WorldPoint(3750, 5659, 0), 10, 16);

	private static final WorldPoint[] CRATE_WALKPOINTS = new WorldPoint[]
	{
		new WorldPoint(3755, 5671, 0),
		new WorldPoint(3756, 5662, 0),
		new WorldPoint(3751, 5662, 0),
	};

    private static final int[][] VEIN_ACCESS_OFFSETS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int UPPER_FLOOR_HEIGHT = -490;
    private static final int SACK_LARGE_SIZE = 189;
    private static final int SACK_SIZE = 108;
    private static final int MIN_SACK_TOP_UP = 14;
    private static final int[] ORE_IDS = {ItemID.RUNITE_ORE, ItemID.ADAMANTITE_ORE, ItemID.MITHRIL_ORE, ItemID.GOLD_ORE, ItemID.COAL};
    public static MLMStatus status = MLMStatus.IDLE;
    public static Rs2TileObjectModel oreVein;
    public static MLMMiningSpot miningSpot = MLMMiningSpot.IDLE;
    private int maxSackSize;
	private List<String> itemsToKeep;

	private final MotherloadMinePlugin plugin;
    private final MotherloadMineConfig config;
    private final Rs2TileObjectCache rs2TileObjectCache;
    private final Rs2PlayerCache rs2PlayerCache;


	private boolean shouldEmptySack = false;
	private int expectedSackAmount = 0;
	private boolean shouldRepairWaterwheel = false;
	private boolean emptySackWorkflowActive = false;
	private long idleSince = 0;
	private int idleThreshold = 0;
	private boolean pickedUpHammer = false;
	private boolean checkedBankForBetterPickaxe = false;
	private boolean inventorySetupChecked = false;
    private MLMStatus lastLoggedStatus = null;

	@Inject
	public MotherloadMineScript(MotherloadMinePlugin plugin, MotherloadMineConfig config, Rs2TileObjectCache rs2TileObjectCache, Rs2PlayerCache rs2PlayerCache)
	{
		this.plugin = plugin;
		this.config = config;
        this.rs2TileObjectCache = rs2TileObjectCache;
        this.rs2PlayerCache = rs2PlayerCache;
    }

    public boolean run()
    {
        log.info("Starting MotherloadMine script");
        initialize();
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(this::executeTaskSafely, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    private void initialize()
    {
        log.debug("Initializing MLM runtime state");
        Rs2Antiban.antibanSetupTemplates.applyMiningSetup();
        miningSpot = MLMMiningSpot.IDLE;
        status = MLMStatus.IDLE;
        lastLoggedStatus = null;
        shouldEmptySack = false;
		expectedSackAmount = 0;
		shouldRepairWaterwheel = false;
		emptySackWorkflowActive = false;
		checkedBankForBetterPickaxe = false;
		inventorySetupChecked = false;
    }

    private void executeTaskSafely()
    {
        try
        {
            executeTask();
        }
        catch (Exception ex)
        {
            log.error("Unhandled error in MLM main loop; resetting runtime state", ex);
            abortCurrentWorkflow();
        }
    }

    private void executeTask()
    {
        if (!super.run() || !isWorkflowRunnable())
        {
            abortCurrentWorkflow();
            return;
        }

        determineStatusFromInventory();
        logStatusTransitionIfChanged();

        switch (status)
        {
            case IDLE:
                break;
            case MINING:
                Rs2Antiban.setActivityIntensity(miningIntensity(Rs2Antiban.getActivity()));
                handleMining();
                break;
            case EMPTY_SACK:
                if (Rs2Player.isAnimating()) return;
                Rs2Antiban.setActivityIntensity(ActivityIntensity.EXTREME);
                emptySack();
                break;
            case FIXING_WATERWHEEL:
                if (Rs2Player.isAnimating()) return;
                fixWaterwheel();
                break;
            case DEPOSIT_HOPPER:
                if (Rs2Player.isAnimating() && Rs2Inventory.isFull()) return;
                depositHopper();
                break;
            case DROP_GEMS:
                if (Rs2Player.isAnimating()) return;
                dropGems();
                break;
        }
    }

    static ActivityIntensity miningIntensity(Activity activity)
    {
        return (activity != null ? activity : Activity.GENERAL_MINING).getActivityIntensity();
    }

    static WorldPoint worldLocationOf(Player player)
    {
        return player != null ? player.getWorldLocation() : null;
    }

    static boolean isOtherPlayerNear(Rs2PlayerModel other, Player self, WorldPoint location)
    {
        if (other == null || other.getPlayer() == self) return false;
        WorldPoint otherLocation = other.getWorldLocation();
        return otherLocation != null && otherLocation.distanceTo(location) <= 2;
    }

    static List<WorldPoint> otherPlayerLocations(List<Rs2PlayerModel> players, Player self)
    {
        List<WorldPoint> locations = new ArrayList<>();
        if (players == null) return locations;
        for (Rs2PlayerModel other : players)
        {
            if (other == null || other.getPlayer() == self) continue;
            WorldPoint otherLocation = other.getWorldLocation();
            if (otherLocation != null) locations.add(otherLocation);
        }
        return locations;
    }

    static boolean isCrowded(WorldPoint location, List<WorldPoint> otherPlayerLocations)
    {
        if (location == null || otherPlayerLocations == null) return false;
        for (WorldPoint otherLocation : otherPlayerLocations)
        {
            if (otherLocation.distanceTo(location) <= 2) return true;
        }
        return false;
    }

    static boolean isInMiningArea(MLMMiningSpot spot, WorldPoint location)
    {
        if (spot == null || location == null) return false;
        switch (spot)
        {
            case WEST_UPPER:
                return WEST_UPPER_AREA.contains(location);
            case EAST_UPPER:
                return EAST_UPPER_AREA.contains(location);
            case WEST_LOWER:
            case WEST_MID:
                return WEST_LOWER_AREA.contains(location);
            case SOUTH_WEST:
            case SOUTH_EAST:
                return SOUTH_LOWER_AREA.contains(location);
            default:
                return false;
        }
    }

    static boolean canGetHammer(boolean hasHammer, boolean inventoryFull, int payDirtCount)
    {
        return hasHammer || !inventoryFull || payDirtCount > 0;
    }

    static boolean needsHopperDeposit(int payDirtCount, boolean inventoryFull, int sackSpace)
    {
        return payDirtCount > 0 && (inventoryFull || (sackSpace > 0 && payDirtCount >= sackSpace));
    }

    static int sackAmountAfterDeposit(int sackAmount, int payDirtBefore, int payDirtAfter, int maxSackSize)
    {
        int deposited = payDirtBefore - payDirtAfter;
        if (deposited <= 0) return sackAmount;
        return payDirtAfter > 0 ? maxSackSize : Math.min(maxSackSize, sackAmount + deposited);
    }

    static boolean isSackFilled(int sackAmount, int maxSackSize)
    {
        return maxSackSize - sackAmount < MIN_SACK_TOP_UP;
    }

    private String[] SPEC_PICKAXES = {"dragon pickaxe", "crystal pickaxe", "infernal pickaxe"};

    private void handlePickaxeSpec() {
        if (Rs2Equipment.isWearing(SPEC_PICKAXES)) {
            Rs2Combat.setSpecState(true, 1000);
        }
    }

    private void determineStatusFromInventory()
    {
        updateSackSize();
        boolean hasRequiredTools = hasRequiredTools();
        if (needsInventorySetup(hasRequiredTools, config.useInventorySetup(), inventorySetupChecked))
        {
            if (!hasRequiredTools) log.info("Missing required tools, running inventory setup");
            setupInventory();
            return;
        }

        if (!config.useInventorySetup() && !checkedBankForBetterPickaxe && shouldCheckBankForBetterPickaxe())
        {
            status = MLMStatus.CHECKING_BANK_FOR_PICKAXE;
            upgradePickaxeFromBank();
            return;
        }

        if (shouldRepairWaterwheel && getBrokenStrutCount() > 1 && canGetHammer(hasHammer(), Rs2Inventory.isFull(), payDirtCount())) {
            status = MLMStatus.FIXING_WATERWHEEL;
            return;
        }

        if (config.dropGems() && hasGemsInInventory()) {
            status = MLMStatus.DROP_GEMS;
            return;
        }

        if (!shouldEmptySack && needsHopperDeposit(payDirtCount(), Rs2Inventory.isFull(), maxSackSize - effectiveSackCount())) {
            resetMiningState();
            status = MLMStatus.DEPOSIT_HOPPER;
            return;
        }

        if (currentSackCount() >= maxSackSize) {
            shouldEmptySack = true;
        }

        if (shouldEmptySack || hasOreInInventory()) {
            resetMiningState();
            status = MLMStatus.EMPTY_SACK;
            return;
        }
        status = MLMStatus.MINING;
    }

    static boolean needsInventorySetup(boolean hasRequiredTools, boolean useInventorySetup, boolean inventorySetupChecked)
    {
        return !hasRequiredTools || (useInventorySetup && !inventorySetupChecked);
    }

    static String inventorySetupLoadFailedMessage(String setupName, boolean equipmentMatch, boolean inventoryMatch, List<String> missingItems)
    {
        List<String> names = missingItems == null ? Collections.emptyList() : missingItems.stream()
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (!names.isEmpty())
        {
            return "Could not load inventory setup '" + setupName + "': " + String.join(", ", names) + (names.size() == 1 ? " is" : " are") + " missing from your bank. Bank more, or turn off Enable Inventory Setup.";
        }
        String part = !equipmentMatch && !inventoryMatch ? "equipment and inventory" : !equipmentMatch ? "equipment" : "inventory";
        return "Could not load inventory setup '" + setupName + "': some " + part + " items are missing from your bank. Bank the missing items, or turn off Enable Inventory Setup.";
    }

    static String noUsablePickaxeInSetupMessage(String setupName, boolean carriedPickaxeWasBanked)
    {
        return "Your inventory setup '" + setupName + "' has no pickaxe your Mining level can use"
                + (carriedPickaxeWasBanked ? ", so your carried pickaxe was put in the bank" : "")
                + ". Add a usable pickaxe to the setup, or turn off Enable Inventory Setup.";
    }

    private boolean hasRequiredTools()
    {
		return Pickaxe.hasItem();
    }

    private void updateSackSize()
    {
        boolean sackUpgraded = Microbot.getVarbitValue(VarbitID.MOTHERLODE_BIGGERSACK) == 1;
        maxSackSize = sackUpgraded ? SACK_LARGE_SIZE : SACK_SIZE;
    }

	private void handleMining()
	{
		if (Rs2Player.getAnimation() != net.runelite.api.AnimationID.IDLE || Rs2Player.isMoving()) {
			idleSince = 0;
			return;
		}
		if (idleSince == 0) {
			idleSince = System.currentTimeMillis();
			idleThreshold = Math.max(2000, Rs2Random.randomGaussian(3000, 600));
			return;
		}
		if (System.currentTimeMillis() - idleSince < idleThreshold) return;
		idleSince = 0;

		if (Rs2Gembag.isUnknown()) {
			Rs2Gembag.checkGemBag();
		}

		shouldRepairWaterwheel = false;

		if (miningSpot == MLMMiningSpot.IDLE)
		{
			selectMiningSpotFromConfig();
		}

		if (miningTargetOf(miningSpot) == null) return;

		if (isOnSelectedMiningFloor() && findClosestVein() != null && attemptToMineVein())
		{
			return;
		}

		if (!walkToMiningSpot()) return;

		attemptToMineVein();
	}

	private boolean isOnSelectedMiningFloor()
	{
		if (miningSpot.isUpstairs()) return isUpperFloor();
		if (miningSpot.isDownstairs()) return !isUpperFloor();
		return true;
	}


    private void emptySack()
	{
		if (!emptySackWorkflowActive)
		{
			emptySackWorkflowActive = true;
			log.info("Emptying sack workflow started");
		}

		if (!isWorkflowRunnable())
		{
			abortCurrentWorkflow();
			return;
		}

		ensureLowerFloor();
		if (!isWorkflowRunnable())
		{
			abortCurrentWorkflow();
			return;
		}

		if (Microbot.getVarbitValue(VarbitID.MOTHERLODE_SACK_TRANSMIT) <= 0 && !hasOreInInventory())
		{
			completeEmptySackWorkflow();
			return;
		}

		if (hasOreInInventory())
		{
			useDepositBox();
			return;
		}

        if (canDropPayDirt())
        {
            depositHopper();
            return;
        }

        Rs2TileObjectModel sack = rs2TileObjectCache.query().withId(ObjectID.MOTHERLODE_SACK).nearest();
        if (sack == null)
        {
            log.debug("Sack not found, walking closer to the lower hopper");
            Rs2Walker.walkTo(HOPPER_DEPOSIT_DOWN, 6);
            return;
        }

        if (!sack.click()) return;
		sleepUntil(() -> !isWorkflowRunnable() || hasOreInInventory(), 10_000);
		if (hasOreInInventory())
		{
			expectedSackAmount = 0;
		}
	}

	private void completeEmptySackWorkflow()
	{
		shouldEmptySack = false;
		expectedSackAmount = 0;
		shouldRepairWaterwheel = false;
		emptySackWorkflowActive = false;
		inventorySetupChecked = false;
		Rs2Antiban.takeMicroBreakByChance();
		status = MLMStatus.IDLE;
        log.info("Emptying sack workflow complete");
	}

	private boolean isWorkflowRunnable()
	{
		if (!Microbot.isLoggedIn() || Microbot.pauseAllScripts.get() || Thread.currentThread().isInterrupted())
		{
			return false;
		}

		try
		{
			return Microbot.getClientThread().runOnClientThreadOptional(() -> {
				var player = Microbot.getClient().getLocalPlayer();
				return player != null && player.getWorldView() != null;
			}).orElse(false);
		}
		catch (RuntimeException ex)
		{
			log.debug("Player state unavailable during MLM lifecycle transition", ex);
			return false;
		}
	}

	private void abortCurrentWorkflow()
	{
		resetMiningState(true);
		status = MLMStatus.IDLE;
		idleSince = 0;
		shouldEmptySack = false;
		expectedSackAmount = 0;
		shouldRepairWaterwheel = false;
		emptySackWorkflowActive = false;
		pickedUpHammer = false;
	}

    private boolean hasOreInInventory()
    {
        return Rs2Inventory.contains(ORE_IDS);
    }

    private boolean hasGemsInInventory() {
        return Rs2Inventory.contains(ItemID.UNCUT_SAPPHIRE, ItemID.UNCUT_EMERALD, ItemID.UNCUT_RUBY, ItemID.UNCUT_DIAMOND);
    }
    
    private void dropGems() {
        if (hasGemsInInventory()) {
            Rs2Inventory.dropAll(ItemID.UNCUT_SAPPHIRE, ItemID.UNCUT_EMERALD, ItemID.UNCUT_RUBY, ItemID.UNCUT_DIAMOND);
        }
    }

    private int payDirtCount() {
        return Rs2Inventory.count(ItemID.PAYDIRT);
    }

    private boolean canDropPayDirt() {
        return payDirtCount() > 0 && effectiveSackCount() < maxSackSize;
    }

    private int currentSackCount() {
        return Microbot.getVarbitValue(VarbitID.MOTHERLODE_SACK_TRANSMIT);
    }

    private int effectiveSackCount() {
        return Math.max(currentSackCount(), expectedSackAmount);
    }

    private void fixWaterwheel() {
        log.info("Fixing waterwheel workflow started");
        ensureLowerFloor();

		if (!hasHammer()) {
			if (!obtainHammer()) return;
		}

		if (rs2TileObjectCache.query().interact(ObjectID.MOTHERLODE_WHEEL_STRUT_BROKEN))
		{
			// We use a modified version of waitForXpDrop to ensure we break out of the sleep if the strut is repaired
			final int skillExp = Microbot.getClientThread().invoke(() -> Microbot.getClient().getSkillExperience(Skill.SMITHING));
			sleepUntilTrue(() -> skillExp != Microbot.getClientThread().invoke(() -> Microbot.getClient().getSkillExperience(Skill.SMITHING)) || getBrokenStrutCount() <= 1, 250, 20_000);

			dropHammerIfNeeded();
			shouldRepairWaterwheel = false;
            log.info("Waterwheel repair complete");
		}
    }

    private void depositHopper()
    {
        // if using a gem bag, fill the gem bag and return to mining if the inventory is no longer full
        if (Rs2Inventory.isFull() && (Rs2Gembag.hasGemBag() && !Rs2Gembag.isGemBagOpen()))
        {
			Rs2Inventory.interact("gem bag", "open");
			sleepUntil(Rs2Gembag::isGemBagOpen);
            Rs2Inventory.interact("gem bag", "fill");
            if (!Rs2Inventory.isFull())
            {
                return;
            }
        }

        WorldPoint hopperDeposit = (isUpperFloor() && config.upstairsHopperUnlocked()) ? HOPPER_DEPOSIT_UP : HOPPER_DEPOSIT_DOWN;
        Rs2TileObjectModel hopper = rs2TileObjectCache.query().where(x -> x.getWorldLocation().equals(hopperDeposit)).withId(ObjectID.MOTHERLODE_HOPPER).first();

        if(isUpperFloor() && !config.upstairsHopperUnlocked())
        {
            ensureLowerFloor();
        }

        final int paydirtToDeposit = payDirtCount();

        if (hopper != null && hopper.click()) {
            log.debug("Depositing pay-dirt into hopper");
            sleepUntil(() -> payDirtCount() < paydirtToDeposit && !Rs2Player.isAnimating(), 20_000);

			shouldRepairWaterwheel = true;

            // Calculate the effective sack size after deposit as VarbitID.MOTHERLODE_SACK_TRANSMIT takes time to update
            final int payDirtLeft = payDirtCount();
            expectedSackAmount = sackAmountAfterDeposit(effectiveSackCount(), paydirtToDeposit, payDirtLeft, maxSackSize);
            shouldEmptySack |= isSackFilled(expectedSackAmount, maxSackSize);
            log.debug("Hopper deposit complete: payDirtBefore={}, payDirtLeft={}, effectiveSackAmount={}, shouldEmptySack={}",
                    paydirtToDeposit, payDirtLeft, expectedSackAmount, shouldEmptySack);
        }
        else
        {
            log.debug("Hopper unavailable, walking closer to deposit point");
            Rs2Walker.walkTo(hopperDeposit, 15);
        }
    }

    private void useDepositBox()
    {
        if (Rs2DepositBox.openDepositBox())
        {
            sleepUntil(Rs2DepositBox::isOpen);

            // if using the gem sack, empty its contents directly into the bank
            if (Rs2Gembag.hasGemBag() && Rs2Gembag.getGemBagContents().stream().anyMatch(s -> s.getQuantity() > 30))
            {
				Rs2Bank.emptyGemBag();
				sleep(100, 300);
            }

			if (config.useDepositAll()) {
				Rs2DepositBox.depositAll();
			} else {
				Rs2DepositBox.depositAllExcept(getItemsToKeep(), false);
				Rs2Inventory.waitForInventoryChanges(5000);
			}

			Rectangle gameObjectBounds = getMotherloadSackBounds();
			Rectangle depositBoxBounds = Rs2DepositBox.getDepositBoxBounds();
			if (depositBoxBounds != null && (!Rs2UiHelper.isRectangleWithinViewport(gameObjectBounds) || depositBoxBounds.intersects(gameObjectBounds))) {
				Rs2DepositBox.closeDepositBox();
			}
        }
    }

	private void setupInventory() {
        log.info("Running MLM inventory setup (useInventorySetup={})", config.useInventorySetup());
		if (!config.useInventorySetup()) {
			Rs2ItemModel pickaxe = Pickaxe.getBestPickaxe();

			if (pickaxe == null) {
				checkedBankForBetterPickaxe = true;
				Rs2Bank.openBank();
				sleepUntil(Rs2Bank::isOpen);

				pickaxe = Pickaxe.getBestPickaxeFromBank();
				if (pickaxe == null) {
					Microbot.showMessage("No pickaxe found in bank or inventory. Please bank a pickaxe.");
                    log.warn("No pickaxe found in bank or inventory, stopping plugin");
					Microbot.stopPlugin(plugin);
					return;
				}

				if (Rs2Inventory.isFull()) {
					Rs2Bank.depositAll();
				}

				// Only equip if it has attack requirements, otherwise keep in inventory
				if (Pickaxe.hasAttackLevelRequirement(pickaxe.getId())) {
					final Rs2ItemModel currentWeapon = Rs2Equipment.get(EquipmentInventorySlot.WEAPON);
					final Rs2ItemModel _pickaxe = pickaxe;
					Rs2Bank.withdrawAndEquip(_pickaxe.getId());
					sleepUntil(() -> Rs2Equipment.isWearing(_pickaxe.getId()));
					if (currentWeapon != null) {
						Rs2Bank.depositOne(currentWeapon.getId());
						Rs2Inventory.waitForInventoryChanges(5000);
					}
				} else {
					Rs2Bank.withdrawOne(pickaxe.getId());
					Rs2Inventory.waitForInventoryChanges(5000);
				}

				// Get gem bag and hammer
				final int[] gemBagIDs = {ItemID.GEM_BAG, ItemID.GEM_BAG_OPEN};
				for (int gemBagID : gemBagIDs) {
					if (!isRunning()) break;
					if (Rs2Bank.withdrawOne(gemBagID)) {
						Rs2Inventory.waitForInventoryChanges(5000);
						break;
					}
				}

				if (Rs2Random.dicePercentage(10) && !hasHammer()) {
					if (Rs2Bank.withdrawOne("hammer")) {
						Rs2Inventory.waitForInventoryChanges(5000);
					}
				}

				Rs2Bank.toggleItemLock("pickaxe", false);
				Rs2Bank.toggleItemLock("hammer", false);
				Rs2Bank.toggleItemLock("gem bag", false);
			}

		} else {
			if (config.getInventorySetup() == null) {
				Microbot.showMessage("Enable Inventory Setup is on, but no setup is chosen. Pick one in the Inventory Setup dropdown under General, or turn off Enable Inventory Setup.");
				log.warn("Inventory setup enabled without a selected setup, stopping plugin");
				Microbot.stopPlugin(plugin);
				return;
			}
			final List<String> missingSetupItems = new ArrayList<>();
			Rs2InventorySetup mlmInventorySetup = new Rs2InventorySetup(config.getInventorySetup(), mainScheduledFuture)
				.withMissingSupplyHandler(missingSetupItems::add);
			boolean doesEquipmentMatch = true;
			boolean doesInventoryMatch = true;
			final boolean hadPickaxe = Pickaxe.hasItem();

			if (!mlmInventorySetup.doesEquipmentMatch() || !mlmInventorySetup.doesInventoryMatch()) {
				ensureLowerFloor();
				if (!Rs2Bank.openBank()) {
					log.info("Could not open the bank to load inventory setup '{}', walking to the Motherlode Mine bank chest", config.getInventorySetup().getName());
					Rs2Bank.walkToBank(BankLocation.MOTHERLOAD);
					return;
				}

				if (!mlmInventorySetup.doesEquipmentMatch()) {
					doesEquipmentMatch = mlmInventorySetup.loadEquipment();
				}

				if (!mlmInventorySetup.doesInventoryMatch()) {
					doesInventoryMatch = mlmInventorySetup.loadInventory();
				}
			}

			if (!doesEquipmentMatch || !doesInventoryMatch) {
				Microbot.showMessage(inventorySetupLoadFailedMessage(config.getInventorySetup().getName(), doesEquipmentMatch, doesInventoryMatch, missingSetupItems));
                log.warn("Inventory setup failed (equipmentMatch={}, inventoryMatch={}, missing={}), stopping plugin",
                        doesEquipmentMatch, doesInventoryMatch, missingSetupItems);
				Microbot.stopPlugin(plugin);
				return;
			}
			if (!Pickaxe.hasItem()) {
				Microbot.showMessage(noUsablePickaxeInSetupMessage(config.getInventorySetup().getName(), hadPickaxe));
				log.warn("Inventory setup has no usable pickaxe, stopping plugin");
				Microbot.stopPlugin(plugin);
				return;
			}
			inventorySetupChecked = true;
		}

		Rs2Bank.closeBank();
		sleepUntil(() -> !Rs2Bank.isOpen());
        log.info("Inventory setup complete");
	}

	private boolean shouldCheckBankForBetterPickaxe() {
		final Rs2ItemModel carriedPickaxe = Pickaxe.getBestPickaxe();
		if (carriedPickaxe == null || !Pickaxe.hasUsableBetterTier(carriedPickaxe.getId())) {
			checkedBankForBetterPickaxe = true;
			return false;
		}
		return !Rs2Inventory.isFull() || findItemToMakeRoom() != null;
	}

	private Rs2ItemModel findItemToMakeRoom() {
		final Predicate<Rs2ItemModel> isKept = Rs2ItemModel.matches(false, getItemsToKeep().toArray(String[]::new));
		return Rs2Inventory.items()
			.filter(item -> item.getId() != ItemID.PAYDIRT && Pickaxe.fromItemId(item.getId()) == null)
			.filter(item -> item.getName() != null && !isKept.test(item))
			.findFirst()
			.orElse(null);
	}

	private void upgradePickaxeFromBank() {
		checkedBankForBetterPickaxe = true;
		final Rs2ItemModel carriedPickaxe = Pickaxe.getBestPickaxe();
		if (carriedPickaxe == null) {
			return;
		}

		log.info("Checking the bank once for a better pickaxe than your {}", carriedPickaxe.getName());
		if (!Rs2Bank.openBank() || !sleepUntil(Rs2Bank::isOpen)) {
			log.warn("Could not open the bank to look for a better pickaxe, mining with your {}. Restart the script near the Motherlode Mine bank chest to check again.",
				carriedPickaxe.getName());
			return;
		}

		final Rs2ItemModel bankPickaxe = Pickaxe.getBestPickaxeFromBank();
		if (bankPickaxe != null && Pickaxe.isBetterPickaxe(bankPickaxe.getId(), carriedPickaxe.getId())
			&& makeRoomForPickaxe()) {
			swapInBankPickaxe(carriedPickaxe, bankPickaxe);
		}

		Rs2Bank.closeBank();
		sleepUntil(() -> !Rs2Bank.isOpen());
	}

	private boolean makeRoomForPickaxe() {
		if (!Rs2Inventory.isFull()) {
			return true;
		}

		final Rs2ItemModel item = findItemToMakeRoom();
		if (item == null) {
			checkedBankForBetterPickaxe = false;
			log.info("Inventory is full of pay-dirt, checking the bank for a better pickaxe after the next hopper deposit");
			return false;
		}

		Rs2Bank.depositAll(item.getId());
		final boolean madeRoom = sleepUntil(() -> !Rs2Inventory.isFull());
		if (madeRoom) {
			log.info("Banked your {} to make room for a better pickaxe", item.getName());
		}
		return madeRoom;
	}

	private void swapInBankPickaxe(Rs2ItemModel carriedPickaxe, Rs2ItemModel bankPickaxe) {
		final int carriedPickaxeId = carriedPickaxe.getId();
		final int bankPickaxeId = bankPickaxe.getId();
		final boolean carriedWielded = Rs2Equipment.isWearing(carriedPickaxeId);
		final boolean canWieldBankPickaxe = Pickaxe.hasAttackLevelRequirement(bankPickaxeId);

		if (canWieldBankPickaxe) {
			final Rs2ItemModel currentWeapon = Rs2Equipment.get(EquipmentInventorySlot.WEAPON);
			Rs2Bank.withdrawAndEquip(bankPickaxeId);
			if (sleepUntil(() -> Rs2Equipment.isWearing(bankPickaxeId)) && currentWeapon != null
				&& currentWeapon.getId() != carriedPickaxeId && Rs2Inventory.contains(currentWeapon.getId())) {
				Rs2Bank.depositOne(currentWeapon.getId());
				Rs2Inventory.waitForInventoryChanges(5000);
				log.info("Banked your {} to wield the {}", currentWeapon.getName(), bankPickaxe.getName());
			}
		} else {
			Rs2Bank.withdrawOne(bankPickaxeId);
			Rs2Inventory.waitForInventoryChanges(5000);
		}

		final boolean wieldingBankPickaxe = Rs2Equipment.isWearing(bankPickaxeId);
		if (!wieldingBankPickaxe && !Rs2Inventory.contains(bankPickaxeId)) {
			log.warn("Could not take the {} from the bank, mining with your {}", bankPickaxe.getName(), carriedPickaxe.getName());
			return;
		}
		itemsToKeep = null;

		if (Rs2Inventory.contains(carriedPickaxeId)) {
			Rs2Bank.depositOne(carriedPickaxeId);
			Rs2Inventory.waitForInventoryChanges(5000);
		}

		final String taken = wieldingBankPickaxe ? "equipped" : "took out";
		if (!canWieldBankPickaxe && Rs2Equipment.isWearing(carriedPickaxeId)) {
			log.info("Found a better pickaxe in the bank: took out the {}. It works from your inventory, and you keep wielding your {} because your Attack level is too low to wield the {}.",
				bankPickaxe.getName(), carriedPickaxe.getName(), bankPickaxe.getName());
		} else if (Rs2Equipment.isWearing(carriedPickaxeId) || Rs2Inventory.contains(carriedPickaxeId)) {
			log.info("Found a better pickaxe in the bank: {} the {} and kept your {}", taken, bankPickaxe.getName(), carriedPickaxe.getName());
		} else {
			log.info("Found a better pickaxe in the bank: {} the {} and banked the {} {}", taken, bankPickaxe.getName(),
				carriedPickaxe.getName(), carriedWielded ? "you were wielding" : "from your inventory");
		}
	}

    private void selectMiningSpotFromConfig() {
        MLMMiningSpot selected = MLMMiningSpot.valueOf(config.miningArea().name());

        if (selected == MLMMiningSpot.ANY) {
            if (config.mineUpstairs()) {
                miningSpot = Rs2Random.between(0, 1) == 0 ? MLMMiningSpot.WEST_UPPER : MLMMiningSpot.EAST_UPPER;
            }
            else {
				MLMMiningSpot[] filteredSpots = Arrays.stream(MLMMiningSpot.values())
					.filter(s -> s.getWorldPoint() != null && s.isDownstairs())
					.toArray(MLMMiningSpot[]::new);

				int size = filteredSpots.length;
				if (size == 0) return;

				int randomIndex = Rs2Random.randomGaussian(size / 2.0, size / 6.0);
				randomIndex = Math.max(0, Math.min(size - 1, randomIndex));

				miningSpot = filteredSpots[randomIndex];
            }
        } else {
            switch (selected) {
                case EAST_UPPER:
                case WEST_UPPER:
                case WEST_LOWER:
                case WEST_MID:
                case SOUTH_WEST:
                case SOUTH_EAST:
                    miningSpot = selected;
                    break;
                default:
                    Microbot.showMessage("Invalid mining area selected.");
                    log.warn("Invalid mining area selected: {}", selected);
                    Microbot.stopPlugin(plugin);
                    return;
            }
        }

        // Shuffle order of veins within the selected area
        if (miningSpot.getWorldPoint() != null) {
            Collections.shuffle(miningSpot.getWorldPoint());
        }
        log.info("Selected mining spot: {}", miningSpot);
    }

    static WorldPoint miningTargetOf(MLMMiningSpot spot)
    {
        if (spot == null) return null;
        List<WorldPoint> points = spot.getWorldPoint();
        return points == null || points.isEmpty() ? null : points.get(0);
    }

    private boolean walkToMiningSpot()
    {
        MLMMiningSpot spot = miningSpot;
        WorldPoint target = miningTargetOf(spot);
        if (target == null) return false;

        // Navigates to correct floor based on selected mining area
        if (spot.isUpstairs() && !isUpperFloor())
        {
            goUp(target);
            return false; // Wait until we've gone up
        }

        if (spot.isDownstairs() && isUpperFloor()) {
            goDown();
            return false; // Wait until we've gone down
        }

        // Walk to actual mining target tile
        return Rs2Walker.walkTo(target, 10);
    }

	private boolean attemptToMineVein() {
        Rs2TileObjectModel vein = findClosestVein();
		if (vein == null) {
			repositionCameraAndMove();
			return false;
		}

		handlePickaxeSpec();

		if (!vein.click()) return false;
		oreVein = vein;

		WorldPoint veinLocation = vein.getWorldLocation();
		
		return sleepUntil(() -> {
			Rs2TileObjectModel _vein = rs2TileObjectCache.query().where(o -> Objects.equals(o.getWorldLocation(), veinLocation)).nearest();
			if (_vein == null || !isValidVein(_vein, otherPlayerLocations())) return false;
			WorldPoint playerLoc = Microbot.getClientThread().invoke(() -> worldLocationOf(Microbot.getClient().getLocalPlayer()));
			return AntibanPlugin.isMining() && playerLoc != null && _vein.getWorldLocation().distanceTo(playerLoc) <= 2;
		}, 10_000);
	}

    private Rs2TileObjectModel findClosestVein()
    {
        WorldPoint playerLocation = Rs2Player.getWorldLocation();
        if (playerLocation == null) return null;

        Map<WorldPoint, Integer> reachableTiles = Rs2Tile.getReachableTilesFromTile(playerLocation);
        List<WorldPoint> otherPlayerLocations = otherPlayerLocations();
        return rs2TileObjectCache.query().where(vein -> isValidVein(vein, otherPlayerLocations)).toList().stream()
                .filter(vein -> pathDistanceTo(vein, reachableTiles) != Integer.MAX_VALUE)
                .min(Comparator.comparingInt(vein -> pathDistanceTo(vein, reachableTiles)))
                .orElse(null);
    }

    private int pathDistanceTo(Rs2TileObjectModel vein, Map<WorldPoint, Integer> reachableTiles)
    {
        WorldPoint location = vein.getWorldLocation();
        if (location == null) return Integer.MAX_VALUE;

        int best = Integer.MAX_VALUE;
        for (int[] offset : VEIN_ACCESS_OFFSETS)
        {
            Integer distance = reachableTiles.get(location.dx(offset[0]).dy(offset[1]));
            if (distance != null && distance < best)
            {
                best = distance;
            }
        }
        return best;
    }

    private List<WorldPoint> otherPlayerLocations()
    {
        if (miningSpot.isUpstairs() || !config.useAntiCrash()) return Collections.emptyList();
        List<WorldPoint> locations = Microbot.getClientThread().invoke(() ->
                otherPlayerLocations(rs2PlayerCache.query().toList(), Microbot.getClient().getLocalPlayer()));
        return locations != null ? locations : Collections.emptyList();
    }

    private boolean isValidVein(Rs2TileObjectModel wallObject, List<WorldPoint> otherPlayerLocations)
    {
        int id = wallObject.getId();
        boolean isVein = id == ObjectID.MOTHERLODE_ORE_SINGLE || id == ObjectID.MOTHERLODE_ORE_LEFT
                || id == ObjectID.MOTHERLODE_ORE_MIDDLE || id == ObjectID.MOTHERLODE_ORE_RIGHT;
        if (!isVein) return false;

        WorldPoint location = wallObject.getWorldLocation();
        return isInMiningArea(miningSpot, location) && !isCrowded(location, otherPlayerLocations);
    }

    private void repositionCameraAndMove()
    {
        WorldPoint target = miningTargetOf(miningSpot);
        if (target == null) return;
        Rs2Camera.resetPitch();
        Rs2Camera.resetZoom();
		LocalPoint localTarget = Microbot.getClientThread().invoke(() ->
			LocalPoint.fromWorld(Microbot.getClient().getTopLevelWorldView(), target)
		);
		if (localTarget != null) {
        	Rs2Camera.turnTo(localTarget);
		}
        Rs2Walker.walkFastCanvas(target);
    }

    private void goUp(WorldPoint fallbackTarget)
    {
        if (isUpperFloor()) return;
        log.debug("Transitioning to upper floor");

		Rs2TileObjectModel ladder = rs2TileObjectCache.query().withId(ObjectID.MOTHERLODE_LADDER_BOTTOM).nearest();
		if (ladder == null) {
			Rs2Walker.walkTo(fallbackTarget, 6);
			return;
		}

		if (!ladder.click()) return;

		sleepUntil(() -> Rs2Player.isMoving() || Rs2Player.isAnimating(), 1_500);
		sleepUntil(this::isUpperFloor, 8_000);
    }

    private void goDown()
    {
        if (!isUpperFloor()) return;
        log.debug("Transitioning to lower floor");

		Rs2TileObjectModel ladder = rs2TileObjectCache.query().withId(ObjectID.MOTHERLODE_LADDER_TOP).nearest();
		if (ladder == null) {
			Rs2Walker.walkTo(HOPPER_DEPOSIT_DOWN, 6);
			return;
		}

		if (!ladder.click()) return;

		sleepUntil(() -> Rs2Player.isMoving() || Rs2Player.isAnimating(), 1_500);
        sleepUntil(() -> !isUpperFloor(), 8_000);
    }

    private void ensureLowerFloor()
    {
        if (isUpperFloor()) goDown();
    }

    private boolean isUpperFloor()
    {
		Integer height = Microbot.getClientThread().invoke(() -> {
			if (Microbot.getClient() == null || Microbot.getClient().getLocalPlayer() == null) return null;
			return Perspective.getTileHeight(
				Microbot.getClient(),
				Microbot.getClient().getLocalPlayer().getLocalLocation(),
				0
			);
		});
		return height != null && height < UPPER_FLOOR_HEIGHT;
    }

    private void resetMiningState(boolean force)
    {
        oreVein = null;
        miningSpot = (ThreadLocalRandom.current().nextBoolean() || force) ? MLMMiningSpot.IDLE : miningSpot;
    }

	private void resetMiningState()
	{
		resetMiningState(false);
	}

	private boolean hasHammer() {
		return Rs2Equipment.isWearing("hammer") || Rs2Inventory.hasItem("hammer");
	}

	private boolean obtainHammer() {
		/*

			Typically, the hammer is located near the hopper on the lower floor OR near the sack,
			so we should be close enough to directly interact with it.

			WorldPoint nearestCratePoint = Arrays.stream(CRATE_WALKPOINTS)
				.min(WorldPoint::distanceTo)
				.orElse(CRATE_WALKPOINTS[0]);
			if (!Rs2Walker.walkTo(nearestCratePoint)) return false;
		 */

        if (Rs2Inventory.isFull()) {
            if (Rs2Inventory.interact("pay-dirt", "drop")) {
                sleepUntil(() -> !Rs2Inventory.isFull());
            } else {
                return false;
            }
        }

        while (!Rs2Inventory.hasItem("hammer") && isRunning()) {
            //The crate at this point ALWAYS gives the player a hammer
            Rs2TileObjectModel crate = rs2TileObjectCache.query().where(obj -> obj.getWorldLocation().equals(new WorldPoint(3752, 5674, 0))).nearest();
            if (crate == null || !crate.click("Search")) return false;
            Rs2Inventory.waitForInventoryChanges(5_000);
            if (Rs2Inventory.hasItem("hammer")) {
                pickedUpHammer = true;
                log.info("Hammer obtained from crate");
                break;
            }

			sleep(50, 100);
		}

		pickedUpHammer = Rs2Inventory.hasItem("hammer");
		return pickedUpHammer;
	}

	private void dropHammerIfNeeded() {
		if (pickedUpHammer) {
			Rs2Inventory.drop("hammer");
			sleepUntil(() -> !Rs2Inventory.hasItem("hammer"));
			pickedUpHammer = false;
		}
	}

    private void logStatusTransitionIfChanged()
    {
        if (status == lastLoggedStatus)
        {
            return;
        }

        log.info("MLM status transition: {} -> {}", lastLoggedStatus, status);
        lastLoggedStatus = status;
    }

	private Rectangle getMotherloadSackBounds() {
		TileObject sack = rs2TileObjectCache.query().where(o -> o.getId() == ObjectID.MOTHERLODE_SACK).first();
		return Rs2UiHelper.getObjectClickbox(sack);
	}

	private int getBrokenStrutCount() {
		List<Rs2TileObjectModel> brokenStruts = rs2TileObjectCache.query().where(o -> o.getId() == ObjectID.MOTHERLODE_WHEEL_STRUT_BROKEN).toList();
		return brokenStruts.isEmpty() ? 0 : brokenStruts.size();
	}

	private List<String> getItemsToKeep() {
		if (itemsToKeep == null) {
			List<String> _itemsToKeep = new ArrayList<>();
			if (Rs2Inventory.hasItem("hammer")) {
				_itemsToKeep.add("hammer");
			}
			if (Rs2Inventory.hasItem("pickaxe")) {
				_itemsToKeep.add("pickaxe");
			}
			if (Rs2Gembag.hasGemBag()) {
				_itemsToKeep.add("gem bag");
			}
			if (config.useInventorySetup() && config.getInventorySetup() != null) {
				_itemsToKeep.addAll(setupItemNames(config.getInventorySetup().getInventory()));
			}
			itemsToKeep = _itemsToKeep;
		}
		return itemsToKeep;
	}

	static List<String> setupItemNames(List<InventorySetupsItem> setupItems) {
		List<String> names = new ArrayList<>();
		if (setupItems == null) return names;
		for (InventorySetupsItem item : setupItems) {
			if (InventorySetupsItem.isEmptySlot(item) || item.getId() == ItemID.PAYDIRT || isOre(item.getId())) continue;
			String name = item.getName();
			if (name != null && !name.isBlank() && !names.contains(name)) names.add(name);
		}
		return names;
	}

	private static boolean isOre(int itemId) {
		return Arrays.stream(ORE_IDS).anyMatch(id -> id == itemId);
	}

    @Override
    public void shutdown()
    {
        log.info("Starting MLM script shutdown");
        Rs2Antiban.resetAntibanSettings();
        Rs2Walker.setTarget(null);
		itemsToKeep = null;
        super.shutdown();
        log.info("MLM script shutdown complete");
    }
}
