package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.GearPlan;
import net.runelite.client.plugins.microbot.accountstarter.logic.Spot;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import org.junit.jupiter.api.Test;

class CombatAuditFixesTest {
    @Test
    void theFleePathParksOnceTheBankVisitBudgetIsSpent() {
        ApTask task = ApTask.values()[0];
        assertNull(CombatActivity.bankVisitsSpent(8, task, CombatActivity.OUT_OF_FOOD), "the eighth visit is still allowed");
        String why = CombatActivity.bankVisitsSpent(9, task, CombatActivity.OUT_OF_FOOD);
        assertNotNull(why);
        assertTrue(why.contains(task.name()) && why.contains(CombatActivity.OUT_OF_FOOD), why);
    }

    @Test
    void anEatIsProvedByTheFoodLeavingNotByHp() {
        // a same-tick hit can leave HP where it was: the count still drops
        assertTrue(CombatActivity.eaten(3, 2));
        assertFalse(CombatActivity.eaten(3, 3), "nothing eaten");
    }

    @Test
    void arrowsInTheBagDoNotFillTheQuiver() {
        assertTrue(CombatActivity.quiverEmpty(Map.of(GearPlan.TRAINING_BOW, 1)), "training bow, nothing worn");
        assertFalse(CombatActivity.quiverEmpty(Map.of(GearPlan.TRAINING_BOW, 1, GearPlan.TRAINING_ARROWS, 40)));
        assertTrue(CombatActivity.quiverEmpty(Map.of(GearPlan.TRAINING_BOW, 1, ItemID.BRONZE_ARROW, 40)),
                "the training bow cannot fire bronze arrows");
        assertFalse(CombatActivity.quiverEmpty(Map.of(ItemID.SHORTBOW, 1, ItemID.BRONZE_ARROW, 40)));
    }

    @Test
    void expectsLootSkipsWaitOnChickensAndCowsWhenNotBuryingOrPickingArrows() {
        Choices noBury = Choices.questOnly(); // bury = false
        Spot chickens = new Spot("Chickens", new WorldPoint(3230, 3295, 0), 8, Set.of("Chicken"), 1, 99, false, 1, 1);
        Spot goblins = new Spot("Goblins", new WorldPoint(3250, 3235, 0), 8, Set.of("Goblin"), 1, 99, false, 2, 1);
        assertFalse(CombatActivity.expectsLoot(noBury, Skill.ATTACK, false, chickens));
        assertTrue(CombatActivity.expectsLoot(noBury, Skill.RANGED, true, chickens));
        assertTrue(CombatActivity.expectsLoot(noBury, Skill.ATTACK, false, goblins));
    }
}
