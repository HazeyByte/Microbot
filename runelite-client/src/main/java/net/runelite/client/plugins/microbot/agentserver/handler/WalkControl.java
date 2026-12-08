package net.runelite.client.plugins.microbot.agentserver.handler;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.alerts.ClientAlertReporter;
import net.runelite.client.plugins.microbot.clientmode.ClientModeManager;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathPlugin;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathScript;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;

/**
 * The launcher's walk control: starts and stops the same walk as the Web Walker panel, so the panel, Sessions and the
 * web page all see one walk. Presets are the bank locations plus "nearest_bank".
 */
@Slf4j
class WalkControl
{
	static final String NEAREST_BANK = "nearest_bank";
	static final int MAX_COORD = 16383;
	// the walker clears its target within a few tiles of it; this decides "arrived" vs "stopped"
	static final int ARRIVED_TILES = 5;

	private final Client client;
	Supplier<ShortestPathScript> walker = WalkControl::panelWalker;
	Supplier<PluginManager> plugins = Microbot::getPluginManager;
	Supplier<WorldPoint> playerLocation = Rs2Player::getWorldLocation;

	private volatile WorldPoint target;
	private volatile String preset;
	private volatile boolean resolving;
	private volatile String stopNote;
	private volatile String lastResult;
	private volatile String reason;
	private volatile ShortestPathScript.WalkOutcome outcomeBefore;

	WalkControl(Client client)
	{
		this.client = client;
	}

	private static ShortestPathScript panelWalker()
	{
		ShortestPathPlugin plugin = Microbot.getPlugin(ShortestPathPlugin.class);
		return plugin == null ? null : plugin.getShortestPathScript();
	}

	static List<Map<String, Object>> presets()
	{
		List<Map<String, Object>> presets = new ArrayList<>();
		presets.add(preset(NEAREST_BANK, "Nearest bank", false));
		for (BankLocation bank : BankLocation.values())
		{
			presets.add(preset(bank.name(), title(bank.name()), bank.isMembers()));
		}
		return presets;
	}

	private static Map<String, Object> preset(String id, String name, boolean members)
	{
		Map<String, Object> entry = new LinkedHashMap<>();
		entry.put("id", id);
		entry.put("name", name);
		entry.put("members", members);
		return entry;
	}

	static String title(String constant)
	{
		StringBuilder out = new StringBuilder();
		for (String word : constant.toLowerCase(Locale.ROOT).split("_"))
		{
			if (!word.isEmpty())
			{
				out.append(out.length() == 0 ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
			}
		}
		return out.toString();
	}

	/** True while a walk is set or the nearest bank is still being worked out. */
	boolean isWalking()
	{
		ShortestPathScript script = walker.get();
		return resolving || (script != null && script.getTriggerWalker() != null);
	}

	/** {"preset": id} or {"x","y","plane"}. Returns the reply with an HTTP "status" the handler takes out. */
	synchronized Map<String, Object> start(String presetId, Integer x, Integer y, Integer plane)
	{
		WorldPoint point = null;
		if (presetId != null)
		{
			if (!NEAREST_BANK.equals(presetId))
			{
				BankLocation bank = bank(presetId);
				if (bank == null)
				{
					return reply(400, false, "Unknown preset " + presetId);
				}
				point = bank.getWorldPoint();
			}
		}
		else if (x == null || y == null || plane == null)
		{
			return reply(400, false, "Send a preset, or x, y and plane");
		}
		else if (x < 0 || x > MAX_COORD || y < 0 || y > MAX_COORD || plane < 0 || plane > 3)
		{
			return reply(400, false, "x and y must be 0-" + MAX_COORD + " and plane 0-3");
		}
		else
		{
			point = new WorldPoint(x, y, plane);
		}

		ShortestPathScript script = walker.get();
		if (script == null)
		{
			return reply(409, false, "The Web Walker is not running in this client");
		}
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return reply(409, false, "Log in first");
		}
		Plugin running = runningScript();
		if (running != null)
		{
			return reply(409, false, "Stop " + ClientModeManager.displayName(running) + " first");
		}
		if (isWalking())
		{
			return reply(409, false, "Already walking: stop it first");
		}

		lastResult = null;
		reason = null;
		stopNote = null;
		preset = presetId;
		outcomeBefore = script.getLastOutcome();
		if (point != null)
		{
			target = point;
			script.setTriggerWalker(point);
			return reply(200, true, null);
		}
		// Finding the nearest bank can take seconds: not on one of the status server's two threads.
		resolving = true;
		target = null;
		long account = client.getAccountHash();
		CompletableFuture.runAsync(() ->
		{
			try
			{
				BankLocation bank = Rs2Bank.getNearestBank();
				synchronized (this)
				{
					if (!resolving)
					{
						return; // stopped while resolving
					}
					// a logout or account switch meanwhile makes the answer stale: it must not arm a walk for later
					if (client.getGameState() != GameState.LOGGED_IN || client.getAccountHash() != account)
					{
						finish("stopped", "Logged out before the nearest bank was found");
						return;
					}
					if (bank == null)
					{
						finish("unreachable", "No reachable bank found");
						return;
					}
					target = bank.getWorldPoint();
					script.setTriggerWalker(target);
				}
			}
			catch (RuntimeException e)
			{
				log.warn("Could not find the nearest bank", e);
				synchronized (this)
				{
					finish("unreachable", "Could not find the nearest bank");
				}
			}
			finally
			{
				resolving = false;
			}
		});
		return reply(202, true, null);
	}

	synchronized Map<String, Object> stop()
	{
		boolean wasWalking = isWalking();
		resolving = false;
		ShortestPathScript script = walker.get();
		if (script != null && script.getTriggerWalker() != null)
		{
			stopNote = "Stopped from the launcher";
			script.setTriggerWalker(null, "Stopped from the web dashboard");
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", true);
		result.put("wasWalking", wasWalking);
		return result;
	}

	/** The "walk" block of GET /client. */
	synchronized Map<String, Object> status()
	{
		ShortestPathScript script = walker.get();
		WorldPoint current = script == null ? null : script.getTriggerWalker();
		WorldPoint ours = target;
		if (ours != null && !ours.equals(current) && !resolving)
		{
			noteEnd(script, ours, current);
		}
		WorldPoint player = current == null ? null : playerLocation.get();

		Map<String, Object> walk = new LinkedHashMap<>();
		walk.put("walking", resolving || current != null);
		walk.put("target", current == null ? null : point(current));
		walk.put("preset", resolving || (current != null && current.equals(target)) ? preset : null);
		walk.put("distance", player == null || player.getPlane() != current.getPlane() ? null : player.distanceTo2D(current));
		walk.put("phase", resolving ? "finding_bank" : current == null ? null : script.isWalkingEnabled() ? "walking" : "paused");
		walk.put("lastResult", lastResult);
		walk.put("reason", reason);
		return walk;
	}

	/** Our walk's target is gone: say how it ended, from the walker's own record of this walk when it has one. */
	private void noteEnd(ShortestPathScript script, WorldPoint ours, WorldPoint current)
	{
		if (current != null)
		{
			finish("replaced", "Another walk was started in the client");
			return;
		}
		ShortestPathScript.WalkOutcome outcome = script == null ? null : script.getLastOutcome();
		if (outcome != null && outcome != outcomeBefore && ours.equals(outcome.target))
		{
			if (outcome.state == WalkerState.ARRIVED)
			{
				finish("arrived", null);
			}
			else
			{
				finish(outcome.state == WalkerState.UNREACHABLE ? "unreachable" : "stopped", outcome.reason);
			}
			return;
		}
		if (stopNote != null)
		{
			finish("stopped", stopNote);
			return;
		}
		// No record: cleared from the client (hotkey, menu, panel). Close enough counts as there.
		WorldPoint player = playerLocation.get();
		boolean near = player != null && player.getPlane() == ours.getPlane() && player.distanceTo2D(ours) <= ARRIVED_TILES;
		finish(near ? "arrived" : "stopped", near ? null : "Stopped in the client");
	}

	private void finish(String result, String why)
	{
		lastResult = result;
		reason = why;
		target = null;
		preset = null;
		resolving = false;
	}

	private Plugin runningScript()
	{
		PluginManager pluginManager = plugins.get();
		return pluginManager.getPlugins().stream()
			.filter(ClientAlertReporter::isScript)
			.filter(pluginManager::isPluginActive)
			.findFirst().orElse(null);
	}

	private static BankLocation bank(String id)
	{
		for (BankLocation bank : BankLocation.values())
		{
			if (bank.name().equals(id))
			{
				return bank;
			}
		}
		return null;
	}

	private static Map<String, Object> point(WorldPoint p)
	{
		Map<String, Object> point = new LinkedHashMap<>();
		point.put("x", p.getX());
		point.put("y", p.getY());
		point.put("plane", p.getPlane());
		return point;
	}

	private static Map<String, Object> reply(int status, boolean success, String error)
	{
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", success);
		if (error != null)
		{
			result.put("error", error);
		}
		result.put("status", status);
		return result;
	}
}
