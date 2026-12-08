package net.runelite.client.plugins.microbot.util.nav;

import net.runelite.client.plugins.microbot.shortestpath.Transport;

/** One traversable connection out of a tile. */
public final class NavStep
{
	public final int toPacked;
	public final EdgeKind kind;
	/** Ticks. */
	public final int cost;
	/** Set when {@link #kind} is DOOR. */
	public final DoorRow door;
	/** Set when {@link #kind} is STAIRS. */
	public final Transport stairs;

	NavStep(int toPacked, EdgeKind kind, int cost, DoorRow door, Transport stairs)
	{
		this.toPacked = toPacked;
		this.kind = kind;
		this.cost = cost;
		this.door = door;
		this.stairs = stairs;
	}
}
