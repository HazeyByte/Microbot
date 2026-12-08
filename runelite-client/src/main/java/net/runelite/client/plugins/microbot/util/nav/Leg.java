package net.runelite.client.plugins.microbot.util.nav;

import java.util.List;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.Transport;

/** One stretch of a route that is executed, and verified, in one way. */
public abstract class Leg
{
	/** The tiles of this leg, first to last; the first is where the previous leg ended. */
	public abstract List<WorldPoint> tiles();

	/** Consecutive proven-open steps. */
	public static final class WalkLeg extends Leg
	{
		private final List<WorldPoint> tiles;

		WalkLeg(List<WorldPoint> tiles)
		{
			this.tiles = List.copyOf(tiles);
		}

		@Override
		public List<WorldPoint> tiles()
		{
			return tiles;
		}

		@Override
		public String toString()
		{
			return "walk " + tiles.size() + " tiles to " + tiles.get(tiles.size() - 1);
		}
	}

	/** One step across an edge with a door or gate on it. */
	public static final class DoorLeg extends Leg
	{
		public final WorldPoint from;
		public final WorldPoint to;
		public final DoorRow door;

		DoorLeg(WorldPoint from, WorldPoint to, DoorRow door)
		{
			this.from = from;
			this.to = to;
			this.door = door;
		}

		@Override
		public List<WorldPoint> tiles()
		{
			return List.of(from, to);
		}

		@Override
		public String toString()
		{
			return "door " + door;
		}
	}

	/** One climb: stairs, a ladder or a trapdoor. */
	public static final class StairsLeg extends Leg
	{
		public final WorldPoint from;
		public final WorldPoint to;
		public final Transport row;

		StairsLeg(WorldPoint from, WorldPoint to, Transport row)
		{
			this.from = from;
			this.to = to;
			this.row = row;
		}

		@Override
		public List<WorldPoint> tiles()
		{
			return List.of(from, to);
		}

		@Override
		public String toString()
		{
			return "climb " + row.getAction() + " " + from + " -> " + to;
		}
	}
}
