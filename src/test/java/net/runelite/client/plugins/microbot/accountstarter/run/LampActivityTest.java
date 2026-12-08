package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import net.runelite.api.Skill;
import net.runelite.api.gameval.InterfaceID;
import org.junit.jupiter.api.Test;

class LampActivityTest {
    @Test
    void unlistedSkillsDoNotMapToMining() {
        assertEquals(-1, LampActivity.component(Skill.COOKING));
        assertEquals(-1, LampActivity.component(Skill.FIREMAKING));
    }

    @Test
    void listedSkillsMapToTheirOwnComponent() {
        assertEquals(InterfaceID.Xpreward.MINING, LampActivity.component(Skill.MINING));
        assertEquals(InterfaceID.Xpreward.FISHING, LampActivity.component(Skill.FISHING));
        assertNotEquals(LampActivity.component(Skill.MINING), LampActivity.component(Skill.ATTACK));
    }

    @Test
    void confirmationNamingTheSkillIsAnsweredYes() {
        assertEquals("Yes", LampActivity.confirmationAnswer("Are you sure you want to select Attack for this lamp?", "Attack"));
    }

    @Test
    void confirmationForAnotherSkillIsAnsweredNo() {
        assertEquals("No", LampActivity.confirmationAnswer("Are you sure you want to select Mining for this lamp?", "Attack"));
    }

    @Test
    void skillNamedOnlyInTheBodyTextStillCounts() {
        assertEquals("Yes", LampActivity.confirmationAnswer("Are you sure? You will gain 500 Attack experience.", "Attack"));
        assertEquals("No", LampActivity.confirmationAnswer("Are you sure? You will gain 500 Ranged experience.", "Attack"));
    }

    @Test
    void aConfirmationNamingNoSkillIsAccepted() {
        assertEquals("Yes", LampActivity.confirmationAnswer("Are you sure?", "Magic"));
        assertFalse(LampActivity.namesOtherSkill("Are you sure you want to use the lamp?", "Magic"));
    }

    @Test
    void onlyAnotherNamedSkillIsRefused() {
        assertTrue(LampActivity.namesOtherSkill("Gain 500 Prayer experience?", "Magic"));
        assertFalse(LampActivity.namesOtherSkill("Gain 500 Magic experience?", "Magic"));
        assertTrue(LampActivity.namesOtherSkill("Gain 500 Cooking experience?", "Magic"));
    }

    @Test
    void otherQuestionsAreLeftAlone() {
        assertNull(LampActivity.confirmationAnswer("null", "Attack"));
        assertNull(LampActivity.confirmationAnswer("Select an Option", "Attack"));
    }
}
