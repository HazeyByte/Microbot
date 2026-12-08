package net.runelite.client.plugins.microbot.agentserver;

import com.sun.net.httpserver.HttpServer;
import java.net.BindException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

public class ManagedSessionTest
{
	private static final String TOKEN = "abcdefghijklmnopqrstuvwxyzABCDEF0123456789-_";

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	@Test
	public void bothValuesGiveTheLaunchersPortAndToken()
	{
		ManagedStatusServer.Session session = ManagedStatusServer.session(" 8123 ", TOKEN);
		assertEquals(8123, session.port);
		assertEquals(TOKEN, session.token);
	}

	@Test
	public void aMissingOrMalformedValueMeansNotManaged()
	{
		assertNull(ManagedStatusServer.session(null, TOKEN));
		assertNull(ManagedStatusServer.session("8123", null));
		assertNull(ManagedStatusServer.session("80", TOKEN));        // privileged port
		assertNull(ManagedStatusServer.session("70000", TOKEN));
		assertNull(ManagedStatusServer.session("port", TOKEN));
		assertNull(ManagedStatusServer.session("8123", "short"));
		assertNull(ManagedStatusServer.session("8123", TOKEN + " injected header"));
	}

	@Test
	public void aTakenPortFallsBackToAFreeOneAndReportsIt() throws Exception
	{
		Path portFile = folder.getRoot().toPath().resolve("agent.port");
		try (ServerSocket taken = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")))
		{
			HttpServer server = ManagedStatusServer.bind(taken.getLocalPort(), portFile);
			try
			{
				int bound = server.getAddress().getPort();
				assertNotEquals(taken.getLocalPort(), bound);
				assertEquals(String.valueOf(bound), new String(Files.readAllBytes(portFile), StandardCharsets.US_ASCII));
			}
			finally
			{
				server.stop(0);
			}
		}
	}

	@Test
	public void aFreePortIsKeptAndReported() throws Exception
	{
		Path portFile = folder.getRoot().toPath().resolve("agent.port");
		int port;
		try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")))
		{
			port = probe.getLocalPort();
		}
		HttpServer server = ManagedStatusServer.bind(port, portFile);
		try
		{
			assertEquals(port, server.getAddress().getPort());
			assertEquals(String.valueOf(port), new String(Files.readAllBytes(portFile), StandardCharsets.US_ASCII));
		}
		finally
		{
			server.stop(0);
		}
	}

	@Test(expected = BindException.class)
	public void withoutAPortFileATakenPortStillFails() throws Exception
	{
		try (ServerSocket taken = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")))
		{
			ManagedStatusServer.bind(taken.getLocalPort(), null);
		}
	}
}
