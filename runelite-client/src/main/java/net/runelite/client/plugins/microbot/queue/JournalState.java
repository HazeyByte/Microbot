package net.runelite.client.plugins.microbot.queue;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Everything a crashed client needs to carry on a queue where it stopped. Written before every side effect. */
public class JournalState {
    public static final int VERSION = 1;

    public int version = VERSION;
    public String runId;
    public String profile;
    public Recipe recipe;
    public int stepIndex;
    public String phase;
    /** Repeat step index → repeats still to do. */
    public Map<Integer, Integer> repeatLeft = new HashMap<>();
    /** "step:<i>" / "goal:<i>:<j>" → minutes rolled for that range this run. */
    public Map<String, Long> rolledMinutes = new HashMap<>();
    /** Active (unpaused) time already spent in the current step. */
    public long activeMsSoFar;
    /** "xp:<SKILL>" / "item:<id>:<where>" → value at the start of the current step. */
    public Map<String, Long> baselines = new HashMap<>();
    /** Break handler plugin class → was it enabled when the queue started. */
    public Map<String, Boolean> breakHandlersBefore = new LinkedHashMap<>();
    public boolean pausedByQueue;
    /** Stop was asked for: finish by logging out, whatever the recipe's when-finished says. */
    public boolean stopRequested;
    /** Why the queue waits for the user (phase WAITING_FOR_USER). */
    public String waitReason;
    /** The wait is only because the plugin stopped: it lifts by itself once the plugin is active again. */
    public boolean waitStopped;
    /** Restarts after a stall or a failed start in the current step: the second problem waits for the user. */
    public int restarts;
    public String state;
    public String failure;
}
