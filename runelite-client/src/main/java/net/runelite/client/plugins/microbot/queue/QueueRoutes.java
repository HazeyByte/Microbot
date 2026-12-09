package net.runelite.client.plugins.microbot.queue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;

/** The /client queue routes as plain functions: what to answer, without the HTTP plumbing. */
@Slf4j
public final class QueueRoutes {
    static final Set<String> ACTIONS = Set.of("pause", "resume", "skip", "extend", "stop");
    static final int MAX_EXTEND_MINUTES = 240;

    private QueueRoutes() {
    }

    public static final class Result {
        public final int status;
        public final Map<String, Object> body;

        Result(int status, Map<String, Object> body) {
            this.status = status;
            this.body = body;
        }

        static Result ok(Map<String, Object> body) {
            return new Result(200, body);
        }

        static Result error(int status, String message) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", false);
            body.put("error", message);
            return new Result(status, body);
        }
    }

    public static Result status(QueueRunner runner) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("queue", runner.status());
        // the Queue page lists the running steps (live edits included); absent when idle
        Recipe recipe = runner.recipeSnapshot();
        if (recipe != null) {
            body.put("recipe", recipe);
        }
        return Result.ok(body);
    }

    public static Result start(QueueRunner runner, Recipe recipe, Predicate<String> isInstalledPlugin) {
        if (recipe == null) {
            return Result.error(400, "Send a recipe");
        }
        RecipeValidator.normalize(recipe);
        List<String> problems = RecipeValidator.problems(recipe, isInstalledPlugin);
        if (!problems.isEmpty()) {
            Result result = Result.error(400, "The queue has problems");
            result.body.put("problems", problems);
            return result;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("success", true);
            body.put("runId", runner.start(recipe));
            return Result.ok(body);
        } catch (IllegalStateException e) {
            return Result.error(409, "A queue is already running");
        }
    }

    public static Result control(QueueRunner runner, String action, Integer minutes) {
        if (action == null || !ACTIONS.contains(action)) {
            return Result.error(400, "action must be pause, resume, skip, extend or stop");
        }
        if (minutes != null && (minutes < 1 || minutes > MAX_EXTEND_MINUTES)) {
            return Result.error(400, "minutes must be 1 to " + MAX_EXTEND_MINUTES);
        }
        if (!runner.isRunning()) {
            return Result.error(409, "No queue is running");
        }
        runner.control(action, minutes);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("state", runner.status().state.name());
        return Result.ok(body);
    }

    public static Result replaceSteps(QueueRunner runner, Integer fromIndex, List<Step> steps, Predicate<String> isInstalledPlugin) {
        if (fromIndex == null || steps == null) {
            return Result.error(400, "Send fromIndex and steps");
        }
        Recipe current = runner.recipeSnapshot();
        if (current == null) {
            return Result.error(409, "No queue is running");
        }
        if (fromIndex <= runner.status().stepIndex || fromIndex > current.steps.size()) {
            return Result.error(400, "Only steps after the current one can change");
        }
        List<Step> merged = new ArrayList<>(current.steps.subList(0, fromIndex));
        merged.addAll(steps);
        current.steps = merged;
        RecipeValidator.normalize(current);
        List<String> problems = RecipeValidator.problems(current, isInstalledPlugin);
        if (!problems.isEmpty()) {
            Result result = Result.error(400, "The queue has problems");
            result.body.put("problems", problems);
            return result;
        }
        try {
            runner.replaceStepsAfterCurrent(fromIndex, steps);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (IllegalStateException e) {
            return Result.error(409, e.getMessage());
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        return Result.ok(body);
    }

    /** The queue's line on the Sessions card ({@code GET /client}). */
    public static Map<String, Object> summary(QueueStatus status) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("state", status.state.name());
        if (status.runId == null) {
            return out;
        }
        out.put("runId", status.runId);
        out.put("recipeName", status.recipeName);
        out.put("label", status.label);
        out.put("stepIndex", status.stepIndex);
        out.put("stepCount", status.stepCount);
        int percent = status.goals.stream().mapToInt(g -> g.percent).max().orElse(-1);
        if (percent >= 0) {
            out.put("percent", percent);
        }
        if (status.holdReason != null) {
            out.put("holdReason", status.holdReason);
        }
        if (status.waitingForUser) {
            out.put("waitingForUser", true);
        }
        if (status.failure != null) {
            out.put("failure", status.failure);
        }
        // the last 10 for the client's Activity (the card polls this every few seconds)
        List<Map<String, Object>> events = new java.util.ArrayList<>();
        int from = Math.max(0, status.events.size() - 10);
        for (QueueStatus.Event e : status.events.subList(from, status.events.size())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("at", e.at);
            m.put("text", e.text);
            m.put("problem", e.problem);
            events.add(m);
        }
        out.put("events", events);
        return out;
    }

    /** Close client: never while the human is playing or scripts are paused; otherwise done in the background. */
    /** Logged out, closing clicks nothing in the game, so a pause or the user's mouse doesn't block it. */
    public static Result quit(boolean human, boolean paused, boolean loggedIn, Runnable doQuit) {
        if (loggedIn && human) {
            log.info("Close refused: the user is playing");
            return Result.error(409, "You're playing - close it yourself or try again");
        }
        if (loggedIn && paused) {
            log.info("Close refused: scripts are paused while logged in");
            return Result.error(409, "Scripts are paused - resume, or close it yourself");
        }
        doQuit.run();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("message", "Logging out and closing");
        return new Result(202, body);
    }
}
