package net.runelite.client.plugins.microbot.clientmode;

import java.awt.Canvas;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import net.runelite.api.Client;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class SessionFocusTest
{
	private final Client client = mock(Client.class, withSettings().extraInterfaces(FocusListener.class));
	private final FocusListener game = (FocusListener) client;
	private final FocusListener keyboard = mock(FocusListener.class);
	private final Canvas canvas = new Canvas();
	private final SessionFocus focus = new SessionFocus(client);

	@Before
	public void gameOnItsCanvas()
	{
		canvas.addFocusListener(game);
		canvas.addFocusListener(keyboard);
		when(client.getCanvas()).thenReturn(canvas);
	}

	@Test
	public void theGameStaysFocusedAndTheKeyboardStillHearsTheLoss()
	{
		focus.hold();
		focus.hold();
		for (FocusListener listener : canvas.getFocusListeners())
		{
			listener.focusLost(new FocusEvent(canvas, FocusEvent.FOCUS_LOST));
		}
		verify(game, times(1)).focusGained(any());
		verify(game, never()).focusLost(any());
		verify(keyboard).focusLost(any());
	}

	@Test
	public void aListenerPutBackOrANewCanvasIsFocusedAgain()
	{
		focus.hold();
		canvas.addFocusListener(game);
		focus.hold();
		verify(game, times(2)).focusGained(any());

		Canvas next = new Canvas();
		next.addFocusListener(game);
		when(client.getCanvas()).thenReturn(next);
		focus.hold();
		assertEquals(0, next.getFocusListeners().length);
		verify(game, times(3)).focusGained(any());
	}

	@Test
	public void nothingToHoldWithoutACanvas()
	{
		when(client.getCanvas()).thenReturn(null);
		focus.hold();
		verify(game, never()).focusGained(any());
	}
}
