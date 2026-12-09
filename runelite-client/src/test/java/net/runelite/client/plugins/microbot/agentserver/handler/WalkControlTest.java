package net.runelite.client.plugins.microbot.agentserver.handler;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.shortestpath.ShortestPathScript;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.walker.WalkerState;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class WalkControlTest
{
	@PluginDescriptor(name = "Fisher", isExternal = true)
	static class Fisher extends Plugin
	{
	}

	private final Fisher fisher = new Fisher();
	private final AtomicReference<WorldPoint> trigger = new AtomicReference<>();
	private final AtomicReference<WorldPoint> player = new AtomicReference<>(new WorldPoint(3200, 3200, 0));
	private Client client;
	private PluginManager pluginManager;
	private ShortestPathScript script;
	private WalkControl walk;

	@Before
	public void setUp()
	{
		client = mock(Client.class);
		when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
		pluginManager = mock(PluginManager.class);
		when(pluginManager.getPlugins()).thenReturn(List.of(fisher));
		script = mock(ShortestPathScript.class);
		when(script.getTriggerWalker()).thenAnswer(i -> trigger.get());
		when(script.isWalkingEnabled()).thenReturn(true);
		doAnswer(i -> { trigger.set(i.getArgument(0)); return null; }).when(script).setTriggerWalker(any());
		doAnswer(i -> { trigger.set(i.getArgument(0)); return null; }).when(script).setTriggerWalker(any(), anyString());
		walk = new WalkControl(client);
		walk.walker = () -> script;
		walk.plugins = () -> pluginManager;
		walk.playerLocation = player::get;
	}

	@Test
	public void walksToAPresetAndReportsIt()
	{
		Map<String, Object> result = walk.start("VARROCK_WEST", null, null, null);
		assertEquals(200, result.get("status"));
		assertEquals(BankLocation.VARROCK_WEST.getWorldPoint(), trigger.get());

		Map<String, Object> status = walk.status();
		assertEquals(true, status.get("walking"));
		assertEquals("VARROCK_WEST", status.get("preset"));
		assertEquals("walking", status.get("phase"));
	}

	@Test
	public void rejectsBadInputWithoutClamping()
	{
		assertEquals(400, walk.start(null, null, null, null).get("status"));
		assertEquals(400, walk.start("NOT_A_BANK", null, null, null).get("status"));
		assertEquals(400, walk.start(null, 3200, 3200, 4).get("status"));
		assertEquals(400, walk.start(null, -1, 3200, 0).get("status"));
		assertEquals(400, walk.start(null, 3200, WalkControl.MAX_COORD + 1, 0).get("status"));
		verify(script, never()).setTriggerWalker(any());
	}

	@Test
	public void refusesWhenLoggedOutScriptRunningOrAlreadyWalking()
	{
		when(client.getGameState()).thenReturn(GameState.LOGIN_SCREEN);
		assertEquals("Log in first", walk.start(null, 3200, 3210, 0).get("error"));

		when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
		when(pluginManager.isPluginActive(fisher)).thenReturn(true);
		assertEquals("Stop Fisher first", walk.start(null, 3200, 3210, 0).get("error"));

		when(pluginManager.isPluginActive(fisher)).thenReturn(false);
		trigger.set(new WorldPoint(3000, 3000, 0));
		Map<String, Object> busy = walk.start(null, 3200, 3210, 0);
		assertEquals(409, busy.get("status"));
		assertEquals("Already walking: stop it first", busy.get("error"));
	}

	@Test
	public void stopClearsTheSharedWalkAndSaysSo()
	{
		walk.start(null, 3250, 3250, 0);
		Map<String, Object> result = walk.stop();
		assertEquals(true, result.get("wasWalking"));
		verify(script).setTriggerWalker(eq(null), anyString());

		Map<String, Object> status = walk.status();
		assertEquals(false, status.get("walking"));
		assertEquals("stopped", status.get("lastResult"));
		assertEquals("Stopped from the launcher", status.get("reason"));
	}

	@Test
	public void aWalkThatEndsNearItsTargetArrived()
	{
		walk.start(null, 3205, 3205, 0);
		trigger.set(null); // the walker clears its target on arrival
		player.set(new WorldPoint(3204, 3205, 0));
		assertEquals("arrived", walk.status().get("lastResult"));
	}

	@Test
	public void theWalkersOwnRecordBeatsDistance()
	{
		WorldPoint behindAWall = new WorldPoint(3205, 3205, 0);
		walk.start(null, 3205, 3205, 0);
		when(script.getLastOutcome()).thenReturn(new ShortestPathScript.WalkOutcome(behindAWall, WalkerState.UNREACHABLE, "Door is locked"));
		trigger.set(null);
		player.set(new WorldPoint(3204, 3205, 0)); // one tile away, but the walker said it can't get there
		Map<String, Object> status = walk.status();
		assertEquals("unreachable", status.get("lastResult"));
		assertEquals("Door is locked", status.get("reason"));
	}

	@Test
	public void anOldRecordForTheSameTargetIsNotThisWalksResult()
	{
		WorldPoint spot = new WorldPoint(3205, 3205, 0);
		when(script.getLastOutcome()).thenReturn(new ShortestPathScript.WalkOutcome(spot, WalkerState.UNREACHABLE, "old"));
		walk.start(null, 3205, 3205, 0);
		trigger.set(null);
		player.set(new WorldPoint(3205, 3204, 0));
		assertEquals("arrived", walk.status().get("lastResult"));
	}

	@Test
	public void aWalkStartedElsewhereReplacesOurs()
	{
		walk.start(null, 3205, 3205, 0);
		trigger.set(new WorldPoint(3100, 3100, 0)); // e.g. from the Web Walker panel
		Map<String, Object> status = walk.status();
		assertEquals("replaced", status.get("lastResult"));
		assertNull(status.get("preset"));
		assertTrue((Boolean) status.get("walking"));
	}

	@Test
	public void presetsListBanksAndNearestBank()
	{
		List<Map<String, Object>> presets = WalkControl.presets();
		assertEquals(WalkControl.NEAREST_BANK, presets.get(0).get("id"));
		assertEquals(BankLocation.values().length + 1, presets.size());
		assertEquals("Varrock West", WalkControl.title("VARROCK_WEST"));
		assertFalse(presets.stream().anyMatch(p -> p.get("name").toString().contains("_")));
	}
}
