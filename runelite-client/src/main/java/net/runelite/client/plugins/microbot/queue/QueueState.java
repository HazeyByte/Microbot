package net.runelite.client.plugins.microbot.queue;

/** HOLDING: the user's pause is on or the human is playing, so the queue does nothing until that ends. */
/** STOPPED: ended early on purpose by the user's Stop; nothing more is done. HOLDING also covers waiting for the user. */
public enum QueueState { IDLE, RUNNING, HOLDING, FAILED, DONE, STOPPED }
