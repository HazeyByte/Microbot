package net.runelite.client.plugins.microbot.util.bank;

import java.lang.reflect.Field;
import java.util.EnumSet;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.Client;
import net.runelite.api.ItemComposition;
import net.runelite.api.WorldType;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.microbot.Microbot;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2026-11-24, live: before the bank was opened, planning a ring of wealth withdrawal took 32 s. An id that is not in
 * the saved bank falls back to a search by name, and each of the 526 saved rows waited for the client thread 3 times.
 */
public class Rs2BankNameLookupHopsTest
{
	private static final int ROWS = 526;
	private final AtomicInteger hops = new AtomicInteger();
	private final AtomicBoolean onClientThread = new AtomicBoolean();
	private final Object[] previous = new Object[3];
	private static final String[] FIELDS = {"client", "configManager", "clientThread"};

	@Before
	public void savedBankNotOpenedYet() throws Exception
	{
		Client client = mock(Client.class);
		when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
		when(client.isClientThread()).thenAnswer(inv -> onClientThread.get());
		when(client.getItemDefinition(anyInt())).thenAnswer(inv ->
		{
			int id = inv.getArgument(0);
			ItemComposition composition = mock(ItemComposition.class);
			when(composition.getName()).thenReturn(id >= 90_000 ? "Ring of wealth (1)" : "Item " + id);
			when(composition.getLinkedNoteId()).thenReturn(-1);
			when(composition.getInventoryActions()).thenReturn(new String[5]);
			when(composition.getStringValue(anyInt())).thenReturn("");
			return composition;
		});
		ConfigManager config = mock(ConfigManager.class);
		when(config.getRSProfileKey()).thenReturn("profile-a");
		StringJoiner rows = new StringJoiner(",", "[", "]");
		for (int i = 0; i < ROWS; i++)
		{
			rows.add((1000 + i) + ",1," + i);
		}
		when(config.getRSProfileConfiguration("microbot", "bankitems")).thenReturn(rows.toString());
		when(config.getRSProfileConfiguration("microbot", "bankLastOpenedAt")).thenReturn("123456");
		ClientThread clientThread = mock(ClientThread.class);
		when(clientThread.runOnClientThreadOptional(any())).thenAnswer(inv ->
		{
			boolean nested = onClientThread.getAndSet(true);
			if (!nested)
			{
				hops.incrementAndGet();
			}
			try
			{
				return Optional.ofNullable(((Callable<?>) inv.getArgument(0)).call());
			}
			finally
			{
				onClientThread.set(nested);
			}
		});
		Object[] values = {client, config, clientThread};
		for (int i = 0; i < FIELDS.length; i++)
		{
			Field field = field(FIELDS[i]);
			previous[i] = field.get(null);
			field.set(null, values[i]);
		}
		Rs2Bank.invalidateBankMirrorCache(null);
		Rs2Bank.restoreBankMirrorCache();
	}

	@After
	public void restore() throws Exception
	{
		Rs2Bank.invalidateBankMirrorCache(null);
		for (int i = 0; i < FIELDS.length; i++)
		{
			field(FIELDS[i]).set(null, previous[i]);
		}
	}

	private static Field field(String name) throws Exception
	{
		Field field = Microbot.class.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	@Test
	public void anItemThatIsNotInTheBankDoesNotWaitOncePerRow()
	{
		assertEquals(0, Rs2Bank.count(90_001));
		assertTrue("client thread waits: " + hops.get(), hops.get() <= 3);

		hops.set(0);
		assertEquals(0, Rs2Bank.count(90_002));
		assertTrue("the names are kept: " + hops.get(), hops.get() <= 1);
	}

	@Test
	public void aNameSearchLoadsTheSavedRowsTogetherAndStillFindsThem()
	{
		assertEquals(1, Rs2Bank.count("Item 1400", true));
		assertEquals("Item 1500", Rs2Bank.getBankItem("item 1500", true).getName());
		assertEquals(1, hops.get());
	}

	@Test
	public void anIdInTheBankNeedsNoNames()
	{
		assertEquals(1, Rs2Bank.count(1200));
		assertEquals(0, hops.get());
	}
}
