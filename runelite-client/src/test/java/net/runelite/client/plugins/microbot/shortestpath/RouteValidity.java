package net.runelite.client.plugins.microbot.shortestpath;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.CollisionMap;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathEdge;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Proof 1 of the walker: is a planned route made only of steps the collision data allows?
 *
 * <p>Checks every edge of a finished route against the RAW collision flags, not the planner's own
 * neighbour code, so a planner bug cannot vouch for itself. A step is either proven (a legal walk
 * move, or a catalogued transport from this tile to that tile), an exemption the planner grants
 * itself (reported, never hidden), or a violation.</p>
 */
public final class RouteValidity
{
	public enum Verdict
	{
		/** Proven: adjacent tiles and the raw flags allow the move. */
		LEGAL_WALK(false, false),
		/** Proven: a transport whose origin and destination are exactly this edge. */
		TRANSPORT(false, false),
		/** Exemption: the planner lets you walk off a fully blocked tile. */
		FROM_BLOCKED_TILE(true, false),
		/** Exemption: a cardinal step onto a blocked tile that is a transport origin (fairy ring). */
		ONTO_TRANSPORT_ORIGIN(true, false),
		/** Exemption: one of the tiles hard-coded to ignore collision. */
		IGNORE_COLLISION_TILE(true, false),
		/** Exemption: no collision data for the region, so nothing can be proven. */
		UNMAPPED_REGION(true, false),
		/** Violation: adjacent tiles, but the flags forbid the move and no exemption applies. */
		ILLEGAL_WALK(false, true),
		/** Violation: a walk step between tiles that are not neighbours on one plane. */
		NOT_ADJACENT(false, true),
		/** Violation: the transport does not start here or does not land there. */
		BAD_TRANSPORT(false, true),
		/** Violation: this edge does not start where the previous one ended. */
		BROKEN_CHAIN(false, true);

		public final boolean exemption;
		public final boolean violation;

		Verdict(boolean exemption, boolean violation)
		{
			this.exemption = exemption;
			this.violation = violation;
		}
	}

	public static final class Step
	{
		public final int index;
		public final WorldPoint from;
		public final WorldPoint to;
		public final Verdict verdict;

		Step(int index, WorldPoint from, WorldPoint to, Verdict verdict)
		{
			this.index = index;
			this.from = from;
			this.to = to;
			this.verdict = verdict;
		}

		@Override
		public String toString()
		{
			return verdict + " #" + index + " " + from.getX() + "," + from.getY() + "," + from.getPlane()
				+ " -> " + to.getX() + "," + to.getY() + "," + to.getPlane();
		}
	}

	private RouteValidity()
	{
	}

	public static List<Step> check(List<PathEdge> edges, SplitFlagMap map, Map<WorldPoint, Set<Transport>> transports)
	{
		List<Step> steps = new ArrayList<>(edges.size());
		WorldPoint previousTo = null;
		for (int i = 0; i < edges.size(); i++)
		{
			PathEdge edge = edges.get(i);
			Verdict verdict = previousTo != null && !previousTo.equals(edge.getFrom())
				? Verdict.BROKEN_CHAIN
				: classify(edge.getFrom(), edge.getTo(), edge.getTransport(), map, transports);
			steps.add(new Step(i, edge.getFrom(), edge.getTo(), verdict));
			previousTo = edge.getTo();
		}
		return steps;
	}

	public static Verdict classify(WorldPoint from, WorldPoint to, Transport transport, SplitFlagMap map,
		Map<WorldPoint, Set<Transport>> transports)
	{
		if (transport != null)
		{
			boolean startsHere = transport.getOrigin() == null || transport.getOrigin().equals(from);
			return startsHere && to.equals(transport.getDestination()) ? Verdict.TRANSPORT : Verdict.BAD_TRANSPORT;
		}
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		if (from.getPlane() != to.getPlane() || Math.abs(dx) > 1 || Math.abs(dy) > 1 || (dx == 0 && dy == 0))
		{
			return Verdict.NOT_ADJACENT;
		}
		int x = from.getX();
		int y = from.getY();
		int z = from.getPlane();
		if (strictStep(map, x, y, z, dx, dy))
		{
			return Verdict.LEGAL_WALK;
		}
		if (!map.hasRegion(x, y) || !map.hasRegion(to.getX(), to.getY()))
		{
			return Verdict.UNMAPPED_REGION;
		}
		if (CollisionMap.ignoreCollisionPacked.contains(WorldPointUtil.packWorldPoint(from)))
		{
			return Verdict.IGNORE_COLLISION_TILE;
		}
		if (blocked(map, x, y, z) && !blocked(map, to.getX(), to.getY(), z))
		{
			return Verdict.FROM_BLOCKED_TILE;
		}
		boolean cardinal = Math.abs(dx) + Math.abs(dy) == 1;
		if (cardinal && blocked(map, to.getX(), to.getY(), z)
			&& !transports.getOrDefault(to, Collections.emptySet()).isEmpty())
		{
			return Verdict.ONTO_TRANSPORT_ORIGIN;
		}
		return Verdict.ILLEGAL_WALK;
	}

	/**
	 * One walking step by the raw flags alone: flag 0 = can go north from the tile, flag 1 = can go
	 * east. A diagonal needs both cardinal moves in both orders, as in the game.
	 */
	public static boolean strictStep(SplitFlagMap map, int x, int y, int z, int dx, int dy)
	{
		if (dx != 0 && dy != 0)
		{
			return cardinal(map, x, y, z, dx, 0) && cardinal(map, x + dx, y, z, 0, dy)
				&& cardinal(map, x, y, z, 0, dy) && cardinal(map, x, y + dy, z, dx, 0);
		}
		return cardinal(map, x, y, z, dx, dy);
	}

	private static boolean cardinal(SplitFlagMap map, int x, int y, int z, int dx, int dy)
	{
		if (dy == 1)
		{
			return map.get(x, y, z, 0);
		}
		if (dy == -1)
		{
			return map.get(x, y - 1, z, 0);
		}
		if (dx == 1)
		{
			return map.get(x, y, z, 1);
		}
		return map.get(x - 1, y, z, 1);
	}

	public static boolean blocked(SplitFlagMap map, int x, int y, int z)
	{
		return !cardinal(map, x, y, z, 0, 1) && !cardinal(map, x, y, z, 0, -1)
			&& !cardinal(map, x, y, z, 1, 0) && !cardinal(map, x, y, z, -1, 0);
	}
}
