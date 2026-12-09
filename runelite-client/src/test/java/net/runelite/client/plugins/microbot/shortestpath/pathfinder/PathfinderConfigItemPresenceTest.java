package net.runelite.client.plugins.microbot.shortestpath.pathfinder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.TransportType;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.inventory.Rs2RunePouch;
import net.runelite.client.plugins.microbot.util.inventory.RunePouchType;
import net.runelite.client.plugins.microbot.util.magic.Runes;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The stale-route check compares these. A rune spent or an item moved must not replan the walk; a
 * transport item withdrawn or used up must.
 */
public class PathfinderConfigItemPresenceTest
{
	private static final int RING_OF_WEALTH_5 = 11980;
	private static final int RING_OF_WEALTH_4 = 11982;
	private static final int RING_OF_WEALTH_UNCHARGED = 2572;
	private static final int LAW_RUNE = 563;
	private static final int LOBSTER = 379;
	private static final int RUNE_POUCH = RunePouchType.values()[0].getItemId();
	private static final Set<Integer> RELEVANT = Set.of(RING_OF_WEALTH_5, RING_OF_WEALTH_4, LAW_RUNE);
	private static final Set<Integer> RELEVANT_WITH_TABLET = Set.of(LAW_RUNE, 8007);
	private static final Map<Integer, Integer> NO_ALTERNATIVES = Collections.emptyMap();

	private static int[] canonical(Set<Integer> relevant, Map<Integer, Integer> alternatives, int... held)
	{
		return PathfinderConfig.canonicalItemIds(held, relevant, alternatives);
	}

	private static int fingerprint(int... held)
	{
		return Arrays.hashCode(canonical(RELEVANT, NO_ALTERNATIVES, held));
	}

	@Test
	public void spendingARuneOrMovingAnItemKeepsTheSameFingerprint()
	{
		// Item ids only: a stack of 30 laws and a stack of 29 laws are the same id.
		assertEquals(fingerprint(LAW_RUNE, LOBSTER), fingerprint(LOBSTER, LAW_RUNE, LAW_RUNE));
	}

	@Test
	public void withdrawingATransportItemChangesTheFingerprint()
	{
		assertNotEquals(fingerprint(LAW_RUNE), fingerprint(LAW_RUNE, RING_OF_WEALTH_5));
	}

	@Test
	public void runningOutOfATransportItemChangesTheFingerprint()
	{
		assertNotEquals(fingerprint(LAW_RUNE, LOBSTER), fingerprint(LOBSTER));
	}

	@Test
	public void swappingForItemsWithTheSameIdSumChangesTheFingerprint()
	{
		// Fire + law (554 + 563) and water + chaos (555 + 562) both sum to 1117; a set's hashCode is that sum.
		Set<Integer> runes = Set.of(554, 555, 562, 563);
		assertNotEquals(new PathfinderConfig.ItemStamp(canonical(runes, NO_ALTERNATIVES, 554, 563), false).getFingerprint(),
				new PathfinderConfig.ItemStamp(canonical(runes, NO_ALTERNATIVES, 555, 562), false).getFingerprint());
	}

	@Test
	public void itemsNoTransportUsesAreIgnored()
	{
		assertEquals(fingerprint(LAW_RUNE), fingerprint(LAW_RUNE, LOBSTER));
	}

	/** The Ring of wealth row as the legacy "Item IDs" parser stores it: one single-id group per charge. */
	private static Transport ringOfWealthRow()
	{
		Set<Set<Integer>> legacyGroups = new LinkedHashSet<>();
		legacyGroups.add(Set.of(RING_OF_WEALTH_5));
		legacyGroups.add(Set.of(RING_OF_WEALTH_4));
		return new Transport(new WorldPoint(3164, 3478, 0), "Ring of wealth: Grand Exchange",
				TransportType.TELEPORTATION_ITEM, true, 30, legacyGroups);
	}

	@Test
	public void usingAChargeOfJewelleryKeepsTheSameFingerprint()
	{
		// Teleporting turns a Ring of wealth (5) into a (4): same transport, so no replan.
		Map<Integer, Integer> alternatives = PathfinderConfig.interchangeableItemIds(
				PathfinderConfig.transportItemRequirementGroups(ringOfWealthRow()), Set.of());

		assertArrayEquals(canonical(RELEVANT, alternatives, RING_OF_WEALTH_5), canonical(RELEVANT, alternatives, RING_OF_WEALTH_4));
	}

	@Test
	public void usingTheLastChargeOfJewelleryChangesTheFingerprint()
	{
		Set<Integer> relevant = Set.of(RING_OF_WEALTH_5, RING_OF_WEALTH_4, RING_OF_WEALTH_UNCHARGED);
		Map<Integer, Integer> alternatives = PathfinderConfig.interchangeableItemIds(
				PathfinderConfig.transportItemRequirementGroups(ringOfWealthRow()), Set.of());

		assertNotEquals(Arrays.toString(canonical(relevant, alternatives, RING_OF_WEALTH_4)),
				Arrays.toString(canonical(relevant, alternatives, RING_OF_WEALTH_UNCHARGED)));
	}

	@Test
	public void everyShippedRingOfWealthChargeIsOneItem()
	{
		// Review 2026-11-15: checked against the real catalog, not a hand-built group.
		List<Set<Integer>> groups = new ArrayList<>();
		for (Set<Transport> atOrigin : Transport.loadAllFromResources().values())
		{
			for (Transport transport : atOrigin)
			{
				groups.addAll(PathfinderConfig.transportItemRequirementGroups(transport));
			}
		}
		Map<Integer, Integer> alternatives = PathfinderConfig.interchangeableItemIds(groups, Set.of(LAW_RUNE));
		int[] ringOfWealthCharges = {11988, 11986, 11984, 11982, 11980, 20790, 20789, 20788, 20787, 20786};
		Set<Integer> relevant = Set.of(11988, 11986, 11984, 11982, 11980, 20790, 20789, 20788, 20787, 20786);

		int[] fullyCharged = canonical(relevant, alternatives, ringOfWealthCharges[0]);
		for (int charge : ringOfWealthCharges)
		{
			assertArrayEquals("Ring of wealth id " + charge, fullyCharged, canonical(relevant, alternatives, charge));
		}
	}

	@Test
	public void itemsAreOnlyMergedWhenEveryRequirementTreatsThemAlike()
	{
		// CodeRabbit 2026-11-15: with {20, 30} and {30}, item 30 also unlocks the second transport,
		// so withdrawing it next to 20 must change the fingerprint.
		Map<Integer, Integer> alternatives = PathfinderConfig.interchangeableItemIds(
				List.of(Set.of(20, 30), Set.of(30)), Set.of());
		Set<Integer> relevant = Set.of(20, 30);

		assertNotEquals(Arrays.toString(canonical(relevant, alternatives, 20)),
				Arrays.toString(canonical(relevant, alternatives, 20, 30)));
	}

	@Test
	public void anItemThatAlsoCountsOnItsOwnIsNeverMerged()
	{
		// A law rune in an OR group with a tablet still matters to spells on its own.
		Map<Integer, Integer> alternatives = PathfinderConfig.interchangeableItemIds(
				List.of(Set.of(LAW_RUNE, 8007)), Set.of(LAW_RUNE));

		assertNotEquals(Arrays.toString(canonical(RELEVANT_WITH_TABLET, alternatives, 8007)),
				Arrays.toString(canonical(RELEVANT_WITH_TABLET, alternatives, LAW_RUNE)));
	}

	@Test
	public void wearingTheRingInsteadOfCarryingItKeepsTheSameIds()
	{
		try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class);
			 MockedStatic<Rs2Equipment> equipment = Mockito.mockStatic(Rs2Equipment.class);
			 MockedStatic<Rs2RunePouch> pouch = Mockito.mockStatic(Rs2RunePouch.class))
		{
			inventory.when(Rs2Inventory::items).thenAnswer(inv -> Stream.of(item(RING_OF_WEALTH_5)));
			equipment.when(Rs2Equipment::all).thenAnswer(inv -> Stream.empty());
			int[] carried = canonical(RELEVANT, NO_ALTERNATIVES, PathfinderConfig.rawHeldItemIds(false));

			inventory.when(Rs2Inventory::items).thenAnswer(inv -> Stream.empty());
			equipment.when(Rs2Equipment::all).thenAnswer(inv -> Stream.of(item(RING_OF_WEALTH_5)));
			int[] worn = canonical(RELEVANT, NO_ALTERNATIVES, PathfinderConfig.rawHeldItemIds(false));

			assertArrayEquals(carried, worn);
			assertArrayEquals(new int[]{RING_OF_WEALTH_5}, worn);
		}
	}

	@Test
	public void lawRunesInACarriedRunePouchCountAsHeld()
	{
		try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class);
			 MockedStatic<Rs2Equipment> equipment = Mockito.mockStatic(Rs2Equipment.class);
			 MockedStatic<Rs2RunePouch> pouch = Mockito.mockStatic(Rs2RunePouch.class))
		{
			inventory.when(Rs2Inventory::items).thenAnswer(inv -> Stream.of(item(RUNE_POUCH)));
			equipment.when(Rs2Equipment::all).thenAnswer(inv -> Stream.empty());
			pouch.when(Rs2RunePouch::getRunes).thenReturn(Map.of(Runes.LAW, 12));

			assertArrayEquals(new int[]{LAW_RUNE}, canonical(RELEVANT, NO_ALTERNATIVES, PathfinderConfig.rawHeldItemIds(false)));
			// One inventory read per snapshot: hasRunePouch() would read it a second time.
			inventory.verify(Rs2Inventory::items, Mockito.times(1));
		}
	}

	@Test
	public void aBankedRunePouchCountsAsEmpty()
	{
		// The pouch varbits keep their values after the pouch is deposited; Rs2Magic ignores them then too.
		try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class);
			 MockedStatic<Rs2Equipment> equipment = Mockito.mockStatic(Rs2Equipment.class);
			 MockedStatic<Rs2RunePouch> pouch = Mockito.mockStatic(Rs2RunePouch.class))
		{
			inventory.when(Rs2Inventory::items).thenAnswer(inv -> Stream.empty());
			equipment.when(Rs2Equipment::all).thenAnswer(inv -> Stream.empty());
			pouch.when(Rs2RunePouch::getRunes).thenReturn(Map.of(Runes.LAW, 12));

			assertArrayEquals(new int[0], canonical(RELEVANT, NO_ALTERNATIVES, PathfinderConfig.rawHeldItemIds(false)));
		}
	}

	@Test
	public void aPouchReadRacingALoginUpdateCountsAsEmpty()
	{
		// fullUpdate() clears and refills the slot list on the client thread; a read in between can NPE.
		try (MockedStatic<Rs2Inventory> inventory = Mockito.mockStatic(Rs2Inventory.class);
			 MockedStatic<Rs2Equipment> equipment = Mockito.mockStatic(Rs2Equipment.class);
			 MockedStatic<Rs2RunePouch> pouch = Mockito.mockStatic(Rs2RunePouch.class))
		{
			inventory.when(Rs2Inventory::items).thenAnswer(inv -> Stream.of(item(RUNE_POUCH)));
			equipment.when(Rs2Equipment::all).thenAnswer(inv -> Stream.empty());
			pouch.when(Rs2RunePouch::getRunes).thenThrow(new NullPointerException("slot cleared mid-read"));

			assertArrayEquals(new int[0], canonical(RELEVANT, NO_ALTERNATIVES, PathfinderConfig.rawHeldItemIds(false)));
		}
	}

	@Test
	public void stampCarriesItsIdsBankSettingAndFingerprintTogether()
	{
		PathfinderConfig.ItemStamp stamp = new PathfinderConfig.ItemStamp(new int[]{LAW_RUNE, RING_OF_WEALTH_5}, true);

		assertTrue(stamp.isWithBankItems());
		assertEquals(Arrays.hashCode(new int[]{LAW_RUNE, RING_OF_WEALTH_5}), stamp.getFingerprint());
		assertTrue(stamp.contains(RING_OF_WEALTH_5));
		assertEquals(false, stamp.contains(LOBSTER));
	}

	@Test
	public void elementalStavesAndTomesCountForSpellTeleports()
	{
		// Review 2026-11-15: Rs2Magic.getRunes counts an equipped staff or tome as unlimited runes, so
		// equipping a staff of air can make Varrock Teleport usable; the stamp and the cache key must see it.
		Set<Integer> relevant = new java.util.HashSet<>();
		PathfinderConfig.addSpellRuneItemIds(relevant);

		assertTrue(relevant.contains(net.runelite.api.gameval.ItemID.STAFF_OF_AIR));
		assertTrue(relevant.contains(net.runelite.api.gameval.ItemID.TOME_OF_FIRE));
	}

	@SuppressWarnings({"deprecation", "removal"})
	@Test
	public void newRestrictionsRebuildTheItemFilterAndChargeMap() throws Exception
	{
		// CodeRabbit 2026-11-15: a restriction needing only Ring of wealth (4) splits it from (5); the
		// charge map built before it must not keep folding them together.
		PathfinderConfig config = new PathfinderConfig(null, new java.util.HashMap<>(), Collections.emptyList(), null, null);
		java.lang.reflect.Field initialized = PathfinderConfig.class.getDeclaredField("transportRelevantItemIdsInitialized");
		initialized.setAccessible(true);
		initialized.setBoolean(config, true);

		config.setRestrictedTiles();

		assertEquals(false, initialized.getBoolean(config));
	}

	@Test
	public void aRouteTakesTheStampOfTheRefreshItsOwnThreadRan() throws Exception
	{
		// Review 2026-11-15: two refreshes skip the pathfinder mutex (map click, login). A route built
		// after this thread's refresh must not pick up a newer stamp another thread wrote meanwhile.
		PathfinderConfig config = new PathfinderConfig(null, new java.util.HashMap<>(), Collections.emptyList(), null, null);
		PathfinderConfig.ItemStamp mine = new PathfinderConfig.ItemStamp(new int[]{LAW_RUNE}, false);
		PathfinderConfig.ItemStamp theirs = new PathfinderConfig.ItemStamp(new int[]{LAW_RUNE, RING_OF_WEALTH_5}, false);
		PathfinderConfig.ItemStamp[] seenByUntouchedThread = new PathfinderConfig.ItemStamp[1];

		config.publishItemStamp(mine);
		Thread other = new Thread(() -> config.publishItemStamp(theirs));
		other.start();
		other.join();
		Thread untouched = new Thread(() -> seenByUntouchedThread[0] = config.getLastItemStamp());
		untouched.start();
		untouched.join();

		assertEquals(mine.getFingerprint(), config.getLastItemStamp().getFingerprint());
		assertEquals("a thread that never refreshed sees the latest", theirs.getFingerprint(), seenByUntouchedThread[0].getFingerprint());
	}

	@Test
	public void itemsAreSnapshottedBeforeTheFirstItemDependentDecision() throws IOException
	{
		// CodeRabbit 2026-11-15: refreshTransports decides fairy rings and the cache key from items. The
		// stamp must come from a snapshot taken before both, and must not be read again later, or a
		// withdrawal landing mid-refresh stamps the route newer than the transports it was built from.
		String body = methodBody("private void refreshTransports(WorldPoint target, boolean inCombat)");
		int snapshot = body.indexOf("rawHeldItemIds(");
		assertTrue("refreshTransports must snapshot held items", snapshot >= 0);
		assertTrue("before the fairy-ring staff check", snapshot < body.indexOf("useFairyRings ="));
		assertTrue("before the transport cache key", snapshot < body.indexOf("computeTransportRefreshCacheKeyHash("));
		assertEquals("one snapshot per refresh", snapshot, body.lastIndexOf("rawHeldItemIds("));
		assertTrue("the stamp is built from that snapshot", body.contains("canonicalItemIds(heldAtStart"));
	}

	private static String methodBody(String signature) throws IOException
	{
		Path current = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
		while (current != null && !Files.isDirectory(current.resolve("runelite-client/src/main/java")))
		{
			current = current.getParent();
		}
		assertTrue("runelite-client source root not found from " + System.getProperty("user.dir"), current != null);
		Path file = current.resolve("runelite-client/src/main/java/net/runelite/client/plugins/microbot/shortestpath/pathfinder/PathfinderConfig.java");
		String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
		int start = source.indexOf(signature);
		assertTrue("signature not found, update this test: " + signature, start >= 0);
		int depth = 0;
		for (int i = source.indexOf('{', start); i < source.length(); i++)
		{
			char c = source.charAt(i);
			if (c == '{')
			{
				depth++;
			}
			else if (c == '}' && --depth == 0)
			{
				return source.substring(start, i + 1);
			}
		}
		throw new AssertionError("unterminated " + signature);
	}

	private static Rs2ItemModel item(int id)
	{
		Rs2ItemModel item = mock(Rs2ItemModel.class);
		when(item.getId()).thenReturn(id);
		when(item.getQuantity()).thenReturn(1);
		return item;
	}
}
