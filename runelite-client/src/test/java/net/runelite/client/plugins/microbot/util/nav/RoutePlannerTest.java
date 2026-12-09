package net.runelite.client.plugins.microbot.util.nav;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.WorldPointUtil;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class RoutePlannerTest
{
	private static final WorldPoint GRAND_EXCHANGE = new WorldPoint(3164, 3487, 0);
	private static final WorldPoint VARROCK_WEST_BANK = new WorldPoint(3185, 3436, 0);
	private static final WorldPoint LUMBRIDGE = new WorldPoint(3222, 3218, 0);

	private static NavGraph graph;
	private static RoutePlanner planner;

	@BeforeClass
	public static void load()
	{
		graph = NavGraph.fromResources();
		planner = new RoutePlanner(graph);
	}

	private static PlanResult plan(WorldPoint from, WorldPoint to, int distance)
	{
		return planner.plan(from, to, distance, null, null);
	}

	/** Legs chain end to start, walk legs have at least two tiles, and the tiles are the legs joined. */
	private static void assertWellFormed(Route route)
	{
		List<WorldPoint> joined = new ArrayList<>();
		WorldPoint previousEnd = null;
		int cost = 0;
		for (Leg leg : route.legs())
		{
			List<WorldPoint> tiles = leg.tiles();
			assertTrue("a leg has at least two tiles: " + leg, tiles.size() >= 2);
			if (previousEnd != null)
			{
				assertEquals("legs chain", previousEnd, tiles.get(0));
			}
			joined.addAll(previousEnd == null ? tiles : tiles.subList(1, tiles.size()));
			previousEnd = tiles.get(tiles.size() - 1);
			if (leg instanceof Leg.WalkLeg)
			{
				cost += tiles.size() - 1;
				for (int i = 1; i < tiles.size(); i++)
				{
					assertEquals(EdgeKind.OPEN, graph.edge(tiles.get(i - 1), tiles.get(i)));
				}
			}
			else if (leg instanceof Leg.DoorLeg)
			{
				cost += 1 + NavGraph.DOOR_PENALTY;
				assertEquals(EdgeKind.DOOR, graph.edge(tiles.get(0), tiles.get(1)));
			}
			else
			{
				Leg.StairsLeg stairs = (Leg.StairsLeg) leg;
				cost += stairs.row.getDuration() > 0 ? stairs.row.getDuration() : NavGraph.DEFAULT_STAIRS_COST;
				assertEquals(EdgeKind.STAIRS, graph.edge(tiles.get(0), tiles.get(1)));
			}
		}
		if (!route.legs().isEmpty())
		{
			assertEquals(joined, route.tiles());
		}
		assertEquals("cost is steps, plus 4 per door, plus stairs durations", cost, route.cost());
	}

	@Test
	public void plansAcrossOpenGround()
	{
		PlanResult result = plan(GRAND_EXCHANGE, VARROCK_WEST_BANK, 0);

		assertEquals(PlanResult.Status.ROUTE, result.status());
		List<WorldPoint> tiles = result.route().tiles();
		assertEquals(GRAND_EXCHANGE, tiles.get(0));
		assertEquals(VARROCK_WEST_BANK, tiles.get(tiles.size() - 1));
		assertWellFormed(result.route());
	}

	@Test
	public void alreadyWithinDistanceIsAnEmptyRoute()
	{
		PlanResult result = plan(GRAND_EXCHANGE, new WorldPoint(3166, 3487, 0), 3);

		assertEquals(PlanResult.Status.ROUTE, result.status());
		assertTrue(result.route().legs().isEmpty());
		assertEquals(0, result.route().cost());
		assertEquals(List.of(GRAND_EXCHANGE), result.route().tiles());
	}

	@Test
	public void routesThroughADoorSplitIntoLegsAtTheDoor()
	{
		// Both tiles of a live-proven Varrock door: whichever is indoors needs the door (or another).
		DoorRow row = graph.doors().rows().stream()
			.filter(r -> r.objectId == 11780 && r.x == 3242 && r.y == 3412 && r.plane == 0).findFirst().get();
		int dx = row.side == 'E' ? 1 : row.side == 'W' ? -1 : 0;
		int dy = row.side == 'N' ? 1 : row.side == 'S' ? -1 : 0;
		int doorLegs = 0;
		for (WorldPoint target : List.of(new WorldPoint(row.x, row.y, 0), new WorldPoint(row.x + dx, row.y + dy, 0)))
		{
			PlanResult result = plan(new WorldPoint(3213, 3424, 0), target, 0);
			assertEquals("to " + target, PlanResult.Status.ROUTE, result.status());
			assertWellFormed(result.route());
			doorLegs += result.route().legs().stream().filter(leg -> leg instanceof Leg.DoorLeg).count();
		}
		assertTrue("one side of that door is indoors, so at least one route crosses a door", doorLegs >= 1);
	}

	@Test
	public void climbsTheLumbridgeCastleStairs()
	{
		PlanResult result = plan(LUMBRIDGE, new WorldPoint(3208, 3220, 2), 2);

		assertEquals(PlanResult.Status.ROUTE, result.status());
		assertWellFormed(result.route());
		// One climb if the staircase offers "Top-floor", two otherwise.
		assertTrue(result.route().legs().stream().anyMatch(leg -> leg instanceof Leg.StairsLeg));
		assertEquals(2, result.route().tiles().get(result.route().tiles().size() - 1).getPlane());
	}

	@Test
	public void theWalkEndsOnTheTargetsSideOfAWall()
	{
		// Review 2026-11-15: "within 3 of a tile indoors" must not mean the street outside the wall.
		DoorRow row = graph.doors().rows().stream()
			.filter(r -> r.objectId == 11780 && r.x == 3242 && r.y == 3412 && r.plane == 0).findFirst().get();
		int dx = row.side == 'E' ? 1 : row.side == 'W' ? -1 : 0;
		int dy = row.side == 'N' ? 1 : row.side == 'S' ? -1 : 0;
		for (WorldPoint target : List.of(new WorldPoint(row.x, row.y, 0), new WorldPoint(row.x + dx, row.y + dy, 0)))
		{
			PlanResult result = plan(new WorldPoint(3213, 3424, 0), target, 3);
			assertEquals(PlanResult.Status.ROUTE, result.status());
			WorldPoint end = result.route().tiles().get(result.route().tiles().size() - 1);
			// From where the walk ends, the target is a short walk away with no door or wall between.
			PlanResult last = plan(end, target, 0);
			assertEquals(PlanResult.Status.ROUTE, last.status());
			assertTrue("end " + end + " is " + last.route().cost() + " ticks from " + target, last.route().cost() <= 6);
			assertTrue(last.route().legs().stream().allMatch(leg -> leg instanceof Leg.WalkLeg));
		}
	}

	@Test
	public void blockedTargetEndsOnTheNearestStandableTile()
	{
		WorldPoint blocked = blockedTileWithStandableNeighbour();

		PlanResult near = plan(LUMBRIDGE, blocked, 1);
		assertEquals(PlanResult.Status.ROUTE, near.status());
		WorldPoint end = near.route().tiles().get(near.route().tiles().size() - 1);
		assertTrue(end.distanceTo2D(blocked) <= 1);
		assertTrue(graph.standable(WorldPointUtil.packWorldPoint(end)));

		PlanResult exact = plan(LUMBRIDGE, blocked, 0);
		assertNotEquals(PlanResult.Status.ROUTE, exact.status());
		assertTrue(exact.reason(), exact.reason().contains("stand"));
	}

	@Test
	public void startOnABlockedTileCanStepOff()
	{
		WorldPoint blocked = blockedTileWithStandableNeighbour();

		PlanResult result = plan(blocked, LUMBRIDGE, 0);

		assertEquals(PlanResult.Status.ROUTE, result.status());
		assertEquals(blocked, result.route().tiles().get(0));
	}

	@Test
	public void anIslandTargetNeedsATransport()
	{
		PlanResult result = plan(LUMBRIDGE, new WorldPoint(2925, 3145, 0), 5);

		assertEquals(result.reason(), PlanResult.Status.NEEDS_TRANSPORT, result.status());
	}

	@Test
	public void aSealedPocketIsNoRoute()
	{
		WorldPoint sealed = sealedPocketTile();

		PlanResult result = plan(LUMBRIDGE, sealed, 0);

		assertEquals(result.reason(), PlanResult.Status.NO_ROUTE, result.status());
	}

	@Test
	public void anUnmappedTargetSaysSo()
	{
		assertEquals(PlanResult.Status.TARGET_UNMAPPED, plan(LUMBRIDGE, new WorldPoint(200, 200, 0), 0).status());
	}

	@Test
	public void overlayForcesADifferentRoute()
	{
		Route first = plan(GRAND_EXCHANGE, VARROCK_WEST_BANK, 0).route();
		List<WorldPoint> tiles = first.tiles();
		final Set<Long> blocked = new HashSet<>();
		// Block every edge of the first route's middle third.
		for (int i = tiles.size() / 3; i < 2 * tiles.size() / 3; i++)
		{
			blocked.add(DoorCatalogue.edgeKey(tiles.get(i), tiles.get(i + 1)));
		}

		PlanResult second = planner.plan(GRAND_EXCHANGE, VARROCK_WEST_BANK, 0, blocked::contains, null);

		assertEquals(PlanResult.Status.ROUTE, second.status());
		List<WorldPoint> replanned = second.route().tiles();
		for (int i = 1; i < replanned.size(); i++)
		{
			assertFalse(blocked.contains(DoorCatalogue.edgeKey(replanned.get(i - 1), replanned.get(i))));
		}
		assertTrue(second.route().cost() >= first.cost());
	}

	@Test
	public void boxLimitsTheSearch()
	{
		int[] wide = {3100, 3400, 3250, 3520};
		assertEquals(PlanResult.Status.ROUTE, planner.plan(GRAND_EXCHANGE, VARROCK_WEST_BANK, 0, null, wide).status());

		int[] tooSmall = {3150, 3470, 3180, 3500};
		PlanResult boxed = planner.plan(GRAND_EXCHANGE, VARROCK_WEST_BANK, 0, null, tooSmall);
		assertNotEquals(PlanResult.Status.ROUTE, boxed.status());
		assertTrue("search stayed inside the box: " + boxed.nodes(), boxed.nodes() <= 31 * 31);
	}

	private static WorldPoint blockedTileWithStandableNeighbour()
	{
		for (int x = 3215; x < 3240; x++)
		{
			for (int y = 3210; y < 3235; y++)
			{
				if (!graph.standable(WorldPointUtil.packWorldPoint(x, y, 0))
					&& graph.standable(WorldPointUtil.packWorldPoint(x + 1, y, 0))
					&& plan(LUMBRIDGE, new WorldPoint(x + 1, y, 0), 0).status() == PlanResult.Status.ROUTE)
				{
					return new WorldPoint(x, y, 0);
				}
			}
		}
		throw new AssertionError("no blocked tile beside a reachable one near Lumbridge");
	}

	/** A standable tile whose whole connected area is tiny and has no way out the graph refuses. */
	private static WorldPoint sealedPocketTile()
	{
		List<NavStep> steps = new ArrayList<>();
		for (int x = 3180; x < 3260; x++)
		{
			for (int y = 3190; y < 3260; y++)
			{
				int start = WorldPointUtil.packWorldPoint(x, y, 0);
				if (!graph.standable(start))
				{
					continue;
				}
				Set<Integer> seen = new HashSet<>();
				ArrayDeque<Integer> queue = new ArrayDeque<>();
				seen.add(start);
				queue.add(start);
				boolean excluded = false;
				while (!queue.isEmpty() && seen.size() <= 40)
				{
					int tile = queue.poll();
					excluded |= graph.hasExcludedTransport(tile);
					graph.steps(tile, null, steps);
					for (NavStep step : steps)
					{
						if (seen.add(step.toPacked))
						{
							queue.add(step.toPacked);
						}
					}
				}
				if (queue.isEmpty() && seen.size() <= 40 && !excluded)
				{
					return new WorldPoint(x, y, 0);
				}
			}
		}
		throw new AssertionError("no sealed pocket found around Lumbridge");
	}
}
