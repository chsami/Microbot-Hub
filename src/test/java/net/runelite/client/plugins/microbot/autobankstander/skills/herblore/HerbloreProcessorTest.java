package net.runelite.client.plugins.microbot.autobankstander.skills.herblore;

import java.util.function.BooleanSupplier;

import net.runelite.api.Skill;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.autobankstander.skills.herblore.enums.CleanHerbMode;
import net.runelite.client.plugins.microbot.autobankstander.skills.herblore.enums.HerblorePotion;
import net.runelite.client.plugins.microbot.autobankstander.skills.herblore.enums.Mode;
import net.runelite.client.plugins.microbot.autobankstander.skills.herblore.enums.UnfinishedPotionMode;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

public final class HerbloreProcessorTest {
    private MockedStatic<Rs2Bank> bank;
    private MockedStatic<Rs2Equipment> equipment;
    private MockedStatic<Rs2Inventory> inventory;
    private MockedStatic<Rs2Player> player;
    private MockedStatic<Global> global;

    @BeforeEach
    void setUp() {
        bank = mockStatic(Rs2Bank.class);
        equipment = mockStatic(Rs2Equipment.class);
        inventory = mockStatic(Rs2Inventory.class);
        player = mockStatic(Rs2Player.class);
        global = mockStatic(Global.class);

        bank.when(Rs2Bank::isOpen).thenReturn(true);
        bank.when(() -> Rs2Bank.hasItem(anyInt())).thenReturn(true);
        bank.when(() -> Rs2Bank.count(anyInt())).thenReturn(100);
        player.when(() -> Rs2Player.getRealSkillLevel(Skill.HERBLORE)).thenReturn(99);
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        global.close();
        player.close();
        inventory.close();
        equipment.close();
        bank.close();
    }

    private static HerbloreProcessor prayerPotions(boolean useAmulet) {
        return new HerbloreProcessor(Mode.FINISHED_POTIONS, CleanHerbMode.ANY_AND_ALL,
            UnfinishedPotionMode.ANY_AND_ALL, HerblorePotion.PRAYER, useAmulet);
    }

    @Test
    void equipsAnAmuletFromTheBankWhenNoneIsWorn() {
        assertTrue(prayerPotions(true).performBanking());

        bank.verify(() -> Rs2Bank.withdrawAndEquip(ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED));
    }

    @Test
    void fallsBackToTheRegularAmuletWhenNoImbuedOneIsBanked() {
        bank.when(() -> Rs2Bank.hasItem(ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED)).thenReturn(false);

        assertTrue(prayerPotions(true).performBanking());

        bank.verify(() -> Rs2Bank.withdrawAndEquip(ItemID.AMULET_OF_CHEMISTRY));
    }

    @Test
    void reequipsOnEveryBankTripAfterTheAmuletCrumbles() {
        HerbloreProcessor processor = prayerPotions(true);
        equipment.when(() -> Rs2Equipment.isWearing(ItemID.AMULET_OF_CHEMISTRY)).thenReturn(true);
        assertTrue(processor.performBanking());
        bank.verify(() -> Rs2Bank.withdrawAndEquip(anyInt()), never());

        equipment.when(() -> Rs2Equipment.isWearing(ItemID.AMULET_OF_CHEMISTRY)).thenReturn(false);
        assertTrue(processor.performBanking());
        bank.verify(() -> Rs2Bank.withdrawAndEquip(ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED));
    }

    @Test
    void leavesTheAmuletAloneWhenTheToggleIsOff() {
        assertTrue(prayerPotions(false).performBanking());

        bank.verify(() -> Rs2Bank.withdrawAndEquip(anyInt()), never());
    }

    @Test
    void doesNotWithdrawAnotherAmuletWhileTheImbuedOneIsWorn() {
        equipment.when(() -> Rs2Equipment.isWearing(ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED)).thenReturn(true);

        assertTrue(prayerPotions(true).performBanking());

        bank.verify(() -> Rs2Bank.withdrawAndEquip(anyInt()), never());
        bank.verify(() -> Rs2Bank.withdrawX(eq(ItemID.RANARRVIAL), anyInt()));
    }

    @Test
    void banksTheSwappedOutNeckItemBeforeWithdrawingIngredients() {
        inventory.when(Rs2Inventory::isEmpty).thenReturn(false);
        InOrder order = inOrder(Rs2Bank.class);

        assertTrue(prayerPotions(true).performBanking());

        order.verify(bank, () -> Rs2Bank.depositAll());
        order.verify(bank, () -> Rs2Bank.withdrawAndEquip(ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED));
        order.verify(bank, () -> Rs2Bank.depositAll());
        order.verify(bank, () -> Rs2Bank.withdrawX(eq(ItemID.RANARRVIAL), anyInt()));
    }

    @Test
    void doesNotDepositAgainWhenTheNeckSlotWasEmpty() {
        inventory.when(Rs2Inventory::isEmpty).thenReturn(true);

        assertTrue(prayerPotions(true).performBanking());

        bank.verify(() -> Rs2Bank.withdrawAndEquip(ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED));
        bank.verify(Rs2Bank::depositAll, times(1));
    }

    @Test
    void keepsMakingPotionsWhenNoAmuletIsBanked() {
        bank.when(() -> Rs2Bank.hasItem(ItemID.AMULET_OF_CHEMISTRY_IMBUED_CHARGED)).thenReturn(false);
        bank.when(() -> Rs2Bank.hasItem(ItemID.AMULET_OF_CHEMISTRY)).thenReturn(false);
        HerbloreProcessor processor = prayerPotions(true);

        assertTrue(processor.performBanking());
        assertTrue(processor.performBanking());

        bank.verify(() -> Rs2Bank.withdrawAndEquip(anyInt()), never());
        bank.verify(() -> Rs2Bank.withdrawX(eq(ItemID.RANARRVIAL), anyInt()), times(2));
    }

    private HerbloreProcessor bankedPrayerPotions() {
        HerbloreProcessor processor = prayerPotions(false);
        assertTrue(processor.performBanking());
        inventory.when(() -> Rs2Inventory.hasItem(anyInt())).thenReturn(true);
        inventory.when(() -> Rs2Inventory.combine(anyInt(), anyInt())).thenReturn(true);
        global.when(() -> Global.sleepUntil(any(BooleanSupplier.class), anyInt()))
            .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(0)).getAsBoolean());
        return processor;
    }

    @Test
    void doesNotPressOneWhenTheMakeDialogNeverOpens() {
        try (MockedStatic<Rs2Dialogue> dialogue = mockStatic(Rs2Dialogue.class);
             MockedStatic<Rs2Keyboard> keyboard = mockStatic(Rs2Keyboard.class)) {
            HerbloreProcessor processor = bankedPrayerPotions();
            dialogue.when(Rs2Dialogue::hasCombinationDialogue).thenReturn(false);

            assertTrue(processor.process());

            keyboard.verify(() -> Rs2Keyboard.keyPress(anyChar()), never());
        }
    }

    @Test
    void waitsForTheBatchToStartAfterPressingOne() {
        try (MockedStatic<Rs2Dialogue> dialogue = mockStatic(Rs2Dialogue.class);
             MockedStatic<Rs2Keyboard> keyboard = mockStatic(Rs2Keyboard.class)) {
            HerbloreProcessor processor = bankedPrayerPotions();
            dialogue.when(Rs2Dialogue::hasCombinationDialogue).thenReturn(true);
            player.when(() -> Rs2Player.isAnimating()).thenReturn(true);
            InOrder order = inOrder(Rs2Keyboard.class, Rs2Player.class);

            assertTrue(processor.process());

            order.verify(keyboard, () -> Rs2Keyboard.keyPress('1'));
            order.verify(player, () -> Rs2Player.isAnimating());
        }
    }
}
