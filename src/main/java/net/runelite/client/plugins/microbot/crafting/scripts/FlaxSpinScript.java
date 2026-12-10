package net.runelite.client.plugins.microbot.crafting.scripts;

import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.crafting.CraftingConfig;
import net.runelite.client.plugins.microbot.crafting.enums.FlaxSpinLocations;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

enum State {
    SPINNING,
    BANKING,
    WALKING
}

public class FlaxSpinScript extends Script implements ICraftingScript {
    public static double version = 1.0;
    static final String BOW_STRING_OPTION = "Bow string";

    State state;
    boolean init = true;
    private boolean missingLocationLogged = false;

    @Override
    public String getName() {
        return "Flax Spinner";
    }

    @Override
    public String getVersion() {
        return String.valueOf(version);
    }

    @Override
    public String getState() {
        if (state == null) {
            return "null";
        }
        return state.toString();
    }

    @Override
    public Map<String, String> getCustomProperties() {
        return Collections.emptyMap();
    }


    public boolean run(CraftingConfig config) {
        Microbot.enableAutoRunOn = false;
        initialPlayerLocation = null;
        missingLocationLogged = false;
        mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                if (!super.run()) return;
                if (!Microbot.isLoggedIn()) return;
                long startTime = System.currentTimeMillis();

                if (getSpinLocation(config) == null) {
                    if (!missingLocationLogged) {
                        Microbot.log("Flax Spinner: select a flax spin location in the Crafting config");
                        missingLocationLogged = true;
                    }
                    return;
                }
                missingLocationLogged = false;

                if (init) {
                    getState(config);
                }

                if (initialPlayerLocation == null) {
                    initialPlayerLocation = Rs2Player.getWorldLocation();
                }

                switch (state) {
                    case SPINNING:
                        if (!Rs2Inventory.hasItem(ItemID.FLAX)) {
                            state = State.BANKING;
                            return;
                        }
                        Rs2Inventory.useItemOnObject(ItemID.FLAX, config.flaxSpinLocation().getObjectID());
                        sleepUntil(() -> !Rs2Player.isMoving());
                        if (!sleepUntil(Rs2Widget::isProductionWidgetOpen, 5000)) return;
                        if (!sleepUntil(() -> findBowStringOption() != null, 1800)) {
                            Microbot.showMessage("Flax Spinner stopped: could not find the Bow string option on the spinning wheel. Spin one Bow string by hand to check it works (you need 10 Crafting), then start the script again.");
                            shutdown();
                            return;
                        }
                        if (!Rs2Widget.clickWidget(findBowStringOption())) return;
                        if (!sleepUntil(() -> !Rs2Widget.isProductionWidgetOpen(), 3000)) return;
                        sleepUntilTrue(() -> !Rs2Inventory.hasItem(ItemID.FLAX), 600, 150000);
                        state = State.BANKING;
                        break;
                    case BANKING:
                        boolean isBankOpen = Rs2Bank.walkToBankAndUseBank();
                        if (!isBankOpen || !Rs2Bank.isOpen()) return;

                        Rs2Bank.depositAllExcept(ItemID.FLAX);
                        if (!sleepUntil(() -> Rs2Inventory.onlyContains(ItemID.FLAX), 3000)) return;
                        if (!Rs2Inventory.hasItem(ItemID.FLAX)) {
                            if (!Rs2Bank.hasItem(ItemID.FLAX)) {
                                Microbot.showMessage("Flax Spinner stopped: no Flax left in your bank. Restock Flax, then start the script again.");
                                shutdown();
                                return;
                            }
                            Rs2Bank.withdrawAll(ItemID.FLAX);
                            if (!sleepUntil(() -> Rs2Inventory.hasItem(ItemID.FLAX), 3000)) return;
                        }
                        Rs2Bank.closeBank();
                        state = State.WALKING;
                        break;
                    case WALKING:
                        Rs2Walker.walkTo(config.flaxSpinLocation().getWorldPoint(), 4);
                        sleepUntilTrue(() -> isNearSpinningWheel(config, 4) && !Rs2Player.isMoving(), 600, 300000);
                        if (!isNearSpinningWheel(config, 4)) return;
                        net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel spinningWheel = Microbot.getRs2TileObjectCache().query()
                                .withId(config.flaxSpinLocation().getObjectID()).nearest();
                        if (spinningWheel == null) {
                            Rs2Walker.walkFastCanvas(config.flaxSpinLocation().getWorldPoint());
                            return;
                        }
                        state = State.SPINNING;
                        break;
                }

                long endTime = System.currentTimeMillis();
                long totalTime = endTime - startTime;
                System.out.println("Total time for loop " + totalTime);

            } catch (Exception ex) {
                System.out.println(ex.getMessage());
            }
        }, 0, 1000, TimeUnit.MILLISECONDS);
        return true;
    }

    @Override
    public void shutdown() {
        super.shutdown();
    }

    private void getState(CraftingConfig config) {
        if (!Rs2Inventory.hasItem(ItemID.FLAX)) {
            state = State.BANKING;
            init = false;
            return;
        }
        if (!isNearSpinningWheel(config, 4)) {
            state = State.WALKING;
            init = false;
            return;
        }

        state = State.SPINNING;
        init = false;
    }

    private boolean isNearSpinningWheel(CraftingConfig config, int distance) {
        return isNearSpinningWheel(Rs2Player.getWorldLocation(), getSpinLocation(config), distance);
    }

    static boolean isNearSpinningWheel(WorldPoint playerLocation, WorldPoint spinLocation, int distance) {
        return playerLocation != null && spinLocation != null && playerLocation.distanceTo(spinLocation) <= distance;
    }

    static Widget findBowStringOption() {
        Widget makeInterface = Rs2Widget.getWidget(InterfaceID.SKILLMULTI, 0);
        if (makeInterface == null) return null;
        return Rs2Widget.findWidget(BOW_STRING_OPTION, List.of(makeInterface), true);
    }

    static WorldPoint getSpinLocation(CraftingConfig config) {
        FlaxSpinLocations location = config.flaxSpinLocation();
        return location == null ? null : location.getWorldPoint();
    }
}
