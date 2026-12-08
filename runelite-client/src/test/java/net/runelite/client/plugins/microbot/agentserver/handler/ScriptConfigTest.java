package net.runelite.client.plugins.microbot.agentserver.handler;

import java.awt.Color;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigDescriptor;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigItemDescriptor;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.ConfigSectionDescriptor;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class ScriptConfigTest
{
	enum Food
	{
		SHARK, LOBSTER;

		@Override
		public String toString()
		{
			return name().charAt(0) + name().substring(1).toLowerCase();
		}
	}

	@ConfigGroup("fisher")
	interface FisherConfig extends Config
	{
		@ConfigSection(name = "Banking", description = "", position = 1, closedByDefault = true)
		String banking = "banking";

		@ConfigItem(keyName = "useBank", name = "Use bank", description = "Bank the fish", position = 1, section = banking)
		default boolean useBank() { return true; }

		@Range(min = 1, max = 28)
		@Units(Units.PERCENT)
		@ConfigItem(keyName = "eatAt", name = "Eat at", description = "", position = 2, warning = "Careful")
		default int eatAt() { return 50; }

		@ConfigItem(keyName = "delay", name = "Delay", description = "", position = 3)
		default double delay() { return 1.5; }

		@ConfigItem(keyName = "food", name = "Food", description = "", position = 4)
		default Food food() { return Food.SHARK; }

		@ConfigItem(keyName = "note", name = "Note", description = "", position = 5)
		default String note() { return ""; }

		@ConfigItem(keyName = "discordWebhook", name = "Discord", description = "", position = 6)
		default String discordWebhook() { return ""; }

		@ConfigItem(keyName = "bankPinCode", name = "Code", description = "", position = 7, secret = true)
		default String bankPinCode() { return ""; }

		@ConfigItem(keyName = "internal", name = "Internal", description = "", position = 8, hidden = true)
		default int internal() { return 0; }

		@ConfigItem(keyName = "colour", name = "Colour", description = "", position = 9)
		default Color colour() { return Color.RED; }
	}

	private ConfigManager configManager;
	private ConfigDescriptor descriptor;

	@Before
	public void setUp() throws Exception
	{
		List<ConfigItemDescriptor> items = new ArrayList<>();
		for (Method method : FisherConfig.class.getDeclaredMethods())
		{
			ConfigItem item = method.getAnnotation(ConfigItem.class);
			if (item != null)
			{
				items.add(new ConfigItemDescriptor(item, method.getGenericReturnType(), method.getAnnotation(Range.class), null, method.getAnnotation(Units.class)));
			}
		}
		ConfigSection section = FisherConfig.class.getField("banking").getAnnotation(ConfigSection.class);
		descriptor = new ConfigDescriptor(FisherConfig.class.getAnnotation(ConfigGroup.class),
			List.of(new ConfigSectionDescriptor("banking", section)), items, null);
		configManager = mock(ConfigManager.class);
		when(configManager.getConfiguration(eq("fisher"), eq("food"), any(java.lang.reflect.Type.class))).thenReturn(Food.LOBSTER);
		when(configManager.getConfiguration(eq("fisher"), eq("eatAt"), any(java.lang.reflect.Type.class))).thenReturn(20);
	}

	@Test
	@SuppressWarnings("unchecked")
	public void describesWhatThePanelShowsAndHidesSecrets()
	{
		Map<String, Object> described = ScriptConfig.describe(configManager, descriptor);
		List<Map<String, Object>> items = (List<Map<String, Object>>) described.get("items");
		List<String> keys = items.stream().map(i -> (String) i.get("key")).collect(Collectors.toList());
		assertEquals(List.of("useBank", "eatAt", "delay", "food", "note", "colour"), keys);

		Map<String, Object> eatAt = items.get(1);
		assertEquals("int", eatAt.get("type"));
		assertEquals(20, eatAt.get("value"));
		assertEquals(1, eatAt.get("min"));
		assertEquals(28, eatAt.get("max"));
		assertEquals(Units.PERCENT, eatAt.get("units"));
		assertEquals("Careful", eatAt.get("warning"));

		Map<String, Object> food = items.get(3);
		assertEquals("LOBSTER", food.get("value"));
		assertEquals(List.of(Map.of("value", "SHARK", "label", "Shark"), Map.of("value", "LOBSTER", "label", "Lobster")), food.get("options"));

		Map<String, Object> colour = items.get(5);
		assertEquals("unsupported", colour.get("type"));
		assertFalse(colour.containsKey("value"));

		assertEquals("banking", items.get(0).get("section"));
		Map<String, Object> banking = ((List<Map<String, Object>>) described.get("sections")).get(0);
		assertEquals(true, banking.get("closedByDefault"));
	}

	@Test
	public void validatesEveryValueBeforeAnythingChanges()
	{
		Map<String, Object> config = new LinkedHashMap<>();
		config.put("useBank", false);
		config.put("eatAt", 20.0); // JSON numbers arrive as doubles
		config.put("delay", 2.5);
		config.put("food", "SHARK");
		config.put("note", "hi");
		assertEquals(Map.of("useBank", "false", "eatAt", "20", "delay", "2.5", "food", "SHARK", "note", "hi"), ScriptConfig.validate(descriptor, config));

		rejects("eatAt", 29.0, "Eat at: must be from 1 to 28");
		rejects("eatAt", 2.5, "Eat at: must be a whole number");
		rejects("useBank", "yes", "Use bank: must be true or false");
		rejects("delay", -1.0, "Delay: must be 0 or more");
		rejects("food", "TUNA", "Food: must be one of the listed options");
		rejects("note", "x".repeat(ScriptConfig.MAX_TEXT + 1), "Note: at most 1000 characters");
		rejects("colour", 1.0, "Colour: can only be changed in the client");
		rejects("discordWebhook", "https://x", "discordWebhook: not a setting you can change");
		rejects("bankPinCode", "1234", "bankPinCode: not a setting you can change");
		rejects("internal", 1.0, "internal: not a setting you can change");
		rejects("nope", 1.0, "nope: not a setting you can change");
	}

	private void rejects(String key, Object value, String message)
	{
		try
		{
			ScriptConfig.validate(descriptor, Map.of(key, value));
			fail("accepted " + key + "=" + value);
		}
		catch (IllegalArgumentException e)
		{
			assertEquals(message, e.getMessage());
		}
	}

	@Test
	public void savesOnlyValuesThatChanged()
	{
		when(configManager.getConfiguration("fisher", "useBank")).thenReturn("true");
		when(configManager.getConfiguration("fisher", "note")).thenReturn("old");
		Map<String, String> previous = ScriptConfig.apply(configManager, descriptor, Map.of("useBank", "true", "note", "new", "delay", "2.0"));
		assertEquals(2, previous.size());
		verify(configManager).setConfiguration("fisher", "note", "new");
		verify(configManager, never()).setConfiguration(eq("fisher"), eq("useBank"), anyString());

		// a failed start puts them back: old text restored, a setting that was unset is unset again
		ScriptConfig.restore(configManager, descriptor, previous);
		verify(configManager).setConfiguration("fisher", "note", "old");
		verify(configManager).unsetConfiguration("fisher", "delay");
	}

	@Test
	@SuppressWarnings("unchecked")
	public void numbersAreShownAsThePanelShowsThem()
	{
		when(configManager.getConfiguration(eq("fisher"), eq("eatAt"), any(java.lang.reflect.Type.class))).thenReturn(99);
		List<Map<String, Object>> items = (List<Map<String, Object>>) ScriptConfig.describe(configManager, descriptor).get("items");
		assertEquals(28, items.get(1).get("value")); // pulled into 1-28
		assertEquals(0d, items.get(2).get("value")); // unset double shows 0
	}

	@Test
	@SuppressWarnings("unchecked")
	public void aSettingInADroppedSectionIsLeftOut()
	{
		ConfigDescriptor noSections = new ConfigDescriptor(descriptor.getGroup(), List.of(), descriptor.getItems(), null);
		List<Map<String, Object>> items = (List<Map<String, Object>>) ScriptConfig.describe(configManager, noSections).get("items");
		assertFalse(items.stream().anyMatch(i -> "useBank".equals(i.get("key"))));
	}

	@Test
	public void sensitiveTextIsMatchedByKeyOrName()
	{
		assertTrue(ScriptConfig.shown(itemFor("note")));
		assertFalse(ScriptConfig.shown(itemFor("discordWebhook")));
		assertFalse(ScriptConfig.shown(itemFor("bankPinCode")));
	}

	private ConfigItemDescriptor itemFor(String key)
	{
		return descriptor.getItems().stream().filter(i -> i.getItem().keyName().equals(key)).findFirst().orElseThrow();
	}
}
