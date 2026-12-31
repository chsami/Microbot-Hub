package net.runelite.client.plugins.microbot.qualityoflife.scripts;

import java.lang.reflect.Method;
import java.util.EnumSet;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.PlayerComposition;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.kit.KitType;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.qualityoflife.QoLConfig;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class AutoPrayerOffensiveSelectionTest {

    @Test
    void lockedChivalryFallsBackToStatPrayers() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            update(ItemID.ABYSSAL_WHIP, 61, EnumSet.of(WorldType.MEMBERS));

            verifyOn(prayer, Rs2PrayerEnum.ULTIMATE_STRENGTH);
            verifyOn(prayer, Rs2PrayerEnum.INCREDIBLE_REFLEXES);
            verifyUntouched(prayer, Rs2PrayerEnum.CHIVALRY);
            verifyUntouched(prayer, Rs2PrayerEnum.PIETY);
        }
    }

    @Test
    void lockedPietyFallsBackToUnlockedChivalry() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            prayer.when(Rs2Prayer::isChivalryUnlocked).thenReturn(true);

            update(ItemID.ABYSSAL_WHIP, 70, EnumSet.of(WorldType.MEMBERS));

            verifyOn(prayer, Rs2PrayerEnum.CHIVALRY);
            verifyUntouched(prayer, Rs2PrayerEnum.PIETY);
            verifyUntouched(prayer, Rs2PrayerEnum.ULTIMATE_STRENGTH);
        }
    }

    @Test
    void unlockedPietyIsPreferred() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            prayer.when(Rs2Prayer::isPietyUnlocked).thenReturn(true);
            prayer.when(Rs2Prayer::isChivalryUnlocked).thenReturn(true);

            update(ItemID.ABYSSAL_WHIP, 70, EnumSet.of(WorldType.MEMBERS));

            verifyOn(prayer, Rs2PrayerEnum.PIETY);
            verifyUntouched(prayer, Rs2PrayerEnum.CHIVALRY);
        }
    }

    @Test
    void lastManStandingStillSelectsByLevel() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            update(ItemID.ABYSSAL_WHIP, 70, EnumSet.of(WorldType.LAST_MAN_STANDING));

            verifyOn(prayer, Rs2PrayerEnum.PIETY);
            verifyUntouched(prayer, Rs2PrayerEnum.ULTIMATE_STRENGTH);
        }
    }

    @Test
    void rosewoodBlowpipeUsesRangedPrayer() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            update(ItemID.ROSEWOOD_BLOWPIPE, 61, EnumSet.of(WorldType.MEMBERS));

            verifyOn(prayer, Rs2PrayerEnum.EAGLE_EYE);
            verifyUntouched(prayer, Rs2PrayerEnum.CHIVALRY);
            verifyUntouched(prayer, Rs2PrayerEnum.ULTIMATE_STRENGTH);
        }
    }

    private static void verifyOn(MockedStatic<Rs2Prayer> prayer, Rs2PrayerEnum target) {
        prayer.verify(() -> Rs2Prayer.toggle(target, true));
    }

    private static void verifyUntouched(MockedStatic<Rs2Prayer> prayer, Rs2PrayerEnum target) {
        prayer.verify(() -> Rs2Prayer.toggle(target, true), never());
    }

    private static void update(int weaponId, int prayerLevel, EnumSet<WorldType> worldType) throws Exception {
        PlayerComposition composition = mock(PlayerComposition.class);
        when(composition.getEquipmentId(KitType.WEAPON)).thenReturn(weaponId);
        Player local = mock(Player.class);
        when(local.getPlayerComposition()).thenReturn(composition);
        Client client = mock(Client.class);
        when(client.getLocalPlayer()).thenReturn(local);
        when(client.getRealSkillLevel(Skill.PRAYER)).thenReturn(prayerLevel);
        when(client.getWorldType()).thenReturn(worldType);

        try (MockedStatic<Microbot> microbot = mockStatic(Microbot.class)) {
            microbot.when(Microbot::getClient).thenReturn(client);
            Method update = AutoPrayer.class.getDeclaredMethod("updateOffensivePrayers", QoLConfig.class);
            update.setAccessible(true);
            update.invoke(new AutoPrayer(), mock(QoLConfig.class));
        }
    }
}
