package net.runelite.client.plugins.microbot.util.walker;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class Rs2WalkerMovementAimTest
{
	@Test
	public void nothingVisibleKeepsTheOldReach()
	{
		assertEquals(-1, Rs2WalkerMovement.minimapAimReach(17, 0));
	}

	@Test
	public void visibleBelowTheFloorKeepsTheOldReach()
	{
		assertEquals(-1, Rs2WalkerMovement.minimapAimReach(17, 5));
	}

	@Test
	public void aimFollowsRouteClickAimAndCapsAtMaxEuclidean()
	{
		assertEquals(30, Rs2WalkerMovement.minimapAimReach(36, 30, false, 0.999));
		assertEquals(26, Rs2WalkerMovement.minimapAimReach(36, 30, false, 0.0));
		assertEquals(17, Rs2WalkerMovement.minimapAimReach(17, 30, false, 0.999));
		assertEquals(-1, Rs2WalkerMovement.minimapAimReach(17, 5, false, 0.5));
	}

	@Test
	public void anchorFarAheadOfThePlayerIsReplacedByThePlayersOwnRouteIndex()
	{
		java.util.List<net.runelite.api.coords.WorldPoint> route = new java.util.ArrayList<>();
		net.runelite.api.coords.WorldPoint start = new net.runelite.api.coords.WorldPoint(3200, 3200, 0);
		for (int i = 0; i < 30; i++)
		{
			route.add(start.dx(i));
		}
		assertEquals(2, Rs2WalkerMovement.playerRouteIndex(route, start.dx(2), 17, () -> 2));
		assertEquals(3, Rs2WalkerMovement.playerRouteIndex(route, start.dx(2), 3, () -> 2));
		assertEquals(2, Rs2WalkerMovement.playerRouteIndex(route, start.dx(2), -1, () -> 2));
		assertEquals(2, Rs2WalkerMovement.playerRouteIndex(route, start.dx(2), 99, () -> 2));
	}

	@Test
	public void reachTagShowsAimOverVisibleOrADash()
	{
		assertEquals("15/17", Rs2WalkerMovement.reachTag(15, 17));
		assertEquals("-", Rs2WalkerMovement.reachTag(-1, 0));
	}

	@Test
	public void clicksWithoutAnAimMeasurementLogADash()
	{
		assertEquals("-", Rs2WalkerMovement.clickReachTag(false, 15, 17));
		assertEquals("15/17", Rs2WalkerMovement.clickReachTag(true, 15, 17));
	}

	@Test
	public void canvasAfterAFailedMinimapFirstAttemptIsLoggedAsAMiss()
	{
		assertEquals("minimap-miss", Rs2WalkerMovement.canvasReason(true, "open-ground"));
		assertEquals("approach", Rs2WalkerMovement.canvasReason(false, "approach"));
	}

	@Test
	public void anAimMeasurementIsReportedOnce()
	{
		Rs2WalkerMovement.recordAim(15, 17);
		assertEquals("15/17", Rs2WalkerMovement.consumeReachTag(true));
		assertEquals("-", Rs2WalkerMovement.consumeReachTag(true));
		Rs2WalkerMovement.recordAim(15, 17);
		assertEquals("-", Rs2WalkerMovement.consumeReachTag(false));
		assertEquals("-", Rs2WalkerMovement.consumeReachTag(true));
	}

	@Test
	public void canvasReachStopsWhereFarClicksStartMissing()
	{
		net.runelite.api.coords.WorldPoint player = new net.runelite.api.coords.WorldPoint(3200, 3200, 0);
		assertTrue(Rs2WalkerMovement.withinCanvasReach(player.dx(14), player));
		assertFalse(Rs2WalkerMovement.withinCanvasReach(player.dx(15), player));
		// A radius, as the evidence was measured: 10,10 is 14.1 tiles away, not 10.
		assertFalse(Rs2WalkerMovement.withinCanvasReach(player.dx(10).dy(10), player));
		assertTrue(Rs2WalkerMovement.withinCanvasReach(player.dx(9).dy(10), player));
	}

	// F2P-16, devtest7: a scan started 20 tiles ahead picked tiles behind walls and refused them (4 to 11).
	@Test
	public void minimapAimSelectionStartsAtThePlayersRouteIndex()
	{
		java.util.List<net.runelite.api.coords.WorldPoint> route = new java.util.ArrayList<>();
		net.runelite.api.coords.WorldPoint start = new net.runelite.api.coords.WorldPoint(3200, 3200, 0);
		for (int i = 0; i < 40; i++)
		{
			route.add(start.dx(i));
		}
		net.runelite.api.coords.WorldPoint player = route.get(3);
		org.mockito.stubbing.Answer<Object> stubSelection = invocation ->
				"selectRouteClickTargetAnchored".equals(invocation.getMethod().getName())
						? route.get(30) : invocation.callRealMethod();
		try (org.mockito.MockedStatic<RouteMinimapReach> minimap = org.mockito.Mockito.mockStatic(RouteMinimapReach.class,
				org.mockito.Mockito.CALLS_REAL_METHODS);
			 org.mockito.MockedStatic<Rs2WalkerMovement> movement = org.mockito.Mockito.mockStatic(Rs2WalkerMovement.class,
				 stubSelection))
		{
			minimap.when(() -> RouteMinimapReach.visibleTilesLive(org.mockito.Mockito.any(), org.mockito.Mockito.anyInt(),
					org.mockito.Mockito.any(), org.mockito.Mockito.anyInt())).thenReturn(new java.util.HashSet<>(route));

			Rs2WalkerMovement.selectRouteClickTarget(route, player, 35, 20, true);

			movement.verify(() -> Rs2WalkerMovement.selectRouteClickTargetAnchored(org.mockito.Mockito.any(),
					org.mockito.Mockito.any(), org.mockito.Mockito.anyInt(), org.mockito.Mockito.eq(3),
					org.mockito.Mockito.any()));
		}
	}

	// Anchored at the player already, the -1 retry repeated the same scan: two client-thread BFS for nothing.
	@Test
	public void selectionAnchoredAtThePlayerDoesNotRetryFromThePlayer()
	{
		java.util.List<net.runelite.api.coords.WorldPoint> route = new java.util.ArrayList<>();
		net.runelite.api.coords.WorldPoint start = new net.runelite.api.coords.WorldPoint(3200, 3200, 0);
		for (int i = 0; i < 40; i++)
		{
			route.add(start.dx(i));
		}
		org.mockito.stubbing.Answer<Object> nothingSelected = invocation ->
				"selectRouteClickTargetAnchored".equals(invocation.getMethod().getName())
						? null : invocation.callRealMethod();
		try (org.mockito.MockedStatic<Rs2WalkerMovement> movement = org.mockito.Mockito.mockStatic(Rs2WalkerMovement.class,
				nothingSelected))
		{
			Rs2WalkerMovement.selectRouteClickTargetWithRetries(route, route.get(3), 20, 35, 3, tile -> true, false);

			movement.verify(() -> Rs2WalkerMovement.selectRouteClickTargetAnchored(org.mockito.Mockito.any(),
					org.mockito.Mockito.any(), org.mockito.Mockito.anyInt(), org.mockito.Mockito.eq(-1),
					org.mockito.Mockito.any()), org.mockito.Mockito.never());
		}
	}

	// The canvas search only spans 16 steps, and processWalk's anchor can sit 22 tiles ahead.
	@Test
	public void canvasSearchStartsFromThePlayerNotTheAnchorAhead()
	{
		java.util.List<net.runelite.api.coords.WorldPoint> route = new java.util.ArrayList<>();
		for (int i = 0; i < 30; i++)
		{
			route.add(new net.runelite.api.coords.WorldPoint(3200 + i, 3200, 0));
		}
		assertEquals(2, Rs2WalkerMovement.sceneScanAnchor(route, route.get(2), 22));
	}
}
