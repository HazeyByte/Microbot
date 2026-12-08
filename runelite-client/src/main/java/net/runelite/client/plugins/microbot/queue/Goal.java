package net.runelite.client.plugins.microbot.queue;

/** Ends a plugin step. Only the fields of its {@link #kind} are used. */
public class Goal {
    public enum Kind { SKILL_LEVEL, XP_GAINED, ITEM_COUNT, TIME }

    public enum Where { INVENTORY, BANK, BOTH }

    public Kind kind;
    public String skill;
    public int level;
    public long xp;
    public int itemId;
    public String itemName;
    public Where where = Where.INVENTORY;
    public long count;
    public int minMinutes;
    public int maxMinutes;
}
