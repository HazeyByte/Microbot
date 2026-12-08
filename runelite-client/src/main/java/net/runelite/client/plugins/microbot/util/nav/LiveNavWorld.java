package net.runelite.client.plugins.microbot.util.nav;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.util.Global;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.walker.Rs2Walker;

/** The real client. Each read goes through the existing Rs2 helpers, which hop to the client thread. */
public final class LiveNavWorld implements NavWorld
{
	@Override
	public WorldPoint playerTile()
	{
		return Rs2Player.getWorldLocation();
	}

	@Override
	public boolean isMoving()
	{
		return Rs2Player.isMoving();
	}

	@Override
	public boolean isLoggedIn()
	{
		return Microbot.isLoggedIn();
	}

	@Override
	public boolean humanInput()
	{
		return InputArbiter.isHuman();
	}

	@Override
	public boolean edgePassable(WorldPoint from, WorldPoint to)
	{
		return Rs2Tile.isEdgePassable(from, to);
	}

	@Override
	public boolean reachable(WorldPoint tile)
	{
		return Rs2Tile.isTileReachable(tile);
	}

	@Override
	public Optional<DoorSight> doorOn(WorldPoint from, WorldPoint to)
	{
		throw new UnsupportedOperationException("doors are wired in Task 9");
	}

	@Override
	public boolean clickWalk(WorldPoint tile)
	{
		// Minimap first; the game view when the tile is not on the minimap. Never toggles run.
		return Rs2Walker.walkMiniMap(tile) || Rs2Walker.walkFastCanvas(tile, false);
	}

	@Override
	public boolean interact(DoorSight door, String action)
	{
		throw new UnsupportedOperationException("doors are wired in Task 9");
	}

	@Override
	public boolean climb(Transport row)
	{
		throw new UnsupportedOperationException("stairs are wired in Task 9");
	}

	@Override
	public String lastRefusalMessage()
	{
		return null;
	}

	@Override
	public long nowMs()
	{
		return System.currentTimeMillis();
	}

	@Override
	public boolean sleepUntil(BooleanSupplier condition, long timeoutMs)
	{
		return Global.sleepUntil(condition, (int) timeoutMs);
	}
}
