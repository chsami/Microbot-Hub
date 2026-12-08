package net.runelite.client.plugins.microbot.accountstarter.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.plugins.microbot.accountstarter.logic.ApPace;
import net.runelite.client.plugins.microbot.accountstarter.logic.BankView;
import net.runelite.client.plugins.microbot.accountstarter.logic.Choices;
import net.runelite.client.plugins.microbot.accountstarter.run.MudfootActivity.Step;
import org.junit.jupiter.api.Test;

/** The break lock is released only by whoever took it; a bank opened but not read, or left in note mode, is closed. */
class BreakLockTest {
    private final AtomicBoolean global = new AtomicBoolean();
    private final BreakLock lock = new BreakLock(global::get, global::set);

    @Test
    void ourLockIsTakenAndReleased() {
        assertFalse(lock.start());
        lock.take();
        assertTrue(global.get());
        lock.release();
        assertFalse(global.get());
    }

    @Test
    void anotherScriptsLockSurvivesOurUnlocks() {
        global.set(true);
        assertTrue(lock.start(), "held at start: another script's");
        lock.take();
        lock.release();
        assertTrue(global.get(), "we never took it, so we never release it");
        lock.release();
        assertTrue(global.get());
    }

    @Test
    void aStaleHoldIsDroppedByTheNextRun() {
        lock.take();
        assertFalse(lock.start(), "our own leftover hold is released, not read as foreign");
        assertFalse(global.get());
    }

    @Test
    void anEndedRunsStragglersNeitherTakeNorRelease() {
        lock.take();
        lock.finish();
        assertFalse(global.get(), "released before shutdown returns");
        global.set(true); // a newer run (another classloader's copy) holds it now
        lock.take();
        lock.release();
        assertTrue(global.get(), "the old copy's late unlock leaves it on");
        global.set(false);
        lock.take();
        assertFalse(global.get(), "the old copy no longer takes it");
        assertFalse(lock.start(), "a new run in this classloader starts clean");
        lock.take();
        assertTrue(global.get());
    }

    @Test
    void anUnreadBankIsClosedBeforeUnknown() {
        FakeHands fake = new FakeHands();
        fake.open = true;
        assertEquals(BankView.UNKNOWN, Hands.checked(fake.hands().bank(), false));
        assertFalse(fake.open);
        assertEquals(1, fake.closes);
        fake.open = true;
        assertEquals(BankView.LIVE, Hands.checked(fake.hands().bank(), true));
        assertTrue(fake.open);
    }

    @Test
    void mudfootClosesTheBankWhenItCannotLeaveNoteMode() {
        FakeHands fake = new FakeHands();
        fake.bank.putAll(Map.of(ItemID.STAFF_OF_AIR, 1, ItemID.MINDRUNE, 1000));
        fake.noteMode = true;
        fake.canSwitchMode = false;
        MudfootActivity m = new MudfootActivity(Choices.questOnly(), ApPace.draw(1L), new Random(1), true,
                Step.WARRIOR.ordinal(), step -> { }, fake.hands());
        m.loadKit(fake.snapshot());
        assertTrue(fake.open);
        assertEquals(Outcome.Cause.INTERACTION_FAILED, m.loadKit(fake.snapshot()).getCause());
        assertFalse(fake.open, "a failed withdraw-as-items leaves no bank open");
    }
}
