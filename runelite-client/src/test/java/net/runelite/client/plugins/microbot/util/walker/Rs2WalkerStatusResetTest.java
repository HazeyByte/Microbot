package net.runelite.client.plugins.microbot.util.walker;

import java.lang.reflect.Field;
import java.util.concurrent.locks.ReentrantLock;
import net.runelite.client.plugins.microbot.Microbot;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class Rs2WalkerStatusResetTest
{
	private final String before = Microbot.status;

	@After
	public void tearDown()
	{
		Microbot.status = before;
	}

	@Test
	public void onlyTheOutermostWalkClearsTheStatus() throws Exception
	{
		Field field = Rs2Walker.class.getDeclaredField("walkerLock");
		field.setAccessible(true);
		ReentrantLock lock = (ReentrantLock) field.get(null);
		lock.lock();
		try
		{
			Microbot.status = "Travel Spirit tree";
			lock.lock();
			try
			{
				Rs2Walker.clearStatusIfOutermost();
				assertEquals("Travel Spirit tree", Microbot.status);
			}
			finally
			{
				lock.unlock();
			}
			Rs2Walker.clearStatusIfOutermost();
			assertEquals("IDLE", Microbot.status);
		}
		finally
		{
			lock.unlock();
		}
	}
}
