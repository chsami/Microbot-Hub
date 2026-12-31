package net.runelite.client.plugins.microbot.slayer;

import java.lang.reflect.Method;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class SlayerMeleePrayerUnlockTest {

    @Test
    void lockedPietyAndChivalryFallBackToStatPrayers() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            activate(70);

            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PIETY, true), never());
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.CHIVALRY, true), never());
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.ULTIMATE_STRENGTH, true));
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.INCREDIBLE_REFLEXES, true));
        }
    }

    @Test
    void unlockedPietyIsActivated() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            prayer.when(Rs2Prayer::isPietyUnlocked).thenReturn(true);
            prayer.when(() -> Rs2Prayer.isPrayerActive(Rs2PrayerEnum.PIETY)).thenReturn(false, true);

            activate(70);

            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PIETY, true));
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.ULTIMATE_STRENGTH, true), never());
        }
    }

    private static void activate(int prayerLevel) throws Exception {
        Method method = SlayerScript.class.getDeclaredMethod("activateBestMeleePrayer", int.class);
        method.setAccessible(true);
        method.invoke(new SlayerScript(), prayerLevel);
    }
}
