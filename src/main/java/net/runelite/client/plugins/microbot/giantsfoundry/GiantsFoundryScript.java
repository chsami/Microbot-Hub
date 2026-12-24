package net.runelite.client.plugins.microbot.giantsfoundry;

import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.ObjectComposition;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.giantsfoundry.enums.CommissionType;
import net.runelite.client.plugins.microbot.giantsfoundry.enums.SmithableBars;
import net.runelite.client.plugins.microbot.giantsfoundry.enums.Stage;
import net.runelite.client.plugins.microbot.giantsfoundry.enums.State;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;

import java.awt.event.KeyEvent;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment.get;

public class GiantsFoundryScript extends Script {

    static final int CRUCIBLE = 44776;
    static final int MOULD_JIG = 44777;
    static final int LAVA_POOL = 44631;
    static final int WATERFALL = 44632;

    public static State state;
    static GiantsFoundryConfig config;
    static String firstBarName;
    static String secondBarName;
    static boolean useBars;


    public boolean run(GiantsFoundryConfig config) {
        this.config = config;
        useBars = config.useBars();
        firstBarName = useBars ? config.FirstBar().getName() : config.firstItem();
        secondBarName = useBars ? config.SecondBar().getName() : config.secondItem();

        setState(State.CRAFTING_WEAPON, true);
        clearRuined();
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!super.run()) return;
                if (!Microbot.isLoggedIn()) {
                    setState(state, true);
                    sleep(2000);
                    return;
                }
                final Rs2ItemModel weapon = get(EquipmentInventorySlot.WEAPON);
                final Rs2ItemModel shield = get(EquipmentInventorySlot.SHIELD);
                if (hasBlockingEquipment(weapon, shield)) {
                    Microbot.showMessage(("Please start the script without any weapon or shield in your equipment slot."));
                    sleep(5000);
                    return;
                }
                if (!Rs2Equipment.isWearing("ice gloves") && !Rs2Equipment.isWearing("smiths gloves")) {
                    Microbot.showMessage(("Please start by wearing ice gloves or smiths gloves."));
                    sleep(5000);
                    return;
                }
                if (weapon == null) clearRuined();
                int progress = GiantsFoundryState.getProgressAmount();
                if (GiantsFoundryState.shouldHandIn(progress, weapon != null, ruined)) {
                    if (progress < 1000 && !ruinedHandInAllowed(System.currentTimeMillis())) return;
                    handIn();
                    if (progress < 1000) Microbot.status = "Handing in ruined sword";
                    sleep(600, 1200);
                    Rs2Keyboard.keyPress(KeyEvent.VK_SPACE);
                } else {
                    if (weapon != null) {
                        handleGameLoop();

                    } else {
                        getCommission();
                        selectMould();
                        fillCrucible();
                        pickupMould();
                    }
                }
            } catch (Exception ex) {
                System.out.println(ex.getMessage());
            }
        }, 0, 100, TimeUnit.MILLISECONDS);
        return true;
    }

    @Override
    public void shutdown() {
        GiantsFoundryState.reset();
        super.shutdown();
    }

    static boolean hasBlockingEquipment(Rs2ItemModel weapon, Rs2ItemModel shield) {
        if (weapon == null) return shield != null;
        return !weapon.getName().equalsIgnoreCase("preform");
    }

    public boolean hasCommission() {
        CommissionType type1 = CommissionType.forVarbit(Microbot.getVarbitValue(MouldHelper.SWORD_TYPE_1_VARBIT));
        CommissionType type2 = CommissionType.forVarbit(Microbot.getVarbitValue(MouldHelper.SWORD_TYPE_2_VARBIT));
        return type1 != CommissionType.NONE && type2 != CommissionType.NONE;
    }

    public void getCommission() {
        if (!hasCommission()) {
            GiantsFoundryState.reset();
            var kovac = Microbot.getRs2NpcCache().query().withName("kovac").nearestOnClientThread();
            if (kovac != null && kovac.click("Commission"))
                sleepUntil(this::hasCommission, 5000);
        }
    }

    private boolean hasSelectedMould() {
        return (Microbot.getVarbitValue(GiantsFoundryState.VARBIT_BLADE_SELECTED) > 0
                && Microbot.getVarbitValue(GiantsFoundryState.VARBIT_TIP_SELECTED) > 0
                && Microbot.getVarbitValue(GiantsFoundryState.VARBIT_FORTE_SELECTED) > 0);
    }

    public void selectMould() {
        if (hasSelectedMould())
            return;

        Microbot.getRs2TileObjectCache().query().withId(MOULD_JIG).interact();

        sleepUntil(() -> Rs2Widget.findWidget("Forte", null) != null, 5000);

        Widget forte = Rs2Widget.findWidget("Forte", null);
        if (forte != null) {
            Microbot.getMouse().click(forte.getBounds());
            sleep(600, 1200);
            MouldHelper.selectBest();
            sleep(600, 1200);
        }

        Widget blades = Rs2Widget.findWidget("Blades", null);
        if (blades != null) {
            Microbot.getMouse().click(blades.getBounds());
            sleep(600, 1200);
            MouldHelper.selectBest();
            sleep(600, 1200);
        }
        Widget tips = Rs2Widget.findWidget("Tips", null);
        if (tips != null) {
            Microbot.getMouse().click(tips.getBounds());
            sleep(600, 1200);
            MouldHelper.selectBest();
            sleep(600, 1200);
            Microbot.getMouse().click(forte.getBounds());
        }
        Widget setMould = Rs2Widget.getWidget(47054854);
        if (setMould != null) {
            Microbot.getMouse().click(setMould.getBounds());
        }
    }

    public boolean canPour() {
        ObjectComposition objectComposition = Rs2TileObjectModel.compositionOf(CRUCIBLE);
        if (objectComposition == null) return false;
        return objectComposition.getName().toLowerCase().contains("(full)");
    }

    public void fillCrucible() {
        if (!preconditionsMet()) return;

        if (!ensureBarsInInventory()) return;

        if (useBars) {
            if (!addBarsWithWidget(firstBarName, config.FirstBar())) return;
            if (!addBarsWithWidget(secondBarName, config.SecondBar())) return;
        } else {
            if (!addBarsWithInventoryUse(firstBarName)) return;
            if (!addBarsWithInventoryUse(secondBarName)) return;
        }

        if (canPour()) {
            pourCrucible();
        }
    }

    private int firstBarsNeeded() {
        if (!useBars) return config.firstBarAmount();
        return GiantsFoundryState.barsStillNeeded(config.firstBarAmount(),
                GiantsFoundryState.getCrucibleCount(config.FirstBar()));
    }

    private int secondBarsNeeded() {
        if (!useBars) return config.secondBarAmount();
        return GiantsFoundryState.secondBarsNeeded(config.FirstBar() == config.SecondBar(),
                config.firstBarAmount(), config.secondBarAmount(),
                GiantsFoundryState.getCrucibleCount(config.SecondBar()));
    }

    private boolean hasBars(String barName, int amount) {
        return amount <= 0 || Rs2Inventory.hasItemAmount(barName, amount);
    }

    private boolean preconditionsMet() {
        if (!hasSelectedMould()) return false;
        if (Microbot.getVarbitValue(MouldHelper.SWORD_TYPE_1_VARBIT) == 0) return false;
        return Microbot.getVarbitValue(GiantsFoundryState.VARBIT_GAME_STAGE) == 1;
    }

    private boolean ensureBarsInInventory() {
        if (canPour()) return true;
        if (!useBars && !isCrucibleEmpty()
                && (Rs2Inventory.hasItem(firstBarName) || Rs2Inventory.hasItem(secondBarName))) {
            return true;
        }

        int firstNeeded = firstBarsNeeded();
        int secondNeeded = secondBarsNeeded();
        if (useBars && firstNeeded == 0 && secondNeeded == 0) {
            if (sleepUntil(this::canPour, 3000)) return true;
            if (firstBarsNeeded() > 0 || secondBarsNeeded() > 0) return false;
            Microbot.showMessage("Giants Foundry: the crucible already holds the configured bars but is not full. "
                    + "The two bar amounts must add up to 28.");
            this.shutdown();
            return false;
        }
        if (hasBars(firstBarName, firstNeeded) && hasBars(secondBarName, secondNeeded)) {
            return true;
        }

        if (!Rs2Bank.openBank()) return false;
        if (Rs2Bank.count(firstBarName) < firstNeeded - Rs2Inventory.count(firstBarName)
                || Rs2Bank.count(secondBarName) < secondNeeded - Rs2Inventory.count(secondBarName)) {
            Microbot.log("Insufficient bars / items in bank to continue");
            this.shutdown();
            return false;
        }
        Rs2Bank.withdrawDeficit(firstBarName, firstNeeded);
        Rs2Bank.withdrawDeficit(secondBarName, secondNeeded);
        Rs2Bank.closeBank();
        return true;
    }

    private boolean addBarsWithWidget(String barName, SmithableBars key) {
        if (!Rs2Inventory.hasItem(barName) || canPour()) return true;
        int before = GiantsFoundryState.getCrucibleCount(key);
        Microbot.getRs2TileObjectCache().query().interact(CRUCIBLE, "Fill");
        if (!sleepUntil(() -> Rs2Widget.findWidget("What metal would you like to add?", null) != null, 5000)) {
            return false;
        }
        Rs2Keyboard.keyPress(getKeyFromBar(key));
        return sleepUntil(() -> GiantsFoundryState.getCrucibleCount(key) > before, 5000);
    }

    boolean addBarsWithInventoryUse(String barName) {
        if (!Rs2Inventory.hasItem(barName) || canPour()) return true;
        int before = Rs2Inventory.count(barName);
        if (!Rs2Dialogue.hasSelectAnOption()) {
            if (!Rs2Inventory.use(barName) || !sleepUntil(Rs2Inventory::isItemSelected, 1_000)) return false;
            Microbot.getRs2TileObjectCache().query().withId(CRUCIBLE).interact();
            if (!sleepUntil(() -> Rs2Dialogue.hasSelectAnOption() || Rs2Inventory.count(barName) < before, 5000)) {
                return false;
            }
        }
        if (Rs2Dialogue.hasSelectAnOption() && !selectAddAllOption()) return false;
        return sleepUntil(() -> Rs2Inventory.count(barName) < before, 5000);
    }

    private boolean selectAddAllOption() {
        List<String> options = Rs2Dialogue.getDialogueOptions().stream()
                .map(Widget::getText)
                .collect(Collectors.toList());
        if (options.isEmpty()) return false;
        return Rs2Dialogue.keyPressForDialogueOption(GiantsFoundryState.addAllOptionIndex(options));
    }

    private boolean isCrucibleEmpty() {
        ObjectComposition objectComposition = Rs2TileObjectModel.compositionOf(CRUCIBLE);
        if (objectComposition == null) return true;
        return objectComposition.getName().toLowerCase().contains("(empty)");
    }

    private void pourCrucible() {
        Microbot.getRs2TileObjectCache().query().interact(CRUCIBLE, "Pour");
        sleep(5000);
        sleepUntil(() -> !canPour(), 10000);
    }

    public static char getKeyFromBar(SmithableBars bar) {
        SmithableBars[] bars = SmithableBars.values();
        for (int i = 0; i < bars.length; i++) {
            if (bars[i] == bar) {
                return (char)('0'+i+1);
            }
        }
        return 'x'; // Not found
    }

    public boolean canPickupMould() {
        if (canPour()) return false;
        ObjectComposition objectComposition = Rs2TileObjectModel.compositionOf(MOULD_JIG);
        if (objectComposition == null) return false;
        return objectComposition.getName().toLowerCase().contains("poured metal");
    }

    public void pickupMould() {
        if (!canPickupMould()) return;
        if (GiantsFoundryState.getCurrentStage() != null) return;
        if (!Rs2Inventory.isEmpty()) {
            depositLeftovers();
            return;
        }
        Microbot.getRs2TileObjectCache().query().interact(MOULD_JIG, "Pick-up");
        sleepUntil(() -> !canPickupMould(), 5000);
    }

    private void depositLeftovers() {
        Microbot.status = "Banking leftover items before picking up the preform";
        if (!Rs2Bank.openBank()) return;
        Rs2Bank.depositAll();
        Rs2Bank.closeBank();
    }

    static final long RUINED_HAND_IN_TIMEOUT_MS = 30_000;

    boolean doAction = false;
    int lastQuality = -1;
    int qualityDropLoggedAt = -1;
    volatile boolean ruined;
    long ruinedHandInSince;

    void markRuined() {
        ruined = true;
    }

    private void clearRuined() {
        ruined = false;
        ruinedHandInSince = 0;
        lastQuality = -1;
        qualityDropLoggedAt = -1;
    }

    static boolean ruinedHandInTimedOut(long since, long now) {
        return since != 0 && now - since > RUINED_HAND_IN_TIMEOUT_MS;
    }

    private boolean ruinedHandInAllowed(long now) {
        if (ruinedHandInTimedOut(ruinedHandInSince, now)) {
            Microbot.showMessage("Giants Foundry: Kovac would not accept the ruined sword. "
                    + "Hand it in or drop it manually, then start the script again.");
            this.shutdown();
            return false;
        }
        if (ruinedHandInSince == 0) {
            ruinedHandInSince = now;
            Microbot.log("Giants Foundry: the sword's quality dropped to 0, so it can't be finished. "
                    + "Handing it in to Kovac and starting a new commission.");
        }
        return true;
    }

    boolean onQualityChanged(int quality, boolean atStageTile) {
        boolean dropped = lastQuality > 0 && quality < lastQuality;
        lastQuality = quality;
        if (!dropped) return false;
        GiantsFoundryState.heatingCoolingState.stop();
        if (atStageTile) return false;
        doAction = true;
        return true;
    }

    public void setState(State state) {
        if (GiantsFoundryScript.state == state) return;
        setState(state, true);
    }

    public void setState(State state, boolean doAction) {
        GiantsFoundryScript.state = state;
        this.doAction = doAction;
    }

    public void handleGameLoop() {
        Stage currentStage = GiantsFoundryState.getCurrentStage();
        boolean atStageTile = currentStage != null
                && currentStage.getLocation().equals(Rs2Player.getWorldLocation());
        if (onQualityChanged(GiantsFoundryState.getQualityAmount(), atStageTile) && currentStage != null) {
            int progress = GiantsFoundryState.getProgressAmount();
            if (progress != qualityDropLoggedAt) {
                qualityDropLoggedAt = progress;
                Microbot.log("Giants Foundry: sword quality dropped, so the script stopped working this tool "
                        + "and is moving on to the " + currentStage.name().toLowerCase().replace('_', ' ') + ".");
            }
        }

        int remainingDuration = GiantsFoundryState.heatingCoolingState.getRemainingDuration();
        int change = GiantsFoundryState.getHeatChangeNeeded();
        if (remainingDuration == 0 && change == 0 && state != State.CRAFTING_WEAPON) {
            setState(State.CRAFTING_WEAPON);
        }

        if(!Rs2Player.isAnimating(3000)) {
            Microbot.log("Not animating, doAction -> true");
            doAction = true;
        }
        trace("gate", state + " " + currentStage + " change=" + Integer.signum(change)
                + " armed=" + (remainingDuration != 0) + " doAction=" + doAction);
        if (!doAction && remainingDuration != 0) return;

        if (change < 0) {
            setState(State.COOLING_DOWN);
        } else if (change > 0) {
            setState(State.HEATING);
        }
        Stage stage = GiantsFoundryState.getCurrentStage();
        if (stage == null) return;

        switch (state) {
            case HEATING:
                boolean isAtLavaTile = Rs2Player.getWorldLocation().equals(new WorldPoint(3371, 11497, 0))
                        || Rs2Player.getWorldLocation().equals(new WorldPoint(3371, 11498, 0));
                if (!doAction && isAtLavaTile) return;
                if (!Microbot.getRs2TileObjectCache().query().interact(LAVA_POOL, "Heat-preform")) {
                    trace("missed", "Heat-preform heat=" + GiantsFoundryState.getHeatAmount());
                    return;
                }
                GiantsFoundryState.heatingCoolingState.stop();
                GiantsFoundryState.heatingCoolingState.setup(false, true, "heats");
                GiantsFoundryState.heatingCoolingState.start(GiantsFoundryState.getHeatAmount());
                sleepUntil(() -> GiantsFoundryState.heatingCoolingState.getRemainingDuration() <= 1);
                break;
            case COOLING_DOWN:
                boolean isAtWaterFallTile = Rs2Player.getWorldLocation().equals(new WorldPoint(3360, 11489, 0));
                if (!doAction && isAtWaterFallTile) return;
                if (!Microbot.getRs2TileObjectCache().query().interact(WATERFALL, "Cool-preform")) {
                    trace("missed", "Cool-preform heat=" + GiantsFoundryState.getHeatAmount());
                    return;
                }
                GiantsFoundryState.heatingCoolingState.stop();
                GiantsFoundryState.heatingCoolingState.setup(false, false, "cools");
                GiantsFoundryState.heatingCoolingState.start(GiantsFoundryState.getHeatAmount());
                sleepUntil(() -> GiantsFoundryState.heatingCoolingState.getRemainingDuration() <= 1);
                break;
            case CRAFTING_WEAPON:
                boolean isAtStageTile = stage != null
                        && Rs2Player.getWorldLocation().equals(stage.getLocation());
                if (!doAction && !BonusWidget.isActive() && isAtStageTile) return;
                craftWeapon();
                break;
        }

        doAction = false;
    }



    public void craftWeapon() {
        Stage stage = GiantsFoundryState.getCurrentStage();
        if (stage == null) return;
        Rs2TileObjectModel obj = GiantsFoundryState.getStageObject(stage);
        if (obj == null) return;
        obj.click();
        sleepUntil(() -> Rs2Player.isAnimating() && !BonusWidget.isActive(), 5000);
    }

    private void handIn() {
        Microbot.getClientThread().invoke(() -> Microbot.getRs2NpcCache().query().withName("kovac").interact("Hand-in"));
    }

}