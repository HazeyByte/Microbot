package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayList;
import java.util.List;

/** A saved queue: steps run in order, then the when-finished action. Plain fields so Gson reads and writes it as-is. */
public class Recipe {
    public String id;
    public String name;
    public List<Step> steps = new ArrayList<>();
    public Finish whenFinished = Finish.of(Finish.Kind.LOG_OUT);
    /** Roll random ranges again on every repeat; off keeps the first rolls for the whole run. */
    public boolean freshRandomEachRun = true;
}
