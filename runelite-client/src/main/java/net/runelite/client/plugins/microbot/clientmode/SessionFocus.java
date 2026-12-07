package net.runelite.client.plugins.microbot.clientmode;

import java.awt.Canvas;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.util.Arrays;
import net.runelite.api.Client;

/**
 * Keeps the game's own focus state on, whatever the window does. The game engine is itself a focus listener on its
 * canvas; here it is taken off, so a window that is hidden, covered, minimised or in the background does not reach
 * it. The keyboard listener stays on: held keys are still released. EDT only.
 */
final class SessionFocus
{
	private final Client client;

	SessionFocus(Client client)
	{
		this.client = client;
	}

	/** Repeated, because the game puts its listener back when it makes a new canvas. */
	void hold()
	{
		Canvas canvas = client.getCanvas();
		if (canvas == null || !(client instanceof FocusListener)
			|| !Arrays.asList(canvas.getFocusListeners()).contains(client))
		{
			return;
		}
		FocusListener game = (FocusListener) client;
		canvas.removeFocusListener(game);
		game.focusGained(new FocusEvent(canvas, FocusEvent.FOCUS_GAINED));
	}
}
