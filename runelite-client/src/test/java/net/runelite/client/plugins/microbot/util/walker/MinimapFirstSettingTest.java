package net.runelite.client.plugins.microbot.util.walker;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathConfig;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;

/**
 * "Minimap-first route clicks" (default off). Off must give upstream's route-click behaviour, so an A/B in
 * one jar compares minimap-first against what users run today.
 */
public class MinimapFirstSettingTest
{
	private static final WorldPoint PLAYER = new WorldPoint(3239, 3146, 0);
	private static final AtomicInteger SESSION = new AtomicInteger();

	private ShortestPathConfig previous;
	private ShortestPathConfig config;

	@Before
	public void setUp()
	{
		previous = Rs2Walker.config;
		config = Mockito.mock(ShortestPathConfig.class);
		Rs2Walker.config = config;
		Rs2Walker.currentTarget = new WorldPoint(2, SESSION.incrementAndGet(), 3);
	}

	@After
	public void tearDown()
	{
		Rs2Walker.config = previous;
		Rs2Walker.currentTarget = null;
	}

	private static Answer<Object> stubOrCallReal(Set<String> stubbed)
	{
		return invocation -> stubbed.contains(invocation.getMethod().getName())
				? Mockito.RETURNS_DEFAULTS.answer(invocation)
				: invocation.callRealMethod();
	}

	@Test
	public void offByDefaultAndWithoutAConfig()
	{
		assertFalse(Rs2Walker.minimapFirstRouteClicks());
		Rs2Walker.config = null;
		assertFalse(Rs2Walker.minimapFirstRouteClicks());
	}

	@Test
	public void followsTheSetting()
	{
		Mockito.when(config.minimapFirstRouteClicks()).thenReturn(true);
		assertTrue(Rs2Walker.minimapFirstRouteClicks());
	}

	@Test
	public void offTheMainRouteClickKeepsTheNormalReach()
	{
		// 9, not 11: without a live minimap the stride reach itself falls back to 11.
		assertEquals(9, Rs2Walker.mainRouteClickReach(9));
	}

	@Test
	public void offTheCanvasSearchKeepsUpstreamReachAndAnchor()
	{
		List<WorldPoint> route = List.of(PLAYER, PLAYER.dx(1), PLAYER.dx(2));
		assertEquals(32, Rs2WalkerMovement.canvasSceneReach());
		assertEquals(22, Rs2WalkerMovement.canvasSceneAnchor(route, PLAYER, 22));

		Mockito.when(config.minimapFirstRouteClicks()).thenReturn(true);
		assertEquals(Rs2WalkerMovement.ROUTE_CANVAS_REACH_TILES, Rs2WalkerMovement.canvasSceneReach());
	}

	@Test
	public void offTheRouteClickUsesUpstreamSelectionAndCadence()
	{
		WorldPoint far = new WorldPoint(3220, 3146, 0);
		WorldPoint goal = new WorldPoint(3241, 3146, 0);
		try (MockedStatic<Rs2Player> player = Mockito.mockStatic(Rs2Player.class);
			 MockedStatic<Rs2WalkerMovement> movement = Mockito.mockStatic(Rs2WalkerMovement.class,
				 stubOrCallReal(Set.of("headingTile", "selectRouteClickTarget", "clickMiniMapOrFallback"))))
		{
			player.when(Rs2Player::getWorldLocation).thenReturn(far);
			movement.when(() -> Rs2WalkerMovement.selectRouteClickTarget(any(), any(), anyInt(), anyInt(), anyBoolean()))
					.thenReturn(far.dx(10));

			Rs2Walker.tryIssueRouteMovementClick(List.of(far, goal), List.of(far, goal), goal, 0,
					"interim close route click", 18, false);

			movement.verify(() -> Rs2WalkerMovement.selectRouteClickTarget(any(), any(), anyInt(), anyInt(), eq(false)));
			movement.verify(() -> Rs2WalkerMovement.clickMiniMapOrFallback(any(), any(), any(), anyInt(), anyBoolean(),
					anyInt(), eq(false)));
		}
	}

	/**
	 * processWalk cannot run headless, so this reads the source: its main route click once passed a literal
	 * {@code true} and used the minimap-first click policy with the setting off.
	 */
	@Test
	public void noRouteClickHardCodesTheMinimapFirstPolicy() throws java.io.IOException
	{
		java.nio.file.Path dir = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
		String relative = "runelite-client/src/main/java/net/runelite/client/plugins/microbot/util/walker/Rs2Walker.java";
		while (dir != null && !java.nio.file.Files.isRegularFile(dir.resolve(relative)))
		{
			dir = dir.getParent();
		}
		assertTrue("Rs2Walker.java not found", dir != null);
		String source = new String(java.nio.file.Files.readAllBytes(dir.resolve(relative)),
				java.nio.charset.StandardCharsets.UTF_8);
		assertTrue("the source no longer calls clickMiniMapOrFallback", source.contains("clickMiniMapOrFallback("));
		assertFalse("a route click passes a literal true as its click-mode policy",
				java.util.regex.Pattern.compile("clickMiniMapOrFallback\\([^;]*,\\s*true\\);").matcher(source).find());
	}

	@Test
	public void offAFarTargetMayStillUseTheCanvas()
	{
		WorldPoint far = PLAYER.dx(30);
		try (MockedStatic<Rs2WalkerMovement> movement = Mockito.mockStatic(Rs2WalkerMovement.class,
				stubOrCallReal(Set.of("findFurthestSceneKnownRawPathPoint", "walkFastCanvasOnScreenOnly",
						"walkRawPathMiniMapTargetToward")));
			 MockedStatic<Rs2Walker> walker = Mockito.mockStatic(Rs2Walker.class,
				 stubOrCallReal(Set.of("walkMiniMap", "walkMiniMapToward"))))
		{
			movement.when(() -> Rs2WalkerMovement.walkFastCanvasOnScreenOnly(far, true)).thenReturn(true);

			assertEquals(far, Rs2WalkerMovement.clickMiniMapOrFallback(List.of(PLAYER, far), far, PLAYER, 35, false, -1));
		}
	}
}
