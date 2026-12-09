package net.runelite.client.plugins.microbot.util.walker;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import net.runelite.client.callback.ClientThread;
import net.runelite.api.Client;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.api.widgets.Widget;
import net.runelite.client.plugins.microbot.shortestpath.Transport;
import net.runelite.client.plugins.microbot.shortestpath.TransportType;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

/**
 * Review 2026-11-11: with the north destination locked, the missed label fell through to the menu
 * openers, and "Travel" matched "Row to the barge and travel to the Digsite": the walker rowed the
 * player to the mainland. A rowboat with no single matching option must click nothing.
 */
public class RowboatDestinationSelectionTest
{
	private static final WorldPoint CAMP = new WorldPoint(3724, 3807, 0);

	private static Transport rowboat(String label)
	{
		return new Transport(CAMP, new WorldPoint(3734, 3893, 0), label, TransportType.BOAT, true,
			"Travel", "Rowboat", 30914, 4);
	}

	private static List<Widget> options(String... texts)
	{
		return List.of(texts).stream().map(text ->
		{
			Widget widget = mock(Widget.class);
			when(widget.getText()).thenReturn(text);
			return widget;
		}).collect(Collectors.toList());
	}

	private static boolean select(Transport transport, List<Widget> menu, MockedStatic<Rs2Dialogue> dialogue)
	{
		dialogue.when(Rs2Dialogue::hasSelectAnOption).thenReturn(true);
		dialogue.when(Rs2Dialogue::getDialogueOptions).thenReturn(menu);
		// sleepUntil asks whether it is on the client thread; option texts are read through it.
		ClientThread clientThread = mock(ClientThread.class);
		when(clientThread.runOnClientThreadOptional(Mockito.any())).thenAnswer(call ->
			Optional.ofNullable(((Callable<?>) call.getArgument(0)).call()));
		try (MockedStatic<Microbot> microbot = Mockito.mockStatic(Microbot.class))
		{
			microbot.when(Microbot::getClient).thenReturn(mock(Client.class));
			microbot.when(Microbot::getClientThread).thenReturn(clientThread);
			return Rs2WalkerTransports.selectTerminalTravelDialogueDestination(transport,
				Rs2TerminalTravelMode.DIALOGUE_DESTINATION, null, -1);
		}
	}

	@Test
	public void aLockedDestinationClicksNothing()
	{
		try (MockedStatic<Rs2Dialogue> dialogue = Mockito.mockStatic(Rs2Dialogue.class);
			 MockedStatic<Rs2Player> player = Mockito.mockStatic(Rs2Player.class))
		{
			player.when(Rs2Player::getWorldLocation).thenReturn(CAMP);

			assertFalse(select(rowboat("Row to the north of the island"),
				options("Row to the barge", "Row to the barge and travel to the Digsite", "Cancel"), dialogue));

			dialogue.verify(() -> Rs2Dialogue.clickOption(anyString()), never());
			dialogue.verify(() -> Rs2Dialogue.clickOption(anyString(), anyBoolean()), never());
			dialogue.verify(() -> Rs2Dialogue.keyPressForDialogueOption(anyInt()), never());
		}
	}

	@Test
	public void theOneMatchingOptionIsChosen()
	{
		try (MockedStatic<Rs2Dialogue> dialogue = Mockito.mockStatic(Rs2Dialogue.class);
			 MockedStatic<Rs2Player> player = Mockito.mockStatic(Rs2Player.class))
		{
			player.when(Rs2Player::getWorldLocation).thenReturn(CAMP);
			dialogue.when(() -> Rs2Dialogue.keyPressForDialogueOption(2)).thenReturn(true);

			assertTrue(select(rowboat("Row to the north of the island"),
				options("Row to the barge", "Row to the north of the island",
					"Row to the barge and travel to the Digsite", "Row out to sea, north of the island", "Cancel"),
				dialogue));

			dialogue.verify(() -> Rs2Dialogue.keyPressForDialogueOption(2));
		}
	}
}
