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
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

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
}
