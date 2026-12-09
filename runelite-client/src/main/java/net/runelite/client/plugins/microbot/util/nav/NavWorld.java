package net.runelite.client.plugins.microbot.util.nav;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.Transport;

/**
 * Everything the walker may see or do in the game. The executor uses nothing else, so the same
 * logic runs against the real client ({@link LiveNavWorld}) and against a scripted fake in tests.
 */
public interface NavWorld
{
	WorldPoint playerTile();

	boolean isMoving();

	boolean isLoggedIn();

	/** The user is using the mouse or keyboard. */
	boolean humanInput();

	/** Can the player step from one tile to its neighbour right now, by the live scene? */
	boolean edgePassable(WorldPoint from, WorldPoint to);

	/** Can the player walk to this tile right now without opening anything? */
	boolean reachable(WorldPoint tile);

	/** The door or gate standing on this edge in the live scene, if any. */
	Optional<DoorSight> doorOn(WorldPoint from, WorldPoint to);

	/** One walk click. True if the click was issued; it proves nothing about movement. */
	boolean clickWalk(WorldPoint tile);

	boolean interact(DoorSight door, String action);

	boolean climb(Transport row);

	/** A game message since the last interaction that says "no" (locked, can't reach), else null. */
	String lastRefusalMessage();

	long nowMs();

	/** Waits until the condition holds or the time runs out; returns whether it held. */
	boolean sleepUntil(BooleanSupplier condition, long timeoutMs);
}
