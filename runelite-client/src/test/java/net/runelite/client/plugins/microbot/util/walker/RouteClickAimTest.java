package net.runelite.client.plugins.microbot.util.walker;

import java.util.Random;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RouteClickAimTest
{
	@Test
	public void aimAtVisible18LeansToTheEdge()
	{
		assertEquals(15, RouteClickAim.aim(7, 18, false, 0.0));
		assertEquals(17, RouteClickAim.aim(7, 18, false, 0.5));
		assertEquals(18, RouteClickAim.aim(7, 18, false, 0.999));
	}

	@Test
	public void shortHopSpansFloorToVisible()
	{
		assertEquals(7, RouteClickAim.aim(7, 18, true, 0.0));
		assertEquals(18, RouteClickAim.aim(7, 18, true, 0.999));
	}

	@Test
	public void neverExceedsVisibleWhenZoomedIn()
	{
		assertEquals(5, RouteClickAim.aim(7, 5, false, 0.999));
		assertEquals(5, RouteClickAim.aim(7, 5, true, 0.0));
	}

	// devtest7 aimed every click at the full reach: 59% landed on exactly 33-35 tiles.
	@Test
	public void aimReachesTheEdgeWithoutOneDominantDistance()
	{
		Random random = new Random(42);
		int draws = 10_000;
		int visible = 33;
		double sumFraction = 0;
		int[] counts = new int[visible + 1];
		for (int i = 0; i < draws; i++)
		{
			boolean shortHop = random.nextDouble() < RouteClickAim.SHORT_HOP_CHANCE;
			int aim = RouteClickAim.aim(7, visible, shortHop, random.nextDouble());
			assertTrue(aim >= 7 && aim <= visible);
			sumFraction += aim / (double) visible;
			counts[aim]++;
		}
		double mean = sumFraction / draws;
		double atEdge = counts[visible] / (double) draws;
		assertTrue("mean " + mean, mean >= 0.90 && mean <= 0.96);
		assertTrue("edge share " + atEdge, atEdge >= 0.10 && atEdge <= 0.30);
		for (int value = 7; value <= visible; value++)
		{
			assertTrue("aim " + value + " share " + counts[value] / (double) draws, counts[value] / (double) draws <= 0.30);
		}
	}

	@Test
	public void outerAimNeverDropsBelow85PercentOfVisible()
	{
		assertEquals(28, RouteClickAim.aim(7, 33, false, 0.0));
	}
}
