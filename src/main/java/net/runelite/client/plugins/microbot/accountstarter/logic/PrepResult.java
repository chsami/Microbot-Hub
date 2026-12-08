package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Value;
import net.runelite.client.plugins.microbot.accountstarter.run.Outcome;

/** What one bank session came to, read from the inventory and equipment afterwards, never from the clicks. */
@Value
public class PrepResult {
    public enum Status {
        /** Every need has its minimum, wanted gear and extras are carried or worn. A top-up shortfall is only a note. */
        READY,
        /** The minimums hold but gear or an extra the bank has did not come out. Not complete. */
        PARTIAL,
        /** A need is below its minimum although more is owned or there is nothing to take. Not complete. */
        SHORT,
        /** The bank did not open, or its contents were not read: nothing was decided from it. */
        BANK_UNKNOWN
    }

    Status status;
    /** Need label -> how much of its minimum is still missing. */
    Map<String, Integer> shortBy;
    /** Need labels whose full amount is not carried although the minimum is: tried once, not retried. */
    List<String> topUpShort;
    String reason;

    public static PrepResult bankUnknown(String reason) {
        return new PrepResult(Status.BANK_UNKNOWN, Map.of(), List.of(), reason);
    }

    /**
     * @param before the snapshot with the bank open (LIVE), before any deposit or withdrawal
     * @param after the snapshot once the bank is shut
     */
    public static PrepResult assess(Loadout l, AccountSnapshot before, AccountSnapshot after) {
        Map<String, Integer> shortBy = new LinkedHashMap<>();
        List<String> topUp = new java.util.ArrayList<>();
        for (Need n : l.getNeeds()) {
            int owned = n.getAnyOf().stream().mapToInt(before::owned).sum();
            int carried = BankPlan.carried(n, after);
            int floor = Math.min(n.getMinimum(), owned);
            if (carried < floor) shortBy.put(n.getLabel(), floor - carried);
            else if (carried < Math.min(n.getQuantity(), owned)) topUp.add(n.getLabel());
        }
        List<String> gone = new java.util.ArrayList<>();
        for (int id : l.getPicks()) {
            if (before.getBank().getOrDefault(id, 0) > 0 && !after.getInventory().containsKey(id) && !after.getEquipment().containsKey(id)) {
                gone.add("item " + id);
            }
        }
        BankPlan.extrasMissing(l.getExtras(), after.getInventory()).keySet().stream()
                .filter(id -> before.getBank().getOrDefault(id, 0) > 0).forEach(id -> gone.add("item " + id));
        if (!shortBy.isEmpty()) {
            return new PrepResult(Status.SHORT, shortBy, topUp, "kit short: " + shortBy);
        }
        if (!gone.isEmpty()) {
            return new PrepResult(Status.PARTIAL, shortBy, topUp, "did not come out of the bank: " + gone);
        }
        return new PrepResult(Status.READY, shortBy, topUp, topUp.isEmpty() ? "kit sorted" : "kit sorted, top-up short: " + topUp);
    }

    /** READY continues (the next call confirms the kit); PARTIAL and BANK_UNKNOWN are failed attempts; SHORT is a missing supply. */
    public Outcome toOutcome() {
        switch (status) {
            case READY: return Outcome.cont();
            case SHORT: return Outcome.missing(reason);
            default: return Outcome.interactionFailed(reason);
        }
    }
}
