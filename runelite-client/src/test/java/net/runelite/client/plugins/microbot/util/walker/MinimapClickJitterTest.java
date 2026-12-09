package net.runelite.client.plugins.microbot.util.walker;

import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.Point;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MinimapClickJitterTest
{
	private static final Point CENTRE = new Point(640, 80);

	@Test
	public void defaultZoomStaysWithinOnePixel()
	{
		for (int offset = -1; offset <= 1; offset++)
		{
			final int o = offset;
			Point p = Rs2Walker.jitterInTile(CENTRE, 4.0, (min, max) -> o, q -> true);
			assertTrue(Math.abs(p.getX() - CENTRE.getX()) <= 1 && Math.abs(p.getY() - CENTRE.getY()) <= 1);
		}
	}

	@Test
	public void zoomedOutTileHasNoRoomToJitter()
	{
		assertEquals(CENTRE, Rs2Walker.jitterInTile(CENTRE, 2.0, (min, max) -> max, q -> true));
	}

	@Test
	public void outsideTheClipFallsBackToTheCentre()
	{
		assertEquals(CENTRE, Rs2Walker.jitterInTile(CENTRE, 8.0, (min, max) -> max, q -> false));
	}

	@Test
	public void offsetComesFromTheInjectedDraw()
	{
		AtomicInteger spanSeen = new AtomicInteger(-1);
		Point p = Rs2Walker.jitterInTile(CENTRE, 8.0, (min, max) ->
		{
			assertEquals(-max, min);
			spanSeen.set(max);
			return max;
		}, q -> true);
		// zoom 8: a square offset must stay inside the tile even when the minimap is rotated 45 degrees
		assertEquals(2, spanSeen.get());
		assertEquals(new Point(642, 82), p);
	}
}
