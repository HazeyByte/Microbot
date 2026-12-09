package net.runelite.client.plugins.microbot.util.walker;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.runelite.api.coords.WorldPoint;

/**
 * Which click to try first on the main route click. On open ground a player walking a known route
 * clicks the minimap; close to the goal, a transport, a door or a one-tile corridor they click the
 * game view, where the tile is exact. A per-session canvas share keeps some open-ground canvas clicks so sessions do not all look
 * alike. Only the first choice changes: the caller's fallback chain is untouched.
 */
final class RouteClickModePolicy
{
	static final int APPROACH_STEPS = 8;
	private static final double SESSION_CANVAS_SHARE = canvasShareFor(ThreadLocalRandom.current().nextDouble());

	private RouteClickModePolicy()
	{
	}

	/** Raw-route steps from {@code fromIdx} to the first transport hop or plane change, else to the goal. */
	static int stepsToBoundary(List<WorldPoint> rawPath, int fromIdx)
	{
		if (rawPath == null || rawPath.isEmpty())
		{
			return 0;
		}
		int start = Math.max(fromIdx, 0);
		for (int i = start + 1; i < rawPath.size(); i++)
		{
			if (RouteMinimapReach.isBoundary(rawPath.get(i - 1), rawPath.get(i)))
			{
				return i - 1 - start;
			}
		}
		return Math.max(0, rawPath.size() - 1 - start);
	}

	/** Matches {@code CollisionMap#canStep}, so the live map plugs straight in. */
	@FunctionalInterface
	interface StepCheck
	{
		boolean canStep(int x, int y, int z, int dx, int dy);
	}

	/** Two one-tile-wide tiles ahead make a corridor; a single pinch is just a gap between objects. */
	static final int NARROW_MIN_TILES = 2;

	/** How far along the route a click can land, so the window never stops short of it. */
	private static final int CLICK_TARGET_SCAN_STEPS = 40;

	/**
	 * Route steps the tight-spot checks cover: up to (and one past) the route tile the click aims at,
	 * and never fewer than {@link #APPROACH_STEPS}. Measured at the Camelot gate: a winding route's
	 * first 8 steps ended two tiles short of the gate the click itself aimed at.
	 */
	static int tightSpotWindow(List<WorldPoint> rawPath, int fromIdx, WorldPoint clickTarget)
	{
		if (rawPath == null || rawPath.isEmpty() || clickTarget == null)
		{
			return APPROACH_STEPS;
		}
		int start = Math.max(fromIdx, 0);
		int end = Math.min(rawPath.size() - 1, start + CLICK_TARGET_SCAN_STEPS);
		int best = -1;
		int bestDistance = Integer.MAX_VALUE;
		for (int i = start; i <= end; i++)
		{
			WorldPoint tile = rawPath.get(i);
			if (tile == null || tile.getPlane() != clickTarget.getPlane())
			{
				continue;
			}
			// Squared straight-line distance: Chebyshev ties three route tiles beside an off-route target.
			int dx = tile.getX() - clickTarget.getX();
			int dy = tile.getY() - clickTarget.getY();
			int distance = dx * dx + dy * dy;
			if (distance < bestDistance)
			{
				bestDistance = distance;
				best = i;
			}
		}
		return best < 0 ? APPROACH_STEPS : Math.max(APPROACH_STEPS, best - start + 1);
	}

	/** A door or gate beside any of the next {@code steps} route tiles: the click near it needs tile precision. */
	static boolean doorAhead(List<WorldPoint> rawPath, int fromIdx, int steps, Collection<WorldPoint> doorTiles)
	{
		if (rawPath == null || doorTiles == null || doorTiles.isEmpty())
		{
			return false;
		}
		int start = Math.max(fromIdx, 0);
		int end = Math.min(rawPath.size() - 1, start + steps);
		for (int i = start; i <= end; i++)
		{
			WorldPoint tile = rawPath.get(i);
			if (tile == null)
			{
				continue;
			}
			for (WorldPoint door : doorTiles)
			{
				if (door != null && door.getPlane() == tile.getPlane() && door.distanceTo(tile) <= 1)
				{
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * The next {@code steps} route tiles include a stretch one tile wide: both sides perpendicular to
	 * the step are blocked. A minimap click there quantizes onto a wall-side tile; the canvas does not.
	 */
	static boolean narrowAhead(List<WorldPoint> rawPath, int fromIdx, int steps, StepCheck map)
	{
		if (rawPath == null || map == null)
		{
			return false;
		}
		int start = Math.max(fromIdx, 0);
		int last = Math.min(rawPath.size() - 2, start + steps - 1);
		int narrow = 0;
		for (int i = start; i <= last; i++)
		{
			WorldPoint tile = rawPath.get(i);
			WorldPoint next = rawPath.get(i + 1);
			if (tile == null || next == null || tile.getPlane() != next.getPlane())
			{
				continue;
			}
			int dx = Integer.signum(next.getX() - tile.getX());
			int dy = Integer.signum(next.getY() - tile.getY());
			if ((dx == 0) == (dy == 0))
			{
				continue;
			}
			int px = dy;
			int py = dx;
			int x = tile.getX();
			int y = tile.getY();
			int z = tile.getPlane();
			if (map.canStep(x, y, z, px, py) || map.canStep(x, y, z, -px, -py))
			{
				narrow = 0;
			}
			else if (++narrow >= NARROW_MIN_TILES)
			{
				return true;
			}
		}
		return false;
	}

	static boolean preferMinimap(int stepsToBoundary, double canvasShare, double u)
	{
		return stepsToBoundary > APPROACH_STEPS && u >= canvasShare;
	}

	static double sessionCanvasShare()
	{
		return SESSION_CANVAS_SHARE;
	}

	/** 5-15% of open-ground clicks go to the canvas: enough variety, still mostly minimap. */
	static double canvasShareFor(double u)
	{
		return 0.05 + u * 0.10;
	}
}
