package net.runelite.client.plugins.microbot.agentserver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClientLogTailTest {
    private static LoggingEvent event(Level level, String message) {
        LoggerContext context = new LoggerContext();
        LoggingEvent event = new LoggingEvent("x", context.getLogger("net.runelite.Test"), level, message, null, null);
        event.setTimeStamp(0);
        return event;
    }

    @Test public void keepsLastLinesInOrder() {
        ClientLogTail tail = new ClientLogTail(3);
        for (int i = 1; i <= 5; i++) {
            tail.append(event(Level.INFO, "line " + i));
        }
        tail.append(event(Level.DEBUG, "debug is skipped"));
        List<String> lines = tail.lines(10);
        assertEquals(3, lines.size());
        assertTrue(lines.get(0).endsWith("line 3"));
        assertTrue(lines.get(2).endsWith("line 5"));
        assertTrue(lines.get(2).contains("INFO"));
    }

    @Test public void capsLinesParam() {
        ClientLogTail tail = new ClientLogTail(300);
        for (int i = 1; i <= 10; i++) {
            tail.append(event(Level.WARN, "w" + i));
        }
        assertEquals(2, tail.lines(2).size());
        assertTrue(tail.lines(2).get(1).endsWith("w10"));
        assertEquals(1, tail.lines(0).size());
        assertEquals(10, tail.lines(5000).size());
        assertEquals(200, ClientLogTail.clampLines(null));
        assertEquals(300, ClientLogTail.clampLines("9999"));
        assertEquals(200, ClientLogTail.clampLines("abc"));
    }
}
