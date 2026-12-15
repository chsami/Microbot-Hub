package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.runelite.api.Skill;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.HarlanClaim;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import net.runelite.client.plugins.microbot.accountstarter.run.MudfootActivity.Step;
import org.junit.jupiter.api.Test;

/** Mudfoot's stage-scoped talk memory, time-based waits, Harlan's cooldown, and the checked bank sessions of Jon, vouchers and the quest kit. */
class QuestClaimBankFixesTest {
    private static MudfootActivity quest(FakeHands fake) {
        return new MudfootActivity(Choices.questOnly(), ApPace.draw(1L), new Random(1), true, Step.WARRIOR.ordinal(), step -> { }, fake.hands());
    }

    @Test
    void theSameWordsAtANewStageAreNotARepeat() {
        MudfootActivity m = quest(new FakeHands());
        m.observe("stage 8");
        assertEquals(Outcome.Cause.WAITING, m.heard("thanks. i'd best get going.", "Captain Harlan").getCause());
        m.observe("stage 10");
        m.forgetTalk();
        assertEquals(Outcome.Cause.WAITING, m.heard("thanks. i'd best get going.", "Captain Harlan").getCause());
    }

    @Test
    void waitsCountTimeNotTicks() {
        long since = MudfootActivity.since(0, true, 1_000);
        assertEquals(1_000, since);
        since = MudfootActivity.since(since, true, 1_600);
        since = MudfootActivity.since(since, true, 2_200);
        assertTrue(2_200 - since < MudfootActivity.NOT_FOUND_MS, "three quick ticks are not ten seconds");
        long later = 1_000 + MudfootActivity.NOT_FOUND_MS;
        assertTrue(later - MudfootActivity.since(since, true, later) >= MudfootActivity.NOT_FOUND_MS, "ten seconds at the spot give up");
        assertEquals(0, MudfootActivity.since(since, false, 50_000), "leaving the spot or the instance starts again");
        assertTrue(MudfootActivity.INSTANCE_WAIT_MS > MudfootActivity.NOT_FOUND_MS);
    }

    @Test
    void harlanOnCooldownBlocksForTheMinutesLeft() {
        long now = 5 * 3_600_000L;
        try {
            HarlanClaim.load(now - 10 * 60_000L, ms -> { });
            Outcome o = MudfootActivity.harlanCooldown(now);
            assertNotNull(o);
            assertEquals(Outcome.Cause.BLOCKED, o.getCause());
            assertEquals(20 * 60_000L, o.getRetryAfterMs());
            HarlanClaim.load(0, ms -> { });
            assertNull(MudfootActivity.harlanCooldown(now));
        } finally {
            HarlanClaim.load(0, ms -> { });
        }
    }

    @Test
    void theFoodRunReadsTheStageVarbitBeforeTheSavedStep() {
        assertEquals(Step.RANGER.ordinal(), MudfootActivity.stepOrdinal(10, Step.START.ordinal()));
        assertEquals(Step.WEAPON.ordinal(), MudfootActivity.stepOrdinal(0, Step.WEAPON.ordinal()), "0 may be an unloaded varbit");
        assertEquals(Step.MAGE.ordinal(), MudfootActivity.stepOrdinal(15, Step.MAGE.ordinal()), "odd values are unknown");
    }

    @Test
    void anEmptyLiveBankDropsTheMagicKitAtOnce() {
        FakeHands fake = new FakeHands();
        MudfootActivity m = quest(fake);
        assertEquals(Outcome.Cause.WAITING, m.loadKit(fake.snapshot()).getCause());
        assertTrue(fake.open);
        assertFalse(m.kitDropped());
        assertEquals(Outcome.Cause.WAITING, m.loadKit(fake.snapshot()).getCause());
        assertTrue(m.kitDropped(), "a LIVE empty bank is empty, not still loading");
        assertEquals(1, fake.opens);
        assertEquals(1, fake.closes);
    }

    @Test
    void aMagicKitThatDoesNotComeOutClosesTheBank() {
        FakeHands fake = new FakeHands();
        fake.bank.put(GearPlan.STAFF, 1);
        fake.bank.put(GearPlan.AIR, 1000);
        fake.bank.put(GearPlan.MIND, 1000);
        fake.ignoreWithdraw.add(GearPlan.STAFF);
        MudfootActivity m = quest(fake);
        m.loadKit(fake.snapshot());
        assertTrue(fake.open);
        Outcome o = m.loadKit(fake.snapshot().toBuilder().levels(Map.of(Skill.MAGIC, 10, Skill.ATTACK, 10)).build());
        assertTrue(o.getReason().contains("magic kit did not come out"), o.getReason());
        assertFalse(fake.open, "the failure return leaves the bank closed");
    }

    @Test
    void jonFreesSpaceOnlyWhenTheBagReallyEmptied() {
        FakeHands fake = new FakeHands();
        fake.open = true;
        for (int i = 0; i < 20; i++) fake.inv.put(1000 + i, 1);
        fake.inv.put(ApTask.QUEST_LAMP_ID, 1);
        assertTrue(JonActivity.freeSpace(fake.hands(), false, 20, () -> fake.slots - fake.inv.size()));
        assertEquals(Map.of(ApTask.QUEST_LAMP_ID, 1), fake.inv, "the lamp stays");
        assertFalse(fake.open);

        FakeHands stuck = new FakeHands();
        stuck.open = true;
        stuck.inv.put(ApTask.STARTER_KIT_IDS.iterator().next(), 1);
        stuck.inv.put(ApTask.QUEST_LAMP_ID, 1);
        stuck.inv.put(1000, 1);
        stuck.slots = 4;
        assertFalse(JonActivity.freeSpace(stuck.hands(), false, 5, () -> stuck.slots - stuck.inv.size()), "kept items leave too few slots");
    }

    @Test
    void jonWearsTheUpgradeAndBanksTheRest() {
        FakeHands fake = new FakeHands();
        fake.open = true;
        fake.inv.put(ItemID.MITHRIL_SCIMITAR, 1);
        fake.inv.put(ItemID.MITHRIL_CHAINBODY, 1);
        fake.inv.put(ItemID.LOBSTER, 5);
        String missed = JonActivity.wearAndBank(fake.hands(), List.of(ItemID.MITHRIL_SCIMITAR), Set.of(ItemID.LOBSTER), false,
                () -> !fake.inv.containsKey(ItemID.MITHRIL_CHAINBODY), 0);
        assertNull(missed);
        assertTrue(fake.worn.containsKey(ItemID.MITHRIL_SCIMITAR));
        assertEquals(1, fake.bank.get(ItemID.MITHRIL_CHAINBODY));
        assertEquals(5, fake.inv.get(ItemID.LOBSTER), "kept items stay");

        FakeHands refuse = new FakeHands();
        refuse.open = true;
        refuse.inv.put(ItemID.MITHRIL_SCIMITAR, 1);
        refuse.wearFails.add(ItemID.MITHRIL_SCIMITAR);
        String reason = JonActivity.wearAndBank(refuse.hands(), List.of(ItemID.MITHRIL_SCIMITAR), Set.of(), false, () -> true, 0);
        assertNotNull(reason, "a missed wear is reported, not dropped");
        assertEquals(1, refuse.bank.get(ItemID.MITHRIL_SCIMITAR), "the upgrade is banked all the same");
    }

    @Test
    void theVoucherBankTripIsJudgedFromTheBag() {
        FakeHands fake = new FakeHands();
        for (int i = 0; i < 28; i++) fake.inv.put(2000 + i, 1);
        fake.bank.put(ApTask.VOUCHER_ID, 1);
        VoucherActivity v = new VoucherActivity(VoucherReward.values()[0], ApPace.draw(1L), new Random(1), false, fake.hands(),
                () -> fake.slots - fake.inv.size());
        assertEquals(Outcome.Cause.WAITING, v.bank().getCause());
        assertEquals(1, fake.inv.get(ApTask.VOUCHER_ID));
        assertFalse(fake.open);

        FakeHands none = new FakeHands();
        VoucherActivity w = new VoucherActivity(VoucherReward.values()[0], ApPace.draw(1L), new Random(1), false, none.hands(),
                () -> none.slots - none.inv.size());
        assertEquals(Outcome.Cause.INTERACTION_FAILED, w.bank().getCause(), "no voucher came out of the bank");
    }
}
