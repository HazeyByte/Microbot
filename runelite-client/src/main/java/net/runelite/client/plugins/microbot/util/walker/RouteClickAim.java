package net.runelite.client.plugins.microbot.util.walker;

/**
 * How far along the route a minimap click aims, in tiles. A player who knows the route clicks as far
 * out as the minimap shows, but not to the same tile every time: most clicks land between 85% and the
 * edge on a curve that leans to the edge (no hard band, no single distance), and about one in twelve
 * is a shorter hop anywhere in range. Always-full-reach put 59% of devtest7 clicks on 33-35 tiles; the
 * older 72-98% curve never reached the edge.
 */
final class RouteClickAim
{
	static final double SHORT_HOP_CHANCE = 1.0 / 12;
	private static final double OUTER_MIN_FRACTION = 0.85;
	private static final double OUTER_SPAN_FRACTION = 0.15;

	private RouteClickAim()
	{
	}

	/**
	 * @param floor   shortest useful click; clamped to {@code visible} when the minimap shows less
	 * @param visible furthest route distance the minimap shows
	 * @param u       uniform draw in [0, 1)
	 * @return tiles in {@code [min(floor, visible), visible]}
	 */
	static int aim(int floor, int visible, boolean shortHop, double u)
	{
		int lo = Math.min(floor, visible);
		if (visible <= lo)
		{
			return visible;
		}
		int aim;
		if (shortHop)
		{
			aim = lo + (int) (u * (visible - lo + 1));
		}
		else
		{
			// u^(2/3) leans to the edge without stacking ~30% of clicks on one tile next to it, as sqrt did.
			aim = (int) Math.round(visible * (OUTER_MIN_FRACTION + OUTER_SPAN_FRACTION * Math.pow(u, 2.0 / 3)));
		}
		return Math.max(lo, Math.min(visible, aim));
	}
}
