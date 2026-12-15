package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import lombok.Value;
import lombok.experimental.Accessors;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankView;
import net.runelite.client.plugins.microbot.accountstarter.logic.Loadout;
import net.runelite.client.plugins.microbot.accountstarter.logic.LootRules;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;

/**
 * The hands of the kit: one-line delegates over the Rs2 statics it uses, so a test can stand in for the game.
 * The default is the live game; every delegate keeps the thread behaviour of the static it wraps.
 */
@Value
@Accessors(fluent = true)
public class Hands {
    public interface BankOps {
        boolean isOpen();
        /** Walks to and opens a bank (closing its first-time tutorial); LIVE only once its contents are read, else UNKNOWN. */
        BankView open();
        void close();
        boolean nearBank(int tiles);
        boolean noteMode();
        void itemMode();
        /** Deposits every inventory item {@link Kit#deposits} allows. */
        void depositUnwanted(Set<Integer> keep, boolean burying);
        default void depositItem(int id) { }
        void withdraw(int id, int quantity, boolean all);
        boolean wear(int id);
    }

    public interface BagOps {
        /** By stack quantity, never by slot count (Rs2Inventory.count counts slots). */
        int quantity(int id);
        boolean hasUnwanted(Set<Integer> keep, boolean burying);
        default boolean hasGaps() { return false; }
        default Map<Integer, Integer> bankableCarried(boolean burying) { return Map.of(); }
        boolean wield(int id);
        boolean unequip(int id);
        boolean wearing(int id);
        default boolean bury(int id) { return false; }
    }

    public interface Waits {
        /** True when the condition held before the timeout. */
        boolean until(BooleanSupplier done, int timeoutMs);
        void pause(int ms);
    }

    BankOps bank;
    BagOps bag;
    Waits waits;

    /** A bank that may be open but was not read is closed again: no caller may take the open UI for a read bank. */
    static BankView checked(BankOps bank, boolean verified) {
        if (verified) return BankView.LIVE;
        bank.close();
        return BankView.UNKNOWN;
    }

    public static Hands live() {
        return new Hands(new BankOps() {
            public boolean isOpen() { return Rs2Bank.isOpen(); }
            public BankView open() {
                boolean was = Rs2Bank.isOpen();
                int epoch = Rs2Bank.getBankLiveEpoch();
                if (!Kit.openBank()) {
                    Events.emit("bank_open", "source", "Hands", "view", BankView.UNKNOWN, "reason", "could not open");
                    return checked(this, false);
                }
                boolean verified = Global.sleepUntil(() -> Rs2Bank.verifyBankMirrorAfterOpen(was, epoch), 3000);
                Events.emit("bank_open", "source", "Hands", "view", verified ? BankView.LIVE : BankView.UNKNOWN);
                return checked(this, verified);
            }
            public void close() {
                boolean wasOpen = Rs2Bank.isOpen();
                Rs2Bank.closeBank();
                if (wasOpen) Events.emit("bank_close");
            }
            public boolean nearBank(int tiles) { return Rs2Bank.isNearBank(tiles); }
            public boolean noteMode() { return Rs2Bank.hasWithdrawAsNote(); }
            public void itemMode() { Rs2Bank.setWithdrawAsItem(); }
            public void depositUnwanted(Set<Integer> keep, boolean burying) { Rs2Bank.depositAll(Kit.depositable(keep, burying)); }
            public void depositItem(int id) { Rs2Bank.depositAll(id); }
            public void withdraw(int id, int quantity, boolean all) {
                if (all) Rs2Bank.withdrawAll(id);
                else if (quantity <= 1) Rs2Bank.withdrawOne(id);
                else Rs2Bank.withdrawX(id, quantity);
            }
            public boolean wear(int id) {
                boolean ok = Rs2Bank.wearItem(id);
                Events.emit("equip", "item", id, "via", "bank", "ok", ok);
                return ok;
            }
        }, new BagOps() {
            public int quantity(int id) { return Rs2Inventory.itemQuantity(id); }
            public boolean hasUnwanted(Set<Integer> keep, boolean burying) { return Rs2Inventory.items().anyMatch(Kit.depositable(keep, burying)); }
            public boolean hasGaps() {
                List<Rs2ItemModel> items = Rs2Inventory.items().collect(Collectors.toList());
                int count = items.size();
                return items.stream().anyMatch(i -> i.getSlot() >= count);
            }
            public Map<Integer, Integer> bankableCarried(boolean burying) {
                Map<Integer, Integer> out = new LinkedHashMap<>();
                Rs2Inventory.items().filter(i -> !i.isNoted()).forEach(i -> {
                    int id = i.getId();
                    if (Loadout.NEVER_DEPOSIT.contains(id)) return;
                    if (burying && LootRules.BONES.contains(id)) return;
                    out.merge(id, i.getQuantity(), Integer::sum);
                });
                return out;
            }
            public boolean wield(int id) {
                boolean ok = Rs2Inventory.wield(id);
                Events.emit("equip", "item", id, "via", "inventory", "ok", ok);
                return ok;
            }
            public boolean unequip(int id) { return Rs2Equipment.unEquip(id); }
            public boolean wearing(int id) { return Rs2Equipment.isWearing(id); }
            public boolean bury(int id) { return Rs2Inventory.interact(id, "Bury"); }
        }, new Waits() {
            public boolean until(BooleanSupplier done, int timeoutMs) { return Global.sleepUntil(done, timeoutMs); }
            public void pause(int ms) { Global.sleep(ms); }
        });
    }
}
