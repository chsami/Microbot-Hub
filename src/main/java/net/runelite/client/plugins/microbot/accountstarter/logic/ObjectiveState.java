package net.runelite.client.plugins.microbot.accountstarter.logic;

import net.runelite.client.plugins.microbot.accountstarter.model.ApPath;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;
import net.runelite.client.plugins.microbot.accountstarter.model.VoucherReward;

public enum ObjectiveState {
    UNAVAILABLE, AVAILABLE, IN_PROGRESS, ACHIEVED_UNFLAGGED, REWARD_AVAILABLE, REWARD_CLAIMED, MEMBERS_REWARD_PENDING, COMPLETE;

    /** The Combat path is claimed but a voucher reward is still to take. */
    public static boolean voucherPending(Progress p) {
        return p.getPaths().getOrDefault(ApPath.COMBAT, TaskState.NOT_DONE) == TaskState.CLAIMED
                && p.getVoucherClaimed().size() < VoucherReward.values().length;
    }
}
