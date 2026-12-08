package net.runelite.client.plugins.microbot.util.walker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 2026-11-07, live: the minimap was fully zoomed out and showed 36 tiles, but route clicks stopped at 18.
 * The search behind the walled-click net costs the same at 50 steps as at 20, so a long stride can afford it.
 */
public class Rs2WalkerRouteStrideTest
{
	private static int reachAt(double zoom)
	{
		return Rs2WalkerMovement.zoomAwareMinimapReach(zoom, Rs2Walker.MIN_MINIMAP_REACH_EUCLIDEAN,
				Rs2Walker.ROUTE_STRIDE_REACH_CAP, Rs2Walker.NORMAL_MINIMAP_REACH_EUCLIDEAN);
	}

	@Test
	public void fullyZoomedOutMinimapReachesPastTheOldCap()
	{
		assertEquals(36, reachAt(2.0));
	}

	@Test
	public void partlyZoomedOutMinimapReachesWhatItShows()
	{
		assertEquals(24, reachAt(3.0));
	}

	@Test
	public void defaultZoomKeepsItsReach()
	{
		assertEquals(18, reachAt(4.0));
	}

	@Test
	public void ordinaryClicksKeepTheOriginalSearch()
	{
		assertEquals(Rs2Walker.CLOSEST_INDEX_REACHABLE_STEP_BUDGET, Rs2Walker.strideStepBudget(18));
	}

	@Test
	public void longStridesGetTheWiderSearch()
	{
		assertEquals(Rs2Walker.ROUTE_STRIDE_STEP_BUDGET, Rs2Walker.strideStepBudget(19));
		assertEquals(Rs2Walker.ROUTE_STRIDE_STEP_BUDGET, Rs2Walker.strideStepBudget(36));
	}

	@Test
	public void everyStrideFitsInsideTheSearchThatGuardsIt()
	{
		assertTrue(Rs2Walker.ROUTE_STRIDE_REACH_CAP <= Rs2Walker.ROUTE_STRIDE_STEP_BUDGET - 2);
	}

	// Near 3262,3322, 2026-11-07, live: a tile past a shut gate was still inside the 40-step search, by a way round
	// the gate. The route says 23 steps, the game walks far more, and the player went back and forth for 30 seconds.
	@Test
	public void strideTheGameWouldWalkAboutTheSameIsKept()
	{
		assertTrue(Rs2Walker.strideFollowsRoute(30, 30));
		assertTrue(Rs2Walker.strideFollowsRoute(26, 30));
		assertTrue(Rs2Walker.strideFollowsRoute(34, 30));
	}

	@Test
	public void strideTheGameWouldWalkTheLongWayRoundIsRefused()
	{
		assertFalse(Rs2Walker.strideFollowsRoute(35, 23 + 7));
		assertFalse(Rs2Walker.strideFollowsRoute(38, 23));
	}

	@Test
	public void strideOutsideTheSearchIsRefused()
	{
		assertFalse(Rs2Walker.strideFollowsRoute(null, 30));
	}

	@Test
	public void strideBehindThePlayerOnTheRouteIsRefused()
	{
		assertFalse(Rs2Walker.strideFollowsRoute(3, 0));
		assertFalse(Rs2Walker.strideFollowsRoute(3, -5));
	}

	@Test
	public void aRouteSelectedClickKeepsTheLongStride()
	{
		assertEquals(36, Rs2Walker.clickClampReach("-", 36, 18));
	}

	// These tiles never went through the search that catches walled clicks.
	@Test
	public void aFallbackClickKeepsTheNormalReach()
	{
		assertEquals(18, Rs2Walker.clickClampReach("wallnudge", 36, 18));
		assertEquals(18, Rs2Walker.clickClampReach("rejoin", 36, 18));
	}
}
