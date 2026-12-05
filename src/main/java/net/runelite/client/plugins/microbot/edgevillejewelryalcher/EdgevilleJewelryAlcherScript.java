package net.runelite.client.plugins.microbot.edgevillejewelryalcher;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.edgevillejewelryalcher.EdgevilleJewelryAlcherConfig.JewelryType;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.grandexchange.GrandExchangeAction;
import net.runelite.client.plugins.microbot.util.grandexchange.GrandExchangeRequest;
import net.runelite.client.plugins.microbot.util.grandexchange.GrandExchangeSlots;
import net.runelite.client.plugins.microbot.util.grandexchange.Rs2GrandExchange;
import net.runelite.client.plugins.microbot.util.grandexchange.models.GrandExchangeOfferDetails;
import net.runelite.client.plugins.microbot.util.grandexchange.models.WikiPrice;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import javax.inject.Singleton;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import static net.runelite.client.plugins.microbot.util.Global.sleepUntilTrue;

@Slf4j
@Singleton
public class EdgevilleJewelryAlcherScript extends Script {

    public enum State {
        CHECK_SUPPLIES,
        WALK_TO_GE,
        BUY_SUPPLIES_GE,
        WALK_TO_EDGEVILLE,
        SMELT_JEWELRY,
        STRING_JEWELRY,
        HIGH_ALCH
    }

    private enum GePhase {
        PREPARE_AT_BANK,
        OPEN_GE_AND_SELL,
        PLAN_PURCHASES,
        EXECUTE_PURCHASES
    }

    private static final class PendingOrder {
        final int itemId;
        final String itemName;
        final int basePrice;
        final boolean sell;
        final boolean gemOrder;
        int maxAllowedPrice;
        int remainingQuantity;
        int priceAdjustmentPercent;
        int activePrice;
        long placedAtMs;
        int lastFillCount;
        long lastFillTimeMs;
        int reofferAttempts;

        PendingOrder(int itemId, String itemName, int quantity, int basePrice, int initialPercent, boolean sell) {
            this(itemId, itemName, quantity, basePrice, initialPercent, sell,
                    computeAdjustedPrice(Math.max(1, basePrice), initialPercent, sell), 0, false);
        }

        PendingOrder(int itemId, String itemName, int quantity, int basePrice, int initialPercent,
                     boolean sell, int initialActivePrice, int maxAllowedPrice, boolean gemOrder) {
            this.itemId = itemId;
            this.itemName = itemName;
            this.remainingQuantity = quantity;
            this.basePrice = Math.max(1, basePrice);
            this.priceAdjustmentPercent = initialPercent;
            this.sell = sell;
            this.gemOrder = gemOrder;
            this.maxAllowedPrice = Math.max(0, maxAllowedPrice);
            int safeInitial = Math.max(1, initialActivePrice);
            this.activePrice = this.maxAllowedPrice > 0 ? Math.min(safeInitial, this.maxAllowedPrice) : safeInitial;
            this.lastFillTimeMs = System.currentTimeMillis();
        }
    }

    private static final Path LOG_FILE_PATH = Paths.get(
            System.getProperty("user.home"),
            ".runelite",
            "microbot-logs",
            "edgeville-jewelry-alcher.log"
    );
    private static final long MAX_LOG_FILE_BYTES = 5L * 1024L * 1024L;
    private static final DateTimeFormatter LOG_TS_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final long HEARTBEAT_INTERVAL_MS = 15_000L;
    private static final long THROTTLE_INTERVAL_MS = 5_000L;

    private static final WorldPoint EDGEVILLE_FURNACE_TILE = new WorldPoint(3109, 3499, 0);
    private static final WorldPoint EDGEVILLE_BANK_TILE = BankLocation.EDGEVILLE.getWorldPoint();
    private static final WorldPoint GRAND_EXCHANGE_TILE = BankLocation.GRAND_EXCHANGE.getWorldPoint();

    private static final String GOLD_BAR_NAME = "Gold bar";
    private static final String AMULET_MOULD_NAME = "Amulet mould";
    private static final String BALL_OF_WOOL_NAME = "Ball of wool";
    private static final String NATURE_RUNE_NAME = "Nature rune";
    private static final String STAFF_OF_FIRE_NAME = "Staff of fire";

    private static final int SMELT_BATCH_SIZE = 13;
    private static final int STRING_BATCH_SIZE = 14;
    private static final int ALCH_PREFERRED_SLOT = 11;
    private static final int REQUIRED_HIGH_ALCH_LEVEL = 55;
    private static final int FURNACE_SEARCH_RADIUS = 15;

    private static final long GE_OFFER_TIMEOUT_MS = 45_000L;
    private static final int GE_REOFFER_STEP_PERCENT = 5;
    private static final int MAX_GE_REOFFER_ATTEMPTS = 6;
    private static final int SAFETY_GOLD_BUFFER_PERCENT = 5;
    private static final long MIN_SAFETY_GOLD_BUFFER = 1_500L;
    private static final long CRAFT_IDLE_TIMEOUT_MS = 5_500L;

    private final Object logLock = new Object();
    private final Map<String, Long> throttledLogTimestamps = new HashMap<>();

    private EdgevilleJewelryAlcherConfig config;

    @Getter
    private volatile State currentState = State.CHECK_SUPPLIES;
    @Getter
    private volatile String statusDetail = "Idle";
    @Getter
    private volatile long startTimeMs;
    @Getter
    private volatile int cyclesCompleted;
    @Getter
    private volatile int amuletsCrafted;
    @Getter
    private volatile int amuletsStrung;
    @Getter
    private volatile int amuletsAlched;
    @Getter
    private volatile long estimatedProfitGp;
    @Getter
    private volatile boolean pricingCalculated;
    @Getter
    private volatile int maxAllowedGemPrice;
    @Getter
    private volatile int projectedProfitPerUnit;
    @Getter
    private volatile ProfitTarget activeProfitTarget;

    private volatile ProfitTarget lastConfiguredProfitTarget;
    private volatile int lastOtherComponentsCost;

    private volatile int startCraftingXp = -1;
    private volatile int startMagicXp = -1;
    private volatile int cachedUnitMaterialCost;
    private volatile long tickCounter;
    private volatile long lastHeartbeatMs;

    private GePhase gePhase = GePhase.PREPARE_AT_BANK;
    private final Deque<PendingOrder> queuedBuyOrders = new ArrayDeque<>();
    private final Map<Integer, PendingOrder> activeBuyOrders = new HashMap<>();
    private PendingOrder activeSellOrder;
    private boolean geInitialCollectDone;
    private boolean geNeedMould;
    private boolean geNeedFireStaff;
    private int geExistingBars;
    private int geExistingGems;
    private int geExistingWool;
    private int geExistingNats;
    private int geExistingUnstrung;
    private int geExistingStrung;
    private boolean alchSlotAlignAttempted;

    public static Path getLogFilePath() {
        return LOG_FILE_PATH;
    }

    public boolean run(EdgevilleJewelryAlcherConfig config) {
        this.config = config;
        resetSessionState();

        Rs2Antiban.resetAntibanSettings();
        Rs2Antiban.antibanSetupTemplates.applyCraftingSetup();
        Rs2AntibanSettings.dynamicActivity = true;

        writeLogHeader();
        logInfo("SESSION", String.format(
                "Started v%s | scriptInstance=%d | config={jewelry=%s, alchFinished=%s, autoBatch=%s, manualBatch=%d, maxBatch=%d, geOverpay=%d%%, enforceMinProfit=%s, profitTarget=%s (%d gp), autoStepDown=%s (%dm), delay=%d-%dms} | logFile=%s",
                EdgevilleJewelryAlcherPlugin.version,
                System.identityHashCode(this),
                config.jewelryType(),
                config.alchFinished(),
                config.autoCalculateBatch(),
                config.manualBatchSize(),
                config.maxBatchSize(),
                config.geOverpayPercent(),
                config.enforceMinProfit(),
                config.profitTarget(),
                config.profitTarget().getMinProfitGp(),
                config.autoStepDown(),
                config.stepDownMinutes(),
                config.minDelayMs(),
                config.maxDelayMs(),
                LOG_FILE_PATH.toAbsolutePath()
        ));
        Microbot.log("[EdgevilleJewelryAlcher] Detailed logs -> " + LOG_FILE_PATH.toAbsolutePath());

        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(this::tick, 0, 600, TimeUnit.MILLISECONDS);
        return true;
    }

    private void resetSessionState() {
        currentState = State.CHECK_SUPPLIES;
        statusDetail = "Starting up...";
        startTimeMs = System.currentTimeMillis();
        lastHeartbeatMs = startTimeMs;
        tickCounter = 0L;
        cyclesCompleted = 0;
        amuletsCrafted = 0;
        amuletsStrung = 0;
        amuletsAlched = 0;
        estimatedProfitGp = 0L;
        pricingCalculated = false;
        maxAllowedGemPrice = 0;
        projectedProfitPerUnit = 0;
        activeProfitTarget = config != null ? config.profitTarget() : ProfitTarget.MEDIUM;
        lastConfiguredProfitTarget = activeProfitTarget;
        lastOtherComponentsCost = 0;
        startCraftingXp = -1;
        startMagicXp = -1;
        cachedUnitMaterialCost = 0;
        throttledLogTimestamps.clear();
        alchSlotAlignAttempted = false;
        resetGeSession();
    }

    private void resetGeSession() {
        gePhase = GePhase.PREPARE_AT_BANK;
        queuedBuyOrders.clear();
        activeBuyOrders.clear();
        activeSellOrder = null;
        geInitialCollectDone = false;
        if (config != null) {
            activeProfitTarget = config.profitTarget();
            lastConfiguredProfitTarget = config.profitTarget();
        }
        geNeedMould = false;
        geNeedFireStaff = false;
        geExistingBars = 0;
        geExistingGems = 0;
        geExistingWool = 0;
        geExistingNats = 0;
        geExistingUnstrung = 0;
        geExistingStrung = 0;
    }

    @Override
    public void shutdown() {
        logInfo("SESSION", String.format(
                "Shutting down | runtimeMs=%d | ticks=%d | lastState=%s | status='%s' | cycles=%d | crafted=%d | strung=%d | alched=%d | craftXp=+%d | magicXp=+%d | estProfit=%d gp",
                getRuntimeMs(),
                tickCounter,
                currentState,
                statusDetail,
                cyclesCompleted,
                amuletsCrafted,
                amuletsStrung,
                amuletsAlched,
                getCraftingXpGained(),
                getMagicXpGained(),
                estimatedProfitGp
        ));
        super.shutdown();
        Rs2Antiban.resetAntibanSettings();
        resetGeSession();
        statusDetail = "Stopped";
    }

    private void tick() {
        tickCounter++;
        try {
            if (config == null) {
                logThrottled("null_config", "WARN", "TICK", "Skipping tick: config is null");
                return;
            }
            if (!Microbot.isLoggedIn()) {
                statusDetail = "Waiting for login...";
                logThrottled("not_logged_in", "DEBUG", "TICK", "Skipping tick: player not logged in");
                return;
            }
            if (!super.run()) {
                logThrottled("super_run_false", "DEBUG", "TICK",
                        "Skipping tick: super.run() returned false (paused/antiban/break active)");
                return;
            }

            captureStartingXpIfNeeded();
            refreshPricingPreviewIfNeeded();
            emitHeartbeatIfDue();

            if (!validateSkillRequirements()) {
                return;
            }

            if (Rs2AntibanSettings.actionCooldownActive) {
                logThrottled("antiban_cooldown", "DEBUG", "TICK", "Waiting: Rs2AntibanSettings.actionCooldownActive=true");
                return;
            }

            switch (currentState) {
                case CHECK_SUPPLIES:
                    handleCheckSupplies();
                    break;
                case WALK_TO_GE:
                    handleWalkToGe();
                    break;
                case BUY_SUPPLIES_GE:
                    handleBuySuppliesGe();
                    break;
                case WALK_TO_EDGEVILLE:
                    handleWalkToEdgeville();
                    break;
                case SMELT_JEWELRY:
                    handleSmeltJewelry();
                    break;
                case STRING_JEWELRY:
                    handleStringJewelry();
                    break;
                case HIGH_ALCH:
                    handleHighAlch();
                    break;
            }
        } catch (Exception ex) {
            logError("TICK", "Unhandled exception in tick #" + tickCounter + " (state=" + currentState + "): " + ex.getMessage(), ex);
        }
    }

    private void captureStartingXpIfNeeded() {
        if (startCraftingXp < 0 || startMagicXp < 0) {
            Microbot.getClientThread().invoke(() -> {
                if (Microbot.getClient() != null) {
                    if (startCraftingXp < 0) {
                        startCraftingXp = Microbot.getClient().getSkillExperience(Skill.CRAFTING);
                    }
                    if (startMagicXp < 0) {
                        startMagicXp = Microbot.getClient().getSkillExperience(Skill.MAGIC);
                    }
                }
            });
            if (startCraftingXp >= 0 && startMagicXp >= 0) {
                Rs2ItemModel weapon = Rs2Equipment.get(EquipmentInventorySlot.WEAPON);
                logInfo("INIT", String.format(
                        "Initial player snapshot | loc=%s | craftLvl=%d (xp=%d) | magicLvl=%d (xp=%d) | weapon=%s | invEmptySlots=%d",
                        formatPoint(Rs2Player.getWorldLocation()),
                        Rs2Player.getRealSkillLevel(Skill.CRAFTING),
                        startCraftingXp,
                        Rs2Player.getRealSkillLevel(Skill.MAGIC),
                        startMagicXp,
                        weapon != null ? weapon.getName() + "(" + weapon.getId() + ")" : "NONE",
                        Rs2Inventory.emptySlotCount()
                ));
            }
        }
    }

    private void emitHeartbeatIfDue() {
        long now = System.currentTimeMillis();
        if (now - lastHeartbeatMs < HEARTBEAT_INTERVAL_MS) {
            return;
        }
        lastHeartbeatMs = now;
        logInfo("HEARTBEAT", String.format(
                "tick=%d | state=%s | gePhase=%s | status='%s' | loc=%s | bankOpen=%s | geOpen=%s | moving=%s | anim=%s | cycles=%d | crafted=%d | strung=%d | alched=%d | craftXp=+%d | magicXp=+%d | profit=%d gp",
                tickCounter,
                currentState,
                gePhase,
                statusDetail,
                formatPoint(Rs2Player.getWorldLocation()),
                Rs2Bank.isOpen(),
                Rs2GrandExchange.isOpen(),
                Rs2Player.isMoving(),
                Rs2Player.isAnimating(),
                cyclesCompleted,
                amuletsCrafted,
                amuletsStrung,
                amuletsAlched,
                getCraftingXpGained(),
                getMagicXpGained(),
                estimatedProfitGp
        ));
    }

    private boolean validateSkillRequirements() {
        JewelryType jewelry = config.jewelryType();
        int craftingLevel = Rs2Player.getRealSkillLevel(Skill.CRAFTING);
        if (craftingLevel > 0 && craftingLevel < jewelry.getCraftingLevelRequired()) {
            String msg = String.format("Crafting level %d required for %s (current: %d).",
                    jewelry.getCraftingLevelRequired(), jewelry.getDisplayName(), craftingLevel);
            logWarn("REQ", msg);
            Microbot.showMessage(msg);
            statusDetail = msg;
            shutdown();
            return false;
        }
        if (config.alchFinished()) {
            int magicLevel = Rs2Player.getRealSkillLevel(Skill.MAGIC);
            if (magicLevel > 0 && magicLevel < REQUIRED_HIGH_ALCH_LEVEL) {
                String msg = String.format("Magic level %d required for High Level Alchemy (current: %d).",
                        REQUIRED_HIGH_ALCH_LEVEL, magicLevel);
                logWarn("REQ", msg);
                Microbot.showMessage(msg);
                statusDetail = msg;
                shutdown();
                return false;
            }
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // STATE 1: CHECK_SUPPLIES
    // -------------------------------------------------------------------------
    private void handleCheckSupplies() {
        statusDetail = "Checking inventory & bank supplies";
        JewelryType jewelry = config.jewelryType();

        if (Rs2GrandExchange.isOpen()) {
            logInfo("CHECK", "GE interface is open; closing before bank check");
            Rs2GrandExchange.closeExchange();
            sleepUntil(() -> !Rs2GrandExchange.isOpen(), 3000);
            return;
        }

        if (config.alchFinished() && !Rs2Equipment.isWearing(ItemID.STAFF_OF_FIRE) && Rs2Inventory.hasItem(ItemID.STAFF_OF_FIRE)) {
            logInfo("CHECK", "Found Staff of fire in inventory; equipping");
            equipFireStaffFromInventory();
            return;
        }

        if (!ensureAnyBankOpen()) {
            return;
        }

        if (config.alchFinished() && !Rs2Equipment.isWearing(ItemID.STAFF_OF_FIRE) && Rs2Bank.hasItem(ItemID.STAFF_OF_FIRE)) {
            statusDetail = "Withdrawing & equipping Staff of fire";
            logInfo("CHECK", "Found Staff of fire in bank; withdrawing and equipping");
            Rs2Bank.setWithdrawAsItem();
            if (Rs2Inventory.isFull()) {
                Rs2Bank.depositAll();
                Rs2Inventory.waitForInventoryChanges(1800);
            }
            boolean withdrew = Rs2Bank.withdrawOne(ItemID.STAFF_OF_FIRE);
            boolean changed = Rs2Inventory.waitForInventoryChanges(1800);
            logInfo("CHECK", "Staff of fire withdraw result: withdrew=" + withdrew + ", invChanged=" + changed);
            if (Rs2Inventory.hasItem(ItemID.STAFF_OF_FIRE)) {
                equipFireStaffFromInventory();
            }
            return;
        }

        boolean hasMould = Rs2Bank.hasItem(ItemID.AMULET_MOULD) || Rs2Inventory.hasItem(ItemID.AMULET_MOULD);
        boolean wearingFireStaff = Rs2Equipment.isWearing(ItemID.STAFF_OF_FIRE);
        boolean hasFireStaff = !config.alchFinished()
                || wearingFireStaff
                || Rs2Inventory.hasItem(ItemID.STAFF_OF_FIRE)
                || Rs2Bank.hasItem(ItemID.STAFF_OF_FIRE);

        int coins = Rs2Bank.count(ItemID.COINS) + Rs2Inventory.itemQuantity(ItemID.COINS);
        int goldBars = Rs2Bank.count(ItemID.GOLD_BAR) + Rs2Inventory.itemQuantity(ItemID.GOLD_BAR);
        int cutGems = Rs2Bank.count(jewelry.getCutGemId()) + Rs2Inventory.itemQuantity(jewelry.getCutGemId());
        int unstrung = Rs2Bank.count(jewelry.getUnstrungAmuletId()) + Rs2Inventory.itemQuantity(jewelry.getUnstrungAmuletId());
        int wool = Rs2Bank.count(ItemID.BALL_OF_WOOL) + Rs2Inventory.itemQuantity(ItemID.BALL_OF_WOOL);
        int strungBank = Rs2Bank.count(jewelry.getStrungAmuletId());
        int strungInv = Rs2Inventory.itemQuantity(jewelry.getStrungAmuletId());
        int notedStrungInv = Rs2Inventory.itemQuantity(jewelry.getNotedStrungAmuletId());
        int strung = strungBank + strungInv + notedStrungInv;
        int natureRunes = Rs2Bank.count(ItemID.NATURERUNE) + Rs2Inventory.itemQuantity(ItemID.NATURERUNE);

        logInfo("CHECK", String.format(
                "Supply snapshot | loc=%s | nearEdgeville=%s | mould=%s | fireStaff=%s (wearing=%s) | coins=%d | bars=%d | %s=%d | unstrung=%d | wool=%d | strung=%d (bank=%d,inv=%d,noted=%d) | nats=%d",
                formatPoint(Rs2Player.getWorldLocation()),
                isNear(EDGEVILLE_BANK_TILE, 18),
                hasMould,
                hasFireStaff,
                wearingFireStaff,
                coins,
                goldBars,
                jewelry.getCutGemName(),
                cutGems,
                unstrung,
                wool,
                strung,
                strungBank,
                strungInv,
                notedStrungInv,
                natureRunes
        ));

        if (hasMould && goldBars > 0 && cutGems > 0) {
            if (isNear(EDGEVILLE_BANK_TILE, 18)) {
                transitionTo(State.SMELT_JEWELRY, "Materials ready -> smelting at Edgeville");
            } else {
                closeBankIfOpen();
                transitionTo(State.WALK_TO_EDGEVILLE, "Materials ready -> walking to Edgeville");
            }
            return;
        }

        if (unstrung > 0 && wool > 0) {
            if (isNear(EDGEVILLE_BANK_TILE, 18)) {
                transitionTo(State.STRING_JEWELRY, "Unstrung amulets ready -> stringing");
            } else {
                closeBankIfOpen();
                transitionTo(State.WALK_TO_EDGEVILLE, "Unstrung amulets ready -> walking to Edgeville");
            }
            return;
        }

        if (strung > 0) {
            if (config.alchFinished()) {
                if (hasFireStaff && natureRunes > 0) {
                    transitionTo(State.HIGH_ALCH, "Strung amulets ready -> High Alchemy");
                } else {
                    depositAllAndWalkToGe("Missing Staff of fire or Nature runes -> GE");
                }
            } else {
                depositAllAndWalkToGe("Selling finished amulets at GE");
            }
            return;
        }

        depositAllAndWalkToGe("Out of supplies -> heading to Grand Exchange");
    }

    private void depositAllAndWalkToGe(String reason) {
        if (isNear(GRAND_EXCHANGE_TILE, 15)) {
            resetGeSession();
            transitionTo(State.BUY_SUPPLIES_GE, "Already at GE -> preparing supplies");
            return;
        }
        if (Rs2Bank.isOpen() && !Rs2Inventory.isEmpty()) {
            statusDetail = "Depositing inventory before heading to GE";
            logInfo("CHECK", "Depositing entire inventory to bank before walking to GE");
            Rs2Bank.depositAll();
            if (!sleepUntil(Rs2Inventory::isEmpty, 2500)) {
                logWarn("CHECK", "Deposit before walking to GE did not finish yet; retrying next tick");
                return;
            }
        }
        closeBankIfOpen();
        resetGeSession();
        transitionTo(State.WALK_TO_GE, reason);
    }

    // -------------------------------------------------------------------------
    // STATE 2: WALK_TO_GE
    // -------------------------------------------------------------------------
    private void handleWalkToGe() {
        closeBankIfOpen();
        int dist = distanceTo(GRAND_EXCHANGE_TILE);
        if (dist >= 0 && dist <= 12) {
            logInfo("WALK", "Arrived at Grand Exchange (dist=" + dist + ", loc=" + formatPoint(Rs2Player.getWorldLocation()) + ")");
            resetGeSession();
            transitionTo(State.BUY_SUPPLIES_GE, "Arrived at Grand Exchange");
            return;
        }
        statusDetail = "Walking to Grand Exchange (" + dist + " tiles)";
        logThrottled("walk_ge", "INFO", "WALK", "Walking to GE | loc=" + formatPoint(Rs2Player.getWorldLocation()) + " | target=" + formatPoint(GRAND_EXCHANGE_TILE) + " | dist=" + dist);
        boolean walked = Rs2Walker.walkTo(GRAND_EXCHANGE_TILE, 6);
        logThrottled("walk_ge_res", "DEBUG", "WALK", "Rs2Walker.walkTo(GE) returned " + walked);
    }

    // -------------------------------------------------------------------------
    // STATE 3: BUY_SUPPLIES_GE
    // -------------------------------------------------------------------------
    private void handleBuySuppliesGe() {
        if (!isNear(GRAND_EXCHANGE_TILE, 15)) {
            logWarn("GE", "Not near GE anymore (loc=" + formatPoint(Rs2Player.getWorldLocation()) + "); walking back");
            transitionTo(State.WALK_TO_GE, "Returning to Grand Exchange");
            return;
        }

        switch (gePhase) {
            case PREPARE_AT_BANK:
                handleGePrepareAtBank();
                break;
            case OPEN_GE_AND_SELL:
                handleGeOpenAndSell();
                break;
            case PLAN_PURCHASES:
                handleGePlanPurchases();
                break;
            case EXECUTE_PURCHASES:
                handleGeExecutePurchases();
                break;
        }
    }

    private void handleGePrepareAtBank() {
        statusDetail = "GE: gathering coins & bank snapshot";
        JewelryType jewelry = config.jewelryType();

        if (Rs2GrandExchange.isOpen()) {
            Rs2GrandExchange.closeExchange();
            sleepUntil(() -> !Rs2GrandExchange.isOpen(), 3000);
            sleep(700, 1200);
            return;
        }

        if (!ensureBankOpen(BankLocation.GRAND_EXCHANGE)) {
            return;
        }

        int notedId = jewelry.getNotedStrungAmuletId();
        boolean sellMode = !config.alchFinished();

        if (sellMode) {
            if (!Rs2Inventory.isEmpty() && !Rs2Inventory.onlyContains(ItemID.COINS, notedId)) {
                Rs2Bank.depositAllExcept(ItemID.COINS, notedId);
                if (!sleepUntil(() -> Rs2Inventory.isEmpty() || Rs2Inventory.onlyContains(ItemID.COINS, notedId), 2500)) {
                    logWarn("GE_BANK", "Deposit before GE sell preparation did not finish; retrying");
                    return;
                }
            }
            if (Rs2Bank.hasItem(jewelry.getStrungAmuletId())) {
                Rs2Bank.setWithdrawAsNote();
                Rs2Bank.withdrawAll(jewelry.getStrungAmuletId());
                sleepUntil(() -> Rs2Inventory.itemQuantity(notedId) > 0, 2500);
                Rs2Bank.setWithdrawAsItem();
            }
        } else {
            if (!Rs2Inventory.isEmpty() && !Rs2Inventory.onlyContains(ItemID.COINS)) {
                Rs2Bank.depositAllExcept(ItemID.COINS);
                if (!sleepUntil(() -> Rs2Inventory.isEmpty() || Rs2Inventory.onlyContains(ItemID.COINS), 2500)) {
                    logWarn("GE_BANK", "Deposit of non-coin items did not finish; retrying");
                    return;
                }
            }
        }

        if (Rs2Bank.hasItem(ItemID.COINS)) {
            Rs2Bank.setWithdrawAsItem();
            Rs2Bank.withdrawAll(ItemID.COINS);
            sleepUntil(() -> !Rs2Bank.hasItem(ItemID.COINS), 2500);
        }

        geNeedMould = !Rs2Bank.hasItem(ItemID.AMULET_MOULD) && !Rs2Inventory.hasItem(ItemID.AMULET_MOULD);
        geNeedFireStaff = config.alchFinished()
                && !Rs2Equipment.isWearing(ItemID.STAFF_OF_FIRE)
                && !Rs2Bank.hasItem(ItemID.STAFF_OF_FIRE)
                && !Rs2Inventory.hasItem(ItemID.STAFF_OF_FIRE);
        geExistingBars = Rs2Bank.count(ItemID.GOLD_BAR);
        geExistingGems = Rs2Bank.count(jewelry.getCutGemId());
        geExistingWool = Rs2Bank.count(ItemID.BALL_OF_WOOL);
        geExistingNats = Rs2Bank.count(ItemID.NATURERUNE);
        geExistingUnstrung = Rs2Bank.count(jewelry.getUnstrungAmuletId());
        geExistingStrung = Rs2Bank.count(jewelry.getStrungAmuletId());

        logInfo("GE_BANK", String.format(
                "Single GE bank prep done | invCoins=%d | invNotedToSell=%d | needMould=%s | needStaff=%s | banked(bars=%d,gems=%d,wool=%d,nats=%d,unstrung=%d,strung=%d)",
                Rs2Inventory.itemQuantity(ItemID.COINS),
                Rs2Inventory.itemQuantity(notedId),
                geNeedMould,
                geNeedFireStaff,
                geExistingBars,
                geExistingGems,
                geExistingWool,
                geExistingNats,
                geExistingUnstrung,
                geExistingStrung
        ));

        closeBankIfOpen();
        sleep(900, 1500);
        gePhase = GePhase.OPEN_GE_AND_SELL;
    }

    private void handleGeOpenAndSell() {
        JewelryType jewelry = config.jewelryType();

        if (!ensureGeOpen()) {
            return;
        }

        if (!geInitialCollectDone) {
            geInitialCollectDone = true;
            boolean hasBought = Rs2GrandExchange.hasBoughtOffer();
            boolean hasSold = Rs2GrandExchange.hasSoldOffer();
            int freeSlots = Rs2GrandExchange.getAvailableSlotsCount();
            logInfo("GE", String.format("GE opened | freeSlots=%d | hasBoughtOffer=%s | hasSoldOffer=%s",
                    freeSlots, hasBought, hasSold));
            if (hasSold) {
                Rs2GrandExchange.collectAllToInventory();
                sleep(800, 1300);
            } else if (hasBought) {
                Rs2GrandExchange.collectAllToBank();
                sleep(800, 1300);
            }
            sleep(700, 1200);
        }

        boolean shouldSell = !config.alchFinished()
                && (activeSellOrder != null
                || Rs2Inventory.itemQuantity(jewelry.getNotedStrungAmuletId()) > 0
                || Rs2Inventory.itemQuantity(jewelry.getStrungAmuletId()) > 0);

        if (!shouldSell) {
            gePhase = GePhase.PLAN_PURCHASES;
            return;
        }

        statusDetail = "GE: selling " + jewelry.getStrungAmuletName();

        if (activeSellOrder == null) {
            int qtyToSell = Rs2Inventory.itemQuantity(jewelry.getNotedStrungAmuletId())
                    + Rs2Inventory.itemQuantity(jewelry.getStrungAmuletId());
            if (qtyToSell <= 0) {
                gePhase = GePhase.PLAN_PURCHASES;
                return;
            }

            if (Rs2GrandExchange.getAvailableSlot() == null) {
                logWarn("GE_SELL", "No free GE slot to sell; collecting completed offers");
                Rs2GrandExchange.collectAllToInventory();
                sleep(900, 1400);
                return;
            }

            int baseSellPrice = fetchMarketPrice(jewelry.getStrungAmuletId(), false);
            int initialUndercut = Math.max(0, config.geOverpayPercent());
            PendingOrder sellOrder = new PendingOrder(
                    jewelry.getStrungAmuletId(),
                    jewelry.getStrungAmuletName(),
                    qtyToSell,
                    baseSellPrice,
                    initialUndercut,
                    true
            );

            logInfo("GE_SELL", String.format("Placing SELL offer: %dx '%s' @ %d gp (base=%d, -%d%%)",
                    sellOrder.remainingQuantity, sellOrder.itemName, sellOrder.activePrice, baseSellPrice, initialUndercut));

            GrandExchangeRequest request = GrandExchangeRequest.builder()
                    .action(GrandExchangeAction.SELL)
                    .itemName(sellOrder.itemName)
                    .exact(true)
                    .quantity(sellOrder.remainingQuantity)
                    .price(sellOrder.activePrice)
                    .toBank(false)
                    .build();

            boolean ok = Rs2GrandExchange.processOffer(request);
            logInfo("GE_SELL", "processOffer(SELL) returned " + ok);
            if (ok) {
                sellOrder.placedAtMs = System.currentTimeMillis();
                activeSellOrder = sellOrder;
                sleep(1000, 1600);
            } else {
                Rs2GrandExchange.backToOverview();
                sleep(800, 1300);
            }
            return;
        }

        GrandExchangeOfferDetails details = Rs2GrandExchange.hasSellOffer(activeSellOrder.itemId);
        if (details == null || details.isCompleted()) {
            int soldQty = details != null ? details.getQuantitySold() : activeSellOrder.remainingQuantity;
            long proceeds = details != null ? details.getSpent() : (long) soldQty * activeSellOrder.activePrice;
            sleep(600, 1000);
            Rs2GrandExchange.collectAllToInventory();
            sleep(900, 1400);
            if (soldQty > 0) {
                int unitCost = getEffectiveUnitMaterialCost(jewelry);
                long profitDelta = proceeds - ((long) soldQty * unitCost);
                estimatedProfitGp += profitDelta;
                cyclesCompleted++;
                logInfo("GE_SELL", String.format("SELL complete: sold=%d, proceeds=%d gp, unitCost=%d gp, profitDelta=%d gp, cycles=%d",
                        soldQty, proceeds, unitCost, profitDelta, cyclesCompleted));
            }
            activeSellOrder = null;
            gePhase = GePhase.PLAN_PURCHASES;
            return;
        }

        long elapsed = System.currentTimeMillis() - activeSellOrder.placedAtMs;
        logThrottled("ge_sell_wait", "DEBUG", "GE_SELL", String.format(
                "Waiting SELL '%s': %d/%d sold, elapsed=%ds/45s",
                activeSellOrder.itemName, details.getQuantitySold(), details.getTotalQuantity(), elapsed / 1000L));

        if (elapsed >= GE_OFFER_TIMEOUT_MS) {
            if (activeSellOrder.reofferAttempts >= MAX_GE_REOFFER_ATTEMPTS) {
                String msg = "GE sell offer timed out too many times for " + activeSellOrder.itemName;
                logWarn("GE_SELL", msg);
                Microbot.showMessage(msg);
                Rs2GrandExchange.abortOffer(activeSellOrder.itemName, false);
                shutdown();
                return;
            }
            statusDetail = "GE: re-pricing sell offer (-5%)";
            int remaining = Math.max(1, details.getTotalQuantity() - details.getQuantitySold());
            logWarn("GE_SELL", String.format("SELL timed out (>45s) for '%s' (%d/%d). Aborting & relisting -5%%",
                    activeSellOrder.itemName, details.getQuantitySold(), details.getTotalQuantity()));
            Rs2GrandExchange.abortOffer(activeSellOrder.itemName, false);
            sleep(900, 1400);
            Rs2GrandExchange.collectAllToInventory();
            sleep(800, 1200);

            activeSellOrder.reofferAttempts++;
            activeSellOrder.priceAdjustmentPercent += GE_REOFFER_STEP_PERCENT;
            activeSellOrder.remainingQuantity = remaining;
            activeSellOrder.activePrice = computeAdjustedPrice(activeSellOrder.basePrice, activeSellOrder.priceAdjustmentPercent, true);

            GrandExchangeRequest relist = GrandExchangeRequest.builder()
                    .action(GrandExchangeAction.SELL)
                    .itemName(activeSellOrder.itemName)
                    .exact(true)
                    .quantity(activeSellOrder.remainingQuantity)
                    .price(activeSellOrder.activePrice)
                    .toBank(false)
                    .build();

            boolean ok = Rs2GrandExchange.processOffer(relist);
            logInfo("GE_SELL", String.format("Relist SELL #%d: %dx @ %d gp -> %s",
                    activeSellOrder.reofferAttempts, activeSellOrder.remainingQuantity, activeSellOrder.activePrice, ok));
            if (ok) {
                activeSellOrder.placedAtMs = System.currentTimeMillis();
                sleep(1000, 1600);
            } else {
                Rs2GrandExchange.backToOverview();
            }
        }
    }

    private void handleGePlanPurchases() {
        statusDetail = "GE: calculating batch & profit cap";
        JewelryType jewelry = config.jewelryType();

        if (activeProfitTarget == null || config.profitTarget() != lastConfiguredProfitTarget) {
            activeProfitTarget = config.profitTarget();
            lastConfiguredProfitTarget = config.profitTarget();
        }

        long availableCoins = Rs2Inventory.itemQuantity(ItemID.COINS);
        int overpay = Math.max(0, config.geOverpayPercent());

        // Step 1: Quote the 3 base supplies first (Gold bar, Ball of wool, Nature rune)
        int goldBarBase = fetchMarketPrice(ItemID.GOLD_BAR, true);
        int woolBase = fetchMarketPrice(ItemID.BALL_OF_WOOL, true);
        int natureBase = config.alchFinished() ? fetchMarketPrice(ItemID.NATURERUNE, true) : 0;

        int goldBid = computeAdjustedPrice(goldBarBase, overpay, false);
        int woolBid = computeAdjustedPrice(woolBase, overpay, false);
        int natureBid = config.alchFinished() ? computeAdjustedPrice(natureBase, overpay, false) : 0;
        int otherComponentsCost = goldBid + woolBid + natureBid;
        lastOtherComponentsCost = otherComponentsCost;

        // Step 2: Compute absolute hard ceiling for the cut gem based on High Alch value & active profit target
        int highAlchValue = jewelry.getHighAlchValue();
        int minProfitGp = activeProfitTarget.getMinProfitGp();
        int computedMaxGemPrice = highAlchValue - minProfitGp - otherComponentsCost;
        maxAllowedGemPrice = computedMaxGemPrice;
        pricingCalculated = true;

        if (config.enforceMinProfit() && computedMaxGemPrice <= 1) {
            projectedProfitPerUnit = highAlchValue - otherComponentsCost;
            String warnMsg = String.format(
                    "Insufficient margin for %s (%d gp min profit) | HA=%d, otherCost=%d (bar=%d, wool=%d, nat=%d) -> maxGemBid=%d gp. Waiting without placing losing orders.",
                    activeProfitTarget, minProfitGp, highAlchValue, otherComponentsCost, goldBid, woolBid, natureBid, computedMaxGemPrice);
            logWarn("GE_PLAN", warnMsg);
            Microbot.log("[EdgevilleJewelryAlcher] " + warnMsg);
            statusDetail = "Insufficient margin (waiting GE)";
            sleep(15_000, 20_000);
            return;
        }

        int currentGemPrice = fetchMarketPrice(jewelry.getCutGemId(), true);
        int marketGemBid = (int) Math.ceil(currentGemPrice * (1.0 + overpay / 100.0));
        int finalGemBid = config.enforceMinProfit()
                ? Math.min(marketGemBid, computedMaxGemPrice)
                : marketGemBid;
        finalGemBid = Math.max(1, finalGemBid);

        // Step 2.5: Inspect existing open GE buy offers BEFORE planning to prevent duplicate orders on restart
        GrandExchangeOfferDetails existingGemOffer = Rs2GrandExchange.hasBuyOffer(jewelry.getCutGemId());
        if (existingGemOffer != null && existingGemOffer.isInProgress()) {
            int existingPrice = (int) existingGemOffer.getPrice();
            if (existingPrice != finalGemBid) {
                logInfo("GE_PLAN", String.format(
                        "Found existing GE BUY for '%s' (%d/%d @ %d gp) differing from current target bid (%d gp, target=%s); aborting to consolidate cleanly",
                        jewelry.getCutGemName(), existingGemOffer.getQuantitySold(), existingGemOffer.getTotalQuantity(),
                        existingPrice, finalGemBid, activeProfitTarget));
                Rs2GrandExchange.abortOffer(jewelry.getCutGemName(), false);
                sleep(900, 1400);
                Rs2GrandExchange.collectAllToInventory();
                sleep(800, 1300);
                return;
            }
        }

        queuedBuyOrders.clear();
        activeBuyOrders.clear();

        int onOrderBars = adoptExistingBuyOfferIfPresent(ItemID.GOLD_BAR, GOLD_BAR_NAME, goldBarBase, overpay, 0, false);
        int gemHardCap = config.enforceMinProfit() ? computedMaxGemPrice : 0;
        int onOrderGems = adoptExistingBuyOfferIfPresent(jewelry.getCutGemId(), jewelry.getCutGemName(), currentGemPrice, overpay, gemHardCap, true);
        int onOrderWool = adoptExistingBuyOfferIfPresent(ItemID.BALL_OF_WOOL, BALL_OF_WOOL_NAME, woolBase, overpay, 0, false);
        int onOrderNats = config.alchFinished()
                ? adoptExistingBuyOfferIfPresent(ItemID.NATURERUNE, NATURE_RUNE_NAME, natureBase, overpay, 0, false)
                : 0;

        // Step 3: Compute total unit cost, projected profit, and exact batch size N accounting for banked + on-order supplies
        int totalUnitCost = otherComponentsCost + finalGemBid;
        cachedUnitMaterialCost = totalUnitCost;
        projectedProfitPerUnit = highAlchValue - totalUnitCost;

        int mouldBase = geNeedMould ? fetchMarketPrice(ItemID.AMULET_MOULD, true) : 0;
        int staffBase = geNeedFireStaff ? fetchMarketPrice(ItemID.STAFF_OF_FIRE, true) : 0;
        int mouldBuy = geNeedMould ? computeAdjustedPrice(mouldBase, Math.max(overpay, 15), false) : 0;
        int staffBuy = geNeedFireStaff ? computeAdjustedPrice(staffBase, Math.max(overpay, 10), false) : 0;

        long toolCost = (long) mouldBuy + staffBuy;
        long safetyBuffer = Math.min(availableCoins / 10L, Math.max(MIN_SAFETY_GOLD_BUFFER, (availableCoins * SAFETY_GOLD_BUFFER_PERCENT) / 100L));
        long spendableGold = Math.max(0L, availableCoins - toolCost - safetyBuffer);

        int batchCap = Math.max(1, config.maxBatchSize());
        int upperBoundN = config.autoCalculateBatch()
                ? batchCap
                : Math.min(batchCap, config.manualBatchSize());

        int totalBarsCovered = geExistingBars + onOrderBars;
        int totalGemsCovered = geExistingGems + onOrderGems;
        int totalWoolCovered = geExistingWool + onOrderWool;
        int totalNatsCovered = geExistingNats + onOrderNats;

        int lowN = 0;
        int highN = upperBoundN;
        int targetBatchSize = 0;
        while (lowN <= highN) {
            int mid = (lowN + highN) >>> 1;
            long incrementalCost = (long) Math.max(0, mid - totalBarsCovered) * goldBid
                    + (long) Math.max(0, mid - totalGemsCovered) * finalGemBid
                    + (long) Math.max(0, (mid + geExistingUnstrung) - totalWoolCovered) * woolBid
                    + (config.alchFinished()
                    ? (long) Math.max(0, (mid + geExistingUnstrung + geExistingStrung) - totalNatsCovered) * natureBid
                    : 0L);
            if (incrementalCost <= spendableGold) {
                targetBatchSize = mid;
                lowN = mid + 1;
            } else {
                highN = mid - 1;
            }
        }

        if (geNeedMould && Rs2GrandExchange.hasBuyOffer(ItemID.AMULET_MOULD) == null) {
            queuedBuyOrders.add(new PendingOrder(ItemID.AMULET_MOULD, AMULET_MOULD_NAME, 1, mouldBase, Math.max(overpay, 15), false));
        }
        if (geNeedFireStaff && Rs2GrandExchange.hasBuyOffer(ItemID.STAFF_OF_FIRE) == null) {
            queuedBuyOrders.add(new PendingOrder(ItemID.STAFF_OF_FIRE, STAFF_OF_FIRE_NAME, 1, staffBase, Math.max(overpay, 10), false));
        }

        int barsNeeded = Math.max(0, targetBatchSize - totalBarsCovered);
        int gemsNeeded = Math.max(0, targetBatchSize - totalGemsCovered);
        int woolNeeded = Math.max(0, (targetBatchSize + geExistingUnstrung) - totalWoolCovered);
        int natureNeeded = config.alchFinished()
                ? Math.max(0, (targetBatchSize + geExistingUnstrung + geExistingStrung) - totalNatsCovered)
                : 0;

        if (barsNeeded > 0 && !activeBuyOrders.containsKey(ItemID.GOLD_BAR)) {
            queuedBuyOrders.add(new PendingOrder(ItemID.GOLD_BAR, GOLD_BAR_NAME, barsNeeded, goldBarBase, overpay, false, goldBid, 0, false));
        }
        if (gemsNeeded > 0 && !activeBuyOrders.containsKey(jewelry.getCutGemId())) {
            queuedBuyOrders.add(new PendingOrder(
                    jewelry.getCutGemId(),
                    jewelry.getCutGemName(),
                    gemsNeeded,
                    currentGemPrice,
                    overpay,
                    false,
                    finalGemBid,
                    gemHardCap,
                    true
            ));
        }
        if (woolNeeded > 0 && !activeBuyOrders.containsKey(ItemID.BALL_OF_WOOL)) {
            queuedBuyOrders.add(new PendingOrder(ItemID.BALL_OF_WOOL, BALL_OF_WOOL_NAME, woolNeeded, woolBase, overpay, false, woolBid, 0, false));
        }
        if (natureNeeded > 0 && !activeBuyOrders.containsKey(ItemID.NATURERUNE)) {
            queuedBuyOrders.add(new PendingOrder(ItemID.NATURERUNE, NATURE_RUNE_NAME, natureNeeded, natureBase, overpay, false, natureBid, 0, false));
        }

        logInfo("GE_PLAN", String.format(
                "Batch math | coins=%d | spendable=%d | HA=%d | enforceMinProfit=%s (target=%s, min=%d) | otherCost=%d (bar=%d,wool=%d,nat=%d) | gem(base=%d,marketBid=%d,cap=%d,finalBid=%d) | totalUnitCost=%d | projProfit=%+d gp/u | targetN=%d (max=%d) | onOrder(bar=%d,gem=%d,wool=%d,nat=%d) | need(bar=%d,gem=%d,wool=%d,nat=%d) | queued=%d | adopted=%d",
                availableCoins, spendableGold,
                highAlchValue, config.enforceMinProfit(), activeProfitTarget, minProfitGp,
                otherComponentsCost, goldBid, woolBid, natureBid,
                currentGemPrice, marketGemBid, computedMaxGemPrice, finalGemBid,
                totalUnitCost, projectedProfitPerUnit,
                targetBatchSize, upperBoundN,
                onOrderBars, onOrderGems, onOrderWool, onOrderNats,
                barsNeeded, gemsNeeded, woolNeeded, natureNeeded,
                queuedBuyOrders.size(), activeBuyOrders.size()
        ));

        if (queuedBuyOrders.isEmpty() && activeBuyOrders.isEmpty()) {
            boolean hasAnyWork = (geExistingBars > 0 && geExistingGems > 0)
                    || (geExistingUnstrung > 0 && geExistingWool > 0)
                    || (geExistingStrung > 0 && (!config.alchFinished() || geExistingNats > 0));
            if (!hasAnyWork) {
                String msg = String.format("Not enough GP (%d) for 1 set (unit cost ~%d gp).", availableCoins, totalUnitCost);
                logWarn("GE_PLAN", msg);
                Microbot.showMessage(msg);
                statusDetail = msg;
                shutdown();
                return;
            }
            if (Rs2GrandExchange.isOpen()) {
                Rs2GrandExchange.closeExchange();
                sleepUntil(() -> !Rs2GrandExchange.isOpen(), 3000);
                sleep(800, 1300);
            }
            transitionTo(State.WALK_TO_EDGEVILLE, "Supplies already banked -> Edgeville");
            return;
        }

        statusDetail = activeBuyOrders.isEmpty()
                ? "GE: buying batch of " + targetBatchSize + " sets"
                : "GE: resuming " + activeBuyOrders.size() + " open offer(s)";
        gePhase = GePhase.EXECUTE_PURCHASES;
    }

    private int adoptExistingBuyOfferIfPresent(int itemId, String itemName, int basePrice, int overpay,
                                               int hardCap, boolean gemOrder) {
        GrandExchangeOfferDetails details = Rs2GrandExchange.hasBuyOffer(itemId);
        if (details == null || !details.isInProgress()) {
            return 0;
        }
        int remaining = Math.max(0, details.getTotalQuantity() - details.getQuantitySold());
        int existingPrice = (int) Math.max(1L, details.getPrice());
        long now = System.currentTimeMillis();
        PendingOrder adopted = new PendingOrder(
                itemId,
                itemName,
                remaining,
                basePrice,
                overpay,
                false,
                existingPrice,
                hardCap,
                gemOrder
        );
        adopted.placedAtMs = now;
        adopted.lastFillCount = details.getQuantitySold();
        adopted.lastFillTimeMs = now;
        activeBuyOrders.put(itemId, adopted);
        logInfo("GE_PLAN", String.format("Adopted existing open GE BUY offer: '%s' (%d/%d @ %d gp, cap=%s)",
                itemName, details.getQuantitySold(), details.getTotalQuantity(), existingPrice,
                hardCap > 0 ? hardCap + "gp" : "none"));
        return remaining;
    }

    private void handleGeExecutePurchases() {
        if (!ensureGeOpen()) {
            return;
        }

        JewelryType jewelry = config.jewelryType();

        // Detect live Profit Target config changes while waiting in GE
        if (config.profitTarget() != lastConfiguredProfitTarget) {
            ProfitTarget updated = config.profitTarget();
            logInfo("GE_BUY", String.format("Profit Target changed live: %s -> %s; updating open gem offer",
                    lastConfiguredProfitTarget, updated));
            lastConfiguredProfitTarget = updated;
            activeProfitTarget = updated;
            PendingOrder openGem = activeBuyOrders.get(jewelry.getCutGemId());
            if (openGem != null) {
                Rs2GrandExchange.abortOffer(openGem.itemName, false);
                sleep(900, 1400);
                Rs2GrandExchange.collectAllToInventory();
                sleep(800, 1300);
                activeBuyOrders.remove(jewelry.getCutGemId());
                gePhase = GePhase.PLAN_PURCHASES;
                return;
            }
        }

        // 1. Place at most ONE queued buy order per tick with humanized pacing
        if (!queuedBuyOrders.isEmpty() && Rs2GrandExchange.getAvailableSlot() != null) {
            PendingOrder order = queuedBuyOrders.peek();
            // Safety guard: never place a duplicate buy offer if one is already open in GE
            GrandExchangeOfferDetails alreadyOpen = Rs2GrandExchange.hasBuyOffer(order.itemId);
            if (alreadyOpen != null && alreadyOpen.isInProgress()) {
                logWarn("GE_BUY", String.format("Skipping duplicate BUY for '%s': offer already active (%d/%d @ %d gp); adopting instead",
                        order.itemName, alreadyOpen.getQuantitySold(), alreadyOpen.getTotalQuantity(), alreadyOpen.getPrice()));
                queuedBuyOrders.poll();
                order.placedAtMs = System.currentTimeMillis();
                order.lastFillCount = alreadyOpen.getQuantitySold();
                order.lastFillTimeMs = order.placedAtMs;
                order.activePrice = (int) Math.max(1L, alreadyOpen.getPrice());
                activeBuyOrders.put(order.itemId, order);
                return;
            }

            int currentCoins = Rs2Inventory.itemQuantity(ItemID.COINS);
            int maxQtyAffordable = order.activePrice > 0 ? currentCoins / order.activePrice : 0;
            if (maxQtyAffordable <= 0) {
                logWarn("GE_BUY", String.format("Insufficient coins (%d) for '%s' @ %d gp; skipping order",
                        currentCoins, order.itemName, order.activePrice));
                queuedBuyOrders.poll();
                return;
            }
            if (order.remainingQuantity > maxQtyAffordable) {
                logWarn("GE_BUY", String.format("Clamping '%s' qty %d -> %d based on current coins (%d @ %d gp)",
                        order.itemName, order.remainingQuantity, maxQtyAffordable, currentCoins, order.activePrice));
                order.remainingQuantity = maxQtyAffordable;
            }

            statusDetail = String.format("GE: buying %dx %s @ %d gp", order.remainingQuantity, order.itemName, order.activePrice);
            logInfo("GE_BUY", String.format("Placing BUY offer: %dx '%s' (id=%d) @ %d gp (base=%d, +%d%%, attempt=%d, coins=%d, freeSlots=%d)",
                    order.remainingQuantity, order.itemName, order.itemId, order.activePrice, order.basePrice,
                    order.priceAdjustmentPercent, order.reofferAttempts, currentCoins, Rs2GrandExchange.getAvailableSlotsCount()));

            GrandExchangeRequest request = GrandExchangeRequest.builder()
                    .action(GrandExchangeAction.BUY)
                    .itemName(order.itemName)
                    .exact(true)
                    .quantity(order.remainingQuantity)
                    .price(order.activePrice)
                    .toBank(true)
                    .build();

            boolean placed = Rs2GrandExchange.processOffer(request);
            logInfo("GE_BUY", "processOffer(BUY '" + order.itemName + "') returned " + placed);
            if (placed) {
                queuedBuyOrders.poll();
                long placedNow = System.currentTimeMillis();
                order.placedAtMs = placedNow;
                order.lastFillCount = 0;
                order.lastFillTimeMs = placedNow;
                activeBuyOrders.put(order.itemId, order);
                sleep(1200, 2200);
            } else {
                logWarn("GE_BUY", "processOffer failed for '" + order.itemName + "'; returning to GE overview to retry");
                Rs2GrandExchange.backToOverview();
                sleep(900, 1400);
            }
            return;
        }

        // 2. Monitor active orders for completion, auto step-down, or 45s timeout -> cancel & re-offer +5%
        long now = System.currentTimeMillis();
        boolean holdingAtCap = false;
        Iterator<Map.Entry<Integer, PendingOrder>> it = activeBuyOrders.entrySet().iterator();
        while (it.hasNext()) {
            if (!isRunning()) {
                return;
            }
            PendingOrder order = it.next().getValue();
            GrandExchangeOfferDetails details = Rs2GrandExchange.hasBuyOffer(order.itemId);
            GrandExchangeSlots slot = Rs2GrandExchange.findSlotForItem(order.itemId, false);
            boolean boughtFlag = slot != null && Rs2GrandExchange.hasBoughtOffer(slot);

            if (details == null && !boughtFlag) {
                logInfo("GE_BUY", String.format("BUY already collected for '%s'; removing from active list", order.itemName));
                it.remove();
                continue;
            }

            if (details == null || details.isCompleted() || boughtFlag) {
                logInfo("GE_BUY", String.format("BUY completed for '%s' (details=%s, boughtFlag=%s); collecting to bank",
                        order.itemName,
                        details != null ? details.getQuantitySold() + "/" + details.getTotalQuantity() + " state=" + details.getState() : "null",
                        boughtFlag));
                sleep(600, 1100);
                Rs2GrandExchange.collectAllToBank();
                sleep(800, 1300);
                it.remove();
                return;
            }

            if (details.getQuantitySold() > order.lastFillCount) {
                order.lastFillCount = details.getQuantitySold();
                order.lastFillTimeMs = now;
            }

            long elapsed = now - order.placedAtMs;
            logThrottledMs("ge_buy_wait_" + order.itemId, 15_000L, "DEBUG", "GE_BUY", String.format(
                    "Waiting BUY '%s': %d/%d @ %d gp (cap=%s) | state=%s | elapsed=%ds/45s",
                    order.itemName, details.getQuantitySold(), details.getTotalQuantity(),
                    order.activePrice, order.maxAllowedPrice > 0 ? order.maxAllowedPrice + "gp" : "none",
                    details.getState(), elapsed / 1000L));

            if (elapsed >= GE_OFFER_TIMEOUT_MS) {
                // Strict rule: never exceed maxAllowedPrice on capped gem orders; optionally auto step-down Profit Target
                if (order.maxAllowedPrice > 0) {
                    if (order.activePrice >= order.maxAllowedPrice) {
                        long stepDownMs = Math.max(1, config.stepDownMinutes()) * 60_000L;
                        long idleSinceFillMs = now - order.lastFillTimeMs;
                        ProfitTarget nextTier = (order.gemOrder && activeProfitTarget != null)
                                ? activeProfitTarget.nextLower()
                                : null;

                        if (order.gemOrder && config.autoStepDown() && nextTier != null && idleSinceFillMs >= stepDownMs) {
                            stepDownGemOrder(order, details, jewelry, nextTier, it);
                            return;
                        }

                        holdingAtCap = true;
                        if (order.gemOrder && config.autoStepDown() && nextTier != null) {
                            long minsLeft = Math.max(1L, (stepDownMs - idleSinceFillMs + 59_999L) / 60_000L);
                            statusDetail = String.format("GE: limit %s @ %d gp (~%dm step-down)", order.itemName, order.activePrice, minsLeft);
                        } else {
                            statusDetail = String.format("GE: limit %s @ %d gp (cap)", order.itemName, order.activePrice);
                        }
                        logThrottledMs("ge_cap_hold_" + order.itemId, 30_000L, "INFO", "GE_BUY", String.format(
                                "Limit order '%s' holding at hard cap (%d gp, %d/%d bought, idle=%ds, target=%s)",
                                order.itemName, order.maxAllowedPrice, details.getQuantitySold(),
                                details.getTotalQuantity(), idleSinceFillMs / 1000L, activeProfitTarget));
                        continue;
                    }
                    int proposedPrice = computeAdjustedPrice(order.basePrice, order.priceAdjustmentPercent + GE_REOFFER_STEP_PERCENT, false);
                    int cappedNextPrice = Math.min(order.maxAllowedPrice, proposedPrice);
                    if (cappedNextPrice <= order.activePrice) {
                        holdingAtCap = true;
                        statusDetail = String.format("GE: limit %s @ %d gp (cap)", order.itemName, order.activePrice);
                        continue;
                    }
                }

                if (order.reofferAttempts >= MAX_GE_REOFFER_ATTEMPTS) {
                    String msg = "GE buy offer timed out repeatedly for " + order.itemName;
                    logWarn("GE_BUY", msg);
                    Microbot.showMessage(msg);
                    Rs2GrandExchange.abortOffer(order.itemName, true);
                    shutdown();
                    return;
                }

                int remaining = Math.max(0, details.getTotalQuantity() - details.getQuantitySold());
                int nextPercent = order.priceAdjustmentPercent + GE_REOFFER_STEP_PERCENT;
                int rawNextPrice = computeAdjustedPrice(order.basePrice, nextPercent, false);
                int finalNextPrice = order.maxAllowedPrice > 0
                        ? Math.min(order.maxAllowedPrice, rawNextPrice)
                        : rawNextPrice;

                statusDetail = String.format("GE: %s stalled (>45s), re-offering @ %d gp",
                        order.itemName, finalNextPrice);
                logWarn("GE_BUY", String.format(
                        "BUY timed out (>45s) for '%s' (%d/%d bought). Aborting & re-offering @ %d gp (cap=%s, remaining=%d)",
                        order.itemName, details.getQuantitySold(), details.getTotalQuantity(),
                        finalNextPrice, order.maxAllowedPrice > 0 ? order.maxAllowedPrice + "gp" : "none", remaining));

                boolean aborted = Rs2GrandExchange.abortOffer(order.itemName, false);
                sleep(900, 1400);
                boolean collected = Rs2GrandExchange.collectAllToInventory();
                logInfo("GE_BUY", "Abort result=" + aborted + ", collectAllToInventory=" + collected + ", coinsNow=" + Rs2Inventory.itemQuantity(ItemID.COINS));
                sleep(800, 1300);
                it.remove();

                if (remaining > 0) {
                    order.reofferAttempts++;
                    order.priceAdjustmentPercent = nextPercent;
                    order.remainingQuantity = remaining;
                    order.activePrice = finalNextPrice;
                    queuedBuyOrders.addFirst(order);
                }
                return;
            }
        }

        // 3. Collect completed items and finish GE phase when everything is bought
        if (queuedBuyOrders.isEmpty() && activeBuyOrders.isEmpty()) {
            logInfo("GE_BUY", "All GE buy orders completed; collecting to bank and closing GE");
            sleep(600, 1000);
            Rs2GrandExchange.collectAllToBank();
            sleep(800, 1300);
            Rs2GrandExchange.closeExchange();
            sleepUntil(() -> !Rs2GrandExchange.isOpen(), 3000);
            sleep(800, 1400);
            resetGeSession();
            transitionTo(State.WALK_TO_EDGEVILLE, "GE restock complete -> Edgeville");
            return;
        }

        if (!holdingAtCap) {
            statusDetail = String.format("GE: waiting on %d active buy offer(s)", activeBuyOrders.size());
        }
    }

    private void stepDownGemOrder(PendingOrder order, GrandExchangeOfferDetails details,
                                  JewelryType jewelry, ProfitTarget nextTier,
                                  Iterator<Map.Entry<Integer, PendingOrder>> it) {
        int overpay = Math.max(0, config.geOverpayPercent());
        int otherCost = lastOtherComponentsCost > 0
                ? lastOtherComponentsCost
                : (computeAdjustedPrice(fetchMarketPrice(ItemID.GOLD_BAR, true), overpay, false)
                + computeAdjustedPrice(fetchMarketPrice(ItemID.BALL_OF_WOOL, true), overpay, false)
                + (config.alchFinished() ? computeAdjustedPrice(fetchMarketPrice(ItemID.NATURERUNE, true), overpay, false) : 0));

        int highAlchValue = jewelry.getHighAlchValue();
        int newMaxGemPrice = highAlchValue - nextTier.getMinProfitGp() - otherCost;
        int currentGemPrice = fetchMarketPrice(order.itemId, true);
        int marketGemBid = (int) Math.ceil(currentGemPrice * (1.0 + overpay / 100.0));
        int newFinalGemBid = Math.max(1, Math.min(marketGemBid, newMaxGemPrice));

        ProfitTarget previousTier = activeProfitTarget;
        activeProfitTarget = nextTier;
        maxAllowedGemPrice = newMaxGemPrice;
        cachedUnitMaterialCost = otherCost + newFinalGemBid;
        projectedProfitPerUnit = highAlchValue - cachedUnitMaterialCost;

        int remaining = Math.max(0, details.getTotalQuantity() - details.getQuantitySold());
        String msg = String.format(
                "Auto step-down: no fills on '%s' for %d min at %s -> stepping down to %s (new Max Gem Bid=%d gp, bid=%d gp, remaining=%d)",
                order.itemName, config.stepDownMinutes(), previousTier, nextTier, newMaxGemPrice, newFinalGemBid, remaining);
        logInfo("GE_BUY", msg);
        Microbot.log("[EdgevilleJewelryAlcher] " + msg);

        statusDetail = String.format("GE: step-down %s -> %s (%d gp)", previousTier.name(), nextTier.name(), newFinalGemBid);

        boolean aborted = Rs2GrandExchange.abortOffer(order.itemName, false);
        sleep(900, 1400);
        boolean collected = Rs2GrandExchange.collectAllToInventory();
        logInfo("GE_BUY", "Step-down abort=" + aborted + ", collectAllToInventory=" + collected + ", coinsNow=" + Rs2Inventory.itemQuantity(ItemID.COINS));
        sleep(800, 1300);
        it.remove();

        if (remaining > 0 && newMaxGemPrice > 1) {
            long now = System.currentTimeMillis();
            order.remainingQuantity = remaining;
            order.maxAllowedPrice = newMaxGemPrice;
            order.activePrice = newFinalGemBid;
            order.lastFillCount = 0;
            order.lastFillTimeMs = now;
            order.reofferAttempts = 0;
            queuedBuyOrders.addFirst(order);
        }
    }

    // -------------------------------------------------------------------------
    // STATE 4: WALK_TO_EDGEVILLE
    // -------------------------------------------------------------------------
    private void handleWalkToEdgeville() {
        if (Rs2GrandExchange.isOpen()) {
            Rs2GrandExchange.closeExchange();
            sleepUntil(() -> !Rs2GrandExchange.isOpen(), 3000);
            return;
        }
        closeBankIfOpen();

        int dist = distanceTo(EDGEVILLE_BANK_TILE);
        if (dist >= 0 && dist <= 10) {
            logInfo("WALK", "Arrived at Edgeville bank (dist=" + dist + ", loc=" + formatPoint(Rs2Player.getWorldLocation()) + ")");
            transitionTo(State.CHECK_SUPPLIES, "Arrived at Edgeville bank");
            return;
        }
        statusDetail = "Walking to Edgeville (" + dist + " tiles)";
        logThrottled("walk_edge", "INFO", "WALK", "Walking to Edgeville | loc=" + formatPoint(Rs2Player.getWorldLocation()) + " | dist=" + dist);
        Rs2Walker.walkTo(EDGEVILLE_BANK_TILE, 4);
    }

    // -------------------------------------------------------------------------
    // STATE 5: SMELT_JEWELRY
    // -------------------------------------------------------------------------
    private void handleSmeltJewelry() {
        JewelryType jewelry = config.jewelryType();

        if (hasSmeltingMaterialsInInventory(jewelry)) {
            closeBankIfOpen();
            smeltAtEdgevilleFurnace(jewelry);
            return;
        }

        statusDetail = "Banking for smelting supplies";
        if (!ensureBankOpen(BankLocation.EDGEVILLE)) {
            return;
        }

        Rs2Bank.setWithdrawAsItem();
        if (!Rs2Inventory.isEmpty() && !Rs2Inventory.onlyContains(ItemID.AMULET_MOULD)) {
            boolean deposited = Rs2Bank.depositAllExcept(ItemID.AMULET_MOULD);
            boolean cleaned = sleepUntil(() -> Rs2Inventory.isEmpty() || Rs2Inventory.onlyContains(ItemID.AMULET_MOULD), 2500);
            if (!cleaned) {
                logWarn("SMELT", "Deposit did not finish (deposited=" + deposited + ", emptySlots=" + Rs2Inventory.emptySlotCount() + "); retrying before withdrawing");
                return;
            }
        }

        if (!Rs2Inventory.hasItem(ItemID.AMULET_MOULD)) {
            if (!Rs2Bank.hasItem(ItemID.AMULET_MOULD)) {
                logWarn("SMELT", "Missing Amulet mould in bank & inventory -> CHECK_SUPPLIES");
                transitionTo(State.CHECK_SUPPLIES, "Missing Amulet mould");
                return;
            }
            Rs2Bank.withdrawOne(ItemID.AMULET_MOULD);
            if (!sleepUntil(() -> Rs2Inventory.hasItem(ItemID.AMULET_MOULD), 2500)) {
                logWarn("SMELT", "Amulet mould withdraw did not register yet; retrying");
                return;
            }
        }

        int barsInBank = Rs2Bank.count(ItemID.GOLD_BAR);
        int gemsInBank = Rs2Bank.count(jewelry.getCutGemId());
        int freePairsCapacity = Rs2Inventory.emptySlotCount() / 2;
        int pairsToWithdraw = Math.min(SMELT_BATCH_SIZE, Math.min(freePairsCapacity, Math.min(barsInBank, gemsInBank)));

        logInfo("SMELT", String.format("Edgeville bank check | barsInBank=%d | %sInBank=%d | emptySlots=%d | withdrawing=%d",
                barsInBank, jewelry.getCutGemName(), gemsInBank, Rs2Inventory.emptySlotCount(), pairsToWithdraw));

        if (barsInBank <= 0 || gemsInBank <= 0) {
            Rs2Bank.depositAll();
            if (!sleepUntil(Rs2Inventory::isEmpty, 2500)) {
                return;
            }
            int unstrungBank = Rs2Bank.count(jewelry.getUnstrungAmuletId());
            int woolBank = Rs2Bank.count(ItemID.BALL_OF_WOOL);
            logInfo("SMELT", String.format("All bars/gems smelted | unstrungInBank=%d | woolInBank=%d", unstrungBank, woolBank));
            if (unstrungBank > 0 && woolBank > 0) {
                transitionTo(State.STRING_JEWELRY, "Finished smelting -> stringing amulets");
            } else {
                transitionTo(State.CHECK_SUPPLIES, "Smelting complete -> rechecking supplies");
            }
            return;
        }

        if (pairsToWithdraw <= 0) {
            logWarn("SMELT", "No free inventory pairs available (emptySlots=" + Rs2Inventory.emptySlotCount() + "); depositing again next tick");
            return;
        }

        Rs2Bank.withdrawX(ItemID.GOLD_BAR, pairsToWithdraw);
        boolean gotBars = sleepUntil(() -> Rs2Inventory.itemQuantity(ItemID.GOLD_BAR) >= pairsToWithdraw, 2500);
        Rs2Bank.withdrawX(jewelry.getCutGemId(), pairsToWithdraw);
        boolean gotGems = sleepUntil(() -> Rs2Inventory.itemQuantity(jewelry.getCutGemId()) >= pairsToWithdraw, 2500);

        int invBars = Rs2Inventory.itemQuantity(ItemID.GOLD_BAR);
        int invGems = Rs2Inventory.itemQuantity(jewelry.getCutGemId());
        logInfo("SMELT", String.format("Withdrew smelting batch | invMould=%s, invBars=%d/%d (ok=%s), invGems=%d/%d (ok=%s)",
                Rs2Inventory.hasItem(ItemID.AMULET_MOULD), invBars, pairsToWithdraw, gotBars, invGems, pairsToWithdraw, gotGems));

        if (invBars < pairsToWithdraw || invGems < pairsToWithdraw) {
            logWarn("SMELT", "Incomplete smelting withdrawal; keeping bank open to retry cleanly");
            return;
        }
        closeBankIfOpen();
    }

    private void smeltAtEdgevilleFurnace(JewelryType jewelry) {
        statusDetail = "Smelting " + jewelry.getUnstrungAmuletName();

        Rs2TileObjectModel furnace = Microbot.getRs2TileObjectCache().query()
                .withName("Furnace")
                .where(o -> o.hasActionContaining("Smelt"))
                .nearestOnClientThread(EDGEVILLE_FURNACE_TILE, FURNACE_SEARCH_RADIUS);

        int distToFurnace = distanceTo(EDGEVILLE_FURNACE_TILE);
        if (furnace == null || distToFurnace < 0 || distToFurnace > 12) {
            logInfo("SMELT", "Walking to Edgeville Furnace (furnaceFound=" + (furnace != null) + ", dist=" + distToFurnace + ")");
            Rs2Walker.walkTo(EDGEVILLE_FURNACE_TILE, 2);
            return;
        }

        if (!Rs2Camera.isTileOnScreen(furnace.getLocalLocation())) {
            logDebug("SMELT", "Furnace off-screen; turning camera");
            Rs2Camera.turnTo(furnace.getLocalLocation());
        }

        boolean clickedFurnace = furnace.click("Smelt");
        logInfo("SMELT", "Clicked Furnace('Smelt')=" + clickedFurnace + " at " + formatPoint(furnace.getWorldLocation()));
        if (!clickedFurnace) {
            return;
        }

        boolean interfaceOpen = sleepUntilTrue(
                () -> Rs2Widget.isGoldCraftingWidgetOpen() || Rs2Widget.isProductionWidgetOpen(),
                250,
                12_000
        );
        boolean isGoldWidget = Rs2Widget.isGoldCraftingWidgetOpen();
        boolean isProdWidget = Rs2Widget.isProductionWidgetOpen();
        logInfo("SMELT", String.format("Furnace interface check | open=%s (goldWidget=%s, prodWidget=%s)",
                interfaceOpen, isGoldWidget, isProdWidget));
        if (!interfaceOpen) {
            return;
        }

        boolean clicked = isProdWidget
                ? Rs2Widget.clickWidget(jewelry.getCraftingWidgetName(), Optional.of(270), 13, false)
                : Rs2Widget.clickWidget(jewelry.getCraftingWidgetName());
        logInfo("SMELT", "Clicked crafting widget '" + jewelry.getCraftingWidgetName() + "' -> " + clicked);
        if (!clicked) {
            return;
        }

        int beforeCrafted = amuletsCrafted;
        waitForBatchConsumption(
                "SMELT",
                () -> Math.min(Rs2Inventory.itemQuantity(ItemID.GOLD_BAR), Rs2Inventory.itemQuantity(jewelry.getCutGemId())),
                consumed -> amuletsCrafted += consumed
        );
        logInfo("SMELT", String.format("Smelt batch loop ended | craftedThisPass=%d | totalCrafted=%d | invBarsLeft=%d",
                amuletsCrafted - beforeCrafted, amuletsCrafted, Rs2Inventory.itemQuantity(ItemID.GOLD_BAR)));

        Rs2Antiban.actionCooldown();
        Rs2Antiban.takeMicroBreakByChance();
    }

    // -------------------------------------------------------------------------
    // STATE 6: STRING_JEWELRY
    // -------------------------------------------------------------------------
    private void handleStringJewelry() {
        JewelryType jewelry = config.jewelryType();

        if (Rs2Inventory.hasItem(jewelry.getUnstrungAmuletId()) && Rs2Inventory.hasItem(ItemID.BALL_OF_WOOL)) {
            closeBankIfOpen();
            stringAmuletsInInventory(jewelry);
            return;
        }

        statusDetail = "Banking for stringing supplies";
        if (!ensureBankOpen(BankLocation.EDGEVILLE)) {
            return;
        }

        Rs2Bank.setWithdrawAsItem();
        if (!Rs2Inventory.isEmpty()) {
            Rs2Bank.depositAll();
            if (!sleepUntil(Rs2Inventory::isEmpty, 2500)) {
                logWarn("STRING", "Deposit did not empty inventory (emptySlots=" + Rs2Inventory.emptySlotCount() + "); retrying");
                return;
            }
        }

        int unstrungInBank = Rs2Bank.count(jewelry.getUnstrungAmuletId());
        int woolInBank = Rs2Bank.count(ItemID.BALL_OF_WOOL);
        int pairsToWithdraw = Math.min(STRING_BATCH_SIZE, Math.min(unstrungInBank, woolInBank));

        logInfo("STRING", String.format("Edgeville bank check | unstrungInBank=%d | woolInBank=%d | withdrawing=%d",
                unstrungInBank, woolInBank, pairsToWithdraw));

        if (pairsToWithdraw <= 0) {
            logInfo("STRING", "All unstrung amulets strung -> CHECK_SUPPLIES");
            transitionTo(State.CHECK_SUPPLIES, "Stringing complete -> checking next phase");
            return;
        }

        Rs2Bank.withdrawX(jewelry.getUnstrungAmuletId(), pairsToWithdraw);
        boolean gotUnstrung = sleepUntil(() -> Rs2Inventory.itemQuantity(jewelry.getUnstrungAmuletId()) >= pairsToWithdraw, 2500);
        Rs2Bank.withdrawX(ItemID.BALL_OF_WOOL, pairsToWithdraw);
        boolean gotWool = sleepUntil(() -> Rs2Inventory.itemQuantity(ItemID.BALL_OF_WOOL) >= pairsToWithdraw, 2500);

        int invUnstrung = Rs2Inventory.itemQuantity(jewelry.getUnstrungAmuletId());
        int invWool = Rs2Inventory.itemQuantity(ItemID.BALL_OF_WOOL);
        logInfo("STRING", String.format("Withdrew stringing batch | invUnstrung=%d/%d (ok=%s), invWool=%d/%d (ok=%s)",
                invUnstrung, pairsToWithdraw, gotUnstrung, invWool, pairsToWithdraw, gotWool));

        if (invUnstrung < pairsToWithdraw || invWool < pairsToWithdraw) {
            logWarn("STRING", "Incomplete stringing withdrawal; keeping bank open to retry cleanly");
            return;
        }
        closeBankIfOpen();
    }

    private void stringAmuletsInInventory(JewelryType jewelry) {
        statusDetail = "Stringing " + jewelry.getStrungAmuletName();

        boolean combined = Rs2Inventory.combineClosest(ItemID.BALL_OF_WOOL, jewelry.getUnstrungAmuletId());
        logInfo("STRING", "combineClosest(Ball of wool, " + jewelry.getUnstrungAmuletName() + ") -> " + combined);
        if (!combined) {
            return;
        }

        boolean makeMenuOpen = sleepUntilTrue(
                () -> Rs2Widget.isProductionWidgetOpen() || Rs2Dialogue.hasCombinationDialogue(),
                200,
                5_000
        );
        logInfo("STRING", "Make-All menu open=" + makeMenuOpen);
        if (!makeMenuOpen) {
            return;
        }

        boolean clickedOption = Rs2Dialogue.clickCombinationOption(jewelry.getStrungAmuletName());
        if (!clickedOption) {
            logInfo("STRING", "clickCombinationOption returned false; pressing SPACE");
            Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
        }

        int beforeStrung = amuletsStrung;
        waitForBatchConsumption(
                "STRING",
                () -> Math.min(Rs2Inventory.itemQuantity(jewelry.getUnstrungAmuletId()), Rs2Inventory.itemQuantity(ItemID.BALL_OF_WOOL)),
                consumed -> amuletsStrung += consumed
        );
        logInfo("STRING", String.format("String batch loop ended | strungThisPass=%d | totalStrung=%d | invUnstrungLeft=%d",
                amuletsStrung - beforeStrung, amuletsStrung, Rs2Inventory.itemQuantity(jewelry.getUnstrungAmuletId())));

        Rs2Antiban.actionCooldown();
        Rs2Antiban.takeMicroBreakByChance();
    }

    // -------------------------------------------------------------------------
    // STATE 7: HIGH_ALCH
    // -------------------------------------------------------------------------
    private void handleHighAlch() {
        JewelryType jewelry = config.jewelryType();

        if (!Rs2Equipment.isWearing(ItemID.STAFF_OF_FIRE)) {
            if (Rs2Inventory.hasItem(ItemID.STAFF_OF_FIRE)) {
                closeBankIfOpen();
                equipFireStaffFromInventory();
                return;
            }
            if (!ensureAnyBankOpen()) {
                return;
            }
            if (!Rs2Bank.hasItem(ItemID.STAFF_OF_FIRE)) {
                logWarn("ALCH", "Missing Staff of fire in bank/inv -> CHECK_SUPPLIES");
                closeBankIfOpen();
                transitionTo(State.CHECK_SUPPLIES, "Missing Staff of fire");
                return;
            }
            Rs2Bank.setWithdrawAsItem();
            if (Rs2Inventory.isFull()) {
                Rs2Bank.depositAll();
                Rs2Inventory.waitForInventoryChanges(1800);
            }
            Rs2Bank.withdrawOne(ItemID.STAFF_OF_FIRE);
            if (Rs2Inventory.waitForInventoryChanges(1800)) {
                equipFireStaffFromInventory();
            }
            return;
        }

        int notedId = jewelry.getNotedStrungAmuletId();
        boolean hasNotedAmulets = Rs2Inventory.itemQuantity(notedId) > 0;
        boolean hasNatureRunes = Rs2Inventory.itemQuantity(ItemID.NATURERUNE) > 0;

        if (!hasNotedAmulets || !hasNatureRunes) {
            statusDetail = "Withdrawing noted amulets & Nature runes";
            if (!ensureAnyBankOpen()) {
                return;
            }

            if (!Rs2Inventory.isEmpty() && !Rs2Inventory.onlyContains(ItemID.COINS, ItemID.NATURERUNE, notedId)) {
                Rs2Bank.depositAllExcept(ItemID.COINS, ItemID.NATURERUNE, notedId);
                if (!sleepUntil(() -> Rs2Inventory.isEmpty() || Rs2Inventory.onlyContains(ItemID.COINS, ItemID.NATURERUNE, notedId), 2500)) {
                    logWarn("ALCH", "Deposit before alch withdraw did not finish yet; retrying");
                    return;
                }
            }

            if (Rs2Bank.hasItem(ItemID.NATURERUNE)) {
                Rs2Bank.setWithdrawAsItem();
                Rs2Bank.withdrawAll(ItemID.NATURERUNE);
                sleepUntil(() -> Rs2Inventory.itemQuantity(ItemID.NATURERUNE) > 0, 2500);
            }

            if (Rs2Bank.hasItem(jewelry.getStrungAmuletId())) {
                Rs2Bank.setWithdrawAsNote();
                Rs2Bank.withdrawAll(jewelry.getStrungAmuletId());
                sleepUntil(() -> Rs2Inventory.itemQuantity(notedId) > 0, 2500);
                Rs2Bank.setWithdrawAsItem();
            }

            closeBankIfOpen();

            int notedNow = Rs2Inventory.itemQuantity(notedId);
            int natsNow = Rs2Inventory.itemQuantity(ItemID.NATURERUNE);
            logInfo("ALCH", String.format("Prepared alch inventory | notedAmulets=%d (id=%d) | natureRunes=%d | coins=%d",
                    notedNow, notedId, natsNow, Rs2Inventory.itemQuantity(ItemID.COINS)));

            if (notedNow <= 0 || natsNow <= 0) {
                transitionTo(State.CHECK_SUPPLIES, "No alch batch available -> rechecking");
            }
            return;
        }

        closeBankIfOpen();

        Rs2ItemModel notedStack = Rs2Inventory.get(notedId);
        if (notedStack == null) {
            cyclesCompleted++;
            logInfo("ALCH", "Noted stack finished -> cyclesCompleted=" + cyclesCompleted);
            transitionTo(State.CHECK_SUPPLIES, "High Alchemy batch finished");
            return;
        }

        if (!alchSlotAlignAttempted && notedStack.getSlot() != ALCH_PREFERRED_SLOT) {
            alchSlotAlignAttempted = true;
            Rs2Tab.switchToInventoryTab();
            sleep(250, 450);
            boolean moved = Rs2Inventory.moveItemToSlot(notedStack, ALCH_PREFERRED_SLOT);
            sleep(300, 500);
            Rs2ItemModel refreshed = Rs2Inventory.get(notedId);
            logInfo("ALCH", String.format("Optional slot alignment (slot %d -> %d): moved=%s, currentSlot=%d",
                    notedStack.getSlot(), ALCH_PREFERRED_SLOT, moved, refreshed != null ? refreshed.getSlot() : -1));
            if (refreshed != null) {
                notedStack = refreshed;
            }
        }

        int remainingBefore = notedStack.getQuantity();
        statusDetail = String.format("High Alching %s (%d left)", jewelry.getStrungAmuletName(), remainingBefore);

        Rs2Magic.alch(notedStack, 150, 350);
        boolean xpDropped = Rs2Player.waitForXpDrop(Skill.MAGIC, 4_000, false);

        int remainingAfter = Rs2Inventory.itemQuantity(notedId);
        int natsLeft = Rs2Inventory.itemQuantity(ItemID.NATURERUNE);
        if (xpDropped || remainingAfter < remainingBefore) {
            int delta = Math.max(1, remainingBefore - remainingAfter);
            amuletsAlched += delta;
            int haValue = getHighAlchValue(jewelry);
            int unitCost = getEffectiveUnitMaterialCost(jewelry);
            long profitDelta = (long) delta * (haValue - unitCost);
            estimatedProfitGp += profitDelta;
            statusDetail = String.format("High Alching %s (%d left)", jewelry.getStrungAmuletName(), remainingAfter);
            logDebug("ALCH", String.format("Alch cast ok | xpDrop=%s | %d->%d | nats=%d | ha=%d, cost=%d, profitDelta=%+d | totalAlched=%d",
                    xpDropped, remainingBefore, remainingAfter, natsLeft, haValue, unitCost, profitDelta, amuletsAlched));
        } else {
            logWarn("ALCH", String.format("Alch cast did NOT register XP drop or qty change (before=%d, after=%d, nats=%d)",
                    remainingBefore, remainingAfter, natsLeft));
        }

        if (remainingAfter <= 0 || natsLeft <= 0) {
            cyclesCompleted++;
            logInfo("ALCH", String.format("High Alch cycle #%d complete (totalAlched=%d, estProfit=%d gp)",
                    cyclesCompleted, amuletsAlched, estimatedProfitGp));
            transitionTo(State.CHECK_SUPPLIES, "High Alch cycle complete -> restocking");
            return;
        }

        int delay = sleepHumanized(config.minDelayMs(), config.maxDelayMs());
        logDebug("ALCH", "Humanized delay slept: " + delay + "ms");
    }

    // -------------------------------------------------------------------------
    // Shared helpers
    // -------------------------------------------------------------------------
    private void waitForBatchConsumption(String tag, IntSupplier remainingSupplier, IntConsumer onConsumed) {
        int lastCount = remainingSupplier.getAsInt();
        long lastProgressMs = System.currentTimeMillis();

        while (isRunning()) {
            if (Rs2Dialogue.hasContinue()) {
                logInfo(tag, "Level-up / continue dialogue detected mid-batch (remaining=" + lastCount + "); clicking continue");
                Rs2Dialogue.clickContinue();
                sleep(300, 600);
                break;
            }

            int currentCount = remainingSupplier.getAsInt();
            if (currentCount < lastCount) {
                int delta = lastCount - currentCount;
                onConsumed.accept(delta);
                lastCount = currentCount;
                lastProgressMs = System.currentTimeMillis();
            }

            if (currentCount <= 0) {
                break;
            }

            if (System.currentTimeMillis() - lastProgressMs >= CRAFT_IDLE_TIMEOUT_MS) {
                logWarn(tag, "Batch idle timeout (" + CRAFT_IDLE_TIMEOUT_MS + "ms) with " + currentCount + " items remaining; breaking to retry");
                break;
            }

            sleep(250, 350);
        }
    }

    private boolean hasSmeltingMaterialsInInventory(JewelryType jewelry) {
        return Rs2Inventory.hasItem(ItemID.AMULET_MOULD)
                && Rs2Inventory.hasItem(ItemID.GOLD_BAR)
                && Rs2Inventory.hasItem(jewelry.getCutGemId());
    }

    private boolean ensureAnyBankOpen() {
        if (Rs2Bank.isOpen()) {
            return true;
        }
        boolean near = Rs2Bank.isNearBank(15);
        logThrottled("open_any_bank", "INFO", "BANK", "Opening nearest bank | nearBank(15)=" + near + " | loc=" + formatPoint(Rs2Player.getWorldLocation()));
        boolean opened = near ? Rs2Bank.openBank() : Rs2Bank.walkToBankAndUseBank();
        boolean isOpenNow = Rs2Bank.isOpen();
        if (!isOpenNow) {
            logWarn("BANK", "ensureAnyBankOpen attempt did not open bank yet (opened=" + opened + ", isOpen=" + isOpenNow + ")");
        }
        return opened && isOpenNow;
    }

    private boolean ensureBankOpen(BankLocation location) {
        if (Rs2Bank.isOpen()) {
            return true;
        }
        boolean near = Rs2Bank.isNearBank(location, 15);
        logThrottled("open_bank_" + location.name(), "INFO", "BANK", "Opening bank " + location.name() + " | near=" + near + " | loc=" + formatPoint(Rs2Player.getWorldLocation()));
        boolean opened = near ? Rs2Bank.openBank() : Rs2Bank.walkToBankAndUseBank(location);
        boolean isOpenNow = Rs2Bank.isOpen();
        if (!isOpenNow) {
            logWarn("BANK", "ensureBankOpen(" + location.name() + ") did not open bank yet (opened=" + opened + ", isOpen=" + isOpenNow + ")");
        }
        return opened && isOpenNow;
    }

    private void closeBankIfOpen() {
        if (Rs2Bank.isOpen()) {
            Rs2Bank.closeBank();
            sleepUntil(() -> !Rs2Bank.isOpen(), 3000);
        }
    }

    private boolean ensureGeOpen() {
        if (Rs2GrandExchange.isOpen()) {
            return true;
        }
        closeBankIfOpen();
        boolean opened = Rs2GrandExchange.openExchange();
        boolean openNow = opened && sleepUntil(Rs2GrandExchange::isOpen, 5000);
        logInfo("GE", "ensureGeOpen: openExchange=" + opened + ", isOpen=" + openNow);
        if (openNow) {
            return true;
        }
        Rs2GrandExchange.walkToGrandExchange();
        return false;
    }

    private void equipFireStaffFromInventory() {
        boolean equippedCall = Rs2Inventory.equip(ItemID.STAFF_OF_FIRE);
        boolean wearing = sleepUntil(() -> Rs2Equipment.isWearing(ItemID.STAFF_OF_FIRE), 2500);
        logInfo("EQUIP", "Equip Staff of fire: equip()=" + equippedCall + ", wearingNow=" + wearing);
    }

    private boolean isNear(WorldPoint target, int maxDistance) {
        int dist = distanceTo(target);
        return dist >= 0 && dist <= maxDistance;
    }

    private int distanceTo(WorldPoint target) {
        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        if (playerLoc == null || target == null) {
            return -1;
        }
        return playerLoc.distanceTo(target);
    }

    private void transitionTo(State nextState, String detail) {
        State previous = currentState;
        if (nextState != State.HIGH_ALCH) {
            alchSlotAlignAttempted = false;
        }
        currentState = nextState;
        statusDetail = detail;
        logInfo("FSM", String.format("%s -> %s | reason='%s' | loc=%s",
                previous, nextState, detail, formatPoint(Rs2Player.getWorldLocation())));
    }

    private int sleepHumanized(int minMs, int maxMs) {
        int low = Math.max(600, Math.min(minMs, maxMs));
        int high = Math.max(low, Math.max(minMs, maxMs));
        if (low == high) {
            sleep(low);
            return low;
        }
        double mean = (low + high) / 2.0;
        double stdDev = Math.max(1.0, (high - low) / 4.0);
        double sample = mean + ThreadLocalRandom.current().nextGaussian() * stdDev;
        int clamped = (int) Math.max(low, Math.min(high, Math.round(sample)));
        sleep(clamped);
        return clamped;
    }

    private int fetchMarketPrice(int itemId, boolean buying) {
        try {
            WikiPrice wikiPrice = Rs2GrandExchange.getRealTimePrices(itemId);
            if (wikiPrice != null) {
                int candidate = buying ? wikiPrice.buyPrice : wikiPrice.sellPrice;
                if (candidate > 0) {
                    logDebug("PRICE", String.format("itemId=%d (%s) -> %d gp [source=WikiPrice]",
                            itemId, buying ? "buy" : "sell", candidate));
                    return candidate;
                }
            }
        } catch (Exception ex) {
            logWarn("PRICE", "Wiki price lookup failed for itemId=" + itemId + ": " + ex.getMessage());
        }

        try {
            int gePrice = buying ? Rs2GrandExchange.getOfferPrice(itemId) : Rs2GrandExchange.getSellPrice(itemId);
            if (gePrice > 0) {
                logDebug("PRICE", String.format("itemId=%d (%s) -> %d gp [source=GEApi]",
                        itemId, buying ? "buy" : "sell", gePrice));
                return gePrice;
            }
        } catch (Exception ex) {
            logWarn("PRICE", "GE API price lookup failed for itemId=" + itemId + ": " + ex.getMessage());
        }

        long itemManagerPrice = Microbot.getClientThread()
                .runOnClientThreadOptional(() -> Microbot.getItemManager().getItemPrice(itemId))
                .orElse(0L);
        int resolved = (int) Math.max(1L, Math.min(Integer.MAX_VALUE, itemManagerPrice));
        logDebug("PRICE", String.format("itemId=%d (%s) -> %d gp [source=ItemManagerFallback]",
                itemId, buying ? "buy" : "sell", resolved));
        return resolved;
    }

    private void refreshPricingPreviewIfNeeded() {
        if (pricingCalculated || config == null) {
            return;
        }
        JewelryType jewelry = config.jewelryType();
        int overpay = Math.max(0, config.geOverpayPercent());
        int goldBid = computeAdjustedPrice(fetchMarketPrice(ItemID.GOLD_BAR, true), overpay, false);
        int woolBid = computeAdjustedPrice(fetchMarketPrice(ItemID.BALL_OF_WOOL, true), overpay, false);
        int natureBid = config.alchFinished() ? computeAdjustedPrice(fetchMarketPrice(ItemID.NATURERUNE, true), overpay, false) : 0;
        int otherCost = goldBid + woolBid + natureBid;
        int highAlchValue = jewelry.getHighAlchValue();
        int computedMaxGemPrice = highAlchValue - config.profitTarget().getMinProfitGp() - otherCost;
        int currentGemPrice = fetchMarketPrice(jewelry.getCutGemId(), true);
        int marketGemBid = (int) Math.ceil(currentGemPrice * (1.0 + overpay / 100.0));
        int finalGemBid = config.enforceMinProfit()
                ? Math.max(1, Math.min(marketGemBid, computedMaxGemPrice))
                : Math.max(1, marketGemBid);
        int totalUnitCost = otherCost + finalGemBid;

        maxAllowedGemPrice = computedMaxGemPrice;
        projectedProfitPerUnit = highAlchValue - totalUnitCost;
        if (cachedUnitMaterialCost <= 0) {
            cachedUnitMaterialCost = totalUnitCost;
        }
        pricingCalculated = true;
    }

    private int getEffectiveUnitMaterialCost(JewelryType jewelry) {
        if (cachedUnitMaterialCost > 0) {
            return cachedUnitMaterialCost;
        }
        refreshPricingPreviewIfNeeded();
        return Math.max(1, cachedUnitMaterialCost);
    }

    private int getHighAlchValue(JewelryType jewelry) {
        return jewelry.getHighAlchValue();
    }

    static int computeAdjustedPrice(int basePrice, int percent, boolean sell) {
        int safeBase = Math.max(1, basePrice);
        int clampedPercent = Math.max(0, Math.min(95, percent));
        if (sell) {
            return Math.max(1, (int) Math.floor(safeBase * (100.0 - clampedPercent) / 100.0));
        }
        return Math.max(1, (int) Math.ceil(safeBase * (100.0 + clampedPercent) / 100.0));
    }

    public int getCraftingXpGained() {
        if (startCraftingXp < 0) {
            return 0;
        }
        int current = Microbot.getClientThread()
                .runOnClientThreadOptional(() -> Microbot.getClient().getSkillExperience(Skill.CRAFTING))
                .orElse(startCraftingXp);
        return Math.max(0, current - startCraftingXp);
    }

    public int getMagicXpGained() {
        if (startMagicXp < 0) {
            return 0;
        }
        int current = Microbot.getClientThread()
                .runOnClientThreadOptional(() -> Microbot.getClient().getSkillExperience(Skill.MAGIC))
                .orElse(startMagicXp);
        return Math.max(0, current - startMagicXp);
    }

    public long getRuntimeMs() {
        return startTimeMs > 0 ? Math.max(0L, System.currentTimeMillis() - startTimeMs) : 0L;
    }

    private static String formatPoint(WorldPoint wp) {
        return wp == null ? "null" : "(" + wp.getX() + "," + wp.getY() + "," + wp.getPlane() + ")";
    }

    // -------------------------------------------------------------------------
    // Detailed File + SLF4J Diagnostic Logger
    // -------------------------------------------------------------------------
    private void writeLogHeader() {
        String banner = System.lineSeparator()
                + "================================================================================"
                + System.lineSeparator()
                + "  Edgeville Jewelry & Alch v" + EdgevilleJewelryAlcherPlugin.version + " - Session started at " + LocalDateTime.now().format(LOG_TS_FORMAT)
                + System.lineSeparator()
                + "================================================================================"
                + System.lineSeparator();
        appendRawToFile(banner);
    }

    private void logInfo(String category, String message) {
        log.info("[{}] {}", category, message);
        writeLogLine("INFO", category, message, null);
    }

    private void logDebug(String category, String message) {
        log.debug("[{}] {}", category, message);
        writeLogLine("DEBUG", category, message, null);
    }

    private void logWarn(String category, String message) {
        log.warn("[{}] {}", category, message);
        writeLogLine("WARN", category, message, null);
    }

    private void logError(String category, String message, Throwable throwable) {
        log.error("[{}] {}", category, message, throwable);
        writeLogLine("ERROR", category, message, throwable);
    }

    private void logThrottled(String key, String level, String category, String message) {
        logThrottledMs(key, THROTTLE_INTERVAL_MS, level, category, message);
    }

    private void logThrottledMs(String key, long intervalMs, String level, String category, String message) {
        long now = System.currentTimeMillis();
        Long last = throttledLogTimestamps.get(key);
        if (last != null && now - last < intervalMs) {
            return;
        }
        throttledLogTimestamps.put(key, now);
        if ("WARN".equals(level)) {
            logWarn(category, message);
        } else if ("DEBUG".equals(level)) {
            logDebug(category, message);
        } else {
            logInfo(category, message);
        }
    }

    private void writeLogLine(String level, String category, String message, Throwable throwable) {
        StringBuilder sb = new StringBuilder(160);
        sb.append('[')
                .append(LocalDateTime.now().format(LOG_TS_FORMAT))
                .append("] [")
                .append(level)
                .append("] [")
                .append(currentState)
                .append("] [")
                .append(category)
                .append("] ")
                .append(message)
                .append(System.lineSeparator());
        if (throwable != null) {
            StringWriter sw = new StringWriter();
            throwable.printStackTrace(new PrintWriter(sw));
            sb.append(sw).append(System.lineSeparator());
        }
        appendRawToFile(sb.toString());
    }

    private void appendRawToFile(String content) {
        synchronized (logLock) {
            try {
                Path parent = LOG_FILE_PATH.getParent();
                if (parent != null && !Files.exists(parent)) {
                    Files.createDirectories(parent);
                }
                if (Files.exists(LOG_FILE_PATH) && Files.size(LOG_FILE_PATH) > MAX_LOG_FILE_BYTES) {
                    Path backup = LOG_FILE_PATH.resolveSibling("edgeville-jewelry-alcher.log.old");
                    Files.deleteIfExists(backup);
                    Files.move(LOG_FILE_PATH, backup);
                }
                Files.writeString(
                        LOG_FILE_PATH,
                        content,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.APPEND
                );
            } catch (IOException ioEx) {
                log.warn("Failed writing diagnostic log to {}: {}", LOG_FILE_PATH, ioEx.getMessage());
            }
        }
    }
}
