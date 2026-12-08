package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the page shows for a queue. A snapshot: never changed after it is published. */
public class QueueStatus {
    public QueueState state = QueueState.IDLE;
    public String runId;
    public String recipeName;
    public int stepIndex;
    public int stepCount;
    public Step.Kind kind;
    public String label;
    public String phase;
    public Map<String, Long> rolledMinutes = new HashMap<>();
    public List<GoalProgress> goals = new ArrayList<>();
    public Long etaMs;
    public String holdReason;
    /** The plugin stopped (or can't go on) and the queue waits for Resume, Skip or Stop; holdReason says why. */
    public boolean waitingForUser;
    public String failure;
    public String failureOutcome;
    /** What the run did, oldest first, at most 30: shown as the client's Activity on the web page. */
    public List<Event> events = new ArrayList<>();

    public static class Event {
        public long at;
        public String text;
        /** A failure worth flagging on the client's card. */
        public boolean problem;
    }

    public static class GoalProgress {
        public String label;
        public double current;
        public double target;
        public int percent;
        /** False for a bank goal while the bank hasn't been seen this session. */
        public boolean live = true;
    }
}
