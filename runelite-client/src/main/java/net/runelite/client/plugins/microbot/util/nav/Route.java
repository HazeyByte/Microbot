package net.runelite.client.plugins.microbot.util.nav;

import java.util.List;
import net.runelite.api.coords.WorldPoint;

/** A planned route: every tile, grouped into legs the executor runs one at a time. */
public final class Route
{
	private final List<Leg> legs;
	private final List<WorldPoint> tiles;
	private final int cost;

	Route(List<Leg> legs, List<WorldPoint> tiles, int cost)
	{
		this.legs = List.copyOf(legs);
		this.tiles = List.copyOf(tiles);
		this.cost = cost;
	}

	public List<Leg> legs()
	{
		return legs;
	}

	/** Start tile first. A route that is already at its goal has one tile and no legs. */
	public List<WorldPoint> tiles()
	{
		return tiles;
	}

	/** Ticks. */
	public int cost()
	{
		return cost;
	}
}
