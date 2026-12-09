package net.runelite.client.plugins.microbot.clientmode;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.runelite.api.Client;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.OverlayPanel;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.TitleComponent;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ClientStatsTest
{
	@PluginDescriptor(name = "Wood Cutter")
	static class ScriptPlugin extends Plugin
	{
	}

	@PluginDescriptor(name = "Plumbing", alwaysOn = true)
	static class AlwaysOnPlugin extends Plugin
	{
	}

	/** A script overlay the usual way: add lines, then let OverlayPanel draw and clear them. */
	static class ScriptOverlay extends OverlayPanel
	{
		ScriptOverlay(Plugin plugin)
		{
			super(plugin);
		}

		@Override
		public Dimension render(Graphics2D graphics)
		{
			panelComponent.getChildren().add(TitleComponent.builder().text("Wood Cutter").build());
			panelComponent.getChildren().add(LineComponent.builder().left("Logs cut:").right("<col=ff0000>42").build());
			return super.render(graphics);
		}
	}

	private List<Map<String, Object>> panelsFor(Overlay overlay, Plugin plugin, boolean active)
	{
		OverlayManager overlayManager = mock(OverlayManager.class);
		when(overlayManager.getOverlays()).thenReturn(List.of(overlay));
		PluginManager pluginManager = mock(PluginManager.class);
		when(pluginManager.isActive(plugin)).thenReturn(active);
		return new ClientStats(mock(Client.class), overlayManager, pluginManager).panels();
	}

	@SuppressWarnings("unchecked")
	private static String rows(Map<String, Object> panel)
	{
		return ((List<String[]>) panel.get("rows")).stream().map(row -> row[0] + "|" + row[1]).collect(Collectors.joining(";"));
	}

	/** Paints by hand, the way custom script overlays do. */
	static class PaintedOverlay extends Overlay
	{
		PaintedOverlay(Plugin plugin)
		{
			super(plugin);
			setPosition(net.runelite.client.ui.overlay.OverlayPosition.TOP_LEFT);
		}

		@Override
		public Dimension render(Graphics2D graphics)
		{
			graphics.drawString("Bars made: 120", 10, 20);
			graphics.drawString("Profit", 10, 40);
			graphics.drawString("54k", 150, 40);
			return new Dimension(204, 60);
		}
	}

	@Test
	public void theStandardPanelComesBackAsItsLinesAndIsLeftAsItWas()
	{
		Plugin plugin = new ScriptPlugin();
		ScriptOverlay overlay = new ScriptOverlay(plugin);
		List<Map<String, Object>> panels = panelsFor(overlay, plugin, true);

		assertEquals(1, panels.size());
		assertEquals("Wood Cutter", panels.get(0).get("name"));
		assertEquals("Wood Cutter|;Logs cut:|42", rows(panels.get(0)));
		assertTrue(overlay.getPanelComponent().getChildren().isEmpty());
	}

	@Test
	public void aHandPaintedOverlayIsNotRead()
	{
		Plugin plugin = new ScriptPlugin();
		assertTrue(panelsFor(new PaintedOverlay(plugin), plugin, true).isEmpty());
	}

	@Test
	public void stoppedScriptsAlwaysOnPluginsAndWorldOverlaysGiveNothing()
	{
		Plugin script = new ScriptPlugin();
		Plugin plumbing = new AlwaysOnPlugin();
		assertTrue(panelsFor(new ScriptOverlay(script), script, false).isEmpty());
		assertTrue(panelsFor(new ScriptOverlay(plumbing), plumbing, true).isEmpty());
		ScriptOverlay inWorld = new ScriptOverlay(script);
		inWorld.setPosition(net.runelite.client.ui.overlay.OverlayPosition.DYNAMIC);
		assertTrue(panelsFor(inWorld, script, true).isEmpty());
	}

	@Test
	public void skillsCountFromWhenTheScriptStartedWithLevelAndProgress()
	{
		Client client = mock(Client.class);
		when(client.getGameState()).thenReturn(net.runelite.api.GameState.LOGGED_IN);
		int level70 = net.runelite.api.Experience.getXpForLevel(70);
		int level71 = net.runelite.api.Experience.getXpForLevel(71);
		when(client.getSkillExperience(net.runelite.api.Skill.SMITHING)).thenReturn(level70 - 5000);
		ClientStats stats = new ClientStats(client, mock(OverlayManager.class), mock(PluginManager.class));

		stats.track(false); // idle before the script: these gains must not count
		when(client.getSkillExperience(net.runelite.api.Skill.SMITHING)).thenReturn(level70);
		stats.track(true);
		assertTrue(stats.skills().isEmpty());

		when(client.getSkillExperience(net.runelite.api.Skill.SMITHING)).thenReturn(level70 + (level71 - level70) / 2);
		Map<String, Object> skill = stats.skills().get(0);
		assertEquals("Smithing", skill.get("skill"));
		assertEquals((long) (level71 - level70) / 2, skill.get("gained"));
		assertEquals(70, skill.get("level"));
		int percent = (int) skill.get("percent");
		assertTrue("percent was " + percent, percent == 49 || percent == 50);
		assertTrue(stats.runtimeMs() >= 0);
	}

	@PluginDescriptor(name = "Anvil")
	public static class PublishingPlugin extends Plugin
	{
		public Map<String, String> scriptStats()
		{
			Map<String, String> stats = new java.util.LinkedHashMap<>();
			stats.put("Platebodies made", "120");
			stats.put("3,100 bars left", "");
			return stats;
		}
	}

	@Test
	public void aScriptsPublishedFiguresAreUsedInsteadOfItsOverlay()
	{
		Plugin plugin = new PublishingPlugin();
		OverlayManager overlayManager = mock(OverlayManager.class);
		when(overlayManager.getOverlays()).thenReturn(List.of(new ScriptOverlay(plugin)));
		PluginManager pluginManager = mock(PluginManager.class);
		when(pluginManager.isActive(plugin)).thenReturn(true);
		when(pluginManager.getPlugins()).thenReturn(List.of(plugin));

		List<Map<String, Object>> panels = new ClientStats(mock(Client.class), overlayManager, pluginManager).panels();

		assertEquals(1, panels.size());
		assertEquals("Platebodies made|120;3,100 bars left|", rows(panels.get(0)));
	}
}
