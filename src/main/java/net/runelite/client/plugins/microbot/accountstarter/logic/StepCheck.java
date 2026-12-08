package net.runelite.client.plugins.microbot.accountstarter.logic;

import net.runelite.client.plugins.microbot.accountstarter.model.ApTask;
import net.runelite.client.plugins.microbot.accountstarter.model.TaskState;

/** Did a non-task step that reported success change what it should have? */
public final class StepCheck {
    private StepCheck() {}

    /** Null when the expected change is seen (or the step has none to check); otherwise "expected X; observed Y". */
    public static String mismatch(Decision d, AccountSnapshot before, AccountSnapshot after) {
        if (d == null || before == null || after == null || before.getProgress() == null || after.getProgress() == null) return null;
        switch (d.getKind()) {
            case CLAIM_AT_JON: {
                long b = unclaimed(before), a = unclaimed(after);
                int mb = before.getProgress().getMembersClaimed().size() + before.getProgress().getPathsMembersClaimed().size();
                int ma = after.getProgress().getMembersClaimed().size() + after.getProgress().getPathsMembersClaimed().size();
                boolean rejoined = !before.getProgress().isParticipating() && after.getProgress().isParticipating();
                return a < b || ma > mb || rejoined ? null : "expected unclaimed tasks to drop, members claims to rise or the account to rejoin; observed unclaimed " + b + " -> " + a
                        + ", members claims " + mb + " -> " + ma;
            }
            case STARTER_KIT:
                return after.isStarterKitClaimed() ? null : "expected the starter kit claimed; observed it still unclaimed";
            case USE_LAMP: {
                int b = before.owned(ApTask.LAMP_ID) + before.owned(ApTask.QUEST_LAMP_ID);
                int a = after.owned(ApTask.LAMP_ID) + after.owned(ApTask.QUEST_LAMP_ID);
                return a < b ? null : "expected a lamp used up; observed lamps " + b + " -> " + a;
            }
            case REDEEM_VOUCHER:
                return d.getVoucher() == null || after.getProgress().getVoucherClaimed().contains(d.getVoucher()) ? null
                        : "expected the " + d.getVoucher() + " voucher flag set; observed it still unset";
            default:
                return null;
        }
    }

    /** A Jon claim that was due only to members rewards and raised no members claim: Jon will not give them this session. */
    public static boolean membersOnlyNoRise(AccountSnapshot before, AccountSnapshot after) {
        if (before == null || after == null || before.getProgress() == null || after.getProgress() == null) return false;
        return unclaimed(before) == 0 && before.getProgress().isParticipating() && membersClaims(after) <= membersClaims(before);
    }

    public static int membersClaims(AccountSnapshot s) {
        return s.getProgress().getMembersClaimed().size() + s.getProgress().getPathsMembersClaimed().size();
    }

    private static long unclaimed(AccountSnapshot s) {
        return s.getProgress().getTasks().values().stream().filter(t -> t == TaskState.DONE_UNCLAIMED).count()
                + s.getProgress().getPaths().values().stream().filter(t -> t == TaskState.DONE_UNCLAIMED).count();
    }
}
