package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;

public final class LoopRules {
    private LoopRules() {}

    public static Map<Skill, Integer> targets(Target attack, Target strength, Target defence, Target ranged, Target magic,
                                              GatherTarget fishing, GatherTarget woodcutting, GatherTarget mining) {
        Map<Skill, Integer> m = new EnumMap<>(Skill.class);
        m.put(Skill.ATTACK, attack.level());
        m.put(Skill.STRENGTH, strength.level());
        m.put(Skill.DEFENCE, defence.level());
        m.put(Skill.RANGED, ranged.level());
        m.put(Skill.MAGIC, magic.level());
        m.put(Skill.FISHING, fishing.level());
        m.put(Skill.WOODCUTTING, woodcutting.level());
        m.put(Skill.MINING, mining.level());
        return m;
    }

    public static final long PARK_RETRY_MS = 20 * 60_000L;
    public static final int PARK_RETRY_SPREAD_MS = 20 * 60_000;

    /** When a parked task is tried again: the outcome's own retry time, else 20-40 min; empty for UNAVAILABLE (never retried). */
    public static OptionalLong retryAtMs(Outcome o, long now, Random random) {
        if (o.getCause() == Outcome.Cause.UNAVAILABLE) return OptionalLong.empty();
        return OptionalLong.of(now + (o.getRetryAfterMs() > 0 ? o.getRetryAfterMs() : PARK_RETRY_MS + random.nextInt(PARK_RETRY_SPREAD_MS)));
    }

    public static Choices withoutParked(Choices c, Set<ApTask> parked) {
        if (parked.isEmpty()) return c;
        Set<ApTask> chosen = EnumSet.noneOf(ApTask.class);
        chosen.addAll(c.getChosen());
        chosen.removeAll(parked);
        return new Choices(Collections.unmodifiableSet(chosen), c.getProtectedSkills(), c.isBury(), c.isFires(), c.isCook());
    }

    /** Waits for Captain Harlan's cooldown per blocked task, so a wait can never go on forever. */
    public static final int MAX_HARLAN_WAITS = 2;

    public static boolean harlanWaitAllowed(Set<ApTask> blocked, Map<ApTask, Integer> waits) {
        return !blocked.isEmpty() && blocked.stream().allMatch(t -> waits.getOrDefault(t, 0) < MAX_HARLAN_WAITS);
    }

    public static String gaveUpFinish(String reason) {
        return "all tasks done; Mudfoot's Big Adventure was given up: " + reason;
    }

    /** A running Harlan wait holds only while the same tasks are still blocked by his cooldown and nothing else changed. */
    public static boolean harlanWaitValid(boolean participating, boolean questPending, Set<ApTask> waitedFor,
                                          Set<ApTask> blockedNow, boolean stillBlocksOnHarlan) {
        return participating && !questPending && waitedFor.equals(blockedNow) && stillBlocksOnHarlan;
    }

    /** A failed quest step is tried again in 3 to 6 minutes, or after the outcome's own wait (Harlan's cooldown) when it has one. */
    public static long questRetryDelayMs(long retryAfterMs, Random random) {
        long delay = 3 * 60_000L + random.nextInt(3 * 60_000 + 1);
        return retryAfterMs > 0 ? Math.max(delay, retryAfterMs + 5_000L + random.nextInt(30_000)) : delay;
    }

    public static int tilesTo(WorldPoint here, List<Spot> spots) {
        if (here == null || spots.isEmpty()) return 0;
        int best = Integer.MAX_VALUE;
        for (Spot s : spots) best = Math.min(best, here.distanceTo2D(s.getCenter()));
        return best;
    }

    /** Varbits and stats read 0 for a moment after every login. */
    public static final int SETTLE_TICKS = 3;

    public static boolean settled(int nowTick, int firstTick, AccountSnapshot s) {
        return firstTick >= 0 && nowTick - firstTick >= SETTLE_TICKS && !s.getLevels().isEmpty() && s.totalLevel() > 0;
    }

    public static String fingerprint(AccountSnapshot s) {
        return s.getProgress() + "|kit=" + s.isStarterKitClaimed() + "|lamp=" + s.owned(ApTask.LAMP_ID)
                + "|voucher=" + s.owned(ApTask.VOUCHER_ID) + "|quest=" + s.isMudfootToDo() + "|questLamps=" + s.carried(ApTask.QUEST_LAMP_ID)
                // opening one of two carried kits changes nothing else
                + "|free=" + s.getFreeSlots();
    }

    /** A task parked this often in one session stays parked, like an UNAVAILABLE one. */
    public static final int MAX_PARKS = 3;

    /** Parks so far after one more: starts over when the task has gained XP since its last park. */
    public static int parkCount(int parks, int xpAtLastPark, int xpNow) {
        return xpNow > xpAtLastPark ? 1 : parks + 1;
    }

    public static boolean repeatsWithoutProgress(Decision.Kind prevKind, String prevFingerprint, Decision.Kind kind,
                                                 String fingerprint) {
        return prevKind != null && prevKind == kind && fingerprint.equals(prevFingerprint);
    }

    public static List<Integer> gearPicks(ApTask task, AccountSnapshot s, Choices c) {
        List<Integer> out = new ArrayList<>();
        if (task.path() == ApPath.GATHERER) {
            GearPlan.bestToolToWield(task.skill(), s).ifPresent(out::add);
            return out;
        }
        Set<Skill> prot = c.getProtectedSkills();
        if (!prot.contains(task.skill()) && XpGuard.styleFor(task.skill(), prot).isPresent()) {
            GearPlan.bestWeapon(task.skill(), s).ifPresent(out::add);
        }
        out.addAll(GearPlan.bestArmour(s, task.skill()));
        return out;
    }

    /** Loading a region or hopping worlds: the game is briefly not LOGGED_IN but the session goes on. */
    public static boolean briefOutage(net.runelite.api.GameState g) {
        return g == net.runelite.api.GameState.LOADING || g == net.runelite.api.GameState.HOPPING
                || g == net.runelite.api.GameState.CONNECTION_LOST;
    }
}
