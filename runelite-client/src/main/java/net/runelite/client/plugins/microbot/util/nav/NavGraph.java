package net.runelite.client.plugins.microbot.util.nav;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.PrimitiveIntHashMap;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathPlugin;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.WorldPointUtil;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap;

/**
 * The navigation model: what connects one tile to the next. A connection is OPEN only when the raw
 * collision flags prove it; a door or gate on the edge makes it DOOR; hand-curated blocks and
 * anything unproven are BLOCKED or UNKNOWN. There are no "trust me" exemptions.
 */
public final class NavGraph
{
	static final int DOOR_PENALTY = 4;
	static final int DEFAULT_STAIRS_COST = 3;
	private static final Object BLOCKED_MARK = new Object();
	private static final Set<String> STAIR_ACTIONS = Set.of(
		"walk-up", "walk-down", "go-up", "go-down", "descend", "ascend", "top-floor", "bottom-floor");
	private static final int[][] DIRECTIONS = {
		{0, 1}, {1, 0}, {0, -1}, {-1, 0}, {1, 1}, {1, -1}, {-1, -1}, {-1, 1}};

	private final SplitFlagMap map;
	private final DoorCatalogue doors;
	/** Per tile, what sits on its north / east edge: a DoorRow or BLOCKED_MARK. */
	private final PrimitiveIntHashMap<Object> northEdge = new PrimitiveIntHashMap<>(8192);
	private final PrimitiveIntHashMap<Object> eastEdge = new PrimitiveIntHashMap<>(8192);
	private final PrimitiveIntHashMap<List<Transport>> stairs = new PrimitiveIntHashMap<>(4096);
	private final Set<Integer> excludedTransportTiles = new HashSet<>();
	private final Set<Integer> stairsDestinations = new HashSet<>();

	public NavGraph(SplitFlagMap map, DoorCatalogue doors, Map<WorldPoint, Set<Transport>> transports,
		Set<Long> blockedEdges)
	{
		this.map = map;
		this.doors = doors;
		for (DoorRow row : doors.rows())
		{
			int dx = row.side == 'E' ? 1 : row.side == 'W' ? -1 : 0;
			int dy = row.side == 'N' ? 1 : row.side == 'S' ? -1 : 0;
			// A solid wall with no Open or Close action (a window) can never be crossed.
			mark(row.x, row.y, row.plane, dx, dy, row.operable() ? row : BLOCKED_MARK);
		}
		for (long edge : blockedEdges)
		{
			int low = (int) (edge >>> 32);
			int high = (int) edge;
			mark(WorldPointUtil.unpackWorldX(low), WorldPointUtil.unpackWorldY(low), WorldPointUtil.unpackWorldPlane(low),
				WorldPointUtil.unpackWorldX(high) - WorldPointUtil.unpackWorldX(low),
				WorldPointUtil.unpackWorldY(high) - WorldPointUtil.unpackWorldY(low), BLOCKED_MARK);
		}
		for (Map.Entry<WorldPoint, Set<Transport>> entry : transports.entrySet())
		{
			if (entry.getKey() == null)
			{
				continue;
			}
			int origin = WorldPointUtil.packWorldPoint(entry.getKey());
			for (Transport transport : entry.getValue())
			{
				if (isStairs(transport))
				{
					List<Transport> rows = stairs.get(origin);
					if (rows == null)
					{
						rows = new ArrayList<>(2);
						stairs.put(origin, rows);
					}
					rows.add(transport);
					stairsDestinations.add(WorldPointUtil.packWorldPoint(transport.getDestination()));
				}
				else if (!isMergedDoor(transport))
				{
					excludedTransportTiles.add(origin);
				}
			}
		}
	}

	public static NavGraph fromResources()
	{
		return new NavGraph(SplitFlagMap.fromResources(), DoorCatalogue.fromResources(),
			Transport.loadAllFromResources(), loadBlockedEdges());
	}

	public DoorCatalogue doors()
	{
		return doors;
	}

	/** A climb that needs nothing, wherever it lands. */
	static boolean isStairs(Transport transport)
	{
		String action = transport.getAction();
		if (action == null || transport.getOrigin() == null || transport.getDestination() == null
			|| !DoorCatalogue.requirementFree(transport))
		{
			return false;
		}
		String lower = action.toLowerCase(Locale.ROOT);
		return lower.startsWith("climb") || STAIR_ACTIONS.contains(lower);
	}

	private static boolean isMergedDoor(Transport transport)
	{
		return DoorCatalogue.isPlainDoorRow(transport);
	}

	private void mark(int x, int y, int plane, int dx, int dy, Object what)
	{
		if (Math.abs(dx) + Math.abs(dy) != 1)
		{
			return;
		}
		// North edge of (x, y) is the south edge of (x, y + 1); east likewise.
		PrimitiveIntHashMap<Object> edges = dy != 0 ? northEdge : eastEdge;
		int tile = WorldPointUtil.packWorldPoint(dx == -1 ? x - 1 : x, dy == -1 ? y - 1 : y, plane);
		// A block (hand-curated, or a solid wall nobody can open) wins over a door on the same edge.
		if (what == BLOCKED_MARK || edges.get(tile) == null)
		{
			edges.put(tile, what);
		}
	}

	private Object marked(int x, int y, int z, int dx, int dy)
	{
		return dy != 0
			? northEdge.get(WorldPointUtil.packWorldPoint(x, dy == -1 ? y - 1 : y, z))
			: eastEdge.get(WorldPointUtil.packWorldPoint(dx == -1 ? x - 1 : x, y, z));
	}

	/** Raw flags: flag 0 = can go north from the tile, flag 1 = can go east. */
	private boolean flagsAllow(int x, int y, int z, int dx, int dy)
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

	/** A tile you can stand on: mapped, and not walled in on all four sides. */
	public boolean standable(int packed)
	{
		int x = WorldPointUtil.unpackWorldX(packed);
		int y = WorldPointUtil.unpackWorldY(packed);
		int z = WorldPointUtil.unpackWorldPlane(packed);
		return map.hasRegion(x, y) && (flagsAllow(x, y, z, 0, 1) || flagsAllow(x, y, z, 0, -1)
			|| flagsAllow(x, y, z, 1, 0) || flagsAllow(x, y, z, -1, 0));
	}

	/** A transport starts here that this graph refuses (a requirement, or not a climb or plain door). */
	public boolean hasExcludedTransport(int packed)
	{
		return excludedTransportTiles.contains(packed);
	}

	/** A climb lands here, possibly from an area a look-back from this tile never sees. */
	public boolean isStairsDestination(int packed)
	{
		return stairsDestinations.contains(packed);
	}

	private EdgeKind cardinal(int x, int y, int z, int dx, int dy, Predicate<Long> overlay)
	{
		if (!map.hasRegion(x, y) || !map.hasRegion(x + dx, y + dy))
		{
			return EdgeKind.UNKNOWN;
		}
		if (overlay != null && overlay.test(DoorCatalogue.edgeKey(
			WorldPointUtil.packWorldPoint(x, y, z), WorldPointUtil.packWorldPoint(x + dx, y + dy, z))))
		{
			return EdgeKind.BLOCKED;
		}
		Object mark = marked(x, y, z, dx, dy);
		if (mark == BLOCKED_MARK)
		{
			return EdgeKind.BLOCKED;
		}
		if (mark != null)
		{
			// A door is a door even where the map bakes it shut (the dumper's exclusion list).
			return EdgeKind.DOOR;
		}
		return flagsAllow(x, y, z, dx, dy) ? EdgeKind.OPEN : EdgeKind.BLOCKED;
	}

	private EdgeKind walk(int x, int y, int z, int dx, int dy, Predicate<Long> overlay)
	{
		if (dx == 0 || dy == 0)
		{
			return cardinal(x, y, z, dx, dy, overlay);
		}
		// A diagonal step itself can be the thing learned blocked this walk.
		if (overlay != null && overlay.test(DoorCatalogue.edgeKey(
			WorldPointUtil.packWorldPoint(x, y, z), WorldPointUtil.packWorldPoint(x + dx, y + dy, z))))
		{
			return EdgeKind.BLOCKED;
		}
		// A diagonal needs both cardinal moves, in both orders, all proven open: never through a door.
		EdgeKind a = cardinal(x, y, z, dx, 0, overlay);
		EdgeKind b = cardinal(x + dx, y, z, 0, dy, overlay);
		EdgeKind c = cardinal(x, y, z, 0, dy, overlay);
		EdgeKind d = cardinal(x, y + dy, z, dx, 0, overlay);
		if (a == EdgeKind.OPEN && b == EdgeKind.OPEN && c == EdgeKind.OPEN && d == EdgeKind.OPEN)
		{
			return EdgeKind.OPEN;
		}
		return a == EdgeKind.UNKNOWN || b == EdgeKind.UNKNOWN || c == EdgeKind.UNKNOWN || d == EdgeKind.UNKNOWN
			? EdgeKind.UNKNOWN : EdgeKind.BLOCKED;
	}

	/** What connects two tiles: a walk step between neighbours, a stairs row, or BLOCKED. */
	public EdgeKind edge(WorldPoint from, WorldPoint to)
	{
		List<Transport> rows = stairs.get(WorldPointUtil.packWorldPoint(from));
		if (rows != null)
		{
			for (Transport row : rows)
			{
				if (to.equals(row.getDestination()))
				{
					return EdgeKind.STAIRS;
				}
			}
		}
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		if (from.getPlane() != to.getPlane() || Math.abs(dx) > 1 || Math.abs(dy) > 1 || (dx == 0 && dy == 0))
		{
			return EdgeKind.BLOCKED;
		}
		return walk(from.getX(), from.getY(), from.getPlane(), dx, dy, null);
	}

	/**
	 * Every traversable connection out of a tile. {@code blockedOverlay} (may be null) names edges
	 * learned blocked during this walk, by {@link DoorCatalogue#edgeKey}.
	 */
	public void steps(int fromPacked, Predicate<Long> blockedOverlay, List<NavStep> out)
	{
		out.clear();
		int x = WorldPointUtil.unpackWorldX(fromPacked);
		int y = WorldPointUtil.unpackWorldY(fromPacked);
		int z = WorldPointUtil.unpackWorldPlane(fromPacked);
		for (int[] direction : DIRECTIONS)
		{
			int dx = direction[0];
			int dy = direction[1];
			EdgeKind kind = walk(x, y, z, dx, dy, blockedOverlay);
			if (kind == EdgeKind.OPEN)
			{
				out.add(new NavStep(WorldPointUtil.packWorldPoint(x + dx, y + dy, z), kind, 1, null, null));
			}
			else if (kind == EdgeKind.DOOR)
			{
				out.add(new NavStep(WorldPointUtil.packWorldPoint(x + dx, y + dy, z), kind, 1 + DOOR_PENALTY,
					(DoorRow) marked(x, y, z, dx, dy), null));
			}
		}
		List<Transport> rows = stairs.get(fromPacked);
		if (rows != null)
		{
			for (Transport row : rows)
			{
				int to = WorldPointUtil.packWorldPoint(row.getDestination());
				if (blockedOverlay == null || !blockedOverlay.test(DoorCatalogue.edgeKey(fromPacked, to)))
				{
					out.add(new NavStep(to, EdgeKind.STAIRS,
						row.getDuration() > 0 ? row.getDuration() : DEFAULT_STAIRS_COST, null, row));
				}
			}
		}
	}

	/** blocked_edges.tsv: hand-curated edges that must never be crossed (toll gate, fences). */
	static Set<Long> loadBlockedEdges()
	{
		Set<Long> edges = new HashSet<>();
		try (InputStream in = ShortestPathPlugin.class.getResourceAsStream("blocked_edges.tsv"))
		{
			if (in == null)
			{
				throw new IllegalStateException("missing blocked_edges.tsv");
			}
			BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			String line;
			while ((line = reader.readLine()) != null)
			{
				if (line.isBlank() || line.startsWith("#"))
				{
					continue;
				}
				String[] c = line.split("\t");
				// Both directions, even for a one-way row: the walker never forces a curated block.
				edges.add(DoorCatalogue.edgeKey(point(c[0]), point(c[1])));
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		return edges;
	}

	private static WorldPoint point(String text)
	{
		String[] p = text.trim().split(" ");
		return new WorldPoint(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
	}
}
