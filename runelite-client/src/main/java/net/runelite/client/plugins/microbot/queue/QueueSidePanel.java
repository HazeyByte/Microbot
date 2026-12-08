package net.runelite.client.plugins.microbot.queue;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.concurrent.CompletableFuture;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;

/**
 * The Queue section of the Microbot side panel: what the queue is doing, with Resume, Skip step and Stop.
 * Hidden until a queue has run this session. Starting and editing a queue stay on the website.
 */
public final class QueueSidePanel extends JPanel {
    private static final String WAIT_SUFFIX = " - waiting for you";

    private final JLabel title = new JLabel();
    private final JLabel step = new JLabel();
    private final JLabel state = new JLabel();
    private final JLabel goal = new JLabel();
    private final JButton resume = new JButton("Resume");
    private final JButton skip = new JButton("Skip step");
    private final JButton stop = new JButton("Stop");
    // only ticks while the panel is on screen (addNotify/removeNotify)
    private final Timer timer = new Timer(1000, e -> refresh());

    public QueueSidePanel() {
        super(new BorderLayout(0, 4));
        setBackground(ColorScheme.DARKER_GRAY_COLOR);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 2, 0, 0, ColorScheme.BRAND_ORANGE), new EmptyBorder(6, 8, 6, 6)));

        title.setFont(FontManager.getRunescapeBoldFont());
        title.setForeground(ColorScheme.TEXT_COLOR);
        for (JLabel label : new JLabel[]{step, state, goal}) {
            label.setFont(FontManager.getRunescapeSmallFont());
            label.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
        }
        JPanel lines = new JPanel(new GridLayout(0, 1, 0, 1));
        lines.setOpaque(false);
        lines.add(title);
        lines.add(step);
        lines.add(state);
        lines.add(goal);
        add(lines, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new GridLayout(1, 0, 4, 0));
        buttons.setOpaque(false);
        for (JButton button : new JButton[]{resume, skip, stop}) {
            button.setFont(FontManager.getRunescapeSmallFont());
            button.setFocusPainted(false);
            buttons.add(button);
        }
        add(buttons, BorderLayout.SOUTH);

        resume.addActionListener(e -> send("resume"));
        skip.addActionListener(e -> send("skip"));
        stop.addActionListener(e -> {
            int answer = JOptionPane.showConfirmDialog(this, "Stop the queue? The account stays where it is.",
                "Stop queue", JOptionPane.YES_NO_OPTION);
            if (answer == JOptionPane.YES_OPTION) {
                send("stop");
            }
        });
        setVisible(false);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        refresh();
        timer.start();
    }

    @Override
    public void removeNotify() {
        timer.stop();
        super.removeNotify();
    }

    private static QueueRunner runner() {
        QueueService service = QueueService.get();
        return service == null ? null : service.runner();
    }

    /** Same path as the HTTP route, off the Swing thread: control takes the runner's lock. */
    private void send(String action) {
        QueueRunner runner = runner();
        if (runner != null) {
            CompletableFuture.runAsync(() -> QueueRoutes.control(runner, action, null))
                .thenRun(() -> javax.swing.SwingUtilities.invokeLater(this::refresh));
        }
    }

    private void refresh() {
        QueueRunner runner = runner();
        QueueStatus s = runner == null ? null : runner.status();
        boolean show = s != null && s.runId != null;
        if (show != isVisible()) {
            setVisible(show);
            if (getParent() != null) {
                getParent().revalidate();
            }
        }
        if (!show) {
            return;
        }
        title.setText(s.recipeName);
        step.setText(s.stepIndex < s.stepCount
            ? "Step " + (s.stepIndex + 1) + " of " + s.stepCount + " · " + s.label : s.label);
        String text = stateText(s);
        state.setText(text);
        state.setToolTipText(text);
        int percent = s.goals.stream().mapToInt(g -> g.percent).max().orElse(-1);
        goal.setText(percent >= 0 ? "Goal: " + percent + "%" : "");
        goal.setVisible(percent >= 0);

        boolean live = s.state == QueueState.RUNNING || s.state == QueueState.HOLDING;
        resume.setVisible(live && (s.waitingForUser || "Paused".equals(s.holdReason)));
        skip.setVisible(live);
        stop.setVisible(live);
    }

    static String stateText(QueueStatus s) {
        switch (s.state) {
            case HOLDING:
                if (s.waitingForUser && !"Paused".equals(s.holdReason)) {
                    return "Waiting for you: " + String.valueOf(s.holdReason).replace(WAIT_SUFFIX, "");
                }
                return s.holdReason == null ? "Holding" : s.holdReason;
            case FAILED:
                return "Failed: " + s.failure;
            case STOPPED:
                return "Stopped";
            case DONE:
                return "Finished";
            case RUNNING:
                return "Running";
            default:
                return "";
        }
    }
}
