package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.Set;
import java.util.function.BooleanSupplier;
import lombok.Value;
import lombok.experimental.Accessors;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankView;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;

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
        void withdraw(int id, int quantity, boolean all);
        boolean wear(int id);
    }

    public interface BagOps {
        /** By stack quantity, never by slot count (Rs2Inventory.count counts slots). */
        int quantity(int id);
        boolean hasUnwanted(Set<Integer> keep, boolean burying);
        boolean wield(int id);
        boolean unequip(int id);
        boolean wearing(int id);
    }

    public interface Waits {
        /** True when the condition held before the timeout. */
        boolean until(BooleanSupplier done, int timeoutMs);
        void pause(int ms);
    }

    BankOps bank;
    BagOps bag;
    Waits waits;

    public static Hands live() {
        return new Hands(new BankOps() {
            public boolean isOpen() { return Rs2Bank.isOpen(); }
            public BankView open() {
                boolean was = Rs2Bank.isOpen();
                int epoch = Rs2Bank.getBankLiveEpoch();
                if (!Kit.openBank()) return BankView.UNKNOWN;
                return Global.sleepUntil(() -> Rs2Bank.verifyBankMirrorAfterOpen(was, epoch), 3000) ? BankView.LIVE : BankView.UNKNOWN;
            }
            public void close() { Rs2Bank.closeBank(); }
            public boolean nearBank(int tiles) { return Rs2Bank.isNearBank(tiles); }
            public boolean noteMode() { return Rs2Bank.hasWithdrawAsNote(); }
            public void itemMode() { Rs2Bank.setWithdrawAsItem(); }
            public void depositUnwanted(Set<Integer> keep, boolean burying) { Rs2Bank.depositAll(Kit.depositable(keep, burying)); }
            public void withdraw(int id, int quantity, boolean all) {
                if (all) Rs2Bank.withdrawAll(id);
                else if (quantity <= 1) Rs2Bank.withdrawOne(id);
                else Rs2Bank.withdrawX(id, quantity);
            }
            public boolean wear(int id) { return Rs2Bank.wearItem(id); }
        }, new BagOps() {
            public int quantity(int id) { return Rs2Inventory.itemQuantity(id); }
            public boolean hasUnwanted(Set<Integer> keep, boolean burying) { return Rs2Inventory.items().anyMatch(Kit.depositable(keep, burying)); }
            public boolean wield(int id) { return Rs2Inventory.wield(id); }
            public boolean unequip(int id) { return Rs2Equipment.unEquip(id); }
            public boolean wearing(int id) { return Rs2Equipment.isWearing(id); }
        }, new Waits() {
            public boolean until(BooleanSupplier done, int timeoutMs) { return Global.sleepUntil(done, timeoutMs); }
            public void pause(int ms) { Global.sleep(ms); }
        });
    }
}
