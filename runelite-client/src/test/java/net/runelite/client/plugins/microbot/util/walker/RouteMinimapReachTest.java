package net.runelite.client.plugins.microbot.util.walker;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteMinimapReachTest
{
	private static final WorldPoint PLAYER = new WorldPoint(3200, 3200, 0);

	private static List<WorldPoint> eastRoute(int tiles)
	{
		List<WorldPoint> route = new ArrayList<>();
		for (int i = 0; i < tiles; i++)
		{
			route.add(PLAYER.dx(i));
		}
		return route;
	}

	private static int reach(List<WorldPoint> route, int fromIdx, WorldPoint player, int cap, Predicate<WorldPoint> onMinimap)
	{
		return RouteMinimapReach.maxDistance(RouteMinimapReach.visibleTiles(route, fromIdx, player, cap, onMinimap), player);
	}

	private static Predicate<WorldPoint> circle(int radius)
	{
		return tile -> tile.distanceTo(PLAYER) <= radius;
	}

	@Test
	public void straightRouteReachesTheCircleEdge()
	{
		assertEquals(16, reach(eastRoute(30), 0, PLAYER, 18, circle(16)));
	}

	@Test
	public void capWinsOverAWiderMinimap()
	{
		assertEquals(18, reach(eastRoute(30), 0, PLAYER, 18, circle(25)));
	}

	@Test
	public void stopsAtATransportHop()
	{
		List<WorldPoint> route = eastRoute(30);
		route.set(10, PLAYER.dx(50));
		for (int i = 11; i < route.size(); i++)
		{
			route.set(i, PLAYER.dx(40 + i));
		}
		int reach = reach(route, 0, PLAYER, 60, circle(60));
		assertTrue("reach " + reach, reach <= 9);
	}

	@Test
	public void stopsAtAPlaneChange()
	{
		List<WorldPoint> route = eastRoute(30);
		for (int i = 6; i < route.size(); i++)
		{
			WorldPoint t = route.get(i);
			route.set(i, new WorldPoint(t.getX(), t.getY(), 1));
		}
		int reach = reach(route, 0, PLAYER, 18, circle(18));
		assertTrue("reach " + reach, reach <= 5);
	}

	@Test
	public void diagonalRouteIsMeasuredInStraightLineTiles()
	{
		List<WorldPoint> route = new ArrayList<>();
		for (int i = 0; i < 30; i++)
		{
			route.add(new WorldPoint(PLAYER.getX() + i, PLAYER.getY() + i, 0));
		}
		Predicate<WorldPoint> roundMinimap = t ->
			Math.hypot(t.getX() - PLAYER.getX(), t.getY() - PLAYER.getY()) <= 17;
		assertEquals(16, reach(route, 0, PLAYER, 18, roundMinimap));
	}

	@Test
	public void nullRouteTilesAreSkipped()
	{
		List<WorldPoint> route = eastRoute(30);
		route.set(3, null);
		assertEquals(16, reach(route, 0, PLAYER, 18, circle(16)));
	}

	@Test
	public void onMinimapTestsProjectedPointsAgainstOneClip()
	{
		java.awt.Rectangle clip = new java.awt.Rectangle(600, 40, 100, 100);
		Predicate<WorldPoint> onMinimap = RouteMinimapReach.onMinimap(clip,
			t -> t.getX() == PLAYER.getX() ? new net.runelite.api.Point(650, 90) : new net.runelite.api.Point(10, 10));
		assertTrue(onMinimap.test(PLAYER));
		assertEquals(false, onMinimap.test(PLAYER.dx(1)));
	}

	@Test
	public void missingClipOrProjectionIsNeverOnTheMinimap()
	{
		assertEquals(false, RouteMinimapReach.onMinimap(null, t -> new net.runelite.api.Point(650, 90)).test(PLAYER));
		assertEquals(false, RouteMinimapReach.onMinimap(new java.awt.Rectangle(0, 0, 999, 999), t -> null).test(PLAYER));
	}

	@Test
	public void nothingVisibleIsZero()
	{
		assertEquals(0, reach(eastRoute(30), 0, PLAYER, 18, t -> false));
	}

	@Test
	public void negativeFromIndexStartsAtTheRouteStart()
	{
		assertEquals(reach(eastRoute(30), 0, PLAYER, 18, circle(16)),
			reach(eastRoute(30), -1, PLAYER, 18, circle(16)));
	}
}
