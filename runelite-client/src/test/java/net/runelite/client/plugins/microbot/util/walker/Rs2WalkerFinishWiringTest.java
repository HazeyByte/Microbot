package net.runelite.client.plugins.microbot.util.walker;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/** The finish rules only work if the click paths call them, so these fail when a call is removed. */
public class Rs2WalkerFinishWiringTest
{
	private static final WorldPoint PLAYER = new WorldPoint(3239, 3146, 0);
	private static final WorldPoint GOAL = new WorldPoint(3241, 3146, 0);
	/** Methods that would reach the live client; everything else runs for real. */
	private static final Set<String> CLIENT_MOVEMENT = Set.of("headingTile", "selectRouteClickTarget",
			"findFurthestSceneKnownRawPathPoint", "walkFastCanvasOnScreenOnly", "clickRouteBackedShortWalk");
	private static final AtomicInteger SESSION = new AtomicInteger();

	private MockedStatic<Rs2Player> player;
	private MockedStatic<Rs2WalkerMovement> movement;

	@Before
	public void setUp()
	{
		player = Mockito.mockStatic(Rs2Player.class);
		player.when(Rs2Player::getWorldLocation).thenReturn(PLAYER);
		movement = Mockito.mockStatic(Rs2WalkerMovement.class, stubOrCallReal(CLIENT_MOVEMENT));
		// A new walk target resets the minimap cadence counters, so no test inherits another's.
		Rs2Walker.currentTarget = new WorldPoint(1, SESSION.incrementAndGet(), 3);
	}

	@After
	public void tearDown()
	{
		Rs2Walker.currentTarget = null;
		movement.close();
		player.close();
	}

	/**
	 * CALLS_REAL_METHODS would run the real method inside when() while stubbing it, and these wait 10s
	 * each for a client thread that tests do not have. Named methods answer with defaults until stubbed.
	 */
	private static Answer<Object> stubOrCallReal(Set<String> stubbed)
	{
		return invocation -> stubbed.contains(invocation.getMethod().getName())
				? Mockito.RETURNS_DEFAULTS.answer(invocation)
				: invocation.callRealMethod();
	}

	@Test
	public void routeClickIsSkippedWhenTheGameIsAlreadyHeadingToTheGoal()
	{
		WorldPoint far = new WorldPoint(3220, 3146, 0);
		player.when(Rs2Player::getWorldLocation).thenReturn(far);
		movement.when(Rs2WalkerMovement::headingTile).thenReturn(GOAL);

		assertFalse(Rs2Walker.tryIssueRouteMovementClick(List.of(far, GOAL), List.of(far, GOAL), GOAL, 0,
				"interim close route click", 18, false));

		movement.verify(Rs2WalkerMovement::headingTile);
	}

	@Test
	public void recoveryClickIgnoresTheHeadingCheck()
	{
		WorldPoint far = new WorldPoint(3220, 3146, 0);
		player.when(Rs2Player::getWorldLocation).thenReturn(far);
		movement.when(Rs2WalkerMovement::headingTile).thenReturn(GOAL);
		// The selector picks the player's own tile, so the click path ends without touching the client.
		movement.when(() -> Rs2WalkerMovement.selectRouteClickTarget(
				Mockito.any(), Mockito.any(), Mockito.anyInt(), Mockito.anyInt(), Mockito.anyBoolean())).thenReturn(far);

		assertFalse(Rs2Walker.tryIssueRouteMovementClick(List.of(far, GOAL), List.of(far, GOAL), GOAL, 0,
				"stall recovery click", 10, true));

		movement.verify(Rs2WalkerMovement::headingTile, Mockito.never());
		movement.verify(() -> Rs2WalkerMovement.selectRouteClickTarget(
				Mockito.any(), Mockito.any(), Mockito.anyInt(), Mockito.anyInt(), Mockito.eq(false)));
	}

	@Test
	public void standingOnTheRouteEndNeverClicksIt()
	{
		List<WorldPoint> route = List.of(new WorldPoint(3236, 3146, 0), PLAYER);

		assertEquals(WalkerState.MOVING, Rs2WalkerMovement.tryDirectShortWalk(GOAL, 2, route, route, false));

		movement.verify(() -> Rs2WalkerMovement.clickRouteBackedShortWalk(
				Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt(), Mockito.anyInt()), Mockito.never());
	}

	// 2026-11-07, live: canvas clicks 21 or more tiles away were exact 5 of 10 times, against 5 of 6 within 12.
	@Test
	public void aFarRouteTargetGoesToTheMinimapNotTheCanvas()
	{
		WorldPoint far = new WorldPoint(3239 + 30, 3146, 0);
		// The canvas cap is part of "Minimap-first route clicks"; MinimapFirstSettingTest covers it off.
		try (MockedStatic<Rs2Walker> walker = Mockito.mockStatic(Rs2Walker.class,
				stubOrCallReal(Set.of("walkMiniMap", "minimapFirstRouteClicks"))))
		{
			walker.when(Rs2Walker::minimapFirstRouteClicks).thenReturn(true);
			walker.when(() -> Rs2Walker.walkMiniMap(far)).thenReturn(true);

			assertEquals(far, Rs2WalkerMovement.clickMiniMapOrFallback(List.of(PLAYER, far), far, PLAYER, 35, false, -1));

			movement.verify(() -> Rs2WalkerMovement.walkFastCanvasOnScreenOnly(far, true), Mockito.never());
		}
	}

	@Test
	public void aNearRouteTargetStillUsesTheCanvas()
	{
		WorldPoint near = new WorldPoint(3239 + 10, 3146, 0);
		try (MockedStatic<Rs2Walker> walker = Mockito.mockStatic(Rs2Walker.class, stubOrCallReal(Set.of("walkMiniMap"))))
		{
			movement.when(() -> Rs2WalkerMovement.walkFastCanvasOnScreenOnly(near, true)).thenReturn(true);

			// walkMiniMap answers false, so only the canvas can return this tile.
			assertEquals(near, Rs2WalkerMovement.clickMiniMapOrFallback(List.of(PLAYER, near), near, PLAYER, 35, false, -1));
		}
	}
}
