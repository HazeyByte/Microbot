package net.runelite.client.plugins.microbot.util.walker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteClickTightSpotTest
{
	private static final WorldPoint START = new WorldPoint(3200, 3200, 0);

	private static List<WorldPoint> eastRoute(int tiles)
	{
		List<WorldPoint> route = new ArrayList<>();
		for (int i = 0; i < tiles; i++)
		{
			route.add(START.dx(i));
		}
		return route;
	}

	/** Open field: every step allowed. */
	private static final RouteClickModePolicy.StepCheck OPEN = (x, y, z, dx, dy) -> true;

	/** Walls north and south of x in [from, to] on row y=3200; everything else open. */
	private static RouteClickModePolicy.StepCheck corridor(int from, int to)
	{
		return (x, y, z, dx, dy) -> !(y == 3200 && x >= from && x <= to && dx == 0 && dy != 0);
	}

	@Test
	public void doorBesideTheRouteAheadIsATightSpot()
	{
		assertTrue(RouteClickModePolicy.doorAhead(eastRoute(30), 0, 8,
			Collections.singletonList(new WorldPoint(3205, 3201, 0))));
	}

	@Test
	public void doorBeyondTheApproachDistanceIsIgnored()
	{
		assertFalse(RouteClickModePolicy.doorAhead(eastRoute(30), 0, 8,
			Collections.singletonList(new WorldPoint(3212, 3201, 0))));
	}

	@Test
	public void doorOnAnotherPlaneOrFarFromTheRouteIsIgnored()
	{
		assertFalse(RouteClickModePolicy.doorAhead(eastRoute(30), 0, 8,
			Collections.singletonList(new WorldPoint(3205, 3201, 1))));
		assertFalse(RouteClickModePolicy.doorAhead(eastRoute(30), 0, 8,
			Collections.singletonList(new WorldPoint(3205, 3203, 0))));
		assertFalse(RouteClickModePolicy.doorAhead(eastRoute(30), 0, 8, Collections.emptyList()));
	}

	@Test
	public void oneTileWideCorridorAheadIsATightSpot()
	{
		assertTrue(RouteClickModePolicy.narrowAhead(eastRoute(30), 0, 8, corridor(3203, 3206)));
	}

	@Test
	public void openGroundIsNotNarrow()
	{
		assertFalse(RouteClickModePolicy.narrowAhead(eastRoute(30), 0, 8, OPEN));
	}

	@Test
	public void aSingleNarrowTileIsNotACorridor()
	{
		assertFalse(RouteClickModePolicy.narrowAhead(eastRoute(30), 0, 8, corridor(3204, 3204)));
	}

	@Test
	public void corridorBeyondTheApproachDistanceIsIgnored()
	{
		assertFalse(RouteClickModePolicy.narrowAhead(eastRoute(30), 0, 8, corridor(3212, 3216)));
	}

	@Test
	public void checkWindowReachesTheClickTarget()
	{
		assertEquals(16, RouteClickModePolicy.tightSpotWindow(eastRoute(30), 0, START.dx(15)));
		assertEquals(16, RouteClickModePolicy.tightSpotWindow(eastRoute(30), 0, new WorldPoint(3215, 3201, 0)));
	}

	@Test
	public void checkWindowIsNeverShorterThanTheApproachDistance()
	{
		assertEquals(RouteClickModePolicy.APPROACH_STEPS, RouteClickModePolicy.tightSpotWindow(eastRoute(30), 0, START.dx(3)));
		assertEquals(RouteClickModePolicy.APPROACH_STEPS, RouteClickModePolicy.tightSpotWindow(eastRoute(30), 0, null));
	}

	@Test
	public void gateJustPastTheApproachDistanceIsFoundWhenTheClickReachesIt()
	{
		// Camelot gate, measured live: 8 route steps ended two tiles short of the gate the click aimed at.
		List<WorldPoint> route = eastRoute(30);
		WorldPoint gate = new WorldPoint(3211, 3201, 0);
		int window = RouteClickModePolicy.tightSpotWindow(route, 0, START.dx(11));
		assertTrue(RouteClickModePolicy.doorAhead(route, 0, window, Collections.singletonList(gate)));
		assertFalse(RouteClickModePolicy.doorAhead(route, 0, RouteClickModePolicy.APPROACH_STEPS, Collections.singletonList(gate)));
	}

	@Test
	public void nullTilesDoNotThrow()
	{
		List<WorldPoint> route = eastRoute(30);
		route.set(3, null);
		assertFalse(RouteClickModePolicy.narrowAhead(route, 0, 8, OPEN));
		// The door is beside route tiles 2 and 4 too, so it is still found around the null one.
		assertTrue(RouteClickModePolicy.doorAhead(route, 0, 8, Collections.singletonList(new WorldPoint(3203, 3201, 0))));
	}

	@Test
	public void separatePinchPointsAreNotACorridor()
	{
		RouteClickModePolicy.StepCheck twoPinches = (x, y, z, dx, dy) ->
			!(y == 3200 && (x == 3203 || x == 3206) && dx == 0 && dy != 0);
		assertFalse(RouteClickModePolicy.narrowAhead(eastRoute(30), 0, 10, twoPinches));
	}
}
