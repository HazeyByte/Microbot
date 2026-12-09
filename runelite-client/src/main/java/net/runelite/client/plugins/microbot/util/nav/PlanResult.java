package net.runelite.client.plugins.microbot.util.nav;

/** What the planner found, and why when it found nothing. */
public final class PlanResult
{
	public enum Status
	{
		ROUTE,
		/** No way there on foot, through doors or by stairs, and no transport would help. */
		NO_ROUTE,
		/** No way there without a transport this walker does not use (teleport, boat, toll, key...). */
		NEEDS_TRANSPORT,
		/** No collision data where the target is. */
		TARGET_UNMAPPED,
		/** The search hit its node or time limit. */
		SEARCH_LIMIT
	}

	private final Status status;
	private final Route route;
	private final String reason;
	private final long nanos;
	private final int nodes;

	PlanResult(Status status, Route route, String reason, long nanos, int nodes)
	{
		this.status = status;
		this.route = route;
		this.reason = reason;
		this.nanos = nanos;
		this.nodes = nodes;
	}

	public Status status()
	{
		return status;
	}

	/** Null unless {@link #status()} is ROUTE. */
	public Route route()
	{
		return route;
	}

	public String reason()
	{
		return reason;
	}

	public long nanos()
	{
		return nanos;
	}

	/** Tiles the search settled. */
	public int nodes()
	{
		return nodes;
	}
}
