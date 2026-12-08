package net.runelite.client.plugins.microbot.util.walker;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathPlugin;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.Pathfinder;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathfinderConfig;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.Arrays;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Fossil Island -> GE, 2026-10-31: the world-map click planned the rowboat route before the bank
 * visit; the walker withdrew a Ring of wealth, refreshed transports, then reused the finished
 * pre-withdraw route because it still pointed at the same target.
 */
public class Rs2WalkerStaleRouteReuseTest
{
	private static final WorldPoint TARGET = new WorldPoint(3168, 3488, 0);
	private static final WorldPoint START = new WorldPoint(3724, 3807, 0);
	private static final int LAW_RUNE = 563;
	private static final int VARROCK_TAB = 8007;
	private static final int RING_OF_WEALTH = 11980;

	private static Rs2ActiveRouteStatus readyRouteTo(WorldPoint target)
	{
		Rs2ActiveRouteStatus status = mock(Rs2ActiveRouteStatus.class);
		when(status.isReady()).thenReturn(true);
		when(status.getTargets()).thenReturn(Set.of(target));
		return status;
	}

	private static Pathfinder planned(PathfinderConfig config, boolean withBankItems, int... ids)
	{
		when(config.getLastItemStamp()).thenReturn(new PathfinderConfig.ItemStamp(ids, withBankItems));
		return new Pathfinder(config, START, TARGET);
	}

	private static Pathfinder planned(PathfinderConfig config, int... ids)
	{
		return planned(config, false, ids);
	}

	private static MockedStatic<ShortestPathPlugin> activeRoute(Pathfinder route, PathfinderConfig config)
	{
		MockedStatic<ShortestPathPlugin> plugin = Mockito.mockStatic(ShortestPathPlugin.class);
		plugin.when(ShortestPathPlugin::getPathfinderMutex).thenReturn(new Object());
		plugin.when(ShortestPathPlugin::getPathfinder).thenReturn(route);
		plugin.when(ShortestPathPlugin::getPathfinderConfig).thenReturn(config);
		return plugin;
	}

	@Test
	public void readyRouteToTheSameTargetIsReusedWhenTransportsAreUnchanged()
	{
		assertTrue(Rs2Walker.canReuseActiveRoute(readyRouteTo(TARGET), TARGET, true));
	}

	@Test
	public void routePlannedBeforeTheTransportsChangedIsNotReused()
	{
		assertFalse("a route planned before the ring was withdrawn must be replanned",
			Rs2Walker.canReuseActiveRoute(readyRouteTo(TARGET), TARGET, false));
	}

	@Test
	public void routeToAnotherTargetIsNotReused()
	{
		assertFalse(Rs2Walker.canReuseActiveRoute(readyRouteTo(new WorldPoint(3000, 3000, 0)), TARGET, true));
	}

	@Test
	public void pathfinderKeepsTheStampItWasPlannedWith()
	{
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder pathfinder = planned(config, true, LAW_RUNE);
		when(config.getLastItemStamp()).thenReturn(new PathfinderConfig.ItemStamp(new int[]{RING_OF_WEALTH}, false));

		assertEquals(Arrays.hashCode(new int[]{LAW_RUNE}), pathfinder.getPlannedItemStamp().getFingerprint());
		assertTrue(pathfinder.getPlannedItemStamp().isWithBankItems());
	}

	@Test
	public void upstreamRouteReplacesTheLocalOneOnlyWhenPlannedWithTheSameItems()
	{
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder local = planned(config, LAW_RUNE);
		// A rune cast or a fight between the local plan and the upstream route keeps the items held.
		Pathfinder sameItems = planned(config, LAW_RUNE);
		Pathfinder afterWithdraw = planned(config, LAW_RUNE, RING_OF_WEALTH);

		assertTrue(Rs2PathApi.plannedUnderSameTransports(local, sameItems));
		assertFalse(Rs2PathApi.plannedUnderSameTransports(local, afterWithdraw));
	}

	@Test
	public void upstreamRoutePlannedWithBankItemsDoesNotReplaceAnInventoryRoute()
	{
		// CodeRabbit 2026-11-15: the same ids from inventory and from the bank are not the same plan.
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder local = planned(config, false, LAW_RUNE);
		Pathfinder withBank = planned(config, true, LAW_RUNE);

		assertFalse(Rs2PathApi.plannedUnderSameTransports(local, withBank));
	}

	@Test
	public void routeIsCurrentWhileTheSameTransportItemsAreHeld()
	{
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder route = planned(config, LAW_RUNE);

		try (MockedStatic<ShortestPathPlugin> plugin = activeRoute(route, config))
		{
			long generation = Rs2PathApi.getActiveRouteStatus().getGeneration();

			when(config.currentItemFingerprint(false)).thenReturn(Arrays.hashCode(new int[]{LAW_RUNE}));
			assertTrue(Rs2PathApi.isActiveRoutePlannedWithCurrentTransports(generation));

			// Ring of wealth withdrawn, no refresh yet: items differ.
			when(config.currentItemFingerprint(false)).thenReturn(Arrays.hashCode(new int[]{LAW_RUNE, RING_OF_WEALTH}));
			assertFalse(Rs2PathApi.isActiveRoutePlannedWithCurrentTransports(generation));
		}
	}

	@Test
	public void routeIsCheckedWithTheBankSettingItWasPlannedWith()
	{
		// Review 2026-11-15: plan() flips the config's useBankItems while it plans another route; the
		// check must read items the way this route was stamped, not the flag of the moment.
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder route = planned(config, true, LAW_RUNE);
		when(config.currentItemFingerprint(true)).thenReturn(Arrays.hashCode(new int[]{LAW_RUNE}));
		when(config.currentItemFingerprint(false)).thenReturn(555);

		try (MockedStatic<ShortestPathPlugin> plugin = activeRoute(route, config))
		{
			assertTrue(Rs2PathApi.isActiveRoutePlannedWithCurrentTransports(Rs2PathApi.getActiveRouteStatus().getGeneration()));
		}
	}

	@Test
	public void routeReplacedAfterTheCallerReadItIsNotVouchedFor()
	{
		// CodeRabbit 2026-11-15: walkStep reads route A, another thread publishes route B, and the
		// check must not approve B's stamp while walkStep goes on to click A's path.
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder routeA = planned(config, LAW_RUNE);
		Pathfinder routeB = planned(config, LAW_RUNE);
		when(config.currentItemFingerprint(false)).thenReturn(Arrays.hashCode(new int[]{LAW_RUNE}));

		try (MockedStatic<ShortestPathPlugin> plugin = activeRoute(routeA, config))
		{
			long generationOfA = Rs2PathApi.getActiveRouteStatus().getGeneration();

			Rs2PathApi.setPathfinder(routeB);
			plugin.when(ShortestPathPlugin::getPathfinder).thenReturn(routeB);

			assertFalse(Rs2PathApi.isActiveRoutePlannedWithCurrentTransports(generationOfA));
		}
	}

	@Test
	public void routeReplacedWhileTheItemsWereBeingReadIsNotVouchedFor()
	{
		// CodeRabbit 2026-11-15: the live read can wait on the client thread; a replacement landing
		// during that wait must still fail the check.
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder routeA = planned(config, LAW_RUNE);
		Pathfinder routeB = planned(config, LAW_RUNE);

		try (MockedStatic<ShortestPathPlugin> plugin = activeRoute(routeA, config))
		{
			long generationOfA = Rs2PathApi.getActiveRouteStatus().getGeneration();
			when(config.currentItemFingerprint(false)).thenAnswer(inv -> {
				Rs2PathApi.setPathfinder(routeB);
				plugin.when(ShortestPathPlugin::getPathfinder).thenReturn(routeB);
				return Arrays.hashCode(new int[]{LAW_RUNE});
			});

			assertFalse(Rs2PathApi.isActiveRoutePlannedWithCurrentTransports(generationOfA));
		}
	}

	@Test
	public void aGainedTransportItemIsNoticedButAUsedUpOneIsNot()
	{
		// Withdraw then walkTo at once: the ring lands after planning. Items used up on the way
		// (a teleport tab) must not replan the walk.
		PathfinderConfig config = mock(PathfinderConfig.class);
		Pathfinder route = planned(config, LAW_RUNE, VARROCK_TAB);

		try (MockedStatic<ShortestPathPlugin> plugin = activeRoute(route, config))
		{
			long generation = Rs2PathApi.getActiveRouteStatus().getGeneration();

			when(config.currentHeldItemIds(false)).thenReturn(new int[]{LAW_RUNE});
			assertFalse("a used-up tab is not a reason to replan", Rs2PathApi.hasActiveRouteGainedTransportItems(generation));

			when(config.currentHeldItemIds(false)).thenReturn(new int[]{LAW_RUNE, VARROCK_TAB, RING_OF_WEALTH});
			assertTrue("a ring that landed after planning is", Rs2PathApi.hasActiveRouteGainedTransportItems(generation));
		}
	}

	@Test
	public void aStaleRouteIsReplannedOnceUntilTheReplanLandsOrStalls()
	{
		// Review 2026-11-15: setTarget replans on another thread, so the old route stays readable (and
		// stale) for a few ticks; asking again each tick stacked replans.
		long generation = 9_000_001L;
		assertTrue(Rs2Walker.claimStaleReplan(generation, 1_000L));
		assertFalse(Rs2Walker.claimStaleReplan(generation, 1_600L));
		assertTrue("a replan that never landed may be asked again", Rs2Walker.claimStaleReplan(generation, 1_000L + Rs2Walker.STALE_REPLAN_RETRY_MS));
		assertTrue("a new route is a new question", Rs2Walker.claimStaleReplan(generation + 1, 7_000L));
	}

	@Test
	public void theMidWalkItemCheckRunsAtMostEveryInterval()
	{
		// Review 2026-11-15: with an empty inventory each read waits on the client thread, so the
		// processWalk loop must not pay it on every pass.
		long start = 50_000_000L;
		Rs2Walker.lastGainCheckAtMs = Long.MIN_VALUE / 2;
		try
		{
			assertTrue(Rs2Walker.gainCheckDue(start));
			assertFalse(Rs2Walker.gainCheckDue(start + Rs2Walker.GAIN_CHECK_INTERVAL_MS - 1));
			assertTrue(Rs2Walker.gainCheckDue(start + Rs2Walker.GAIN_CHECK_INTERVAL_MS));
		}
		finally
		{
			// Shared static state: leave the check due for any later test in this JVM.
			Rs2Walker.lastGainCheckAtMs = Long.MIN_VALUE / 2;
		}
	}
}
