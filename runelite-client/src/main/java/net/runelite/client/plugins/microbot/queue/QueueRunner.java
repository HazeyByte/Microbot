package net.runelite.client.plugins.microbot.queue;

import net.runelite.api.Experience;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Skill;
import net.runelite.client.plugins.microbot.util.security.LoginOutcome;
import net.runelite.client.plugins.microbot.util.security.LoginStatus;

/**
 * Runs one recipe, one step at a time, on a 1 s {@link #tick()}. Never acts while the user's pause is on or the human
 * is playing (HOLDING). The journal is written before every side effect, so a relaunched client carries on from it.
 * The blocking login runs outside the lock, so {@link #status()} and {@link #control} never wait behind it.
 */
@Slf4j
public final class QueueRunner {
    static final long STALL_MS = 180_000;
    static final long COMBAT_WAIT_MS = 120_000;
    static final long LOGOUT_RETRY_MS = 15_000;
    static final long HOP_CONFIRM_MS = 30_000;
    static final int LOGIN_RETRIES = 3;
    static final int HOP_REFUSALS = 3;
    static final int DEFAULT_EXTEND_MINUTES = 30;
    static final long SAVE_PROGRESS_MS = 30_000;
    static final long NO_SCRIPT_MS = 30_000;

    // phases
    static final String BRIDGE = "BRIDGE", BRIDGE_LOGGING_IN = "BRIDGE_LOGGING_IN", BRIDGE_WAIT = "BRIDGE_WAIT";
    static final String STARTING = "STARTING", RUNNING = "RUNNING", STOPPING = "STOPPING";
    static final String LOGIN = "LOGIN", LOGGING_IN = "LOGGING_IN", LOGIN_WAIT = "LOGIN_WAIT";
    static final String LOGGING_OUT = "LOGGING_OUT", BREAK_LOGOUT = "BREAK_LOGOUT", WAITING = "WAITING";
    static final String HOPPING = "HOPPING", HOP_CONFIRM = "HOP_CONFIRM", REPEAT = "REPEAT";
    static final String WAITING_FOR_USER = "WAITING_FOR_USER";
    static final String FINISH = "FINISH", FINISH_LOGOUT = "FINISH_LOGOUT", FINISH_FALLBACK = "FINISH_FALLBACK", FINISH_QUIT = "FINISH_QUIT";

    private final QueuePorts ports;
    private final QueueJournal journal;
    private final String profile;
    private final Object lock = new Object();

    private JournalState s;
    private QueueState state = QueueState.IDLE;
    private String holdReason;
    private volatile QueueStatus published = new QueueStatus();

    // per-phase, not needed after a crash
    private long lastActive;
    private long phaseStartActive;
    private long lastLogoutAt = Long.MIN_VALUE;
    private long nextAttemptAt;
    private int attempts;
    private int refusals;
    private boolean seenActive;
    private boolean heartbeatSeen; // per phase: a restarted plugin starts over
    private long scriptGoneSince = -1;
    private long lastSavedActiveMs;

    public QueueRunner(QueuePorts ports, QueueJournal journal, String profile) {
        this.ports = ports;
        this.journal = journal;
        this.profile = profile;
    }

    // ---------------------------------------------------------------- lifecycle

    public String start(Recipe recipe) {
        synchronized (lock) {
            if (isLive()) {
                throw new IllegalStateException("A queue is already running");
            }
            RecipeValidator.normalize(recipe);
            s = new JournalState();
            s.runId = UUID.randomUUID().toString();
            s.profile = profile;
            s.recipe = recipe;
            s.state = QueueState.RUNNING.name();
            failureOutcome = null;
            Map<String, Boolean> handlers = ports.breakHandlersEnabled();
            handlers.forEach((cls, on) -> {
                if (Boolean.TRUE.equals(on)) {
                    s.breakHandlersBefore.put(cls, true);
                }
            });
            state = QueueState.RUNNING;
            resetPhase();
            events.clear();
            note("Started \"" + recipe.name + "\"", false);
            enterStep(0);
            persist();
            for (String cls : s.breakHandlersBefore.keySet()) {
                ports.setBreakHandlerEnabled(cls, false);
            }
            log.info("Queue \"{}\" started ({} steps)", recipe.name, recipe.steps.size());
            publish();
            return s.runId;
        }
    }

    /** Carries on a journal after a relaunch. Refuses a finished or failed run. */
    public boolean resume(JournalState journalState) {
        synchronized (lock) {
            if (isLive()) {
                throw new IllegalStateException("A queue is already running");
            }
            if (!resumable(journalState)) {
                return false;
            }
            s = journalState;
            String phase = s.phase;
            if (RUNNING.equals(phase) || STARTING.equals(phase) || BRIDGE_LOGGING_IN.equals(phase) || BRIDGE_WAIT.equals(phase)) {
                // the plugin died with the client, and a relaunched client is logged out: log in, then start it
                // again, keeping the step's time and baselines
                s.phase = BRIDGE;
            } else if (LOGGING_IN.equals(phase) || LOGIN_WAIT.equals(phase)) {
                s.phase = LOGIN;
            }
            // HOP_CONFIRM stays: a hop that was sent is watched for, not sent again
            state = QueueState.RUNNING;
            if (WAITING_FOR_USER.equals(s.phase)) {
                hold(s.waitReason);
            }
            if (s.pausedByQueue) {
                ports.setUserPause(true); // the pause lived in the old process: put it back before anything runs
            }
            resetPhase();
            persist();
            Map<String, Boolean> now = ports.breakHandlersEnabled();
            for (String cls : s.breakHandlersBefore.keySet()) {
                if (Boolean.TRUE.equals(now.get(cls))) {
                    ports.setBreakHandlerEnabled(cls, false);
                }
            }
            note("Carried on at step " + (s.stepIndex + 1) + " after the client restarted", false);
            log.info("Queue \"{}\" resumed at step {}", s.recipe.name, s.stepIndex + 1);
            publish();
            return true;
        }
    }

    /** A journal is resumed only when it is a live run whose recipe and position still make sense. */
    static boolean resumable(JournalState j) {
        if (j == null || j.recipe == null || j.phase == null || j.recipe.steps == null
            || QueueState.FAILED.name().equals(j.state) || QueueState.DONE.name().equals(j.state) || QueueState.STOPPED.name().equals(j.state)) {
            return false;
        }
        RecipeValidator.normalize(j.recipe);
        if (j.stepIndex < 0 || j.stepIndex > j.recipe.steps.size()) {
            return false;
        }
        // plugins were checked when the run started; here only the shape matters
        return RecipeValidator.problems(j.recipe, cls -> true).isEmpty();
    }

    /** At client start when no run is resumed: turn back on the break handlers a crashed queue had turned off. */
    public static void restoreFromJournalOnStartup(QueuePorts ports, Map<String, Boolean> breakHandlersBefore) {
        Map<String, Boolean> now = ports.breakHandlersEnabled();
        breakHandlersBefore.forEach((cls, was) -> {
            if (Boolean.TRUE.equals(was) && !Boolean.TRUE.equals(now.get(cls))) {
                ports.setBreakHandlerEnabled(cls, true);
            }
        });
    }

    private boolean isLive() {
        return s != null && (state == QueueState.RUNNING || state == QueueState.HOLDING);
    }

    // ---------------------------------------------------------------- tick

    public void tick() {
        Pending pending;
        String token;
        synchronized (lock) {
            if (!isLive()) {
                return;
            }
            long now = ports.activeMillis();
            if (counting()) {
                s.activeMsSoFar += Math.max(0, now - lastActive);
                if (s.activeMsSoFar - lastSavedActiveMs >= SAVE_PROGRESS_MS) {
                    persist(); // so a crash mid-step loses at most this much of its time
                }
            }
            lastActive = now;
            if (!free()) {
                publish();
                return;
            }
            pending = advanceAsFarAsPossible();
            token = token();
            publish();
        }
        if (pending == null) {
            return;
        }
        // blocking calls run outside the lock, so status, Pause and Stop never wait behind them
        if (pending.login != null) {
            LoginStatus result = ports.login(pending.login);
            synchronized (lock) {
                // a Skip or Stop that landed meanwhile has already moved the queue: this answer is stale
                if (isLive() && token.equals(token())) {
                    applyLogin(result);
                }
                publish();
            }
        } else {
            boolean sent = ports.hop(pending.hopTarget);
            synchronized (lock) {
                if (isLive() && token.equals(token()) && !sent) {
                    hopRefused();
                }
                publish();
            }
        }
    }

    /** A blocking call the tick makes after letting go of the lock. */
    private static final class Pending {
        final Step login;
        final int hopTarget;

        private Pending(Step login, int hopTarget) {
            this.login = login;
            this.hopTarget = hopTarget;
        }
    }

    private String token() {
        return s == null ? "" : s.runId + "/" + s.stepIndex + "/" + s.phase;
    }

    /** Runs phases until one waits, does a side effect that needs the next tick, or needs a blocking call. */
    private Pending advanceAsFarAsPossible() {
        for (int guard = 0; guard < 20 && isLive(); guard++) {
            if (!free()) {
                return null; // re-checked before every phase: the user may have taken over mid-tick
            }
            String phaseBefore = s.phase;
            int indexBefore = s.stepIndex;
            Pending call = stepOnce();
            if (call != null) {
                return call;
            }
            if (phaseBefore.equals(s.phase) && indexBefore == s.stepIndex) {
                return null;
            }
        }
        return null;
    }

    private boolean counting() {
        return RUNNING.equals(s.phase) || WAITING.equals(s.phase);
    }

    /** Free to act: not paused and the human isn't playing. Otherwise HOLDING with a reason. */
    private boolean free() {
        if (ports.paused()) {
            // only the pause goes in Activity: mouse holds come and go every few seconds
            if (!"Paused".equals(holdReason)) {
                note("Paused", false);
            }
            hold("Paused");
            return false;
        }
        if (WAITING_FOR_USER.equals(s.phase)) {
            // a plugin that merely stopped (a hot swap restarts it) is picked up again once it is active
            if (s.waitStopped && current().kind == Step.Kind.PLUGIN && ports.pluginActive(current().className)) {
                leaveWait(name(current()) + " is running again - carrying on", RUNNING);
                seenActive = true;
            } else {
                hold(s.waitReason);
                return false;
            }
        }
        if (ports.human()) {
            hold("You're playing - the queue is waiting");
            return false;
        }
        if ("Paused".equals(holdReason)) {
            note("Carrying on", false);
        }
        state = QueueState.RUNNING;
        holdReason = null;
        return true;
    }

    private void hold(String reason) {
        state = QueueState.HOLDING;
        holdReason = reason;
    }

    private Pending stepOnce() {
        if (s.stepIndex >= s.recipe.steps.size()) {
            return finishOnce();
        }
        Step step = current();
        long active = ports.activeMillis();
        switch (s.phase) {
            // ---- plugin
            case BRIDGE:
                if (ports.loggedIn()) {
                    setPhase(STARTING);
                    return null;
                }
                setPhase(BRIDGE_LOGGING_IN);
                return new Pending(bridgeLoginStep(), 0);
            case BRIDGE_WAIT:
            case LOGIN_WAIT:
                if (active >= nextAttemptAt) {
                    setPhase(BRIDGE_WAIT.equals(s.phase) ? BRIDGE : LOGIN);
                }
                return null;
            case STARTING:
                takeBaselines(step);
                setPhase(RUNNING);
                ports.takeReport(step.className); // a report from before this start must not end the step
                // the start confirms the plugin is active: one that finishes within a second is done, not "never started"
                seenActive = ports.startPlugin(step.className, step.config);
                if (!seenActive && ports.pluginActive(step.className)) {
                    // started by hand just before: leave it alone (the start refused, so the step's config was not applied)
                    seenActive = true;
                    note(name(step) + " was already running - using it", false);
                    log.info("{} was already running - using it, the step's settings were not applied", name(step));
                } else if (!seenActive) {
                    restartOnceOrWait(step, "Could not start " + name(step));
                }
                return null;
            case RUNNING:
                return pluginRunning(step);
            case STOPPING:
                ports.stopPlugin(step.className);
                if (s.stopRequested) {
                    stopped("Stopped by you");
                } else {
                    nextStep();
                }
                return null;
            // ---- login / logout / break / hop / repeat
            case LOGIN:
                setPhase(LOGGING_IN);
                return new Pending(step, 0);
            case LOGGING_OUT:
                if (ensureLoggedOut(step.waitOutOfCombat)) {
                    nextStep();
                }
                return null;
            case BREAK_LOGOUT:
                if (!step.offline || ensureLoggedOut(true)) {
                    setPhase(WAITING);
                }
                return null;
            case WAITING:
                if (s.activeMsSoFar >= minutes(rolled("step:" + s.stepIndex))) {
                    nextStep();
                }
                return null;
            case HOPPING:
                return hopping(step);
            case HOP_CONFIRM:
                if (ports.currentWorld() == hopTarget(step)) {
                    nextStep();
                } else if (active - phaseStartActive > HOP_CONFIRM_MS) {
                    hopRefused();
                }
                return null;
            case REPEAT:
                repeat(step);
                return null;
            default:
                return null;
        }
    }

    private Pending pluginRunning(Step step) {
        boolean active = ports.pluginActive(step.className);
        if (active) {
            seenActive = true;
        }
        if (seenActive && !active) {
            // a stop the queue didn't ask for (you turned it off, or it gave up): a goal reached or the plugin's own
            // "finished" moves on; anything else waits for you. Never a reason to log out.
            java.util.Optional<QueueReport.Report> report = ports.takeReport(step.className);
            boolean goalMet = goals(step).stream().anyMatch(g -> g.live && g.current >= g.target);
            if (goalMet) {
                note(name(step) + ": goal reached", false);
                log.info("{} stopped at its goal", name(step));
                nextStep();
            } else if (report.isPresent() && report.get().kind == QueueReport.Kind.FINISHED) {
                note(name(step) + ": finished", false);
                log.info("{} reported it is finished", name(step));
                nextStep();
            } else if (report.isPresent()) {
                waitForUser(name(step) + ": " + report.get().reason);
            } else {
                waitForUser(name(step) + " stopped");
                s.waitStopped = true; // only this wait lifts by itself; a reported reason or a failed restart waits for you
                persist();
            }
            return null;
        }
        if (!seenActive) {
            return null;
        }
        // a restarted plugin gets the full stall time before its old heartbeat counts against it
        if (ports.activeMillis() - phaseStartActive > STALL_MS && ports.pluginHadError(step.className)
            && ports.msSinceHeartbeat(step.className) > STALL_MS) {
            restartOnceOrWait(step, name(step) + " stopped responding");
            return null;
        }
        // the plugin stays enabled but a script that had a heartbeat has left the registry: done. A plugin that never
        // registered one (own threads) is never ended by this.
        long beat = ports.msSinceHeartbeat(step.className);
        if (beat != Long.MAX_VALUE) {
            heartbeatSeen = true;
            scriptGoneSince = -1;
        } else if (heartbeatSeen) {
            long now = ports.activeMillis();
            if (scriptGoneSince < 0) {
                scriptGoneSince = now;
            }
            if (now - scriptGoneSince >= NO_SCRIPT_MS) {
                note(name(step) + ": finished (no script running)", false);
                log.info("{}: no script running, treating the step as finished", name(step));
                nextStep();
                return null;
            }
        }
        if (goals(step).stream().anyMatch(g -> g.live && g.current >= g.target)) {
            note(name(step) + ": goal reached", false);
            log.info("{}: goal reached", name(step));
            setPhase(STOPPING);
        }
        return null;
    }

    private Pending hopping(Step step) {
        int target = hopTarget(step);
        if (ports.currentWorld() == target) {
            nextStep();
            return null;
        }
        setPhase(HOP_CONFIRM); // recorded as sent before it is sent: after a crash it is watched for, not repeated
        return new Pending(null, target);
    }

    private void hopRefused() {
        refusals++;
        if (refusals >= HOP_REFUSALS) {
            note("Hop to world " + hopTarget(current()) + " refused - skipped it", true);
            log.warn("Hop to world {} refused {} times - skipping the step", hopTarget(current()), refusals);
            nextStep();
        } else if (!HOPPING.equals(s.phase)) {
            setPhase(HOPPING);
        }
    }

    private int hopTarget(Step step) {
        String key = "hop:" + s.stepIndex;
        Long target = s.rolledMinutes.get(key);
        if (target == null) {
            target = (long) ports.chooseWorld(step.world, step.worldId);
            s.rolledMinutes.put(key, target);
            persist();
        }
        return target.intValue();
    }

    private void repeat(Step step) {
        int left = s.repeatLeft.getOrDefault(s.stepIndex, step.times);
        if (left > 0) {
            s.repeatLeft.put(s.stepIndex, left - 1);
            if (s.recipe.freshRandomEachRun) {
                for (int k = step.fromStep; k <= s.stepIndex; k++) {
                    clearRolls(k);
                }
            }
            enterStep(step.fromStep);
        } else {
            s.repeatLeft.remove(s.stepIndex);
            enterStep(s.stepIndex + 1);
        }
        persist();
    }

    private Pending finishOnce() {
        Finish.Kind kind = s.recipe.whenFinished.kind;
        switch (s.phase) {
            case FINISH:
                if (kind == Finish.Kind.STAY_IN) {
                    done();
                } else if (kind == Finish.Kind.FALLBACK_PLUGIN) {
                    setPhase(FINISH_FALLBACK);
                } else {
                    setPhase(FINISH_LOGOUT);
                }
                return null;
            case FINISH_FALLBACK:
                // recorded first, cleared after: a crash in between starts it on resume
                ports.startPlugin(s.recipe.whenFinished.fallbackClassName, null);
                done();
                return null;
            case FINISH_LOGOUT:
                if (ensureLoggedOut(true)) {
                    if (kind == Finish.Kind.CLOSE_CLIENT) {
                        setPhase(FINISH_QUIT);
                    } else {
                        done();
                    }
                }
                return null;
            case FINISH_QUIT:
                ports.quitClient();
                done();
                return null;
            default:
                setPhase(FINISH);
                return null;
        }
    }

    /** True once logged out. Waits out combat (max 2 min) and asks again every 15 s (in-game logout timer). */
    private boolean ensureLoggedOut(boolean waitOutOfCombat) {
        if (!ports.loggedIn()) {
            return true;
        }
        long active = ports.activeMillis();
        if (waitOutOfCombat && ports.inCombat() && active - phaseStartActive < COMBAT_WAIT_MS) {
            return false;
        }
        if (lastLogoutAt == Long.MIN_VALUE || active - lastLogoutAt >= LOGOUT_RETRY_MS) {
            lastLogoutAt = active;
            ports.logout();
        }
        return !ports.loggedIn();
    }

    private void applyLogin(LoginStatus result) {
        boolean bridge = BRIDGE_LOGGING_IN.equals(s.phase);
        LoginOutcome outcome = result.getOutcome();
        if (result.isReady()) {
            attempts = 0;
            if (bridge) {
                setPhase(STARTING);
            } else {
                nextStep();
            }
            return;
        }
        if (outcome == LoginOutcome.PAUSED || outcome == LoginOutcome.BUSY) {
            setPhase(bridge ? BRIDGE : LOGIN);
            return;
        }
        // needsPerson(), WORLD_NOT_ALLOWED and NO_PROFILE: retrying cannot help, so the run waits for the user
        if (!outcome.retryable()) {
            fail(result.getMessage(), outcome.name());
            return;
        }
        attempts++;
        if (attempts > LOGIN_RETRIES) {
            fail("Could not log in: " + result.getMessage(), outcome.name());
            return;
        }
        long delay = 60_000 + ports.random().nextInt(120_001);
        long cooldown = outcome == LoginOutcome.LOCKED_OUT ? ports.loginCooldownMs() : 0;
        nextAttemptAt = ports.activeMillis() + Math.max(delay, cooldown);
        note("Login failed (" + result.getMessage() + "), trying again", false);
        log.info("Login failed ({}), trying again in {}s", result.getMessage(), (nextAttemptAt - ports.activeMillis()) / 1000);
        setPhase(bridge ? BRIDGE_WAIT : LOGIN_WAIT);
    }

    private Step bridgeLoginStep() {
        Step bridge = new Step();
        bridge.kind = Step.Kind.LOGIN;
        bridge.world = Step.WorldChoice.PROFILE;
        return bridge;
    }

    // ---------------------------------------------------------------- transitions

    private void nextStep() {
        enterStep(s.stepIndex + 1);
        persist();
    }

    private void goToFinish() {
        enterStep(s.recipe.steps.size());
        persist();
    }

    /** Enters a step: its first phase, fresh time and baselines, its ranges rolled unless already rolled this run. */
    private void enterStep(int index) {
        if (index < s.recipe.steps.size()) {
            note("Step " + (index + 1) + ": " + label(s.recipe.steps.get(index)), false);
        }
        s.stepIndex = index;
        s.activeMsSoFar = 0;
        s.baselines.clear();
        s.restarts = 0;
        s.waitReason = null;
        s.waitStopped = false;
        resetPhase();
        if (index >= s.recipe.steps.size()) {
            s.phase = FINISH;
            return;
        }
        Step step = s.recipe.steps.get(index);
        switch (step.kind) {
            case PLUGIN:
                s.phase = BRIDGE;
                for (int j = 0; j < step.goals.size(); j++) {
                    Goal goal = step.goals.get(j);
                    if (goal.kind == Goal.Kind.TIME) {
                        roll("goal:" + index + ":" + j, goal.minMinutes, goal.maxMinutes);
                    }
                }
                break;
            case LOGIN:
                s.phase = LOGIN;
                break;
            case LOGOUT:
                s.phase = LOGGING_OUT;
                break;
            case BREAK:
                s.phase = BREAK_LOGOUT;
                roll("step:" + index, step.minMinutes, step.maxMinutes);
                break;
            case HOP:
                s.phase = HOPPING;
                break;
            default:
                s.phase = REPEAT;
                break;
        }
    }

    private void roll(String key, int min, int max) {
        s.rolledMinutes.computeIfAbsent(key, k -> (long) (min + ports.random().nextInt(max - min + 1)));
    }

    private void clearRolls(int index) {
        s.rolledMinutes.keySet().removeIf(k -> k.equals("step:" + index) || k.startsWith("goal:" + index + ":")
            || k.equals("hop:" + index));
    }

    private void setPhase(String phase) {
        s.phase = phase;
        long active = ports.activeMillis();
        phaseStartActive = active;
        persist();
    }

    private void resetPhase() {
        long active = ports.activeMillis();
        lastActive = active;
        phaseStartActive = active;
        lastLogoutAt = Long.MIN_VALUE;
        attempts = 0;
        refusals = 0;
        seenActive = false;
        heartbeatSeen = false;
        scriptGoneSince = -1;
    }

    private void takeBaselines(Step step) {
        for (Goal goal : step.goals) {
            // a level goal's bar is XP from here to the target level, so it needs the starting XP too
            if (goal.kind == Goal.Kind.XP_GAINED || goal.kind == Goal.Kind.SKILL_LEVEL) {
                String skill = skillName(goal.skill);
                s.baselines.computeIfAbsent("xp:" + skill, k -> ports.skillXp(skill));
            }
        }
    }

    /** The first stall or failed start in a step restarts the plugin; the second waits for you. */
    private void restartOnceOrWait(Step step, String problem) {
        // journal first, stop after: a crash in between must not hand the step a second restart
        if (s.restarts < 1) {
            s.restarts++;
            note(problem + " - restarting it", true);
            log.warn("{} - restarting it", problem);
            resetPhase();
            setPhase(BRIDGE);
        } else {
            waitForUser(problem);
        }
        ports.stopPlugin(step.className);
    }

    /** Holds, logged in and untouched, until Resume, Skip or Stop. Survives a crash. */
    private void waitForUser(String why) {
        s.waitReason = why + " - waiting for you";
        setPhase(WAITING_FOR_USER);
        hold(s.waitReason);
        note(s.waitReason, false);
        log.info("Queue: {}", s.waitReason);
        ports.tellPlayer("[Queue] " + s.waitReason + ". Resume, Skip or Stop in the Microbot panel.");
    }

    private void leaveWait(String text, String phase) {
        note(text, false);
        s.waitReason = null;
        s.waitStopped = false;
        resetPhase();
        setPhase(phase);
        state = QueueState.RUNNING;
        holdReason = null;
    }

    private void fail(String message, String outcome) {
        note("Failed: " + message, true);
        log.warn("Queue stopped: {}", message);
        Step step = s.stepIndex < s.recipe.steps.size() ? current() : null;
        String phase = s.phase;
        state = QueueState.FAILED;
        s.state = QueueState.FAILED.name();
        s.failure = message;
        failureOutcome = outcome;
        persist();
        if (step != null && step.kind == Step.Kind.PLUGIN && (RUNNING.equals(phase) || STARTING.equals(phase) || STOPPING.equals(phase))) {
            ports.stopPlugin(step.className);
        }
        // a failure leaves the account where it is: the user decides whether to log out
        restoreBreakHandlers();
        ports.tellPlayer("[Queue] Failed: " + message);
    }

    private String failureOutcome;

    /** Ends the run early, on purpose: no log out, no When finished, nothing more clicked. */
    private void stopped(String why) {
        state = QueueState.STOPPED;
        s.state = QueueState.STOPPED.name();
        s.failure = why;
        persist();
        restoreBreakHandlers();
        journal.clear(profile);
        note("Stopped: " + why, false);
        log.info("Queue \"{}\" stopped: {}", s.recipe.name, why);
    }

    private void done() {
        state = QueueState.DONE;
        s.state = QueueState.DONE.name();
        persist();
        restoreBreakHandlers();
        journal.clear(profile);
        note("Finished \"" + s.recipe.name + "\"", false);
        log.info("Queue \"{}\" finished", s.recipe.name);
    }

    private void restoreBreakHandlers() {
        restoreFromJournalOnStartup(ports, s.breakHandlersBefore);
    }

    private void persist() {
        lastSavedActiveMs = s.activeMsSoFar;
        journal.write(s);
    }

    // ---------------------------------------------------------------- controls

    /** pause | resume | skip | extend | stop. Unknown actions are ignored (the route validates them). */
    public void control(String action, Integer minutes) {
        synchronized (lock) {
            if (!isLive()) {
                return;
            }
            switch (action) {
                case "pause":
                    if (!ports.paused()) {
                        s.pausedByQueue = true;
                        persist();
                        ports.setUserPause(true);
                    }
                    break;
                case "resume":
                    if (s.pausedByQueue) {
                        s.pausedByQueue = false;
                        persist();
                        ports.setUserPause(false);
                    }
                    if (WAITING_FOR_USER.equals(s.phase)) {
                        // start the step's plugin again, keeping its time and goal baselines
                        leaveWait("Resumed " + label(current()), BRIDGE);
                    }
                    break;
                case "skip":
                    note("Skipped step " + (s.stepIndex + 1), false);
                    skip();
                    break;
                case "extend":
                    note("+" + (minutes == null ? DEFAULT_EXTEND_MINUTES : minutes) + " min on step " + (s.stepIndex + 1), false);
                    extend(minutes == null ? DEFAULT_EXTEND_MINUTES : minutes);
                    break;
                case "stop":
                    s.stopRequested = true;
                    if (pluginStepLive()) {
                        setPhase(STOPPING);
                    } else {
                        stopped("Stopped by you");
                    }
                    break;
                default:
                    break;
            }
            publish();
        }
    }

    private boolean pluginStepLive() {
        return s.stepIndex < s.recipe.steps.size() && current().kind == Step.Kind.PLUGIN
            // STOPPING too: the plugin is only stopped on the next tick, so a second Stop or Skip must not jump past it
            && (RUNNING.equals(s.phase) || STARTING.equals(s.phase) || STOPPING.equals(s.phase));
    }

    private void skip() {
        if (s.stepIndex >= s.recipe.steps.size()) {
            return;
        }
        if (pluginStepLive()) {
            setPhase(STOPPING);
        } else {
            nextStep();
        }
    }

    private void extend(int minutes) {
        if (s.stepIndex >= s.recipe.steps.size()) {
            return;
        }
        Step step = current();
        if (step.kind == Step.Kind.BREAK) {
            s.rolledMinutes.merge("step:" + s.stepIndex, (long) minutes, Long::sum);
        } else if (step.kind == Step.Kind.PLUGIN) {
            for (int j = 0; j < step.goals.size(); j++) {
                if (step.goals.get(j).kind == Goal.Kind.TIME) {
                    s.rolledMinutes.merge("goal:" + s.stepIndex + ":" + j, (long) minutes, Long::sum);
                }
            }
        }
        persist();
    }

    /** Replaces every step from {@code fromIndex} on; only steps after the current one can change. */
    public void replaceStepsAfterCurrent(int fromIndex, List<Step> steps) {
        synchronized (lock) {
            if (!isLive()) {
                throw new IllegalStateException("No queue is running");
            }
            List<Step> old = s.recipe.steps;
            if (fromIndex <= s.stepIndex || fromIndex > old.size()) {
                throw new IllegalArgumentException("Only steps after the current one can change");
            }
            List<Step> merged = new ArrayList<>(old.subList(0, fromIndex));
            merged.addAll(steps);
            s.repeatLeft.keySet().removeIf(k -> k >= fromIndex && !sameRepeat(k < old.size() ? old.get(k) : null,
                k < merged.size() ? merged.get(k) : null));
            for (int k = fromIndex; k < Math.max(old.size(), merged.size()); k++) {
                clearRolls(k);
            }
            s.recipe.steps = merged;
            persist();
            publish();
        }
    }

    private static boolean sameRepeat(Step a, Step b) {
        return a != null && b != null && a.kind == Step.Kind.REPEAT && b.kind == Step.Kind.REPEAT
            && a.fromStep == b.fromStep && a.times == b.times;
    }

    // ---------------------------------------------------------------- status

    public QueueStatus status() {
        return published;
    }

    /** The current run's journal (for the launcher's recovery and tests); null when idle. */
    public JournalState journalForTest() {
        synchronized (lock) {
            return s;
        }
    }

    /** A copy of the running recipe's steps and its when-finished, for validating a live edit; null when idle. */
    public Recipe recipeSnapshot() {
        synchronized (lock) {
            if (!isLive()) {
                return null;
            }
            Recipe copy = new Recipe();
            copy.id = s.recipe.id;
            copy.name = s.recipe.name;
            copy.steps = new ArrayList<>(s.recipe.steps);
            copy.whenFinished = s.recipe.whenFinished;
            copy.freshRandomEachRun = s.recipe.freshRandomEachRun;
            return copy;
        }
    }

    public boolean isRunning() {
        synchronized (lock) {
            return isLive();
        }
    }

    Integer repeatLeftForTest(int index) {
        synchronized (lock) {
            return s == null ? null : s.repeatLeft.get(index);
        }
    }

    private final java.util.ArrayDeque<QueueStatus.Event> events = new java.util.ArrayDeque<>();
    private static final int MAX_EVENTS = 30;

    private void note(String text, boolean problem) {
        QueueStatus.Event e = new QueueStatus.Event();
        e.at = ports.nowMillis();
        e.text = text;
        e.problem = problem;
        events.addLast(e);
        while (events.size() > MAX_EVENTS) {
            events.removeFirst();
        }
    }

    private void publish() {
        QueueStatus out = new QueueStatus();
        out.state = state;
        out.events = new ArrayList<>(events);
        out.holdReason = holdReason;
        if (s != null) {
            out.waitingForUser = isLive() && WAITING_FOR_USER.equals(s.phase);
            out.runId = s.runId;
            out.recipeName = s.recipe.name;
            out.stepIndex = s.stepIndex;
            out.stepCount = s.recipe.steps.size();
            out.phase = s.phase;
            out.rolledMinutes = new java.util.HashMap<>(s.rolledMinutes);
            out.failure = s.failure;
            out.failureOutcome = failureOutcome;
            if (s.stepIndex < s.recipe.steps.size()) {
                Step step = current();
                out.kind = step.kind;
                out.label = label(step);
                if (step.kind == Step.Kind.PLUGIN && (RUNNING.equals(s.phase) || STOPPING.equals(s.phase) || WAITING_FOR_USER.equals(s.phase))) {
                    out.goals = goals(step);
                    out.etaMs = timeGoalRemaining(step);
                } else if (step.kind == Step.Kind.BREAK && WAITING.equals(s.phase)) {
                    out.etaMs = Math.max(0, minutes(rolled("step:" + s.stepIndex)) - s.activeMsSoFar);
                }
            } else {
                out.label = s.stopRequested ? "Stopping" : "Finishing";
            }
        }
        published = out;
    }

    private Long timeGoalRemaining(Step step) {
        Long best = null;
        for (int j = 0; j < step.goals.size(); j++) {
            if (step.goals.get(j).kind == Goal.Kind.TIME) {
                long left = Math.max(0, minutes(rolled("goal:" + s.stepIndex + ":" + j)) - s.activeMsSoFar);
                best = best == null ? left : Math.min(best, left);
            }
        }
        return best;
    }

    private List<QueueStatus.GoalProgress> goals(Step step) {
        List<QueueStatus.GoalProgress> out = new ArrayList<>();
        for (int j = 0; j < step.goals.size(); j++) {
            Goal goal = step.goals.get(j);
            QueueStatus.GoalProgress p = new QueueStatus.GoalProgress();
            switch (goal.kind) {
                case SKILL_LEVEL: {
                    // progress in XP, not levels: 98 of 99 levels is ~1.2M XP short of done
                    String skill = skillName(goal.skill);
                    int level = ports.skillLevel(skill);
                    p.label = pretty(skill) + " " + level + " → " + goal.level;
                    long now = ports.skillXp(skill);
                    long goalXp = Experience.getXpForLevel(Math.max(1, Math.min(goal.level, Experience.MAX_REAL_LEVEL)));
                    // no baseline (an older journal) or 0 (read while logged out): count from the current level's start
                    Long base = s.baselines.get("xp:" + skill);
                    long from = base != null && base > 0 ? base : Experience.getXpForLevel(Math.max(1, Math.min(level, Experience.MAX_REAL_LEVEL)));
                    if (level >= goal.level || now >= goalXp) {
                        p.current = 1;
                        p.target = 1;
                    } else {
                        p.current = Math.max(0, now - from);
                        p.target = Math.max(1, goalXp - from);
                    }
                    break;
                }
                case XP_GAINED: {
                    String skill = skillName(goal.skill);
                    Long base = s.baselines.get("xp:" + skill);
                    p.label = "+" + goal.xp + " " + pretty(skill) + " XP";
                    p.current = base == null ? 0 : ports.skillXp(skill) - base;
                    p.target = goal.xp;
                    break;
                }
                case ITEM_COUNT: {
                    p.label = goal.count + " " + (goal.itemName == null ? "items" : goal.itemName);
                    long inventory = goal.where == Goal.Where.BANK ? 0 : ports.inventoryCount(goal.itemId);
                    long bank = 0;
                    if (goal.where != Goal.Where.INVENTORY) {
                        OptionalLong live = ports.liveBankCount(goal.itemId);
                        p.live = live.isPresent();
                        bank = live.orElse(0);
                    }
                    p.current = inventory + bank;
                    p.target = goal.count;
                    break;
                }
                default: {
                    long target = rolled("goal:" + s.stepIndex + ":" + j);
                    p.label = target + " min";
                    p.current = s.activeMsSoFar / 60_000.0;
                    p.target = target;
                    break;
                }
            }
            p.percent = p.target <= 0 ? 100 : (int) Math.min(100, Math.floor(p.current * 100 / p.target));
            out.add(p);
        }
        return out;
    }

    private long rolled(String key) {
        return s.rolledMinutes.getOrDefault(key, 0L);
    }

    private static long minutes(long m) {
        return m * 60_000L;
    }

    private Step current() {
        return s.recipe.steps.get(s.stepIndex);
    }

    private static String skillName(String skill) {
        Skill known = RecipeValidator.skill(skill);
        return known == null ? String.valueOf(skill) : known.name();
    }

    private static String pretty(String skill) {
        return skill.isEmpty() ? skill : skill.charAt(0) + skill.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    static String name(Step step) {
        if (step.displayName != null && !step.displayName.isBlank()) {
            return step.displayName;
        }
        String cls = String.valueOf(step.className);
        return cls.substring(cls.lastIndexOf('.') + 1);
    }

    static String label(Step step) {
        switch (step.kind) {
            case PLUGIN: return name(step);
            case LOGIN: return "Log in";
            case LOGOUT: return "Log out";
            case BREAK: return "Break";
            case HOP: return "Hop world";
            default: return "Repeat";
        }
    }
}
