package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import org.junit.jupiter.api.Test;

class AuditGatherFixesTest {

    @Test
    void anyCombatSkillTurnsAutoRetaliateOff() {
        for (Skill s : EnumSet.of(Skill.ATTACK, Skill.STRENGTH, Skill.DEFENCE, Skill.RANGED, Skill.MAGIC, Skill.HITPOINTS)) {
            assertTrue(Attackers.touchesCombat(Set.of(s)), s.name());
        }
        assertFalse(Attackers.touchesCombat(Set.of(Skill.MINING, Skill.PRAYER)));
        assertFalse(Attackers.touchesCombat(Set.of()));
    }

    @Test
    void anchorOutsideTheReachableSetIsNeverChosen() {
        List<WorldPoint> rocks = List.of(new WorldPoint(10, 10, 0), new WorldPoint(12, 10, 0), new WorldPoint(10, 12, 0), new WorldPoint(12, 12, 0));
        WorldPoint me = new WorldPoint(11, 11, 0);
        Set<WorldPoint> reach = Set.of(new WorldPoint(11, 10, 0));
        for (int seed = 0; seed < 20; seed++) {
            WorldPoint a = GatherActivity.bestAnchor(rocks, reach::contains, List.of(), me, new Random(seed));
            assertTrue(a == null || reach.contains(a));
            assertNotEquals(new WorldPoint(10, 11, 0), a);
        }
    }
}
