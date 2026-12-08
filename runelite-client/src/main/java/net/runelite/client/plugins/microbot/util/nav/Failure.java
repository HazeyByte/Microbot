package net.runelite.client.plugins.microbot.util.nav;

import net.runelite.api.coords.WorldPoint;

/** One thing that went wrong during a walk, kept so the walker never repeats it. */
public final class Failure
{
	public enum Kind
	{
		STUCK, DOOR_MISSING, DOOR_REFUSED, EDGE_BLOCKED, STAIRS_FAILED, OFF_ROUTE, TRANSPORT_FAILED, BANK_FAILED, GEAR_FAILED
	}

	public final Kind kind;
	public final WorldPoint from;
	public final WorldPoint to;
	public final long atMs;

	public Failure(Kind kind, WorldPoint from, WorldPoint to, long atMs)
	{
		this.kind = kind;
		this.from = from;
		this.to = to;
		this.atMs = atMs;
	}

	@Override
	public String toString()
	{
		return kind + " " + from.getX() + "," + from.getY() + "," + from.getPlane()
			+ (to == null ? "" : " -> " + to.getX() + "," + to.getY() + "," + to.getPlane());
	}
}
