package net.runelite.client.plugins.microbot.queue;

/** What the queue does after its last step. */
public class Finish {
    public enum Kind { LOG_OUT, STAY_IN, FALLBACK_PLUGIN, CLOSE_CLIENT }

    public Kind kind = Kind.LOG_OUT;
    public String fallbackClassName;

    public static Finish of(Kind kind) {
        Finish finish = new Finish();
        finish.kind = kind;
        return finish;
    }
}
