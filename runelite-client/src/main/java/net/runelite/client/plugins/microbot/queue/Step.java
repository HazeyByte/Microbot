package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One queue step. Only the fields of its {@link #kind} are used. */
public class Step {
    public enum Kind { PLUGIN, LOGIN, LOGOUT, BREAK, HOP, REPEAT }

    public enum WorldChoice { PROFILE, RANDOM_MEMBERS, RANDOM_F2P, SPECIFIC }

    public Kind kind;
    // PLUGIN
    public String className;
    public String displayName;
    public Map<String, Object> config;
    /** Whichever is met first ends the step; none means "until the plugin stops itself". */
    public List<Goal> goals = new ArrayList<>();
    // LOGIN, HOP
    public WorldChoice world = WorldChoice.PROFILE;
    public Integer worldId;
    public boolean avoidCrowded;
    // LOGOUT
    public boolean waitOutOfCombat = true;
    // BREAK
    public int minMinutes;
    public int maxMinutes;
    public boolean offline = true;
    // REPEAT
    public int fromStep;
    public int times;
}
