package net.runelite.client.plugins.microbot.queue;

import com.google.gson.Gson;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.junit.Test;
import static org.junit.Assert.*;

public class RecipeValidatorTest {
    static final String ANVIL = "net.runelite.client.plugins.microbot.anvil.AnvilPlugin";
    static final Predicate<String> INSTALLED = ANVIL::equals;

    static Recipe recipe(Step... steps) {
        Recipe r = new Recipe();
        r.id = "r1";
        r.name = "Smithing day";
        r.steps = new ArrayList<>(List.of(steps));
        r.whenFinished = Finish.of(Finish.Kind.LOG_OUT);
        return r;
    }

    static Step plugin(Goal... goals) {
        Step s = new Step();
        s.kind = Step.Kind.PLUGIN;
        s.className = ANVIL;
        s.displayName = "Anvil Smither";
        s.goals = new ArrayList<>(List.of(goals));
        return s;
    }

    static Step login() {
        Step s = new Step();
        s.kind = Step.Kind.LOGIN;
        s.world = Step.WorldChoice.PROFILE;
        return s;
    }

    static Step breakStep(int min, int max) {
        Step s = new Step();
        s.kind = Step.Kind.BREAK;
        s.minMinutes = min;
        s.maxMinutes = max;
        return s;
    }

    static Step repeat(int fromStep, int times) {
        Step s = new Step();
        s.kind = Step.Kind.REPEAT;
        s.fromStep = fromStep;
        s.times = times;
        return s;
    }

    static Goal time(int min, int max) {
        Goal g = new Goal();
        g.kind = Goal.Kind.TIME;
        g.minMinutes = min;
        g.maxMinutes = max;
        return g;
    }

    static Goal level(String skill, int level) {
        Goal g = new Goal();
        g.kind = Goal.Kind.SKILL_LEVEL;
        g.skill = skill;
        g.level = level;
        return g;
    }

    private static List<String> problems(Recipe r) {
        return RecipeValidator.problems(r, INSTALLED);
    }

    @Test public void validRecipePasses() {
        assertEquals(List.of(), problems(recipe(login(), plugin(level("SMITHING", 85), time(120, 180)), breakStep(45, 70), repeat(0, 2))));
    }

    @Test public void tooManySteps() {
        Step[] steps = new Step[51];
        for (int i = 0; i < steps.length; i++) steps[i] = login();
        assertFalse(problems(recipe(steps)).isEmpty());
    }

    @Test public void repeatTimesOutOfRange() {
        assertFalse(problems(recipe(login(), repeat(0, 0))).isEmpty());
        assertFalse(problems(recipe(login(), repeat(0, 21))).isEmpty());
    }

    @Test public void repeatFromStepMustPointBackwards() {
        assertFalse(problems(recipe(login(), repeat(1, 2))).isEmpty());
        assertFalse(problems(recipe(login(), repeat(-1, 2))).isEmpty());
    }

    @Test public void rangeMinAboveMax() {
        assertFalse(problems(recipe(breakStep(70, 45))).isEmpty());
        assertFalse(problems(recipe(plugin(time(0, 10)))).isEmpty());
    }

    @Test public void rangeOverADay() {
        assertFalse(problems(recipe(breakStep(10, 1441))).isEmpty());
    }

    @Test public void unknownPlugin() {
        Step s = plugin();
        s.className = "com.example.Other";
        assertFalse(problems(recipe(s)).isEmpty());
    }

    @Test public void pluginStepMayHaveNoGoals() {
        assertEquals(List.of(), problems(recipe(plugin())));
    }

    @Test public void skillNameMustBeAKnownSkill() {
        assertFalse(problems(recipe(plugin(level("SMITHERY", 85)))).isEmpty());
        assertEquals(List.of(), problems(recipe(plugin(level("smithing", 85)))));
    }

    @Test public void specificWorldNeedsWorldId() {
        Step s = login();
        s.world = Step.WorldChoice.SPECIFIC;
        assertFalse(problems(recipe(s)).isEmpty());
        s.worldId = 330;
        assertEquals(List.of(), problems(recipe(s)));
    }

    @Test public void fallbackFinishNeedsInstalledPlugin() {
        Recipe r = recipe(login());
        r.whenFinished = Finish.of(Finish.Kind.FALLBACK_PLUGIN);
        assertFalse(problems(r).isEmpty());
        r.whenFinished.fallbackClassName = ANVIL;
        assertEquals(List.of(), problems(r));
    }

    @Test public void emptyOrNullRecipeIsAProblem() {
        assertFalse(RecipeValidator.problems(null, INSTALLED).isEmpty());
        assertFalse(problems(recipe()).isEmpty());
    }

    @Test public void gsonRoundTrip() {
        Gson gson = new Gson();
        Recipe r = recipe(login(), plugin(level("SMITHING", 85), time(120, 180)), breakStep(45, 70), repeat(0, 2));
        Recipe back = gson.fromJson(gson.toJson(r), Recipe.class);
        assertEquals(gson.toJson(r), gson.toJson(back));
        assertEquals(List.of(), problems(back));
    }
}
