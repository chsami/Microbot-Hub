package net.runelite.client.plugins.microbot.accountstarter.logic;

import lombok.Value;
import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;

import java.util.Map;
import java.util.Set;

@Value
public class Progress {
    Map<ApTask, TaskState> tasks;
    Map<ApPath, TaskState> paths;
    Set<VoucherReward> voucherClaimed;
    boolean participating;
    /** Alternative paths the account has instead of the Combat path (selector varbit set). */
    Set<ApPath> altPathsActive;
    boolean ironman;
    /** Tasks whose members reward is claimed (p2p varbit set). */
    Set<ApTask> membersClaimed;
    Set<ApPath> pathsMembersClaimed;

    public Progress(Map<ApTask, TaskState> tasks, Map<ApPath, TaskState> paths, Set<VoucherReward> voucherClaimed,
                    boolean participating, Set<ApPath> altPathsActive, boolean ironman,
                    Set<ApTask> membersClaimed, Set<ApPath> pathsMembersClaimed) {
        this.tasks = tasks;
        this.paths = paths;
        this.voucherClaimed = voucherClaimed;
        this.participating = participating;
        this.altPathsActive = altPathsActive;
        this.ironman = ironman;
        this.membersClaimed = membersClaimed;
        this.pathsMembersClaimed = pathsMembersClaimed;
    }

    public Progress(Map<ApTask, TaskState> tasks, Map<ApPath, TaskState> paths, Set<VoucherReward> voucherClaimed,
                    boolean participating, Set<ApPath> altPathsActive, boolean ironman) {
        this(tasks, paths, voucherClaimed, participating, altPathsActive, ironman, Set.of(), Set.of());
    }

    /** The task is done (claimed or not on the F2P side) but its members reward is still to take. */
    public boolean membersLeft(ApTask t) {
        return of(t) != TaskState.NOT_DONE && !membersClaimed.contains(t);
    }

    public boolean membersLeft(ApPath p) {
        return paths.getOrDefault(p, TaskState.NOT_DONE) != TaskState.NOT_DONE && !pathsMembersClaimed.contains(p);
    }

    public Set<ApPath> altPathsActive() {
        return altPathsActive;
    }

    public boolean isAltPaths() {
        return !altPathsActive.isEmpty();
    }

    public TaskState of(ApTask task) {
        return tasks.getOrDefault(task, TaskState.NOT_DONE);
    }
}
