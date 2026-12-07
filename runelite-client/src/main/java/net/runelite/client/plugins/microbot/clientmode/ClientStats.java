package net.runelite.client.plugins.microbot.clientmode;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.Experience;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * The numbers a client manager shows under a client's thumbnail: how long the script has run, the skills it
 * trained, and what its standard panel says. Read on request, so it costs nothing while nobody asks. Client thread only.
 */
@Slf4j
final class ClientStats
{
	private static final int CANVAS_WIDTH = 420;
	private static final int CANVAS_HEIGHT = 520;
	private static final int MAX_PANELS = 4;
	private static final int MAX_ROWS = 12;
	private static final int MAX_SKILLS = 3;

	private final Client client;
	private final OverlayManager overlayManager;
	private final PluginManager pluginManager;
	private final Map<Skill, Integer> xpAtStart = new EnumMap<>(Skill.class);
	private long startedMs;
	private boolean wasRunning;
	private long account;

	ClientStats(Client client, OverlayManager overlayManager, PluginManager pluginManager)
	{
		this.client = client;
		this.overlayManager = overlayManager;
		this.pluginManager = pluginManager;
	}

	/**
	 * What the running scripts say about themselves, one entry each: {name, rows}, each row [left, right] (right
	 * is empty for a line of one text). A script's published figures come first, see {@link #published}; for a
	 * script that publishes none, its standard overlay panel is drawn into a scratch image and its text noted.
	 */
	List<Map<String, Object>> panels()
	{
		List<Map<String, Object>> panels = new ArrayList<>();
		List<Plugin> published = new ArrayList<>();
		for (Plugin plugin : pluginManager.getPlugins())
		{
			List<String[]> rows = isUserScript(plugin) ? published(plugin) : List.of();
			if (!rows.isEmpty() && panels.size() < MAX_PANELS)
			{
				published.add(plugin);
				panels.add(panel(plugin, rows));
			}
		}
		for (Overlay overlay : new ArrayList<>(overlayManager.getOverlays()))
		{
			// only the standard panel: its lines are label and value. A panel painted by hand has no such shape to read.
			if (!(overlay instanceof OverlayPanel) || overlay.getPosition() == OverlayPosition.DYNAMIC || !isUserScript(overlay.getPlugin())
				|| published.contains(overlay.getPlugin()))
			{
				continue;
			}
			List<String[]> rows = read(overlay);
			if (!rows.isEmpty() && panels.size() < MAX_PANELS)
			{
				panels.add(panel(overlay.getPlugin(), rows));
			}
		}
		return panels;
	}

	private static Map<String, Object> panel(Plugin plugin, List<String[]> rows)
	{
		Map<String, Object> panel = new LinkedHashMap<>();
		panel.put("name", plugin.getClass().getAnnotation(PluginDescriptor.class).name());
		panel.put("rows", rows.subList(0, Math.min(rows.size(), MAX_ROWS)));
		return panel;
	}

	/**
	 * The figures a script publishes itself: a public {@code Map<String, String> scriptStats()} on its plugin
	 * class, label to value in the order to show them (an empty value makes the label a line of its own).
	 * Found by name, not through an interface, so a Hub plugin built against an older client can offer it.
	 */
	private static List<String[]> published(Plugin plugin)
	{
		List<String[]> rows = new ArrayList<>();
		try
		{
			Object stats = plugin.getClass().getMethod("scriptStats").invoke(plugin);
			if (stats instanceof Map)
			{
				((Map<?, ?>) stats).forEach((label, value) ->
					rows.add(new String[]{String.valueOf(label), value == null ? "" : String.valueOf(value)}));
			}
		}
		catch (NoSuchMethodException e)
		{
			// most scripts publish nothing
		}
		catch (ReflectiveOperationException | RuntimeException e)
		{
			log.debug("Could not read the stats {} publishes", plugin.getClass().getSimpleName(), e);
		}
		return rows;
	}

	private static List<String[]> read(Overlay overlay)
	{
		BufferedImage canvas = new BufferedImage(CANVAS_WIDTH, CANVAS_HEIGHT, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = canvas.createGraphics();
		g.setFont(FontManager.getRunescapeFont());
		List<TextRecorder.Drawn> drawn = new ArrayList<>();
		try
		{
			// the standard panel sizes itself from its previous draw (and wraps text until then), so draw once to measure
			overlay.render(g);
			overlay.render(new TextRecorder(g, drawn));
			return TextRecorder.rows(drawn);
		}
		catch (RuntimeException e)
		{
			log.debug("Could not read overlay {}", overlay.getClass().getSimpleName(), e);
			return List.of();
		}
		finally
		{
			g.dispose();
		}
	}

	// a script the user turned on: not the always-on client plumbing
	private boolean isUserScript(Plugin plugin)
	{
		if (plugin == null || !pluginManager.isActive(plugin))
		{
			return false;
		}
		PluginDescriptor descriptor = plugin.getClass().getAnnotation(PluginDescriptor.class);
		return descriptor != null && !descriptor.alwaysOn() && plugin.getClass().getPackageName().contains(".microbot");
	}


	/**
	 * Call on game ticks. Counting starts over when the account changes and when a script starts with none
	 * running before, so gains and rates are the script's own, not diluted by time spent idle beforehand.
	 */
	void track(boolean scriptRunning)
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		boolean started = scriptRunning && !wasRunning;
		wasRunning = scriptRunning;
		if (xpAtStart.isEmpty() || account != client.getAccountHash() || started)
		{
			xpAtStart.clear();
			account = client.getAccountHash();
			startedMs = System.currentTimeMillis();
			for (Skill skill : Skill.values())
			{
				xpAtStart.put(skill, client.getSkillExperience(skill));
			}
		}
	}

	/** How long the running script has been going, or -1 when none is. */
	long runtimeMs()
	{
		return wasRunning && !xpAtStart.isEmpty() ? System.currentTimeMillis() - startedMs : -1;
	}

	/**
	 * The skills trained since counting began, biggest gain first: skill, gained, perHour, level, percent of the
	 * way to the next level, and msToLevel at the current rate (-1 at the top level).
	 */
	List<Map<String, Object>> skills()
	{
		List<Map<String, Object>> skills = new ArrayList<>();
		if (xpAtStart.isEmpty() || client.getGameState() != GameState.LOGGED_IN || account != client.getAccountHash())
		{
			return skills;
		}
		double hours = Math.max(1, System.currentTimeMillis() - startedMs) / 3_600_000d;
		xpAtStart.entrySet().stream()
			.map(e -> Map.entry(e.getKey(), (long) client.getSkillExperience(e.getKey()) - e.getValue()))
			.filter(e -> e.getValue() > 0)
			.sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
			.limit(MAX_SKILLS)
			.forEach(e ->
			{
				int xp = client.getSkillExperience(e.getKey());
				int level = Math.min(Experience.getLevelForXp(xp), Experience.MAX_REAL_LEVEL);
				long perHour = Math.round(e.getValue() / hours);
				Map<String, Object> skill = new LinkedHashMap<>();
				skill.put("skill", e.getKey().getName());
				skill.put("gained", e.getValue());
				skill.put("perHour", perHour);
				skill.put("level", level);
				if (level < Experience.MAX_REAL_LEVEL)
				{
					int from = Experience.getXpForLevel(level);
					int to = Experience.getXpForLevel(level + 1);
					skill.put("percent", (xp - from) * 100 / (to - from));
					skill.put("msToLevel", perHour > 0 ? (to - xp) * 3_600_000L / perHour : -1);
				}
				else
				{
					skill.put("percent", 100);
					skill.put("msToLevel", -1);
				}
				skills.add(skill);
			});
		return skills;
	}
}
