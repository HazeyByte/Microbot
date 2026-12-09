package net.runelite.cache;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.runelite.cache.definitions.ObjectDefinition;
import net.runelite.cache.fs.Store;
import net.runelite.cache.region.Location;
import net.runelite.cache.region.Position;
import net.runelite.cache.region.Region;
import net.runelite.cache.region.RegionLoader;
import net.runelite.cache.util.XteaKeyManager;
import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;

/**
 * Dumps every wall the collision dump leaves open (doors, gates and other interactive walls): the
 * tile it stands on, which sides of that tile it closes, and its menu actions (- when it has none). The collision map is dumped with all of these open ({@link CollisionMapDumper}), so
 * this list is what tells a planner "this edge is only passable because a door is assumed open".
 *
 * <p>Same inputs as {@link CollisionMapDumper}: a cache directory and an XTEA key file
 * (archive.openrs2.org; rename "mapsquare" to "region" and "key" to "keys").</p>
 */
public class DoorDumper
{
	public static void main(String[] args) throws IOException, ParseException
	{
		Options options = new Options();
		options.addOption(Option.builder().longOpt("cachedir").hasArg().required().build());
		options.addOption(Option.builder().longOpt("xteapath").hasArg().required().build());
		options.addOption(Option.builder().longOpt("output").hasArg().required().build());
		CommandLine cmd = new DefaultParser().parse(options, args);

		XteaKeyManager keys = new XteaKeyManager();
		try (FileInputStream in = new FileInputStream(cmd.getOptionValue("xteapath")))
		{
			keys.loadKeys(in);
		}

		TreeSet<String> rows = new TreeSet<>();
		int regions = 0;
		try (Store store = new Store(new File(cmd.getOptionValue("cachedir"))))
		{
			store.load();
			ObjectManager objects = new ObjectManager(store);
			objects.load();
			RegionLoader regionLoader = new RegionLoader(store, keys);
			regionLoader.loadRegions();
			for (Region region : regionLoader.getRegions())
			{
				regions++;
				for (Location loc : region.getLocations())
				{
					rows(region, loc, objects, rows);
				}
			}
		}

		List<String> out = new ArrayList<>();
		out.add("# x\ty\tplane\tside\tobjectId\tname\tactions\ttype");
		// Sorted by plane, x, y, side: the sort key is a zero-padded prefix that is cut off again.
		out.addAll(rows.stream().map(r -> r.substring(r.indexOf('|') + 1)).collect(Collectors.toList()));
		File output = new File(cmd.getOptionValue("output"));
		if (output.getParentFile() != null)
		{
			output.getParentFile().mkdirs();
		}
		Files.write(output.toPath(), out, StandardCharsets.UTF_8);
		System.out.println("regions=" + regions + " doors=" + rows.size() + " -> " + output);
	}

	private static void rows(Region region, Location loc, ObjectManager objects, TreeSet<String> out)
	{
		ObjectDefinition object = objects.getObject(loc.getId());
		// Exactly the walls the collision dump leaves open: CollisionMapDumper lines 215-217 and 292-293.
		// interactType 0 = the wall does not block movement in game, so there is nothing to open.
		if (object == null || object.getWallOrDoor() == 0 || object.getMapSceneID() != -1
			|| object.getInteractType() == 0)
		{
			return;
		}
		String sides = sidesOf(loc.getType(), loc.getOrientation());
		if (sides.isEmpty())
		{
			return;
		}
		Position pos = loc.getPosition();
		// A bridge tile stores its objects one plane up; same rule as CollisionMapDumper.
		boolean bridge = (region.getTileSetting(1, pos.getX() - region.getBaseX(), pos.getY() - region.getBaseY()) & 2) != 0;
		int plane = pos.getZ() - (bridge ? 1 : 0);
		if (plane < 0)
		{
			return;
		}
		String actions = String.join(";", actions(object, objects));
		for (char side : sides.toCharArray())
		{
			String key = String.format("%d %05d %05d %c %06d", plane, pos.getX(), pos.getY(), side, loc.getId());
			out.add(key + "|" + pos.getX() + "\t" + pos.getY() + "\t" + plane + "\t" + side + "\t" + loc.getId()
				+ "\t" + object.getName() + "\t" + (actions.isEmpty() ? "-" : actions) + "\t" + loc.getType());
		}
	}

	/** The object's own menu actions plus those of the objects it can turn into (varbit-driven doors). */
	private static List<String> actions(ObjectDefinition object, ObjectManager objects)
	{
		TreeSet<String> actions = new TreeSet<>();
		addActions(object, actions);
		if (object.getConfigChangeDest() != null)
		{
			for (int id : object.getConfigChangeDest())
			{
				if (id >= 0)
				{
					addActions(objects.getObject(id), actions);
				}
			}
		}
		return new ArrayList<>(actions);
	}

	private static void addActions(ObjectDefinition object, TreeSet<String> actions)
	{
		if (object == null || object.getOps() == null)
		{
			return;
		}
		object.getOps().ops.stream().filter(Objects::nonNull).map(op -> op.text).filter(Objects::nonNull)
			.forEach(actions::add);
	}

	/**
	 * The sides of its tile a wall closes, as in {@link CollisionMapDumper}: a straight wall (type 0)
	 * one side, an L-shaped wall (type 2) that side and the next one clockwise, a diagonal wall
	 * (type 9) all four. Orientation 0 = west, 1 = north, 2 = east, 3 = south. Empty for anything else.
	 */
	static String sidesOf(int type, int orientation)
	{
		if (orientation < 0 || orientation > 3)
		{
			return "";
		}
		String clockwise = "WNES";
		switch (type)
		{
			case 0:
				return clockwise.substring(orientation, orientation + 1);
			case 2:
				return "" + clockwise.charAt(orientation) + clockwise.charAt((orientation + 1) % 4);
			case 9:
				return "NESW";
			default:
				return "";
		}
	}
}