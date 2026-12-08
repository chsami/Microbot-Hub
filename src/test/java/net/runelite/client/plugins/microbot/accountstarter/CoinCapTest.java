package net.runelite.client.plugins.microbot.accountstarter;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.Need;
import net.runelite.client.plugins.microbot.accountstarter.logic.NeedResolver;
import net.runelite.client.plugins.microbot.accountstarter.logic.Needs;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.logic.Resolution;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoinCapTest {
    private static final PlannerTuning TUNING = new PlannerTuning(0, 3, 1000, 2000, 1.25, 0);

    private static AccountSnapshot.AccountSnapshotBuilder snap() {
        Progress p = new Progress(Collections.emptyMap(), Collections.emptyMap(), Collections.emptySet(), true, Collections.emptySet(), false);
        // a shortbow and no arrows: the arrows can only come from Lowe's shop
        return AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(p)
                .bank(Map.of(841, 1)).coins(500).shopsAllowed(true);
    }

    private static Decision plan(int budget) {
        Map<Skill, Integer> m = new EnumMap<>(Skill.class);
        m.put(Skill.RANGED, 20);
        return Planner.next(snap().build(), Choices.from(Preset.CUSTOM, m, true, true, true), PacingMode.SMART, new PlannerMemory(),
                TUNING, 0, new Random(1), false, budget, id -> 100, t -> 0);
    }

    @Test
    void zeroLimitClosesTheShop() {
        Decision d = plan(0);
        assertEquals(Kind.STOP, d.getKind());
        assertTrue(d.getReason().contains("arrows") && d.getReason().contains("spending limit 0"), d.getReason());
    }

    @Test
    void shopOpensWhenTheLimitCoversIt() {
        assertEquals(Kind.DO_TASK, plan(500).getKind());
    }

    @Test
    void geBuyNeedsTheBudget() {
        AccountSnapshot s = snap().shopsAllowed(false).coins(100000).build();
        Need arrows = Needs.forTask(ApTask.RANGED_5, s).get(1);
        assertEquals(Resolution.Kind.BUY, NeedResolver.resolve(arrows, s, true, 100000, id -> 1, 1.25).getKind());
        assertEquals(Resolution.Kind.PARK, NeedResolver.resolve(arrows, s, true, 0, id -> 1, 1.25).getKind());
    }
}
