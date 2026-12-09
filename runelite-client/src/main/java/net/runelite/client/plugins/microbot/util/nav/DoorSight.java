package net.runelite.client.plugins.microbot.util.nav;

import java.util.List;
import net.runelite.api.coords.WorldPoint;

/** A door or gate as the live scene shows it right now. */
public final class DoorSight
{
	public final int objectId;
	public final WorldPoint tile;
	public final List<String> actions;

	public DoorSight(int objectId, WorldPoint tile, List<String> actions)
	{
		this.objectId = objectId;
		this.tile = tile;
		this.actions = List.copyOf(actions);
	}
}
