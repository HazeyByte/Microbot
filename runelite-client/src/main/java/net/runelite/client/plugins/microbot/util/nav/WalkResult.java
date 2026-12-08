package net.runelite.client.plugins.microbot.util.nav;

import java.util.List;

/** How a walk ended, and why. The only answer a walk gives: no boolean, no global strings. */
public final class WalkResult
{
	public enum State
	{
		/** The player stands where the walk promised. */
		ARRIVED,
		/** No route, or every route failed; see {@link #reason()} and {@link #failures()}. */
		UNREACHABLE,
		/** Reaching the target needs a transport this walker does not use. */
		NEEDS_TRANSPORT,
		/** The user took over, the client logged out, or another walk was running. */
		INTERRUPTED,
		/** The walk ran out of time. */
		TIMEOUT
	}

	private final State state;
	private final String reason;
	private final List<Failure> failures;
	private final int replans;
	private final long elapsedMs;
	private final int clicks;

	public WalkResult(State state, String reason, List<Failure> failures, int replans, long elapsedMs, int clicks)
	{
		this.state = state;
		this.reason = reason;
		this.failures = List.copyOf(failures);
		this.replans = replans;
		this.elapsedMs = elapsedMs;
		this.clicks = clicks;
	}

	public State state()
	{
		return state;
	}

	public String reason()
	{
		return reason;
	}

	public List<Failure> failures()
	{
		return failures;
	}

	public int replans()
	{
		return replans;
	}

	public long elapsedMs()
	{
		return elapsedMs;
	}

	public int clicks()
	{
		return clicks;
	}

	@Override
	public String toString()
	{
		return state + " (" + reason + ") replans=" + replans + " clicks=" + clicks + " ms=" + elapsedMs
			+ (failures.isEmpty() ? "" : " failures=" + failures);
	}
}
