package net.runelite.client.plugins.microbot.accountstarter.logic;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import org.junit.jupiter.api.Test;

class StepCheckTest {
    private static AccountSnapshot snap(boolean unclaimed) {
        return AccountSnapshot.builder()
                .progress(ProgressReader.read(v -> unclaimed && v == ApTask.ATTACK_5.doneVarbit() ? 1 : 0)).build();
    }

    private static Decision d(Decision.Kind k, VoucherReward v) {
        return new Decision(k, null, v, "r", Map.of());
    }

    @Test
    void pathOnlyClaimPasses() {
        java.util.function.IntFunction<AccountSnapshot> at = v -> AccountSnapshot.builder().progress(ProgressReader.read(
                x -> x == net.runelite.client.plugins.microbot.accountstarter.model.ApPath.COMBAT.doneVarbit() ? v : 0)).build();
        assertNull(StepCheck.mismatch(d(Decision.Kind.CLAIM_AT_JON, null), at.apply(1), at.apply(0)));
    }

    @Test
    void claimReportedButNothingChangedIsAMismatch() {
        String m = StepCheck.mismatch(d(Decision.Kind.CLAIM_AT_JON, null), snap(true), snap(true));
        assertNotNull(m);
        assertTrue(m.startsWith("expected "));
        assertTrue(m.contains("; observed "));
    }

    @Test
    void claimThatDroppedTheUnclaimedCountPasses() {
        assertNull(StepCheck.mismatch(d(Decision.Kind.CLAIM_AT_JON, null), snap(true), snap(false)));
    }

    @Test
    void lampStarterKitAndVoucher() {
        AccountSnapshot withLamp = AccountSnapshot.builder().progress(ProgressReader.read(v -> 0))
                .inventory(Map.of(ApTask.LAMP_ID, 1)).build();
        AccountSnapshot noLamp = AccountSnapshot.builder().progress(ProgressReader.read(v -> 0)).build();
        assertNotNull(StepCheck.mismatch(d(Decision.Kind.USE_LAMP, null), withLamp, withLamp));
        assertNull(StepCheck.mismatch(d(Decision.Kind.USE_LAMP, null), withLamp, noLamp));
        assertNotNull(StepCheck.mismatch(d(Decision.Kind.STARTER_KIT, null), noLamp, noLamp));
        assertNull(StepCheck.mismatch(d(Decision.Kind.STARTER_KIT, null), noLamp, noLamp.toBuilder().starterKitClaimed(true).build()));
        AccountSnapshot got = AccountSnapshot.builder()
                .progress(ProgressReader.read(v -> v == VoucherReward.LOWE.varbit() ? 1 : 0)).build();
        assertNotNull(StepCheck.mismatch(d(Decision.Kind.REDEEM_VOUCHER, VoucherReward.LOWE), noLamp, noLamp));
        assertNull(StepCheck.mismatch(d(Decision.Kind.REDEEM_VOUCHER, VoucherReward.LOWE), noLamp, got));
    }
}
