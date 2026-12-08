package net.runelite.client.plugins.microbot.queue;

import java.lang.reflect.InvocationTargetException;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.IntSupplier;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.client.config.ConfigProfile;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.ScriptPauseController;
import net.runelite.client.plugins.microbot.agentserver.handler.AgentLogs;
import net.runelite.client.plugins.microbot.agentserver.handler.ScriptHeartbeatRegistry;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.input.InputArbiter;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.security.LoginManager;
import net.runelite.client.plugins.microbot.util.security.LoginLockout;
import net.runelite.client.plugins.microbot.util.security.LoginStatus;
import net.runelite.client.plugins.microbot.util.security.ProfileWorld;
import net.runelite.client.plugins.microbot.util.security.ProfileWorld.Membership;

/** The queue runner's view of the real client. Plugins start and stop on the Swing thread and wait for it. */
@Slf4j
public final class ClientQueuePorts implements QueuePorts {
    static final String BREAK_HANDLER = "net.runelite.client.plugins.microbot.breakhandler.BreakHandlerPlugin";
    static final String BREAK_HANDLER_V2 = "net.runelite.client.plugins.microbot.breakhandler.breakhandlerv2.BreakHandlerV2Plugin";
    static final Duration LOGIN_TIMEOUT = Duration.ofSeconds(90);

    private final Client client;
    /** {@code ClientHandler.startScript}: applies the recipe's settings and starts the plugin, with its checks. */
    private final BiFunction<String, Map<String, Object>, Map<String, Object>> starter;
    private final Random random = new Random();

    public ClientQueuePorts(Client client, BiFunction<String, Map<String, Object>, Map<String, Object>> starter) {
        this.client = client;
        this.starter = starter;
    }

    // ---- pure helpers (tested)

    /** Shortest time since any script in the plugin's package last looped. */
    static long msSinceHeartbeat(String pluginClassName, Map<String, Map<String, Object>> all) {
        String prefix = pluginClassName.substring(0, pluginClassName.lastIndexOf('.') + 1);
        long best = Long.MAX_VALUE;
        for (Map.Entry<String, Map<String, Object>> entry : all.entrySet()) {
            Object stalled = entry.getValue().get("stalledMs");
            if (entry.getKey().startsWith(prefix) && stalled instanceof Number) {
                best = Math.min(best, ((Number) stalled).longValue());
            }
        }
        return best;
    }

    /** The bank was opened after this login and a live snapshot arrived (not a snapshot restored from disk). */
    static boolean bankLive(long bankLastOpenedAt, Instant lastLogin, int liveEpoch) {
        return lastLogin != null && liveEpoch > 0 && bankLastOpenedAt > lastLogin.toEpochMilli();
    }

    /** -1 means the profile's own choice (LoginManager picks it). */
    static int chooseWorld(Step.WorldChoice choice, Integer worldId, Membership membership, IntSupplier randomMembers, IntSupplier randomF2p) {
        switch (choice) {
            case SPECIFIC:
                return worldId;
            case RANDOM_MEMBERS:
                return membership == Membership.F2P ? randomF2p.getAsInt() : randomMembers.getAsInt();
            case RANDOM_F2P:
                return randomF2p.getAsInt();
            default:
                return -1;
        }
    }

    // ---- ports

    @Override public long nowMillis() {
        return System.currentTimeMillis();
    }

    @Override public long activeMillis() {
        return ScriptPauseController.activeTimeNanos() / 1_000_000L;
    }

    @Override public boolean paused() {
        return ScriptPauseController.isPaused();
    }

    @Override public boolean human() {
        return InputArbiter.isHuman();
    }

    @Override public void setUserPause(boolean value) {
        ScriptPauseController.setPaused(value);
    }

    @Override public long loginCooldownMs() {
        return LoginLockout.getInstance().remainingMillis();
    }

    @Override public LoginStatus login(Step loginStep) {
        int world = loginStep.world == Step.WorldChoice.PROFILE ? -1 : chooseWorld(loginStep.world, loginStep.worldId);
        return LoginManager.loginUntilReady(world, LOGIN_TIMEOUT);
    }

    @Override public boolean loggedIn() {
        return client.getGameState() == GameState.LOGGED_IN;
    }

    @Override public boolean inCombat() {
        return Rs2Player.isInCombat();
    }

    @Override public void logout() {
        Rs2Player.logout();
    }

    @Override public boolean hop(int world) {
        return Microbot.hopToWorld(world);
    }

    @Override public int currentWorld() {
        return client.getWorld();
    }

    @Override public int chooseWorld(Step.WorldChoice choice, Integer worldId) {
        ConfigProfile profile = Microbot.getConfigManager() != null ? Microbot.getConfigManager().getProfile() : null;
        return chooseWorld(choice, worldId, ProfileWorld.membership(profile, System.currentTimeMillis()),
            () -> LoginManager.getRandomWorld(true), () -> LoginManager.getRandomWorld(false));
    }

    @Override public boolean startPlugin(String className, Map<String, Object> config) {
        Map<String, Object> result = starter.apply(className, config);
        if (!Boolean.TRUE.equals(result.get("success"))) {
            log.warn("Queue could not start {}: {}", className, result.get("error"));
            return false;
        }
        return true;
    }

    @Override public boolean stopPlugin(String className) {
        Plugin plugin = Microbot.getPlugin(className);
        if (plugin == null) {
            return false;
        }
        return onSwing(() -> Microbot.stopPlugin(plugin));
    }

    @Override public boolean pluginActive(String className) {
        Plugin plugin = Microbot.getPlugin(className);
        PluginManager manager = Microbot.getPluginManager();
        return plugin != null && manager != null && manager.isPluginActive(plugin);
    }

    @Override public long msSinceHeartbeat(String className) {
        return msSinceHeartbeat(className, ScriptHeartbeatRegistry.getAllHealth());
    }

    @Override public boolean pluginHadError(String className) {
        String prefix = className.substring(0, className.lastIndexOf('.') + 1);
        for (String script : ScriptHeartbeatRegistry.scriptNames()) {
            if (script.startsWith(prefix) && AgentLogs.lastErrorFor(script) != null) {
                return true;
            }
        }
        return AgentLogs.lastErrorFor(className) != null;
    }

    @Override public int skillLevel(String skill) {
        Skill s = RecipeValidator.skill(skill);
        return s == null ? 0 : Microbot.getClientThread().runOnClientThreadOptional(() -> client.getRealSkillLevel(s)).orElse(0);
    }

    @Override public long skillXp(String skill) {
        Skill s = RecipeValidator.skill(skill);
        return s == null ? 0 : Microbot.getClientThread().runOnClientThreadOptional(() -> (long) client.getSkillExperience(s)).orElse(0L);
    }

    @Override public long inventoryCount(int itemId) {
        return Rs2Inventory.itemQuantity(itemId);
    }

    @Override public OptionalLong liveBankCount(int itemId) {
        if (!bankLive(Rs2Bank.getBankLastOpenedAt(), LoginManager.getLastLoginTimestamp(), Rs2Bank.getBankLiveEpoch())) {
            return OptionalLong.empty();
        }
        List<Rs2ItemModel> items = Rs2Bank.bankItems();
        return OptionalLong.of(items.stream().filter(i -> i.getId() == itemId).mapToLong(Rs2ItemModel::getQuantity).sum());
    }

    @Override public Map<String, Boolean> breakHandlersEnabled() {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (String cls : new String[]{BREAK_HANDLER, BREAK_HANDLER_V2}) {
            if (Microbot.getPlugin(cls) != null) {
                out.put(cls, pluginActive(cls));
            }
        }
        return out;
    }

    @Override public void setBreakHandlerEnabled(String className, boolean on) {
        Plugin plugin = Microbot.getPlugin(className);
        if (plugin != null) {
            onSwing(() -> on ? Microbot.startPlugin(plugin) : Microbot.stopPlugin(plugin));
        }
    }

    @Override public void quitClient() {
        log.info("Queue finished: closing the client");
        // not on the runner thread: shutdown hooks stop the runner, which would wait on itself
        Thread exit = new Thread(() -> System.exit(0), "Microbot-QueueExit");
        exit.setDaemon(false);
        exit.start();
    }

    @Override public Optional<QueueReport.Report> takeReport(String className) {
        return QueueReport.take(className);
    }

    @Override public void tellPlayer(String message) {
        log.info(message);
        Microbot.getClientThread().invoke(() -> {
            if (client.getGameState() == GameState.LOGGED_IN) {
                client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", message, null);
            }
        });
    }

    @Override public Random random() {
        return random;
    }

    /** Runs a plugin toggle on the Swing thread and waits: off it, Microbot.start/stopPlugin return before the work. */
    private static boolean onSwing(java.util.function.BooleanSupplier action) {
        if (SwingUtilities.isEventDispatchThread()) {
            return action.getAsBoolean();
        }
        AtomicBoolean result = new AtomicBoolean();
        try {
            SwingUtilities.invokeAndWait(() -> result.set(action.getAsBoolean()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (InvocationTargetException e) {
            log.warn("Plugin toggle failed", e.getCause());
        }
        return result.get();
    }
}
