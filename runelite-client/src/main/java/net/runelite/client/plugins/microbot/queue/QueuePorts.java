package net.runelite.client.plugins.microbot.queue;

import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import net.runelite.client.plugins.microbot.util.security.LoginStatus;

/** Everything the queue runner needs from the game, so the runner can be tested without a client. */
public interface QueuePorts {
    long nowMillis();

    /** Time that passed while the user's pause was off ({@code ScriptPauseController.activeTimeNanos}). */
    long activeMillis();

    boolean paused();

    boolean human();

    void setUserPause(boolean paused);

    /** Blocking: {@code LoginManager.loginUntilReady} for the step's world choice. */
    LoginStatus login(Step loginStep);

    /** How long Jagex's too-many-logins cooldown still runs; 0 when none. */
    default long loginCooldownMs() {
        return 0;
    }

    boolean loggedIn();

    boolean inCombat();

    void logout();

    /** True when the hop started; the runner still waits for {@link #currentWorld()}. */
    boolean hop(int world);

    int currentWorld();

    int chooseWorld(Step.WorldChoice choice, Integer worldId);

    boolean startPlugin(String className, Map<String, Object> config);

    boolean stopPlugin(String className);

    boolean pluginActive(String className);

    /** Milliseconds since any of the plugin's scripts last looped; {@link Long#MAX_VALUE} when it has no script registered (never looped, or shut down). */
    long msSinceHeartbeat(String className);

    boolean pluginHadError(String className);

    int skillLevel(String skill);

    long skillXp(String skill);

    long inventoryCount(int itemId);

    /** Count in a bank snapshot that is live in this client session; empty when the bank hasn't been seen since login. */
    OptionalLong liveBankCount(int itemId);

    /** Break handler plugin class → enabled. */
    Map<String, Boolean> breakHandlersEnabled();

    void setBreakHandlerEnabled(String className, boolean on);

    void quitClient();

    /** The plugin's {@link QueueReport}, read once and then cleared. */
    Optional<QueueReport.Report> takeReport(String className);

    /** One game chat line for the player. Never a dialog. */
    void tellPlayer(String message);

    Random random();
}
