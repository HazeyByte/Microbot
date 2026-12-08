package net.runelite.client.plugins.microbot.util.nav;

import java.util.List;

/** One door or gate: the tile it stands on, which side of that tile, and what it is. */
public final class DoorRow
{
	public final int x;
	public final int y;
	public final int plane;
	/** N, E, S or W: the side of tile (x, y) the door closes. */
	public final char side;
	public final int objectId;
	public final String name;
	public final List<String> actions;

	public DoorRow(int x, int y, int plane, char side, int objectId, String name, List<String> actions)
	{
		this.x = x;
		this.y = y;
		this.plane = plane;
		this.side = side;
		this.objectId = objectId;
		this.name = name;
		this.actions = List.copyOf(actions);
	}

	/** A door or gate you can open or close; false for a window or any other solid wall. */
	public boolean operable()
	{
		return actions.contains("Open") || actions.contains("Close");
	}

	@Override
	public String toString()
	{
		return name + " " + objectId + " @ " + x + "," + y + "," + plane + " " + side;
	}
}
