package net.runelite.client.plugins.microbot.agentserver.handler;

import com.google.gson.Gson;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.MicrobotConfig;
import net.runelite.client.plugins.microbot.clientmode.ClientModeManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Answers;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ClientHandlerStartScriptTest
{
	@PluginDescriptor(name = "Fisher", isExternal = true)
	static class Fisher extends Plugin
	{
	}

	@PluginDescriptor(name = "Miner", isExternal = true, version = "2.4.1")
	static class Miner extends Plugin
	{
	}

	@PluginDescriptor(name = "Break Handler")
	static class BuiltIn extends Plugin
	{
	}

	private final Fisher fisher = new Fisher();
	private final Miner miner = new Miner();
	private final Set<Plugin> active = ConcurrentHashMap.newKeySet();
	private Client client;
	private ClientHandler handler;
	private MockedStatic<Microbot> microbot;
	private final net.runelite.client.plugins.microbot.shortestpath.ShortestPathScript walker = mock(net.runelite.client.plugins.microbot.shortestpath.ShortestPathScript.class);

	@Before
	public void setUp()
	{
		PluginManager pluginManager = mock(PluginManager.class);
		when(pluginManager.getPlugins()).thenReturn(List.of(fisher, miner, new BuiltIn()));
		when(pluginManager.isPluginActive(any())).thenAnswer(i -> active.contains(i.<Plugin>getArgument(0)));
		microbot = Mockito.mockStatic(Microbot.class, Answers.CALLS_REAL_METHODS);
		microbot.when(Microbot::getPluginManager).thenReturn(pluginManager);
		client = mock(Client.class);
		when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
		ConfigManager configManager = mock(ConfigManager.class);
		when(configManager.getConfig(MicrobotConfig.class)).thenReturn(mock(MicrobotConfig.class));
		handler = new ClientHandler(new Gson(), client, configManager, mock(ClientModeManager.class));
		handler.starter = active::add; // like the real start: the script becomes active
		handler.plugins = () -> pluginManager;
		handler.walk.walker = () -> walker;
		handler.walk.plugins = () -> pluginManager;
	}

	@After
	public void tearDown()
	{
		microbot.close();
	}

	@Test
	public void startsAnInstalledScriptByClassName()
	{
		Map<String, Object> result = handler.startScript(Fisher.class.getName());
		assertTrue(result.toString(), (Boolean) result.get("success"));
		assertEquals("Fisher", result.get("started"));
		assertTrue(active.contains(fisher));
	}

	@Test
	public void refusesWhileAnotherScriptRuns()
	{
		active.add(miner);
		Map<String, Object> result = handler.startScript(Fisher.class.getName());
		assertFalse((Boolean) result.get("success"));
		assertEquals(409, result.get("status"));
		assertEquals("Stop Miner first", result.get("error"));
		assertFalse(active.contains(fisher));
	}

	@Test(timeout = 10_000)
	public void twoStartsAtOnceStartOnlyOneScript() throws Exception
	{
		java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
		java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.Future<Map<String, Object>> a = pool.submit(() -> { go.await(); return handler.startScript(Fisher.class.getName()); });
		java.util.concurrent.Future<Map<String, Object>> b = pool.submit(() -> { go.await(); return handler.startScript(Miner.class.getName()); });
		go.countDown();
		boolean aStarted = (Boolean) a.get().get("success");
		boolean bStarted = (Boolean) b.get().get("success");
		pool.shutdown();
		assertTrue(aStarted ^ bStarted);
		assertEquals(1, active.size());
	}

	@Test
	public void refusesWhileWalking()
	{
		when(walker.getTriggerWalker()).thenReturn(new net.runelite.api.coords.WorldPoint(3200, 3200, 0));
		Map<String, Object> result = handler.startScript(Fisher.class.getName());
		assertEquals(409, result.get("status"));
		assertEquals("Stop walking first", result.get("error"));
	}

	@Test
	public void scriptVersionComesFromTheDescriptor()
	{
		assertEquals("2.4.1", ClientHandler.version(miner));
		assertEquals("1.0.0", ClientHandler.version(fisher)); // PluginDescriptor's default
	}

	@Test
	public void startsAtTheLoginScreen()
	{
		// Script.run() holds the loop until logged in; scripts that log in themselves need to start here
		when(client.getGameState()).thenReturn(GameState.LOGIN_SCREEN);
		Map<String, Object> result = handler.startScript(Fisher.class.getName());
		assertTrue((Boolean) result.get("success"));
		assertTrue(active.contains(fisher));
	}

	@Test
	public void refusesUnknownMissingAndBuiltInIds()
	{
		assertEquals(400, handler.startScript(null).get("status"));
		assertEquals(404, handler.startScript("no.such.Script").get("status"));
		assertEquals(404, handler.startScript(BuiltIn.class.getName()).get("status"));
	}

	@Test
	public void refusesAScriptThatIsAlreadyRunning()
	{
		active.add(fisher);
		Map<String, Object> result = handler.startScript(Fisher.class.getName());
		assertEquals(409, result.get("status"));
		assertEquals("Fisher is already running", result.get("error"));
	}
}
