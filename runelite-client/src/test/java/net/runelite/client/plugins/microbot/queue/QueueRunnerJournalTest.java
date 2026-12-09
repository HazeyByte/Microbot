package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static net.runelite.client.plugins.microbot.queue.QueueRunnerTest.*;
import static net.runelite.client.plugins.microbot.queue.RecipeValidatorTest.*;
import static org.junit.Assert.*;

public class QueueRunnerJournalTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    FakePorts game;
    QueueJournal journal;
    QueueRunner runner;

    @Before public void setUp() {
        game = new FakePorts();
        journal = new QueueJournal(folder.getRoot().toPath());
        runner = new QueueRunner(game, journal, "Testacct#");
    }

    void run(QueueRunner r, long ms) {
        for (long t = 0; t < ms; t += 1000) {
            r.tick();
            game.advance(1000);
        }
        r.tick();
    }

    @Test public void journalWrittenBeforeEachSideEffect() {
        List<String> seen = new ArrayList<>();
        game.onSideEffect = effect -> {
            JournalState onDisk = journal.read("Testacct#").orElse(null);
            seen.add(effect + "@" + (onDisk == null ? "none" : onDisk.stepIndex + "/" + onDisk.phase));
        };
        game.loggedIn = true;
        game.levels.put("SMITHING", 84);
        runner.start(stayIn(recipe(plugin(level("SMITHING", 85)), logout(), hop(330))));
        run(runner, 3000);
        game.levels.put("SMITHING", 85);
        run(runner, 5000);
        assertTrue(seen.toString(), seen.contains("start:" + ANVIL + "@0/RUNNING"));
        assertTrue(seen.toString(), seen.contains("stop:" + ANVIL + "@0/STOPPING"));
        assertTrue(seen.toString(), seen.contains("logout@1/LOGGING_OUT"));
        assertTrue(seen.toString(), seen.contains("hop:330@2/HOP_CONFIRM"));
    }

    @Test public void resumeContinuesAtStepWithElapsedAndBaselines() {
        game.loggedIn = true;
        game.xp.put("SMITHING", 1_000_000L);
        Goal time = time(120, 120);
        runner.start(stayIn(recipe(login(), plugin(xpGained("SMITHING", 500), time))));
        run(runner, 60 * 60_000L); // an hour into the 2 h step
        JournalState crashed = journal.read("Testacct#").orElseThrow();
        assertEquals(1, crashed.stepIndex);
        assertTrue(crashed.activeMsSoFar >= 59 * 60_000L);

        // the client dies; XP moved on while it was down
        FakePorts relaunched = new FakePorts();
        relaunched.loggedIn = true;
        relaunched.active = 10_000;
        relaunched.xp.put("SMITHING", 1_000_300L);
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        assertTrue(resumed.resume(crashed));
        run(resumed, 2000);
        assertEquals(List.of(ANVIL), relaunched.started);
        assertEquals("XP gained counts from the original baseline", 300.0, resumed.status().goals.get(0).current, 0.1);

        run(resumed, 58 * 60_000L);
        assertEquals(QueueState.RUNNING, resumed.status().state);
        run(resumed, 3 * 60_000L);
        assertEquals("only the remaining hour was needed", QueueState.DONE, resumed.status().state);
    }

    @Test public void theStoppedWaitCauseSurvivesTheJournal() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        run(runner, 5000);
        game.running.put(ANVIL, false);
        run(runner, 2000);
        assertTrue(journal.read("Testacct#").orElseThrow().waitStopped);
    }

    @Test public void resumeRestartsAPluginThatWasRunning() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        run(runner, 3000);
        JournalState crashed = journal.read("Testacct#").orElseThrow();
        assertEquals(QueueRunner.RUNNING, crashed.phase);

        FakePorts relaunched = new FakePorts();
        relaunched.loggedIn = true;
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        assertTrue(resumed.resume(crashed));
        run(resumed, 2000);
        assertEquals(List.of(ANVIL), relaunched.started);
    }

    @Test public void resumeOfFailedOrDoneJournalRefused() {
        JournalState failed = new JournalState();
        failed.profile = "Testacct#";
        failed.recipe = recipe(login());
        failed.state = QueueState.FAILED.name();
        assertFalse(runner.resume(failed));
        failed.state = QueueState.DONE.name();
        assertFalse(runner.resume(failed));
        assertFalse(runner.resume(null));
    }

    @Test public void resumeKeepsBreakHandlersOff() {
        game.breakHandlers.put(V2, true);
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        JournalState crashed = journal.read("Testacct#").orElseThrow();

        FakePorts relaunched = new FakePorts();
        relaunched.breakHandlers.put(V2, true); // config said on at startup? keep it off while the queue runs
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        resumed.resume(crashed);
        assertEquals(false, relaunched.breakHandlers.get(V2));
    }

    @Test public void breakHandlersRestoredOnStartupFromIdleJournal() {
        FakePorts fresh = new FakePorts();
        fresh.breakHandlers.put(V2, false);
        QueueRunner.restoreFromJournalOnStartup(fresh, Map.of(V2, true, "other", false));
        assertEquals(true, fresh.breakHandlers.get(V2));
        assertNull(fresh.breakHandlers.get("other"));
    }

    @Test public void doneClearsJournal() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(hop(330))));
        run(runner, 5000);
        assertEquals(QueueState.DONE, runner.status().state);
        assertFalse(journal.read("Testacct#").isPresent());
    }

    @Test public void failedKeepsJournalWithFailure() {
        game.loginAnswers.add(new net.runelite.client.plugins.microbot.util.security.LoginStatus(
            net.runelite.client.plugins.microbot.util.security.LoginOutcome.BANNED, "Account is banned or disabled", -1, -1, 0));
        runner.start(stayIn(recipe(login())));
        run(runner, 3000);
        JournalState onDisk = journal.read("Testacct#").orElseThrow();
        assertEquals("FAILED", onDisk.state);
        assertEquals("Account is banned or disabled", onDisk.failure);
    }

    @Test public void stopSurvivesACrash() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), login())));
        run(runner, 3000);
        runner.control("stop", null); // the crash lands before the next tick stops the plugin
        JournalState crashed = journal.read("Testacct#").orElseThrow();
        assertTrue(crashed.stopRequested);

        FakePorts relaunched = new FakePorts();
        relaunched.loggedIn = true;
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        resumed.resume(crashed);
        run(resumed, 3000);
        assertEquals("ends where it is, not by the next step", 0, relaunched.logins);
        assertEquals(QueueState.STOPPED, resumed.status().state);
    }

    @Test public void queuePauseSurvivesACrash() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), login())));
        run(runner, 3000);
        runner.control("pause", null);
        JournalState crashed = journal.read("Testacct#").orElseThrow();

        FakePorts relaunched = new FakePorts();
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        resumed.resume(crashed);
        run(resumed, 3000);
        assertEquals(Boolean.TRUE, relaunched.userPause);
        assertEquals("nothing runs while paused", 0, relaunched.logins);
    }

    @Test public void waitingForYouSurvivesACrash() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(), hop(330))));
        run(runner, 3000);
        game.running.put(ANVIL, false);
        run(runner, 2000);
        JournalState crashed = journal.read("Testacct#").orElseThrow();
        assertEquals(QueueRunner.WAITING_FOR_USER, crashed.phase);

        FakePorts relaunched = new FakePorts();
        relaunched.loggedIn = true;
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        assertTrue(resumed.resume(crashed));
        run(resumed, 5000);
        assertTrue(relaunched.started.isEmpty());
        assertTrue(resumed.status().waitingForUser);
        assertEquals("Anvil Smither stopped - waiting for you", resumed.status().holdReason);
        resumed.control("resume", null);
        run(resumed, 2000);
        assertEquals(List.of(ANVIL), relaunched.started);
    }

    @Test public void resumedPluginStepLogsInFirst() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin(time(120, 120)))));
        run(runner, 5000);
        JournalState crashed = journal.read("Testacct#").orElseThrow();

        FakePorts relaunched = new FakePorts(); // a relaunched client sits on the login screen
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        resumed.resume(crashed);
        run(resumed, 3000);
        assertEquals(1, relaunched.logins);
        assertTrue(relaunched.calls.indexOf("login") < relaunched.calls.indexOf("start:" + ANVIL));
    }

    @Test public void resumeRefusesABrokenJournal() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        JournalState broken = journal.read("Testacct#").orElseThrow();
        broken.phase = null;
        assertFalse(new QueueRunner(new FakePorts(), journal, "Testacct#").resume(broken));
        broken.phase = "RUNNING";
        broken.stepIndex = 7;
        assertFalse(new QueueRunner(new FakePorts(), journal, "Testacct#").resume(broken));
        broken.stepIndex = 0;
        broken.recipe.steps = null;
        assertFalse(new QueueRunner(new FakePorts(), journal, "Testacct#").resume(broken));
    }

    @Test public void fallbackPluginStartsBeforeTheJournalIsCleared() {
        game.loggedIn = true;
        Recipe r = recipe(hop(330));
        r.whenFinished = Finish.of(Finish.Kind.FALLBACK_PLUGIN);
        r.whenFinished.fallbackClassName = ANVIL;
        List<String> journalAtStart = new ArrayList<>();
        game.onSideEffect = effect -> {
            if (effect.startsWith("start:")) {
                journalAtStart.add(journal.read("Testacct#").isPresent() ? "kept" : "gone");
            }
        };
        runner.start(r);
        run(runner, 5000);
        assertEquals(List.of("kept"), journalAtStart);
        assertFalse(journal.read("Testacct#").isPresent());
    }

    @Test public void hopIsRecordedAsSentBeforeItIsDispatched() {
        List<String> seen = new ArrayList<>();
        game.loggedIn = true;
        game.onSideEffect = effect -> {
            if (effect.startsWith("hop:")) {
                seen.add(journal.read("Testacct#").orElseThrow().phase);
            }
        };
        runner.start(stayIn(recipe(hop(330), breakStep(5, 5))));
        run(runner, 3000);
        assertEquals(List.of(QueueRunner.HOP_CONFIRM), seen);
    }

    @Test public void resumeAfterAHopWasSentWaitsForTheWorldInsteadOfHoppingAgain() {
        game.loggedIn = true;
        game.hopArrives = false;
        runner.start(stayIn(recipe(hop(330), breakStep(5, 5))));
        run(runner, 2000);
        JournalState crashed = journal.read("Testacct#").orElseThrow();
        FakePorts relaunched = new FakePorts();
        relaunched.loggedIn = true;
        relaunched.world = 330; // the hop landed before the crash
        game = relaunched;
        QueueRunner resumed = new QueueRunner(relaunched, journal, "Testacct#");
        resumed.resume(crashed);
        run(resumed, 2000);
        assertEquals(0, relaunched.hops);
        assertEquals(1, resumed.status().stepIndex);
    }

    @Test public void closeClientRecordedBeforeQuitting() {
        game.loggedIn = true;
        Recipe r = recipe(hop(330));
        r.whenFinished = Finish.of(Finish.Kind.CLOSE_CLIENT);
        List<String> phaseAtQuit = new ArrayList<>();
        game.onSideEffect = effect -> {
            if (effect.equals("quit")) {
                phaseAtQuit.add(journal.read("Testacct#").map(j -> j.phase).orElse("gone"));
            }
        };
        runner.start(r);
        run(runner, 8000);
        assertEquals(List.of(QueueRunner.FINISH_QUIT), phaseAtQuit);
    }
}
