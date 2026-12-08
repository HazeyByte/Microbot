package net.runelite.client.plugins.microbot.util.walker.geometry;

import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Varrock square, 2026-11-07: three clicks in four seconds for one tile. A route click went to the tile
 * beside the goal, the goal was clicked a second later on the run, then again once the player stopped.
 */
public class RouteFinishPolicyTest
{
	private static final WorldPoint GOAL = new WorldPoint(3212, 3424, 0);

	@Test
	public void headingToTheGoalNeedsNoClick()
	{
		assertTrue(RouteFinishPolicy.alreadyHeadingToFinish(GOAL, GOAL, 0));
	}

	@Test
	public void headingInsideTheFinishDistanceNeedsNoClick()
	{
		assertTrue(RouteFinishPolicy.alreadyHeadingToFinish(new WorldPoint(3213, 3423, 0), GOAL, 1));
	}

	@Test
	public void headingOutsideTheFinishDistanceStillNeedsAClick()
	{
		assertFalse(RouteFinishPolicy.alreadyHeadingToFinish(new WorldPoint(3213, 3423, 0), GOAL, 0));
	}

	@Test
	public void noDestinationStillNeedsAClick()
	{
		assertFalse(RouteFinishPolicy.alreadyHeadingToFinish(null, GOAL, 5));
	}

	@Test
	public void destinationOnAnotherPlaneStillNeedsAClick()
	{
		assertFalse(RouteFinishPolicy.alreadyHeadingToFinish(new WorldPoint(3212, 3424, 1), GOAL, 5));
	}

	@Test
	public void noGoalStillNeedsAClick()
	{
		assertFalse(RouteFinishPolicy.alreadyHeadingToFinish(GOAL, null, 5));
	}

	@Test
	public void clickBesideTheRouteEndBecomesTheRouteEnd()
	{
		assertEquals(GOAL, RouteFinishPolicy.snapToRouteEnd(new WorldPoint(3213, 3423, 0), GOAL));
		assertEquals(GOAL, RouteFinishPolicy.snapToRouteEnd(new WorldPoint(3214, 3424, 0), GOAL));
	}

	@Test
	public void clickFurtherFromTheRouteEndIsKept()
	{
		WorldPoint click = new WorldPoint(3215, 3424, 0);
		assertEquals(click, RouteFinishPolicy.snapToRouteEnd(click, GOAL));
	}

	@Test
	public void clickOnAnotherPlaneIsKept()
	{
		WorldPoint click = new WorldPoint(3213, 3424, 1);
		assertEquals(click, RouteFinishPolicy.snapToRouteEnd(click, GOAL));
	}

	@Test
	public void noRouteEndKeepsTheClick()
	{
		assertEquals(GOAL, RouteFinishPolicy.snapToRouteEnd(GOAL, null));
	}
}
