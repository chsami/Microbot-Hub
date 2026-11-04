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
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.settings.Rs2Settings;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;

import java.awt.event.KeyEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment.get;

public class GiantsFoundryScript extends Script {

    static final int CRUCIBLE = 44776;
    static final int MOULD_JIG = 44777;
    static final int LAVA_POOL = 44631;
    static final int WATERFALL = 44632;
    static final int CHATBOX_OPTIONS_WIDGET = 14352385;
    static final String ADD_AMOUNT_PROMPT = "How many would you like to add?";
    static final String FILL_METAL_PROMPT = "What metal would you like to add?";

    public static State state;
    static GiantsFoundryConfig config;
    static String firstBarName;
    static String secondBarName;
    static boolean useBars;
    static final int MAX_ITEM_MODE_FAILURES = 3;
    final Map<String, Integer> itemModeFailures = new HashMap<>();
    final Map<String, String> loggedItemModeFailures = new HashMap<>();


    public boolean run(GiantsFoundryConfig config) {
        this.config = config;
        itemModeFailures.clear();
        loggedItemModeFailures.clear();
        useBars = config.useBars();
        firstBarName = useBars ? config.FirstBar().getName() : config.firstItem();
        secondBarName = useBars ? config.SecondBar().getName() : config.secondItem();

        setState(State.CRAFTING_WEAPON, true);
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
                if ((weapon != null || shield != null) && !weapon.getName().equalsIgnoreCase("preform")) {
                    Microbot.showMessage(("Please start the script without any weapon or shield in your equipment slot."));
                    sleep(5000);
                    return;
                }
                if (!Rs2Equipment.isWearing("ice gloves") && !Rs2Equipment.isWearing("smiths gloves")) {
                    Microbot.showMessage(("Please start by wearing ice gloves or smiths gloves."));
                    sleep(5000);
                    return;
                }
                if (GiantsFoundryState.getProgressAmount() == 1000) {
                    handIn();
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
            addBarsWithWidget(firstBarName, config.FirstBar());
            addBarsWithWidget(secondBarName, config.SecondBar());
        } else {
            addBarsWithInventoryUse(firstBarName);
            if (!isRunning()) return;
            addBarsWithInventoryUse(secondBarName);
        }

        if (canPour()) {
            pourCrucible();
        }
    }

    private boolean preconditionsMet() {
        if (!hasSelectedMould()) return false;
        if (Microbot.getVarbitValue(MouldHelper.SWORD_TYPE_1_VARBIT) == 0) return false;
        return Microbot.getVarbitValue(GiantsFoundryState.VARBIT_GAME_STAGE) == 1;
    }

    private boolean ensureBarsInInventory() {
        if ((Rs2Inventory.hasItemAmount(firstBarName, config.firstBarAmount())
                && Rs2Inventory.hasItemAmount(secondBarName, config.secondBarAmount()))
                || canPour()) {
            return true;
        }

        Rs2Bank.openBank();
        if (Rs2Bank.count(firstBarName) < config.firstBarAmount()
                || Rs2Bank.count(secondBarName) < config.secondBarAmount()) {
            Microbot.log("Insufficient bars / items in bank to continue");
            this.shutdown();
            return false;
        }
        Rs2Bank.withdrawDeficit(firstBarName, config.firstBarAmount());
        Rs2Bank.withdrawDeficit(secondBarName, config.secondBarAmount());
        Rs2Bank.closeBank();
        return true;
    }

    private void addBarsWithWidget(String barName, SmithableBars key) {
        if (!Rs2Inventory.hasItem(barName) || canPour()) return;
        Microbot.getRs2TileObjectCache().query().interact(CRUCIBLE, "Fill");
        sleepUntil(() -> Rs2Widget.findWidget(FILL_METAL_PROMPT, null) != null, 5000);
        Rs2Keyboard.keyPress(getKeyFromBar(key));
        sleepUntil(() -> !Rs2Inventory.hasItem(barName), 5000);
    }

    void addBarsWithInventoryUse(String itemName) {
        if (!Rs2Inventory.hasItem(itemName) || canPour()) return;
        if (!Rs2Inventory.use(itemName) || !sleepUntil(Rs2Inventory::isItemSelected, 2000)
                || !Microbot.getRs2TileObjectCache().query().withId(CRUCIBLE).interact()) {
            Rs2Inventory.deselect();
            reportItemModeFailure(itemName, couldNotUseItemMessage(itemName));
            return;
        }
        sleepUntil(() -> Rs2Widget.findWidget(ADD_AMOUNT_PROMPT, null) != null, 5000);
        sleep(600, 1200);

        if (Rs2Widget.findWidget(FILL_METAL_PROMPT, null) != null) {
            closeFillMetalMenu();
            reportItemModeFailure(itemName, metalMenuOpenedMessage(itemName));
            return;
        }
        if (Microbot.getClient().getWidget(CHATBOX_OPTIONS_WIDGET) == null) {
            if (!Rs2Inventory.hasItem(itemName)) {
                clearItemModeFailures(itemName);
                return;
            }
            reportItemModeFailure(itemName, couldNotUseItemMessage(itemName));
            return;
        }
        clearItemModeFailures(itemName);
        Rs2Keyboard.keyPress('4');
        sleepUntil(() -> !Rs2Inventory.hasItem(itemName), 5000);
    }

    private void closeFillMetalMenu() {
        if (Rs2Settings.isEscCloseInterfaceSettingEnabled()) {
            Rs2Keyboard.keyPress(KeyEvent.VK_ESCAPE);
            if (sleepUntil(() -> Rs2Widget.findWidget(FILL_METAL_PROMPT, null) == null, 2000)) return;
        }
        Rs2Walker.walkFastCanvas(Rs2Player.getWorldLocation());
        sleepUntil(() -> Rs2Widget.findWidget(FILL_METAL_PROMPT, null) == null, 2000);
    }

    static String couldNotUseItemMessage(String itemName) {
        return "Giants Foundry: could not add " + itemName + " to the crucible. "
                + "Make sure it is an item the crucible accepts (bars or metal armour/weapons) and that nothing is covering the crucible, or turn on Use Bars.";
    }

    static String metalMenuOpenedMessage(String itemName) {
        return "Giants Foundry: the crucible opened the bar menu instead of taking " + itemName + ", so nothing was added. "
                + "Make sure " + itemName + " is an item the crucible accepts, or turn on Use Bars.";
    }

    static String stoppedMessage(String message) {
        return message + " The script has stopped after " + MAX_ITEM_MODE_FAILURES + " failed attempts. Fix this and press start again.";
    }

    private void clearItemModeFailures(String itemName) {
        itemModeFailures.remove(itemName);
        loggedItemModeFailures.remove(itemName);
    }

    private void reportItemModeFailure(String itemName, String message) {
        int failures = itemModeFailures.merge(itemName, 1, Integer::sum);
        if (!message.equals(loggedItemModeFailures.put(itemName, message))) {
            Microbot.log(message);
        }
        if (failures >= MAX_ITEM_MODE_FAILURES) {
            Microbot.showMessage(stoppedMessage(message));
            shutdown();
        }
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
        if (Rs2Inventory.isEmpty() && GiantsFoundryState.getCurrentStage() == null) {
            Microbot.getRs2TileObjectCache().query().interact(MOULD_JIG, "Pick-up");
            sleepUntil(() -> !canPickupMould(), 5000);
        }
    }

    boolean doAction = false;

    public void setState(State state) {
        if (GiantsFoundryScript.state == state) return;
        setState(state, true);
    }

    public void setState(State state, boolean doAction) {
        GiantsFoundryScript.state = state;
        this.doAction = doAction;
    }

    public void handleGameLoop() {

        int remainingDuration = GiantsFoundryState.heatingCoolingState.getRemainingDuration();
        int change = GiantsFoundryState.getHeatChangeNeeded();
        if (remainingDuration == 0 && change == 0 && state != State.CRAFTING_WEAPON) {
            setState(State.CRAFTING_WEAPON);
        }

        if(!Rs2Player.isAnimating(3000)) {
            Microbot.log("Not animating, doAction -> true");
            doAction = true;
        }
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
                Microbot.getRs2TileObjectCache().query().interact(LAVA_POOL, "Heat-preform");
                GiantsFoundryState.heatingCoolingState.stop();
                GiantsFoundryState.heatingCoolingState.setup(false, true, "heats");
                GiantsFoundryState.heatingCoolingState.start(GiantsFoundryState.getHeatAmount());
                sleepUntil(() -> GiantsFoundryState.heatingCoolingState.getRemainingDuration() <= 1);
                break;
            case COOLING_DOWN:
                boolean isAtWaterFallTile = Rs2Player.getWorldLocation().equals(new WorldPoint(3360, 11489, 0));
                if (!doAction && isAtWaterFallTile) return;
                Microbot.getRs2TileObjectCache().query().interact(WATERFALL, "Cool-preform");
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