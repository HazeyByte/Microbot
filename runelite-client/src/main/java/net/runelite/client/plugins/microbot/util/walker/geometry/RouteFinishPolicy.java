package net.runelite.client.plugins.microbot.util.walker.geometry;

import net.runelite.api.coords.WorldPoint;

/** When a route needs another click near its end, and which tile that click should take. */
public final class RouteFinishPolicy {
    /** A click this close to the route end only sets up a second click onto the end itself. */
    public static final int SNAP_TO_END_TILES = 2;

    private RouteFinishPolicy() {
    }

    /** The game is already walking the player into the finish area, so another click only wastes one. */
    public static boolean alreadyHeadingToFinish(WorldPoint destination, WorldPoint goal, int finishTiles) {
        return destination != null && goal != null
                && destination.getPlane() == goal.getPlane()
                && destination.distanceTo2D(goal) <= finishTiles;
    }

    public static WorldPoint snapToRouteEnd(WorldPoint click, WorldPoint routeEnd) {
        if (click == null || routeEnd == null || click.getPlane() != routeEnd.getPlane()) {
            return click;
        }
        return click.distanceTo2D(routeEnd) <= SNAP_TO_END_TILES ? routeEnd : click;
    }
}
