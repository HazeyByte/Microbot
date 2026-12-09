package net.runelite.client.plugins.microbot.util.walker;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class Rs2WalkerTakeoverResumeTest
{
	private static final WorldPoint ROUTE = new WorldPoint(2809, 3440, 0);
	private static final WorldPoint OTHER = new WorldPoint(3168, 3488, 0);

	@Test
	public void walkStoppedByTheUserResumesWhileItsRouteIsStillSet()
	{
		assertTrue(Rs2Walker.shouldResumeAfterTakeover(WalkerState.EXIT, ROUTE, ROUTE));
	}

	@Test
	public void walkThatWasNotStoppedByTheUserDoesNotResume()
	{
		assertFalse(Rs2Walker.shouldResumeAfterTakeover(WalkerState.EXIT, null, ROUTE));
	}

	@Test
	public void clearedOrReplacedRouteDoesNotResume()
	{
		assertFalse(Rs2Walker.shouldResumeAfterTakeover(WalkerState.EXIT, ROUTE, null));
		assertFalse(Rs2Walker.shouldResumeAfterTakeover(WalkerState.EXIT, ROUTE, OTHER));
	}

	@Test
	public void takeoverIsRecordedOnlyForTheWalksOwnRoute()
	{
		assertEquals(ROUTE, Rs2Walker.takeoverRouteFor(ROUTE, ROUTE));
		assertNull(Rs2Walker.takeoverRouteFor(ROUTE, OTHER));
		assertNull(Rs2Walker.takeoverRouteFor(ROUTE, null));
	}

	@Test
	public void bankedDirectWalkKeepsTheRouteWhenTheUserStoppedIt()
	{
		assertFalse(Rs2Walker.shouldClearRouteAfterDirectWalk(WalkerState.EXIT, true));
		assertTrue(Rs2Walker.shouldClearRouteAfterDirectWalk(WalkerState.EXIT, false));
		assertFalse(Rs2Walker.shouldClearRouteAfterDirectWalk(WalkerState.ARRIVED, false));
		assertFalse(Rs2Walker.shouldClearRouteAfterDirectWalk(WalkerState.MOVING, false));
	}

	@Test
	public void idleUserLetsTheWalkResume() throws Exception
	{
		assertTrue(Rs2Walker.awaitTakeoverEnd(() -> false, () -> ROUTE, ROUTE, 1_000));
	}

	@Test
	public void userStillActiveAfterTheLimitEndsTheWalk() throws Exception
	{
		assertFalse(Rs2Walker.awaitTakeoverEnd(() -> true, () -> ROUTE, ROUTE, 300));
	}

	@Test
	public void routeReplacedWhileWaitingEndsTheWalk() throws Exception
	{
		assertFalse(Rs2Walker.awaitTakeoverEnd(() -> true, () -> OTHER, ROUTE, 1_000));
	}

	@Test
	public void anotherWalkCanTakeTheLockWhileWaitingForTheUser() throws Exception
	{
		Field field = Rs2Walker.class.getDeclaredField("walkerLock");
		field.setAccessible(true);
		ReentrantLock lock = (ReentrantLock) field.get(null);
		AtomicBoolean otherWalkGotLock = new AtomicBoolean();
		lock.lock();
		try
		{
			boolean resume = Rs2Walker.awaitTakeoverEndReleasingLock(() ->
			{
				if (!otherWalkGotLock.get())
				{
					Thread other = new Thread(() ->
					{
						if (lock.tryLock())
						{
							otherWalkGotLock.set(true);
							lock.unlock();
						}
					});
					other.start();
					try
					{
						other.join();
					}
					catch (InterruptedException e)
					{
						Thread.currentThread().interrupt();
					}
				}
				return !otherWalkGotLock.get();
			}, () -> ROUTE, () -> false, ROUTE, 2_000);

			assertTrue(otherWalkGotLock.get());
			assertTrue(resume);
			assertTrue(lock.isHeldByCurrentThread());
		}
		finally
		{
			lock.unlock();
		}
	}

	@Test
	public void bankOrMapTheUserLeftOpenStopsTheResume() throws Exception
	{
		ReentrantLock lock = walkerLock();
		lock.lock();
		try
		{
			assertFalse(Rs2Walker.awaitTakeoverEndReleasingLock(() -> false, () -> ROUTE, () -> true, ROUTE, 1_000));
		}
		finally
		{
			lock.unlock();
		}
	}

	@Test
	public void routeReplacedBeforeTheLockCameBackDoesNotResume() throws Exception
	{
		ReentrantLock lock = walkerLock();
		lock.lock();
		try
		{
			// Unchanged while this walk waits without the lock; another walk replaced it before the lock came back.
			assertFalse(Rs2Walker.awaitTakeoverEndReleasingLock(() -> false,
					() -> lock.isHeldByCurrentThread() ? OTHER : ROUTE, () -> false, ROUTE, 1_000));
		}
		finally
		{
			lock.unlock();
		}
	}

	@Test
	public void anotherThreadNeverSeesThisWalksResume() throws Exception
	{
		ReentrantLock lock = walkerLock();
		AtomicInteger passes = new AtomicInteger();
		List<Boolean> flagWhileWaiting = new java.util.concurrent.CopyOnWriteArrayList<>();
		List<Boolean> flagDuringPass = new ArrayList<>();
		Rs2Walker.currentTarget = ROUTE;
		lock.lock();
		try
		{
			WalkerState state = Rs2Walker.walkResumingAfterTakeover(() ->
			{
				flagDuringPass.add(Rs2Walker.isResumingAfterTakeover());
				if (passes.incrementAndGet() <= 2)
				{
					Rs2Walker.humanCancelledTarget = ROUTE;
					return WalkerState.EXIT;
				}
				return WalkerState.ARRIVED;
			}, () ->
			{
				// Another thread's walk can take the lock during this wait; it must not see our resume.
				Thread other = new Thread(() -> flagWhileWaiting.add(Rs2Walker.isResumingAfterTakeover()));
				other.start();
				try
				{
					other.join();
				}
				catch (InterruptedException e)
				{
					Thread.currentThread().interrupt();
				}
				return false;
			}, () -> false);

			assertEquals(WalkerState.ARRIVED, state);
			assertEquals(List.of(false, true, true), flagDuringPass);
			assertFalse(flagWhileWaiting.isEmpty());
			assertFalse(flagWhileWaiting.contains(true));
		}
		finally
		{
			Rs2Walker.currentTarget = null;
			Rs2Walker.setResumingAfterTakeover(false);
			lock.unlock();
		}
	}

	@Test
	public void resumedWalkRemembersTheGoalHadARoute()
	{
		WorldPoint player = new WorldPoint(2805, 3440, 0);
		try (MockedStatic<Rs2Player> rs2Player = Mockito.mockStatic(Rs2Player.class))
		{
			rs2Player.when(Rs2Player::getWorldLocation).thenReturn(player);
			Rs2Walker.markWalkSessionStart(ROUTE);
			Rs2Walker.routeStateForTesting().requestedGoalRouted = true;

			Rs2Walker.setResumingAfterTakeover(true);
			Rs2Walker.markWalkSessionStart(ROUTE);
			assertTrue(Rs2Walker.routeStateForTesting().requestedGoalRouted);

			Rs2Walker.setResumingAfterTakeover(false);
			Rs2Walker.markWalkSessionStart(ROUTE);
			assertFalse(Rs2Walker.routeStateForTesting().requestedGoalRouted);
		}
		finally
		{
			Rs2Walker.setResumingAfterTakeover(false);
			Rs2Walker.resetWalkSessionState();
		}
	}

	@Test
	public void resumeForAnotherGoalStartsUnrouted()
	{
		try (MockedStatic<Rs2Player> rs2Player = Mockito.mockStatic(Rs2Player.class))
		{
			rs2Player.when(Rs2Player::getWorldLocation).thenReturn(ROUTE);
			Rs2Walker.markWalkSessionStart(ROUTE);
			Rs2Walker.routeStateForTesting().requestedGoalRouted = true;

			Rs2Walker.setResumingAfterTakeover(true);
			Rs2Walker.markWalkSessionStart(OTHER);
			assertFalse(Rs2Walker.routeStateForTesting().requestedGoalRouted);
		}
		finally
		{
			Rs2Walker.setResumingAfterTakeover(false);
			Rs2Walker.resetWalkSessionState();
		}
	}

	@Test
	public void bankPinPadCountsAsOpenAndIsNeverTypedInto()
	{
		try (MockedStatic<Rs2Bank> bank = Mockito.mockStatic(Rs2Bank.class);
			 MockedStatic<Rs2Widget> widgets = Mockito.mockStatic(Rs2Widget.class))
		{
			bank.when(Rs2Bank::isBankPinWidgetVisible).thenReturn(true);

			assertTrue(Rs2Walker.isUserInterfaceOpen());

			// Rs2Bank.isOpen() types the profile's PIN when the pad is up: the user's pad is not ours to fill.
			bank.verify(Rs2Bank::isOpen, Mockito.never());
			bank.verify(Rs2Bank::handleBankPin, Mockito.never());
		}
	}

	@Test
	public void nestedWalkLeavesTheResumeToTheOuterWalk() throws Exception
	{
		ReentrantLock lock = walkerLock();
		AtomicInteger passes = new AtomicInteger();
		AtomicBoolean waited = new AtomicBoolean();
		Rs2Walker.currentTarget = ROUTE;
		lock.lock();
		lock.lock();
		try
		{
			WalkerState state = Rs2Walker.walkResumingAfterTakeover(() ->
			{
				if (passes.incrementAndGet() > 1)
				{
					return WalkerState.ARRIVED;
				}
				Rs2Walker.humanCancelledTarget = ROUTE;
				return WalkerState.EXIT;
			}, () ->
			{
				waited.set(true);
				return false;
			}, () -> false);

			assertEquals(WalkerState.EXIT, state);
			assertEquals(1, passes.get());
			// Waiting would release the outer walk's hold too, mid-step.
			assertFalse(waited.get());
		}
		finally
		{
			Rs2Walker.currentTarget = null;
			Rs2Walker.humanCancelledTarget = null;
			lock.unlock();
			lock.unlock();
		}
	}

	private static ReentrantLock walkerLock() throws Exception
	{
		Field field = Rs2Walker.class.getDeclaredField("walkerLock");
		field.setAccessible(true);
		return (ReentrantLock) field.get(null);
	}

	@Test
	public void takeoverMarkerDoesNotOutliveTheWalk()
	{
		WalkerState state = Rs2Walker.walkResumingAfterTakeover(() ->
		{
			Rs2Walker.humanCancelledTarget = ROUTE;
			return WalkerState.EXIT;
		});
		assertEquals(WalkerState.EXIT, state);
		assertNull(Rs2Walker.humanCancelledTarget);
	}

	@Test
	public void finishedWalkDoesNotResume()
	{
		assertFalse(Rs2Walker.shouldResumeAfterTakeover(WalkerState.ARRIVED, ROUTE, ROUTE));
		assertFalse(Rs2Walker.shouldResumeAfterTakeover(WalkerState.MOVING, ROUTE, ROUTE));
	}

	@Test
	public void tryWalkDoesNotLeaveItsTakeoverMarkerBehind()
	{
		net.runelite.client.plugins.microbot.shortestpath.ShortestPathConfig previous = Rs2Walker.config;
		net.runelite.client.plugins.microbot.shortestpath.ShortestPathConfig config =
				org.mockito.Mockito.mock(net.runelite.client.plugins.microbot.shortestpath.ShortestPathConfig.class);
		org.mockito.Mockito.when(config.walkWithBankedTransports()).thenAnswer(call ->
		{
			Rs2Walker.humanCancelledTarget = ROUTE;
			throw new IllegalStateException("walk stopped");
		});
		Rs2Walker.config = config;
		try
		{
			Rs2Walker.walkWithStateTry(ROUTE, 1, 0);
		}
		catch (IllegalStateException expected)
		{
			// the walk's own failure; the marker must still be cleared
		}
		finally
		{
			Rs2Walker.config = previous;
		}
		// Otherwise a held lock or a leaked client-thread flag returns EXIT first and this proves nothing.
		org.mockito.Mockito.verify(config).walkWithBankedTransports();
		assertNull(Rs2Walker.humanCancelledTarget);
	}

	@Test
	public void nestedWalkKeepsTheOuterWalksTakeoverMarker() throws Exception
	{
		Field field = Rs2Walker.class.getDeclaredField("walkerLock");
		field.setAccessible(true);
		ReentrantLock lock = (ReentrantLock) field.get(null);
		lock.lock();
		lock.lock();
		try
		{
			Rs2Walker.humanCancelledTarget = ROUTE;
			Rs2Walker.clearTakeoverMarkerIfOutermost();
			assertEquals(ROUTE, Rs2Walker.humanCancelledTarget);
		}
		finally
		{
			Rs2Walker.humanCancelledTarget = null;
			lock.unlock();
			lock.unlock();
		}
	}
}
