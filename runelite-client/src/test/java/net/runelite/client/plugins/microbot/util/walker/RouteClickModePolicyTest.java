package net.runelite.client.plugins.microbot.util.walker;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RouteClickModePolicyTest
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

	@Test
	public void straightRouteCountsToTheGoal()
	{
		assertEquals(19, RouteClickModePolicy.stepsToBoundary(eastRoute(20), 0));
	}

	@Test
	public void transportHopIsABoundary()
	{
		List<WorldPoint> route = eastRoute(20);
		for (int i = 11; i < route.size(); i++)
		{
			route.set(i, START.dx(100 + i));
		}
		assertEquals(10, RouteClickModePolicy.stepsToBoundary(route, 0));
	}

	@Test
	public void planeChangeIsABoundary()
	{
		List<WorldPoint> route = eastRoute(20);
		for (int i = 5; i < route.size(); i++)
		{
			WorldPoint t = route.get(i);
			route.set(i, new WorldPoint(t.getX(), t.getY(), 1));
		}
		assertEquals(4, RouteClickModePolicy.stepsToBoundary(route, 0));
	}

	@Test
	public void pastTheHopCountsToTheGoal()
	{
		List<WorldPoint> route = eastRoute(20);
		for (int i = 11; i < route.size(); i++)
		{
			route.set(i, START.dx(100 + i));
		}
		assertEquals(7, RouteClickModePolicy.stepsToBoundary(route, 12));
	}

	@Test
	public void nullRouteTileDoesNotThrow()
	{
		List<WorldPoint> route = eastRoute(20);
		route.set(5, null);
		assertEquals(19, RouteClickModePolicy.stepsToBoundary(route, 0));
	}

	@Test
	public void approachDistanceMeansCanvasFirst()
	{
		assertFalse(RouteClickModePolicy.preferMinimap(8, 0.2, 0.99));
		assertTrue(RouteClickModePolicy.preferMinimap(9, 0.2, 0.99));
	}

	@Test
	public void canvasShareStillTakesSomeOpenGroundClicks()
	{
		assertFalse(RouteClickModePolicy.preferMinimap(9, 0.2, 0.1));
	}

	@Test
	public void canvasShareSpansFiveToFifteenPercent()
	{
		assertEquals(0.05, RouteClickModePolicy.canvasShareFor(0.0), 1e-9);
		assertEquals(0.10, RouteClickModePolicy.canvasShareFor(0.5), 1e-9);
		assertEquals(0.15, RouteClickModePolicy.canvasShareFor(1.0), 1e-9);
	}

	@Test
	public void sessionCanvasShareIsInRangeAndStable()
	{
		double share = RouteClickModePolicy.sessionCanvasShare();
		assertTrue(share >= 0.05 && share <= 0.15);
		assertEquals(share, RouteClickModePolicy.sessionCanvasShare(), 0.0);
		assertEquals(share, RouteClickModePolicy.sessionCanvasShare(), 0.0);
	}
}
