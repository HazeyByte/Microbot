package net.runelite.client.plugins.microbot.util.nav;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;

/**
 * The new walker's entry point: walking, doors, gates and stairs only, every step observed.
 * Experimental and opt-in; {@code Rs2Walker} is untouched and remains the default.
 */
public final class Rs2Nav
{
	private static final ReentrantLock WALK_LOCK = new ReentrantLock();
	private static volatile NavGraph graph;

	private Rs2Nav()
	{
	}

	/** Blocking. Never call it on the client thread. */
	public static WalkResult walk(WorldPoint target, int distance)
	{
		long began = System.currentTimeMillis();
		if (Microbot.getClientThread() != null && Microbot.getClientThread().isClientThread())
		{
			return result(WalkResult.State.INTERRUPTED, "called on the client thread", began, 0);
		}
		boolean locked = false;
		try
		{
			locked = WALK_LOCK.tryLock(2, TimeUnit.SECONDS);
			if (!locked)
			{
				return result(WalkResult.State.INTERRUPTED, "another walk is running", began, 0);
			}
			NavGraph graph = graph();
			return new RouteExecutor(graph, new RoutePlanner(graph), new LiveNavWorld()).run(target, distance);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			return result(WalkResult.State.INTERRUPTED, "thread interrupted", began, 0);
		}
		finally
		{
			if (locked)
			{
				WALK_LOCK.unlock();
			}
		}
	}

	private static NavGraph graph()
	{
		NavGraph current = graph;
		if (current == null)
		{
			synchronized (Rs2Nav.class)
			{
				current = graph;
				if (current == null)
				{
					graph = current = NavGraph.fromResources();
				}
			}
		}
		return current;
	}

	private static WalkResult result(WalkResult.State state, String reason, long began, int clicks)
	{
		return new WalkResult(state, reason, new ArrayList<>(), 0, System.currentTimeMillis() - began, clicks);
	}
}
