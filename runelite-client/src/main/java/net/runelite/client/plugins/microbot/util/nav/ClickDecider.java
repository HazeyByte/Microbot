package net.runelite.client.plugins.microbot.util.nav;

import java.util.List;
import net.runelite.api.coords.WorldPoint;

/** Chooses where the next movement click goes. */
interface ClickDecider
{
	/**
	 * @param legTiles the walking leg being executed, first tile to last
	 * @param player   where the player stands now
	 * @return the leg tile to click
	 */
	WorldPoint next(List<WorldPoint> legTiles, WorldPoint player);

	/** Placeholder until the click planner: the furthest leg tile within 12 tiles of the player. */
	ClickDecider TWELVE_AHEAD = (legTiles, player) -> {
		int nearest = 0;
		int best = Integer.MAX_VALUE;
		for (int i = 0; i < legTiles.size(); i++)
		{
			WorldPoint tile = legTiles.get(i);
			int d = tile.getPlane() == player.getPlane() ? tile.distanceTo2D(player) : Integer.MAX_VALUE;
			if (d <= best)
			{
				best = d;
				nearest = i;
			}
		}
		return legTiles.get(Math.min(legTiles.size() - 1, nearest + 12));
	};
}
