package net.runelite.client.plugins.microbot.accountstarter;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision;
import net.runelite.client.plugins.microbot.accountstarter.logic.Decision.Kind;
import net.runelite.client.plugins.microbot.accountstarter.logic.PacingMode;
import net.runelite.client.plugins.microbot.accountstarter.logic.Planner;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerMemory;
import net.runelite.client.plugins.microbot.accountstarter.logic.PlannerTuning;
import net.runelite.client.plugins.microbot.accountstarter.logic.Preset;
import net.runelite.client.plugins.microbot.accountstarter.logic.Progress;
import net.runelite.client.plugins.microbot.accountstarter.logic.RewardSpace;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MembersRewardsTest {
    private static final PlannerTuning TUNING = new PlannerTuning(0, 3, 1000, 2000, 1.25, 0);

    private static final Set<ApTask> ATTACK = Arrays.stream(ApTask.values()).filter(t -> t.skill() == Skill.ATTACK)
            .collect(Collectors.toSet());

    private static Choices attackOnly() {
        Map<Skill, Integer> m = new EnumMap<>(Skill.class);
        m.put(Skill.ATTACK, 20);
        return Choices.from(Preset.CUSTOM, m, true, true, true);
    }

    private static AccountSnapshot attackDone(boolean membersWorld, boolean member, Set<ApTask> membersClaimed) {
        Map<ApTask, TaskState> tasks = new EnumMap<>(ApTask.class);
        ATTACK.forEach(t -> tasks.put(t, TaskState.CLAIMED));
        Progress p = new Progress(tasks, Collections.emptyMap(), Collections.emptySet(), true, Collections.emptySet(), false,
                membersClaimed, Collections.emptySet());
        return AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(p)
                .membersWorld(membersWorld).members(member).build();
    }

    private static Decision next(AccountSnapshot s) {
        return Planner.next(s, attackOnly(), PacingMode.SMART, new PlannerMemory(), TUNING, 0, new Random(1), false, 0, id -> 0, t -> 0);
    }

    @Test
    void memberOnMembersWorldClaimsMembersRewards() {
        assertEquals(Kind.CLAIM_AT_JON, next(attackDone(true, true, Collections.emptySet())).getKind());
    }

    @Test
    void freeWorldNeverBlocksDone() {
        for (boolean[] c : new boolean[][] {{false, false}, {false, true}, {true, false}}) {
            Decision d = next(attackDone(c[0], c[1], Collections.emptySet()));
            assertEquals(Kind.DONE, d.getKind());
            assertTrue(d.getReason().contains("members rewards"));
        }
    }

    @Test
    void membersClaimedIsDone() {
        assertEquals(Kind.DONE, next(attackDone(true, true, ATTACK)).getKind());
    }

    @Test
    void oneSlotPerPendingMembersReward() {
        AccountSnapshot s = attackDone(true, true, Collections.emptySet());
        assertEquals(ATTACK.size(), RewardSpace.membersPending(s));
        assertEquals(0, RewardSpace.membersPending(attackDone(false, true, Collections.emptySet())));
        assertEquals(RewardSpace.slotsNeeded(Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap()) + 3,
                RewardSpace.slotsNeeded(Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap(), 3));
    }

    @Test
    void voucherGoneAndCombatClaimedIsDoneEvenWithOptionsLeft() {
        Map<ApTask, TaskState> tasks = new EnumMap<>(ApTask.class);
        Arrays.stream(ApTask.values()).forEach(t -> tasks.put(t, TaskState.CLAIMED));
        Map<ApPath, TaskState> paths = new EnumMap<>(ApPath.class);
        Arrays.stream(ApPath.values()).forEach(p -> paths.put(p, TaskState.CLAIMED));
        Progress p = new Progress(tasks, paths, EnumSet.of(VoucherReward.CLERK), true, Collections.emptySet(), false);
        Choices all = Choices.from(Preset.EVERYTHING, Collections.emptyMap(), true, true, true);
        AccountSnapshot gone = AccountSnapshot.builder().loggedIn(true).bankKnown(true).starterKitClaimed(true).progress(p).build();
        assertEquals(Kind.DONE, Planner.next(gone, all, PacingMode.SMART, new PlannerMemory(), TUNING, 0, new Random(1), false, 0,
                id -> 0, t -> 0).getKind());
        AccountSnapshot carried = gone.toBuilder().inventory(Map.of(ApTask.VOUCHER_ID, 1)).build();
        assertEquals(Kind.REDEEM_VOUCHER, Planner.next(carried, all, PacingMode.SMART, new PlannerMemory(), TUNING, 0,
                new Random(1), false, 0, id -> 0, t -> 0).getKind());
    }
}
