package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import net.runelite.client.plugins.microbot.accountstarter.logic.AccountSnapshot;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankView;

/**
 * The game as the kit's hands see it: a bag, worn items and a bank in memory. Actions land at once unless a fault says
 * otherwise, and every fault is something the live game does (a click ignored, a stack cut short, the bank closing).
 */
final class FakeHands {
    final Map<Integer, Integer> inv = new HashMap<>();
    final Map<Integer, Integer> notedInv = new HashMap<>();
    final Map<Integer, Integer> worn = new HashMap<>();
    final Map<Integer, Integer> bank = new HashMap<>();
    int slots = 28;
    boolean open;
    boolean noteMode;
    boolean bankRead;
    boolean near;
    boolean canSwitchMode = true;
    boolean openFails;
    boolean gaps;
    final Set<Integer> ignoreWithdraw = new HashSet<>();
    final Map<Integer, Integer> withdrawCap = new HashMap<>();
    final Set<Integer> wearFails = new HashSet<>();
    /** The bank closes by itself after this many withdrawals (-1 = never). */
    int closeAfterWithdrawals = -1;
    int opens;
    int closes;
    int withdrawals;
    int bankCalls;

    Hands hands() {
        return new Hands(new Hands.BankOps() {
            public boolean isOpen() { return open; }
            public BankView open() {
                bankCalls++;
                if (openFails) return BankView.UNKNOWN;
                if (!open) opens++;
                open = true;
                bankRead = true;
                return BankView.LIVE;
            }
            public void close() { if (open) closes++; open = false; }
            public boolean nearBank(int tiles) { return near; }
            public boolean noteMode() { return noteMode; }
            public void itemMode() { if (canSwitchMode) noteMode = false; }
            public void depositUnwanted(Set<Integer> keep, boolean burying) {
                if (!open) return;
                for (Integer id : new HashSet<>(inv.keySet())) {
                    if (Kit.deposits(id, false, keep, burying)) bank.merge(id, inv.remove(id), Integer::sum);
                }
                notedInv.forEach((id, n) -> bank.merge(id, n, Integer::sum));
                notedInv.clear();
            }
            public void depositItem(int id) {
                if (!open || !inv.containsKey(id)) return;
                bank.merge(id, inv.remove(id), Integer::sum);
                gaps = false;
            }
            public void withdraw(int id, int quantity, boolean all) {
                if (!open || ignoreWithdraw.contains(id)) return;
                withdrawals++;
                int have = bank.getOrDefault(id, 0);
                int take = all ? have : Math.min(quantity, have);
                take = Math.min(take, withdrawCap.getOrDefault(id, Integer.MAX_VALUE));
                if (!inv.containsKey(id) && inv.size() + notedInv.size() >= slots) take = 0;
                if (take > 0) {
                    bank.merge(id, -take, Integer::sum);
                    if (bank.get(id) == 0) bank.remove(id);
                    inv.merge(id, take, Integer::sum);
                }
                if (closeAfterWithdrawals >= 0 && withdrawals >= closeAfterWithdrawals) open = false;
            }
            public boolean wear(int id) {
                if (!open || wearFails.contains(id) || !inv.containsKey(id)) return false;
                worn.put(id, inv.remove(id));
                return true;
            }
        }, new Hands.BagOps() {
            public int quantity(int id) { return inv.getOrDefault(id, 0); }
            public boolean hasUnwanted(Set<Integer> keep, boolean burying) {
                return inv.keySet().stream().anyMatch(id -> Kit.deposits(id, false, keep, burying)) || !notedInv.isEmpty();
            }
            public boolean hasGaps() { return gaps; }
            public Map<Integer, Integer> bankableCarried(boolean burying) {
                Map<Integer, Integer> out = new java.util.LinkedHashMap<>();
                inv.forEach((id, qty) -> {
                    if (Kit.deposits(id, false, Set.of(), burying)) out.put(id, qty);
                });
                return out;
            }
            public boolean wield(int id) {
                if (!inv.containsKey(id)) return false;
                worn.put(id, inv.remove(id));
                return true;
            }
            public boolean unequip(int id) { return worn.containsKey(id) && inv.putIfAbsent(id, worn.remove(id)) == null; }
            public boolean wearing(int id) { return worn.containsKey(id); }
        }, new Hands.Waits() {
            public boolean until(BooleanSupplier done, int timeoutMs) { return done.getAsBoolean(); }
            public void pause(int ms) { }
        });
    }

    AccountSnapshot snapshot() {
        Map<Integer, Integer> all = new HashMap<>(inv);
        notedInv.forEach((id, n) -> all.merge(id, n, Integer::sum));
        BankView view = !bankRead ? BankView.UNKNOWN : open ? BankView.LIVE : BankView.REMEMBERED;
        return AccountSnapshot.builder().loggedIn(true).inventory(all).notedInventory(new HashMap<>(notedInv))
                .equipment(new HashMap<>(worn)).bank(bankRead ? new HashMap<>(bank) : new HashMap<>())
                .bankView(view).freeSlots(slots - inv.size() - notedInv.size()).build();
    }
}
