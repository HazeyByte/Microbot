package net.runelite.client.plugins.microbot.queue;

import java.util.Optional;
import org.junit.Test;
import static org.junit.Assert.*;

public class QueueServiceTest {
    private static Optional<JournalState> journal(String runId, String state) {
        JournalState s = new JournalState();
        s.runId = runId;
        s.state = state;
        return Optional.of(s);
    }

    @Test public void resumeOnlyWithMatchingEnv() {
        assertEquals(QueueService.Startup.RESUME, QueueService.startup(journal("run-1", "RUNNING"), "run-1"));
        assertEquals("another run's id", QueueService.Startup.RESTORE, QueueService.startup(journal("run-1", "RUNNING"), "run-2"));
        assertEquals("started by hand, no env", QueueService.Startup.RESTORE, QueueService.startup(journal("run-1", "RUNNING"), null));
        assertEquals("failed runs never resume", QueueService.Startup.RESTORE, QueueService.startup(journal("run-1", "FAILED"), "run-1"));
        assertEquals(QueueService.Startup.NOTHING, QueueService.startup(Optional.empty(), "run-1"));
    }

    @Test public void startRefusedUntilStartupHasRun() {
        assertFalse(new QueueService(new FakePorts(), null, "Testacct#", null).ready());
    }
}
