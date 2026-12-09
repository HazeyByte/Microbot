package net.runelite.client.plugins.microbot.queue;

import java.io.File;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.RuneLite;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.alerts.ClientAlertReporter;

/**
 * The client's one queue runner, ticked every second on its own thread. At startup it either carries on the run the
 * launcher relaunched this client for ({@value #ENV_RESUME} = that run's id), or turns back on the break handlers a
 * crashed run had turned off and forgets that run.
 */
@Slf4j
public final class QueueService {
    public static final String ENV_RESUME = "MICROBOT_QUEUE_RESUME";
    static final long FIRST_TICK_DELAY_S = 5;

    private static volatile QueueService instance;

    enum Startup { RESUME, RESTORE, NOTHING }

    private final QueueRunner runner;
    private final QueuePorts ports;
    private final QueueJournal journal;
    private final String profile;
    private final String resumeRunId;
    private volatile boolean ready;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Microbot-Queue");
        thread.setDaemon(true);
        return thread;
    });

    QueueService(QueuePorts ports, QueueJournal journal, String profile, String resumeRunId) {
        this.ports = ports;
        this.journal = journal;
        this.profile = profile;
        this.resumeRunId = resumeRunId;
        this.runner = new QueueRunner(ports, journal, profile);
    }

    public static QueueService get() {
        return instance;
    }

    public QueueRunner runner() {
        return runner;
    }

    /** False until the startup check ran: a queue started before it could be mistaken for a crashed one. */
    public boolean ready() {
        return ready;
    }

    /** Starts the service for this client's profile. Safe to call again: the old one is stopped first. */
    public static synchronized QueueService start(QueuePorts ports, String profile, Function<String, String> env) {
        stop();
        QueueJournal journal = new QueueJournal(new File(RuneLite.RUNELITE_DIR, "microbot-queue").toPath());
        QueueService service = new QueueService(ports, journal, profile, env.apply(ENV_RESUME));
        // the first tick waits a moment: plugins and the login screen are still settling at client start
        service.executor.schedule(service::onStartup, FIRST_TICK_DELAY_S, TimeUnit.SECONDS);
        service.executor.scheduleWithFixedDelay(service::safeTick, FIRST_TICK_DELAY_S + 1, 1, TimeUnit.SECONDS);
        instance = service;
        return service;
    }

    public static synchronized void stop() {
        QueueService old = instance;
        instance = null;
        if (old != null) {
            old.executor.shutdownNow();
        }
    }

    static Startup startup(Optional<JournalState> journalState, String resumeRunId) {
        if (journalState.isEmpty()) {
            return Startup.NOTHING;
        }
        JournalState s = journalState.get();
        boolean live = QueueState.RUNNING.name().equals(s.state);
        return live && resumeRunId != null && resumeRunId.equals(s.runId) ? Startup.RESUME : Startup.RESTORE;
    }

    private void onStartup() {
        try {
            Optional<JournalState> saved = journal.read(profile);
            Startup decision = startup(saved, resumeRunId);
            if (decision == Startup.RESUME && runner.resume(saved.get())) {
                return;
            }
            switch (decision) {
                case RESUME: // refused (a broken journal): put things back like any other leftover run
                case RESTORE:
                    QueueRunner.restoreFromJournalOnStartup(ports, journal.readBreakHandlers(profile));
                    journal.clear(profile);
                    break;
                default:
                    Map<String, Boolean> unreadable = journal.readBreakHandlers(profile);
                    if (!unreadable.isEmpty()) {
                        QueueRunner.restoreFromJournalOnStartup(ports, unreadable);
                        journal.clear(profile);
                    }
                    break;
            }
        } catch (RuntimeException e) {
            log.warn("Queue startup check failed", e);
        } finally {
            ready = true;
        }
    }

    private void safeTick() {
        try {
            runner.tick();
        } catch (RuntimeException e) {
            // one bad tick must not end the ticking: the next one tries again
            log.warn("Queue tick failed", e);
        }
    }

    /** A recipe may name only installed Microbot plugins. */
    public static Predicate<String> installedPlugins() {
        return className -> {
            Plugin plugin = className == null ? null : Microbot.getPlugin(className);
            return plugin != null && ClientAlertReporter.isScript(plugin);
        };
    }
}
