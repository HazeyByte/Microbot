package net.runelite.cache;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class DoorDumperTest
{
	@Test
	public void straightWallsCloseOneSide()
	{
		// CollisionMapDumper: orientation 0 = wall on west, 1 = north, 2 = east, 3 = south.
		assertEquals("W", DoorDumper.sidesOf(0, 0));
		assertEquals("N", DoorDumper.sidesOf(0, 1));
		assertEquals("E", DoorDumper.sidesOf(0, 2));
		assertEquals("S", DoorDumper.sidesOf(0, 3));
	}

	@Test
	public void lShapedWallsCloseTwoSides()
	{
		// CollisionMapDumper lines 262-272: the second edge is the next side clockwise.
		assertEquals("WN", DoorDumper.sidesOf(2, 0));
		assertEquals("NE", DoorDumper.sidesOf(2, 1));
		assertEquals("ES", DoorDumper.sidesOf(2, 2));
		assertEquals("SW", DoorDumper.sidesOf(2, 3));
	}

	@Test
	public void diagonalWallsCloseAllFourSides()
	{
		assertEquals("NESW", DoorDumper.sidesOf(9, 0));
		assertEquals("NESW", DoorDumper.sidesOf(9, 1));
	}

	@Test
	public void cornersAndSceneryCloseNothing()
	{
		assertEquals("", DoorDumper.sidesOf(1, 0));
		assertEquals("", DoorDumper.sidesOf(3, 2));
		assertEquals("", DoorDumper.sidesOf(10, 0));
	}
}
