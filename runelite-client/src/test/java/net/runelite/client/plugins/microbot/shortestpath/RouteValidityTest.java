package net.runelite.client.plugins.microbot.shortestpath;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.CollisionMap;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathEdge;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.Pathfinder;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathfinderConfig;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Proof 1: routes the real planner computes on the real collision map and transport catalog are made
 * only of steps the raw collision data allows. No client, no clicks.
 *
 * <p>Writes {@code build/route-validity-report.txt}: every route, its step counts, and every step the
 * planner took on an exemption rather than on proof. More random pairs:
 * set the environment variable {@code ROUTE_VALIDITY_RANDOM_PAIRS=300}.</p>
 */
public class RouteValidityTest
{
	private static SplitFlagMap map;
	private static HashMap<WorldPoint, Set<Transport>> allTransports;

	/** Surface places, plane 0. Arrival is reported, not asserted: this test is about step legality. */
	public static final Map<String, WorldPoint> PLACES = new LinkedHashMap<>();

	static
	{
		PLACES.put("Lumbridge", new WorldPoint(3222, 3218, 0));
		PLACES.put("Draynor bank", new WorldPoint(3093, 3245, 0));
		PLACES.put("Port Sarim", new WorldPoint(3029, 3217, 0));
		PLACES.put("Rimmington", new WorldPoint(2957, 3214, 0));
		PLACES.put("Falador park", new WorldPoint(2995, 3375, 0));
		PLACES.put("Falador east bank", new WorldPoint(3013, 3356, 0));
		PLACES.put("Barbarian Village", new WorldPoint(3082, 3420, 0));
		PLACES.put("Edgeville bank", new WorldPoint(3094, 3491, 0));
		PLACES.put("Grand Exchange", new WorldPoint(3164, 3487, 0));
		PLACES.put("Varrock west bank", new WorldPoint(3185, 3436, 0));
		PLACES.put("Varrock square", new WorldPoint(3213, 3424, 0));
		PLACES.put("Al Kharid bank", new WorldPoint(3269, 3167, 0));
		PLACES.put("Taverley", new WorldPoint(2895, 3455, 0));
		PLACES.put("Catherby bank", new WorldPoint(2809, 3440, 0));
		PLACES.put("Seers Village", new WorldPoint(2757, 3477, 0));
		PLACES.put("Ardougne market", new WorldPoint(2662, 3305, 0));
		PLACES.put("Yanille bank", new WorldPoint(2612, 3093, 0));
		PLACES.put("Canifis", new WorldPoint(3495, 3488, 0));
	}

	@BeforeClass
	public static void load()
	{
		map = SplitFlagMap.fromResources();
		allTransports = Transport.loadAllFromResources();
	}

	@Test
	public void strictStepAgreesWithThePlannersStepRuleOnOpenTiles()
	{
		// The checker's own rule is written from the raw flags. On tiles that are not fully blocked
		// (where the planner has no special case) it must agree with the production rule exactly.
		CollisionMap production = new CollisionMap(map);
		Random random = new Random(20261115L);
		int compared = 0;
		while (compared < 200_000)
		{
			int x = 2400 + random.nextInt(1300);
			int y = 2900 + random.nextInt(800);
			if (!map.hasRegion(x, y) || RouteValidity.blocked(map, x, y, 0))
			{
				continue;
			}
			for (int dx = -1; dx <= 1; dx++)
			{
				for (int dy = -1; dy <= 1; dy++)
				{
					if (dx == 0 && dy == 0)
					{
						continue;
					}
					assertEquals("step " + x + "," + y + " by " + dx + "," + dy,
						production.canStep(x, y, 0, dx, dy), RouteValidity.strictStep(map, x, y, 0, dx, dy));
					compared++;
				}
			}
		}
	}

	@Test
	public void checkerFlagsAStepThroughAWallAndAJump()
	{
		// Find a real wall: two neighbouring open tiles the flags do not let you step between.
		for (int x = 3200; x < 3260; x++)
		{
			for (int y = 3200; y < 3260; y++)
			{
				if (RouteValidity.blocked(map, x, y, 0) || RouteValidity.blocked(map, x + 1, y, 0)
					|| RouteValidity.strictStep(map, x, y, 0, 1, 0))
				{
					continue;
				}
				WorldPoint a = new WorldPoint(x, y, 0);
				WorldPoint b = new WorldPoint(x + 1, y, 0);
				assertEquals(RouteValidity.Verdict.ILLEGAL_WALK, RouteValidity.classify(a, b, null, map, allTransports));
				assertEquals(RouteValidity.Verdict.NOT_ADJACENT,
					RouteValidity.classify(a, new WorldPoint(x + 5, y, 0), null, map, allTransports));
				return;
			}
		}
		throw new AssertionError("no wall found in Lumbridge to test the checker against");
	}

	@Test
	public void plannedRoutesContainNoIllegalSteps() throws IOException
	{
		PathfinderConfig config = configWith();
		List<String> names = new ArrayList<>(PLACES.keySet());
		List<WorldPoint[]> pairs = new ArrayList<>();
		List<String> labels = new ArrayList<>();
		for (int i = 0; i < names.size(); i++)
		{
			for (int hop = 1; hop <= 2; hop++)
			{
				String to = names.get((i + hop * 5) % names.size());
				pairs.add(new WorldPoint[]{openTileNear(PLACES.get(names.get(i))), openTileNear(PLACES.get(to))});
				labels.add(names.get(i) + " -> " + to);
			}
		}
		Random random = new Random(42L);
		// An environment variable, not -D: Gradle does not forward system properties to the test JVM.
		String randomPairsEnv = System.getenv("ROUTE_VALIDITY_RANDOM_PAIRS");
		int randomPairs = randomPairsEnv == null ? 0 : Integer.parseInt(randomPairsEnv);
		for (int i = 0; i < randomPairs; i++)
		{
			WorldPoint from = randomOpenTile(random);
			WorldPoint to = randomOpenTile(random);
			pairs.add(new WorldPoint[]{from, to});
			labels.add("random " + i);
		}

		Map<RouteValidity.Verdict, Integer> totals = new EnumMap<>(RouteValidity.Verdict.class);
		List<String> report = new ArrayList<>();
		List<String> violations = new ArrayList<>();
		Map<String, Integer> exemptionSites = new LinkedHashMap<>();
		int namedRoutes = pairs.size() - randomPairs;
		int arrived = 0;
		int namedArrived = 0;
		for (int i = 0; i < pairs.size(); i++)
		{
			WorldPoint from = pairs.get(i)[0];
			WorldPoint to = pairs.get(i)[1];
			Pathfinder pathfinder = new Pathfinder(config, from, to);
			pathfinder.run();
			List<PathEdge> edges = pathfinder.getPathEdges();
			List<RouteValidity.Step> steps = RouteValidity.check(edges, map, allTransports);
			Map<RouteValidity.Verdict, Long> counts = steps.stream()
				.collect(Collectors.groupingBy(s -> s.verdict, Collectors.counting()));
			WorldPoint end = edges.isEmpty() ? from : edges.get(edges.size() - 1).getTo();
			boolean reached = end.getPlane() == to.getPlane() && end.distanceTo2D(to) <= 5;
			arrived += reached ? 1 : 0;
			namedArrived += reached && i < namedRoutes ? 1 : 0;
			report.add(String.format("%-44s steps=%-5d arrived=%-5s %s", labels.get(i), steps.size(), reached, counts));
			for (RouteValidity.Step step : steps)
			{
				totals.merge(step.verdict, 1, Integer::sum);
				if (step.verdict.violation)
				{
					violations.add(labels.get(i) + ": " + step);
				}
				else if (step.verdict.exemption)
				{
					exemptionSites.merge(step.verdict + " " + step.from.getX() + "," + step.from.getY() + ","
						+ step.from.getPlane() + " -> " + step.to.getX() + "," + step.to.getY() + "," + step.to.getPlane(),
						1, Integer::sum);
				}
			}
		}

		List<String> out = new ArrayList<>();
		out.add("Route validity: " + pairs.size() + " routes, " + arrived + " arrived within 5 tiles");
		out.add("Totals: " + totals);
		out.add("");
		out.add("VIOLATIONS (" + violations.size() + ")");
		out.addAll(violations);
		out.add("");
		out.add("EXEMPTION SITES (" + exemptionSites.size() + "): steps the planner took without proof");
		exemptionSites.forEach((site, count) -> out.add(count + "x " + site));
		out.add("");
		out.add("ROUTES");
		out.addAll(report);
		Path file = Paths.get(System.getProperty("user.dir"), "build", "route-validity-report.txt");
		Files.createDirectories(file.getParent());
		Files.write(file, out, StandardCharsets.UTF_8);

		assertTrue("illegal steps in planned routes, see " + file + ":\n" + String.join("\n", violations),
			violations.isEmpty());
		assertEquals("every named route should arrive, see " + file, namedRoutes, namedArrived);
	}

	/** A named place may sit on scenery; use the closest tile you can stand on. */
	public static WorldPoint openTileNear(WorldPoint point)
	{
		for (int radius = 0; radius <= 5; radius++)
		{
			for (int dx = -radius; dx <= radius; dx++)
			{
				for (int dy = -radius; dy <= radius; dy++)
				{
					if (!RouteValidity.blocked(map, point.getX() + dx, point.getY() + dy, point.getPlane()))
					{
						return new WorldPoint(point.getX() + dx, point.getY() + dy, point.getPlane());
					}
				}
			}
		}
		throw new AssertionError("no open tile within 5 of " + point);
	}

	public static WorldPoint randomOpenTile(Random random)
	{
		while (true)
		{
			int x = 2400 + random.nextInt(1300);
			int y = 2900 + random.nextInt(800);
			if (map.hasRegion(x, y) && !RouteValidity.blocked(map, x, y, 0))
			{
				return new WorldPoint(x, y, 0);
			}
		}
	}

	/** Same seam as WalkerRouteCorpusTest: every transport that needs nothing, no teleports. */
	@SuppressWarnings("unchecked")
	public static PathfinderConfig configWith()
	{
		PathfinderConfig config = new PathfinderConfig(map, new HashMap<>(), Collections.emptyList(), null, null);
		try
		{
			Field cutoff = PathfinderConfig.class.getDeclaredField("calculationCutoffMillis");
			cutoff.setAccessible(true);
			cutoff.setLong(config, 10000);
			Field transportsField = PathfinderConfig.class.getDeclaredField("transports");
			transportsField.setAccessible(true);
			Map<WorldPoint, Set<Transport>> transports = (Map<WorldPoint, Set<Transport>>) transportsField.get(config);
			Field packedField = PathfinderConfig.class.getDeclaredField("transportsPacked");
			packedField.setAccessible(true);
			PrimitiveIntHashMap<Set<Transport>> packed = (PrimitiveIntHashMap<Set<Transport>>) packedField.get(config);
			for (Map.Entry<WorldPoint, Set<Transport>> e : allTransports.entrySet())
			{
				if (e.getKey() == null)
				{
					continue;
				}
				Set<Transport> allowed = e.getValue().stream().filter(RouteValidityTest::unrestricted).collect(Collectors.toSet());
				if (!allowed.isEmpty())
				{
					transports.put(e.getKey(), allowed);
					packed.put(WorldPointUtil.packWorldPoint(e.getKey()), allowed);
				}
			}
		}
		catch (ReflectiveOperationException ex)
		{
			throw new IllegalStateException("transport injection failed", ex);
		}
		return config;
	}

	private static boolean unrestricted(Transport t)
	{
		return (t.getQuests() == null || t.getQuests().isEmpty())
			&& (t.getItemIdRequirements() == null || t.getItemIdRequirements().isEmpty())
			&& (t.getVarbits() == null || t.getVarbits().isEmpty())
			&& (t.getVarplayers() == null || t.getVarplayers().isEmpty())
			&& t.getCurrencyAmount() <= 0
			&& Arrays.stream(t.getSkillLevels()).allMatch(l -> l <= 1);
	}
}
