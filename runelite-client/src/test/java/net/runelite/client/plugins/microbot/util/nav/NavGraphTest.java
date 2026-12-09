package net.runelite.client.plugins.microbot.util.nav;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.WorldPointUtil;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class NavGraphTest
{
	private static NavGraph graph;

	@BeforeClass
	public static void load()
	{
		graph = NavGraph.fromResources();
	}

	private static List<NavStep> steps(WorldPoint from)
	{
		List<NavStep> out = new ArrayList<>();
		graph.steps(WorldPointUtil.packWorldPoint(from), null, out);
		return out;
	}

	/** A live-proven Varrock door from docs/walker-qa/door-catalogue-varrock.csv. */
	private static WorldPoint[] varrockDoorEdge()
	{
		DoorRow row = graph.doors().rows().stream()
			.filter(r -> r.objectId == 11780 && r.x == 3242 && r.y == 3412 && r.plane == 0)
			.findFirst().orElseThrow(() -> new AssertionError("door 11780 @ 3242,3412 not in the catalogue"));
		int dx = row.side == 'E' ? 1 : row.side == 'W' ? -1 : 0;
		int dy = row.side == 'N' ? 1 : row.side == 'S' ? -1 : 0;
		return new WorldPoint[]{new WorldPoint(row.x, row.y, 0), new WorldPoint(row.x + dx, row.y + dy, 0)};
	}

	private static WorldPoint[] edgeOf(DoorRow row)
	{
		int dx = row.side == 'E' ? 1 : row.side == 'W' ? -1 : 0;
		int dy = row.side == 'N' ? 1 : row.side == 'S' ? -1 : 0;
		return new WorldPoint[]{new WorldPoint(row.x, row.y, row.plane), new WorldPoint(row.x + dx, row.y + dy, row.plane)};
	}

	@Test
	public void aWindowTheMapLeavesOpenIsBlocked()
	{
		// Review 2026-11-15: the collision dump opens every "wall or door" object, windows included.
		net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap map =
			net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap.fromResources();
		int checked = 0;
		for (DoorRow row : graph.doors().rows())
		{
			if (row.operable() || !"Window".equals(row.name))
			{
				continue;
			}
			WorldPoint[] edge = edgeOf(row);
			boolean mapSaysOpen = net.runelite.client.plugins.microbot.shortestpath.RouteValidity.strictStep(map,
				edge[0].getX(), edge[0].getY(), edge[0].getPlane(), edge[1].getX() - edge[0].getX(), edge[1].getY() - edge[0].getY());
			if (mapSaysOpen)
			{
				EdgeKind kind = graph.edge(edge[0], edge[1]);
				assertTrue("window " + row + " is " + kind, kind == EdgeKind.BLOCKED || kind == EdgeKind.UNKNOWN);
				checked++;
			}
		}
		assertTrue("the shipped map leaves hundreds of windows open: " + checked, checked > 100);
	}

	@Test
	public void aDoorTheMapBakesShutIsStillADoor()
	{
		// The dumper's exclusion list writes some doors as walls (Lumbridge castle, Draynor Manor).
		net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap map =
			net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap.fromResources();
		int checked = 0;
		for (DoorRow row : graph.doors().rows())
		{
			WorldPoint[] edge = edgeOf(row);
			if (row.operable() && !net.runelite.client.plugins.microbot.shortestpath.RouteValidity.strictStep(map,
				edge[0].getX(), edge[0].getY(), edge[0].getPlane(), edge[1].getX() - edge[0].getX(), edge[1].getY() - edge[0].getY())
				&& map.hasRegion(edge[0].getX(), edge[0].getY()) && map.hasRegion(edge[1].getX(), edge[1].getY()))
			{
				EdgeKind kind = graph.edge(edge[0], edge[1]);
				assertTrue("door " + row + " is " + kind, kind == EdgeKind.DOOR || kind == EdgeKind.BLOCKED);
				checked += kind == EdgeKind.DOOR ? 1 : 0;
			}
		}
		assertTrue("some baked-shut doors exist and are doors: " + checked, checked > 50);
	}

	@Test
	public void openGroundIsOpenAndCostsOne()
	{
		WorldPoint ge = new WorldPoint(3164, 3487, 0);
		assertEquals(EdgeKind.OPEN, graph.edge(ge, new WorldPoint(3165, 3487, 0)));
		assertTrue(steps(ge).stream().anyMatch(s -> s.kind == EdgeKind.OPEN && s.cost == 1));
	}

	@Test
	public void aWallIsBlocked()
	{
		for (int x = 3200; x < 3260; x++)
		{
			for (int y = 3200; y < 3260; y++)
			{
				WorldPoint a = new WorldPoint(x, y, 0);
				WorldPoint b = new WorldPoint(x + 1, y, 0);
				if (graph.standable(WorldPointUtil.packWorldPoint(a)) && graph.standable(WorldPointUtil.packWorldPoint(b))
					&& graph.edge(a, b) == EdgeKind.BLOCKED)
				{
					final int target = WorldPointUtil.packWorldPoint(b);
					assertFalse(steps(a).stream().anyMatch(s -> s.toPacked == target));
					return;
				}
			}
		}
		throw new AssertionError("no wall between two standable tiles found in Lumbridge");
	}

	@Test
	public void aCataloguedDoorEdgeIsADoor()
	{
		WorldPoint[] edge = varrockDoorEdge();
		assertEquals(EdgeKind.DOOR, graph.edge(edge[0], edge[1]));
		assertEquals(EdgeKind.DOOR, graph.edge(edge[1], edge[0]));
		final int target = WorldPointUtil.packWorldPoint(edge[1]);
		NavStep step = steps(edge[0]).stream().filter(s -> s.toPacked == target).findFirst().orElse(null);
		assertNotNull("the door step is offered", step);
		assertEquals(5, step.cost);
		assertNotNull(step.door);
	}

	@Test
	public void diagonalsNeverPassThroughADoor()
	{
		WorldPoint[] edge = varrockDoorEdge();
		int dx = edge[1].getX() - edge[0].getX();
		int dy = edge[1].getY() - edge[0].getY();
		// The two diagonals that would cut the corner through the doorway.
		WorldPoint left = new WorldPoint(edge[1].getX() + (dx == 0 ? 1 : 0), edge[1].getY() + (dy == 0 ? 1 : 0), 0);
		WorldPoint right = new WorldPoint(edge[1].getX() - (dx == 0 ? 1 : 0), edge[1].getY() - (dy == 0 ? 1 : 0), 0);
		assertNotEquals(EdgeKind.OPEN, graph.edge(edge[0], left));
		assertNotEquals(EdgeKind.OPEN, graph.edge(edge[0], right));
	}

	@Test
	public void theAlKharidTollGateIsBlocked()
	{
		// blocked_edges.tsv: the gate is a cache door with an Open action, but crossing it costs 10gp.
		assertEquals(EdgeKind.BLOCKED, graph.edge(new WorldPoint(3267, 3227, 0), new WorldPoint(3268, 3227, 0)));
		assertEquals(EdgeKind.BLOCKED, graph.edge(new WorldPoint(3268, 3228, 0), new WorldPoint(3267, 3228, 0)));
	}

	@Test
	public void lumbridgeCastleStairsAreStairs()
	{
		WorldPoint ground = new WorldPoint(3205, 3209, 0);
		WorldPoint first = new WorldPoint(3205, 3209, 1);
		assertEquals(EdgeKind.STAIRS, graph.edge(ground, first));
		final int target = WorldPointUtil.packWorldPoint(first);
		NavStep step = steps(ground).stream().filter(s -> s.toPacked == target).findFirst().orElse(null);
		assertNotNull(step);
		assertEquals(EdgeKind.STAIRS, step.kind);
		assertNotNull(step.stairs);
		assertTrue("a stairs step costs at least one tick", step.cost >= 1);
	}

	@Test
	public void rowsWithRequirementsAreNotStairs()
	{
		for (Set<Transport> atOrigin : Transport.loadAllFromResources().values())
		{
			for (Transport transport : atOrigin)
			{
				if (transport.getOrigin() == null || transport.getAction() == null
					|| !transport.getAction().startsWith("Climb") || DoorCatalogue.requirementFree(transport))
				{
					continue;
				}
				assertNotEquals(transport.getDisplayInfo() + " @ " + transport.getOrigin(),
					EdgeKind.STAIRS, graph.edge(transport.getOrigin(), transport.getDestination()));
				assertTrue(graph.hasExcludedTransport(WorldPointUtil.packWorldPoint(transport.getOrigin())));
				return;
			}
		}
		throw new AssertionError("no climb row with requirements found in transports.tsv");
	}

	@Test
	public void overlayBlocksAnEdge()
	{
		WorldPoint a = new WorldPoint(3164, 3487, 0);
		WorldPoint b = new WorldPoint(3165, 3487, 0);
		final long blocked = DoorCatalogue.edgeKey(a, b);
		final int target = WorldPointUtil.packWorldPoint(b);
		List<NavStep> out = new ArrayList<>();
		graph.steps(WorldPointUtil.packWorldPoint(a), key -> key == blocked, out);
		assertFalse(out.stream().anyMatch(s -> s.toPacked == target));
		// The diagonal that needs that cardinal edge goes too.
		final int diagonal = WorldPointUtil.packWorldPoint(3165, 3488, 0);
		assertFalse(out.stream().anyMatch(s -> s.toPacked == diagonal));
	}

	@Test
	public void aBlockedTileHasNoWalkStepsOut()
	{
		for (int x = 3200; x < 3260; x++)
		{
			for (int y = 3200; y < 3260; y++)
			{
				if (!graph.standable(WorldPointUtil.packWorldPoint(x, y, 0)))
				{
					assertFalse("no walk-off-a-blocked-tile exemption at " + x + "," + y,
						steps(new WorldPoint(x, y, 0)).stream().anyMatch(s -> s.kind == EdgeKind.OPEN || s.kind == EdgeKind.DOOR));
					return;
				}
			}
		}
		throw new AssertionError("no blocked tile found in Lumbridge");
	}

	@Test
	public void anUnmappedRegionIsUnknownAndNotTraversable()
	{
		WorldPoint nowhere = new WorldPoint(200, 200, 0);
		assertEquals(EdgeKind.UNKNOWN, graph.edge(nowhere, new WorldPoint(201, 200, 0)));
		assertTrue(steps(nowhere).isEmpty());
		assertFalse(graph.standable(WorldPointUtil.packWorldPoint(nowhere)));
	}
}
