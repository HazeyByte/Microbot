package net.runelite.client.plugins.microbot.clientmode;

import java.awt.Color;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.ui.ColorScheme;

/**
 * Shown where the game is while the client is Minimised: what the account is doing, refreshed once a second,
 * instead of a game picture that is no longer being drawn.
 */
final class ClientOverviewPanel extends JPanel
{
	private static final long STALE_TICK_MS = 5_000;

	private final ClientModeManager manager;
	private final JLabel account = value();
	private final JLabel world = value();
	private final JLabel running = value();
	private final JLabel status = value();
	private final JLabel health = value();
	private final Timer refresh = new Timer(1000, e -> refresh());

	ClientOverviewPanel(ClientModeManager manager)
	{
		this.manager = manager;
		setBackground(ColorScheme.DARK_GRAY_COLOR);
		setLayout(new GridBagLayout());

		GridBagConstraints c = new GridBagConstraints();
		c.gridx = 0;
		c.gridy = 0;
		c.gridwidth = 2;
		c.anchor = GridBagConstraints.WEST;
		c.insets = new Insets(0, 0, 4, 0);
		JLabel title = new JLabel("Minimised");
		title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
		title.setForeground(ColorScheme.BRAND_ORANGE);
		add(title, c);

		c.gridy++;
		c.insets = new Insets(0, 0, 16, 0);
		JLabel note = new JLabel("The game is not being drawn. Scripts and plugins are still running.");
		note.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		add(note, c);

		c.gridwidth = 1;
		row(c, "Account", account);
		row(c, "World", world);
		row(c, "Running", running);
		row(c, "Status", status);
		row(c, "Game", health);

		c.gridy++;
		c.gridx = 0;
		c.gridwidth = 2;
		c.insets = new Insets(20, 0, 0, 0);
		JButton resume = new JButton("Show the game");
		resume.addActionListener(e -> manager.requestMode(ClientMode.NORMAL));
		add(resume, c);

		refresh();
	}

	private void row(GridBagConstraints c, String name, JLabel value)
	{
		c.gridy++;
		c.gridx = 0;
		c.insets = new Insets(3, 0, 3, 24);
		JLabel label = new JLabel(name);
		label.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
		add(label, c);
		c.gridx = 1;
		c.insets = new Insets(3, 0, 3, 0);
		add(value, c);
	}

	private static JLabel value()
	{
		JLabel label = new JLabel("-");
		label.setForeground(ColorScheme.TEXT_COLOR);
		return label;
	}

	// the timer only runs while the panel is on screen
	@Override
	public void addNotify()
	{
		super.addNotify();
		refresh();
		refresh.start();
	}

	@Override
	public void removeNotify()
	{
		refresh.stop();
		super.removeNotify();
	}

	private void refresh()
	{
		boolean loggedIn = Microbot.isLoggedIn();
		String name = manager.playerName();
		account.setText(loggedIn && name != null ? name : "Not logged in");
		world.setText(loggedIn ? String.valueOf(manager.world()) : "-");

		List<Plugin> plugins = manager.runningPlugins();
		running.setText(plugins.isEmpty() ? "Nothing"
			: plugins.stream().map(ClientModeManager::displayName).collect(Collectors.joining(", ")));
		status.setText(Microbot.status == null ? "-" : Microbot.status);

		long tickAgeMs = manager.lastGameTickAgeMs();
		boolean stuck = loggedIn && (tickAgeMs < 0 || tickAgeMs >= STALE_TICK_MS);
		health.setText(!loggedIn ? "At the login screen" : stuck ? "No game tick for " + tickAgeMs / 1000 + " s" : "Ticking normally");
		health.setForeground(stuck ? ColorScheme.PROGRESS_ERROR_COLOR : loggedIn ? ColorScheme.PROGRESS_COMPLETE_COLOR : Color.LIGHT_GRAY);
	}
}
