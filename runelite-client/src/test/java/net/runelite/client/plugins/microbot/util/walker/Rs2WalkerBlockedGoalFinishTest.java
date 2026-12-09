package net.runelite.client.plugins.microbot.util.walker;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.CollisionMap;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Lumbridge swamp, 2026-11-01: walkTo(3241,3145, 2) to a fishing spot in the water. The route ends on the
 * shore at 3239,3145; the tight cap of 1 could never be met, so the walker re-clicked the shore for 16s.
 */
public class Rs2WalkerBlockedGoalFinishTest
{
	private static final WorldPoint SPOT_IN_WATER = new WorldPoint(3241, 3145, 0);
	private static final WorldPoint SHORE = new WorldPoint(3239, 3145, 0);

	private static CollisionMap shipped;

	@BeforeClass
	public static void loadCollisionMap()
	{
		shipped = new CollisionMap(SplitFlagMap.fromResources());
	}

	@Test
	public void standingOnTheShoreRouteEndArrivesAtTheSpot()
	{
		assertTrue(Rs2Walker.arrivedAtBlockedGoalApproach(SHORE, SPOT_IN_WATER, SHORE, 2, shipped));
	}

	@Test
	public void nearTheRouteEndButNotOnItDoesNotArrive()
	{
		WorldPoint besideTheEnd = new WorldPoint(3239, 3147, 0);
		assertFalse(Rs2Walker.arrivedAtBlockedGoalApproach(besideTheEnd, SPOT_IN_WATER, SHORE, 4, shipped));
	}

	@Test
	public void routeEndFurtherThanTheCallerAllowedDoesNotArrive()
	{
		assertFalse(Rs2Walker.arrivedAtBlockedGoalApproach(SHORE, SPOT_IN_WATER, SHORE, 1, shipped));
	}

	@Test
	public void walkableGoalKeepsTheTightRule()
	{
		CollisionMap open = map(false, true);
		WorldPoint goal = new WorldPoint(3200, 3200, 0);
		WorldPoint end = new WorldPoint(3198, 3200, 0);
		assertFalse(Rs2Walker.arrivedAtBlockedGoalApproach(end, goal, end, 2, open));
		assertEquals(1, Rs2Walker.tightFinishThreshold(goal, end, 2));
	}

	@Test
	public void blockedGoalBehindAWallDoesNotArrive()
	{
		// A rock inside a room: the route ends outside, and the next tile in is open floor past a wall.
		WorldPoint rock = new WorldPoint(3200, 3200, 0);
		WorldPoint outside = new WorldPoint(3198, 3200, 0);
		CollisionMap walled = map(false, false);
		when(walled.isBlocked(3200, 3200, 0)).thenReturn(true);
		assertFalse(Rs2Walker.arrivedAtBlockedGoalApproach(outside, rock, outside, 2, walled));
	}

	@Test
	public void noCollisionMapKeepsTheTightRule()
	{
		assertFalse(Rs2Walker.arrivedAtBlockedGoalApproach(SHORE, SPOT_IN_WATER, SHORE, 2, null));
	}

	private static CollisionMap map(boolean blocked, boolean canStep)
	{
		CollisionMap map = mock(CollisionMap.class);
		when(map.hasRegion(anyInt(), anyInt())).thenReturn(true);
		when(map.isBlocked(anyInt(), anyInt(), anyInt())).thenReturn(blocked);
		when(map.canStep(anyInt(), anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(canStep);
		return map;
	}

	@Test
	public void solidTileBetweenRouteEndAndGoalIsNotArrival()
	{
		// The collision map shows water and a thick wall alike, so only sight tells them apart.
		assertFalse(Rs2Walker.sightReachesGoal(SHORE, SPOT_IN_WATER, (from, to) -> false));
	}

	@Test
	public void sightIsCheckedToTheTileBeforeTheBlockedGoal()
	{
		// A rock goal blocks sight of itself, so the goal tile must not be the one tested.
		WorldPoint[] tested = new WorldPoint[1];
		assertTrue(Rs2Walker.sightReachesGoal(SHORE, SPOT_IN_WATER, (from, to) ->
		{
			tested[0] = to;
			return true;
		}));
		assertEquals(new WorldPoint(3240, 3145, 0), tested[0]);
	}

	@Test
	public void goalBesideTheRouteEndNeedsNoSightCheck()
	{
		WorldPoint beside = new WorldPoint(3240, 3145, 0);
		assertTrue(Rs2Walker.sightReachesGoal(SHORE, beside, (from, to) -> false));
	}

	// Lumbridge swamp, 2026-11-07, live: the sealed-goal logic moved the goal from the water to the open tile
	// 3241,3146, so the blocked-goal rule no longer applied and the walk clicked the shore five times, then exited.
	private static final WorldPoint SEALED_RIM = new WorldPoint(3241, 3146, 0);
	private static final WorldPoint RIM_SHORE = new WorldPoint(3239, 3146, 0);

	@Test
	public void retargetedWalkArrivesByTheGoalTheCallerAskedFor()
	{
		assertTrue(Rs2Walker.arrivedAtBlockedGoalOrRequested(RIM_SHORE, SEALED_RIM, SPOT_IN_WATER, RIM_SHORE, 2, shipped,
				(from, to) -> true));
	}

	@Test
	public void retargetedWalkStillNeedsSightOfTheRequestedGoal()
	{
		assertFalse(Rs2Walker.arrivedAtBlockedGoalOrRequested(RIM_SHORE, SEALED_RIM, SPOT_IN_WATER, RIM_SHORE, 2, shipped,
				(from, to) -> false));
	}

	@Test
	public void noRequestedGoalKeepsTheRuleForTheCurrentGoal()
	{
		assertFalse(Rs2Walker.arrivedAtBlockedGoalOrRequested(RIM_SHORE, SEALED_RIM, null, RIM_SHORE, 2, shipped,
				(from, to) -> true));
	}

	@Test
	public void requestedGoalFurtherThanTheCallerAllowedDoesNotArrive()
	{
		assertFalse(Rs2Walker.arrivedAtBlockedGoalOrRequested(RIM_SHORE, SEALED_RIM, SPOT_IN_WATER, RIM_SHORE, 1, shipped,
				(from, to) -> true));
	}
}
