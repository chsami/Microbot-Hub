package net.runelite.client.plugins.microbot.accountstarter.logic;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.Value;
import net.runelite.api.gameval.ItemID;

/** The one bank session that turns a snapshot into the {@link Loadout}. Pure: the caller says whether a bank is at hand. */
@Value
public class BankPlan {
    /** Free slots below which loose loot alone is worth a bank trip. */
    public static final int JUNK_FULL = 4;
    /** Whole stacks are taken, never counted out: one is enough to fish or fletch with. */
    public static final Set<Integer> WHOLE_STACK = Set.of(ItemID.FISHING_BAIT, ItemID.FEATHER);

    @Value
    public static class Withdrawal {
        int id;
        int quantity;
        boolean all;
    }

    /** Needs that take something out of the bank. */
    List<Need> fromBank;
    /** Loose loot to put away. */
    boolean deposit;
    boolean pickInBank;
    boolean extraInBank;
    /** The bank is already open and holds gear that can go on now. */
    boolean wearAtOpenBank;
    /** In order: needs, then gear, then extras; sized from the bank the snapshot shows. */
    List<Withdrawal> withdraw;

    public boolean needed() {
        return deposit || pickInBank || extraInBank || !fromBank.isEmpty() || wearAtOpenBank;
    }

    /**
     * @param candidates the needs that are neither carried nor to be acquired elsewhere
     * @param settled labels of needs whose top-up already came up short once: only a missing minimum sends the kit back
     */
    public static BankPlan diff(Loadout l, List<Need> candidates, AccountSnapshot s, boolean bankOpen, boolean bankNear, Set<String> settled) {
        boolean atHand = bankOpen || bankNear;
        List<Need> fromBank = new ArrayList<>();
        for (Need n : candidates) {
            int owned = n.getAnyOf().stream().mapToInt(s::owned).sum();
            int carried = carried(n, s);
            // below the minimum the task cannot run; a top-up to the full amount waits until a bank is at hand,
            // so a restart mid-task does not teleport home for one fish (live 2026-12-08)
            boolean short_ = carried < Math.min(n.getMinimum(), owned);
            // only what the bank really holds is worth the trip: owned also counts noted stock, which cannot be withdrawn
            int banked = n.getAnyOf().stream().mapToInt(id -> s.getBank().getOrDefault(id, 0)).sum();
            boolean topUp = carried < Math.min(n.getQuantity(), carried + banked) && atHand && !settled.contains(n.getLabel());
            if ((!s.isBankKnown() && carried < n.getQuantity()) || short_ || topUp) fromBank.add(n);
        }
        boolean junk = s.getInventory().keySet().stream().anyMatch(id -> !l.getWanted().contains(id)) || !s.getNotedInventory().isEmpty();
        boolean deposit = junk && (atHand || s.getFreeSlots() < JUNK_FULL);
        boolean pickInBank = l.getPicks().stream().anyMatch(id -> !s.getInventory().containsKey(id) && !s.getEquipment().containsKey(id));
        boolean extraInBank = extrasMissing(l.getExtras(), s.getInventory()).keySet().stream().anyMatch(s.getBank()::containsKey);
        // a bank already open (Jon's claim) is used to put the gear on too, rather than shut and reopened
        boolean wearAtOpenBank = bankOpen
                && l.getPicks().stream().anyMatch(id -> s.getInventory().containsKey(id) && !s.getEquipment().containsKey(id));
        return new BankPlan(fromBank, deposit, pickInBank, extraInBank, wearAtOpenBank, withdrawals(l, fromBank, s));
    }

    private static List<Withdrawal> withdrawals(Loadout l, List<Need> fromBank, AccountSnapshot s) {
        List<Withdrawal> out = new ArrayList<>();
        // 1. Gear picks first: worn at the bank and replaced gear banked before supplies come out (no holes in the bag)
        for (int id : l.getPicks()) {
            if (!s.getInventory().containsKey(id) && !s.getEquipment().containsKey(id) && s.getBank().getOrDefault(id, 0) > 0) {
                out.add(new Withdrawal(id, 1, false));
            }
        }
        // 2. Tools and extras at the top of the bag
        extrasMissing(l.getExtras(), s.getInventory()).forEach((id, missing) -> {
            int banked = s.getBank().getOrDefault(id, 0);
            if (banked > 0) out.add(new Withdrawal(id, Math.min(missing, banked), WHOLE_STACK.contains(id)));
        });
        // 3. Non-food needs (tools, runes, arrows) before food so stackables stay grouped above food
        List<Withdrawal> food = new ArrayList<>();
        for (Need n : fromBank) {
            int missing = n.getQuantity() - carried(n, s);
            if (missing <= 0) continue;
            n.getAnyOf().stream().filter(id -> s.getBank().getOrDefault(id, 0) > 0).findFirst().ifPresent(id -> {
                Withdrawal w = new Withdrawal(id, Math.min(missing, s.getBank().get(id)), false);
                if (Needs.FOOD.contains(id)) food.add(w);
                else out.add(w);
            });
        }
        // 4. Food last so it fills contiguous slots cleanly
        out.addAll(food);
        return out;
    }

    public static Map<Integer, Integer> extrasMissing(List<Integer> extras, Map<Integer, Integer> inventory) {
        Map<Integer, Integer> out = new LinkedHashMap<>();
        extras.forEach(id -> out.merge(id, 1, Integer::sum));
        out.replaceAll((id, n) -> WHOLE_STACK.contains(id) ? (inventory.containsKey(id) ? 0 : 1) : n - inventory.getOrDefault(id, 0));
        out.values().removeIf(n -> n <= 0);
        return out;
    }

    static int carried(Need n, AccountSnapshot s) {
        return n.getAnyOf().stream().mapToInt(s::carried).sum();
    }
}
