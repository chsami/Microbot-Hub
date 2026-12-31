package net.runelite.client.plugins.microbot.droslayer;

import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;
import net.runelite.client.plugins.microbot.util.prayer.Rs2Prayer;
import net.runelite.client.plugins.microbot.util.prayer.Rs2PrayerEnum;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

class DroSlayerMeleePrayerUnlockTest {

    @Test
    void lockedPietyAndChivalryFallBackToStatPrayers() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            activate(70);

            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PIETY, true, true), never());
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.CHIVALRY, true, true), never());
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.ULTIMATE_STRENGTH, true, true));
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.INCREDIBLE_REFLEXES, true, true));
        }
    }

    @Test
    void unlockedPietyIsActivated() throws Exception {
        try (MockedStatic<Rs2Prayer> prayer = mockStatic(Rs2Prayer.class)) {
            prayer.when(Rs2Prayer::isPietyUnlocked).thenReturn(true);
            prayer.when(() -> Rs2Prayer.isPrayerActive(Rs2PrayerEnum.PIETY)).thenReturn(false, true);

            activate(70);

            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.PIETY, true, true));
            prayer.verify(() -> Rs2Prayer.toggle(Rs2PrayerEnum.ULTIMATE_STRENGTH, true, true), never());
        }
    }

    private static void activate(int prayerLevel) throws Exception {
        try (MockedStatic<DroSlayerRuntime> runtime = mockStatic(DroSlayerRuntime.class)) {
            runtime.when(() -> DroSlayerRuntime.performAction(any(), anyBoolean(), any(BooleanSupplier.class)))
                    .thenAnswer(invocation -> ((BooleanSupplier) invocation.getArgument(2)).getAsBoolean());
            Method method = DroSlayerScript.class.getDeclaredMethod("activateBestMeleePrayer", int.class);
            method.setAccessible(true);
            method.invoke(new DroSlayerScript(), prayerLevel);
        }
    }
}
