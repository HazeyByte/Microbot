package net.runelite.client.plugins.microbot.clientmode;

import java.util.Locale;

/**
 * How much of the client is presented. Game ticks, events, plugins and scripts run the same in every mode:
 * they are driven by the engine's logic callback, not by drawing.
 */
public enum ClientMode
{
	/** Window shown, scene drawn every frame. */
	NORMAL,
	/** Window shown, scene not drawn except for low-rate preview frames. */
	MINIMISED,
	/** Window hidden, scene not drawn; a frame is produced only when something asks for one. */
	HEADLESS;

	public boolean draws()
	{
		return this == NORMAL;
	}

	public boolean windowVisible()
	{
		return this != HEADLESS;
	}

	/** Case-insensitive; accepts the "minimized" spelling. Returns null for null, blank or unknown text. */
	public static ClientMode parse(String text)
	{
		if (text == null)
		{
			return null;
		}
		String name = text.trim().toUpperCase(Locale.ROOT).replace("MINIMIZED", "MINIMISED");
		for (ClientMode mode : values())
		{
			if (mode.name().equals(name))
			{
				return mode;
			}
		}
		return null;
	}
}
