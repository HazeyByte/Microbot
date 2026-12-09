package net.runelite.client.plugins.microbot.util.walker;

import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.util.walker.door.DoorAttemptLedger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Varrock Museum back door, 2026-11-07, live: 15 Open clicks in 55 seconds and 5 strike-outs. Striking out
 * blocked the route edge but left the door claim, so the claim kept clicking and the replanned route never ran.
 */
public class DoorStrikeOutClaimTest
{
	private static final WorldPoint OUTSIDE = new WorldPoint(3265, 3441, 0);
	private static final WorldPoint INSIDE = new WorldPoint(3265, 3442, 0);
	private static final WorldPoint OTHER = new WorldPoint(3266, 3441, 0);

	@Before
	@After
	public void clean()
	{
		// Withdraw, not just drain: a strike-out also learned a blocked edge that would outlive this test.
		Rs2WalkerDoors.withdrawWalkScopedDoorBlocks();
		Rs2WalkerDoors.clearDoorCrossFailures(OUTSIDE, INSIDE);
		Rs2Walker.doorAttemptLedger.clearLatestAttempt();
		Rs2Walker.clearWalledDoorClaim();
		Rs2Walker.setResumingAfterTakeover(false);
	}

	private static void strikeOut()
	{
		for (int i = 0; i < 3; i++)
		{
			Rs2WalkerDoors.registerDoorCrossFailure(OUTSIDE, INSIDE, true, "refused-open");
		}
	}

	@Test
	public void ledgerRemembersAStrikeOutInBothDirections()
	{
		DoorAttemptLedger ledger = new DoorAttemptLedger();
		ledger.recordStrikeOut(OUTSIDE, INSIDE);
		assertTrue(ledger.isStruckOut(OUTSIDE, INSIDE));
		assertTrue(ledger.isStruckOut(INSIDE, OUTSIDE));
		assertFalse(ledger.isStruckOut(OUTSIDE, OTHER));
	}

	@Test
	public void aNewWalkForgetsStrikeOuts()
	{
		DoorAttemptLedger ledger = new DoorAttemptLedger();
		ledger.recordStrikeOut(OUTSIDE, INSIDE);
		ledger.drainWalkScopedBlocks();
		assertFalse(ledger.isStruckOut(OUTSIDE, INSIDE));
	}

	@Test
	public void strikingOutClearsTheDoorClaim()
	{
		Rs2Walker.doorAttemptLedger.markAttempt(OUTSIDE, OUTSIDE, INSIDE, System.currentTimeMillis());
		Rs2WalkerMovement.rememberWalledDoorEdge(new WorldPoint[] {OUTSIDE, INSIDE});

		strikeOut();

		assertTrue(Rs2Walker.doorAttemptLedger.isStruckOut(OUTSIDE, INSIDE));
		assertNull("the claim would keep clicking the refused door", Rs2Walker.doorAttemptLedger.latestAttempt());
		assertNull(Rs2Walker.routeState.walledDoorEdgeFrom);
	}

	@Test
	public void aStruckOutEdgeCannotBeClaimedAgain()
	{
		strikeOut();

		Rs2WalkerMovement.rememberWalledDoorEdge(new WorldPoint[] {INSIDE, OUTSIDE});

		assertNull(Rs2Walker.routeState.walledDoorEdgeFrom);
	}

	@Test
	public void otherEdgesCanStillBeClaimed()
	{
		strikeOut();

		Rs2WalkerMovement.rememberWalledDoorEdge(new WorldPoint[] {OUTSIDE, OTHER});

		assertTrue(OUTSIDE.equals(Rs2Walker.routeState.walledDoorEdgeFrom));
	}

	@Test
	public void aTakeoverResumeKeepsItsStrikeOuts()
	{
		strikeOut();

		Rs2Walker.setResumingAfterTakeover(true);
		Rs2Walker.withdrawPreviousWalkScopedBlocks(1);

		assertTrue(Rs2Walker.doorAttemptLedger.isStruckOut(OUTSIDE, INSIDE));
	}

	@Test
	public void aNewWalkWithdrawsThem()
	{
		strikeOut();

		Rs2Walker.withdrawPreviousWalkScopedBlocks(1);

		assertFalse(Rs2Walker.doorAttemptLedger.isStruckOut(OUTSIDE, INSIDE));
	}

	// Doors 2398 and 2399, 2026-11-07, live: locked, so the goal moved to the rim under the player and the walk
	// returned ARRIVED one tile short. walkTo reads ARRIVED as success.
	private static final WorldPoint RIM = new WorldPoint(3251, 3386, 0);
	private static final WorldPoint BEHIND_LOCKED_DOOR = new WorldPoint(3251, 3385, 0);

	@Test
	public void aDoorRefusalBeforeTheRequestedGoalIsUnreachable()
	{
		org.junit.Assert.assertEquals(WalkerState.UNREACHABLE,
				Rs2Walker.rimWalkState(WalkerState.ARRIVED, RIM, BEHIND_LOCKED_DOOR, 0, true, true));
	}

	@Test
	public void aGoalSealedFromTheStartStillArrivesBesideIt()
	{
		org.junit.Assert.assertEquals(WalkerState.ARRIVED,
				Rs2Walker.rimWalkState(WalkerState.ARRIVED, RIM, BEHIND_LOCKED_DOOR, 0, false, false));
	}

	@Test
	public void aRefusalThatStillEndedInsideTheDistanceArrives()
	{
		org.junit.Assert.assertEquals(WalkerState.ARRIVED,
				Rs2Walker.rimWalkState(WalkerState.ARRIVED, RIM, BEHIND_LOCKED_DOOR, 1, true, true));
	}

	@Test
	public void noRequestedGoalKeepsTheWalkersAnswer()
	{
		org.junit.Assert.assertEquals(WalkerState.ARRIVED, Rs2Walker.rimWalkState(WalkerState.ARRIVED, RIM, null, 0, true, true));
	}

	@Test
	public void aWalkThatDidNotArriveStaysAnExit()
	{
		org.junit.Assert.assertEquals(WalkerState.EXIT,
				Rs2Walker.rimWalkState(WalkerState.EXIT, RIM, BEHIND_LOCKED_DOOR, 0, true, true));
	}

	@Test
	public void ledgerReportsWhetherThisWalkHadAStrikeOut()
	{
		DoorAttemptLedger ledger = new DoorAttemptLedger();
		assertFalse(ledger.hasStrikeOuts());
		ledger.recordStrikeOut(OUTSIDE, INSIDE);
		assertTrue(ledger.hasStrikeOuts());
		ledger.drainWalkScopedBlocks();
		assertFalse(ledger.hasStrikeOuts());
	}

	// A door refused somewhere along the way says nothing about a goal that never had a route.
	@Test
	public void anUnrelatedRefusalLeavesASealedGoalArrived()
	{
		org.junit.Assert.assertEquals(WalkerState.ARRIVED,
				Rs2Walker.rimWalkState(WalkerState.ARRIVED, RIM, BEHIND_LOCKED_DOOR, 0, false, true));
	}

	@Test
	public void noPlayerPositionKeepsTheWalkersAnswer()
	{
		org.junit.Assert.assertEquals(WalkerState.ARRIVED,
				Rs2Walker.rimWalkState(WalkerState.ARRIVED, null, BEHIND_LOCKED_DOOR, 0, true, true));
	}
}
