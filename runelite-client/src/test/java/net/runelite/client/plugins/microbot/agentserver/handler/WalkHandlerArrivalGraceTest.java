package net.runelite.client.plugins.microbot.agentserver.handler;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class WalkHandlerArrivalGraceTest
{
	@Test
	public void walkerThatFinishesInsideTheGraceIsNotInterrupted() throws Exception
	{
		ExecutorService executor = Executors.newSingleThreadExecutor();
		try
		{
			boolean[] interrupted = {false};
			java.util.concurrent.Future<WalkerState> walk = executor.submit(() ->
			{
				try
				{
					Thread.sleep(200);
				}
				catch (InterruptedException e)
				{
					interrupted[0] = true;
					return WalkerState.EXIT;
				}
				return WalkerState.ARRIVED;
			});

			assertEquals(WalkerState.ARRIVED, WalkHandler.awaitWalkerAfterArrival(walk, 2_000));
			assertEquals(false, interrupted[0]);
		}
		finally
		{
			executor.shutdownNow();
		}
	}

	@Test
	public void walkerStillRunningAfterTheGraceIsCancelled() throws Exception
	{
		CompletableFuture<WalkerState> walk = new CompletableFuture<>();

		assertNull(WalkHandler.awaitWalkerAfterArrival(walk, 50));
		assertTrue(walk.isCancelled());
	}

	@Test(expected = java.util.concurrent.ExecutionException.class)
	public void walkerThatThrowsIsAFailureNotAnArrival() throws Exception
	{
		CompletableFuture<WalkerState> walk = new CompletableFuture<>();
		walk.completeExceptionally(new IllegalStateException("boom"));

		WalkHandler.awaitWalkerAfterArrival(walk, 50);
	}

	@Test
	public void walkerAnswerDecidesSuccessAndPositionOnlyWhenItWasCancelled()
	{
		assertTrue(WalkHandler.walkSucceeded(true, WalkerState.ARRIVED, false));
		assertFalse(WalkHandler.walkSucceeded(true, WalkerState.EXIT, false));
		assertFalse(WalkHandler.walkSucceeded(true, WalkerState.UNREACHABLE, false));
		assertTrue(WalkHandler.walkSucceeded(true, WalkerState.ARRIVED, true));
		assertFalse(WalkHandler.walkSucceeded(false, WalkerState.ARRIVED, false));
	}

	@Test
	public void serverShutdownDuringTheGraceCancelsTheWalker()
	{
		CompletableFuture<WalkerState> walk = new CompletableFuture<>();
		Thread.currentThread().interrupt();
		try
		{
			WalkHandler.awaitWalkerAfterArrival(walk, 2_000);
			org.junit.Assert.fail("expected InterruptedException");
		}
		catch (InterruptedException expected)
		{
			assertTrue(walk.isCancelled());
		}
		catch (java.util.concurrent.ExecutionException e)
		{
			org.junit.Assert.fail("unexpected " + e);
		}
		finally
		{
			Thread.interrupted();
		}
	}

	@Test
	public void graceNeverOutlastsTheRequestTimeout()
	{
		assertEquals(3_000, WalkHandler.arrivalGraceMs(10_000));
		assertEquals(1_000, WalkHandler.arrivalGraceMs(1_000));
		assertEquals(0, WalkHandler.arrivalGraceMs(-5));
	}

	@Test
	public void failedWalkSaysWhy()
	{
		assertEquals("Can't reach 1, 2: wall", WalkHandler.failureReason(WalkerState.UNREACHABLE, "Can't reach 1, 2: wall", "x"));
		assertEquals("not-logged-in", WalkHandler.failureReason(WalkerState.EXIT, "stale", "not-logged-in"));
		assertNull(WalkHandler.failureReason(WalkerState.EXIT, null, null));
	}
}
