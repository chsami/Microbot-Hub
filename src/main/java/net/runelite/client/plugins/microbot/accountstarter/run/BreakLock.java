package net.runelite.client.plugins.microbot.accountstarter.run;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;

/**
 * Account Starter's hold on the break handler's one global lock. It takes the lock only when nobody holds it and
 * releases only what it took: a lock another script set stays on through our unlocks.
 * <p>
 * shortcut: ownership is a per-classloader flag, so a run in a hot-swapped jar cannot tell its lock from ours; end()
 * retires this copy so a straggling thread can neither take nor release afterwards, but true cross-reload ownership
 * needs a token API in BreakHandlerScript (shared client infrastructure), upgrade when that exists.
 */
public final class BreakLock {
    private static final BreakLock LIVE = new BreakLock(BreakHandlerScript::isLockState, BreakHandlerScript::setLockState);

    private final BooleanSupplier isOn;
    private final Consumer<Boolean> set;
    private boolean held;
    /** After end(): this run is over, so lock and unlock from its leftover threads do nothing until the next begin(). */
    private boolean ended;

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

    /** The run's shutdown: releases our hold before returning and ignores this copy's lock/unlock from then on. */
    public static void end() {
        LIVE.finish();
    }

    synchronized boolean start() {
        release();
        ended = false;
        return isOn.getAsBoolean();
    }

    synchronized void take() {
        if (ended || held || isOn.getAsBoolean()) return;
        set.accept(true);
        held = true;
    }

    /** Clears the global lock only while it is still on and we are the ones who set it. */
    synchronized void release() {
        if (!held) return;
        held = false;
        if (isOn.getAsBoolean()) set.accept(false);
    }

    synchronized void finish() {
        release();
        ended = true;
    }
}
