package net.runelite.client.plugins.microbot.clientmode;

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.client.ui.DrawManager;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class NoDrawCallbacksTest
{
	private final Client client = mock(Client.class);
	private final DrawManager drawManager = new DrawManager();
	private final BufferedImage real = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
	private long nowNanos = 1_000_000_000L;
	private int intervalMs = 1000;
	private NoDrawCallbacks callbacks;

	@Before
	public void install()
	{
		callbacks = new NoDrawCallbacks(client, drawManager, () -> intervalMs, () -> nowNanos);
		callbacks.install();
		clearInvocations(client);
	}

	/** What the client does on the frame after drawing was handed back: Hooks.draw completes it with a real image. */
	private void clientDrawsRealFrame()
	{
		drawManager.processDrawComplete(() -> real);
	}

	@Test
	public void idleFrameKeepsDrawingOffAndStillRunsEveryFrameListeners()
	{
		int[] ran = {0};
		drawManager.registerEveryFrameListener(() -> ran[0]++);

		callbacks.draw(0);

		assertEquals(1, ran[0]);
		verify(client, never()).setDrawCallbacks(isNull());
		assertEquals(0, callbacks.frames());
	}

	@Test
	public void frameRequestGetsARealFrameThenDrawingIsTakenBack()
	{
		List<Image> got = new ArrayList<>();
		drawManager.requestNextFrameListener(got::add);

		callbacks.draw(0);
		verify(client).setDrawCallbacks(isNull());
		verify(client).setGpuFlags(0);
		assertTrue("the request must wait for the real frame", got.isEmpty());

		clientDrawsRealFrame();
		assertSame(real, got.get(0));
		verify(client).setDrawCallbacks(callbacks);
		assertEquals(1, callbacks.frames());
	}

	@Test
	public void requestInsideTheIntervalIsServedTheLastFrameWithoutDrawing()
	{
		drawManager.requestNextFrameListener(image -> { });
		callbacks.draw(0);
		clientDrawsRealFrame();
		clearInvocations(client);

		nowNanos += 400_000_000L; // 400 ms later, interval is 1000 ms
		List<Image> got = new ArrayList<>();
		drawManager.requestNextFrameListener(got::add);
		callbacks.draw(0);

		assertSame(real, got.get(0));
		verify(client, never()).setDrawCallbacks(isNull());
		assertEquals(1, callbacks.frames());
	}

	@Test
	public void zeroIntervalGivesEveryRequestAFreshFrame()
	{
		intervalMs = 0;

		for (int i = 1; i <= 2; i++)
		{
			drawManager.requestNextFrameListener(image -> { });
			callbacks.draw(0);
			clientDrawsRealFrame();
			assertEquals(i, callbacks.frames());
		}
	}

	@Test
	public void uninstallDuringARealFrameDoesNotTakeDrawingBack()
	{
		drawManager.requestNextFrameListener(image -> { });
		callbacks.draw(0);
		callbacks.uninstall(); // mode went back to NORMAL before the frame arrived
		clearInvocations(client);

		clientDrawsRealFrame();

		verify(client, never()).setDrawCallbacks(callbacks);
		verify(client, never()).setGpuFlags(anyInt());
	}

	@Test
	public void parseAcceptsEitherSpellingAndRejectsUnknownText()
	{
		assertEquals(ClientMode.MINIMISED, ClientMode.parse("minimized"));
		assertEquals(ClientMode.MINIMISED, ClientMode.parse(" Minimised "));
		assertEquals(ClientMode.HEADLESS, ClientMode.parse("HEADLESS"));
		assertNull(ClientMode.parse("hidden"));
		assertNull(ClientMode.parse(null));
	}
}
