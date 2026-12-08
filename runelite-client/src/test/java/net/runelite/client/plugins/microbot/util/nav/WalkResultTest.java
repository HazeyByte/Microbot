package net.runelite.client.plugins.microbot.util.nav;

import java.util.List;
import net.runelite.api.coords.WorldPoint;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WalkResultTest
{
	@Test
	public void resultCarriesStateReasonAndFailures()
	{
		Failure refused = new Failure(Failure.Kind.DOOR_REFUSED, new WorldPoint(3242, 3412, 0), new WorldPoint(3241, 3412, 0), 5_000L);

		WalkResult result = new WalkResult(WalkResult.State.UNREACHABLE, "door refused", List.of(refused), 2, 9_000L, 7);

		assertEquals(WalkResult.State.UNREACHABLE, result.state());
		assertEquals("door refused", result.reason());
		assertEquals(List.of(refused), result.failures());
		assertEquals(2, result.replans());
		assertEquals(9_000L, result.elapsedMs());
		assertEquals(7, result.clicks());
		assertTrue(result.toString(), result.toString().contains("DOOR_REFUSED 3242,3412,0 -> 3241,3412,0"));
	}
}
