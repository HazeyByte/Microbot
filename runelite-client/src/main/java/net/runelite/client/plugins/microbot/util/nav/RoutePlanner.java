package net.runelite.client.plugins.microbot.util.nav;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Predicate;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.WorldPointUtil;

/**
 * Cheapest route over a {@link NavGraph}: uniform-cost search, a tile is settled when it is taken
 * off the queue. No heuristic, because climbs can land thousands of tiles away (dungeons).
 */
public final class RoutePlanner
{
	static final int NODE_CAP = 2_000_000;
	static final long TIME_CAP_NANOS = 5_000_000_000L;
	/** How far the look-back from the target goes before giving up on a quick "unreachable" answer. */
	static final int TARGET_PROBE_CAP = 150_000;
	private static final int NO_PARENT = Integer.MIN_VALUE;

	private final NavGraph graph;

	public RoutePlanner(NavGraph graph)
	{
		this.graph = graph;
	}

	/**
	 * @param blockedOverlay edges learned blocked this walk ({@link DoorCatalogue#edgeKey}); may be null
	 * @param box            {@code {minX, minY, maxX, maxY}} the walk steps must stay inside; null = anywhere
	 */
	public PlanResult plan(WorldPoint start, WorldPoint target, int distance, Predicate<Long> blockedOverlay, int[] box)
	{
		long began = System.nanoTime();
		int startPacked = WorldPointUtil.packWorldPoint(start);
		if (graph.edge(target, new WorldPoint(target.getX() + 1, target.getY(), target.getPlane())) == EdgeKind.UNKNOWN
			&& !graph.standable(WorldPointUtil.packWorldPoint(target)))
		{
			return new PlanResult(PlanResult.Status.TARGET_UNMAPPED, null,
				"no collision data at " + describe(target), System.nanoTime() - began, 0);
		}
		IntSet goals = goals(target, distance, blockedOverlay);
		if (goals.size() == 0)
		{
			return new PlanResult(PlanResult.Status.NO_ROUTE, null,
				"no tile to stand on within " + distance + " of " + describe(target), System.nanoTime() - began, 0);
		}
		if (goals.contains(startPacked))
		{
			return new PlanResult(PlanResult.Status.ROUTE, new Route(Collections.emptyList(), List.of(start), 0),
				"already there", System.nanoTime() - began, 0);
		}
		PlanResult unreachable = probeFromTarget(goals, startPacked, blockedOverlay, target, began);
		if (unreachable != null)
		{
			return unreachable;
		}

		IntIntMap cost = new IntIntMap(1 << 14);
		IntIntMap parent = new IntIntMap(1 << 14);
		IntSet settled = new IntSet(1 << 14);
		// Queue entries: cost in the high 32 bits, tile in the low 32.
		PriorityQueue<Long> queue = new PriorityQueue<>(1024);
		cost.put(startPacked, 0);
		parent.put(startPacked, NO_PARENT);
		queue.add(entry(0, startPacked));
		if (!graph.standable(startPacked))
		{
			// Standing on scenery (a fairy ring, a booth): the one place a step off a blocked tile is allowed.
			settled.add(startPacked);
			queue.clear();
			for (int[] d : new int[][]{{0, 1}, {1, 0}, {0, -1}, {-1, 0}})
			{
				int neighbour = WorldPointUtil.packWorldPoint(start.getX() + d[0], start.getY() + d[1], start.getPlane());
				if (graph.standable(neighbour))
				{
					cost.put(neighbour, 1);
					parent.put(neighbour, startPacked);
					queue.add(entry(1, neighbour));
				}
			}
		}

		List<NavStep> steps = new ArrayList<>(10);
		boolean sawExcludedTransport = false;
		int nodes = 0;
		while (!queue.isEmpty())
		{
			long head = queue.poll();
			int tile = (int) head;
			if (!settled.add(tile))
			{
				continue;
			}
			nodes++;
			if (goals.contains(tile))
			{
				return new PlanResult(PlanResult.Status.ROUTE, build(tile, parent, cost.get(tile), blockedOverlay),
					"route", System.nanoTime() - began, nodes);
			}
			if (nodes >= NODE_CAP || ((nodes & 4095) == 0 && System.nanoTime() - began > TIME_CAP_NANOS))
			{
				return new PlanResult(PlanResult.Status.SEARCH_LIMIT, null,
					"search stopped after " + nodes + " tiles", System.nanoTime() - began, nodes);
			}
			sawExcludedTransport |= graph.hasExcludedTransport(tile);
			int base = (int) (head >>> 32);
			graph.steps(tile, blockedOverlay, steps);
			for (NavStep step : steps)
			{
				if (settled.contains(step.toPacked) || (step.kind != EdgeKind.STAIRS && outside(step.toPacked, box)))
				{
					continue;
				}
				int next = base + step.cost;
				if (!cost.containsKey(step.toPacked) || next < cost.get(step.toPacked))
				{
					cost.put(step.toPacked, next);
					parent.put(step.toPacked, tile);
					queue.add(entry(next, step.toPacked));
				}
			}
		}
		return sawExcludedTransport
			? new PlanResult(PlanResult.Status.NEEDS_TRANSPORT, null,
				"no route on foot to " + describe(target) + "; a transport this walker does not use is on the way",
				System.nanoTime() - began, nodes)
			: new PlanResult(PlanResult.Status.NO_ROUTE, null, "no route to " + describe(target),
				System.nanoTime() - began, nodes);
	}

	/**
	 * Where the walk may end. A target you can stand on: the tiles within {@code distance} that connect
	 * to it without leaving that square, so "within 3 of the bank booth" never means the far side of the
	 * wall. A target you cannot stand on (scenery): every standable tile within {@code distance}.
	 */
	private IntSet goals(WorldPoint target, int distance, Predicate<Long> overlay)
	{
		IntSet goals = new IntSet(64);
		int targetPacked = WorldPointUtil.packWorldPoint(target);
		if (!graph.standable(targetPacked))
		{
			for (int dx = -distance; dx <= distance; dx++)
			{
				for (int dy = -distance; dy <= distance; dy++)
				{
					int tile = WorldPointUtil.packWorldPoint(target.getX() + dx, target.getY() + dy, target.getPlane());
					if (graph.standable(tile))
					{
						goals.add(tile);
					}
				}
			}
			return goals;
		}
		ArrayDeque<Integer> queue = new ArrayDeque<>();
		List<NavStep> steps = new ArrayList<>(10);
		goals.add(targetPacked);
		queue.add(targetPacked);
		while (!queue.isEmpty())
		{
			graph.steps(queue.poll(), overlay, steps);
			for (NavStep step : steps)
			{
				// Open ground only: a door or a climb between you and the target is not "there".
				if (step.kind == EdgeKind.OPEN
					&& Math.abs(WorldPointUtil.unpackWorldX(step.toPacked) - target.getX()) <= distance
					&& Math.abs(WorldPointUtil.unpackWorldY(step.toPacked) - target.getY()) <= distance
					&& goals.add(step.toPacked))
				{
					queue.add(step.toPacked);
				}
			}
		}
		return goals;
	}

	/**
	 * A quick look back from the target. If the area the target sits in is small and does not contain
	 * the start, the answer is known without flooding the whole map from the start. Walk steps are
	 * the same both ways; one-way climbs make this an approximation, so an inconclusive or "reached"
	 * probe decides nothing.
	 */
	private PlanResult probeFromTarget(IntSet goals, int startPacked, Predicate<Long> overlay, WorldPoint target, long began)
	{
		if (!graph.standable(startPacked))
		{
			// The start steps off scenery by an exemption no look-back can see.
			return null;
		}
		IntSet seen = new IntSet(1 << 12);
		ArrayDeque<Integer> queue = new ArrayDeque<>();
		goals.forEach(tile -> {
			seen.add(tile);
			queue.add(tile);
		});
		List<NavStep> steps = new ArrayList<>(10);
		boolean excluded = false;
		boolean oneWayIn = false;
		while (!queue.isEmpty())
		{
			int tile = queue.poll();
			if (tile == startPacked || seen.size() > TARGET_PROBE_CAP)
			{
				return null;
			}
			excluded |= graph.hasExcludedTransport(tile);
			// A climb that lands here may start in an area this look-back never reaches.
			oneWayIn |= graph.isStairsDestination(tile);
			graph.steps(tile, overlay, steps);
			for (NavStep step : steps)
			{
				oneWayIn |= step.kind == EdgeKind.STAIRS;
				if (seen.add(step.toPacked))
				{
					queue.add(step.toPacked);
				}
			}
		}
		if (oneWayIn)
		{
			// A climb leaves this area, so one may also lead in from elsewhere: let the real search decide.
			return null;
		}
		return excluded
			? new PlanResult(PlanResult.Status.NEEDS_TRANSPORT, null,
				describe(target) + " is in an area only a transport this walker does not use can reach",
				System.nanoTime() - began, seen.size())
			: new PlanResult(PlanResult.Status.NO_ROUTE, null,
				describe(target) + " is walled off: nothing leads into the " + seen.size() + " tiles around it",
				System.nanoTime() - began, seen.size());
	}

	private Route build(int goal, IntIntMap parent, int cost, Predicate<Long> overlay)
	{
		List<WorldPoint> tiles = new ArrayList<>();
		for (int tile = goal; tile != NO_PARENT; tile = parent.get(tile))
		{
			tiles.add(WorldPointUtil.unpackWorldPoint(tile));
		}
		Collections.reverse(tiles);

		List<Leg> legs = new ArrayList<>();
		List<WorldPoint> walk = new ArrayList<>();
		List<NavStep> steps = new ArrayList<>(10);
		for (int i = 1; i < tiles.size(); i++)
		{
			WorldPoint from = tiles.get(i - 1);
			WorldPoint to = tiles.get(i);
			NavStep step = stepBetween(from, to, overlay, steps);
			if (step != null && step.kind != EdgeKind.OPEN)
			{
				if (walk.size() >= 2)
				{
					legs.add(new Leg.WalkLeg(walk));
				}
				walk = new ArrayList<>();
				legs.add(step.kind == EdgeKind.DOOR
					? new Leg.DoorLeg(from, to, step.door)
					: new Leg.StairsLeg(from, to, step.stairs));
				continue;
			}
			// OPEN, or the allowed first step off a blocked start tile.
			if (walk.isEmpty())
			{
				walk.add(from);
			}
			walk.add(to);
		}
		if (walk.size() >= 2)
		{
			legs.add(new Leg.WalkLeg(walk));
		}
		return new Route(legs, tiles, cost);
	}

	private NavStep stepBetween(WorldPoint from, WorldPoint to, Predicate<Long> overlay, List<NavStep> scratch)
	{
		int target = WorldPointUtil.packWorldPoint(to);
		graph.steps(WorldPointUtil.packWorldPoint(from), overlay, scratch);
		NavStep best = null;
		for (NavStep step : scratch)
		{
			if (step.toPacked == target && (best == null || step.cost < best.cost))
			{
				best = step;
			}
		}
		return best;
	}

	private static boolean outside(int packed, int[] box)
	{
		if (box == null)
		{
			return false;
		}
		int x = WorldPointUtil.unpackWorldX(packed);
		int y = WorldPointUtil.unpackWorldY(packed);
		return x < box[0] || y < box[1] || x > box[2] || y > box[3];
	}

	private static long entry(int cost, int tile)
	{
		return ((long) cost << 32) | (tile & 0xFFFFFFFFL);
	}

	private static String describe(WorldPoint point)
	{
		return point.getX() + "," + point.getY() + "," + point.getPlane();
	}

	/** Open-addressing int set; Integer.MIN_VALUE is never a tile. */
	static final class IntSet
	{
		private int[] keys;
		private int size;

		IntSet(int capacity)
		{
			keys = new int[Integer.highestOneBit(Math.max(16, capacity) - 1) << 1];
			Arrays.fill(keys, NO_PARENT);
		}

		boolean add(int key)
		{
			if (size * 2 >= keys.length)
			{
				int[] old = keys;
				keys = new int[old.length * 2];
				Arrays.fill(keys, NO_PARENT);
				size = 0;
				for (int k : old)
				{
					if (k != NO_PARENT)
					{
						add(k);
					}
				}
			}
			int i = slot(key);
			if (keys[i] == key)
			{
				return false;
			}
			keys[i] = key;
			size++;
			return true;
		}

		boolean contains(int key)
		{
			return keys[slot(key)] == key;
		}

		int size()
		{
			return size;
		}

		void forEach(java.util.function.IntConsumer consumer)
		{
			for (int k : keys)
			{
				if (k != NO_PARENT)
				{
					consumer.accept(k);
				}
			}
		}

		private int slot(int key)
		{
			int mask = keys.length - 1;
			int i = (key * 0x9E3779B9 >>> 7) & mask;
			while (keys[i] != NO_PARENT && keys[i] != key)
			{
				i = (i + 1) & mask;
			}
			return i;
		}
	}

	/** Open-addressing int to int map. */
	static final class IntIntMap
	{
		private int[] keys;
		private int[] values;
		private int size;

		IntIntMap(int capacity)
		{
			int length = Integer.highestOneBit(Math.max(16, capacity) - 1) << 1;
			keys = new int[length];
			values = new int[length];
			Arrays.fill(keys, NO_PARENT);
		}

		void put(int key, int value)
		{
			if (size * 2 >= keys.length)
			{
				int[] oldKeys = keys;
				int[] oldValues = values;
				keys = new int[oldKeys.length * 2];
				values = new int[oldKeys.length * 2];
				Arrays.fill(keys, NO_PARENT);
				size = 0;
				for (int i = 0; i < oldKeys.length; i++)
				{
					if (oldKeys[i] != NO_PARENT)
					{
						put(oldKeys[i], oldValues[i]);
					}
				}
			}
			int i = slot(key);
			if (keys[i] != key)
			{
				keys[i] = key;
				size++;
			}
			values[i] = value;
		}

		boolean containsKey(int key)
		{
			return keys[slot(key)] == key;
		}

		int get(int key)
		{
			return values[slot(key)];
		}

		private int slot(int key)
		{
			int mask = keys.length - 1;
			int i = (key * 0x9E3779B9 >>> 7) & mask;
			while (keys[i] != NO_PARENT && keys[i] != key)
			{
				i = (i + 1) & mask;
			}
			return i;
		}
	}
}
