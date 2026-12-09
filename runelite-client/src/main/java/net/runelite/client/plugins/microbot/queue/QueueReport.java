package net.runelite.client.plugins.microbot.queue;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import net.runelite.client.plugins.Plugin;

/**
 * Lets a plugin tell the plugin queue why it stopped. Call it just before the plugin stops itself:
 * <pre>{@code QueueReport.finished(this);  // or: QueueReport.cantContinue(this, "Out of mithril bars"); }</pre>
 * <ul>
 * <li>{@link #finished} - the job is done: the queue moves on to its next step.</li>
 * <li>{@link #cantContinue} - the queue waits for the user, showing the reason.</li>
 * </ul>
 * A plugin that stops without reporting makes the queue wait for the user. When no queue is running, both calls do
 * nothing, so plugins can call them unconditionally.
 */
public final class QueueReport {
    public enum Kind { FINISHED, CANT_CONTINUE }

    public static final class Report {
        public final Kind kind;
        public final String reason;

        Report(Kind kind, String reason) {
            this.kind = kind;
            this.reason = reason;
        }
    }

    /** Plugin class name → its latest report, read once by the queue. */
    private static final Map<String, Report> REPORTS = new ConcurrentHashMap<>();

    static volatile BooleanSupplier queueRunning = () -> {
        QueueService service = QueueService.get();
        return service != null && service.runner().isRunning();
    };

    private QueueReport() {
    }

    /** The plugin's job is done: the queue moves on. */
    public static void finished(Plugin plugin) {
        put(plugin, new Report(Kind.FINISHED, null));
    }

    /** The plugin can't go on (out of supplies, wrong place...): the queue waits for the user with this reason. */
    public static void cantContinue(Plugin plugin, String reason) {
        put(plugin, new Report(Kind.CANT_CONTINUE, reason == null || reason.isBlank() ? "can't continue" : reason));
    }

    private static void put(Plugin plugin, Report report) {
        if (plugin != null && queueRunning.getAsBoolean()) {
            REPORTS.put(plugin.getClass().getName(), report);
        }
    }

    /** Reads and clears the plugin's report. */
    static Optional<Report> take(String className) {
        return className == null ? Optional.empty() : Optional.ofNullable(REPORTS.remove(className));
    }
}
