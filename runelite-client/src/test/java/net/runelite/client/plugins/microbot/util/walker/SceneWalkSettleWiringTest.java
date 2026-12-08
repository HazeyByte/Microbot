package net.runelite.client.plugins.microbot.util.walker;

import java.util.Optional;
import java.util.concurrent.Callable;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.util.walker.geometry.SceneClickPolicy;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The settle wait must pass the player's tile, or a click that already finished waits the full 600ms. */
public class SceneWalkSettleWiringTest
{
	@Test
	public void theWaitAsksWithThePlayersTile()
	{
		LocalPoint tile = new LocalPoint(1344, 1344, WorldView.TOPLEVEL);
		Client client = mock(Client.class);
		Player player = mock(Player.class);
		when(player.getLocalLocation()).thenReturn(tile);
		when(client.getLocalPlayer()).thenReturn(player);
		ClientThread clientThread = mock(ClientThread.class);
		when(clientThread.runOnClientThreadOptional(any())).thenAnswer(call ->
			Optional.ofNullable(((Callable<?>) call.getArgument(0)).call()));

		try (MockedStatic<Microbot> microbot = Mockito.mockStatic(Microbot.class);
			 MockedStatic<Rs2WalkerMovement> movement = Mockito.mockStatic(Rs2WalkerMovement.class, invocation ->
				 "localPointForWorld".equals(invocation.getMethod().getName()) ? tile : invocation.callRealMethod());
			 MockedStatic<SceneClickPolicy> policy = Mockito.mockStatic(SceneClickPolicy.class, Mockito.CALLS_REAL_METHODS))
		{
			microbot.when(Microbot::getClient).thenReturn(client);
			microbot.when(Microbot::getClientThread).thenReturn(clientThread);

			Rs2WalkerMovement.awaitSceneWalkDestination(new WorldPoint(3210, 3210, 0), null);

			policy.verify(() -> SceneClickPolicy.isSettled(null, null, tile, tile));
		}
	}
}
