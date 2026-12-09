package net.runelite.client.plugins.microbot.util.nav;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.WorldPointUtil;

/**
 * Every solid wall the shipped collision map leaves open, by the edge it closes: doors and gates
 * ({@link DoorRow#operable}) and walls nobody can open (windows). The map treats all of them as
 * walkable; this is what says "only if a door opens" or "never". Rows are candidates: the live scene
 * is the authority when it is loaded.
 */
public final class DoorCatalogue
{
	private static final String RESOURCE = "/net/runelite/client/plugins/microbot/nav/doors.tsv";

	private final Map<Long, DoorRow> byEdge = new HashMap<>();

	public DoorCatalogue(Collection<DoorRow> rows)
	{
		for (DoorRow row : rows)
		{
			// Two walls can share an edge; a door you can operate is the one worth knowing about.
			byEdge.merge(edgeKey(row), row, DoorCatalogue::preferOperable);
		}
	}

	private static DoorRow preferOperable(DoorRow first, DoorRow second)
	{
		return first.operable() || !second.operable() ? first : second;
	}

	/** The cache dump plus the requirement-free "Open" rows of transports.tsv. */
	public static DoorCatalogue fromResources()
	{
		List<DoorRow> rows = new ArrayList<>();
		try (InputStream in = DoorCatalogue.class.getResourceAsStream(RESOURCE))
		{
			if (in == null)
			{
				throw new IllegalStateException("missing resource " + RESOURCE);
			}
			BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			String line;
			while ((line = reader.readLine()) != null)
			{
				if (line.isEmpty() || line.startsWith("#"))
				{
					continue;
				}
				String[] c = line.split("\t");
				rows.add(new DoorRow(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]),
					c[3].charAt(0), Integer.parseInt(c[4]), c[5],
					"-".equals(c[6]) ? Collections.emptyList() : Arrays.asList(c[6].split(";"))));
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		for (Set<Transport> atOrigin : Transport.loadAllFromResources().values())
		{
			for (Transport transport : atOrigin)
			{
				DoorRow row = openRow(transport);
				if (row != null)
				{
					rows.add(row);
				}
			}
		}
		return new DoorCatalogue(rows);
	}

	/** A transports.tsv "Open" row across one cardinal edge that needs nothing, as a door row. */
	private static DoorRow openRow(Transport transport)
	{
		WorldPoint from = transport.getOrigin();
		WorldPoint to = transport.getDestination();
		if (!isPlainDoorRow(transport))
		{
			return null;
		}
		int dx = to.getX() - from.getX();
		int dy = to.getY() - from.getY();
		char side = dx == 1 ? 'E' : dx == -1 ? 'W' : dy == 1 ? 'N' : 'S';
		return new DoorRow(from.getX(), from.getY(), from.getPlane(), side, transport.getObjectId(),
			transport.getName() == null ? "Door" : transport.getName(), Collections.singletonList("Open"));
	}

	/** An "Open" row across one cardinal edge that needs nothing: the only transport rows that become doors. */
	static boolean isPlainDoorRow(Transport transport)
	{
		WorldPoint from = transport.getOrigin();
		WorldPoint to = transport.getDestination();
		return from != null && to != null && "Open".equals(transport.getAction()) && requirementFree(transport)
			&& from.getPlane() == to.getPlane()
			&& Math.abs(to.getX() - from.getX()) + Math.abs(to.getY() - from.getY()) == 1;
	}

	/** No quest, item, varbit, varplayer, currency or skill requirement. */
	static boolean requirementFree(Transport t)
	{
		return (t.getQuests() == null || t.getQuests().isEmpty())
			&& (t.getItemIdRequirements() == null || t.getItemIdRequirements().isEmpty())
			&& (t.getVarbits() == null || t.getVarbits().isEmpty())
			&& (t.getVarplayers() == null || t.getVarplayers().isEmpty())
			&& t.getCurrencyAmount() <= 0
			&& Arrays.stream(t.getSkillLevels()).allMatch(level -> level <= 1);
	}

	/** The door on the edge between two cardinally adjacent tiles of one plane, from either side. */
	public Optional<DoorRow> doorOn(WorldPoint from, WorldPoint to)
	{
		return Optional.ofNullable(byEdge.get(edgeKey(from, to)));
	}

	public int size()
	{
		return byEdge.size();
	}

	public Collection<DoorRow> rows()
	{
		return Collections.unmodifiableCollection(byEdge.values());
	}

	/** One key for an edge whichever way it is crossed. */
	public static long edgeKey(WorldPoint a, WorldPoint b)
	{
		return edgeKey(WorldPointUtil.packWorldPoint(a), WorldPointUtil.packWorldPoint(b));
	}

	public static long edgeKey(int packedA, int packedB)
	{
		int low = Math.min(packedA, packedB);
		int high = Math.max(packedA, packedB);
		return ((long) low << 32) | (high & 0xFFFFFFFFL);
	}

	private static long edgeKey(DoorRow row)
	{
		int dx = row.side == 'E' ? 1 : row.side == 'W' ? -1 : 0;
		int dy = row.side == 'N' ? 1 : row.side == 'S' ? -1 : 0;
		return edgeKey(WorldPointUtil.packWorldPoint(row.x, row.y, row.plane),
			WorldPointUtil.packWorldPoint(row.x + dx, row.y + dy, row.plane));
	}
}
