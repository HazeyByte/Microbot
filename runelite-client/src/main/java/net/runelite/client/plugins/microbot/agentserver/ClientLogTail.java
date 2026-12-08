package net.runelite.client.plugins.microbot.agentserver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.slf4j.LoggerFactory;

/**
 * This client's last log lines, for the launcher's "Open log". Every client on a PC writes the same client.log file,
 * so a file tail can't tell clients apart; this buffer holds only this process's lines.
 */
public final class ClientLogTail extends AppenderBase<ILoggingEvent> {
    public static final int MAX_LINES = 300;
    static final int DEFAULT_LINES = 200;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static volatile ClientLogTail installed;

    private final int capacity;
    private final Deque<String> lines = new ArrayDeque<>();

    ClientLogTail(int capacity) {
        this.capacity = capacity;
        setName("MICROBOT_LOG_TAIL");
    }

    /** Attaches one tail to the root logger; later calls reuse it. */
    public static synchronized ClientLogTail install() {
        if (installed == null) {
            ClientLogTail tail = new ClientLogTail(MAX_LINES);
            LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
            tail.setContext(context);
            tail.start();
            context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(tail);
            installed = tail;
        }
        return installed;
    }

    public static ClientLogTail get() {
        return installed;
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (!event.getLevel().isGreaterOrEqual(Level.INFO)) {
            return;
        }
        String logger = event.getLoggerName();
        String line = TIME.format(Instant.ofEpochMilli(event.getTimeStamp())) + " " + event.getLevel() + " "
            + logger.substring(logger.lastIndexOf('.') + 1) + " - " + event.getFormattedMessage();
        synchronized (lines) {
            lines.addLast(line.length() > 500 ? line.substring(0, 500) : line);
            while (lines.size() > capacity) {
                lines.removeFirst();
            }
        }
    }

    /** The newest {@code count} lines, oldest first. */
    public List<String> lines(int count) {
        int wanted = Math.max(1, Math.min(count, capacity));
        synchronized (lines) {
            List<String> all = new ArrayList<>(lines);
            return all.subList(Math.max(0, all.size() - wanted), all.size());
        }
    }

    /** The ?lines= query value: 1 to 300, 200 when missing or not a number. */
    public static int clampLines(String value) {
        if (value == null) {
            return DEFAULT_LINES;
        }
        try {
            return Math.max(1, Math.min(MAX_LINES, Integer.parseInt(value.trim())));
        } catch (NumberFormatException e) {
            return DEFAULT_LINES;
        }
    }
}
