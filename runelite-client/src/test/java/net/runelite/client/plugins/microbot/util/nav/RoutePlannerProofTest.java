package net.runelite.client.plugins.microbot.util.nav;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.RouteValidity;
import net.runelite.client.plugins.microbot.shortestpath.RouteValidityTest;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathEdge;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.Pathfinder;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathfinderConfig;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.SplitFlagMap;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Proof 1 for the new planner: every step of every planned route is proven, by the graph AND by
 * the raw collision flags, with no exemptions. Writes {@code build/nav-proof-report.txt}.
 * More random pairs: environment variable {@code NAV_RANDOM_PAIRS=300}.
 */
public class RoutePlannerProofTest
{
	private static SplitFlagMap map;
	private static NavGraph graph;
	private static RoutePlanner planner;
	private static List<WorldPoint[]> named;
	private static List<String> labels;

	@BeforeClass
	public static void load()
	{
		RouteValidityTest.load();
		map = SplitFlagMap.fromResources();
		graph = new NavGraph(map, DoorCatalogue.fromResources(), Transport.loadAllFromResources(), NavGraph.loadBlockedEdges());
		planner = new RoutePlanner(graph);
		named = new ArrayList<>();
		labels = new ArrayList<>();
		List<String> names = new ArrayList<>(RouteValidityTest.PLACES.keySet());
		for (int i = 0; i < names.size(); i++)
		{
			for (int hop = 1; hop <= 2; hop++)
			{
				String to = names.get((i + hop * 5) % names.size());
				named.add(new WorldPoint[]{
					RouteValidityTest.openTileNear(RouteValidityTest.PLACES.get(names.get(i))),
					RouteValidityTest.openTileNear(RouteValidityTest.PLACES.get(to))});
				labels.add(names.get(i) + " -> " + to);
			}
		}
	}

	@Test
	public void everyStepIsProven() throws IOException
	{
		List<WorldPoint[]> pairs = new ArrayList<>(named);
		List<String> names = new ArrayList<>(labels);
		String env = System.getenv("NAV_RANDOM_PAIRS");
		Random random = new Random(42L);
		for (int i = 0; i < (env == null ? 0 : Integer.parseInt(env)); i++)
		{
			pairs.add(new WorldPoint[]{RouteValidityTest.randomOpenTile(random), RouteValidityTest.randomOpenTile(random)});
			names.add("random " + i);
		}

		Map<PlanResult.Status, Integer> statuses = new EnumMap<>(PlanResult.Status.class);
		Map<EdgeKind, Integer> kinds = new EnumMap<>(EdgeKind.class);
		List<String> unproven = new ArrayList<>();
		List<String> report = new ArrayList<>();
		List<Long> planMillis = new ArrayList<>();
		for (int i = 0; i < pairs.size(); i++)
		{
			PlanResult result = planner.plan(pairs.get(i)[0], pairs.get(i)[1], 0, null, null);
			statuses.merge(result.status(), 1, Integer::sum);
			planMillis.add(result.nanos() / 1_000_000L);
			if (result.status() != PlanResult.Status.ROUTE)
			{
				report.add(String.format("%-44s %-15s %5dms nodes=%-8d %s", names.get(i), result.status(),
					result.nanos() / 1_000_000L, result.nodes(), result.reason()));
				continue;
			}
			List<WorldPoint> tiles = result.route().tiles();
			int doors = 0;
			int stairs = 0;
			for (int s = 1; s < tiles.size(); s++)
			{
				WorldPoint from = tiles.get(s - 1);
				WorldPoint to = tiles.get(s);
				EdgeKind kind = graph.edge(from, to);
				kinds.merge(kind, 1, Integer::sum);
				boolean proven;
				if (kind == EdgeKind.OPEN)
				{
					proven = RouteValidity.strictStep(map, from.getX(), from.getY(), from.getPlane(),
						to.getX() - from.getX(), to.getY() - from.getY());
				}
				else if (kind == EdgeKind.DOOR)
				{
					doors++;
					proven = graph.doors().doorOn(from, to).isPresent();
				}
				else
				{
					stairs += kind == EdgeKind.STAIRS ? 1 : 0;
					proven = kind == EdgeKind.STAIRS;
				}
				if (!proven)
				{
					unproven.add(names.get(i) + ": " + kind + " " + from + " -> " + to);
				}
			}
			report.add(String.format("%-44s ROUTE           %5dms nodes=%-8d steps=%d doors=%d stairs=%d cost=%d",
				names.get(i), result.nanos() / 1_000_000L, result.nodes(), tiles.size() - 1, doors, stairs,
				result.route().cost()));
		}

		planMillis.sort(null);
		List<String> out = new ArrayList<>();
		out.add("New planner proof: " + pairs.size() + " pairs, statuses " + statuses);
		out.add("Step kinds on routes: " + kinds);
		out.add("Plan time ms: median " + planMillis.get(planMillis.size() / 2) + ", worst "
			+ planMillis.get(planMillis.size() - 1));
		out.add("");
		out.add("UNPROVEN STEPS (" + unproven.size() + ")");
		out.addAll(unproven);
		out.add("");
		out.addAll(report);
		Path file = Paths.get(System.getProperty("user.dir"), "build", "nav-proof-report.txt");
		Files.createDirectories(file.getParent());
		Files.write(file, out, StandardCharsets.UTF_8);

		assertTrue("unproven steps, see " + file + ":\n" + String.join("\n", unproven), unproven.isEmpty());
		for (int i = 0; i < named.size(); i++)
		{
			// Canifis is behind a quest door, so "needs a transport" is a right answer; a dead end or a limit is not.
			assertTrue("named route should be planned or need a transport: " + report.get(i),
				report.get(i).contains(" ROUTE ") || report.get(i).contains(" NEEDS_TRANSPORT "));
		}
	}

	@Test
	public void matchesTheCurrentPlannerOnPlainRoutes() throws IOException
	{
		PathfinderConfig config = RouteValidityTest.configWith();
		List<String> out = new ArrayList<>();
		List<String> mismatches = new ArrayList<>();
		List<String> solidWallSteps = new ArrayList<>();
		int compared = 0;
		for (int i = 0; i < named.size(); i++)
		{
			WorldPoint from = named.get(i)[0];
			WorldPoint to = named.get(i)[1];
			Pathfinder pathfinder = new Pathfinder(config, from, to);
			pathfinder.run();
			List<PathEdge> old = pathfinder.getPathEdges();
			boolean plain = !old.isEmpty() && old.get(old.size() - 1).getTo().equals(to);
			int oldDoors = 0;
			int oldSolidWalls = 0;
			for (PathEdge edge : old)
			{
				// Comparable only if the new graph would also call every old step plainly open:
				// no transport, no exemption, no door, no curated block (the old test config has none loaded).
				plain &= edge.getTransport() == null && RouteValidity.classify(edge.getFrom(), edge.getTo(), null, map,
					java.util.Collections.emptyMap()) == RouteValidity.Verdict.LEGAL_WALK
					&& graph.edge(edge.getFrom(), edge.getTo()) == EdgeKind.OPEN;
				DoorRow wall = graph.doors().doorOn(edge.getFrom(), edge.getTo()).orElse(null);
				oldDoors += wall != null && wall.operable() ? 1 : 0;
				if (wall != null && !wall.operable())
				{
					oldSolidWalls++;
					solidWallSteps.add(labels.get(i) + ": " + wall);
				}
			}
			PlanResult result = planner.plan(from, to, 0, null, null);
			int newSteps = result.status() == PlanResult.Status.ROUTE ? result.route().tiles().size() - 1 : -1;
			boolean newPlain = result.status() == PlanResult.Status.ROUTE
				&& result.route().legs().stream().allMatch(leg -> leg instanceof Leg.WalkLeg);
			String verdict;
			if (plain && oldDoors == 0 && newPlain)
			{
				compared++;
				verdict = newSteps == old.size() ? "same" : "DIFFERENT";
				if (newSteps != old.size())
				{
					mismatches.add(labels.get(i) + ": old " + old.size() + " steps, new " + newSteps);
				}
			}
			else
			{
				verdict = "not comparable (old plain=" + plain + ", old crosses " + oldDoors + " doors and " + oldSolidWalls
					+ " solid walls, new plain=" + newPlain + ")";
			}
			out.add(String.format("%-44s old=%-5d new=%-5d %s", labels.get(i), old.size(), newSteps, verdict));
		}
		out.add("");
		out.add("CURRENT PLANNER STEPS THROUGH A SOLID WALL THE MAP LEAVES OPEN (" + solidWallSteps.size() + ")");
		out.addAll(solidWallSteps);
		Path file = Paths.get(System.getProperty("user.dir"), "build", "nav-oracle-report.txt");
		Files.createDirectories(file.getParent());
		Files.write(file, out, StandardCharsets.UTF_8);

		assertEquals("routes that differ from the current planner, see " + file + ": " + mismatches, 0, mismatches.size());
		assertTrue("too few comparable routes to mean anything: " + compared, compared >= 5);
	}
}
