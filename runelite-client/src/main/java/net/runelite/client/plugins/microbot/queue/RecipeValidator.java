package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;
import net.runelite.api.Skill;

/** Checks a recipe before it runs. Every problem is one plain sentence the page can show. */
public final class RecipeValidator {
    static final int MAX_STEPS = 50;
    static final int MAX_REPEAT = 20;
    static final int MAX_MINUTES = 24 * 60;

    private RecipeValidator() {
    }

    public static List<String> problems(Recipe recipe, Predicate<String> isInstalledPlugin) {
        List<String> problems = new ArrayList<>();
        if (recipe == null || recipe.steps == null || recipe.steps.isEmpty()) {
            problems.add("The queue has no steps.");
            return problems;
        }
        if (recipe.steps.size() > MAX_STEPS) {
            problems.add("A queue can have at most " + MAX_STEPS + " steps.");
        }
        for (int i = 0; i < recipe.steps.size(); i++) {
            Step step = recipe.steps.get(i);
            String at = "Step " + (i + 1) + ": ";
            if (step == null || step.kind == null) {
                problems.add(at + "unknown step.");
                continue;
            }
            switch (step.kind) {
                case PLUGIN:
                    if (step.className == null || !isInstalledPlugin.test(step.className)) {
                        problems.add(at + "that plugin is not installed.");
                    }
                    if (step.goals != null) {
                        for (Goal goal : step.goals) {
                            goalProblem(goal).ifPresent(p -> problems.add(at + p));
                        }
                        if (step.goals.size() > 10) {
                            problems.add(at + "at most 10 goals.");
                        }
                    }
                    break;
                case LOGIN:
                case HOP:
                    if (step.world == null || step.world == Step.WorldChoice.SPECIFIC && (step.worldId == null || step.worldId < 300)) {
                        problems.add(at + "pick a world.");
                    } else if (step.kind == Step.Kind.HOP && step.world == Step.WorldChoice.PROFILE) {
                        problems.add(at + "a hop needs a world type or a world.");
                    }
                    break;
                case BREAK:
                    rangeProblem(step.minMinutes, step.maxMinutes).ifPresent(p -> problems.add(at + p));
                    break;
                case REPEAT:
                    if (step.times < 1 || step.times > MAX_REPEAT) {
                        problems.add(at + "repeat 1 to " + MAX_REPEAT + " times.");
                    }
                    if (step.fromStep < 0 || step.fromStep >= i) {
                        problems.add(at + "a repeat must go back to an earlier step.");
                    }
                    break;
                default:
                    break;
            }
        }
        Finish finish = recipe.whenFinished;
        if (finish == null || finish.kind == null) {
            problems.add("Choose what happens when the queue finishes.");
        } else if (finish.kind == Finish.Kind.FALLBACK_PLUGIN
                && (finish.fallbackClassName == null || !isInstalledPlugin.test(finish.fallbackClassName))) {
            problems.add("The fallback plugin is not installed.");
        }
        return problems;
    }

    private static Optional<String> goalProblem(Goal goal) {
        if (goal == null || goal.kind == null) {
            return Optional.of("unknown goal.");
        }
        switch (goal.kind) {
            case SKILL_LEVEL:
                if (!isSkill(goal.skill)) return Optional.of("unknown skill.");
                if (goal.level < 2 || goal.level > 99) return Optional.of("level must be 2 to 99.");
                return Optional.empty();
            case XP_GAINED:
                if (!isSkill(goal.skill)) return Optional.of("unknown skill.");
                if (goal.xp < 1 || goal.xp > 200_000_000L) return Optional.of("XP must be 1 to 200,000,000.");
                return Optional.empty();
            case ITEM_COUNT:
                if (goal.itemId <= 0) return Optional.of("pick an item.");
                if (goal.count < 1) return Optional.of("the item count must be at least 1.");
                if (goal.where == null) return Optional.of("choose inventory, bank or both.");
                return Optional.empty();
            case TIME:
                return rangeProblem(goal.minMinutes, goal.maxMinutes);
            default:
                return Optional.of("unknown goal.");
        }
    }

    private static Optional<String> rangeProblem(int min, int max) {
        if (min < 1 || max > MAX_MINUTES || min > max) {
            return Optional.of("times must be 1 to " + MAX_MINUTES + " minutes, shortest first.");
        }
        return Optional.empty();
    }

    /** Missing lists become empty, so a recipe from JSON with "goals": null can't break the runner. */
    public static void normalize(Recipe recipe) {
        if (recipe == null || recipe.steps == null) {
            return;
        }
        for (Step step : recipe.steps) {
            if (step != null && step.goals == null) {
                step.goals = new ArrayList<>();
            }
        }
    }

    /** {@link Skill} by name, any case; null when unknown. */
    static Skill skill(String name) {
        if (name == null) {
            return null;
        }
        try {
            return Skill.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static boolean isSkill(String name) {
        return skill(name) != null;
    }
}
