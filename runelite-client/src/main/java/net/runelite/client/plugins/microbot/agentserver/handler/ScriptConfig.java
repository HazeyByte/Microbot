package net.runelite.client.plugins.microbot.agentserver.handler;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigDescriptor;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigItemDescriptor;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.ConfigSectionDescriptor;
import net.runelite.client.config.Range;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginManager;

/**
 * A script's settings for the launcher, read and written the way the Microbot settings panel does. Hidden settings are
 * skipped; secret ones, and text that looks like a password, PIN, token or webhook, are never shown or accepted.
 */
final class ScriptConfig
{
	static final int MAX_ITEMS = 300;
	static final int MAX_SECTIONS = 50;
	static final int MAX_TEXT = 1000;
	private static final Pattern SENSITIVE = Pattern.compile("webhook|password|passw|token|api.?key|secret|pin", Pattern.CASE_INSENSITIVE);

	private ScriptConfig()
	{
	}

	/** The plugin's settings description, or null when it has none. */
	static ConfigDescriptor descriptor(PluginManager pluginManager, ConfigManager configManager, Plugin plugin)
	{
		Config proxy = pluginManager.getPluginConfigProxy(plugin);
		if (proxy == null)
		{
			return null;
		}
		ConfigDescriptor descriptor = configManager.getConfigDescriptor(proxy);
		return descriptor == null || descriptor.getGroup() == null ? null : descriptor;
	}

	/** Shown and settable: not hidden, not secret, not sensitive text. Unsupported types are listed but not settable. */
	static boolean shown(ConfigItemDescriptor item)
	{
		ConfigItem config = item.getItem();
		if (config.hidden() || config.secret())
		{
			return false;
		}
		return item.getType() != String.class || !(SENSITIVE.matcher(config.keyName()).find() || SENSITIVE.matcher(config.name()).find());
	}

	static String kind(Type type)
	{
		if (type == boolean.class)
		{
			return "boolean";
		}
		if (type == int.class)
		{
			return "int";
		}
		if (type == double.class)
		{
			return "double";
		}
		if (type == String.class)
		{
			return "string";
		}
		if (type instanceof Class && ((Class<?>) type).isEnum())
		{
			return "enum";
		}
		return "unsupported";
	}

	static Map<String, Object> describe(ConfigManager configManager, ConfigDescriptor descriptor)
	{
		String group = descriptor.getGroup().value();
		List<Map<String, Object>> sections = new ArrayList<>();
		descriptor.getSections().stream()
			.sorted(Comparator.comparingInt(ConfigSectionDescriptor::position))
			.limit(MAX_SECTIONS)
			.forEach(section ->
			{
				Map<String, Object> entry = new LinkedHashMap<>();
				entry.put("key", section.getKey());
				entry.put("name", section.name());
				entry.put("position", section.position());
				entry.put("closedByDefault", section.getSection().closedByDefault());
				sections.add(entry);
			});

		java.util.Set<String> kept = new java.util.HashSet<>();
		sections.forEach(section -> kept.add((String) section.get("key")));
		List<Map<String, Object>> items = new ArrayList<>();
		descriptor.getItems().stream()
			.filter(ScriptConfig::shown)
			// a setting in a section past the cap would point at a section the launcher never got
			.filter(item -> item.getItem().section().isEmpty() || kept.contains(item.getItem().section()))
			.sorted(Comparator.comparingInt(item -> item.getItem().position()))
			.limit(MAX_ITEMS)
			.forEach(item -> items.add(describe(configManager, group, item)));

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("sections", sections);
		result.put("items", items);
		return result;
	}

	private static Map<String, Object> describe(ConfigManager configManager, String group, ConfigItemDescriptor item)
	{
		ConfigItem config = item.getItem();
		String kind = kind(item.getType());
		Map<String, Object> entry = new LinkedHashMap<>();
		entry.put("key", config.keyName());
		entry.put("name", config.name());
		entry.put("description", clip(config.description()));
		entry.put("section", config.section().isEmpty() ? null : config.section());
		entry.put("position", config.position());
		entry.put("type", kind);
		if (!"unsupported".equals(kind))
		{
			Object value = configManager.getConfiguration(group, config.keyName(), item.getType());
			// as the settings panel shows it: numbers default to 0, whole numbers pulled into their range
			if ("int".equals(kind))
			{
				value = Math.max(intMin(item), Math.min(intMax(item), value instanceof Integer ? (Integer) value : 0));
			}
			else if ("double".equals(kind) && !(value instanceof Double))
			{
				value = 0d;
			}
			entry.put("value", value instanceof Enum ? ((Enum<?>) value).name() : value instanceof String ? clip((String) value) : value);
		}
		if ("int".equals(kind))
		{
			entry.put("min", intMin(item));
			entry.put("max", intMax(item));
		}
		else if ("double".equals(kind))
		{
			entry.put("min", 0);
			entry.put("step", 0.1);
		}
		if (item.getUnits() != null)
		{
			entry.put("units", item.getUnits().value());
		}
		if ("enum".equals(kind))
		{
			List<Map<String, Object>> options = new ArrayList<>();
			for (Object constant : ((Class<?>) item.getType()).getEnumConstants())
			{
				Map<String, Object> option = new LinkedHashMap<>();
				option.put("value", ((Enum<?>) constant).name());
				option.put("label", constant.toString());
				options.add(option);
			}
			entry.put("options", options);
		}
		if (!config.warning().isEmpty())
		{
			entry.put("warning", clip(config.warning()));
		}
		return entry;
	}

	// Like the settings panel: whole numbers default to 0 and up when the setting gives no range.
	private static int intMin(ConfigItemDescriptor item)
	{
		Range range = item.getRange();
		return range == null ? 0 : range.min();
	}

	private static int intMax(ConfigItemDescriptor item)
	{
		Range range = item.getRange();
		return range == null ? Integer.MAX_VALUE : range.max();
	}

	/**
	 * Checks every value before anything changes. Returns the values as stored strings, keyed by setting key, or throws
	 * IllegalArgumentException with "&lt;setting name&gt;: &lt;why&gt;".
	 */
	static Map<String, String> validate(ConfigDescriptor descriptor, Map<String, Object> config)
	{
		Map<String, ConfigItemDescriptor> byKey = new LinkedHashMap<>();
		for (ConfigItemDescriptor item : descriptor.getItems())
		{
			byKey.put(item.getItem().keyName(), item);
		}
		Map<String, String> values = new LinkedHashMap<>();
		for (Map.Entry<String, Object> change : config.entrySet())
		{
			ConfigItemDescriptor item = byKey.get(change.getKey());
			if (item == null || !shown(item))
			{
				throw new IllegalArgumentException(change.getKey() + ": not a setting you can change");
			}
			values.put(change.getKey(), encode(item, change.getValue()));
		}
		return values;
	}

	private static String encode(ConfigItemDescriptor item, Object value)
	{
		String name = item.getItem().name();
		switch (kind(item.getType()))
		{
			case "boolean":
				if (!(value instanceof Boolean))
				{
					throw new IllegalArgumentException(name + ": must be true or false");
				}
				return value.toString();
			case "int":
			{
				if (!(value instanceof Number) || ((Number) value).doubleValue() != Math.rint(((Number) value).doubleValue()))
				{
					throw new IllegalArgumentException(name + ": must be a whole number");
				}
				double number = ((Number) value).doubleValue();
				if (number < intMin(item) || number > intMax(item))
				{
					throw new IllegalArgumentException(name + ": must be from " + intMin(item) + " to " + intMax(item));
				}
				return Long.toString((long) number);
			}
			case "double":
			{
				if (!(value instanceof Number) || !Double.isFinite(((Number) value).doubleValue()))
				{
					throw new IllegalArgumentException(name + ": must be a number");
				}
				double number = ((Number) value).doubleValue();
				if (number < 0)
				{
					throw new IllegalArgumentException(name + ": must be 0 or more");
				}
				return Double.toString(number);
			}
			case "enum":
				if (value instanceof String)
				{
					for (Object constant : ((Class<?>) item.getType()).getEnumConstants())
					{
						if (((Enum<?>) constant).name().equals(value))
						{
							return (String) value;
						}
					}
				}
				throw new IllegalArgumentException(name + ": must be one of the listed options");
			case "string":
				if (!(value instanceof String))
				{
					throw new IllegalArgumentException(name + ": must be text");
				}
				if (((String) value).length() > MAX_TEXT)
				{
					throw new IllegalArgumentException(name + ": at most " + MAX_TEXT + " characters");
				}
				return (String) value;
			default:
				throw new IllegalArgumentException(name + ": can only be changed in the client");
		}
	}

	/** Saves the values that differ; returns the old values of the ones it changed (null = was unset), for {@link #restore}. */
	static Map<String, String> apply(ConfigManager configManager, ConfigDescriptor descriptor, Map<String, String> values)
	{
		String group = descriptor.getGroup().value();
		Map<String, String> previous = new LinkedHashMap<>();
		for (Map.Entry<String, String> value : values.entrySet())
		{
			String old = configManager.getConfiguration(group, value.getKey());
			if (!Objects.equals(old, value.getValue()))
			{
				previous.put(value.getKey(), old);
				configManager.setConfiguration(group, value.getKey(), value.getValue());
			}
		}
		return previous;
	}

	static void restore(ConfigManager configManager, ConfigDescriptor descriptor, Map<String, String> previous)
	{
		String group = descriptor.getGroup().value();
		previous.forEach((key, old) ->
		{
			if (old == null)
			{
				configManager.unsetConfiguration(group, key);
			}
			else
			{
				configManager.setConfiguration(group, key, old);
			}
		});
	}

	private static String clip(String text)
	{
		return text == null || text.length() <= MAX_TEXT ? text : text.substring(0, MAX_TEXT);
	}
}
