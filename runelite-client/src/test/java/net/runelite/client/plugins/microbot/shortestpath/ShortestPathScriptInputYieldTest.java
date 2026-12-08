package net.runelite.client.plugins.microbot.shortestpath;

import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ShortestPathScriptInputYieldTest
{
	@Test
	public void humanInputExitPreservesManualWalkForResume()
	{
		assertTrue(ShortestPathScript.shouldPreserveTargetAfterExit(
			WalkerState.EXIT, true));
		assertFalse(ShortestPathScript.shouldPreserveTargetAfterExit(
			WalkerState.EXIT, false));
		assertFalse(ShortestPathScript.shouldPreserveTargetAfterExit(
			WalkerState.ARRIVED, true));
	}

	@Test
	public void walkThatGaveUpOnItsOwnGetsANoticeButACancelledOneDoesNot()
	{
		net.runelite.api.coords.WorldPoint target = new net.runelite.api.coords.WorldPoint(3200, 3210, 0);
		org.junit.Assert.assertEquals("Walk to 3200, 3210 stopped early (not-logged-in).",
			ShortestPathScript.exitNotice(target, "not-logged-in"));
		org.junit.Assert.assertNull(ShortestPathScript.exitNotice(target, "cancel:processWalk:entry"));
		org.junit.Assert.assertNull(ShortestPathScript.exitNotice(target, null));
	}
}
