package net.runelite.client.plugins.microbot.util.walker;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathConfig;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Review follow-ups, 2026-11-12: each rule here was a way a walk stood still, lied, or did something unasked. */
public class Rs2WalkerReliabilityTest
{
	private static final WorldPoint DOOR = new WorldPoint(3200, 3200, 0);
	private static final WorldPoint VARROCK = new WorldPoint(3212, 3424, 0);
	private static final WorldPoint DEEP_WILDERNESS = new WorldPoint(3154, 3924, 0);

	@Test
	public void walkStepDoesNotArriveAtAnObjectThroughAWall()
	{
		Map<WorldPoint, Integer> wrongSide = Map.of(new WorldPoint(3200, 3203, 0), 0);
		Map<WorldPoint, Integer> beside = Map.of(new WorldPoint(3200, 3201, 0), 0);

		assertFalse(Rs2Walker.arrivedForWalkStep(false, 3, 5, DOOR, wrongSide));
		assertTrue(Rs2Walker.arrivedForWalkStep(false, 1, 5, DOOR, beside));
		// reachability scan unavailable: distance alone, so the walk still ends
		assertTrue(Rs2Walker.arrivedForWalkStep(false, 3, 5, DOOR, Collections.emptyMap()));
		assertTrue(Rs2Walker.arrivedForWalkStep(true, 2, 5, DOOR, Map.of(DOOR, 2)));
		assertFalse(Rs2Walker.arrivedForWalkStep(true, 2, 5, DOOR, wrongSide));
		assertFalse(Rs2Walker.arrivedForWalkStep(false, 6, 5, DOOR, beside));
	}

	@Test
	public void wildernessWarningsAreOnlyForRoutesThatGoThere()
	{
		List<WorldPoint> townRoute = Arrays.asList(VARROCK, new WorldPoint(3213, 3425, 0));
		List<WorldPoint> leverRoute = Arrays.asList(new WorldPoint(3090, 3475, 0), DEEP_WILDERNESS);

		assertFalse(Rs2Walker.routeEntersWilderness(townRoute, VARROCK));
		assertTrue(Rs2Walker.routeEntersWilderness(leverRoute, VARROCK));
		assertTrue(Rs2Walker.routeEntersWilderness(Collections.emptyList(), DEEP_WILDERNESS));
	}

	@Test
	public void onlyADeathDuringTheWalkCancelsIt()
	{
		Instant died = Instant.ofEpochMilli(100_000);

		assertTrue(Rs2Walker.diedDuringWalk(died, 90_000, 101_000));
		assertFalse("a walk started after the death is the caller's choice", Rs2Walker.diedDuringWalk(died, 100_500, 101_000));
		assertFalse("an old death", Rs2Walker.diedDuringWalk(died, 90_000, 200_000));
		assertFalse(Rs2Walker.diedDuringWalk(null, 90_000, 101_000));
	}

	@Test
	public void stallRecoveryClicksOutOfAFight()
	{
		assertTrue(Rs2WalkerMovement.stallRecoveryMayClick(true, false, false));
		assertTrue("retaliating: never idle, still stalled", Rs2WalkerMovement.stallRecoveryMayClick(false, false, true));
		assertFalse("a transport animation is not a fight", Rs2WalkerMovement.stallRecoveryMayClick(false, false, false));
		assertFalse(Rs2WalkerMovement.stallRecoveryMayClick(false, true, true));
	}

	@Test
	public void finishDistanceOfMinusOneWalksAsZero()
	{
		ShortestPathConfig before = Rs2Walker.config;
		try
		{
			Rs2Walker.config = mock(ShortestPathConfig.class);
			when(Rs2Walker.config.reachedDistance()).thenReturn(-1);
			assertEquals(0, Rs2Walker.reachedDistanceOrDefault());
			when(Rs2Walker.config.reachedDistance()).thenReturn(7);
			assertEquals(7, Rs2Walker.reachedDistanceOrDefault());
		}
		finally
		{
			Rs2Walker.config = before;
		}
	}
}
