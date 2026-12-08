package net.runelite.client.plugins.microbot.util.nav;

/** What connects two tiles. */
public enum EdgeKind
{
	/** Proven walkable by the collision flags. */
	OPEN,
	/** Walkable only if the door or gate on this edge is open. */
	DOOR,
	/** A climb (stairs, ladder, trapdoor) that needs nothing. */
	STAIRS,
	/** Not passable. */
	BLOCKED,
	/** No collision data for the region: nothing can be proven. */
	UNKNOWN
}
