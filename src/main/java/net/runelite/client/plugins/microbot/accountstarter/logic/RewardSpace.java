package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.RewardItem;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;

public final class RewardSpace {
    // only the stackables Jon hands out: extend if rewards change
    private static final Set<Integer> STACKABLE = Set.of(995, 554, 555, 556, 557, 558, 559, 560, 561, 562, 563, 564, 565, 566, 882, 884, 313);

    private RewardSpace() {
    }

    public static Set<Integer> itemIds(List<ApTask> tasks) {
        return tasks.stream().flatMap(t -> t.f2pRewards().stream()).map(RewardItem::getItemId).collect(Collectors.toSet());
    }

    public static Set<Integer> toBank(List<ApTask> tasks, Set<Integer> usedLater) {
        Set<Integer> out = new HashSet<>(itemIds(tasks));
        out.removeAll(usedLater);
        return out;
    }

    /** Slots to free before claiming: Jon gives rewards in parts, so never more than the bag can hold beside what stays in it. */
    public static int freeTarget(int slotsNeeded, int slotsHeldForGood) {
        return Math.max(0, Math.min(slotsNeeded, 28 - slotsHeldForGood));
    }

    /**
     * Jon also hands out finished paths' rewards (no item data kept here, so one slot each is the least they take),
     * and the bag can be full of things that only fit once something is banked.
     */
    public static int slotsNeeded(List<ApTask> unclaimed, Map<Integer, Integer> inventory, Map<ApPath, TaskState> paths) {
        return slotsNeeded(unclaimed, inventory) + (int) paths.values().stream().filter(st -> st == TaskState.DONE_UNCLAIMED).count();
    }

    /** Members rewards still to take, only counted where they can be claimed (members world and membership). */
    public static int membersPending(AccountSnapshot s) {
        if (!s.isMembersWorld() || !s.isMembers() || s.isMembersBlocked() || s.getProgress() == null) return 0;
        Progress p = s.getProgress();
        return (int) (Arrays.stream(ApTask.values()).filter(p::membersLeft).count()
                + Arrays.stream(ApPath.values()).filter(p::membersLeft).count());
    }

    /** One slot each is the least a members reward takes (item lists are unverified). */
    public static int slotsNeeded(List<ApTask> unclaimed, Map<Integer, Integer> inventory, Map<ApPath, TaskState> paths,
                                  int membersPending) {
        return slotsNeeded(unclaimed, inventory, paths) + membersPending;
    }

    /** After Jon said there is no space, a bank trip must free strictly more than the bag already has, or it deposits nothing. */
    public static int bankTarget(int slotsWanted, int emptyNow, boolean jonSaidNoSpace, int slotsHeldForGood) {
        return freeTarget(jonSaidNoSpace ? Math.max(slotsWanted, emptyNow + 1) : slotsWanted, slotsHeldForGood);
    }

    public static int slotsNeeded(List<ApTask> unclaimed, Map<Integer, Integer> inventory) {
        Set<Integer> stacks = new HashSet<>();
        int slots = 0;
        for (ApTask task : unclaimed) {
            for (RewardItem item : task.f2pRewards()) {
                if (!STACKABLE.contains(item.getItemId())) {
                    slots += item.getQuantity();
                } else if (!inventory.containsKey(item.getItemId()) && stacks.add(item.getItemId())) {
                    slots++;
                }
            }
        }
        return slots;
    }
}
