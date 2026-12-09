package net.runelite.client.plugins.microbot.agentserver.handler;

import net.runelite.client.plugins.microbot.agentserver.ClientLogTail;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import com.google.gson.JsonParseException;
import net.runelite.client.plugins.microbot.util.security.LoginStatus;
import net.runelite.client.plugins.microbot.util.security.LoginManager;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.queue.Step;
import net.runelite.client.plugins.microbot.queue.Recipe;
import net.runelite.client.plugins.microbot.queue.QueueService;
import net.runelite.client.plugins.microbot.queue.QueueRunner;
import net.runelite.client.plugins.microbot.queue.QueueRoutes;
import com.google.gson.reflect.TypeToken;
import java.time.Duration;
import com.google.gson.Gson;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.client.config.ConfigDescriptor;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginInstantiationException;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.alerts.ClientAlertReporter;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.ConfigProfile;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.MicrobotConfig;
import net.runelite.client.plugins.microbot.accountselector.AutoLoginSuppressionRequest;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.clientmode.ClientMode;
import net.runelite.client.plugins.microbot.clientmode.ClientModeManager;

/**
 * One call that tells a client manager what this client is doing, whether or not it is drawing:
 * {@code GET /client} for status, {@code POST /client/mode} to switch between Normal, Minimised and Headless,
 * {@code POST /client/pause} and {@code POST /client/stop} for the running plugins.
 */
@Slf4j
public class ClientHandler extends AgentHandler
{
	// a logged-in client ticks every 600 ms; several missed ticks mean the game loop is stuck or disconnected
	static final long STALE_TICK_MS = 5_000;

	private final Client client;
	private final ConfigManager configManager;
	private final MicrobotConfig config;
	private final ClientModeManager clientModeManager;

	public ClientHandler(Gson gson, Client client, ConfigManager configManager, ClientModeManager clientModeManager)
	{
		super(gson);
		this.client = client;
		this.configManager = configManager;
		this.config = configManager.getConfig(MicrobotConfig.class);
		this.clientModeManager = clientModeManager;
		this.walk = new WalkControl(client);
	}

	private boolean reportsManager;
	private Supplier<List<Map<String, Object>>> alerts;
	/** Replaced in tests: a static mock does not reach the Swing thread the start runs on. */
	Consumer<Plugin> starter = this::startOnly;
	Supplier<PluginManager> plugins = Microbot::getPluginManager;
	final WalkControl walk;

	/** For the launcher's status server: every request counts as the launcher still watching this client. */
	public ClientHandler seenByManager()
	{
		reportsManager = true;
		return this;
	}

	/** Adds the latest alerts (died, banned, script errors and stops, logouts) to {@code GET /client}. */
	public ClientHandler withAlerts(Supplier<List<Map<String, Object>>> alerts)
	{
		this.alerts = alerts;
		return this;
	}

	@Override
	public String getPath()
	{
		return "/client";
	}

	@Override
	protected void handleRequest(HttpExchange exchange) throws IOException
	{
		if (reportsManager)
		{
			clientModeManager.managerSeen();
		}
		String subPath = getSubPath(exchange, getPath());
		String method = exchange.getRequestMethod().toUpperCase();
		if ("GET".equals(method) && (subPath.isEmpty() || "/".equals(subPath)))
		{
			Map<String, Object> status = status();
			// ?stats=1: the launcher's "show stats under thumbnails" is on
			if ("1".equals(parseQuery(exchange.getRequestURI()).get("stats")))
			{
				status.put("stats", clientModeManager.stats());
			}
			sendJson(exchange, 200, status);
		}
		else if ("POST".equals(method) && "/mode".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			ClientMode mode = ClientMode.parse(body == null ? null : getStringField(body, "mode"));
			if (mode == null)
			{
				sendJson(exchange, 400, errorResponse("mode must be one of NORMAL, MINIMISED, HEADLESS"));
				return;
			}
			if (mode == ClientMode.HEADLESS && !clientModeManager.canGoHeadless())
			{
				// the client would refuse it anyway (nothing could bring it back); say so instead of reporting success
				clientModeManager.requestMode(ClientMode.MINIMISED);
				Map<String, Object> refused = new LinkedHashMap<>();
				refused.put("success", false);
				refused.put("mode", ClientMode.MINIMISED.name());
				refused.put("error", "Headless needs a system tray icon to bring this client back, and this desktop has no system tray; showing the account overview instead");
				sendJson(exchange, 409, refused);
				return;
			}
			clientModeManager.requestMode(mode);
			if (Boolean.TRUE.equals(getBooleanField(body, "focus")))
			{
				clientModeManager.focusWindow();
			}
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("success", true);
			result.put("mode", mode.name());
			sendJson(exchange, 200, result);
		}
		else if ("POST".equals(method) && "/pause".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			Boolean paused = body == null ? null : getBooleanField(body, "paused");
			if (paused == null)
			{
				sendJson(exchange, 400, errorResponse("paused must be true or false"));
				return;
			}
			Microbot.pauseAllScripts.set(paused);
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("success", true);
			result.put("scriptsPaused", paused);
			sendJson(exchange, 200, result);
		}
		else if ("POST".equals(method) && "/stop".equals(subPath))
		{
			sendJson(exchange, 200, stopRunningPlugins());
		}
		else if ("POST".equals(method) && "/logout".equals(subPath))
		{
			sendJson(exchange, 200, stopAndLogout());
		}
		else if ("GET".equals(method) && "/walk/presets".equals(subPath))
		{
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("presets", WalkControl.presets());
			sendJson(exchange, 200, result);
		}
		else if ("POST".equals(method) && "/walk".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			if (body == null)
			{
				sendJson(exchange, 400, errorResponse("Send a preset, or x, y and plane"));
				return;
			}
			Map<String, Object> result = walk.start(getStringField(body, "preset"), getIntField(body, "x"), getIntField(body, "y"), getIntField(body, "plane"));
			sendJson(exchange, (int) result.remove("status"), result);
		}
		else if ("POST".equals(method) && "/walk/stop".equals(subPath))
		{
			sendJson(exchange, 200, walk.stop());
		}
		else if ("GET".equals(method) && "/scripts".equals(subPath))
		{
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("scripts", installedScripts());
			sendJson(exchange, 200, result);
		}
		else if ("POST".equals(method) && "/scripts/start".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			String id = body == null ? null : getStringField(body, "id");
			Map<String, Object> result = startScript(id, body == null ? null : configField(body));
			sendJson(exchange, Boolean.TRUE.equals(result.get("success")) ? 200 : (int) result.remove("status"), result);
		}
		else if ("GET".equals(method) && "/scripts/config".equals(subPath))
		{
			Map<String, Object> result = scriptConfig(parseQuery(exchange.getRequestURI()).get("id"));
			sendJson(exchange, (int) result.remove("status"), result);
		}
		else if ("POST".equals(method) && "/scripts/config".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			Map<String, Object> result = applyConfig(body == null ? null : getStringField(body, "id"), body == null ? null : configField(body));
			sendJson(exchange, (int) result.remove("status"), result);
		}
		else if (subPath.startsWith("/queue"))
		{
			handleQueue(exchange, method, subPath);
		}
		else if ("POST".equals(method) && "/login".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			Integer world = body == null ? null : getIntField(body, "world");
			Integer timeout = body == null ? null : getIntField(body, "timeout");
			int seconds = timeout == null || timeout <= 0 ? 90 : Math.min(timeout, 180);
			LoginStatus result = LoginManager.loginUntilReady(world == null ? -1 : world, Duration.ofSeconds(seconds));
			new LoginHandler(gson, client).sendStatus(exchange, result); // the same typed reply as POST /login
		}
		else if ("POST".equals(method) && "/scripts/stop".equals(subPath))
		{
			if (InputArbiter.isHuman())
			{
				sendJson(exchange, 409, errorResponse("You're playing - stop it yourself or try again"));
				return;
			}
			Map<String, Object> body = readJsonBody(exchange);
			Map<String, Object> result = stopScript(body == null ? null : getStringField(body, "id"));
			Object status = result.remove("status");
			sendJson(exchange, status instanceof Integer ? (Integer) status : 200, result);
		}
		else if ("GET".equals(method) && "/log".equals(subPath))
		{
			ClientLogTail tail = ClientLogTail.get();
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("lines", tail == null ? List.of() : tail.lines(ClientLogTail.clampLines(parseQuery(exchange.getRequestURI()).get("lines"))));
			sendJson(exchange, 200, result);
		}
		else if ("POST".equals(method) && "/quit".equals(subPath))
		{
			QueueRoutes.Result result = QueueRoutes.quit(InputArbiter.isHuman(), ScriptPauseController.isPaused(), Microbot.isLoggedIn(), ClientHandler::logOutAndExit);
			sendJson(exchange, result.status, result.body);
		}
		else
		{
			sendJson(exchange, 405, errorResponse("Use GET /client, /client/scripts, /client/queue or /client/walk/presets, or POST /client/mode, /client/pause, /client/stop, /client/logout, /client/login, /client/quit, /client/scripts/start, /client/scripts/stop, /client/queue, /client/queue/control, /client/walk or /client/walk/stop, or PUT /client/queue/steps"));
		}
	}

	private void handleQueue(HttpExchange exchange, String method, String subPath) throws IOException
	{
		QueueService service = QueueService.get();
		if (service == null)
		{
			sendJson(exchange, 503, errorResponse("The queue is not available in this client"));
			return;
		}
		QueueRunner runner = service.runner();
		if (!"GET".equals(method) && !service.ready())
		{
			sendJson(exchange, 503, errorResponse("The queue is still starting up - try again in a few seconds"));
			return;
		}
		QueueRoutes.Result result;
		try
		{
			result = queueRoute(exchange, method, subPath, runner);
		}
		catch (JsonParseException | IllegalStateException | NumberFormatException | ClassCastException e)
		{
			sendJson(exchange, 400, errorResponse("That queue could not be read: " + e.getMessage()));
			return;
		}
		if (result == null)
		{
			sendJson(exchange, 405, errorResponse("Use GET or POST /client/queue, POST /client/queue/control or PUT /client/queue/steps"));
			return;
		}
		sendJson(exchange, result.status, result.body);
	}

	private QueueRoutes.Result queueRoute(HttpExchange exchange, String method, String subPath, QueueRunner runner) throws IOException
	{
		QueueRoutes.Result result;
		if ("GET".equals(method) && "/queue".equals(subPath))
		{
			result = QueueRoutes.status(runner);
		}
		else if ("POST".equals(method) && "/queue".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			Recipe recipe = body == null || body.get("recipe") == null ? null : gson.fromJson(gson.toJsonTree(body.get("recipe")), Recipe.class);
			result = QueueRoutes.start(runner, recipe, QueueService.installedPlugins());
		}
		else if ("POST".equals(method) && "/queue/control".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			result = QueueRoutes.control(runner, body == null ? null : getStringField(body, "action"), body == null ? null : getIntField(body, "minutes"));
		}
		else if ("PUT".equals(method) && "/queue/steps".equals(subPath))
		{
			Map<String, Object> body = readJsonBody(exchange);
			List<Step> steps = body == null || body.get("steps") == null ? null
				: gson.fromJson(gson.toJsonTree(body.get("steps")), new TypeToken<List<Step>>() { }.getType());
			result = QueueRoutes.replaceSteps(runner, body == null ? null : getIntField(body, "fromIndex"), steps, QueueService.installedPlugins());
		}
		else
		{
			result = null;
		}
		return result;
	}

	/** Stops one plugin, on the Swing thread like every plugin stop. */
	private Map<String, Object> stopScript(String id)
	{
		PluginManager pluginManager = plugins.get();
		Plugin script = id == null ? null : Microbot.getPlugin(id);
		if (script == null || !pluginManager.isPluginActive(script))
		{
			return refused(404, "That script is not running");
		}
		try
		{
			SwingUtilities.invokeAndWait(() -> Microbot.stopPlugin(script));
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
		catch (InvocationTargetException e)
		{
			log.warn("Could not stop {}", id, e.getCause());
		}
		Map<String, Object> result = new LinkedHashMap<>();
		boolean stopped = !pluginManager.isPluginActive(script);
		result.put("success", stopped);
		result.put("stopped", stopped ? ClientModeManager.displayName(script) : null);
		return result;
	}

	/** Close client: log out (after combat, max 20 s), then exit normally so the launcher doesn't relaunch. */
	static void logOutAndExit()
	{
		// the queue must not log back in or start anything while the client closes
		QueueService.stop();
		Thread quit = new Thread(() ->
		{
			try
			{
				if (Microbot.isLoggedIn())
				{
					long until = System.currentTimeMillis() + 20_000;
					while (Rs2Player.isInCombat() && System.currentTimeMillis() < until)
					{
						Thread.sleep(500);
					}
					if (InputArbiter.isHuman() || ScriptPauseController.isPaused())
					{
						log.info("Not closing: the user took over or paused");
						return;
					}
					Rs2Player.logout();
					long loggedOutBy = System.currentTimeMillis() + 10_000;
					while (Microbot.isLoggedIn() && System.currentTimeMillis() < loggedOutBy)
					{
						Thread.sleep(500);
					}
				}
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
			}
			catch (RuntimeException e)
			{
				log.warn("Logout before closing failed; closing anyway", e);
			}
			// still logged in means the user took over mid-close; logged out, closing clicks nothing
			if (Microbot.isLoggedIn() && (InputArbiter.isHuman() || ScriptPauseController.isPaused()))
			{
				log.info("Not closing: the user took over or paused");
				return;
			}
			log.info("Closing the client (asked by the launcher)");
			System.exit(0);
		}, "Microbot-Quit");
		quit.start();
	}

	Map<String, Object> status()
	{
		Map<String, Object> status = new LinkedHashMap<>();
		QueueService queue = QueueService.get();
		if (queue != null)
		{
			status.put("queue", QueueRoutes.summary(queue.runner().status()));
		}
		status.put("mode", clientModeManager.getMode().name());
		status.put("previewIntervalMs", config.previewIntervalMs());
		status.put("previewFrames", clientModeManager.previewFrames());
		// set when the user picks "Open the Clients view" in this client; the launcher acts on a new value
		status.put("managerRequest", clientModeManager.managerRequestedMs());
		ConfigProfile profile = configManager.getProfile();
		status.put("profile", profile == null ? null : profile.getName());
		// loggedIn, gameState, player, scriptsPaused, manuallyPaused, instance
		status.putAll(StateHandler.snapshot(client));
		status.put("world", client.getWorld());
		status.put("status", Microbot.status);
		status.put("plugins", runningPlugins());
		status.put("scripts", ScriptHeartbeatRegistry.getAllHealth());

		long tickAgeMs = clientModeManager.lastGameTickAgeMs();
		boolean loggedIn = Boolean.TRUE.equals(status.get("loggedIn"));
		Map<String, Object> health = new LinkedHashMap<>();
		health.put("lastGameTickAgeMs", tickAgeMs);
		health.put("healthy", !loggedIn || (tickAgeMs >= 0 && tickAgeMs < STALE_TICK_MS));
		status.put("health", health);
		if (alerts != null)
		{
			status.put("alerts", alerts.get());
		}
		status.put("walk", walk.status());
		return status;
	}

	/** The @PluginDescriptor version, or null when it has none; at most 32 characters. */
	static String version(Plugin plugin)
	{
		PluginDescriptor descriptor = plugin.getClass().getAnnotation(PluginDescriptor.class);
		String version = descriptor == null ? "" : descriptor.version().trim();
		return version.isEmpty() ? null : version.substring(0, Math.min(32, version.length()));
	}

	private static Plugin installedScript(PluginManager pluginManager, String id)
	{
		return id == null ? null : pluginManager.getPlugins().stream()
			.filter(ClientAlertReporter::isScript)
			.filter(p -> p.getClass().getName().equals(id))
			.findFirst().orElse(null);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> configField(Map<String, Object> body)
	{
		Object config = body.get("config");
		if (config == null || config instanceof Map)
		{
			return (Map<String, Object>) config;
		}
		throw new BadRequestException("Field 'config' must be an object");
	}

	/** GET /client/scripts/config?id=: the script's settings, the way the Microbot settings panel shows them. */
	Map<String, Object> scriptConfig(String id)
	{
		PluginManager pluginManager = plugins.get();
		Plugin script = installedScript(pluginManager, id);
		if (script == null)
		{
			return refused(id == null ? 400 : 404, id == null ? "id must be an installed script's class name" : "No installed script has that id");
		}
		ConfigDescriptor descriptor = ScriptConfig.descriptor(pluginManager, configManager, script);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", id);
		result.put("name", ClientModeManager.displayName(script));
		if (descriptor == null)
		{
			result.put("sections", List.of());
			result.put("items", List.of());
		}
		else
		{
			result.putAll(ScriptConfig.describe(configManager, descriptor));
		}
		result.put("status", 200);
		return result;
	}

	/** POST /client/scripts/config: checks every value, then saves them (e.g. "Apply now" on a running script). */
	Map<String, Object> applyConfig(String id, Map<String, Object> config)
	{
		PluginManager pluginManager = plugins.get();
		Plugin script = installedScript(pluginManager, id);
		if (script == null)
		{
			return refused(id == null ? 400 : 404, id == null ? "id must be an installed script's class name" : "No installed script has that id");
		}
		ConfigDescriptor descriptor = ScriptConfig.descriptor(pluginManager, configManager, script);
		if (descriptor == null || config == null)
		{
			return refused(400, descriptor == null ? "This script has no settings" : "config must be an object of setting values");
		}
		Map<String, String> values;
		try
		{
			values = ScriptConfig.validate(descriptor, config);
		}
		catch (IllegalArgumentException e)
		{
			return refused(400, e.getMessage());
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", true);
		result.put("applied", ScriptConfig.apply(configManager, descriptor, values).size());
		result.put("status", 200);
		return result;
	}

	/** Installed Microbot scripts (the ones the cloud dashboard lists), with whether each is running. */
	private List<Map<String, Object>> installedScripts()
	{
		PluginManager pluginManager = plugins.get();
		List<Map<String, Object>> scripts = new ArrayList<>();
		for (Plugin plugin : pluginManager.getPlugins())
		{
			if (!ClientAlertReporter.isScript(plugin))
			{
				continue;
			}
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("id", plugin.getClass().getName());
			entry.put("name", ClientModeManager.displayName(plugin));
			entry.put("version", version(plugin));
			entry.put("running", pluginManager.isPluginActive(plugin));
			scripts.add(entry);
		}
		return scripts;
	}

	/**
	 * Starts one installed script, like switching it on in the plugin list (so it is saved as enabled and starts
	 * again at the next launch). Refused while another script or a walk runs: they would fight over input. Allowed at the
	 * login screen.
	 */
	Map<String, Object> startScript(String id)
	{
		return startScript(id, null);
	}

	/** With {@code config}: every value is checked first; they are saved only once the start checks pass, just before it starts. */
	public Map<String, Object> startScript(String id, Map<String, Object> config)
	{
		PluginManager pluginManager = plugins.get();
		Supplier<Runnable> applyConfig = () -> () -> {};
		if (config != null && !config.isEmpty())
		{
			Plugin script = installedScript(pluginManager, id);
			ConfigDescriptor descriptor = script == null ? null : ScriptConfig.descriptor(pluginManager, configManager, script);
			if (descriptor == null)
			{
				return refused(script == null ? (id == null ? 400 : 404) : 400, script == null ? "No installed script has that id" : "This script has no settings");
			}
			Map<String, String> values;
			try
			{
				values = ScriptConfig.validate(descriptor, config);
			}
			catch (IllegalArgumentException e)
			{
				return refused(400, e.getMessage());
			}
			applyConfig = () ->
			{
				Map<String, String> previous = ScriptConfig.apply(configManager, descriptor, values);
				return () -> ScriptConfig.restore(configManager, descriptor, previous);
			};
		}
		Supplier<Runnable> beforeStart = applyConfig;
		AtomicReference<Map<String, Object>> outcome = new AtomicReference<>();
		try
		{
			// Checks and start in one step on the Swing thread, where plugins start: two requests cannot both pass the checks.
			// holding the walk lock too: a walk start (POST /client/walk) and a script start cannot both get through
			SwingUtilities.invokeAndWait(() ->
			{
				synchronized (walk)
				{
					outcome.set(checkAndStart(pluginManager, id, beforeStart));
				}
			});
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			return refused(503, "Interrupted before the start finished; check the client");
		}
		catch (InvocationTargetException e)
		{
			log.warn("Could not start a script from the launcher", e.getCause());
			return refused(500, "The script did not start; check the client log");
		}
		return outcome.get();
	}

	/** {@code beforeStart} saves any requested settings and returns how to undo them if the start fails. */
	private Map<String, Object> checkAndStart(PluginManager pluginManager, String id, Supplier<Runnable> beforeStart)
	{
		List<Plugin> scripts = pluginManager.getPlugins().stream().filter(ClientAlertReporter::isScript).collect(Collectors.toList());
		Plugin script = id == null ? null : scripts.stream().filter(p -> p.getClass().getName().equals(id)).findFirst().orElse(null);
		if (script == null)
		{
			return refused(id == null ? 400 : 404, id == null ? "id must be an installed script's class name" : "No installed script has that id");
		}
		if (pluginManager.isPluginActive(script))
		{
			return refused(409, ClientModeManager.displayName(script) + " is already running");
		}
		Plugin running = scripts.stream().filter(pluginManager::isPluginActive).findFirst().orElse(null);
		if (running != null)
		{
			return refused(409, "Stop " + ClientModeManager.displayName(running) + " first");
		}
		if (walk.isWalking())
		{
			return refused(409, "Stop walking first"); // a script and a walk would both drive the walker
		}
		// No login check: scripts may start at the login screen. Script.run() holds a script's loop until it is logged in,
		// unless the script logs in itself (runsWhileLoggedOut).
		Runnable undoConfig = () -> {};
		try
		{
			undoConfig = beforeStart.get();
			starter.accept(script);
		}
		catch (RuntimeException e)
		{
			log.warn("Could not start {}", script.getClass().getSimpleName(), e);
		}
		boolean started = pluginManager.isPluginActive(script);
		if (!started)
		{
			undoConfig.run(); // a start that failed leaves the settings as they were
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", started);
		result.put("started", started ? ClientModeManager.displayName(script) : null);
		if (!started)
		{
			result.put("status", 500);
			result.put("error", "The script did not start; check the client log");
		}
		return result;
	}

	/**
	 * Enables and starts only this plugin. Not Microbot.startPlugin: that also runs startPlugins(), which would start any
	 * other enabled-but-stopped script too.
	 */
	private void startOnly(Plugin script)
	{
		PluginManager pluginManager = plugins.get();
		pluginManager.setPluginEnabled(script, true);
		try
		{
			pluginManager.startPlugin(script);
		}
		catch (PluginInstantiationException e)
		{
			throw new IllegalStateException(e);
		}
	}

	private static Map<String, Object> refused(int status, String error)
	{
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", false);
		result.put("started", null);
		result.put("error", error);
		result.put("status", status);
		return result;
	}

	/** Stops the running plugins, then logs out and keeps auto-login from logging straight back in. */
	private Map<String, Object> stopAndLogout()
	{
		Map<String, Object> result = stopRunningPlugins();
		if (!Boolean.TRUE.equals(result.get("success")))
		{
			result.put("loggedOut", false);
			result.put("error", "Could not stop every running plugin, so the account was not logged out");
			return result;
		}
		boolean loggedOut = Rs2Player.logoutWithoutAutoLogin() == Rs2Player.TerminalLogoutState.LOGGED_OUT;
		if (loggedOut)
		{
			Microbot.getEventBus().post(AutoLoginSuppressionRequest.loggedOut());
		}
		result.put("success", loggedOut);
		result.put("loggedOut", loggedOut);
		return result;
	}

	/** Stops every Microbot plugin the user is running. Plugins stop on the EDT, like every other plugin stop. */
	private Map<String, Object> stopRunningPlugins()
	{
		List<Plugin> running = clientModeManager.runningPlugins();
		try
		{
			SwingUtilities.invokeAndWait(() -> running.forEach(Microbot::stopPlugin));
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
		}
		catch (InvocationTargetException e)
		{
			log.warn("Could not stop the running plugins", e.getCause());
		}
		int left = clientModeManager.runningPlugins().size();
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("success", left == 0);
		result.put("stopped", running.size() - left);
		result.put("stillRunning", left);
		return result;
	}

	private List<Map<String, Object>> runningPlugins()
	{
		List<Map<String, Object>> plugins = new ArrayList<>();
		for (Plugin plugin : clientModeManager.runningPlugins())
		{
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("name", ClientModeManager.displayName(plugin));
			entry.put("className", plugin.getClass().getName());
			plugins.add(entry);
		}
		return plugins;
	}
}
