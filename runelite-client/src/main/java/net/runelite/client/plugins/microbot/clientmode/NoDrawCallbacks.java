package net.runelite.client.plugins.microbot.clientmode;

import java.awt.Image;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import net.runelite.api.Client;
import net.runelite.api.Scene;
import net.runelite.api.hooks.DrawCallbacks;
import net.runelite.client.ui.DrawManager;

/**
 * Takes scene drawing from the client and draws nothing, the same way the GPU plugin takes it to draw on the GPU.
 * A real frame is still produced when something asks for one: this hands drawing back for that one frame, so the client's
 * own software renderer draws it, {@code Hooks.draw} puts it on the canvas and serves every pending frame request,
 * and then this takes drawing back. All methods run on the client thread.
 */
final class NoDrawCallbacks implements DrawCallbacks
{
	private static final int FLAGS = DrawCallbacks.GPU | DrawCallbacks.ZBUF;

	private final Client client;
	private final DrawManager drawManager;
	private final IntSupplier previewIntervalMs;
	private final LongSupplier nanoTime;

	private boolean installed;
	private Image lastFrame;
	private long lastFrameNanos;
	private volatile long frames;

	NoDrawCallbacks(Client client, DrawManager drawManager, IntSupplier previewIntervalMs, LongSupplier nanoTime)
	{
		this.client = client;
		this.drawManager = drawManager;
		this.previewIntervalMs = previewIntervalMs;
		this.nanoTime = nanoTime;
	}

	void install()
	{
		installed = true;
		takeDrawing();
	}

	void uninstall()
	{
		installed = false;
		if (client.getDrawCallbacks() == this)
		{
			client.setDrawCallbacks(null);
			client.setGpuFlags(0);
		}
	}

	/** Real frames produced since install. */
	long frames()
	{
		return frames;
	}

	@Override
	public void draw(int overlayColor)
	{
		boolean fresh = lastFrame != null
			&& nanoTime.getAsLong() - lastFrameNanos < previewIntervalMs.getAsInt() * 1_000_000L;
		if (drawManager.hasPendingFrameRequest() && !fresh)
		{
			// hand the next frame to the client's own renderer, then take drawing back
			client.setDrawCallbacks(null);
			client.setGpuFlags(0);
			drawManager.requestNextFrameListener(this::onRealFrame);
			return;
		}
		// every-frame listeners (the FPS limiter) keep running; a request inside the interval gets the last frame
		drawManager.processDrawComplete(() -> lastFrame);
	}

	private void onRealFrame(Image frame)
	{
		lastFrame = frame;
		lastFrameNanos = nanoTime.getAsLong();
		frames++;
		if (installed)
		{
			takeDrawing();
		}
	}

	private void takeDrawing()
	{
		client.setDrawCallbacks(this);
		client.setGpuFlags(FLAGS);
	}

	@Override
	public void swapScene(Scene scene)
	{
	}
}
