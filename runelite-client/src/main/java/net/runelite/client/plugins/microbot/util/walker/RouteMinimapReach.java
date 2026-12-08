package net.runelite.client.plugins.microbot.util.walker;

import java.awt.Shape;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import net.runelite.api.Point;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;

/**
 * How far along the route the minimap actually shows. The tile-radius reach assumes a circle, but the
 * clip is a shrunk alpha mask, so a click at the tile radius can miss it and drop to a canvas click.
 */
final class RouteMinimapReach
{
	private RouteMinimapReach()
	{
	}

	/**
	 * Route tiles from {@code fromIdx} forward, within {@code cap} straight-line tiles, that are on the
	 * minimap. The scan stops before the first transport hop or plane change: aiming past one would ask
	 * the game to path somewhere the route only reaches by transport.
	 */
	static Set<WorldPoint> visibleTiles(List<WorldPoint> rawPath, int fromIdx, WorldPoint player, int cap,
		Predicate<WorldPoint> onMinimap)
	{
		Set<WorldPoint> visible = new HashSet<>();
		if (rawPath == null || rawPath.isEmpty() || player == null || cap <= 0)
		{
			return visible;
		}
		int start = Math.max(fromIdx, 0);
		for (int i = start; i < rawPath.size(); i++)
		{
			WorldPoint tile = rawPath.get(i);
			if (tile == null)
			{
				continue;
			}
			if (i > start && isBoundary(rawPath.get(i - 1), tile))
			{
				break;
			}
			if (straightLineTiles(player, tile) <= cap && onMinimap.test(tile))
			{
				visible.add(tile);
			}
		}
		return visible;
	}

	static int maxDistance(Set<WorldPoint> tiles, WorldPoint player)
	{
		int max = 0;
		for (WorldPoint tile : tiles)
		{
			max = Math.max(max, straightLineTiles(player, tile));
		}
		return max;
	}

	/** Straight-line tiles, floored: the round minimap and the Euclidean click selector both measure this way. */
	static int straightLineTiles(WorldPoint a, WorldPoint b)
	{
		return (int) Math.floor(Math.hypot(a.getX() - b.getX(), a.getY() - b.getY()));
	}

	/** A null tile is not a boundary: route geometry skips nulls rather than ending the route at them. */
	static boolean isBoundary(WorldPoint from, WorldPoint to)
	{
		if (from == null || to == null)
		{
			return false;
		}
		return from.getPlane() != to.getPlane() || from.distanceTo(to) > 1;
	}

	/**
	 * Must run on the client thread: projects through the live minimap. The clip is built once here,
	 * because {@link Rs2MiniMap#getMinimapClipArea()} traces the alpha-mask sprite into a polygon on
	 * every call.
	 */
	static Predicate<WorldPoint> liveOnMinimap()
	{
		return onMinimap(Rs2MiniMap.getMinimapClipArea(), Rs2MiniMap::worldToMinimap);
	}

	static Predicate<WorldPoint> onMinimap(Shape clip, Function<WorldPoint, Point> project)
	{
		return tile ->
		{
			if (clip == null)
			{
				return false;
			}
			Point p = project.apply(tile);
			return p != null && clip.contains(p.getX(), p.getY());
		};
	}

	/** One client-thread hop for the whole scan; a projection per tile off it would wait a frame each. */
	static Set<WorldPoint> visibleTilesLive(List<WorldPoint> rawPath, int fromIdx, WorldPoint player, int cap)
	{
		return Microbot.getClientThread().runOnClientThreadOptional(
			() -> visibleTiles(rawPath, fromIdx, player, cap, liveOnMinimap())).orElse(Collections.emptySet());
	}
}
