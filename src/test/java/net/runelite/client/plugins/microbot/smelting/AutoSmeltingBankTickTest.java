package net.runelite.client.plugins.microbot.smelting;

import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.widgets.ComponentID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.Script;
import net.runelite.client.plugins.microbot.configs.SpecialAttackConfigs;
import net.runelite.client.plugins.microbot.smelting.enums.Bars;
import net.runelite.client.plugins.microbot.util.antiban.Rs2Antiban;
import net.runelite.client.plugins.microbot.util.antiban.Rs2AntibanSettings;
import net.runelite.client.plugins.microbot.util.antiban.SessionFatigue;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.Rs2PathApi;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.slf4j.event.Level;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AutoSmeltingBankTickTest {

    private static final WorldPoint START = new WorldPoint(3109, 3499, 0);

    private final AutoSmeltingConfig config = mock(AutoSmeltingConfig.class);
    private final AtomicReference<Runnable> loop = new AtomicReference<>();
    private final ScheduledFuture<?> future = mock(ScheduledFuture.class);
    private final Set<String> withdrawn = new HashSet<>();
    private final Client client = mock(Client.class);
    private final Widget coalBagWidget = mock(Widget.class);
    private boolean overwriteScriptSettings;
    private boolean actionCooldownActive;
    private boolean disableTeleports;

    private MockedStatic<Microbot> microbot;
    private MockedStatic<Rs2Antiban> antiban;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<SessionFatigue> fatigue;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Walker> walker;
    private MockedStatic<Rs2Equipment> equipment;
    private MockedStatic<Rs2PathApi> pathApi;

    @BeforeEach
    void setUp() {
        overwriteScriptSettings = Rs2AntibanSettings.overwriteScriptSettings;
        actionCooldownActive = Rs2AntibanSettings.actionCooldownActive;
        disableTeleports = Rs2Walker.disableTeleports;
        Rs2AntibanSettings.overwriteScriptSettings = true;
        Rs2AntibanSettings.actionCooldownActive = false;
        microbot = mockStatic(Microbot.class);
        antiban = mockStatic(Rs2Antiban.class);
        player = mockStatic(Rs2Player.class);
        fatigue = mockStatic(SessionFatigue.class);
        inventory = mockStatic(Rs2Inventory.class);
        bank = mockStatic(Rs2Bank.class);
        walker = mockStatic(Rs2Walker.class);
        equipment = mockStatic(Rs2Equipment.class);
        pathApi = mockStatic(Rs2PathApi.class);

        AutoSmeltingScript.coalInBag = 0;
        ClientThread clientThread = mock(ClientThread.class);
        when(clientThread.runOnClientThreadOptional(any())).thenAnswer(invocation ->
                Optional.ofNullable(invocation.<Callable<?>>getArgument(0).call()));
        when(client.isClientThread()).thenReturn(true);
        microbot.when(Microbot::getClient).thenReturn(client);
        microbot.when(Microbot::getClientThread).thenReturn(clientThread);
        microbot.when(Microbot::getSpecialAttackConfigs).thenReturn(mock(SpecialAttackConfigs.class));
        microbot.when(Microbot::isLoggedIn).thenReturn(true);
        player.when(Rs2Player::getWorldLocation).thenReturn(START);
        player.when(() -> Rs2Player.getRealSkillLevel(Skill.SMITHING)).thenReturn(99);
        bank.when(Rs2Bank::openBank).thenReturn(true);
        bank.when(() -> Rs2Bank.hasBankItem(anyString(), anyInt(), anyBoolean())).thenReturn(true);
        bank.when(() -> Rs2Bank.withdrawX(anyString(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
            withdrawn.add(invocation.getArgument(0));
            return true;
        });
        inventory.when(Rs2Inventory::capacity).thenReturn(28);
        inventory.when(() -> Rs2Inventory.hasItemAmount(anyString(), anyInt(), anyBoolean(), anyBoolean()))
                .thenAnswer(invocation -> withdrawn.contains(invocation.<String>getArgument(0)));
    }

    @AfterEach
    void tearDown() throws Exception {
        pathApi.close();
        equipment.close();
        walker.close();
        bank.close();
        inventory.close();
        fatigue.close();
        player.close();
        antiban.close();
        microbot.close();
        Rs2AntibanSettings.overwriteScriptSettings = overwriteScriptSettings;
        Rs2AntibanSettings.actionCooldownActive = actionCooldownActive;
        Rs2Walker.disableTeleports = disableTeleports;
        AutoSmeltingScript.coalInBag = 0;
        write(null, Script.class, "initialPlayerLocation", null);
    }

    @Test
    void freeToPlayWorldSkipsTheRingOfForgingAndWithdrawsOre() throws Exception {
        selectBar(Bars.IRON);
        memberWorld(false);
        bank.when(() -> Rs2Bank.hasItem(ItemID.RING_OF_FORGING)).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.withdrawAndEquip(anyInt()), never());
        bank.verify(() -> Rs2Bank.withdrawX(eq("iron ore"), eq(28), eq(true)), times(1));
    }

    @Test
    void freeToPlayWorldSkipsTheSmithingGlovesAndWithdrawsOre() throws Exception {
        selectBar(Bars.BRONZE);
        memberWorld(false);
        bank.when(() -> Rs2Bank.hasItem(ItemID.SMITHING_UNIFORM_GLOVES)).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.withdrawAndEquip(anyInt()), never());
        bank.verify(() -> Rs2Bank.withdrawX(eq("tin ore"), eq(14), eq(true)), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("copper ore"), eq(14), eq(true)), times(1));
    }

    @Test
    void freeToPlayWorldSkipsTheGoldsmithGauntletsAndWithdrawsOre() throws Exception {
        selectBar(Bars.GOLD);
        memberWorld(false);
        bank.when(() -> Rs2Bank.hasItem(ItemID.GAUNTLETS_OF_GOLDSMITHING)).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.withdrawAndEquip(anyInt()), never());
        bank.verify(() -> Rs2Bank.withdrawX(eq("gold ore"), eq(28), eq(true)), times(1));
    }

    @Test
    void memberWorldStillEquipsTheRingOfForging() throws Exception {
        selectBar(Bars.IRON);
        memberWorld(true);
        bank.when(() -> Rs2Bank.hasItem(ItemID.RING_OF_FORGING)).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.withdrawAndEquip(ItemID.RING_OF_FORGING), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(anyString(), anyInt(), anyBoolean()), never());
    }

    @Test
    void keepsAndFillsAnOpenCoalBagAndWithdrawsTheCoalBagAmounts() throws Exception {
        selectBar(Bars.STEEL);
        memberWorld(true);
        coalBagInInventory("Fill");
        fillAnswers("The coal bag contains 27 pieces of coal.");

        startLoop().run();

        bank.verify(() -> Rs2Bank.depositAllExcept(ItemID.COAL_BAG, ItemID.COAL_BAG_OPEN), times(1));
        bank.verify(() -> Rs2Bank.depositItems(any(int[].class)), never());
        bank.verify(() -> Rs2Bank.withdrawItem(anyInt()), never());
        inventory.verify(() -> Rs2Inventory.interact(AutoSmeltingScript.COAL_BAGS, "Fill"), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("iron ore"), eq(18), eq(true)), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("coal"), eq(9), eq(true)), times(1));
    }

    @Test
    void emptiesLeftoverCoalAndFillsTheBagOnTheNextTick() throws Exception {
        selectBar(Bars.MITHRIL);
        memberWorld(true);
        coalBagInInventory("Empty");
        inventory.when(() -> Rs2Inventory.interact(AutoSmeltingScript.COAL_BAGS, "Empty")).thenAnswer(invocation -> {
            coalBagOffers("Fill");
            return true;
        });
        fillAnswers("The coal bag contains 27 pieces of coal.");

        Runnable tick = startLoop();
        tick.run();

        inventory.verify(() -> Rs2Inventory.interact(AutoSmeltingScript.COAL_BAGS, "Empty"), times(1));
        inventory.verify(() -> Rs2Inventory.interact(AutoSmeltingScript.COAL_BAGS, "Fill"), never());
        bank.verify(() -> Rs2Bank.withdrawX(anyString(), anyInt(), anyBoolean()), never());

        tick.run();

        inventory.verify(() -> Rs2Inventory.interact(AutoSmeltingScript.COAL_BAGS, "Fill"), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("mithril ore"), eq(10), eq(true)), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("coal"), eq(13), eq(true)), times(1));
    }

    @Test
    void withdrawsAmountsWithoutTheBagWhenItCannotBeFilledOrEmptied() throws Exception {
        selectBar(Bars.MITHRIL);
        memberWorld(true);
        coalBagInInventory("Check");
        AutoSmeltingScript.coalInBag = 27;

        startLoop().run();

        inventory.verify(() -> Rs2Inventory.interact(any(int[].class), anyString()), never());
        bank.verify(() -> Rs2Bank.withdrawX(eq("mithril ore"), eq(5), eq(true)), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("coal"), eq(20), eq(true)), times(1));
    }

    @Test
    void withdrawsAmountsWithoutTheBagWhenTheFillIsNotConfirmed() throws Exception {
        selectBar(Bars.MITHRIL);
        memberWorld(true);
        coalBagInInventory("Fill");
        inventory.when(() -> Rs2Inventory.interact(AutoSmeltingScript.COAL_BAGS, "Fill")).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.withdrawX(eq("mithril ore"), eq(5), eq(true)), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("coal"), eq(20), eq(true)), times(1));
    }

    @Test
    void aLateFillMessageDoesNotMixTheWithdrawalAmounts() throws Exception {
        selectBar(Bars.MITHRIL);
        memberWorld(true);
        coalBagInInventory("Check");
        bank.when(() -> Rs2Bank.withdrawX(anyString(), anyInt(), anyBoolean())).thenAnswer(invocation -> {
            withdrawn.add(invocation.getArgument(0));
            AutoSmeltingScript.coalInBag = 27;
            return true;
        });

        startLoop().run();

        bank.verify(() -> Rs2Bank.withdrawX(eq("mithril ore"), eq(5), eq(true)), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("coal"), eq(20), eq(true)), times(1));
    }

    @Test
    void warnsAboutTheCoalBagOnceUntilAFillSucceeds() throws Exception {
        selectBar(Bars.MITHRIL);
        memberWorld(true);
        coalBagInInventory("Check");
        fillAnswers("The coal bag contains 27 pieces of coal.");

        Runnable tick = startLoop();
        tick.run();
        withdrawn.clear();
        tick.run();
        verifyCoalBagWarnings(1);

        withdrawn.clear();
        coalBagOffers("Fill");
        tick.run();
        withdrawn.clear();
        coalBagOffers("Check");
        tick.run();
        verifyCoalBagWarnings(2);
    }

    @Test
    void onlyReportsTheMissingCoalWhenTheBankHasNone() throws Exception {
        selectBar(Bars.MITHRIL);
        memberWorld(true);
        coalBagInInventory("Check");
        bank.when(() -> Rs2Bank.hasBankItem(eq("coal"), anyInt(), anyBoolean())).thenReturn(false);

        startLoop().run();

        verifyCoalBagWarnings(0);
        microbot.verify(() -> Microbot.log("Bank lacks 20 coal. Shutting down."), times(1));
    }

    @Test
    void withdrawsTheOpenCoalBagWhenOnlyItIsInTheBank() throws Exception {
        selectBar(Bars.STEEL);
        memberWorld(true);
        bank.when(() -> Rs2Bank.hasItem(ItemID.COAL_BAG_OPEN)).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.withdrawItem(ItemID.COAL_BAG_OPEN), times(1));
        bank.verify(() -> Rs2Bank.withdrawItem(ItemID.COAL_BAG), never());
        bank.verify(() -> Rs2Bank.withdrawX(anyString(), anyInt(), anyBoolean()), never());
    }

    @Test
    void depositsAnOpenCoalBagForBarsThatDoNotUseIt() throws Exception {
        selectBar(Bars.IRON);
        memberWorld(true);
        inventory.when(() -> Rs2Inventory.hasItem(ItemID.COAL_BAG, ItemID.COAL_BAG_OPEN)).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.depositItems(ItemID.COAL_BAG, ItemID.COAL_BAG_OPEN), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(anyString(), anyInt(), anyBoolean()), never());
    }

    @Test
    void memberWorldDepositsTheBarsWhenTheMembershipVarIsZero() throws Exception {
        selectBar(Bars.STEEL);
        memberWorld(true);
        player.when(Rs2Player::isMember).thenReturn(false);

        startLoop().run();

        bank.verify(() -> Rs2Bank.depositAllExcept(ItemID.COAL_BAG, ItemID.COAL_BAG_OPEN), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("iron ore"), eq(9), eq(true)), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(eq("coal"), eq(18), eq(true)), times(1));
    }

    @Test
    void barsLeftInTheInventoryAfterDepositingSkipTheOreWithdraw() throws Exception {
        selectBar(Bars.STEEL);
        memberWorld(true);
        inventory.when(() -> Rs2Inventory.hasItem(ItemID.STEEL_BAR)).thenReturn(true);

        startLoop().run();

        bank.verify(() -> Rs2Bank.depositAllExcept(ItemID.COAL_BAG, ItemID.COAL_BAG_OPEN), times(1));
        bank.verify(() -> Rs2Bank.withdrawX(anyString(), anyInt(), anyBoolean()), never());
        bank.verify(() -> Rs2Bank.withdrawItem(anyInt()), never());
    }

    @Test
    void stoppingForALowSmithingLevelResetsTheAntibanSettings() throws Exception {
        selectBar(Bars.STEEL);
        player.when(() -> Rs2Player.getRealSkillLevel(Skill.SMITHING)).thenReturn(20);

        startLoop().run();

        antiban.verify(Rs2Antiban::resetAntibanSettings, times(2));
        verify(future).cancel(true);
        bank.verify(Rs2Bank::openBank, never());
        microbot.verify(() -> Microbot.logStackTrace(any(), any()), never());
    }

    private void verifyCoalBagWarnings(int count) {
        microbot.verify(() -> Microbot.log(startsWith("Coal bag was not filled"), eq(Level.WARN)), times(count));
    }

    private void coalBagInInventory(String action) {
        Rs2ItemModel coalBag = mock(Rs2ItemModel.class);
        when(coalBag.getSlot()).thenReturn(4);
        Widget bankInventory = mock(Widget.class);
        when(bankInventory.getChild(4)).thenReturn(coalBagWidget);
        when(client.getWidget(ComponentID.BANK_INVENTORY_ITEM_CONTAINER)).thenReturn(bankInventory);
        inventory.when(() -> Rs2Inventory.hasItem(ItemID.COAL_BAG, ItemID.COAL_BAG_OPEN)).thenReturn(true);
        inventory.when(() -> Rs2Inventory.get(ItemID.COAL_BAG, ItemID.COAL_BAG_OPEN)).thenReturn(coalBag);
        coalBagOffers(action);
    }

    private void coalBagOffers(String action) {
        when(coalBagWidget.getActions()).thenReturn(new String[]{null, "Deposit-1", action});
    }

    private void fillAnswers(String message) {
        inventory.when(() -> Rs2Inventory.interact(AutoSmeltingScript.COAL_BAGS, "Fill")).thenAnswer(invocation -> {
            ChatMessage chatMessage = new ChatMessage();
            chatMessage.setType(ChatMessageType.GAMEMESSAGE);
            chatMessage.setMessage(message);
            new AutoSmeltingPlugin().onChatMessage(chatMessage);
            return true;
        });
    }

    private void selectBar(Bars bar) {
        when(config.SELECTED_BAR_TYPE()).thenReturn(bar);
    }

    private void memberWorld(boolean members) {
        player.when(Rs2Player::isInMemberWorld).thenReturn(members);
    }

    private Runnable startLoop() throws Exception {
        AutoSmeltingScript script = new AutoSmeltingScript();
        ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
        doAnswer(invocation -> {
            loop.set(invocation.getArgument(0));
            return future;
        }).when(executor).scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any(TimeUnit.class));
        ((ScheduledExecutorService) read(script, Script.class, "scheduledExecutorService")).shutdownNow();
        write(script, Script.class, "scheduledExecutorService", executor);
        script.run(config);
        return loop.get();
    }

    private static Object read(Object owner, Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void write(Object owner, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
