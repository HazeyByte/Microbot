package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayList;
import java.util.List;
import net.runelite.client.plugins.microbot.util.security.LoginOutcome;
import net.runelite.client.plugins.microbot.util.security.LoginStatus;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static net.runelite.client.plugins.microbot.queue.RecipeValidatorTest.*;
import static org.junit.Assert.*;

public class QueueRunnerTest {
    static final String V2 = "net.runelite.client.plugins.microbot.breakhandler.breakhandlerv2.BreakHandlerV2Plugin";
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    FakePorts game;
    QueueJournal journal;
    QueueRunner runner;

    @Before public void setUp() {
        game = new FakePorts();
        journal = new QueueJournal(folder.getRoot().toPath());
        runner = new QueueRunner(game, journal, "Testacct#");
    }

    /** One tick per simulated second. */
    void run(long ms) {
        for (long t = 0; t < ms; t += 1000) {
            runner.tick();
            game.advance(1000);
        }
        runner.tick();
    }

    static Step logout() {
        Step s = new Step();
        s.kind = Step.Kind.LOGOUT;
        return s;
    }

    static Step hop(int world) {
        Step s = new Step();
        s.kind = Step.Kind.HOP;
        s.world = Step.WorldChoice.SPECIFIC;
        s.worldId = world;
        return s;
    }

    static Goal xpGained(String skill, long xp) {
        Goal g = new Goal();
        g.kind = Goal.Kind.XP_GAINED;
        g.skill = skill;
        g.xp = xp;
        return g;
    }

    static Goal items(int id, long count, Goal.Where where) {
        Goal g = new Goal();
        g.kind = Goal.Kind.ITEM_COUNT;
        g.itemId = id;
        g.count = count;
        g.where = where;
        return g;
    }

    static Recipe stayIn(Recipe r) {
        r.whenFinished = Finish.of(Finish.Kind.STAY_IN);
        return r;
    }

    QueueStatus status() {
        return runner.status();
    }

    // ---- login / logout / break / hop / repeat

    @Test public void loginStepCallsLoginUntilReady() {
        runner.start(stayIn(recipe(login())));
        run(2000);
        assertEquals(1, game.logins);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void loginRetriesRetryableThreeTimesThenFails() {
        for (int i = 0; i < 4; i++) game.loginAnswers.add(new LoginStatus(LoginOutcome.TIMED_OUT, "slow", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(20 * 60_000);
        assertEquals(4, game.logins);
        assertEquals(QueueState.FAILED, status().state);
    }

    @Test public void retriesAreOneToThreeMinutesApart() {
        game.loginAnswers.add(new LoginStatus(LoginOutcome.TIMED_OUT, "slow", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(55_000);
        assertEquals(1, game.logins);
        run(3 * 60_000);
        assertEquals(2, game.logins);
    }

    @Test public void latchedLoginFailsQueueWithMessage() {
        game.loginAnswers.add(new LoginStatus(LoginOutcome.SESSION_EXPIRED, "Jagex session expired - sign in again in the launcher", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(5000);
        assertEquals(QueueState.FAILED, status().state);
        assertEquals("SESSION_EXPIRED", status().failureOutcome);
        assertTrue(status().failure.contains("sign in again in the launcher"));
        assertEquals(1, game.logins);
    }

    @Test public void noProfileFailsAtOnce() {
        game.loginAnswers.add(new LoginStatus(LoginOutcome.NO_PROFILE, "no profile", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(3000);
        assertEquals(QueueState.FAILED, status().state);
        assertEquals(1, game.logins);
    }

    @Test public void worldNotAllowedFailsAtOnce() {
        game.loginAnswers.add(new LoginStatus(LoginOutcome.WORLD_NOT_ALLOWED, "World 360 is a members world", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(3000);
        assertEquals(QueueState.FAILED, status().state);
        assertEquals("WORLD_NOT_ALLOWED", status().failureOutcome);
        assertEquals(1, game.logins);
    }

    @Test public void errorIsRetried() {
        game.loginAnswers.add(new LoginStatus(LoginOutcome.ERROR, "The world list is not loaded yet", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(3000);
        assertEquals(1, game.logins);
        assertNotEquals(QueueState.FAILED, status().state);
        run(3 * 60_000);
        assertEquals(2, game.logins);
    }

    @Test public void lockedOutWaitsForTheCooldown() {
        game.loginCooldownMs = 10 * 60_000;
        game.loginAnswers.add(new LoginStatus(LoginOutcome.LOCKED_OUT, "Too many login attempts", 33, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(5 * 60_000);
        assertEquals(1, game.logins);
        run(6 * 60_000);
        assertEquals(2, game.logins);
    }

    @Test public void pausedLoginWaits() {
        game.loginAnswers.add(new LoginStatus(LoginOutcome.PAUSED, "paused", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(3000);
        assertEquals(2, game.logins);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void logoutWaitsOutOfCombatMaxTwoMinutes() {
        game.loggedIn = true;
        game.inCombat = true;
        runner.start(stayIn(recipe(logout())));
        run(60_000);
        assertEquals(0, game.logouts);
        run(70_000);
        assertTrue(game.logouts >= 1);
        game.inCombat = false;
        run(20_000);
        assertFalse(game.loggedIn);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void breakOfflineLogsOutThenWaitsRolledActiveTime() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(breakStep(2, 2))));
        run(5000);
        assertFalse(game.loggedIn);
        assertEquals(QueueState.RUNNING, status().state);
        run(2 * 60_000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void breakTimeDoesNotCountWhilePaused() {
        runner.start(stayIn(recipe(breakStep(2, 2))));
        run(60_000);
        game.paused = true;
        run(5 * 60_000);
        assertEquals(QueueState.HOLDING, status().state);
        game.paused = false;
        run(30_000);
        assertNotEquals(QueueState.DONE, status().state);
        run(40_000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void hopWaitsUntilOnTargetWorld() {
        game.loggedIn = true;
        game.hopArrives = false;
        runner.start(stayIn(recipe(hop(330))));
        run(10_000);
        assertEquals(QueueState.RUNNING, status().state);
        game.world = 330;
        run(2000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void hopRefusedThreeTimesIsSkipped() {
        game.loggedIn = true;
        game.hopSucceeds = false;
        runner.start(stayIn(recipe(hop(330), login())));
        run(10_000);
        assertEquals(3, game.hops);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void repeatJumpsBackAndCountsDown() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(logout(), login(), repeat(0, 2))));
        run(20_000);
        assertEquals(3, game.logins);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void freshRandomEachRunRerollsOnRepeat() {
        List<Long> rolls = rollsOverRepeats(true);
        assertNotEquals(rolls.get(0), rolls.get(1));
    }

    @Test public void keepsRollsWhenFreshRandomIsOff() {
        List<Long> rolls = rollsOverRepeats(false);
        assertEquals(rolls.get(0), rolls.get(1));
    }

    private List<Long> rollsOverRepeats(boolean fresh) {
        Recipe r = stayIn(recipe(breakStep(1, 600), repeat(0, 1)));
        r.freshRandomEachRun = fresh;
        runner.start(r);
        List<Long> rolls = new ArrayList<>();
        runner.tick();
        rolls.add(status().rolledMinutes.get("step:0"));
        run(601 * 60_000L);
        rolls.add(status().rolledMinutes.get("step:0"));
        return rolls;
    }

    // ---- plugin steps

    @Test public void pluginStepLogsInFirstWhenLoggedOut() {
        runner.start(stayIn(recipe(plugin(time(1, 1)))));
        run(3000);
        assertEquals(1, game.logins);
        assertEquals(List.of(ANVIL), game.started);
        assertTrue(game.calls.indexOf("login") < game.calls.indexOf("start:" + ANVIL));
    }

    @Test public void goalSkillLevelEndsStep() {
        game.loggedIn = true;
        game.levels.put("SMITHING", 84);
        runner.start(stayIn(recipe(plugin(level("SMITHING", 85)))));
        run(5000);
        assertTrue(game.stopped.isEmpty());
        game.levels.put("SMITHING", 85);
        run(2000);
        assertEquals(List.of(ANVIL), game.stopped);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void goalXpGainedCountsFromStepStart() {
        game.loggedIn = true;
        game.xp.put("SMITHING", 1_000_000L);
        runner.start(stayIn(recipe(plugin(xpGained("SMITHING", 500)))));
        run(3000);
        game.xp.put("SMITHING", 1_000_400L);
        run(2000);
        assertTrue(game.stopped.isEmpty());
        game.xp.put("SMITHING", 1_000_500L);
        run(2000);
        assertEquals(List.of(ANVIL), game.stopped);
    }

    @Test public void goalItemInventory() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(items(2361, 28, Goal.Where.INVENTORY)))));
        run(3000);
        game.inventory.put(2361, 28L);
        run(2000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void goalItemBankNeedsLiveSnapshot() {
        game.loggedIn = true;
        game.bank.put(2361, 9999L);
        runner.start(stayIn(recipe(plugin(items(2361, 5000, Goal.Where.BANK)))));
        run(5000);
        assertEquals(QueueState.RUNNING, status().state);
        assertFalse(status().goals.get(0).live);
        game.bankLive = true;
        run(2000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void goalTimeUsesActiveTime() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(time(2, 2)))));
        run(60_000);
        game.paused = true;
        run(10 * 60_000);
        game.paused = false;
        run(30_000);
        assertEquals(QueueState.RUNNING, status().state);
        run(40_000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void whicheverGoalFirst() {
        game.loggedIn = true;
        game.levels.put("SMITHING", 50);
        runner.start(stayIn(recipe(plugin(level("SMITHING", 99), time(1, 1)))));
        run(70_000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void aGoallessPluginThatStopsWaitsForYouWithoutLoggingOut() {
        // you stopping it and it stopping itself look the same: wait for the user, never log out
        game.loggedIn = true;
        runner.start(recipe(plugin(), logout())); // When finished: log out
        run(5000);
        game.running.put(ANVIL, false);
        run(5000);
        assertEquals(QueueState.HOLDING, status().state);
        assertTrue(status().waitingForUser);
        assertEquals("Anvil Smither stopped - waiting for you", status().holdReason);
        assertTrue(game.loggedIn);
        assertEquals(0, game.logouts);
        assertTrue(game.stopped.isEmpty());
        assertEquals(0, status().stepIndex);
    }

    @Test public void waitingTellsThePlayerOnceAndNotesActivity() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), logout())));
        run(3000);
        game.running.put(ANVIL, false);
        run(60_000);
        assertEquals(1, game.told.size());
        assertTrue(game.told.get(0), game.told.get(0).startsWith("[Queue] Anvil Smither stopped - waiting for you"));
        assertTrue(status().events.stream().anyMatch(e -> e.text.equals("Anvil Smither stopped - waiting for you")));
    }

    @Test public void waitingNeverClicksAndTimeDoesNotCount() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(time(10, 10)))));
        run(60_000);
        game.running.put(ANVIL, false);
        run(2000);
        int calls = game.calls.size();
        run(30 * 60_000);
        assertEquals(calls, game.calls.size());
        assertEquals(QueueState.HOLDING, status().state);
        assertTrue(runner.journalForTest().activeMsSoFar < 2 * 60_000);
    }

    @Test public void resumeWhileWaitingRestartsThePluginKeepingTimeAndBaselines() {
        game.loggedIn = true;
        game.xp.put("SMITHING", 1_000_000L);
        runner.start(stayIn(recipe(plugin(xpGained("SMITHING", 500), time(10, 10)))));
        run(5 * 60_000);
        game.xp.put("SMITHING", 1_000_200L);
        game.running.put(ANVIL, false);
        run(2000);
        assertTrue(status().waitingForUser);
        runner.control("resume", null);
        run(2000);
        assertEquals(List.of(ANVIL, ANVIL), game.started);
        assertEquals(QueueState.RUNNING, status().state);
        assertFalse(status().waitingForUser);
        assertEquals("XP keeps counting from the step's start", 200.0, status().goals.get(0).current, 0.1);
        run(5 * 60_000);
        assertEquals("the time goal keeps the first 5 minutes", QueueState.DONE, status().state);
    }

    @Test public void skipWhileWaitingGoesToTheNextStep() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), hop(330))));
        run(3000);
        game.running.put(ANVIL, false);
        run(2000);
        runner.control("skip", null);
        run(3000);
        assertEquals(1, game.hops);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void stopWhileWaitingStops() {
        game.loggedIn = true;
        runner.start(recipe(plugin(), hop(330)));
        run(3000);
        game.running.put(ANVIL, false);
        run(2000);
        runner.control("stop", null);
        run(3000);
        assertEquals(QueueState.STOPPED, status().state);
        assertEquals("Stopped by you", status().failure);
        assertEquals(0, game.logouts);
        assertEquals(0, game.hops);
    }

    @Test public void finishedReportMovesOn() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), hop(330))));
        run(3000);
        game.report(QueueReport.Kind.FINISHED, null);
        game.running.put(ANVIL, false);
        run(3000);
        assertEquals(1, game.hops);
        assertEquals(QueueState.DONE, status().state);
        assertTrue(status().events.stream().anyMatch(e -> e.text.equals("Anvil Smither: finished")));
        assertTrue(game.told.isEmpty());
    }

    @Test public void cantContinueReportWaitsWithThePluginsReason() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), hop(330))));
        run(3000);
        game.report(QueueReport.Kind.CANT_CONTINUE, "Out of mithril bars");
        game.running.put(ANVIL, false);
        run(3000);
        assertEquals(QueueState.HOLDING, status().state);
        assertTrue(status().waitingForUser);
        assertEquals("Anvil Smither: Out of mithril bars - waiting for you", status().holdReason);
        assertEquals(0, game.hops);
    }

    @Test public void aReportLeftBeforeTheStartIsClearedWhenTheQueueStartsThePlugin() {
        game.loggedIn = true;
        game.report(QueueReport.Kind.FINISHED, null); // stale, from an earlier run
        runner.start(stayIn(recipe(plugin(), hop(330))));
        run(3000);
        game.running.put(ANVIL, false);
        run(3000);
        assertTrue(status().waitingForUser);
        assertEquals(0, game.hops);
    }

    @Test public void aGoalReachedStillMovesOnWhateverTheReport() {
        game.loggedIn = true;
        game.levels.put("SMITHING", 84);
        runner.start(stayIn(recipe(plugin(level("SMITHING", 85)), hop(330))));
        run(3000);
        game.levels.put("SMITHING", 85);
        game.report(QueueReport.Kind.CANT_CONTINUE, "Out of bars");
        game.running.put(ANVIL, false);
        run(3000);
        assertEquals(QueueState.DONE, status().state);
        assertTrue(game.reports.isEmpty());
    }

    @Test public void pluginStoppedItselfAtGoalIsDone() {
        game.loggedIn = true;
        game.levels.put("SMITHING", 84);
        runner.start(stayIn(recipe(plugin(level("SMITHING", 85)))));
        run(5000);
        game.levels.put("SMITHING", 85);
        game.running.put(ANVIL, false);
        run(2000);
        assertEquals(QueueState.DONE, status().state);
        assertNull(status().failure);
    }

    @Test public void pluginThatCannotStartIsTriedOnceMoreThenWaitsForYou() {
        game.loggedIn = true;
        game.startSucceeds = false;
        runner.start(stayIn(recipe(plugin())));
        run(31_000);
        assertEquals(2, game.started.size());
        assertEquals(QueueState.HOLDING, status().state);
        assertTrue(status().waitingForUser);
        assertEquals("Could not start Anvil Smither - waiting for you", status().holdReason);
        assertEquals(0, game.logouts);
    }

    @Test public void stalledPluginIsRestartedOnceThenWaitsForYou() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        run(5000);
        game.hadError.put(ANVIL, true);
        game.heartbeatAge.put(ANVIL, 181_000L);
        run(3 * 60_000);
        assertEquals("restarted once", 2, game.started.size());
        assertEquals(List.of(ANVIL), game.stopped);
        assertEquals(QueueState.RUNNING, status().state);
        game.heartbeatAge.put(ANVIL, 181_000L); // it stalls again
        run(3 * 60_000);
        assertEquals(2, game.started.size());
        assertTrue(status().waitingForUser);
        assertEquals("Anvil Smither stopped responding - waiting for you", status().holdReason);
        assertEquals(0, game.logouts);
    }

    @Test public void aHotSwappedPluginCarriesOnWhenActiveAgain() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(time(10, 10)))));
        run(5000);
        game.running.put(ANVIL, false); // the jar is swapped: stop ...
        run(2000);
        assertTrue(status().waitingForUser);
        game.running.put(ANVIL, true); // ... and start
        run(2000);
        assertEquals(QueueState.RUNNING, status().state);
        assertFalse(status().waitingForUser);
        assertEquals("carried on without a second start", List.of(ANVIL), game.started);
        assertTrue(status().events.stream().anyMatch(e -> e.text.equals("Anvil Smither is running again - carrying on")));
        run(10 * 60_000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void aStoppedRespondingWaitDoesNotLiftWhenThePluginIsActive() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        run(5000);
        game.hadError.put(ANVIL, true);
        game.heartbeatAge.put(ANVIL, 181_000L);
        run(3 * 60_000);
        game.heartbeatAge.put(ANVIL, 181_000L);
        run(3 * 60_000);
        assertTrue(status().waitingForUser);
        game.running.put(ANVIL, true);
        run(5000);
        assertTrue(status().waitingForUser);
    }

    @Test public void anEnabledPluginWithNoScriptLeftEndsTheStep() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), logout())));
        run(5000);
        game.heartbeatAge.remove(ANVIL); // script shut down, plugin still on
        run(20_000);
        assertEquals("not before 30 s", 0, status().stepIndex);
        run(15_000);
        assertTrue(status().stepIndex >= 1);
        assertTrue(status().events.stream().anyMatch(e -> e.text.equals("Anvil Smither: finished (no script running)")));
    }

    @Test public void aPluginThatNeverHeartbeatsIsNeverEnded() {
        game.loggedIn = true;
        game.running.put(ANVIL, true);
        game.startSucceeds = false; // already on, and it never registers a heartbeat
        runner.start(stayIn(recipe(plugin(), logout())));
        run(5 * 60_000);
        assertEquals(0, status().stepIndex);
        assertEquals(QueueState.RUNNING, status().state);
    }

    @Test public void aLiveScriptWithNoHeartbeatIsNeverEnded() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), logout())));
        run(5000);
        game.heartbeatAge.put(ANVIL, 120_000L); // registered but quiet
        run(10 * 60_000);
        assertEquals(0, status().stepIndex);
        assertEquals(QueueState.RUNNING, status().state);
    }

    @Test public void aPluginAlreadyRunningIsUsedNotRestarted() {
        game.loggedIn = true;
        game.running.put(ANVIL, true);
        game.startSucceeds = false; // the plugin refuses a second start
        runner.start(stayIn(recipe(plugin())));
        run(5000);
        assertEquals(QueueState.RUNNING, status().state);
        assertTrue(game.stopped.isEmpty());
        assertEquals(List.of(ANVIL), game.started);
        assertTrue(status().events.stream().anyMatch(e -> e.text.equals("Anvil Smither was already running - using it")));
    }

    @Test public void theRestartCountIsPerStep() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(time(5, 5)), plugin())));
        run(5000);
        game.hadError.put(ANVIL, true);
        game.heartbeatAge.put(ANVIL, 181_000L);
        run(3 * 60_000); // step 1 used its restart
        game.hadError.put(ANVIL, false);
        run(3 * 60_000); // its time goal ends it
        assertEquals(1, status().stepIndex);
        int starts = game.started.size();
        game.hadError.put(ANVIL, true);
        game.heartbeatAge.put(ANVIL, 181_000L);
        run(3 * 60_000);
        assertEquals("step 2 gets its own restart", starts + 1, game.started.size());
        assertFalse(status().waitingForUser);
    }

    @Test public void aFailureTellsThePlayer() {
        game.loginAnswers.add(new LoginStatus(LoginOutcome.BANNED, "Account is banned or disabled", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(3000);
        assertEquals(QueueState.FAILED, status().state);
        assertEquals(List.of("[Queue] Failed: Account is banned or disabled"), game.told);
    }

    @Test public void goalMetWhileHumanWaitsThenStops() {
        game.loggedIn = true;
        game.levels.put("SMITHING", 84);
        runner.start(stayIn(recipe(plugin(level("SMITHING", 85)))));
        run(3000);
        game.human = true;
        game.levels.put("SMITHING", 85);
        run(10_000);
        assertTrue(game.stopped.isEmpty());
        assertEquals(QueueState.HOLDING, status().state);
        game.human = false;
        run(2000);
        assertEquals(List.of(ANVIL), game.stopped);
    }

    // ---- controls

    @Test public void skipStopsPluginAndAdvances() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), logout())));
        run(3000);
        runner.control("skip", null);
        run(3000);
        assertEquals(List.of(ANVIL), game.stopped);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void extendAddsMinutesToTimeGoalOrBreak() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(time(1, 1)))));
        run(30_000);
        runner.control("extend", 2);
        run(60_000);
        assertEquals(QueueState.RUNNING, status().state);
        run(2 * 60_000);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void stopStopsThePluginAndEndsWhereItIs() {
        // Stop never logs out or runs When finished: the user stopped it, the account stays as it is
        game.loggedIn = true;
        runner.start(recipe(plugin(), login())); // When finished: log out
        run(3000);
        runner.control("stop", null);
        run(5000);
        assertEquals(List.of(ANVIL), game.stopped);
        assertTrue("stays logged in", game.loggedIn);
        assertEquals(QueueState.STOPPED, status().state);
        assertEquals("Stopped by you", status().failure);
    }

    @Test public void stopPressedTwiceStillStopsThePlugin() {
        game.loggedIn = true;
        runner.start(recipe(plugin(), login()));
        run(3000);
        runner.control("stop", null);
        runner.control("stop", null); // before the tick that stops the plugin
        run(3000);
        assertEquals(List.of(ANVIL), game.stopped);
        assertEquals(QueueState.STOPPED, status().state);
    }

    @Test public void pluginStoppedBeforeItsGoalWaitsForYouWithoutLoggingOut() {
        // the user turned it off, or it gave up: never take that as the goal reached and log out
        game.loggedIn = true;
        game.levels.put("SMITHING", 98);
        runner.start(recipe(plugin(level("SMITHING", 99)), logout()));
        run(5000);
        game.running.put(ANVIL, false);
        run(5000);
        assertEquals(QueueState.HOLDING, status().state);
        assertTrue(status().waitingForUser);
        assertTrue(game.loggedIn);
        assertEquals(0, status().stepIndex);
    }

    @Test public void pauseSetsUserPauseAndResumeClearsOnlyIfQueueSetIt() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        runner.control("pause", null);
        assertEquals(Boolean.TRUE, game.userPause);
        runner.control("resume", null);
        assertEquals(Boolean.FALSE, game.userPause);

        game.userPause = null;
        game.paused = true; // the user's own pause
        runner.control("pause", null);
        runner.control("resume", null);
        assertNull("never clears a pause the user started", game.userPause);
        assertTrue(game.paused);
    }

    @Test public void liveEditReplacesStepsAfterCurrent() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), logout())));
        run(2000);
        runner.replaceStepsAfterCurrent(1, List.of(hop(330)));
        runner.control("skip", null);
        run(5000);
        assertEquals(1, game.hops);
        assertEquals(0, game.logouts);
    }

    @Test public void liveEditKeepsRepeatCounterUnlessRepeatChanged() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), login(), repeat(0, 3))));
        run(2000);
        runner.control("skip", null);
        run(3000); // through login and the repeat: one repeat used, now back at the plugin
        assertEquals(Integer.valueOf(2), runner.repeatLeftForTest(2));
        runner.replaceStepsAfterCurrent(1, List.of(login(), repeat(0, 3)));
        assertEquals(Integer.valueOf(2), runner.repeatLeftForTest(2));
        runner.replaceStepsAfterCurrent(1, List.of(login(), repeat(0, 5)));
        assertNull(runner.repeatLeftForTest(2));
    }

    @Test(expected = IllegalArgumentException.class)
    public void liveEditCannotTouchCurrentOrEarlier() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), logout())));
        run(2000);
        runner.replaceStepsAfterCurrent(0, List.of(logout()));
    }

    // ---- finish, failure, break handlers, holding

    @Test public void finishLogOut() {
        game.loggedIn = true;
        Recipe r = recipe(hop(330));
        r.whenFinished = Finish.of(Finish.Kind.LOG_OUT);
        runner.start(r);
        run(5000);
        assertFalse(game.loggedIn);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void finishStayIn() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(hop(330))));
        run(5000);
        assertTrue(game.loggedIn);
    }

    @Test public void finishFallbackPluginStartsIt() {
        game.loggedIn = true;
        Recipe r = recipe(hop(330));
        r.whenFinished = Finish.of(Finish.Kind.FALLBACK_PLUGIN);
        r.whenFinished.fallbackClassName = ANVIL;
        runner.start(r);
        run(5000);
        assertEquals(List.of(ANVIL), game.started);
        assertEquals(QueueState.DONE, status().state);
    }

    @Test public void finishCloseClientQuits() {
        game.loggedIn = true;
        Recipe r = recipe(hop(330));
        r.whenFinished = Finish.of(Finish.Kind.CLOSE_CLIENT);
        runner.start(r);
        run(8000);
        assertFalse(game.loggedIn);
        assertTrue(game.quit);
    }

    @Test public void failureNeverLogsOutOrRunsWhenFinished() {
        game.loggedIn = true;
        game.loginAnswers.add(new LoginStatus(LoginOutcome.BANNED, "Account is banned or disabled", -1, -1, 0));
        runner.start(recipe(hop(330), login(), logout())); // When finished: log out - a failure must not run it either
        run(5000);
        assertEquals(QueueState.FAILED, status().state);
        assertTrue("a failure leaves the account where it is", game.loggedIn);
        assertEquals(0, game.logouts);
    }

    @Test public void breakHandlersStoppedAtStartRestoredAtEndOnlyIfUnchanged() {
        game.breakHandlers.put(V2, true);
        game.breakHandlers.put("other.BreakHandlerPlugin", false);
        game.loggedIn = true;
        runner.start(stayIn(recipe(hop(330))));
        assertEquals(false, game.breakHandlers.get(V2));
        run(5000);
        assertEquals(QueueState.DONE, status().state);
        assertEquals(true, game.breakHandlers.get(V2));
        assertEquals(false, game.breakHandlers.get("other.BreakHandlerPlugin"));
    }

    @Test public void holdingNeverDispatches() {
        game.paused = true;
        runner.start(stayIn(recipe(login(), plugin(time(1, 1)), logout(), hop(330))));
        int before = game.calls.size();
        run(5 * 60_000);
        game.paused = false;
        game.human = true;
        run(5 * 60_000);
        assertEquals(before, game.calls.size());
        assertEquals(QueueState.HOLDING, status().state);
        assertNotNull(status().holdReason);
    }

    @Test(expected = IllegalStateException.class)
    public void cannotStartWhileRunning() {
        runner.start(stayIn(recipe(breakStep(5, 5))));
        runner.start(stayIn(recipe(breakStep(5, 5))));
    }

    @Test public void skipDuringLoginMovesOnlyOnce() {
        game.loggedIn = false;
        QueueRunner[] self = {null};
        self[0] = runner;
        game.loginAnswers.add(new LoginStatus(LoginOutcome.READY, "ok", -1, -1, 0));
        game.onSideEffect = effect -> {
            if (effect.equals("login")) {
                self[0].control("skip", null); // lands while the login is in flight
            }
        };
        runner.start(stayIn(recipe(login(), hop(330), breakStep(5, 5))));
        runner.tick();
        game.onSideEffect = effect -> { };
        run(3000);
        assertEquals("the hop is not skipped", 1, game.hops);
    }

    @Test public void stopDuringBridgeLoginEndsCleanly() {
        QueueRunner[] self = {runner};
        game.onSideEffect = effect -> {
            if (effect.equals("login")) {
                self[0].control("stop", null);
            }
        };
        runner.start(stayIn(recipe(plugin(), hop(330))));
        runner.tick();
        game.onSideEffect = effect -> { };
        run(5000);
        assertEquals(QueueState.STOPPED, status().state);
        assertTrue(game.started.isEmpty());
        assertEquals(0, game.hops);
    }

    @Test public void pluginThatStopsWithinASecondOfStartingWaitsForYou() {
        game.loggedIn = true;
        game.onSideEffect = effect -> {
            if (effect.startsWith("start:")) {
                // it starts and is already gone by the next tick (goal already met)
                game.onSideEffect = e -> { };
            }
        };
        runner.start(stayIn(recipe(plugin(), hop(330))));
        runner.tick();
        game.running.put(ANVIL, false);
        run(40_000);
        // gone straight after starting with no goal to show for it: waits for you, not "never started", and no hop
        assertTrue(status().waitingForUser);
        assertEquals(List.of(ANVIL), game.started);
        assertEquals(0, game.hops);
    }

    @Test public void startWithNullGoalsIsSafe() {
        game.loggedIn = true;
        Step s = plugin();
        s.goals = null;
        runner.start(stayIn(recipe(s)));
        run(3000);
        assertEquals(QueueState.RUNNING, status().state);
    }

    @Test public void activityTellsTheRunsStoryNewestLast() {
        game.loggedIn = true;
        game.levels.put("SMITHING", 84);
        game.xp.put("SMITHING", (long) net.runelite.api.Experience.getXpForLevel(84));
        runner.start(stayIn(recipe(plugin(level("SMITHING", 85)))));
        run(5000);
        runner.control("pause", null);
        game.paused = true;
        run(2000);
        game.paused = false;
        runner.control("resume", null);
        run(2000);
        game.levels.put("SMITHING", 85);
        game.xp.put("SMITHING", (long) net.runelite.api.Experience.getXpForLevel(85));
        run(10_000);
        List<String> said = new java.util.ArrayList<>();
        status().events.forEach(e -> said.add(e.text));
        assertEquals(said.toString(), "Started \"Queue\"", said.get(0).replaceAll("\"[^\"]*\"", "\"Queue\""));
        assertTrue(said.toString(), said.contains("Step 1: Anvil Smither"));
        assertTrue(said.toString(), said.contains("Paused"));
        assertTrue(said.toString(), said.contains("Carrying on"));
        assertTrue(said.toString(), said.contains("Anvil Smither: goal reached"));
        assertTrue(said.toString(), said.get(said.size() - 1).startsWith("Finished"));
        assertTrue(status().events.stream().allMatch(e -> e.at > 0));
    }

    @Test public void activityMarksAStopAndKeepsAtMost30() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(level("SMITHING", 99)))));
        run(3000);
        runner.control("stop", null);
        run(3000);
        QueueStatus.Event last = status().events.get(status().events.size() - 1);
        assertEquals("Stopped: Stopped by you", last.text);
        assertTrue(status().events.size() <= 30);
    }
}
