package net.runelite.client.plugins.microbot.queue;

import java.util.function.BooleanSupplier;
import net.runelite.client.plugins.Plugin;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class QueueReportTest {
    static class SomePlugin extends Plugin {
    }

    private final BooleanSupplier original = QueueReport.queueRunning;
    private final String cls = SomePlugin.class.getName();

    @After public void restore() {
        QueueReport.queueRunning = original;
        QueueReport.take(cls);
    }

    @Test public void doesNothingWithoutARunningQueue() {
        QueueReport.queueRunning = () -> false;
        QueueReport.finished(new SomePlugin());
        assertFalse(QueueReport.take(cls).isPresent());
    }

    @Test public void readOnceKeyedByClassName() {
        QueueReport.queueRunning = () -> true;
        QueueReport.cantContinue(new SomePlugin(), "Out of mithril bars");
        QueueReport.Report report = QueueReport.take(cls).orElseThrow();
        assertEquals(QueueReport.Kind.CANT_CONTINUE, report.kind);
        assertEquals("Out of mithril bars", report.reason);
        assertFalse("cleared once read", QueueReport.take(cls).isPresent());
        QueueReport.finished(new SomePlugin());
        assertEquals(QueueReport.Kind.FINISHED, QueueReport.take(cls).orElseThrow().kind);
        QueueReport.finished(null); // ignored
    }
}
