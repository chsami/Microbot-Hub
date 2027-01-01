package net.runelite.client.plugins.microbot.actionreplay;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(10)
class ActionReplayHoldStepTest
{
	@AfterEach
	void clearInterrupt()
	{
		Thread.interrupted();
	}

	@Test
	void readyStepRunsWithoutWaiting()
	{
		AtomicInteger loginChecks = new AtomicInteger();

		assertTrue(ActionReplayScript.holdStep(() -> false, () -> false,
			() -> loginChecks.incrementAndGet() > 0, System.nanoTime()));
		assertEquals(1, loginChecks.get());
	}

	@Test
	void loggedOutStepWaitsAndThenRuns()
	{
		AtomicInteger loginChecks = new AtomicInteger();

		assertTrue(ActionReplayScript.holdStep(() -> false, () -> false,
			() -> loginChecks.incrementAndGet() >= 3, System.nanoTime()));
		assertEquals(3, loginChecks.get());
	}

	@Test
	void pausedStepWaitsAndThenChecksLogin()
	{
		AtomicInteger pauseChecks = new AtomicInteger();
		AtomicInteger loginChecks = new AtomicInteger();

		assertTrue(ActionReplayScript.holdStep(() -> false,
			() -> pauseChecks.incrementAndGet() < 3,
			() -> loginChecks.incrementAndGet() > 0, System.nanoTime()));
		assertEquals(3, pauseChecks.get());
		assertEquals(1, loginChecks.get());
	}

	@Test
	void pauseThatStartsDuringLoginWaitKeepsHolding()
	{
		AtomicInteger pauseChecks = new AtomicInteger();
		AtomicInteger loginChecks = new AtomicInteger();

		assertTrue(ActionReplayScript.holdStep(() -> false,
			() -> pauseChecks.incrementAndGet() == 2,
			() -> loginChecks.incrementAndGet() >= 2, System.nanoTime()));
		assertEquals(3, pauseChecks.get());
	}

	@Test
	void recordedDelayIsWaitedInFull()
	{
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(300);

		assertTrue(ActionReplayScript.holdStep(() -> false, () -> false, () -> true, deadline));
		assertTrue(System.nanoTime() - deadline >= 0);
	}

	@Test
	void stopWhileHeldDoesNotRunTheStep()
	{
		AtomicInteger abortChecks = new AtomicInteger();

		assertFalse(ActionReplayScript.holdStep(() -> abortChecks.incrementAndGet() >= 2,
			() -> true, () -> true, System.nanoTime()));
	}

	@Test
	void interruptWhileHeldEndsTheWaitAndKeepsTheFlag()
	{
		assertFalse(ActionReplayScript.holdStep(() -> false, () ->
		{
			Thread.currentThread().interrupt();
			return true;
		}, () -> true, System.nanoTime()));
		assertTrue(Thread.currentThread().isInterrupted());
	}
}
