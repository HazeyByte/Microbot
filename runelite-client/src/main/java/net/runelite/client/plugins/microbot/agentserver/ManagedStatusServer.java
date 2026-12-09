package net.runelite.client.plugins.microbot.agentserver;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.microbot.alerts.ClientAlertReporter;
import net.runelite.client.plugins.microbot.agentserver.handler.AgentHandler;
import net.runelite.client.plugins.microbot.agentserver.handler.ClientHandler;
import net.runelite.client.plugins.microbot.agentserver.handler.ScreenshotHandler;
import net.runelite.client.plugins.microbot.clientmode.ClientModeManager;
import net.runelite.client.ui.DrawManager;

/**
 * What a launcher-started client offers its launcher: status, thumbnails and the few controls on {@code /client}.
 * The launcher passes this session's port and one-off token in the environment, and optionally a file to report
 * the port actually bound, since another program can take the launcher's port before this client starts. This is separate from the
 * Agent Server plugin, which keeps its own port, token and on/off setting: nothing here reads or writes them.
 */
@Slf4j
@Singleton
public class ManagedStatusServer
{
	public static final String ENV_PORT = "MICROBOT_AGENT_PORT";
	public static final String ENV_TOKEN = "MICROBOT_AGENT_TOKEN";
	public static final String ENV_PORT_FILE = "MICROBOT_AGENT_PORT_FILE";
	private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{32,128}");

	private final Client client;
	private final ConfigManager configManager;
	private final ClientModeManager clientModeManager;
	private final DrawManager drawManager;
	private final ClientAlertReporter clientAlertReporter;

	@Inject
	ManagedStatusServer(Client client, ConfigManager configManager, ClientModeManager clientModeManager, DrawManager drawManager,
		ClientAlertReporter clientAlertReporter)
	{
		this.client = client;
		this.configManager = configManager;
		this.clientModeManager = clientModeManager;
		this.drawManager = drawManager;
		this.clientAlertReporter = clientAlertReporter;
	}

	/** The launcher's port and token; null unless both are present and well-formed. */
	static Session session(String envPort, String envToken)
	{
		if (envPort == null || envToken == null || !TOKEN.matcher(envToken.trim()).matches())
		{
			return null;
		}
		try
		{
			int port = Integer.parseInt(envPort.trim());
			return port >= 1024 && port <= 65535 ? new Session(port, envToken.trim()) : null;
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}

	static final class Session
	{
		final int port;
		final String token;

		Session(int port, String token)
		{
			this.port = port;
			this.token = token;
		}
	}

	/**
	 * Binds the launcher's port. When something else holds it and the launcher gave a port file, binds any free
	 * port instead. With a port file, the port bound is written there so the launcher can find this client.
	 */
	static HttpServer bind(int port, Path portFile) throws IOException
	{
		HttpServer server;
		try
		{
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
		}
		catch (BindException e)
		{
			if (portFile == null)
			{
				throw e;
			}
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		}
		if (portFile != null)
		{
			try
			{
				// written whole then moved, so the launcher never reads half a number
				Path partial = portFile.resolveSibling(portFile.getFileName() + ".tmp");
				Files.write(partial, String.valueOf(server.getAddress().getPort()).getBytes(StandardCharsets.US_ASCII));
				Files.move(partial, portFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			catch (IOException e)
			{
				server.stop(0);
				throw e;
			}
		}
		return server;
	}

	/** Does nothing unless a launcher started this client. */
	public void start()
	{
		Session session = session(System.getenv(ENV_PORT), System.getenv(ENV_TOKEN));
		if (session == null)
		{
			return;
		}
		try
		{
			String portFile = System.getenv(ENV_PORT_FILE);
			HttpServer server = bind(session.port, portFile == null || portFile.trim().isEmpty() ? null : Paths.get(portFile.trim()));
			ExecutorService executor = Executors.newFixedThreadPool(2, runnable ->
			{
				Thread thread = new Thread(runnable, "ManagedStatus");
				thread.setDaemon(true);
				return thread;
			});
			server.setExecutor(executor);
			AgentHandler[] handlers = {
				new ClientHandler(AgentServerPlugin.createGson(), client, configManager, clientModeManager).seenByManager().withAlerts(clientAlertReporter::recentAlerts),
				new ScreenshotHandler(AgentServerPlugin.createGson(), client, drawManager)
			};
			for (AgentHandler handler : handlers)
			{
				server.createContext(handler.getPath(), handler.withToken(() -> session.token));
			}
			server.start();
			log.info("Launcher status server bound to 127.0.0.1:{}", server.getAddress().getPort());
		}
		catch (IOException e)
		{
			log.warn("Could not start the launcher status server on port {}: {}", session.port, e.getMessage());
		}
	}
}
