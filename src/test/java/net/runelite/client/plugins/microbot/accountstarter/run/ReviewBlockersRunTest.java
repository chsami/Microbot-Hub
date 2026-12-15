package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.JonReply;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import org.junit.jupiter.api.Test;

class ReviewBlockersRunTest {
    private static JonActivity jon() {
        return new JonActivity(Decision.Kind.CLAIM_AT_JON, List.of(), null, null, null, null, null, null, false, Set.of(), () -> 0);
    }

    // item 1
    @Test
    void everyStarterKitIsNeverDeposited() {
        for (int kit : ApTask.STARTER_KIT_IDS) {
            assertFalse(Kit.deposits(kit, false, Set.of(), false), "kit " + kit);
        }
    }

    @Test
    void whicheverKitIsCarriedIsTheOneToOpen() {
        for (int kit : ApTask.STARTER_KIT_IDS) {
            assertEquals(kit, JonActivity.carriedKit(id -> id == kit));
        }
        assertEquals(0, JonActivity.carriedKit(id -> false));
    }

    // item 2
    @Test
    void aPartialClaimIsProgressNotATrip() {
        JonActivity j = jon();
        for (int i = 0; i < 6; i++) {
            assertEquals(Outcome.Kind.CONTINUE, j.settle(JonReply.NEED_SPACE_PART_GIVEN).getKind(), "part " + i);
        }
    }

    @Test
    void aClaimThatGivesNothingStillParksAfterTwoTrips() {
        JonActivity j = jon();
        assertEquals(Outcome.Kind.CONTINUE, j.settle(JonReply.NEED_SPACE_NOTHING_GIVEN).getKind());
        assertEquals(Outcome.Kind.CONTINUE, j.settle(JonReply.NEED_SPACE_NOTHING_GIVEN).getKind());
        assertEquals(Outcome.Kind.PARKED, j.settle(JonReply.NEED_SPACE_NOTHING_GIVEN).getKind());
    }

    // item 5
    @Test
    void theMageStageAsksForTheBowAndTheWarriorStageForTheStaff() {
        assertEquals(List.of("Do you have any weapons I could have?", "Could I have a shortbow and some arrows?"),
                MudfootActivity.weaponOptions(MudfootActivity.Step.MAGE));
        assertEquals(List.of("Do you have any weapons I could have?", "Could I have a staff and some runes?"),
                MudfootActivity.weaponOptions(MudfootActivity.Step.WARRIOR));
    }

    // item 8
    @Test
    void anUnrelatedConfirmationIsNeverAccepted() {
        assertEquals("Close", LampActivity.preOpenAnswer("Are you sure you want to do that?", "Attack", false));
        // never click anything on a confirmation this activity did not open itself
        assertEquals("Close", LampActivity.preOpenAnswer("Are you sure you want to select Mining?", "Attack", false));
        assertEquals("No", LampActivity.preOpenAnswer("Are you sure you want to select Mining?", "Attack", true));
        assertEquals("Yes", LampActivity.preOpenAnswer("Are you sure you want to select Attack?", "Attack", true));
        assertNull(LampActivity.preOpenAnswer("Select an Option", "Attack", true));
    }

    // item 10
    @Test
    void theGameGetsTwentySecondsToMarkAnAction() {
        assertFalse(PathActionActivity.markWaitExpired(1_000, 1_000 + 20_000));
        assertTrue(PathActionActivity.markWaitExpired(1_000, 1_000 + 20_001));
    }
}
