package net.runelite.client.plugins.microbot;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ScriptStatusAfterStopTest
{
	private static final class StatusScript extends Script
	{
		ScheduledFuture<?> loop(Runnable pass)
		{
			return scheduledExecutorService.scheduleWithFixedDelay(pass, 0, 1, TimeUnit.MINUTES);
		}

		void startMain()
		{
			mainScheduledFuture = scheduledExecutorService.scheduleWithFixedDelay(() -> { }, 0, 1, TimeUnit.MINUTES);
		}
	}

	private final String before = Microbot.status;
	private final StatusScript script = new StatusScript();
	private final CountDownLatch running = new CountDownLatch(1);
	private final CountDownLatch release = new CountDownLatch(1);

	@Before
	public void setUp() throws Exception
	{
		ScriptPauseController.setPaused(false).get(2, TimeUnit.SECONDS);
	}

	@After
	public void tearDown()
	{
		release.countDown();
		script.scheduledExecutorService.shutdownNow();
		Microbot.status = before;
	}

	@Test
	public void aPassStillRunningAtStopDoesNotLeaveItsStatus() throws Exception
	{
		cancelMidPass(script.loop(this::pass));
		assertEquals("IDLE", Microbot.status);
	}

	@Test
	public void cancellingAHelperTaskKeepsTheRunningScriptsStatus() throws Exception
	{
		script.startMain();
		cancelMidPass(script.loop(this::pass));
		assertEquals("Chopping", Microbot.status);
	}

	@Test
	public void aLoopThatDiesByAnExceptionDoesNotLeaveItsStatus() throws Exception
	{
		ScheduledFuture<?> loop = script.loop(() ->
		{
			Microbot.status = "Chopping";
			throw new IllegalStateException("boom");
		});
		awaitIdle(loop);
		assertEquals("IDLE", Microbot.status);
	}

	@Test
	public void aFinishedOneShotKeepsTheStatusOfALoopStillGoing() throws Exception
	{
		script.startMain();
		Microbot.status = "Chopping";
		awaitIdle(script.scheduledExecutorService.schedule(() -> { }, 0, TimeUnit.MILLISECONDS));
		assertEquals("Chopping", Microbot.status);
	}

	private void awaitIdle(ScheduledFuture<?> task) throws Exception
	{
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while ((!task.isDone() || ((ScriptScheduledExecutor) script.scheduledExecutorService).getActiveCount() > 0)
			&& System.nanoTime() < deadline)
		{
			Thread.sleep(10);
		}
		assertTrue(task.isDone());
	}

	// a pass that swallows the stop's interrupt and writes its status late
	private void pass()
	{
		running.countDown();
		boolean done = false;
		while (!done)
		{
			try
			{
				done = release.await(5, TimeUnit.SECONDS);
			}
			catch (InterruptedException ignored)
			{
				// keep going
			}
		}
		Microbot.status = "Chopping";
	}

	private void cancelMidPass(ScheduledFuture<?> loop) throws Exception
	{
		assertTrue(running.await(5, TimeUnit.SECONDS));
		loop.cancel(true);
		release.countDown();
		// afterExecute runs before the worker goes idle
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (((ScriptScheduledExecutor) script.scheduledExecutorService).getActiveCount() > 0 && System.nanoTime() < deadline)
		{
			Thread.sleep(10);
		}
	}
}