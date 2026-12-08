package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.function.Consumer;
import net.runelite.client.plugins.microbot.util.security.LoginOutcome;
import net.runelite.client.plugins.microbot.util.security.LoginStatus;

/** A scripted game for QueueRunner tests: every side effect is recorded, time only moves when the test says so. */
class FakePorts implements QueuePorts {
    long now = 1_000_000L;
    long active = 0L;
    boolean paused;
    boolean human;
    boolean loggedIn;
    boolean inCombat;
    int world = 301;
    final Map<String, Integer> levels = new HashMap<>();
    final Map<String, Long> xp = new HashMap<>();
    final Map<Integer, Long> inventory = new HashMap<>();
    final Map<Integer, Long> bank = new HashMap<>();
    boolean bankLive;
    final Map<String, Boolean> running = new HashMap<>();
    final Map<String, Long> heartbeatAge = new HashMap<>();
    final Map<String, Boolean> hadError = new HashMap<>();
    final Map<String, Boolean> breakHandlers = new LinkedHashMap<>();
    final Deque<LoginStatus> loginAnswers = new ArrayDeque<>();
    long loginCooldownMs;
    boolean hopSucceeds = true;
    boolean hopArrives = true;
    boolean startSucceeds = true;
    final Random random = new Random(42);
    /** Called on every side effect with its name, before it happens (journal-order tests hook in here). */
    Consumer<String> onSideEffect = name -> { };

    final List<String> calls = new ArrayList<>();
    final List<String> started = new ArrayList<>();
    final List<String> stopped = new ArrayList<>();
    int logins;
    int logouts;
    int hops;
    boolean quit;
    Boolean userPause;
    final Map<String, QueueReport.Report> reports = new HashMap<>();
    final List<String> told = new ArrayList<>();

    private void effect(String name) {
        onSideEffect.accept(name);
        calls.add(name);
    }

    void advance(long ms) {
        now += ms;
        if (!paused) {
            active += ms;
        }
    }

    @Override public long nowMillis() { return now; }
    @Override public long activeMillis() { return active; }
    @Override public boolean paused() { return paused; }
    @Override public boolean human() { return human; }

    @Override public void setUserPause(boolean value) {
        effect("pause:" + value);
        userPause = value;
        paused = value;
    }

    @Override public long loginCooldownMs() {
        return loginCooldownMs;
    }

    @Override public LoginStatus login(Step loginStep) {
        effect("login");
        logins++;
        LoginStatus answer = loginAnswers.isEmpty() ? new LoginStatus(LoginOutcome.READY, "ok", -1, -1, 0) : loginAnswers.poll();
        if (answer.isReady()) {
            loggedIn = true;
        }
        return answer;
    }

    @Override public boolean loggedIn() { return loggedIn; }
    @Override public boolean inCombat() { return inCombat; }

    @Override public void logout() {
        effect("logout");
        logouts++;
        if (!inCombat) {
            loggedIn = false;
        }
    }

    @Override public boolean hop(int target) {
        effect("hop:" + target);
        hops++;
        if (hopSucceeds && hopArrives) {
            world = target;
        }
        return hopSucceeds;
    }

    @Override public int currentWorld() { return world; }

    @Override public int chooseWorld(Step.WorldChoice choice, Integer worldId) {
        return choice == Step.WorldChoice.SPECIFIC ? worldId : choice == Step.WorldChoice.RANDOM_F2P ? 383 : 360;
    }

    @Override public boolean startPlugin(String className, Map<String, Object> config) {
        effect("start:" + className);
        started.add(className);
        if (startSucceeds) {
            running.put(className, true);
            heartbeatAge.put(className, 0L);
        }
        return startSucceeds;
    }

    @Override public boolean stopPlugin(String className) {
        effect("stop:" + className);
        stopped.add(className);
        return running.put(className, false) != null;
    }

    @Override public boolean pluginActive(String className) { return running.getOrDefault(className, false); }
    @Override public long msSinceHeartbeat(String className) { return heartbeatAge.getOrDefault(className, Long.MAX_VALUE); }
    @Override public boolean pluginHadError(String className) { return hadError.getOrDefault(className, false); }
    @Override public int skillLevel(String skill) { return levels.getOrDefault(skill, 1); }
    @Override public long skillXp(String skill) { return xp.getOrDefault(skill, 0L); }
    @Override public long inventoryCount(int itemId) { return inventory.getOrDefault(itemId, 0L); }
    @Override public OptionalLong liveBankCount(int itemId) { return bankLive ? OptionalLong.of(bank.getOrDefault(itemId, 0L)) : OptionalLong.empty(); }
    @Override public Map<String, Boolean> breakHandlersEnabled() { return new LinkedHashMap<>(breakHandlers); }

    @Override public void setBreakHandlerEnabled(String className, boolean on) {
        effect("breakhandler:" + className + "=" + on);
        breakHandlers.put(className, on);
    }

    @Override public void quitClient() {
        effect("quit");
        quit = true;
    }

    @Override public Random random() { return random; }

    @Override public Optional<QueueReport.Report> takeReport(String className) {
        return Optional.ofNullable(reports.remove(className));
    }

    @Override public void tellPlayer(String message) {
        told.add(message);
    }

    void report(QueueReport.Kind kind, String reason) {
        reports.put(RecipeValidatorTest.ANVIL, new QueueReport.Report(kind, reason));
    }
}
