package net.runelite.client.plugins.microbot.util.walker.geometry;

import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import org.junit.Test;

import static net.runelite.client.plugins.microbot.util.walker.geometry.SceneClickPolicy.Outcome.CONFIRMED;
import static net.runelite.client.plugins.microbot.util.walker.geometry.SceneClickPolicy.Outcome.DIVERTED;
import static net.runelite.client.plugins.microbot.util.walker.geometry.SceneClickPolicy.Outcome.MISSED;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SceneClickPolicyTest {
    private static LocalPoint tile(int x, int y) {
        return new LocalPoint(x * 128 + 64, y * 128 + 64, WorldView.TOPLEVEL);
    }

    @Test
    public void softwareRenderingUsesFixedDistanceEvenWhenGpuValueRemains() {
        assertEquals(25, SceneClickPolicy.renderedDrawDistance(false, 50));
        assertEquals(25, SceneClickPolicy.renderedDrawDistance(false, 90));
        assertEquals(25, SceneClickPolicy.renderedDrawDistance(true, 0));
        assertEquals(50, SceneClickPolicy.renderedDrawDistance(true, 50));
        assertEquals(12, SceneClickPolicy.renderedDrawDistance(true, 12));
    }

    @Test
    public void renderedAreaIsChebyshevFromCameraWithMargin() {
        LocalPoint camera = tile(50, 40);
        assertTrue(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(50, 63), 25));
        assertTrue(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(27, 17), 25));
        assertFalse(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(50, 64), 25));
        assertFalse(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(74, 40), 25));
        assertTrue(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(50, 88), 50));
        assertFalse(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(50, 89), 50));
        assertFalse(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), null, 50));
    }

    @Test
    public void cameraOffsetFromPlayerIsRespected() {
        LocalPoint camera = tile(50, 33);
        assertFalse(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(50, 57), 25));
        assertTrue(SceneClickPolicy.isWithinRenderedArea(camera.getX(), camera.getY(), tile(50, 20), 25));
    }

    @Test
    public void classifiesDestinationOutcomes() {
        LocalPoint target = tile(10, 10);
        assertEquals(CONFIRMED, SceneClickPolicy.classify(null, target, target));
        assertEquals(CONFIRMED, SceneClickPolicy.classify(null, tile(12, 8), target));
        assertEquals(DIVERTED, SceneClickPolicy.classify(null, tile(13, 10), target));
        assertEquals(DIVERTED, SceneClickPolicy.classify(tile(3, 3), tile(10, 25), target));
        assertEquals(MISSED, SceneClickPolicy.classify(null, null, target));
        assertEquals(MISSED, SceneClickPolicy.classify(tile(3, 3), tile(3, 3), target));
        assertEquals(CONFIRMED, SceneClickPolicy.classify(tile(10, 11), tile(10, 11), target));
        assertEquals(MISSED, SceneClickPolicy.classify(null, target, null));
    }

    @Test
    public void reportsDestinationErrorInTiles() {
        assertEquals(0, SceneClickPolicy.destinationErrorTiles(tile(4, 4), tile(4, 4)));
        assertEquals(7, SceneClickPolicy.destinationErrorTiles(tile(4, 11), tile(4, 4)));
        assertEquals(-1, SceneClickPolicy.destinationErrorTiles(null, tile(4, 4)));
        assertEquals(-1, SceneClickPolicy.destinationErrorTiles(tile(4, 4), null));
    }

    @Test
    public void settlesOnlyWhenDestinationChangesOrAlreadyMatches() {
        LocalPoint target = tile(10, 10);
        assertFalse(SceneClickPolicy.isSettled(null, null, target));
        assertFalse(SceneClickPolicy.isSettled(tile(3, 3), tile(3, 3), target));
        assertTrue(SceneClickPolicy.isSettled(tile(3, 3), tile(10, 10), target));
        assertTrue(SceneClickPolicy.isSettled(null, tile(20, 20), target));
        assertTrue(SceneClickPolicy.isSettled(tile(10, 9), tile(10, 9), target));
    }

    // A click that finished before it was read used to wait the whole 600ms for a destination.
    @Test
    public void playerAlreadyOnTheTileIsSettled() {
        LocalPoint target = tile(10, 10);
        assertTrue(SceneClickPolicy.isSettled(null, null, target, tile(10, 10)));
        assertFalse(SceneClickPolicy.isSettled(null, null, target, tile(3, 3)));
        assertFalse(SceneClickPolicy.isSettled(null, null, target, null));
        assertTrue(SceneClickPolicy.isSettled(tile(3, 3), tile(10, 10), target, tile(3, 3)));
    }

    // CodeRabbit 2026-11-11: 65 local units apart is under one tile, but these are different tiles.
    @Test
    public void onTheTileMeansTheSameTileNotWithinOne() {
        LocalPoint intended = new LocalPoint(1344, 1344, WorldView.TOPLEVEL);
        LocalPoint besideIt = new LocalPoint(1279, 1344, WorldView.TOPLEVEL);
        assertFalse(SceneClickPolicy.isSettled(null, null, intended, besideIt));
        assertTrue(SceneClickPolicy.isSettled(null, null, intended, new LocalPoint(1300, 1290, WorldView.TOPLEVEL)));
    }

    @Test
    public void suppressesAfterConsecutiveFailuresForBoundedWindow() {
        SceneClickPolicy policy = SceneClickPolicy.create();
        assertFalse(policy.record(MISSED, 1_000));
        assertFalse(policy.isSuppressed(1_000));
        assertTrue(policy.record(DIVERTED, 1_100));
        assertTrue(policy.isSuppressed(1_100));
        assertTrue(policy.isSuppressed(1_100 + SceneClickPolicy.SUPPRESSION_MS - 1));
        assertFalse(policy.isSuppressed(1_100 + SceneClickPolicy.SUPPRESSION_MS));
        assertFalse(policy.record(MISSED, 5_000));
        assertFalse(policy.isSuppressed(5_000));
    }

    @Test
    public void confirmationResetsFailureStreak() {
        SceneClickPolicy policy = SceneClickPolicy.create();
        assertFalse(policy.record(MISSED, 0));
        assertFalse(policy.record(CONFIRMED, 10));
        assertFalse(policy.record(MISSED, 20));
        assertFalse(policy.isSuppressed(20));
        policy.record(MISSED, 30);
        assertTrue(policy.isSuppressed(30));
        policy.reset();
        assertFalse(policy.isSuppressed(30));
    }

	// Lumbridge swamp, 2026-11-07, live: a click on a tile the player had already reached scored MISSED,
	// and two of those switched canvas clicks off for 3 seconds at the finish.
	@org.junit.Test
	public void noDestinationWithThePlayerOnTheTileIsConfirmed()
	{
		net.runelite.api.coords.LocalPoint tile = new net.runelite.api.coords.LocalPoint(1280, 1280);
		org.junit.Assert.assertEquals(SceneClickPolicy.Outcome.CONFIRMED,
				SceneClickPolicy.classify(null, null, tile, tile));
	}

	@org.junit.Test
	public void noDestinationWithThePlayerElsewhereIsStillMissed()
	{
		net.runelite.api.coords.LocalPoint tile = new net.runelite.api.coords.LocalPoint(1280, 1280);
		net.runelite.api.coords.LocalPoint away = new net.runelite.api.coords.LocalPoint(2560, 1280);
		org.junit.Assert.assertEquals(SceneClickPolicy.Outcome.MISSED,
				SceneClickPolicy.classify(null, null, tile, away));
	}
}
