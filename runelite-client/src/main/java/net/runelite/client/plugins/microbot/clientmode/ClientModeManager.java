package net.runelite.client.plugins.microbot.clientmode;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.inject.Inject;
import javax.inject.Singleton;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Player;
import net.runelite.api.events.FocusChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.hooks.DrawCallbacks;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginInstantiationException;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.breakhandler.BreakHandlerScript;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.MicrobotConfig;
import net.runelite.client.plugins.microbot.alerts.ClientAlertReporter;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.ClientUI;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.DrawManager;
import net.runelite.client.util.Text;

/**
 * Applies the {@link ClientMode}: who draws the scene and whether the window is shown. The mode lives in
 * {@link MicrobotConfig#clientMode()}, so the settings panel, the agent server and the launch option all go
 * through the same config key and {@code MicrobotPlugin.onConfigChanged} applies it.
 */
@Slf4j
@Singleton
public class ClientModeManager
{
	private static volatile ClientMode launchMode;

	private final Client client;
	private final ClientThread clientThread;
	private final DrawManager drawManager;
	private final PluginManager pluginManager;
	private final ClientUI clientUI;
	private final ConfigManager configManager;
	private final ClientToolbar clientToolbar;
	private final MicrobotConfig config;
	private final ClientStats stats;
	private final SessionFocus focus;
	// EDT: focus was asked for while the mode change was still waiting on the renderer
	private boolean focusWhenApplied;

	private volatile ClientMode mode = ClientMode.NORMAL;
	// a launcher that has checked in this recently is there; it checks in every 3 s
	static final long MANAGER_FRESH_MS = 10_000;
	private volatile long managerSeenMs;
	private volatile long managerRequestedMs;
	// The tray icon is how a headless client is reached without a launcher. Checked every TRAY_CHECK_MS: while
	// headless and the icon cannot be put back TRAY_MISSES times in a row, the window comes back (account overview).
	static final int TRAY_CHECK_MS = 5_000;
	static final int TRAY_MISSES = 3;
	private final Timer trayWatch = new Timer(TRAY_CHECK_MS, e -> trayTick());
	private int trayMisses;
	// Microbot profiles turn RuneLite's tray icon off; a headless client then gets this one, removed again on leaving
	private TrayIcon ownTrayIcon;
	// swapped in tests: SystemTray does not exist in a headless test JVM
	BooleanSupplier trayReady = this::ensureTrayIcon;
	private MenuItem trayClientsItem;
	static final long RENDERER_SETTLE_MS = 1_000;
	// the mode asked for while the renderer was busy, applied by the settle timer once it is idle
	private ClientMode pending;
	private long lastRendererSwitchMs;
	private final Timer settle = new Timer(250, e -> applyPending());
	private volatile long lastGameTickMs;
	private volatile String playerName;
	private volatile int world;
	private ClientOverviewPanel overview;
	private volatile NoDrawCallbacks noDraw;
	// the renderer plugin (GPU, 117 HD) this stopped when drawing was turned off; restarted on NORMAL
	private Plugin suspendedRenderer;

	@Inject
	ClientModeManager(Client client, ClientThread clientThread, DrawManager drawManager, PluginManager pluginManager,
		ClientUI clientUI, ConfigManager configManager, ClientToolbar clientToolbar, OverlayManager overlayManager)
	{
		this.client = client;
		this.clientThread = clientThread;
		this.drawManager = drawManager;
		this.pluginManager = pluginManager;
		this.clientUI = clientUI;
		this.configManager = configManager;
		this.clientToolbar = clientToolbar;
		settle.setRepeats(false);
		this.focus = new SessionFocus(client);
		this.stats = new ClientStats(client, overlayManager, pluginManager);
		// not injected: MicrobotConfig is bound in MicrobotPlugin's own injector, and this is shared with other plugins
		this.config = configManager.getConfig(MicrobotConfig.class);
	}

	/** Label of a mode in menus; MINIMISED is shown as the account overview it puts where the game would be. */
	static String label(ClientMode mode)
	{
		switch (mode)
		{
			case MINIMISED:
				return "Account overview";
			case HEADLESS:
				return "Headless";
			default:
				return "Game";
		}
	}

	/** The {@code --client-mode} launch option; null when it was not given or not understood. */
	public static void setLaunchMode(String text)
	{
		launchMode = ClientMode.parse(text);
	}

	/** False only when the client was launched headless, so the window is never shown at startup. */
	public static boolean showWindowAtLaunch()
	{
		ClientMode launch = launchMode;
		return launch == null || launch.windowVisible();
	}

	public ClientMode getMode()
	{
		return mode;
	}

	/** Milliseconds since the last game tick, or -1 before the first one. */
	public long lastGameTickAgeMs()
	{
		long last = lastGameTickMs;
		return last == 0 ? -1 : System.currentTimeMillis() - last;
	}

	/** Real frames drawn since drawing was turned off; 0 in NORMAL. */
	public long previewFrames()
	{
		NoDrawCallbacks current = noDraw;
		return current == null ? 0 : current.frames();
	}

	@Subscribe
	public void onGameTick(GameTick tick)
	{
		lastGameTickMs = System.currentTimeMillis();
		stats.track(!runningPlugins().isEmpty());
		Player player = client.getLocalPlayer();
		playerName = player == null ? null : player.getName();
		world = client.getWorld();
	}

	/**
	 * What a client manager shows under this client's thumbnail when the user turns that on. The same for every
	 * script: how long it has run, the skills it trained, and the next or current break; plus what a script's
	 * standard panel says, when it has one. Gathered only when asked for.
	 */
	public Map<String, Object> stats()
	{
		return clientThread.runOnClientThreadOptional(() ->
		{
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("runtimeMs", stats.runtimeMs());
			result.put("skills", stats.skills());
			// seconds left of the break, or until the next one; absent when the break handler is not counting
			boolean onBreak = BreakHandlerScript.isBreakActive();
			int seconds = onBreak ? BreakHandlerScript.breakDuration : BreakHandlerScript.breakIn;
			if (seconds > 0)
			{
				Map<String, Object> rest = new LinkedHashMap<>();
				rest.put("active", onBreak);
				rest.put("seconds", seconds);
				result.put("break", rest);
			}
			result.put("panels", stats.panels());
			return result;
		}).orElseGet(LinkedHashMap::new);
	}

	/** The logged-in character as of the last game tick, or null. */
	public String playerName()
	{
		return playerName;
	}

	/** The world as of the last game tick. */
	public int world()
	{
		return world;
	}

	/** The scripts the user is running, by the same rule the bot alerts use, so helper plugins do not count. */
	public List<Plugin> runningPlugins()
	{
		List<Plugin> running = new ArrayList<>();
		for (Plugin plugin : pluginManager.getPlugins())
		{
			if (ClientAlertReporter.isScript(plugin) && pluginManager.isActive(plugin))
			{
				running.add(plugin);
			}
		}
		return running;
	}

	/** A plugin's name as shown to the user, without the HTML the Microbot prefix carries. */
	public static String displayName(Plugin plugin)
	{
		PluginDescriptor descriptor = plugin.getClass().getAnnotation(PluginDescriptor.class);
		return descriptor == null ? plugin.getClass().getSimpleName() : Text.removeTags(descriptor.name()).trim();
	}

	/** Records the mode in config; the config change applies it. */
	public void requestMode(ClientMode next)
	{
		configManager.setConfiguration(MicrobotConfig.configGroup, MicrobotConfig.keyClientMode, next);
		setMode(next); // no config event fires when the stored value is already this mode
	}

	/**
	 * Called once the plugins are started and the window is up.
	 */
	public void applyLaunchMode()
	{
		// a client always starts showing the game unless the launch option says otherwise: the mode is a choice
		// for this session, and a client that came up Minimised or hidden from a saved setting would surprise
		ClientMode launch = launchMode;
		requestMode(launch != null ? launch : ClientMode.NORMAL);
		SwingUtilities.invokeLater(() ->
		{
			addToolbarButton();
			installTrayControl();
			focus.hold();
		});
	}

	/** Whether a launcher checked in recently enough to be there now. */
	boolean managerPresent(long nowMs)
	{
		long seen = managerSeenMs;
		return seen != 0 && nowMs - seen <= MANAGER_FRESH_MS;
	}

	/** Asks the launcher to open its Clients view; it sees this at its next check-in. Returns false with no launcher. */
	public boolean requestManager()
	{
		if (!managerPresent(System.currentTimeMillis()))
		{
			return false;
		}
		managerRequestedMs = System.currentTimeMillis();
		return true;
	}

	/** When the user last asked for the launcher's Clients view, or 0. */
	public long managerRequestedMs()
	{
		return managerRequestedMs;
	}

	/**
	 * The title-bar button every client has: click to switch between the game and Minimised, right-click for
	 * every mode and for the launcher's Clients view. Call on the EDT once the window is up.
	 */
	private void addToolbarButton()
	{
		Map<String, Runnable> menu = new LinkedHashMap<>();
		menu.put("Show the game", () -> requestMode(ClientMode.NORMAL));
		menu.put("Account overview", () -> requestMode(ClientMode.MINIMISED));
		menu.put("Headless (hide this window)", () -> requestMode(ClientMode.HEADLESS));
		menu.put("Open the Sessions view", this::openClientsView);
		clientToolbar.addNavigation(NavigationButton.builder()
			.icon(toolbarIcon())
			.tooltip("Switch between the game and the account overview (right-click for more)")
			.priority(90)
			.onClick(() -> requestMode(mode == ClientMode.NORMAL ? ClientMode.MINIMISED : ClientMode.NORMAL))
			.popup(menu)
			.build());
	}

	private void openClientsView()
	{
		if (!requestManager())
		{
			JOptionPane.showMessageDialog(null,
				"The Sessions view is in the Microbot launcher. Start this client from the launcher to manage it there.",
				"Sessions view", JOptionPane.INFORMATION_MESSAGE);
		}
	}

	// two stacked tiles: a small picture of the Clients view, drawn so no image file is needed
	private static BufferedImage toolbarIcon()
	{
		BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = icon.createGraphics();
		g.setColor(new Color(214, 207, 194));
		g.drawRect(1, 2, 13, 5);
		g.drawRect(1, 9, 13, 5);
		g.fillRect(3, 4, 4, 2);
		g.dispose();
		return icon;
	}

	/** The launcher asked this client something: it is still there. */
	public void managerSeen()
	{
		managerSeen(System.currentTimeMillis());
	}

	void managerSeen(long atMs)
	{
		managerSeenMs = atMs;
	}

	/**
	 * Makes the tray icon this client's own control: a click shows the account overview, the menu has every mode
	 * and the Clients view. Replaces RuneLite's click handler, which showed the window without changing the mode.
	 * Call on the EDT once the window is up.
	 */
	private void installTrayControl()
	{
		TrayIcon icon = clientUI.getTrayIcon();
		if (icon != null)
		{
			configureTrayIcon(icon);
		}
		trayTick();
		trayWatch.start();
	}

	/** The tray icon in use: RuneLite's when it is turned on, else this client's own (only while headless). */
	private TrayIcon trayIcon()
	{
		TrayIcon runelite = clientUI.getTrayIcon();
		return runelite != null ? runelite : ownTrayIcon;
	}

	private void configureTrayIcon(TrayIcon icon)
	{
		if (icon != null)
		{
			for (MouseListener listener : icon.getMouseListeners())
			{
				icon.removeMouseListener(listener);
			}
			icon.addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent e)
				{
					if (e.getButton() == MouseEvent.BUTTON1)
					{
						requestMode(ClientMode.MINIMISED);
						focusWindow();
					}
				}

				// the menu opens on press or release depending on the platform: refresh it just before
				@Override
				public void mousePressed(MouseEvent e)
				{
					refreshTrayMenu();
				}

				@Override
				public void mouseReleased(MouseEvent e)
				{
					refreshTrayMenu();
				}
			});
			PopupMenu popup = new PopupMenu();
			popup.add(trayItem("Show the game", ClientMode.NORMAL));
			popup.add(trayItem("Account overview", ClientMode.MINIMISED));
			popup.add(trayItem("Headless (hide this window)", ClientMode.HEADLESS));
			popup.addSeparator();
			trayClientsItem = new MenuItem("Open the Sessions view");
			trayClientsItem.addActionListener(e -> openClientsView());
			popup.add(trayClientsItem);
			icon.setPopupMenu(popup);
		}
	}

	private MenuItem trayItem(String text, ClientMode target)
	{
		MenuItem item = new MenuItem(text);
		item.addActionListener(e ->
		{
			requestMode(target);
			if (target.windowVisible())
			{
				focusWindow();
			}
		});
		return item;
	}

	// EDT, every TRAY_CHECK_MS: keeps the tooltip and menu current, and a headless client reachable
	void trayTick()
	{
		updateTrayText();
		focus.hold(); // the game may have made a new canvas
		if (mode != ClientMode.HEADLESS)
		{
			trayMisses = 0;
			return;
		}
		if (managerPresent(System.currentTimeMillis()))
		{
			// one icon on the desktop: the launcher's; this client's own appears only once the launcher goes quiet
			trayMisses = 0;
			removeOwnTrayIcon();
			return;
		}
		if (canGoHeadless())
		{
			trayMisses = 0;
			return;
		}
		trayMisses++;
		if (trayMisses >= TRAY_MISSES)
		{
			trayMisses = 0;
			Microbot.log("This client's tray icon is gone and could not be put back, so its window is shown again "
				+ "(account overview). Headless needs the tray icon to bring the client back.", org.slf4j.event.Level.WARN);
			requestMode(ClientMode.MINIMISED);
		}
	}

	private void updateTrayText()
	{
		TrayIcon icon = trayIcon();
		if (icon == null)
		{
			return;
		}
		String who = playerName != null ? playerName : "Microbot client";
		String text = who + " - " + label(mode);
		String status = Microbot.status;
		if (config.trayShowsStatus() && status != null && !status.isBlank() && !"IDLE".equals(status))
		{
			text += " - " + status;
		}
		// Windows cuts tray tooltips at 127 characters
		icon.setToolTip(text.length() > 127 ? text.substring(0, 124) + "..." : text);
		refreshTrayMenu();
	}

	private void refreshTrayMenu()
	{
		if (trayClientsItem != null)
		{
			trayClientsItem.setEnabled(managerPresent(System.currentTimeMillis()));
		}
	}

	/**
	 * Whether this client has a tray icon in the system tray now, putting it back when it went missing (an
	 * Explorer restart or a failed first add). With RuneLite's tray icon turned off it adds its own. False only
	 * when the desktop has no system tray.
	 */
	synchronized boolean ensureTrayIcon()
	{
		try
		{
			// any of these can throw when the desktop's tray goes away (headless, session change, security manager)
			if (!SystemTray.isSupported())
			{
				return false;
			}
			TrayIcon icon = clientUI.getTrayIcon();
			if (icon == null)
			{
				if (ownTrayIcon == null)
				{
					ownTrayIcon = new TrayIcon(ClientUI.ICON_16, "Microbot client");
					ownTrayIcon.setImageAutoSize(true);
					configureTrayIcon(ownTrayIcon);
				}
				icon = ownTrayIcon;
			}
			SystemTray tray = SystemTray.getSystemTray();
			if (!Arrays.asList(tray.getTrayIcons()).contains(icon))
			{
				tray.add(icon);
			}
			return true;
		}
		catch (AWTException | RuntimeException e)
		{
			log.warn("Could not put this client's tray icon in the system tray", e);
			return false;
		}
	}

	// the user turned RuneLite's tray icon off: this client's own one is only there while it is headless
	private synchronized void removeOwnTrayIcon()
	{
		if (ownTrayIcon == null)
		{
			return;
		}
		try
		{
			SystemTray.getSystemTray().remove(ownTrayIcon);
		}
		catch (RuntimeException e)
		{
			log.debug("Could not remove this client's tray icon", e);
		}
	}

	/**
	 * Whether this client can go headless now: a launcher in touch (its tray menu and Clients view reach the client)
	 * or a tray icon of its own to bring it back. Never throws.
	 */
	public boolean canGoHeadless()
	{
		if (managerPresent(System.currentTimeMillis()))
		{
			return true;
		}
		try
		{
			return trayReady.getAsBoolean();
		}
		catch (RuntimeException e)
		{
			return false;
		}
	}

	/** Brings the client window to the front, after a mode change that is still waiting has shown it. */
	public void focusWindow()
	{
		SwingUtilities.invokeLater(() ->
		{
			if (pending != null)
			{
				focusWhenApplied = true;
			}
			else if (mode.windowVisible())
			{
				clientUI.forceFocus();
			}
		});
	}

	/** The keyboard hears a loss on whatever canvas the game has now: if that canvas is new, take the game off it. */
	@Subscribe
	public void onFocusChanged(FocusChanged event)
	{
		if (!event.isFocused())
		{
			SwingUtilities.invokeLater(focus::hold);
		}
	}

	private void apply(ClientMode next)
	{
		if (pending != null && pending != next)
		{
			focusWhenApplied = false; // asked for with the switch this one replaces
		}
		change(next);
		if (pending == null && focusWhenApplied)
		{
			focusWhenApplied = false;
			if (mode.windowVisible())
			{
				clientUI.forceFocus();
			}
		}
	}

	public void setMode(ClientMode next)
	{
		if (SwingUtilities.isEventDispatchThread())
		{
			apply(next);
		}
		else
		{
			SwingUtilities.invokeLater(() -> apply(next));
		}
	}

	// EDT: plugin start/stop and window visibility belong here; draw callbacks are swapped on the client thread
	private void change(ClientMode next)
	{
		ClientMode previous = mode;
		pending = null;
		if (next == ClientMode.HEADLESS && !canGoHeadless())
		{
			// every way into headless ends here; without a tray icon nothing could bring this client back
			Microbot.log("Headless needs a system tray icon to bring this client back, and this desktop has no "
				+ "system tray. Showing the account overview instead.", org.slf4j.event.Level.WARN);
			next = ClientMode.MINIMISED;
			configManager.setConfiguration(MicrobotConfig.configGroup, MicrobotConfig.keyClientMode, next);
		}
		if (next == null || next == previous)
		{
			return;
		}
		if (previous.draws() != next.draws() && !rendererIdle(System.currentTimeMillis()))
		{
			// taking drawing from a renderer that is loading a scene or still starting breaks it; try again shortly
			pending = next;
			settle.restart();
			return;
		}
		lastRendererSwitchMs = System.currentTimeMillis();
		mode = next;
		if (previous.draws() && !next.draws())
		{
			stopDrawing();
		}
		else if (!previous.draws() && next.draws())
		{
			resumeDrawing();
		}
		focus.hold(); // before the window is hidden or covered, so the game never hears of it
		// Minimised shows what the account is doing where the game would be
		if (next == ClientMode.MINIMISED && overview == null)
		{
			overview = new ClientOverviewPanel(this);
		}
		clientUI.setGameCover(next == ClientMode.MINIMISED ? overview : null);
		clientUI.setWindowVisible(next.windowVisible());
		if (previous == ClientMode.HEADLESS)
		{
			removeOwnTrayIcon();
		}
		trayMisses = 0;
		updateTrayText();
		log.info("Client mode {} -> {}", previous, next);
	}

	/**
	 * Whether drawing can change hands now. The GPU plugin loads scenes on another thread and finishes them on
	 * the client thread; stopping it in between leaves that work without a graphics context and its loader waiting
	 * forever. So: not while the game is loading, not until a renderer that was just started has taken drawing,
	 * and not within a second of the last switch.
	 */
	boolean rendererIdle(long nowMs)
	{
		if (client.getGameState() == GameState.LOADING || nowMs - lastRendererSwitchMs < RENDERER_SETTLE_MS)
		{
			return false;
		}
		for (Plugin plugin : pluginManager.getPlugins())
		{
			if (plugin instanceof DrawCallbacks && pluginManager.isActive(plugin) && client.getDrawCallbacks() != plugin)
			{
				return false;
			}
		}
		return true;
	}

	private void applyPending()
	{
		ClientMode next = pending;
		if (next != null)
		{
			apply(next);
		}
	}

	private void stopDrawing()
	{
		for (Plugin plugin : pluginManager.getPlugins())
		{
			if (plugin instanceof DrawCallbacks && pluginManager.isActive(plugin))
			{
				try
				{
					pluginManager.stopPlugin(plugin);
					suspendedRenderer = plugin;
				}
				catch (PluginInstantiationException e)
				{
					log.warn("Could not stop renderer plugin {}", plugin.getClass().getSimpleName(), e);
				}
			}
		}
		// queued behind the renderer plugin's own shutdown, which clears the callbacks on the client thread
		clientThread.invoke(this::installNoDraw);
	}

	private void installNoDraw()
	{
		NoDrawCallbacks callbacks = new NoDrawCallbacks(client, drawManager, config::previewIntervalMs, System::nanoTime);
		noDraw = callbacks;
		callbacks.install();
	}

	private void resumeDrawing()
	{
		clientThread.invoke(this::uninstallNoDraw);
		Plugin renderer = suspendedRenderer;
		suspendedRenderer = null;
		if (renderer != null)
		{
			try
			{
				pluginManager.startPlugin(renderer);
			}
			catch (PluginInstantiationException e)
			{
				log.warn("Could not restart renderer plugin {}", renderer.getClass().getSimpleName(), e);
			}
		}
	}

	private void uninstallNoDraw()
	{
		NoDrawCallbacks callbacks = noDraw;
		noDraw = null;
		if (callbacks != null)
		{
			callbacks.uninstall();
		}
	}
}