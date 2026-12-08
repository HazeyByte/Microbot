package net.runelite.client.plugins.microbot.queue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static net.runelite.client.plugins.microbot.queue.QueueRunnerTest.*;
import static net.runelite.client.plugins.microbot.queue.RecipeValidatorTest.*;
import static org.junit.Assert.*;

public class QueueRoutesTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    FakePorts game;
    QueueRunner runner;

    @Before public void setUp() {
        game = new FakePorts();
        runner = new QueueRunner(game, new QueueJournal(folder.getRoot().toPath()), "Testacct#");
    }

    @Test public void startValidRecipe() {
        QueueRoutes.Result r = QueueRoutes.start(runner, stayIn(recipe(login())), INSTALLED);
        assertEquals(200, r.status);
        assertNotNull(r.body.get("runId"));
    }

    @Test public void startRejectsMissingOrInvalidRecipe() {
        assertEquals(400, QueueRoutes.start(runner, null, INSTALLED).status);
        Step unknown = plugin();
        unknown.className = "com.example.Nope";
        QueueRoutes.Result r = QueueRoutes.start(runner, recipe(unknown), INSTALLED);
        assertEquals(400, r.status);
        assertFalse(((List<?>) r.body.get("problems")).isEmpty());
    }

    @Test public void startWhileRunningIs409() {
        QueueRoutes.start(runner, stayIn(recipe(breakStep(5, 5))), INSTALLED);
        assertEquals(409, QueueRoutes.start(runner, stayIn(recipe(breakStep(5, 5))), INSTALLED).status);
    }

    @Test public void controlValidatesActionAndMinutes() {
        assertEquals("no queue", 409, QueueRoutes.control(runner, "skip", null).status);
        QueueRoutes.start(runner, stayIn(recipe(breakStep(5, 5))), INSTALLED);
        assertEquals(400, QueueRoutes.control(runner, "explode", null).status);
        assertEquals(400, QueueRoutes.control(runner, "extend", 0).status);
        assertEquals(400, QueueRoutes.control(runner, "extend", 241).status);
        assertEquals(200, QueueRoutes.control(runner, "extend", 30).status);
        assertEquals(200, QueueRoutes.control(runner, "pause", null).status);
    }

    @Test public void replaceStepsValidatesTheResultingQueue() {
        game.loggedIn = true;
        QueueRoutes.start(runner, stayIn(recipe(plugin(), logout())), INSTALLED);
        runner.tick();
        assertEquals("current step can't change", 400, QueueRoutes.replaceSteps(runner, 0, List.of(logout()), INSTALLED).status);
        assertEquals("repeat pointing forwards", 400, QueueRoutes.replaceSteps(runner, 1, List.of(repeat(5, 2)), INSTALLED).status);
        assertEquals(400, QueueRoutes.replaceSteps(runner, null, List.of(logout()), INSTALLED).status);
        assertEquals(200, QueueRoutes.replaceSteps(runner, 1, List.of(hop(330)), INSTALLED).status);
    }

    @Test public void replaceStepsWithoutAQueueIs409() {
        assertEquals(409, QueueRoutes.replaceSteps(runner, 1, List.of(logout()), INSTALLED).status);
    }

    @Test public void statusAndSummary() {
        game.loggedIn = true;
        game.levels.put("SMITHING", 84);
        game.xp.put("SMITHING", (long) net.runelite.api.Experience.getXpForLevel(84));
        QueueRoutes.start(runner, stayIn(recipe(plugin(level("SMITHING", 85)), logout())), INSTALLED);
        runner.tick();
        Map<String, Object> summary = QueueRoutes.summary(runner.status());
        assertEquals("RUNNING", summary.get("state"));
        assertEquals("Anvil Smither", summary.get("label"));
        assertEquals(0, summary.get("stepIndex"));
        assertEquals(2, summary.get("stepCount"));
        assertEquals(0, summary.get("percent")); // no XP gained yet towards 85
        assertEquals(200, QueueRoutes.status(runner).status);
    }

    @Test public void summaryFlagsWaitingForYou() {
        game.loggedIn = true;
        runner.start(stayIn(recipe(plugin())));
        runner.tick();
        game.advance(1000);
        assertNull(QueueRoutes.summary(runner.status()).get("waitingForUser"));
        game.running.put(ANVIL, false);
        runner.tick();
        Map<String, Object> summary = QueueRoutes.summary(runner.status());
        assertEquals(true, summary.get("waitingForUser"));
        assertEquals("HOLDING", summary.get("state"));
        assertEquals("Anvil Smither stopped - waiting for you", summary.get("holdReason"));
        assertEquals(200, QueueRoutes.control(runner, "resume", null).status);
    }

    @Test public void summaryWhenIdle() {
        assertEquals(Map.of("state", "IDLE"), QueueRoutes.summary(runner.status()));
    }

    @Test public void quitRefusedWhileHumanOrPausedOtherwiseAccepted() {
        AtomicBoolean quit = new AtomicBoolean();
        QueueRoutes.Result playing = QueueRoutes.quit(true, false, true, () -> quit.set(true));
        assertEquals(409, playing.status);
        assertTrue(((String) playing.body.get("error")).contains("You're playing"));
        assertEquals(409, QueueRoutes.quit(false, true, true, () -> quit.set(true)).status);
        assertFalse(quit.get());
        assertEquals(202, QueueRoutes.quit(false, false, true, () -> quit.set(true)).status);
        assertTrue(quit.get());
    }

    @Test public void quitWhileLoggedOutIsAcceptedEvenPausedOrPlaying() {
        // logged out, closing clicks nothing, so the pause rule doesn't apply
        AtomicBoolean quit = new AtomicBoolean();
        assertEquals(202, QueueRoutes.quit(false, true, false, () -> quit.set(true)).status);
        assertTrue(quit.get());
        quit.set(false);
        assertEquals(202, QueueRoutes.quit(true, false, false, () -> quit.set(true)).status);
        assertTrue(quit.get());
    }

    @Test public void recipeWithNullListsIsRepairedOrRejected() {
        Recipe r = recipe(plugin());
        r.steps.get(0).goals = null;
        assertEquals(200, QueueRoutes.start(runner, stayIn(r), INSTALLED).status);
        Recipe noSteps = recipe(login());
        noSteps.steps = null;
        assertEquals(400, QueueRoutes.start(new QueueRunner(game, new QueueJournal(folder.getRoot().toPath().resolve("b")), "B"), noSteps, INSTALLED).status);
        Recipe nullStep = recipe(login());
        nullStep.steps.add(null);
        assertEquals(400, QueueRoutes.start(new QueueRunner(game, new QueueJournal(folder.getRoot().toPath().resolve("c")), "C"), nullStep, INSTALLED).status);
    }

    @Test public void summaryCarriesRunId() {
        QueueRoutes.Result started = QueueRoutes.start(runner, stayIn(recipe(breakStep(5, 5))), INSTALLED);
        runner.tick();
        assertEquals(started.body.get("runId"), QueueRoutes.summary(runner.status()).get("runId"));
    }

    @Test public void statusCarriesTheRunningRecipeForTheQueuePage() {
        assertNull("idle: no recipe", QueueRoutes.status(runner).body.get("recipe"));
        QueueRoutes.start(runner, stayIn(recipe(breakStep(5, 5), logout())), INSTALLED);
        Recipe shown = (Recipe) QueueRoutes.status(runner).body.get("recipe");
        assertEquals(2, shown.steps.size());
        assertEquals(Step.Kind.LOGOUT, shown.steps.get(1).kind);
    }

    @Test public void levelGoalProgressIsXpTowardsTheTargetLevel() {
        // 98 -> 99 is ~1.2M XP: the bar must not read 98% at the start
        game.loggedIn = true;
        long start = net.runelite.api.Experience.getXpForLevel(98);
        long goal = net.runelite.api.Experience.getXpForLevel(99);
        game.levels.put("SMITHING", 98);
        game.xp.put("SMITHING", start);
        QueueRoutes.start(runner, stayIn(recipe(plugin(level("SMITHING", 99)))), INSTALLED);
        runner.tick();
        assertEquals(0, runner.status().goals.get(0).percent);
        assertEquals("Smithing 98 → 99", runner.status().goals.get(0).label);
        game.xp.put("SMITHING", start + (goal - start + 1) / 2);
        runner.tick();
        assertEquals(50, runner.status().goals.get(0).percent);
    }

    @Test public void summaryCarriesTheLatestActivity() {
        QueueRoutes.start(runner, stayIn(recipe(breakStep(5, 5))), INSTALLED);
        runner.tick();
        List<?> events = (List<?>) QueueRoutes.summary(runner.status()).get("events");
        Map<?, ?> first = (Map<?, ?>) events.get(0);
        assertEquals("Started \"Smithing day\"", first.get("text"));
        assertTrue(((Number) first.get("at")).longValue() > 0);
        assertEquals(false, first.get("problem"));
    }
}
