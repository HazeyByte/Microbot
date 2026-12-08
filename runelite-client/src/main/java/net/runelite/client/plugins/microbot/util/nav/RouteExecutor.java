package net.runelite.client.plugins.microbot.util.nav;

import java.util.ArrayList;
import java.util.List;
import net.runelite.api.coords.WorldPoint;

/**
 * Runs a planned route one leg at a time. Nothing is assumed: a leg is finished only when the
 * game shows it (the player stands on the leg's last tile), and anything else becomes a
 * {@link Failure} with a place and a time.
 */
public final class RouteExecutor
{
	static final long TICK_MS = 600L;
	static final int STUCK_TICKS = 10;
	static final int RECLICK_TICKS = 3;
	static final int MAX_STUCK_PER_LEG = 3;

	private final NavGraph graph;
	private final RoutePlanner planner;
	private final NavWorld world;
	private final ClickDecider clickDecider;

	private final List<Failure> failures = new ArrayList<>();
	private int clicks;
	private int replans;
	private long began;
	private long deadline;

	public RouteExecutor(NavGraph graph, RoutePlanner planner, NavWorld world)
	{
		this(graph, planner, world, ClickDecider.TWELVE_AHEAD);
	}

	RouteExecutor(NavGraph graph, RoutePlanner planner, NavWorld world, ClickDecider clickDecider)
	{
		this.graph = graph;
		this.planner = planner;
		this.world = world;
		this.clickDecider = clickDecider;
	}

	/** What ended a leg early. */
	private enum Stop
	{
		NONE, INTERRUPTED_USER, INTERRUPTED_LOGOUT, TIMEOUT, FAILED
	}

	public WalkResult run(WorldPoint target, int distance)
	{
		began = world.nowMs();
		WorldPoint start = world.playerTile();
		if (start == null || !world.isLoggedIn())
		{
			return result(WalkResult.State.INTERRUPTED, "logged out");
		}
		PlanResult plan = planner.plan(start, target, distance, null, null);
		if (plan.status() == PlanResult.Status.NEEDS_TRANSPORT)
		{
			return result(WalkResult.State.NEEDS_TRANSPORT, plan.reason());
		}
		if (plan.status() != PlanResult.Status.ROUTE)
		{
			return result(WalkResult.State.UNREACHABLE, plan.status() + ": " + plan.reason());
		}
		Route route = plan.route();
		deadline = began + Math.max(60_000L, route.cost() * 1200L);
		for (Leg leg : route.legs())
		{
			if (!(leg instanceof Leg.WalkLeg))
			{
				return result(WalkResult.State.UNREACHABLE, "doors and stairs are not wired yet: " + leg);
			}
			Stop stop = walk((Leg.WalkLeg) leg);
			if (stop != Stop.NONE)
			{
				return stopped(stop);
			}
		}
		WorldPoint end = route.tiles().get(route.tiles().size() - 1);
		return result(WalkResult.State.ARRIVED, "on " + describe(end));
	}

	private Stop walk(Leg.WalkLeg leg)
	{
		List<WorldPoint> tiles = leg.tiles();
		WorldPoint last = tiles.get(tiles.size() - 1);
		WorldPoint previous = world.playerTile();
		int still = 0;
		int sinceClick = RECLICK_TICKS;
		int stuck = 0;
		while (true)
		{
			WorldPoint player = world.playerTile();
			Stop stop = check(player);
			if (stop != Stop.NONE)
			{
				return stop;
			}
			if (player.equals(last))
			{
				return Stop.NONE;
			}
			still = player.equals(previous) ? still + 1 : 0;
			previous = player;
			if (still >= STUCK_TICKS)
			{
				failures.add(new Failure(Failure.Kind.STUCK, player, clickDecider.next(tiles, player), world.nowMs()));
				still = 0;
				if (++stuck >= MAX_STUCK_PER_LEG)
				{
					return Stop.FAILED;
				}
			}
			// One click per hop: never while the last click is still being walked, and a click
			// that moved nothing is retried only after a few ticks.
			if (!world.isMoving() && sinceClick >= RECLICK_TICKS)
			{
				clicks += world.clickWalk(clickDecider.next(tiles, player)) ? 1 : 0;
				sinceClick = 0;
				world.sleepUntil(world::isMoving, 3 * TICK_MS);
			}
			else
			{
				world.sleepUntil(RouteExecutor::never, TICK_MS);
			}
			sinceClick++;
		}
	}

	private Stop check(WorldPoint player)
	{
		if (player == null || !world.isLoggedIn())
		{
			return Stop.INTERRUPTED_LOGOUT;
		}
		if (world.humanInput())
		{
			return Stop.INTERRUPTED_USER;
		}
		return world.nowMs() > deadline ? Stop.TIMEOUT : Stop.NONE;
	}

	private WalkResult stopped(Stop stop)
	{
		switch (stop)
		{
			case INTERRUPTED_USER:
				return result(WalkResult.State.INTERRUPTED, "the user took over");
			case INTERRUPTED_LOGOUT:
				return result(WalkResult.State.INTERRUPTED, "logged out");
			case TIMEOUT:
				return result(WalkResult.State.TIMEOUT, "deadline passed at " + describe(world.playerTile()));
			default:
				return result(WalkResult.State.UNREACHABLE, "stuck: " + failures);
		}
	}

	private WalkResult result(WalkResult.State state, String reason)
	{
		return new WalkResult(state, reason, failures, replans, world.nowMs() - began, clicks);
	}

	private static boolean never()
	{
		return false;
	}

	private static String describe(WorldPoint point)
	{
		return point == null ? "nowhere" : point.getX() + "," + point.getY() + "," + point.getPlane();
	}
}
