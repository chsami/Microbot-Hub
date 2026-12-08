package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;

/**
 * Account Starter's hold on the break handler's one global lock. It takes the lock only when nobody holds it and
 * releases only what it took: a lock another script set stays on through our unlocks.
 */
public final class BreakLock {
    private static final BreakLock LIVE = new BreakLock(BreakHandlerScript::isLockState, BreakHandlerScript::setLockState);

    private final BooleanSupplier isOn;
    private final Consumer<Boolean> set;
    private boolean held;

    BreakLock(BooleanSupplier isOn, Consumer<Boolean> set) {
        this.isOn = isOn;
        this.set = set;
    }

    /** A new run: drops any hold a previous run left behind; true when another script holds the lock. */
    public static boolean begin() {
        return LIVE.start();
    }

    public static void lock() {
        LIVE.take();
    }

    public static void unlock() {
        LIVE.release();
    }

    synchronized boolean start() {
        release();
        return isOn.getAsBoolean();
    }

    synchronized void take() {
        if (held || isOn.getAsBoolean()) return;
        set.accept(true);
        held = true;
    }

    synchronized void release() {
        if (!held) return;
        held = false;
        set.accept(false);
    }
}
