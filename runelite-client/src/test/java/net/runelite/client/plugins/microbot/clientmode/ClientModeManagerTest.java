package net.runelite.client.plugins.microbot.clientmode;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.MicrobotConfig;
import net.runelite.client.ui.ClientUI;
import net.runelite.client.ui.DrawManager;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ClientModeManagerTest
{
	private final ConfigManager configManager = mock(ConfigManager.class);
	private final ClientUI clientUI = mock(ClientUI.class);
	private final Client client = mock(Client.class);
	private final AtomicBoolean trayIcon = new AtomicBoolean(true);
	private ClientModeManager manager;

	@Before
	public void headlessClient() throws Exception
	{
		when(configManager.getConfig(MicrobotConfig.class)).thenReturn(mock(MicrobotConfig.class));
		PluginManager pluginManager = mock(PluginManager.class);
		when(pluginManager.getPlugins()).thenReturn(Collections.emptyList());
		manager = new ClientModeManager(client, mock(ClientThread.class), new DrawManager(), pluginManager,
			clientUI, configManager, mock(net.runelite.client.ui.ClientToolbar.class), mock(net.runelite.client.ui.overlay.OverlayManager.class));
		manager.trayReady = trayIcon::get;
		SwingUtilities.invokeAndWait(() -> manager.setMode(ClientMode.HEADLESS));
		assertEquals(ClientMode.HEADLESS, manager.getMode());
		verify(clientUI).setWindowVisible(false);
	}

	@Test
	public void aHeadlessClientStaysHiddenWhenItsLauncherGoesAway() throws Exception
	{
		// the launcher's last check-in was ten minutes ago, far past the old 45 s auto-unhide
		manager.managerSeen(System.currentTimeMillis() - 10 * 60_000);
		// long after the launcher's last check-in, with the tray icon still there
		for (int i = 0; i < 20; i++)
		{
			SwingUtilities.invokeAndWait(manager::trayTick);
		}
		assertEquals(ClientMode.HEADLESS, manager.getMode());
		verify(clientUI, never()).setWindowVisible(true);
	}

	@Test
	public void headlessIsRefusedWithoutATrayIconAndTheOverviewIsSavedInstead() throws Exception
	{
		SwingUtilities.invokeAndWait(() -> manager.setMode(ClientMode.MINIMISED));
		trayIcon.set(false);

		SwingUtilities.invokeAndWait(() -> manager.setMode(ClientMode.HEADLESS));

		assertEquals(ClientMode.MINIMISED, manager.getMode());
		verify(configManager).setConfiguration(MicrobotConfig.configGroup, MicrobotConfig.keyClientMode, ClientMode.MINIMISED);
	}

	@Test
	public void aHeadlessClientWhoseTrayIconCannotBePutBackShowsItsWindow() throws Exception
	{
		trayIcon.set(false);
		for (int i = 1; i < ClientModeManager.TRAY_MISSES; i++)
		{
			SwingUtilities.invokeAndWait(manager::trayTick);
		}
		assertEquals("a check or two may fail while Explorer restarts", ClientMode.HEADLESS, manager.getMode());

		SwingUtilities.invokeAndWait(manager::trayTick);
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(ClientMode.MINIMISED, manager.getMode());
		verify(clientUI).setWindowVisible(true);
	}

	@Test
	public void aTrayThatThrowsCountsAsMissingAndTheWindowComesBack() throws Exception
	{
		manager.trayReady = () -> { throw new UnsupportedOperationException("no system tray"); };
		for (int i = 0; i < ClientModeManager.TRAY_MISSES; i++)
		{
			SwingUtilities.invokeAndWait(manager::trayTick);
		}
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(ClientMode.MINIMISED, manager.getMode());
		assertFalse(manager.canGoHeadless());
	}

	@Test
	public void aLauncherInTouchIsEnoughToGoHeadlessAndItsQuietNeedsTheTrayIcon() throws Exception
	{
		SwingUtilities.invokeAndWait(() -> manager.setMode(ClientMode.MINIMISED));
		trayIcon.set(false);
		manager.managerSeen();

		SwingUtilities.invokeAndWait(() -> manager.setMode(ClientMode.HEADLESS));
		assertEquals("the launcher's tray and Clients view reach it", ClientMode.HEADLESS, manager.getMode());
		for (int i = 0; i < ClientModeManager.TRAY_MISSES + 2; i++)
		{
			SwingUtilities.invokeAndWait(manager::trayTick);
		}
		assertEquals("no own icon needed while the launcher checks in", ClientMode.HEADLESS, manager.getMode());

		// the launcher went quiet and there is no tray to put an icon in
		manager.managerSeen(System.currentTimeMillis() - ClientModeManager.MANAGER_FRESH_MS - 5_000);
		for (int i = 0; i < ClientModeManager.TRAY_MISSES; i++)
		{
			SwingUtilities.invokeAndWait(manager::trayTick);
		}
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(ClientMode.MINIMISED, manager.getMode());
	}

	@Test
	public void theClientsViewNeedsALauncherThatCheckedInRecently()
	{
		long now = System.currentTimeMillis();
		assertFalse("never had a launcher", manager.managerPresent(now));
		manager.managerSeen();
		assertTrue(manager.managerPresent(System.currentTimeMillis()));
		assertFalse("the launcher closed", manager.managerPresent(System.currentTimeMillis() + ClientModeManager.MANAGER_FRESH_MS + 1000));
	}

	@Test
	public void drawingDoesNotChangeHandsWhileTheGameIsLoadingASceneOrRightAfterASwitch() throws Exception
	{
		long now = System.currentTimeMillis() + 10_000;
		Client loading = client;
		when(loading.getGameState()).thenReturn(net.runelite.api.GameState.LOADING);
		assertFalse(manager.rendererIdle(now));

		when(loading.getGameState()).thenReturn(net.runelite.api.GameState.LOGGED_IN);
		assertTrue(manager.rendererIdle(now));
		assertFalse("inside the settle time of the switch in setUp", manager.rendererIdle(System.currentTimeMillis()));
	}

	@Test
	public void aClientStartedHeadlessWithoutALauncherIsLeftAlone() throws Exception
	{
		SwingUtilities.invokeAndWait(manager::trayTick);
		assertEquals(ClientMode.HEADLESS, manager.getMode());
		verify(configManager, never()).setConfiguration(anyString(), anyString(), any(ClientMode.class));
	}

	@Test
	public void focusAskedForDuringADelayedSwitchWaitsUntilTheWindowIsShown() throws Exception
	{
		// inside the settle time of the switch in setUp, so the window stays hidden for now
		manager.setMode(ClientMode.NORMAL);
		manager.focusWindow();
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(ClientMode.HEADLESS, manager.getMode());
		verify(clientUI, never()).forceFocus();

		long deadline = System.currentTimeMillis() + 5_000;
		while (manager.getMode() != ClientMode.NORMAL && System.currentTimeMillis() < deadline)
		{
			Thread.sleep(50);
		}
		SwingUtilities.invokeAndWait(() -> { });
		org.mockito.InOrder order = org.mockito.Mockito.inOrder(clientUI);
		order.verify(clientUI).setWindowVisible(true);
		order.verify(clientUI).forceFocus();
	}

	@Test
	public void aCancelledSwitchDropsItsFocusRequestAndAHiddenWindowIsNeverFocused() throws Exception
	{
		manager.setMode(ClientMode.NORMAL);
		manager.focusWindow();
		manager.setMode(ClientMode.HEADLESS);
		manager.focusWindow();
		Thread.sleep(ClientModeManager.RENDERER_SETTLE_MS + 600);
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(ClientMode.HEADLESS, manager.getMode());
		verify(clientUI, never()).forceFocus();
	}

	@Test
	public void aSwitchReplacedByAnotherDoesNotPassOnItsFocusRequest() throws Exception
	{
		manager.setMode(ClientMode.NORMAL); // waits for the settle time of the switch in setUp
		manager.focusWindow();
		manager.setMode(ClientMode.MINIMISED);
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(ClientMode.MINIMISED, manager.getMode());
		verify(clientUI, never()).forceFocus();
	}

	@Test
	public void theGameStaysFocusedInEveryState() throws Exception
	{
		Client game = mock(Client.class, org.mockito.Mockito.withSettings().extraInterfaces(java.awt.event.FocusListener.class));
		java.awt.event.FocusListener listener = (java.awt.event.FocusListener) game;
		java.awt.Canvas canvas = new java.awt.Canvas();
		canvas.addFocusListener(listener);
		when(game.getCanvas()).thenReturn(canvas);
		PluginManager plugins = mock(PluginManager.class);
		when(plugins.getPlugins()).thenReturn(Collections.emptyList());
		ClientModeManager other = new ClientModeManager(game, mock(ClientThread.class), new DrawManager(), plugins,
			clientUI, configManager, mock(net.runelite.client.ui.ClientToolbar.class), mock(net.runelite.client.ui.overlay.OverlayManager.class));
		other.trayReady = trayIcon::get;

		other.onFocusChanged(new net.runelite.api.events.FocusChanged());
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals("in the background", 0, canvas.getFocusListeners().length);

		SwingUtilities.invokeAndWait(() -> other.setMode(ClientMode.MINIMISED));
		assertEquals("account overview", 0, canvas.getFocusListeners().length);
		SwingUtilities.invokeAndWait(() -> other.setMode(ClientMode.HEADLESS));
		assertEquals("headless", 0, canvas.getFocusListeners().length);
		canvas.addFocusListener(listener);
		SwingUtilities.invokeAndWait(other::trayTick);
		assertEquals("the game put itself back", 0, canvas.getFocusListeners().length);
		verify(listener, never()).focusLost(any());
	}
}