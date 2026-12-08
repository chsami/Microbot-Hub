package net.runelite.client.plugins.microbot.accountstarter.run;

import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.util.magic.Rs2CombatSpells;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MagicSuppliesTest {
    @Test
    void doesNotRebankWhenCarriedCoversWhatTheTaskStillNeeds() {
        // 40 XP left is 8 splashes at most, so 9 carried is enough
        int left = GearPlan.castsLeft(Rs2CombatSpells.WIND_STRIKE, 40);
        assertTrue(left == 8);
        assertTrue(CombatActivity.stocked(9, left));
    }

    @Test
    void rebanksWhenFewerCarriedThanBothTenAndWhatIsLeft() {
        assertFalse(CombatActivity.stocked(9, GearPlan.castsLeft(Rs2CombatSpells.WIND_STRIKE, 388)));
        assertTrue(CombatActivity.stocked(10, 71));
    }
}
