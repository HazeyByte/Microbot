package net.runelite.client.plugins.microbot.util.nav;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DoorCatalogueTest
{
	private static DoorCatalogue catalogue;

	/** The seven F2P towns of the test plan: name -> {minX, minY, maxX, maxY}. */
	static final Map<String, int[]> TOWNS = new LinkedHashMap<>();

	static
	{
		TOWNS.put("Varrock", new int[]{3170, 3370, 3290, 3500});
		TOWNS.put("Lumbridge", new int[]{3195, 3195, 3250, 3250});
		TOWNS.put("Falador", new int[]{2940, 3310, 3065, 3395});
		TOWNS.put("Draynor", new int[]{3070, 3230, 3125, 3300});
		TOWNS.put("Edgeville", new int[]{3070, 3460, 3135, 3520});
		TOWNS.put("Al Kharid", new int[]{3265, 3140, 3330, 3215});
		TOWNS.put("Barbarian Village", new int[]{3065, 3400, 3110, 3450});
	}

	@BeforeClass
	public static void load()
	{
		catalogue = DoorCatalogue.fromResources();
	}

	@Test
	public void doorIsFoundFromBothSidesOfItsEdge()
	{
		DoorRow west = new DoorRow(10, 10, 0, 'W', 1, "Door", List.of("Open"));
		DoorCatalogue one = new DoorCatalogue(List.of(west));

		assertEquals(west, one.doorOn(new WorldPoint(10, 10, 0), new WorldPoint(9, 10, 0)).orElse(null));
		assertEquals(west, one.doorOn(new WorldPoint(9, 10, 0), new WorldPoint(10, 10, 0)).orElse(null));
		assertFalse(one.doorOn(new WorldPoint(10, 10, 0), new WorldPoint(10, 11, 0)).isPresent());
		assertFalse("another plane", one.doorOn(new WorldPoint(10, 10, 1), new WorldPoint(9, 10, 1)).isPresent());
	}

	@Test
	public void eachSideNamesItsOwnEdge()
	{
		WorldPoint tile = new WorldPoint(10, 10, 0);
		assertTrue(new DoorCatalogue(List.of(new DoorRow(10, 10, 0, 'N', 1, "Door", List.of("Open"))))
			.doorOn(tile, new WorldPoint(10, 11, 0)).isPresent());
		assertTrue(new DoorCatalogue(List.of(new DoorRow(10, 10, 0, 'E', 1, "Door", List.of("Open"))))
			.doorOn(tile, new WorldPoint(11, 10, 0)).isPresent());
		assertTrue(new DoorCatalogue(List.of(new DoorRow(10, 10, 0, 'S', 1, "Door", List.of("Open"))))
			.doorOn(tile, new WorldPoint(10, 9, 0)).isPresent());
	}

	@Test
	public void requirementFreeOpenRowsJoinTheCatalogue()
	{
		// transports.tsv: "3097 3107 0 -> 3098 3107 0  Open;Door;9398", no requirements.
		assertTrue(catalogue.doorOn(new WorldPoint(3097, 3107, 0), new WorldPoint(3098, 3107, 0)).isPresent());
	}

	@Test
	public void onlyRequirementFreeRowsAreMerged()
	{
		int openRows = 0;
		int withRequirements = 0;
		for (Set<Transport> atOrigin : Transport.loadAllFromResources().values())
		{
			for (Transport transport : atOrigin)
			{
				if (!"Open".equals(transport.getAction()))
				{
					continue;
				}
				openRows++;
				boolean free = DoorCatalogue.requirementFree(transport);
				boolean plain = transport.getCurrencyAmount() <= 0 && transport.getQuests().isEmpty()
					&& transport.getItemIdRequirements().isEmpty() && transport.getVarbits().isEmpty()
					&& transport.getVarplayers().isEmpty();
				assertEquals(transport.getDisplayInfo() + " @ " + transport.getOrigin(), plain
					&& java.util.Arrays.stream(transport.getSkillLevels()).allMatch(level -> level <= 1), free);
				withRequirements += free ? 0 : 1;
			}
		}
		assertTrue("transports.tsv should have Open rows", openRows > 100);
		assertTrue("and some of them carry requirements", withRequirements > 0);
	}

	@Test
	public void everyLiveProvenVarrockDoorIsCatalogued() throws IOException
	{
		List<String> misses = new ArrayList<>();
		int closed = 0;
		for (String line : Files.readAllLines(repoFile("docs/walker-qa/door-catalogue-varrock.csv"), StandardCharsets.UTF_8))
		{
			String[] c = line.split(",");
			if (c.length < 7 || !"closed".equals(c[6]))
			{
				continue;
			}
			closed++;
			int id = Integer.parseInt(c[0]);
			int x = Integer.parseInt(c[2]);
			int y = Integer.parseInt(c[3]);
			int plane = Integer.parseInt(c[4]);
			boolean found = catalogue.rows().stream().anyMatch(row ->
				row.objectId == id && row.x == x && row.y == y && row.plane == plane);
			if (!found)
			{
				misses.add(line);
			}
		}
		assertTrue("the CSV should list closed doors", closed >= 10);
		assertEquals("doors proven live but missing from the catalogue: " + misses, 0, misses.size());
	}

	@Test
	public void writesTheDoorReport() throws IOException
	{
		List<String> out = new ArrayList<>();
		out.add("Catalogue: " + catalogue.size() + " wall edges, "
			+ catalogue.rows().stream().filter(DoorRow::operable).count() + " of them doors or gates");
		for (Map.Entry<String, int[]> town : TOWNS.entrySet())
		{
			int[] box = town.getValue();
			long count = catalogue.rows().stream().filter(row -> row.operable() && row.plane == 0
				&& row.x >= box[0] && row.x <= box[2] && row.y >= box[1] && row.y <= box[3]).count();
			long solid = catalogue.rows().stream().filter(row -> !row.operable() && row.plane == 0
				&& row.x >= box[0] && row.x <= box[2] && row.y >= box[1] && row.y <= box[3]).count();
			out.add(String.format("%-18s %d doors, %d solid walls the map leaves open (windows etc.)", town.getKey(), count, solid));
			assertTrue(town.getKey() + " should have at least one door", count >= 1);
		}
		Path file = Paths.get(System.getProperty("user.dir"), "build", "nav-door-report.txt");
		Files.createDirectories(file.getParent());
		Files.write(file, out, StandardCharsets.UTF_8);
	}

	static Path repoFile(String relative)
	{
		Path current = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
		while (current != null && !Files.exists(current.resolve(relative)))
		{
			current = current.getParent();
		}
		assertTrue("not found from " + System.getProperty("user.dir") + ": " + relative, current != null);
		return current.resolve(relative);
	}
}
