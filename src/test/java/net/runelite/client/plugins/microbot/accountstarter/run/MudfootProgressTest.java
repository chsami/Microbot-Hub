package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.microbot.accountstarter.run.MudfootActivity.Step;
import org.junit.jupiter.api.Test;

class MudfootProgressTest {
    @Test
    void everyEvenProgressValueMapsToItsStep() {
        Step[] expected = {Step.START, Step.START, Step.MEET_MUDFOOT, Step.CONFRONT, Step.WEAPON,
                Step.RANGER, Step.RANGER, Step.MAGE, Step.MAGE, Step.MAGE,
                Step.WARRIOR, Step.WARRIOR, Step.WARRIOR, Step.FINISH, Step.FINISH, Step.FINISH};
        for (int i = 0; i < expected.length; i++) assertEquals(expected[i], MudfootActivity.stepFor(i * 2), "value " + i * 2);
    }

    @Test
    void unknownOrOddValuesFallBackToTheDialogueHeuristics() {
        for (int v : new int[]{-1, 1, 3, 15, 29, 31, 32, 99}) assertNull(MudfootActivity.stepFor(v), "value " + v);
    }

    @Test
    void mudfootIsSpokenToWhereTheStageSaysAndFollowingWithTheSpearSkipsIt() {
        assertEquals(MudfootActivity.RANGER_MUDFOOT, MudfootActivity.mudfootAt(14, false));
        assertEquals(MudfootActivity.RANGER_MUDFOOT, MudfootActivity.mudfootAt(14, true));
        assertEquals(MudfootActivity.RANGER_MUDFOOT, MudfootActivity.mudfootAt(16, false));
        assertNull(MudfootActivity.mudfootAt(16, true));
        assertEquals(MudfootActivity.MAGE_MUDFOOT, MudfootActivity.mudfootAt(20, false));
        assertNull(MudfootActivity.mudfootAt(22, true));
        assertEquals(MudfootActivity.MAGE_MUDFOOT, MudfootActivity.mudfootAt(22, false));
        assertEquals(MudfootActivity.WARRIOR_MUDFOOT, MudfootActivity.mudfootAt(26, true));
        assertNull(MudfootActivity.mudfootAt(28, true));
        assertEquals(MudfootActivity.WARRIOR_MUDFOOT, MudfootActivity.mudfootAt(28, false));
        for (int v : new int[]{0, 8, 10, 12, 18, 24, 30, -1}) assertNull(MudfootActivity.mudfootAt(v, false), "value " + v);
    }

    @Test
    void followerVarpHoldsTheNpcIdInTheUpperBits() {
        assertTrue(MudfootActivity.followsWithSpear(NpcID.MBA_MUDFOOT_FOLLOWER_SPEAR << 16));
        assertFalse(MudfootActivity.followsWithSpear(NpcID.MBA_MUDFOOT_FOLLOWER << 16));
        assertFalse(MudfootActivity.followsWithSpear(-1));
    }

    @Test
    void everyStabComplaintIsRecognisedAndOtherLinesAreNot() {
        for (String line : new String[]{
                "Stupid human no listen. You need to have weapon that do stab.",
                "Stupid human no listen. You need to do stab, not slash.",
                "Stupid human no listen. You need to do stab, not crush.",
                "Human being stupid. You meant to be doing close up stabby hits."}) {
            assertTrue(MudfootActivity.stabComplaint(MudfootActivity.plain(line)), line);
        }
        assertFalse(MudfootActivity.stabComplaint(MudfootActivity.plain("You meant to do far away hits.")));
    }

    @Test
    void onlyWornItemsThatWeakenMagicComeOff() {
        List<Integer> off = MudfootActivity.negativeMagic(Map.of(1101, -4, 1067, -1, 1, 0, 2, 3));
        assertEquals(2, off.size());
        assertTrue(off.containsAll(List.of(1101, 1067)));
        assertTrue(MudfootActivity.negativeMagic(Map.of(1, 0, 2, 3)).isEmpty());
    }

    @Test
    void theOutlawCombatNpcsAreRecognisedById() {
        assertTrue(MudfootActivity.combatOutlaw(NpcID.MBA_OUTLAW_RANGED_COMBAT));
        assertTrue(MudfootActivity.combatOutlaw(NpcID.MBA_OUTLAW_MAGIC_COMBAT));
        assertTrue(MudfootActivity.combatOutlaw(NpcID.MBA_OUTLAW_MELEE_COMBAT));
        assertFalse(MudfootActivity.combatOutlaw(NpcID.MBA_OUTLAW_RANGED_VIS));
    }

    @Test
    void theDropToPickUpFollowsTheProgressNotTheDerivedStep() {
        assertEquals(java.util.Set.of(net.runelite.api.gameval.ItemID.SHORTBOW, net.runelite.api.gameval.ItemID.BRONZE_ARROW), MudfootActivity.dropFor(14));
        assertEquals(MudfootActivity.dropFor(14), MudfootActivity.dropFor(16));
        assertTrue(MudfootActivity.dropFor(20).contains(net.runelite.api.gameval.ItemID.AIRRUNE));
        assertEquals(MudfootActivity.dropFor(20), MudfootActivity.dropFor(22));
        assertTrue(MudfootActivity.dropFor(26).contains(net.runelite.api.gameval.ItemID.IRON_SCIMITAR));
        for (int v : new int[]{0, 8, 10, 12, 18, 24, 28, 30}) assertNull(MudfootActivity.dropFor(v), "value " + v);
    }
}
