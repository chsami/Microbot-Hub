package net.runelite.client.plugins.microbot.sailing.features.salvaging;

import net.runelite.api.Client;
import net.runelite.api.ItemComposition;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.api.player.models.Rs2PlayerModel;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectCache;
import net.runelite.client.plugins.microbot.api.tileobject.Rs2TileObjectQueryable;
import net.runelite.client.plugins.microbot.api.tileobject.models.Rs2TileObjectModel;
import net.runelite.client.plugins.microbot.sailing.SailingConfig;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class SalvagingCargoHoldLoopTest {

    private static final int SALVAGE_ITEM_ID = 32847;
    private static final int INVENTORY_SIZE = 28;
    private static final int HOLD_CAPACITY = 30;
    private static final WorldPoint PLAYER_LOCATION = new WorldPoint(3060, 2990, 1);

    private final List<String> actions = new ArrayList<>();
    private final Widget depositButton = mock(Widget.class);
    private final Widget salvageSlot = mock(Widget.class);
    private int salvageInHold;
    private int salvageInInventory;
    private int otherItemsInInventory;
    private boolean stackedView;
    private boolean panelOpen;
    private boolean stationOnBoat = true;
    private Client client;
    private ClientThread clientThread;
    private Rs2TileObjectCache tileObjectCache;
    private Rs2PlayerModel player;
    private SailingConfig config;

    @BeforeEach
    void setUp() {
        WorldView boat = mock(WorldView.class);
        Player localPlayer = mock(Player.class);
        when(localPlayer.getWorldView()).thenReturn(boat);
        client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(localPlayer);

        when(salvageSlot.getItemId()).thenReturn(SALVAGE_ITEM_ID);
        ItemComposition definition = mock(ItemComposition.class);
        when(definition.getName()).thenReturn("Small salvage");
        when(client.getItemDefinition(SALVAGE_ITEM_ID)).thenReturn(definition);

        Widget universe = mock(Widget.class);
        when(universe.isHidden()).thenAnswer(i -> !panelOpen);
        Widget items = mock(Widget.class);
        when(items.getChildren()).thenAnswer(i -> salvageSlots());
        Widget occupiedText = mock(Widget.class);
        when(occupiedText.getText()).thenAnswer(i -> String.valueOf(salvageInHold));
        when(client.getWidget(InterfaceID.SailingBoatCargohold.UNIVERSE)).thenReturn(universe);
        when(client.getWidget(InterfaceID.SailingBoatCargohold.ITEMS)).thenReturn(items);
        when(client.getWidget(InterfaceID.SailingBoatCargohold.DEPOSITALL_INVENTORY)).thenReturn(depositButton);
        when(client.getWidget(
                CargoHoldInterfaceWidgets.CARGO_HOLD_OCCUPIED_TEXT_GROUP,
                CargoHoldInterfaceWidgets.CARGO_HOLD_OCCUPIED_TEXT_CHILD)).thenReturn(occupiedText);

        clientThread = mock(ClientThread.class);
        when(clientThread.invoke(any(Supplier.class))).thenAnswer(i -> ((Supplier<?>) i.getArgument(0)).get());
        when(clientThread.runOnClientThreadOptional(any(Callable.class)))
                .thenAnswer(i -> Optional.ofNullable(((Callable<?>) i.getArgument(0)).call()));

        Rs2TileObjectModel hold = boatObject(boat, CargoHoldObjectIds.ALL_IDS.iterator().next(), 1);
        when(hold.click("Open")).thenAnswer(i -> panelOpen = true);
        Rs2TileObjectModel station = boatObject(boat, SalvagingStationObjectIds.ALL_IDS.iterator().next(), 2);
        when(station.click()).thenAnswer(i -> {
            assertFalse(panelOpen);
            actions.add("station");
            salvageInInventory = 0;
            return true;
        });
        tileObjectCache = mock(Rs2TileObjectCache.class);
        when(tileObjectCache.query()).thenAnswer(i -> queryOver(
                stationOnBoat ? List.of(hold, station) : List.of(hold)));

        player = mock(Rs2PlayerModel.class);
        when(player.getAnimation()).thenReturn(-1);
        when(player.getWorldLocation()).thenReturn(PLAYER_LOCATION);
        config = mock(SailingConfig.class);
        when(config.useCargoHold()).thenReturn(true);
    }

    @Test
    void stackedViewSortsEveryWithdrawAtStation() throws Exception {
        stackedView = true;
        salvageInHold = 30;

        runTicks(script(30, 1), 8);

        assertEquals(List.of("withdraw", "station", "withdraw", "station"), actions);
        assertEquals(0, salvageInHold);
        assertEquals(0, salvageInInventory);
    }

    @Test
    void singleWithdrawThatEmptiesHoldIsSortedAtStation() throws Exception {
        salvageInHold = 26;
        otherItemsInInventory = 1;

        runTicks(script(26, 26), 6);

        assertEquals(List.of("withdraw", "station"), actions);
        assertEquals(0, salvageInHold);
        assertEquals(0, salvageInInventory);
    }

    @Test
    void holdIsNotEmptiedWithoutSalvagingStation() throws Exception {
        stationOnBoat = false;
        salvageInHold = 30;

        runTicks(script(30, 30), 6);

        assertEquals(List.of(), actions);
        assertEquals(30, salvageInHold);
    }

    private void runTicks(SalvagingScript script, int ticks) throws Exception {
        Method handleCargoHoldMode = SalvagingScript.class.getDeclaredMethod(
                "handleCargoHoldMode", SailingConfig.class, Rs2PlayerModel.class);
        handleCargoHoldMode.setAccessible(true);
        Method handleFullInventory = SalvagingScript.class.getDeclaredMethod(
                "handleFullInventory", SailingConfig.class, Rs2PlayerModel.class);
        handleFullInventory.setAccessible(true);
        String previousStatus = Microbot.status;
        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class);
             MockedStatic<Rs2Inventory> inventory = mockStatic(Rs2Inventory.class);
             MockedStatic<Rs2Widget> widgets = mockStatic(Rs2Widget.class);
             MockedStatic<Rs2Keyboard> keyboard = mockStatic(Rs2Keyboard.class);
             MockedStatic<Rs2Player> players = mockStatic(Rs2Player.class);
             MockedStatic<Rs2Antiban> antiban = mockStatic(Rs2Antiban.class);
             MockedStatic<Global> global = mockStatic(Global.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            microbot.when(Microbot::getClientThread).thenReturn(clientThread);
            players.when(Rs2Player::getWorldLocation).thenReturn(PLAYER_LOCATION);
            inventory.when(() -> Rs2Inventory.count("salvage")).thenAnswer(i -> salvageInInventory);
            inventory.when(() -> Rs2Inventory.count()).thenAnswer(i -> salvageInInventory + otherItemsInInventory);
            inventory.when(Rs2Inventory::emptySlotCount).thenAnswer(i -> emptySlots());
            widgets.when(() -> Rs2Widget.isWidgetVisible(InterfaceID.SailingBoatCargohold.UNIVERSE))
                    .thenAnswer(i -> panelOpen);
            widgets.when(() -> Rs2Widget.clickWidget(any(Widget.class))).thenAnswer(i -> clickHold(i.getArgument(0)));
            keyboard.when(() -> Rs2Keyboard.keyPress(anyInt())).thenAnswer(i -> {
                panelOpen = false;
                return null;
            });
            global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
                    .thenAnswer(i -> ((BooleanSupplier) i.getArgument(0)).getAsBoolean());

            for (int tick = 0; tick < ticks; tick++) {
                boolean handled = (boolean) handleCargoHoldMode.invoke(script, config, player);
                if (!handled && salvageInInventory + otherItemsInInventory >= 24) {
                    handleFullInventory.invoke(script, config, player);
                }
            }
        } finally {
            Microbot.status = previousStatus;
        }
    }

    private boolean clickHold(Widget widget) {
        if (widget == salvageSlot) {
            int moved = Math.min(emptySlots(), salvageInHold);
            salvageInHold -= moved;
            salvageInInventory += moved;
            actions.add("withdraw");
            return true;
        }
        if (widget == depositButton) {
            int moved = Math.min(HOLD_CAPACITY - salvageInHold, salvageInInventory);
            salvageInHold += moved;
            salvageInInventory -= moved;
            actions.add("deposit");
            return true;
        }
        return false;
    }

    private int emptySlots() {
        return INVENTORY_SIZE - salvageInInventory - otherItemsInInventory;
    }

    private Widget[] salvageSlots() {
        int slots = stackedView ? Math.min(1, salvageInHold) : salvageInHold;
        Widget[] children = new Widget[slots];
        Arrays.fill(children, salvageSlot);
        return children;
    }

    private static SalvagingScript withField(SalvagingScript script, String name, int value) throws Exception {
        Field field = SalvagingScript.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(script, value);
        return script;
    }

    private SalvagingScript script(int occupied, int salvageStacks) throws Exception {
        SalvagingScript script = new SalvagingScript(tileObjectCache, null, null);
        withField(script, "cargoHoldCapacity", HOLD_CAPACITY);
        withField(script, "cargoHoldCount", occupied);
        return withField(script, "cargoHoldSalvageStackCount", salvageStacks);
    }

    private static Rs2TileObjectModel boatObject(WorldView boat, int id, int offset) {
        Rs2TileObjectModel object = mock(Rs2TileObjectModel.class);
        when(object.getId()).thenReturn(id);
        when(object.getWorldView()).thenReturn(boat);
        when(object.getWorldLocation()).thenReturn(PLAYER_LOCATION.dx(offset));
        return object;
    }

    private static Rs2TileObjectQueryable queryOver(List<Rs2TileObjectModel> objects) {
        Rs2TileObjectQueryable query = mock(Rs2TileObjectQueryable.class);
        List<Predicate<Rs2TileObjectModel>> filters = new ArrayList<>();
        doAnswer(i -> query).when(query).fromWorldView();
        doAnswer(i -> {
            filters.add(i.getArgument(0));
            return query;
        }).when(query).where(any());
        doAnswer(i -> objects.stream()
                .filter(object -> filters.stream().allMatch(filter -> filter.test(object)))
                .collect(Collectors.toList())).when(query).toList();
        return query;
    }
}
