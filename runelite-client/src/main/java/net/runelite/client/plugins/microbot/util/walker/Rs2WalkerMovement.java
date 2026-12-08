package net.runelite.client.plugins.microbot.util.walker;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.*;
import net.runelite.api.Point;
import net.runelite.api.annotations.Component;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldArea;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.*;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.ObjectID;
import net.runelite.api.widgets.ComponentID;
import net.runelite.client.plugins.devtools.MovementFlag;
import net.runelite.client.plugins.microbot.Microbot;
import net.runelite.client.plugins.microbot.globval.enums.InterfaceTab;
import net.runelite.client.plugins.microbot.shortestpath.*;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.CollisionMap;
import net.runelite.client.plugins.microbot.shortestpath.pathfinder.PathfinderConfig;
import net.runelite.client.plugins.microbot.util.bank.Rs2Bank;
import net.runelite.client.plugins.microbot.util.bank.enums.BankLocation;
import net.runelite.client.plugins.microbot.util.camera.Rs2Camera;
import net.runelite.client.plugins.microbot.util.coords.Rs2LocalPoint;
import net.runelite.client.plugins.microbot.util.coords.Rs2WorldArea;
import net.runelite.client.plugins.microbot.util.coords.Rs2WorldPoint;
import net.runelite.client.plugins.microbot.util.dialogues.Rs2Dialogue;
import net.runelite.client.plugins.microbot.util.equipment.Rs2Equipment;
import net.runelite.client.plugins.microbot.api.tileobject.models.TileObjectType;
import net.runelite.client.plugins.microbot.util.inventory.Rs2Inventory;
import net.runelite.client.plugins.microbot.util.inventory.Rs2ItemModel;
import net.runelite.client.plugins.microbot.util.keyboard.Rs2Keyboard;
import net.runelite.client.plugins.microbot.util.magic.Rs2Magic;
import net.runelite.client.plugins.microbot.util.magic.Rs2Spells;
import net.runelite.client.plugins.microbot.util.magic.Runes;
import net.runelite.client.plugins.microbot.util.math.Rs2Random;
import net.runelite.client.plugins.microbot.util.menu.NewMenuEntry;
import net.runelite.client.plugins.microbot.util.misc.Rs2UiHelper;
import net.runelite.client.plugins.microbot.util.npc.Rs2Npc;
import net.runelite.client.plugins.microbot.util.npc.Rs2NpcModel;
import net.runelite.client.plugins.microbot.util.player.Rs2Player;
import net.runelite.client.plugins.microbot.util.player.Rs2Pvp;
import net.runelite.client.plugins.microbot.util.leaguetransport.Rs2LeaguesTransport;
import net.runelite.client.plugins.microbot.util.leaguetransport.SeasonalTransportHandler;
import net.runelite.client.plugins.microbot.util.leaguetransport.SeasonalTransportHandlers;
import net.runelite.client.plugins.microbot.util.logging.Rs2LogRateLimit;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.event.Level;
import net.runelite.client.plugins.microbot.util.poh.PohTeleports;
import net.runelite.client.plugins.microbot.util.poh.PohTransport;
import net.runelite.client.plugins.microbot.util.tabs.Rs2Tab;
import net.runelite.client.plugins.microbot.util.leaguetransport.LeaguesRegion;
import net.runelite.client.plugins.microbot.util.tile.Rs2Tile;
import net.runelite.client.plugins.microbot.util.widget.Rs2Widget;
import net.runelite.client.plugins.microbot.util.walker.door.DoorAttemptLedger;
import net.runelite.client.plugins.microbot.util.walker.door.Rs2DoorClassifier;
import net.runelite.client.plugins.microbot.util.walker.door.DoorProbeContext;
import net.runelite.client.plugins.microbot.util.walker.door.Rs2DoorDetection;
import net.runelite.client.plugins.microbot.util.walker.door.Rs2DoorProbe;
import net.runelite.client.plugins.microbot.util.walker.door.Rs2DoorAheadResolver;
import net.runelite.client.plugins.microbot.util.walker.door.Rs2DoorGeometry;
import net.runelite.client.plugins.microbot.util.walker.geometry.RouteFinishPolicy;
import net.runelite.client.plugins.microbot.util.walker.geometry.SceneClickPolicy;
import net.runelite.client.plugins.microbot.util.walker.geometry.WalkerPathGeometry;
import net.runelite.client.plugins.microbot.util.walker.obstacle.MineableResolver;
import net.runelite.client.plugins.microbot.util.walker.obstacle.ObstacleResolution;
import net.runelite.client.plugins.microbot.util.walker.obstacle.PlannedEdge;
import net.runelite.client.plugins.microbot.util.walker.recovery.FrontierDecision;
import net.runelite.client.plugins.microbot.util.walker.recovery.RouteRecovery;
import net.runelite.client.plugins.microbot.util.walker.segment.SegmentGate;
import net.runelite.client.plugins.microbot.util.walker.recovery.TailDecision;
import net.runelite.client.plugins.microbot.util.walker.state.WalkExit;
import net.runelite.client.plugins.microbot.util.walker.state.WalkerRouteState;
import net.runelite.client.plugins.microbot.util.walker.door.Rs2DoorHandler;
import net.runelite.client.plugins.microbot.util.walker.door.Rs2WalkerAwaits;
import net.runelite.client.plugins.microbot.util.walker.door.model.AwaitTicket;
import net.runelite.client.plugins.microbot.util.walker.door.model.DoorResolution;
import net.runelite.client.plugins.microbot.util.walker.banking.Rs2WalkerBankingPlanner;
import net.runelite.client.plugins.microbot.util.walker.awaits.Rs2WalkerRuntimeAwaits;
import net.runelite.client.plugins.microbot.util.walker.puzzles.DraynorBasementSolver;
import net.runelite.client.plugins.microbot.util.walker.stall.Rs2WalkerStallPolicy;
import net.runelite.client.plugins.microbot.util.walker.transport.Rs2WalkerTransportAwaits;
import net.runelite.client.plugins.microbot.util.walker.lifecycle.Rs2WalkerLifecycleRuntime;
import net.runelite.client.plugins.skillcalculator.skills.MagicAction;
import net.runelite.client.ui.overlay.worldmap.WorldMapPoint;
import net.runelite.client.ui.overlay.worldmap.WorldMapPointManager;
import javax.inject.Named;
import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import static net.runelite.client.plugins.microbot.util.walker.Rs2WalkerDoors.*;
import static net.runelite.client.plugins.microbot.util.Global.*;
import static net.runelite.client.plugins.microbot.util.walker.Rs2Walker.*;
import static net.runelite.client.plugins.microbot.util.walker.Rs2WalkerDoors.*;
import static net.runelite.client.plugins.microbot.util.walker.Rs2WalkerTransports.*;

/**
 * The movement/click component extracted from {@code Rs2Walker} (Phase E3, 2026-08-14): minimap,
 * canvas and scene click issuance, route click-target selection, interim-target lifecycle, short
 * walks, idle nudges and stamina — the movement-family methods and their exclusive helpers, moved
 * verbatim. The route loop keeps deciding WHEN to move; this class owns HOW a movement is issued.
 * Members are package-private; the four walker classes consume each other via static imports.
 */
@lombok.extern.slf4j.Slf4j
final class Rs2WalkerMovement {

    private static WorldPoint routeClickSessionTarget;
    private static int routeClicksSinceMinimap;
    /** Aim and visible reach of the last main-route selection, for click_mode; -1 aim = plain jittered reach. */
    private static volatile int lastAimReach = -1;
    private static volatile int lastVisibleReach;
    /** Canvas tiles shrink with distance: 2026-11-07, exact 5 of 6 within 12 tiles, 5 of 10 past 20. */
    static final int ROUTE_CANVAS_REACH_TILES = 14;
    /** The anchor counts as the player's position only this close; further out it is a waypoint ahead. */
    static final int PLAYER_ON_ANCHOR_TILES = 2;
    private static int nextMinimapClickAt = ThreadLocalRandom.current().nextInt(2, 8);
    static final SceneClickPolicy SCENE_CLICKS = SceneClickPolicy.create();
    static final int SCENE_WALK_CONFIRM_TIMEOUT_MS = 600;
    static final int SCENE_WALK_CONFIRM_POLL_MS = 25;
    private Rs2WalkerMovement() {
    }

    /**
     * How far a minimap stride may reach at {@code minimapZoom}, in tiles — for EVERY zoom level, in
     * both directions. The minimap shows {@code 20 * 4 / zoom} tiles of radius (the scale
     * Perspective.localToMinimap uses), so reach follows what the user's zoom makes visible: zoomed
     * out, big strides (capped at the BFS horizon); zoomed in, short ones (a click must land inside
     * the visible circle, two tiles off the rim). An unreadable zoom falls back to the flat reach
     * the walker always had.
     */
    static int zoomAwareMinimapReach(double minimapZoom, int minTiles, int capTiles, int fallbackTiles) {
        if (minimapZoom <= 0) {
            return fallbackTiles;
        }
        int visibleRadius = (int) Math.floor(20.0 * 4.0 / minimapZoom) - 2;
        return Math.max(minTiles, Math.min(visibleRadius, capTiles));
    }

    /** The steady route click's reach: what the live zoom shows, up to {@link Rs2Walker#ROUTE_STRIDE_REACH_CAP}. */
    static int routeStrideReach() {
        return reachWithCap(ROUTE_STRIDE_REACH_CAP);
    }

    /** Shell wrapper: the live zoom read, clamped to [functional floor, BFS horizon]. */
    static int normalMinimapReach() {
        return reachWithCap(ZOOMED_OUT_MINIMAP_REACH_CAP);
    }

    private static int reachWithCap(int capTiles) {
        try {
            return zoomAwareMinimapReach(Microbot.getClient().getMinimapZoom(),
                    MIN_MINIMAP_REACH_EUCLIDEAN, capTiles, NORMAL_MINIMAP_REACH_EUCLIDEAN);
        } catch (Exception e) {
            return NORMAL_MINIMAP_REACH_EUCLIDEAN;
        }
    }

    static void markFirstMovementClick(String phase, WorldPoint target, WorldPoint at, String detail) {
        if (routeState.firstMovementClickMarked) {
            return;
        }
        long startedAt = routeState.walkSessionStartedAtMs;
        if (startedAt <= 0) {
            return;
        }
        routeState.firstMovementClickMarked = true;
        WebWalkLog.tmark(phase, System.currentTimeMillis() - startedAt, target, at, detail);
    }

    /**
     * A player retaliating against an attacker is animating and interacting, so never idle: the stall
     * recovery replanned and left them standing in the fight. Standing still in combat for the whole
     * stall threshold is a stall too, and the way out is a route click.
     */
    static boolean stallRecoveryMayClick(boolean idle, boolean moving, boolean inCombat) {
        return idle || (inCombat && !moving);
    }

    static boolean shouldRunActiveRouteIdleNudge(boolean idleNudgeDue,
                                                boolean immediateRouteTransportPending) {
        return idleNudgeDue && !immediateRouteTransportPending;
    }

    static void waitUntilIdleAfterSceneWalk(WorldPoint cancelGoal, int timeoutMs) {
        waitUntilIdleAfterSceneWalk(cancelGoal, timeoutMs, null, 0);
    }

    /**
     * Waits until idle, walk cancel, or player within {@code arrivalMaxChebyshev} Chebyshev steps of
     * {@code arrivalGoal} (same plane; see {@link WorldPoint#distanceTo2D(WorldPoint)}) — avoids burning full
     * timeout when {@code Rs2Player#isMoving()} lies during animations. Arrival uses an <em>inclusive</em> bound:
     * {@code distanceTo2D(arrivalGoal) <= arrivalMaxChebyshev} (unlike {@link #OFFSET}-style guards that use
     * {@code distanceTo2D &lt; OFFSET}). If arrival distance triggers while still
     * moving, runs a short second phase idle-only wait. Phase 2 does not run when phase 1 ends only due to the
     * outer timeout while still far from {@code arrivalGoal} (by design).
     */
    static void waitUntilIdleAfterSceneWalk(WorldPoint cancelGoal, int timeoutMs,
            WorldPoint arrivalGoal, int arrivalMaxChebyshev) {
        assert cancelGoal != null;
        assert timeoutMs > 0;
        sleepUntil(() -> {
            if (isWalkCancelled(cancelGoal)) {
                return true;
            }
            WorldPoint pl = Rs2Player.getWorldLocation();
            if (arrivalGoal != null && arrivalMaxChebyshev >= 0 && pl != null
                    && arrivalGoal.getPlane() == pl.getPlane()
                    && pl.distanceTo2D(arrivalGoal) <= arrivalMaxChebyshev) {
                return true;
            }
            return !Rs2Player.isMoving();
        }, timeoutMs);
        // Sample player once after phase 1 — rare tick skew vs isMoving(); phase 2 only refines idle after arrival exit.
        WorldPoint plAfter = Rs2Player.getWorldLocation();
        boolean withinArrival = arrivalGoal != null && arrivalMaxChebyshev >= 0 && plAfter != null
                && arrivalGoal.getPlane() == plAfter.getPlane()
                && plAfter.distanceTo2D(arrivalGoal) <= arrivalMaxChebyshev;
        if (withinArrival && Rs2Player.isMoving()) {
            sleepUntil(() -> isWalkCancelled(cancelGoal) || !Rs2Player.isMoving(),
                    POST_SCENE_WALK_IDLE_SECOND_PHASE_MS_MAX);
        }
    }

    static boolean hasMinimapRelevantMovementFlag(LocalPoint point, int[][] flagMap) {
        int data = flagMap[point.getSceneX()][point.getSceneY()];
        Set<MovementFlag> movementFlags = MovementFlag.getSetFlags(data);

        if (movementFlags.contains(MovementFlag.BLOCK_MOVEMENT_EAST)
                && Rs2Tile.isWalkable(point.dx(1)))
            return true;

        if (movementFlags.contains(MovementFlag.BLOCK_MOVEMENT_WEST)
                && Rs2Tile.isWalkable(point.dx(-1)))
            return true;

        if (movementFlags.contains(MovementFlag.BLOCK_MOVEMENT_NORTH)
                && Rs2Tile.isWalkable(point.dy(1)))
            return true;

        return movementFlags.contains(MovementFlag.BLOCK_MOVEMENT_SOUTH)
                && Rs2Tile.isWalkable(point.dy(-1));
    }

    static int computeStaminaThreshold(String playerName, long installSeed) {
        if (playerName == null || playerName.isEmpty()) {
            return STAMINA_THRESHOLD_FALLBACK;
        }
        long nameHash = mix64(playerName.toLowerCase());
        long seed = nameHash ^ installSeed;
        java.util.Random rng = new java.util.Random(seed);
        if (rng.nextDouble() < STAMINA_HARDCORE_PROBABILITY) {
            int span = STAMINA_HARDCORE_MAX - STAMINA_HARDCORE_MIN + 1;
            return STAMINA_HARDCORE_MIN + rng.nextInt(span);
        }
        int span = STAMINA_CASUAL_MAX - STAMINA_CASUAL_MIN + 1;
        return STAMINA_CASUAL_MIN + rng.nextInt(span);
    }

    static long mix64(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return h;
    }

    static int staminaThreshold() {
        String name = null;
        try {
            var player = Microbot.getClient().getLocalPlayer();
            if (player != null) name = player.getName();
        } catch (Exception ignored) {
        }
        if (name == null || name.isEmpty()) {
            return staminaThresholdCached;
        }
        if (!name.equals(staminaSeedName)) {
            staminaSeedName = name;
            staminaThresholdCached = computeStaminaThreshold(name, Microbot.getInstallSeed());
        }
        return staminaThresholdCached;
    }

    /** Side-effect free: a "could I click this?" probe must never move the user's zoom. */
    static boolean isMiniMapClickable(WorldPoint worldPoint) {
        if (worldPoint == null) {
            return false;
        }
        Point point = Rs2MiniMap.worldToMinimap(worldPoint);
        return point != null && (disableWalkerUpdate || Rs2MiniMap.isPointInsideMinimap(point));
    }

    static boolean walkRawPathMiniMapToward(List<WorldPoint> rawPath,
                                                    WorldPoint target,
                                                    WorldPoint playerLoc,
                                                    int maxEuclidean) {
        return walkRawPathMiniMapTargetToward(rawPath, target, playerLoc, maxEuclidean, -1) != null;
    }

    static WorldPoint clickMiniMapOrFallback(List<WorldPoint> rawPath,
                                                     WorldPoint target,
                                                     WorldPoint playerLoc,
                                                     int maxEuclidean,
                                                     boolean allowDirectionalFallback) {
        return clickMiniMapOrFallback(rawPath, target, playerLoc, maxEuclidean, allowDirectionalFallback, -1);
    }

    static WorldPoint clickMiniMapOrFallback(List<WorldPoint> rawPath,
                                                     WorldPoint target,
                                                     WorldPoint playerLoc,
                                                     int maxEuclidean,
                                                     boolean allowDirectionalFallback,
                                                     int rawAnchorIndex) {
        return clickMiniMapOrFallback(rawPath, target, playerLoc, maxEuclidean, allowDirectionalFallback,
                rawAnchorIndex, false);
    }

    /**
     * @param modePolicy choose the first click by {@link RouteClickModePolicy} (main route click only)
     *                   instead of the every-2-to-7-clicks minimap cadence; the fallback chain is the same
     */
    static WorldPoint clickMiniMapOrFallback(List<WorldPoint> rawPath,
                                                     WorldPoint target,
                                                     WorldPoint playerLoc,
                                                     int maxEuclidean,
                                                     boolean allowDirectionalFallback,
                                                     int rawAnchorIndex,
                                                     boolean modePolicy) {
        long passT0 = System.currentTimeMillis();
        try {
            return clickMiniMapOrFallbackInner(rawPath, target, playerLoc, maxEuclidean,
                    allowDirectionalFallback, rawAnchorIndex, modePolicy);
        } finally {
            WalkPassStats.clickIssueMs.addAndGet(System.currentTimeMillis() - passT0);
        }
    }

    private static WorldPoint clickMiniMapOrFallbackInner(List<WorldPoint> rawPath,
                                                     WorldPoint target,
                                                     WorldPoint playerLoc,
                                                     int maxEuclidean,
                                                     boolean allowDirectionalFallback,
                                                     int rawAnchorIndex,
                                                     boolean modePolicy) {
        if (target == null || playerLoc == null || target.equals(playerLoc)) {
            return null;
        }
        if (!Objects.equals(routeClickSessionTarget, Rs2Walker.getCurrentTarget())) {
            routeClickSessionTarget = Rs2Walker.getCurrentTarget();
            routeClicksSinceMinimap = 0;
            nextMinimapClickAt = ThreadLocalRandom.current().nextInt(2, 8);
        }
        boolean tryMinimapFirst;
        String firstReason;
        if (modePolicy) {
            boolean hasRoute = rawPath != null && !rawPath.isEmpty();
            int fromIdx = hasRoute
                    ? playerRouteIndex(rawPath, playerLoc, rawAnchorIndex, () -> getClosestTileIndex(rawPath, playerLoc))
                    : -1;
            int steps = hasRoute ? RouteClickModePolicy.stepsToBoundary(rawPath, fromIdx) : 0;
            tryMinimapFirst = RouteClickModePolicy.preferMinimap(steps, RouteClickModePolicy.sessionCanvasShare(),
                    ThreadLocalRandom.current().nextDouble());
            // Only paid when the minimap would otherwise win: a door scan per click is not free.
            String tightSpot = tryMinimapFirst ? tightSpotAhead(rawPath, fromIdx, playerLoc, target) : null;
            if (tightSpot != null) {
                tryMinimapFirst = false;
            }
            firstReason = tryMinimapFirst ? "open-ground"
                    : tightSpot != null ? tightSpot
                    : steps <= RouteClickModePolicy.APPROACH_STEPS ? "approach" : "share";
        } else {
            tryMinimapFirst = routeClicksSinceMinimap >= nextMinimapClickAt;
            firstReason = tryMinimapFirst ? "cadence" : "primary";
        }
        if (tryMinimapFirst && walkMiniMap(target)) {
            routeClicksSinceMinimap = 0;
            nextMinimapClickAt = ThreadLocalRandom.current().nextInt(2, 8);
            WebWalkLog.spDebug("route_minimap_click | to={} player={} cadence={}",
                    compactWorldPoint(target), compactWorldPoint(playerLoc), nextMinimapClickAt);
            logClickMode(modePolicy, "minimap", firstReason, target, playerLoc);
            return target;
        }
        WorldPoint sceneFallback = walkRawPathSceneTargetToward(rawPath, target, playerLoc,
                maxEuclidean, rawAnchorIndex);
        if (sceneFallback != null) {
            routeClicksSinceMinimap++;
            logClickMode(modePolicy, "canvas", canvasReason(tryMinimapFirst, firstReason), sceneFallback, playerLoc);
            return sceneFallback;
        }
        if ((!Rs2Walker.minimapFirstRouteClicks() || withinCanvasReach(target, playerLoc))
                && walkFastCanvasOnScreenOnly(target, true)) {
            routeClicksSinceMinimap++;
            WebWalkLog.spDebug("route_scene_click | to={} player={}",
                    compactWorldPoint(target), compactWorldPoint(playerLoc));
            logClickMode(modePolicy, "canvas", canvasReason(tryMinimapFirst, firstReason), target, playerLoc);
            return target;
        }
        if (walkMiniMap(target)) {
            routeClicksSinceMinimap = 0;
            logClickMode(modePolicy, "minimap", "fallback", target, playerLoc);
            return target;
        }
        WorldPoint rawFallback = walkRawPathMiniMapTargetToward(rawPath, target, playerLoc,
                maxEuclidean, rawAnchorIndex);
        if (rawFallback != null) {
            routeClicksSinceMinimap = 0;
            logClickMode(modePolicy, "minimap", "raw-fallback", rawFallback, playerLoc);
            return rawFallback;
        }
        if (allowDirectionalFallback && walkMiniMapToward(target, playerLoc, maxEuclidean)) {
            routeClicksSinceMinimap = 0;
            logClickMode(modePolicy, "minimap", "directional", target, playerLoc);
            return target;
        }
        return null;
    }

    /** Canvas scene search reach: the 14-tile cap with minimap-first, upstream's 32 without. */
    static int canvasSceneReach() {
        return Rs2Walker.minimapFirstRouteClicks() ? ROUTE_CANVAS_REACH_TILES : LEGACY_CANVAS_SCENE_REACH_TILES;
    }

    /** Upstream's canvas scene search reach, used with minimap-first off. */
    static final int LEGACY_CANVAS_SCENE_REACH_TILES = 32;

    /** Canvas scene search anchor: the player's own index with minimap-first, upstream's anchor without. */
    static int canvasSceneAnchor(List<WorldPoint> rawPath, WorldPoint playerLoc, int rawAnchorIndex) {
        return Rs2Walker.minimapFirstRouteClicks() ? sceneScanAnchor(rawPath, playerLoc, rawAnchorIndex) : rawAnchorIndex;
    }

    /** A radius, as the 14-tile evidence was measured; distanceTo2D's square let a diagonal click 19.8 out. */
    static boolean withinCanvasReach(WorldPoint target, WorldPoint playerLoc) {
        int dx = target.getX() - playerLoc.getX();
        int dy = target.getY() - playerLoc.getY();
        return dx * dx + dy * dy <= ROUTE_CANVAS_REACH_TILES * ROUTE_CANVAS_REACH_TILES;
    }

    /** One INFO line per route click: the menu log shows a minimap click only as "Cancel". */
    private static void logClickMode(boolean measured, String mode, String reason, WorldPoint to, WorldPoint player) {
        WebWalkLog.spInfo("click_mode | mode={} reason={} reach={} to={} player={} dist={}", mode, reason,
                consumeReachTag(measured), compactWorldPoint(to), compactWorldPoint(player),
                player.distanceTo(to));
    }

    static WorldPoint walkRawPathSceneTargetToward(List<WorldPoint> rawPath,
                                                           WorldPoint target,
                                                           WorldPoint playerLoc,
                                                           int maxEuclidean,
                                                           int rawAnchorIndex) {
        WorldPoint fallback = findFurthestSceneKnownRawPathPoint(rawPath, playerLoc,
                maxEuclidean, rawAnchorIndex);
        if (fallback == null || fallback.equals(playerLoc) || fallback.equals(target)) {
            return null;
        }
        if (walkFastCanvasOnScreenOnly(fallback, true, false)) {
            WebWalkLog.spDebug("route_scene_click_fallback | to={} requested={} player={}",
                    compactWorldPoint(fallback), compactWorldPoint(target), compactWorldPoint(playerLoc));
            alignCameraTowardWalkTarget(target);
            return fallback;
        }
        return null;
    }

    static WorldPoint walkRawPathMiniMapTargetToward(List<WorldPoint> rawPath,
                                                             WorldPoint target,
                                                             WorldPoint playerLoc,
                                                             int maxEuclidean,
                                                             int rawAnchorIndex) {
        WorldPoint fallback = findFurthestVisibleKnownRawPathPoint(rawPath, playerLoc,
                maxEuclidean, rawAnchorIndex);
        if (fallback == null || fallback.equals(playerLoc) || fallback.equals(target)) {
            return null;
        }
        if (walkMiniMap(fallback)) {
            log.info("[Walker] Minimap click target {} was outside clip; used route fallback {}", target, fallback);
            return fallback;
        }
        return null;
    }

    static boolean walkMiniMapToward(WorldPoint target, WorldPoint playerLoc, int maxEuclidean) {
        if (target == null || playerLoc == null || target.getPlane() != playerLoc.getPlane()) {
            return false;
        }

        int dx = target.getX() - playerLoc.getX();
        int dy = target.getY() - playerLoc.getY();
        double distance = Math.sqrt(dx * dx + dy * dy);
        if (distance <= 1) {
            return false;
        }

        if (walkReachableMiniMapToward(target, playerLoc, maxEuclidean)) {
            return true;
        }

        int cappedRadius = Math.max(2, maxEuclidean);
        // The scaled-radius points below are geometric guesses toward an off-clip target. Right
        // after a teleport (or when the target sits behind a wall) that guess can be an unreachable
        // tile far off the route, producing the "random click far from the path" behaviour. Only
        // click a guess that is actually reachable from the player.
        Set<WorldPoint> reachable = Rs2Tile
                .getReachableTilesFromTile(playerLoc, Math.max(2, cappedRadius)).keySet();
        int[] radii = new int[] {cappedRadius, 10, 8, 6, 4};
        for (int radius : radii) {
            if (radius >= distance) {
                continue;
            }

            double scale = radius / distance;
            WorldPoint fallback = new WorldPoint(
                    playerLoc.getX() + (int) Math.round(dx * scale),
                    playerLoc.getY() + (int) Math.round(dy * scale),
                    playerLoc.getPlane());
            if (fallback.equals(playerLoc)) {
                continue;
            }
            if (!reachable.contains(fallback)) {
                continue;
            }
            if (Rs2Walker.walkMiniMap(fallback)) {
                log.info("[Walker] Minimap click target {} was outside clip; used fallback {}", target, fallback);
                return true;
            }
        }

        return false;
    }

    // findFurthestRawPathPointMatching (pure) moved to geometry/WalkerPathGeometry (P1); this game-coupled
    // wrapper supplies the constant forward-search window and the lazy reachable-closest fallback. UNGATED —
    // it is the pure-selection unit the tests exercise; live click paths use the gated variant below.
    static WorldPoint findFurthestRawPathPointMatching(List<WorldPoint> rawPath,
                                                       WorldPoint playerLoc,
                                                       int maxEuclidean,
                                                       int rawAnchorIndex,
                                                       Predicate<WorldPoint> isCandidate) {
        return WalkerPathGeometry.findFurthestRawPathPointMatching(rawPath, playerLoc, maxEuclidean,
                rawAnchorIndex, isCandidate, ROUTE_PROGRESS_FORWARD_SEARCH_TILES,
                () -> getClosestTileIndex(rawPath, playerLoc));
    }

    /**
     * The route crosses from reachable to unreachable at some edge; that edge is impassable in reality,
     * whatever the shipped map says. Learn it so the pathfinder routes around it instead of replanning
     * the same way forever.
     * <p>
     * Refusing the click was always correct, but on its own it is not a recovery: the planner keeps
     * producing the same route, the net keeps refusing it, and the walker oscillates. Seen at Sinclair
     * Mansion, where the shipped map has no walls at all for the building — probed as n/s/e/w all open
     * on every tile the walker kept trying — while the live scene reported 330 blocked edges the static
     * map calls open. Four refusals, no progress, no escape.
     * <p>
     * The first strike blocks the edge for THIS session (see
     * {@code PathfinderConfig#learnBlockedEdge}), so the replan below routes around it immediately;
     * persistence across sessions still needs an independent second strike, which is what stops a
     * transient refusal poisoning the store. learnBlockedEdge returns false for an edge already known,
     * so the replan fires once per edge rather than on every refusal.
     */
    static void learnWalledRouteEdge(List<WorldPoint> rawPath, WorldPoint playerLoc,
                                             Map<WorldPoint, Integer> reachable) {
        WorldPoint[] edge = firstWalledRawEdge(rawPath, playerLoc, reachable,
                CLOSEST_INDEX_REACHABLE_STEP_BUDGET);
        if (edge == null) {
            return;
        }
        // A shut door is not a wall. The catalog already says this edge is crossable BY ACTION, so a
        // refused click across it means the door is closed, not that the way is blocked — and learning
        // it poisons the exact edge the route depends on. Dwarf Cannon showed this: Captain Lawgof's
        // outpost gates ship as transports 15604 and 15605 in both directions, and both were learned as
        // walled at strike 1 of 2 while the quester tried to reach him through the fence. A second
        // independent strike would have persisted them and routed around that outpost permanently.
        //
        // The sibling fix for this ("a shut transport door is not a blocked route step") taught the
        // route-step VALIDATOR the same thing; the learning path was never covered.
        if (Rs2PathApi.hasCatalogTransportEdge(edge[0], edge[1])) {
            WebWalkLog.spInfo("walled_edge_not_learned | {} -> {} — catalog transport, a shut door is not a wall",
                    compactWorldPoint(edge[0]), compactWorldPoint(edge[1]));
            return;
        }
        // The same rule for ORDINARY scene doors, which have no catalog row to hit the guard above.
        // A refused click across a shut door means the door is closed, not that the way is walled —
        // the door pipeline (and its strike-out) owns that edge. Without this, the Tithe Farm run
        // (2026-08-12) learned the lobby door edge as walled for the WHOLE SESSION one second after
        // the strike-out had deliberately scoped its own block to the walk — so the plugin's later
        // seeded walk-in would have found the door unroutable until a client restart.
        if (findDoorNearSegmentTimed(edge[0], edge[1],
                List.of("pay-toll", "pick-lock", "walk-through", "go-through", "open", "pass")) != null) {
            WebWalkLog.spInfo("walled_edge_not_learned | {} -> {} — scene door on the edge, the door pipeline owns it",
                    compactWorldPoint(edge[0]), compactWorldPoint(edge[1]));
            rememberWalledDoorEdge(edge);
            return;
        }
        // ADJACENCY, not just the exact edge. Double gates (Stronghold "Gate of War") are two wall
        // objects: only the primary wing carries the Open action; the slave wing is actionless. A raw
        // route step through the slave wing's line finds no door ON its own segment — the check above
        // passes — and the edge gets learned as walled while the door pipeline is opening the primary
        // wing one tile away. Measured 2026-08-13 14:00: edges (1875,5240)->(1876,5240) (parallel
        // beside the gate) and (1903,5242)->(1904,5243) (diagonal sharing the gate's corner) both
        // learned mid-corridor, each costing a replan. Not learning is always recoverable — the
        // refused click just falls back as before; learning wrongly poisons routing for the session.
        WalledDoorClaimPolicy.AdjacentDoor door = classifyDoorAdjacentToEdge(edge[0], edge[1], playerLoc);
        boolean claimHeld = WalledDoorClaimPolicy.isAdjacentClaimEdge(routeState.adjacentRefusalFrom,
                routeState.adjacentRefusalTo, edge[0], edge[1]);
        if (door != WalledDoorClaimPolicy.AdjacentDoor.NONE || claimHeld) {
            long now = System.currentTimeMillis();
            List<WorldPoint> edgeKey = List.of(edge[0], edge[1]);
            boolean struckOut = WalledDoorClaimPolicy.isAdjacentStrikeOutActive(
                    routeState.struckOutAdjacentDoorEdges.get(edgeKey), now);
            boolean spent = WalledDoorClaimPolicy.isAdjacentClaimSpent(routeState.adjacentRefusalFrom,
                    routeState.adjacentRefusalTo, routeState.adjacentRefusalAtMs,
                    routeState.adjacentRefusalSinceMs, edge[0], edge[1], now);
            if (WalledDoorClaimPolicy.holdsAdjacentClaim(door, struckOut, spent)) {
                WebWalkLog.spInfo("walled_edge_not_learned | {} -> {} — scene door adjacent to the edge (double-gate wing), the door pipeline owns it",
                        compactWorldPoint(edge[0]), compactWorldPoint(edge[1]));
                rememberAdjacentRefusal(edge, now);
                rememberWalledDoorEdge(edge);
                return;
            }
            boolean strikesOut = WalledDoorClaimPolicy.strikesOutAdjacentDoor(door, struckOut, spent,
                    routeState.adjacentRefusalDoorAttempted);
            if (strikesOut) {
                routeState.struckOutAdjacentDoorEdges.put(edgeKey, now);
            } else if (!struckOut) {
                routeState.struckOutAdjacentDoorEdges.remove(edgeKey);
            }
            forgetAdjacentRefusal();
            clearWalledDoorClaim();
            DoorAttemptLedger.Attempt latestAttempt = doorAttemptLedger.latestAttempt();
            if (latestAttempt != null && latestAttempt.isSameDirectedEdge(edge[0], edge[1])) {
                doorAttemptLedger.clearLatestAttempt();
            }
            if (Rs2PathApi.learnBlockedEdge(edge[0], edge[1], "route-click-walled-beside-door")) {
                doorAttemptLedger.recordWalkScopedBlock(edge[0], edge[1]);
                if (struckOut) {
                    WebWalkLog.spInfo("walled_edge_learned | {} -> {} — the door beside this wall failed to open it earlier this session, skipping the wait and routing around it for this walk (the door is tried again within {} min)",
                            compactWorldPoint(edge[0]), compactWorldPoint(edge[1]),
                            WalledDoorClaimPolicy.ADJACENT_STRIKE_OUT_MS / 60_000L);
                } else if (strikesOut && door != WalledDoorClaimPolicy.AdjacentDoor.ACTIONABLE) {
                    WebWalkLog.spInfo("walled_edge_learned | {} -> {} — the door beside this wall was tried and the step is still blocked, routing around it for this walk and skipping that door here for {} min",
                            compactWorldPoint(edge[0]), compactWorldPoint(edge[1]),
                            WalledDoorClaimPolicy.ADJACENT_STRIKE_OUT_MS / 60_000L);
                } else if (door != WalledDoorClaimPolicy.AdjacentDoor.ACTIONABLE) {
                    WebWalkLog.spInfo("walled_edge_learned | {} -> {} — the door beside this wall is open, was just tried, or cannot be used, routing around it for this walk",
                            compactWorldPoint(edge[0]), compactWorldPoint(edge[1]));
                } else {
                    WebWalkLog.spInfo("walled_edge_learned | {} -> {} — door beside this wall did not open it within {}s, routing around it for this walk",
                            compactWorldPoint(edge[0]), compactWorldPoint(edge[1]),
                            WalledDoorClaimPolicy.FRESH_MS / 1000L);
                }
                recalculatePath();
            }
            return;
        }
        // Via the Rs2PathApi wrapper rather than the config directly: it takes the pathfinder mutex,
        // which matters because the replan below runs straight after. Same return contract — true only
        // when the edge was newly blocked for this session.
        if (Rs2PathApi.learnBlockedEdge(edge[0], edge[1], "route-click-walled")) {
            WebWalkLog.spInfo("walled_edge_learned | {} -> {} — replanning around it",
                    compactWorldPoint(edge[0]), compactWorldPoint(edge[1]));
            recalculatePath();
        }
    }

    /** Hands the door-bearing walled edge to recovery so it approaches the door instead of replanning. */
    static void rememberWalledDoorEdge(WorldPoint[] edge) {
        if (doorAttemptLedger.isStruckOut(edge[0], edge[1])) {
            return;
        }
        routeState.walledDoorEdgeFrom = edge[0];
        routeState.walledDoorEdgeTo = edge[1];
        routeState.walledDoorEdgeAtMs = System.currentTimeMillis();
    }

    private static void rememberAdjacentRefusal(WorldPoint[] edge, long now) {
        long sinceMs = WalledDoorClaimPolicy.claimSinceMs(routeState.adjacentRefusalFrom,
                routeState.adjacentRefusalTo, routeState.adjacentRefusalAtMs, routeState.adjacentRefusalSinceMs,
                edge[0], edge[1], now);
        if (sinceMs != routeState.adjacentRefusalSinceMs) {
            routeState.adjacentRefusalDoorAttempted = false;
        }
        routeState.adjacentRefusalSinceMs = sinceMs;
        routeState.adjacentRefusalFrom = edge[0];
        routeState.adjacentRefusalTo = edge[1];
        routeState.adjacentRefusalAtMs = now;
    }

    private static void forgetAdjacentRefusal() {
        routeState.adjacentRefusalFrom = null;
        routeState.adjacentRefusalTo = null;
        routeState.adjacentRefusalAtMs = 0L;
        routeState.adjacentRefusalSinceMs = 0L;
        routeState.adjacentRefusalDoorAttempted = false;
    }

    /**
     * First raw-path step that leaves the player-origin BFS: {@code a} reachable, {@code b} not.
     * <p>
     * Both endpoints must sit inside the BFS budget, or "not reachable" means merely far away and the
     * edge is innocent — the same guard the refusal itself uses.
     * <p>
     * That proximity guard is Chebyshev, and the BFS budget counts STEPS, so on its own it does not
     * mean what it looks like: a tile thirteen tiles away as the crow flies can be thirty steps away
     * around a building, and it is then absent from the BFS for want of budget rather than because
     * anything blocks it. Refusing a click on that evidence is merely conservative; LEARNING a blocked
     * edge from it corrupts routing for the rest of the session.
     * <p>
     * Measured at the Port Sarim / Land's End docks: a click to (2760,3238) was refused as walled and
     * the edge (2759,3230)->(2759,3231) was learned — and nine seconds later the walker was standing on
     * (2760,3238), having simply walked there. So {@code a} must also be strictly INSIDE the frontier:
     * the BFS expands every tile below its budget, so an interior {@code a} whose neighbour {@code b} is
     * still missing proves {@code b} unreachable, whereas an {@code a} sitting AT the budget never had
     * its neighbours enumerated at all and proves nothing.
     */
    static WorldPoint[] firstWalledRawEdge(List<WorldPoint> rawPath, WorldPoint playerLoc,
                                           Map<WorldPoint, Integer> reachable, int stepBudget) {
        if (rawPath == null || rawPath.isEmpty() || playerLoc == null
                || reachable == null || reachable.isEmpty()) {
            return null;
        }
        // Deliberately no getClosestTileIndex here: that reads the scene on the client thread, and this
        // must stay pure so the decision table can cover it. The reachable set already confines the
        // answer to the player's immediate surroundings, so a full scan is both cheap and sufficient.
        final int maxDistance = stepBudget - 2;
        for (int i = 0; i + 1 < rawPath.size(); i++) {
            WorldPoint a = rawPath.get(i);
            WorldPoint b = rawPath.get(i + 1);
            if (a == null || b == null
                    || a.getPlane() != playerLoc.getPlane() || b.getPlane() != playerLoc.getPlane()) {
                continue;
            }
            // Both ends inside the BFS budget, or "unreachable" only means "far" and the edge is
            // innocent. Skip rather than stop: a route may leave and re-enter the budget.
            if (playerLoc.distanceTo2D(a) > maxDistance || playerLoc.distanceTo2D(b) > maxDistance) {
                continue;
            }
            Integer stepsToA = reachable.get(a);
            // At the budget, a's neighbours were never enumerated, so b's absence is ignorance, not a
            // wall. Only an interior a can convict the edge.
            if (stepsToA == null || stepsToA >= stepBudget) {
                continue;
            }
            if (!reachable.containsKey(b)) {
                return new WorldPoint[]{a, b};
            }
        }
        return null;
    }

    /**
     * Selects the next minimap click target from the raw route, gated on collision reachability.
     * <p>
     * Preference order:
     * <ol>
     *   <li>Furthest-forward raw point that is collision-reachable from the player. A point on the
     *       far side of a wall is Euclidean-close but not reachable within the sampled area, so it is
     *       excluded — this is what stops the walker clicking through castle walls / into buildings.</li>
     *   <li>Furthest-forward raw point that is off the loaded scene. Collision cannot be verified for
     *       unloaded tiles, but a minimap click toward a distant route point is still correct, so long
     *       outdoor routes keep flowing.</li>
     * </ol>
     * Returns {@code null} when neither exists; the caller then falls back to wall-distance nudging
     * plus {@link #findReachableRejoinRawPathPoint} rejoin handling.
     *
     * @param minimapAim aim at the edge of what the minimap shows along the route (main route click
     *                   only); falls back to the plain jittered selection when nothing qualifies
     */
    static WorldPoint selectRouteClickTarget(List<WorldPoint> rawPath, WorldPoint playerLoc,
                                                     int maxEuclidean, int rawAnchorIndex, boolean minimapAim) {
        long passT0 = System.currentTimeMillis();
        try {
            return selectRouteClickTargetInner(rawPath, playerLoc, maxEuclidean, rawAnchorIndex, minimapAim);
        } finally {
            WalkPassStats.clickSelectMs.addAndGet(System.currentTimeMillis() - passT0);
        }
    }

    /**
     * The player's own index on the raw route. processWalk's anchor is mapped from the next smoothed
     * waypoint, usually 10-22 tiles ahead, so measuring reach or approach from it skips the stretch
     * the player is about to walk.
     */
    static int playerRouteIndex(List<WorldPoint> rawPath, WorldPoint playerLoc, int rawAnchorIndex,
                                IntSupplier closestIndex) {
        if (rawAnchorIndex >= 0 && rawAnchorIndex < rawPath.size()) {
            WorldPoint anchor = rawPath.get(rawAnchorIndex);
            if (anchor != null && anchor.distanceTo(playerLoc) <= PLAYER_ON_ANCHOR_TILES) {
                return rawAnchorIndex;
            }
        }
        return closestIndex.getAsInt();
    }

    static String reachTag(int aim, int visible) {
        return aim < 0 ? "-" : aim + "/" + visible;
    }

    /** Only clicks that went through the aimed selection carry its measurement; others log "-". */
    static String clickReachTag(boolean measured, int aim, int visible) {
        return measured ? reachTag(aim, visible) : "-";
    }

    static void recordAim(int aim, int visible) {
        lastAimReach = aim;
        lastVisibleReach = visible;
    }

    /**
     * A measurement belongs to the one click its selection chose. Clearing it here stops a later click
     * that skipped selection (an instance, a different caller) from reporting it.
     */
    static String consumeReachTag(boolean measured) {
        String tag = clickReachTag(measured, lastAimReach, lastVisibleReach);
        recordAim(-1, 0);
        return tag;
    }

    /**
     * "narrow" or "door" when the route up to the click target needs tile precision, else null. The
     * corridor check reads the static collision map (cheap, any thread); the door check is one
     * client-thread scene scan, so it runs second.
     */
    static String tightSpotAhead(List<WorldPoint> rawPath, int fromIdx, WorldPoint playerLoc, WorldPoint clickTarget) {
        if (rawPath == null || rawPath.isEmpty() || playerLoc == null) {
            return null;
        }
        int window = RouteClickModePolicy.tightSpotWindow(rawPath, fromIdx, clickTarget);
        PathfinderConfig config = Rs2PathApi.getPathfinderConfig();
        CollisionMap map = config == null ? null : config.getMap();
        // An unloaded region reads as walls everywhere; treat it as open rather than as a corridor.
        if (map != null && RouteClickModePolicy.narrowAhead(rawPath, fromIdx, window,
                (x, y, z, dx, dy) -> !map.hasRegion(x, y) || map.canStep(x, y, z, dx, dy))) {
            return "narrow";
        }
        // Door test and positions in one client-thread hop: both read live scene state. One query filtered
        // by type and distance: two unfiltered whole-scene scans and sorts ran on every minimap click.
        List<WorldPoint> doors = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            List<WorldPoint> tiles = new ArrayList<>();
            for (var model : Microbot.getRs2TileObjectCache().query().fromWorldView()
                    .ofType(TileObjectType.WALL, TileObjectType.GAME).within(playerLoc, window + 1).toList()) {
                TileObject object = model.getTileObject();
                if (object != null && Rs2DoorDetection.isDoorLikeSceneObject(object)) {
                    tiles.add(object.getWorldLocation());
                }
            }
            return tiles;
        }).orElse(Collections.emptyList());
        return RouteClickModePolicy.doorAhead(rawPath, fromIdx, window, doors)
                ? "door" : null;
    }

    /** A canvas click that follows a minimap-first attempt means the minimap click failed. */
    static String canvasReason(boolean triedMinimapFirst, String firstReason) {
        return triedMinimapFirst ? "minimap-miss" : firstReason;
    }

    /**
     * Aim distance for a minimap-aimed click: a {@link RouteClickAim} draw up to the furthest route tile
     * the minimap shows. -1 keeps the plain jittered reach: when the minimap shows less of the route
     * than a useful click, the old selection (and its fallbacks) is better.
     */
    static int minimapAimReach(int maxEuclidean, int visible) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return minimapAimReach(maxEuclidean, visible, random.nextDouble() < RouteClickAim.SHORT_HOP_CHANCE,
                random.nextDouble());
    }

    static int minimapAimReach(int maxEuclidean, int visible, boolean shortHop, double u) {
        if (visible < ROUTE_CLICK_REACH_MIN_TILES) {
            return -1;
        }
        return RouteClickAim.aim(ROUTE_CLICK_REACH_MIN_TILES, Math.min(visible, maxEuclidean), shortHop, u);
    }

    private static WorldPoint selectRouteClickTargetInner(List<WorldPoint> rawPath, WorldPoint playerLoc,
                                                     int maxEuclidean, int rawAnchorIndex, boolean minimapAim) {
        if (rawPath == null || rawPath.isEmpty() || playerLoc == null) {
            routeState.lastRouteClickTier = "norawpath";
            return null;
        }
        recordAim(-1, 0);
        if (minimapAim) {
            int fromIdx = playerRouteIndex(rawPath, playerLoc, rawAnchorIndex,
                    () -> getClosestTileIndex(rawPath, playerLoc));
            Set<WorldPoint> onMinimap = RouteMinimapReach.visibleTilesLive(rawPath, fromIdx, playerLoc,
                    maxEuclidean);
            int visible = RouteMinimapReach.maxDistance(onMinimap, playerLoc);
            int aimed = minimapAimReach(maxEuclidean, visible);
            recordAim(aimed, visible);
            if (aimed >= 0) {
                // From the player, not processWalk's anchor up to 22 tiles ahead: the wall gate only works
                // next to the player, so a scan started ahead picked tiles behind walls (F2P-16: 4 -> 11 refusals).
                WorldPoint selected = selectRouteClickTargetWithRetries(rawPath, playerLoc, aimed, maxEuclidean,
                        fromIdx, tile -> onMinimap.contains(tile) && Rs2Walker.isKnownWalkableOrUnloaded(tile), false);
                if (selected != null) {
                    return selected;
                }
                recordAim(-1, visible);
            }
        }
        // Anti-ban: vary HOW FAR ALONG the route we click. Selection otherwise always returns the
        // furthest candidate inside a fixed radius, so every click covers the same tile span — a
        // deterministic signature. Varying the reach is the safe axis: it only changes how far
        // forward we pick, never sideways, so the target stays on the planned route (#20). Lateral
        // tile offsets are the wrong axis and were removed for exactly that reason (#15); lateral
        // randomness belongs inside the tile (click-point jitter), not in tile selection.
        return selectRouteClickTargetWithRetries(rawPath, playerLoc, routeClickReach(maxEuclidean), maxEuclidean,
                rawAnchorIndex, Rs2Walker::isKnownWalkableOrUnloaded, true);
    }

    /** @param retryFromPlayer false when {@code rawAnchorIndex} already is the player's route index */
    static WorldPoint selectRouteClickTargetWithRetries(List<WorldPoint> rawPath, WorldPoint playerLoc,
                                                               int jitteredReach, int maxEuclidean,
                                                               int rawAnchorIndex, Predicate<WorldPoint> isCandidate,
                                                               boolean retryFromPlayer) {
        WorldPoint selected = selectRouteClickTargetAnchored(rawPath, playerLoc, jitteredReach, rawAnchorIndex,
                isCandidate);
        if (selected == null && jitteredReach < maxEuclidean) {
            // A shortened reach must never be the reason selection fails — that would drop the click
            // onto the caller's off-route wall-nudge clamp. Retry at full reach before giving up.
            selected = selectRouteClickTargetAnchored(rawPath, playerLoc, maxEuclidean, rawAnchorIndex, isCandidate);
        }
        if (selected == null && rawAnchorIndex >= 0 && retryFromPlayer) {
            // The smoothed->raw anchor can point past the player's vicinity (stale mapping, sparse
            // smoothing, or a replanned route). The anchored forward scan then breaks immediately on
            // the Euclidean bound and yields nothing for EVERY predicate — which is exactly the
            // sel=none case that dropped route clicks onto the off-route wall-nudge clamp. Retry
            // anchored at the player's own closest raw tile before giving up.
            // Keep the jitter on this path too. The player-anchored retry fires on most first clicks
            // of a route, so using full reach here bypassed the reach variation exactly where it is
            // most visible — measured click distances clustered at 9.0-10.0 instead of spreading.
            selected = selectRouteClickTargetAnchored(rawPath, playerLoc, jitteredReach, -1, isCandidate);
            if (selected == null && jitteredReach < maxEuclidean) {
                selected = selectRouteClickTargetAnchored(rawPath, playerLoc, maxEuclidean, -1, isCandidate);
            }
            if (selected != null) {
                routeState.lastRouteClickTier = routeState.lastRouteClickTier + "@player";
            }
        }
        return selected;
    }

    /**
     * Per-click route reach, jittered below {@code maxEuclidean} so consecutive clicks do not all
     * cover the same tile span.
     * <p>
     * The floor matters: it must stay clear of {@link #INTERIM_CLOSE_TILES} or the interim
     * checkpoint clears almost immediately and the walker re-clicks constantly, producing visible
     * stop-start movement. The ceiling is the caller's reach, which is already tuned to the minimap
     * clip — going above it just produces outside-clip fallbacks.
     */
    static int routeClickReach(int maxEuclidean) {
        int floor = Math.min(ROUTE_CLICK_REACH_MIN_TILES, maxEuclidean);
        if (maxEuclidean <= floor) {
            return maxEuclidean;
        }
        return Rs2Random.betweenInclusive(floor, maxEuclidean);
    }

    static WorldPoint selectRouteClickTargetAnchored(List<WorldPoint> rawPath, WorldPoint playerLoc,
                                                             int maxEuclidean, int rawAnchorIndex,
                                                             Predicate<WorldPoint> isCandidate) {
        // Click the furthest forward point ON THE RAW ROUTE that is within minimap reach.
        //
        // A minimap click is resolved by the GAME's own pathing, so line of sight is irrelevant to
        // walking: a player clicks past a corner, through a doorway, or around a building and the
        // server routes them there. Requiring straight LOS made the walker advance corner-to-corner,
        // stopping at each one to re-aim — a visible tell, and it bought no correctness. The
        // invariant that actually matters is that the target sits ON the planned route, so wherever
        // the server routes us we still arrive on that route.
        //
        // The off-route click (3176,3428) that started this came from the caller's
        // smoothed-waypoint Euclidean clamp after selection returned null on a stale anchor — not
        // from a lack of line of sight. Pending doors/gates are handled by
        // handlePendingDoorBeforeRouteClick, not by shortening the click.
        WorldPoint forward = findFurthestRawPathPointMatchingGated(rawPath, playerLoc, maxEuclidean,
                rawAnchorIndex, isCandidate);
        if (forward != null && !forward.equals(playerLoc)) {
            routeState.lastRouteClickTier = "route";
            return forward;
        }
        routeState.lastRouteClickTier = "none";
        return null;
    }

    static WorldPoint findFurthestVisibleKnownRawPathPoint(List<WorldPoint> rawPath,
                                                           WorldPoint playerLoc,
                                                           int maxEuclidean) {
        return findFurthestVisibleKnownRawPathPoint(rawPath, playerLoc, maxEuclidean, -1);
    }

    static WorldPoint findFurthestVisibleKnownRawPathPoint(List<WorldPoint> rawPath,
                                                           WorldPoint playerLoc,
                                                           int maxEuclidean,
                                                           int rawAnchorIndex) {
        if (rawPath == null || rawPath.isEmpty() || playerLoc == null) {
            return null;
        }

        return findFurthestRawPathPointMatchingGated(rawPath, playerLoc, maxEuclidean, rawAnchorIndex,
                candidate -> !candidate.equals(playerLoc)
                        && isKnownWalkableOrUnloaded(candidate)
                        && isMiniMapClickable(candidate));
    }

    static WorldPoint findFurthestSceneKnownRawPathPoint(List<WorldPoint> rawPath,
                                                         WorldPoint playerLoc,
                                                         int maxEuclidean,
                                                         int rawAnchorIndex) {
        // Batch the bounded scene scan instead of waiting for a client frame per object/tile.
        return Microbot.getClientThread().runOnClientThreadOptional(() ->
                findFurthestScenePointOnClientThread(rawPath, playerLoc, rawAnchorIndex)).orElse(null);
    }

    private static WorldPoint findFurthestScenePointOnClientThread(List<WorldPoint> rawPath,
                                                                 WorldPoint playerLoc,
                                                                 int rawAnchorIndex) {
        if (rawPath == null || rawPath.isEmpty() || playerLoc == null) {
            return null;
        }

        // Scene reach is independent of minimap zoom and near-checkpoint click jitter.
        final int sceneReach = canvasSceneReach();
        Map<WorldPoint, Integer> reachable = Rs2Tile.getReachableTilesFromTile(playerLoc, sceneReach + 2);
        if (reachable == null || reachable.isEmpty()) {
            return null;
        }
        int anchor = WalkerPathGeometry.rawPathForwardAnchorIndex(rawPath, playerLoc,
                canvasSceneAnchor(rawPath, playerLoc, rawAnchorIndex),
                ROUTE_PROGRESS_FORWARD_SEARCH_TILES, () -> getClosestTileIndex(rawPath, playerLoc), reachable);
        if (anchor < 0) {
            return null;
        }
        int end = Math.min(rawPath.size(), anchor + sceneReach + 1);
        List<TileObject> sceneObjects = new ArrayList<>();
        Microbot.getRs2TileObjectCache().query()
                .fromWorldView()
                .ofType(TileObjectType.WALL, TileObjectType.GAME)
                .within(playerLoc, sceneReach)
                .toListOnClientThread()
                .forEach(object -> sceneObjects.add(object.getTileObject()));
        for (int i = anchor; i < end - 1; i++) {
            WorldPoint from = rawPath.get(i);
            WorldPoint to = rawPath.get(i + 1);
            if (from == null || to == null || from.getPlane() != playerLoc.getPlane()
                    || to.getPlane() != playerLoc.getPlane() || from.distanceTo2D(to) > 1
                    || !reachable.containsKey(to) || isCatalogBackedTransportSegment(rawPath, i)
                    || (!recentlyOpenedStationaryDoorOnSegment(from, to)
                        && sceneObjects.stream().filter(object -> Rs2DoorGeometry.isDoorOnSegment(object, from, to))
                            .anyMatch(object -> isPendingRouteDoorObject(object, from, to, playerLoc, sceneReach)))) {
                end = i + 1;
                break;
            }
        }
        WorldPoint furthest = WalkerPathGeometry.findFurthestRawPathPointMatching(rawPath.subList(0, end), playerLoc,
                sceneReach, anchor,
                candidate -> !candidate.equals(playerLoc)
                        && reachable.containsKey(candidate)
                        && isKnownWalkableOrUnloaded(candidate)
                        && isSceneCanvasClickable(candidate),
                ROUTE_PROGRESS_FORWARD_SEARCH_TILES, () -> anchor, reachable, sceneReach + 2);
        if (furthest == null || furthest.distanceTo2D(playerLoc) < 8) return furthest;
        int furthestIndex = rawPath.subList(0, end).lastIndexOf(furthest);
        List<WorldPoint> choices = new ArrayList<>();
        choices.add(furthest);
        for (int i = Math.max(anchor + 1, furthestIndex - 2); i < furthestIndex; i++) {
            WorldPoint candidate = rawPath.get(i);
            if (candidate.distanceTo2D(playerLoc) >= furthest.distanceTo2D(playerLoc) - 2
                    && reachable.containsKey(candidate) && isKnownWalkableOrUnloaded(candidate)
                    && isSceneCanvasClickable(candidate)) choices.add(candidate);
        }
        return choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
    }

    static boolean shouldIssueActiveRouteIdleNudge() {
        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        long now = System.currentTimeMillis();
        if (playerLoc == null || Rs2Player.isMoving() || Rs2Player.isAnimating() || Rs2Player.isInteracting()
                || Rs2LeaguesTransport.isTeleportInProgress()
                || Rs2LeaguesTransport.isLeaguesAreaTeleportPending(LEAGUES_AREA_PENDING_STALL_MAX_AGE_MS)) {
            routeState.idleNudgeLastObservedLocation = playerLoc;
            routeState.idleNudgeStationarySinceMs = now;
            return false;
        }
        // While door recovery is actively suppressed (unresolved door on the blocked edge, handlers cooling
        // down), the nudge MUST NOT fire: its forward click is not door-aware and can select a tile on the
        // far side of the closed door, which routes the player around the building and off the route. The
        // suppress branch itself walks the player to the door's near side; standing there waiting for the
        // cooldown is the correct behavior, not idleness to nudge out of.
        if (now - routeState.doorRecoverySuppressedAtMs < DOOR_SUPPRESS_NUDGE_HOLDOFF_MS) {
            routeState.idleNudgeLastObservedLocation = playerLoc;
            routeState.idleNudgeStationarySinceMs = now;
            return false;
        }
        if (hasFreshActiveDoorClaim(now)) {
            routeState.idleNudgeLastObservedLocation = playerLoc;
            routeState.idleNudgeStationarySinceMs = now;
            return false;
        }
        if (!playerLoc.equals(routeState.idleNudgeLastObservedLocation)) {
            routeState.idleNudgeLastObservedLocation = playerLoc;
            routeState.idleNudgeStationarySinceMs = now;
            return false;
        }
        if (routeState.idleNudgeStationarySinceMs <= 0L) {
            routeState.idleNudgeStationarySinceMs = now;
            return false;
        }
        return now - routeState.idleNudgeStationarySinceMs >= ACTIVE_ROUTE_IDLE_NUDGE_MS
                && now - routeState.lastActiveRouteIdleNudgeAtMs >= ACTIVE_ROUTE_IDLE_NUDGE_COOLDOWN_MS;
    }

    static boolean tryIssueRouteRecoveryClick(List<WorldPoint> rawPath,
                                                      List<WorldPoint> path,
                                                      WorldPoint target,
                                                      int configuredDistance,
                                                      String logLabel) {
        if (hasFreshActiveDoorClaim(System.currentTimeMillis())) {
            return false;
        }
        return tryIssueRouteMovementClick(rawPath, path, target, configuredDistance, logLabel,
                STALL_RECOVERY_MINIMAP_REACH_EUCLIDEAN, true);
    }

    static boolean tryIssueRouteContinuationClick(List<WorldPoint> rawPath,
                                                          List<WorldPoint> path,
                                                          WorldPoint target,
                                                          int configuredDistance) {
        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        if (playerLoc == null || path == null || path.isEmpty()) {
            return false;
        }
        if (rawPath != null && !rawPath.isEmpty()) {
            int rawIdx = getClosestTileIndex(rawPath, playerLoc);
            if (rawIdx >= 0 && hasUnresolvedDoorLikeObjectNearRawPath(rawPath,
                    rawIdx,
                    playerLoc,
                    UNREACHABLE_DOOR_RECOVERY_BACKTRACK_EDGES,
                    UNREACHABLE_DOOR_RECOVERY_LOOKAHEAD_EDGES,
                    HANDLER_RANGE)) {
                return false;
            }
        }
        int pathIdx = Math.max(0, getClosestTileIndex(path, playerLoc));
        if (hasUpcomingNearbyTransportStep(path, pathIdx, playerLoc,
                POST_TRANSPORT_RAW_SCAN_TRANSPORT_LOOKAHEAD_EDGES,
                POST_TRANSPORT_RAW_SCAN_TRANSPORT_MAX_DIST)) {
            return false;
        }
        if (target != null && TailDecision.suppressTailReclick(Rs2Player.isMoving(),
                playerLoc.distanceTo2D(target), INTERIM_CLOSE_TILES)) {
            return false;
        }
        return tryIssueRouteMovementClick(rawPath, path, target, configuredDistance, "interim close route click",
                Rs2Walker.mainRouteClickReach(normalMinimapReach()), false);
    }

    static String routeMovementClickPhase(String logLabel) {
        if ("stall recovery click".equals(logLabel)) {
            return "stall_recovery_click";
        }
        if ("active route idle nudge".equals(logLabel)) {
            return "active_route_idle_nudge";
        }
        if ("interim close route click".equals(logLabel)) {
            return "interim_close_route_click";
        }
        return "route_movement_click";
    }

    static boolean walkFastCanvasOnScreenOnly(WorldPoint worldPoint, boolean toggleRun) {
        return walkFastCanvasOnScreenOnly(worldPoint, toggleRun, true);
    }

    private static boolean walkFastCanvasOnScreenOnly(WorldPoint worldPoint, boolean toggleRun, boolean alignCamera) {
        if (worldPoint == null || SCENE_CLICKS.isSuppressed(System.currentTimeMillis())) {
            return false;
        }
        if (toggleRun) {
            requestAutoRun();
        } else {
            Rs2Player.toggleRunEnergy(false);
        }
        if (!dispatchSceneWalk(worldPoint)) {
            return false;
        }
        if (alignCamera) {
            alignCameraTowardWalkTarget(worldPoint);
        }
        return true;
    }

    static boolean dispatchSceneWalk(WorldPoint worldPoint) {
        if (Rs2Walker.isRouteCameraTurning()) {
            WebWalkLog.spDebug("scene_click_skipped | reason=camera_turning to={}", compactWorldPoint(worldPoint));
            return false;
        }
        Point canvasPoint = sceneCanvasPoint(worldPoint);
        if (canvasPoint == null) {
            return false;
        }
        Client client = Microbot.getClient();
        boolean onClientThread = Microbot.getClientThread().isClientThread();
        LocalPoint before = onClientThread ? null
                : Microbot.getClientThread().runOnClientThreadOptional(client::getLocalDestinationLocation).orElse(null);
        int canvasX = canvasPoint.getX();
        int canvasY = canvasPoint.getY();
        NewMenuEntry entry = new NewMenuEntry()
                .param0(canvasX)
                .param1(canvasY)
                .type(MenuAction.WALK)
                .identifier(0)
                .itemId(0)
                .option("Walk here");
        // Not on the client thread: the mouse would wait on the thread that is waiting on the mouse.
        if (!onClientThread && Rs2Walker.minimapFirstRouteClicks()) {
            entry.walkAim(worldPoint, Rs2WalkerMovement::sceneCanvasPoint);
        }

        Microbot.doInvoke(entry,
                new Rectangle(canvasX, canvasY, client.getCanvasWidth(), client.getCanvasHeight()));
        if (onClientThread) {
            return true;
        }
        LocalPoint[] observed = awaitSceneWalkDestination(worldPoint, before);
        SceneClickPolicy.Outcome outcome = SceneClickPolicy.classify(before, observed[0], observed[1], observed[2]);
        WebWalkLog.spInfo("scene_click_result | outcome={} errorTiles={} headingElsewhere={} to={}", outcome,
                SceneClickPolicy.destinationErrorTiles(observed[0], observed[1]), before != null,
                compactWorldPoint(worldPoint));
        if (SCENE_CLICKS.record(outcome, System.currentTimeMillis())) {
            log.info("[Walker] Scene clicks failed repeatedly; using minimap for {}ms", SceneClickPolicy.SUPPRESSION_MS);
        }
        if (outcome != SceneClickPolicy.Outcome.CONFIRMED) {
            WebWalkLog.spDebug("scene_click_unconfirmed | outcome={} errorTiles={} to={}", outcome,
                    SceneClickPolicy.destinationErrorTiles(observed[0], observed[1]), compactWorldPoint(worldPoint));
            return false;
        }
        return true;
    }

    /** Where the game is walking the player, or null when it is not. */
    static WorldPoint headingTile() {
        return Microbot.getClientThread().runOnClientThreadOptional(Rs2WalkerMovement::readHeadingTile).orElse(null);
    }

    private static WorldPoint readHeadingTile() {
        LocalPoint destination = Microbot.getClient().getLocalDestinationLocation();
        return destination == null ? null : WorldPoint.fromLocalInstance(Microbot.getClient(), destination);
    }

    static LocalPoint[] awaitSceneWalkDestination(WorldPoint worldPoint, LocalPoint before) {
        Supplier<LocalPoint[]> snapshot = () -> Microbot.getClientThread().runOnClientThreadOptional(() ->
                new LocalPoint[] {Microbot.getClient().getLocalDestinationLocation(), localPointForWorld(worldPoint),
                        Microbot.getClient().getLocalPlayer() == null ? null
                                : Microbot.getClient().getLocalPlayer().getLocalLocation()})
                .orElse(new LocalPoint[3]);
        LocalPoint[][] latest = {snapshot.get()};
        sleepUntil(() -> {
            latest[0] = snapshot.get();
            return SceneClickPolicy.isSettled(before, latest[0][0], latest[0][1], latest[0][2]);
        }, () -> { }, SCENE_WALK_CONFIRM_TIMEOUT_MS, SCENE_WALK_CONFIRM_POLL_MS);
        return latest[0];
    }

    static boolean isSceneCanvasClickable(WorldPoint worldPoint) {
        return sceneCanvasPoint(worldPoint) != null;
    }

    private static Point sceneCanvasPoint(WorldPoint worldPoint) {
        if (!Microbot.getClientThread().isClientThread()) {
            return Microbot.getClientThread().runOnClientThreadOptional(() -> sceneCanvasPoint(worldPoint))
                    .orElse(null);
        }
        LocalPoint localPoint = localPointForWorld(worldPoint);
        if (localPoint == null || !Rs2Camera.isTileOnScreen(localPoint)) {
            return null;
        }
        boolean rendered = Microbot.getClientThread().runOnClientThreadOptional(() -> {
            Client client = Microbot.getClient();
            int drawDistance = SceneClickPolicy.renderedDrawDistance(client.isGpu(),
                    client.getTopLevelWorldView().getScene().getDrawDistance());
            return SceneClickPolicy.isWithinRenderedArea(client.getCameraX(), client.getCameraY(), localPoint, drawDistance);
        }).orElse(false);
        if (!rendered) {
            return null;
        }
        Point canvasPoint = Perspective.localToCanvas(
                Microbot.getClient(), localPoint, worldPoint.getPlane());
        Rectangle viewport = new Rectangle(Microbot.getClient().getViewportXOffset(),
                Microbot.getClient().getViewportYOffset(), Microbot.getClient().getViewportWidth(),
                Microbot.getClient().getViewportHeight());
        if (!isCanvasPointInsideViewport(canvasPoint, viewport)
                || isCanvasPointCoveredByInterface(canvasPoint, Rs2UiHelper.visibleSceneOverlayBounds())) {
            return null;
        }
        return canvasPoint;
    }

    static boolean isCanvasPointInsideViewport(Point point, Rectangle viewport) {
        return point != null && viewport.contains(new Rectangle(point.getX() - 4, point.getY() - 4, 8, 8));
    }

    static boolean isCanvasPointCoveredByInterface(Point point, List<Rectangle> interfaceBounds) {
        if (point == null || interfaceBounds == null) {
            return false;
        }
        Rectangle clickArea = new Rectangle(point.getX() - 4, point.getY() - 4, 8, 8);
        for (Rectangle bounds : interfaceBounds) {
            if (bounds != null && !bounds.isEmpty() && bounds.intersects(clickArea)) {
                return true;
            }
        }
        return false;
    }

    static LocalPoint localPointForWorld(WorldPoint worldPoint) {
        if (worldPoint == null) {
            return null;
        }
        LocalPoint localPoint = LocalPoint.fromWorld(Microbot.getClient().getTopLevelWorldView(), worldPoint);
        if (Microbot.getClient().getTopLevelWorldView().isInstance() && localPoint == null) {
            localPoint = Rs2LocalPoint.fromWorldInstance(worldPoint);
        }
        return localPoint;
    }

    static WalkerState tryDirectShortWalk(WorldPoint target,
                                                  int distance,
                                                  List<WorldPoint> rawPath,
                                                  List<WorldPoint> path,
                                                  boolean inInstance) {
        long shortWalkStartedAtMs = System.currentTimeMillis();
        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        if (target == null || playerLoc == null || path == null || path.isEmpty()) {
            return WalkerState.MOVING;
        }

        WorldPoint end = path.get(path.size() - 1);
        int finishTh = tightFinishThreshold(target, end, distance);

        int initialDist = playerLoc.distanceTo(target);
        if (initialDist <= finishTh || arrivedAtBlockedGoalApproach(playerLoc, target, end, distance)) {
            setTarget(null, "rs2walker:tryDirectShortWalk:already-within-distance");
            return WalkerState.ARRIVED;
        }
        // Clicking the tile under the player moves nothing; the walk settles its endpoint instead.
        if (playerLoc.equals(end)) {
            return WalkerState.MOVING;
        }

        final int directClickMaxDistance = 13;
        if (playerLoc.getPlane() != target.getPlane() || initialDist > directClickMaxDistance) {
            return WalkerState.MOVING;
        }

        if (end == null || end.getPlane() != target.getPlane() || end.distanceTo(target) > distance) {
            return WalkerState.MOVING;
        }

        if (hasPendingExplicitTransportStepBeforeArrival(rawPath, target, distance)
                || hasPendingExplicitTransportStepBeforeArrival(path, target, distance)) {
            return WalkerState.MOVING;
        }
        if (!inInstance && hasPendingDoorLikeSceneObjectBeforeDirectClick(rawPath, path, playerLoc,
                directClickMaxDistance)) {
            log.debug("[Walker] defer tryDirectShortWalk minimap: route has pending door/gate scene object");
            return WalkerState.MOVING;
        }

        if (!inInstance && !Rs2Tile.isWalkable(end)) {
            return WalkerState.MOVING;
        }
        if (!inInstance && !Rs2Tile.isTileReachable(end)) {
            return WalkerState.MOVING;
        }
        if (!inInstance && localRouteDetoursFromComputedRoute(rawPath, end, directClickMaxDistance)) {
            return WalkerState.MOVING;
        }
        long suppressUntil = routeState.suppressTryDirectShortWalkUntilMs;
        if (suppressUntil != 0L && System.currentTimeMillis() < suppressUntil) {
            log.debug("[Walker] defer tryDirectShortWalk minimap (post door canvas nudge, {}ms window)",
                    POST_DOOR_NUDGE_SUPPRESS_TRY_DIRECT_MS);
            return WalkerState.MOVING;
        }
        Set<WorldPoint> finishZone = randomizedFinishZone(target, end, distance);
        if (finishZone.contains(playerLoc)) {
            setTarget(null, "rs2walker:tryDirectShortWalk:already-in-finish-zone");
            return WalkerState.ARRIVED;
        }
        WorldPoint heading = headingTile();
        if (RouteFinishPolicy.alreadyHeadingToFinish(heading, target, finishTh) || finishZone.contains(heading)) {
            return awaitDirectShortArrival(target, end, distance, finishTh, finishZone, false);
        }

        WorldPoint clickTile = pickFinishTile(finishZone, end);
        boolean routeBacked = rawPath != null && !rawPath.isEmpty();
        int rawAnchorIndex = routeBacked ? rawAnchorIndexForPathPosition(rawPath, path, playerLoc) : -1;
        boolean clicked;
        if (routeBacked) {
            clicked = clickRouteBackedShortWalk(rawPath, clickTile, playerLoc,
                    directClickMaxDistance - 1, rawAnchorIndex);
        } else {
            clicked = walkFastCanvasOnScreenOnly(clickTile, true);
            if (!clicked) {
                clicked = walkMiniMap(clickTile);
            }
            if (!clicked) {
                clicked = walkMiniMapToward(clickTile, playerLoc, directClickMaxDistance - 1);
            }
        }
        if (!clicked) {
            return WalkerState.MOVING;
        }

        boolean firstClick = routeState.walkSessionStartedAtMs > 0
                && !routeState.firstMovementClickMarked;
        markFirstMovementClick("first_direct_short_click", target, playerLoc,
                "routeBacked=" + routeBacked
                        + " preClickMs=" + (System.currentTimeMillis() - shortWalkStartedAtMs));

        final WorldPoint before = playerLoc;
        long movementWaitStartedAtMs = System.currentTimeMillis();
        boolean moved = sleepUntil(() -> {
            WorldPoint now = Rs2Player.getWorldLocation();
            return now != null && (now.distanceTo(target) <= finishTh || finishZone.contains(now) || !now.equals(before) || Rs2Player.isMoving());
        }, 800);
        if (firstClick) {
            WebWalkLog.tmark("direct_short_movement_wait",
                    System.currentTimeMillis() - routeState.walkSessionStartedAtMs,
                    target, Rs2Player.getWorldLocation(),
                    "waitMs=" + (System.currentTimeMillis() - movementWaitStartedAtMs)
                            + " moved=" + moved);
        }

        if (!moved) {
            WorldPoint retryPlayerLoc = Rs2Player.getWorldLocation();
            if (routeBacked && retryPlayerLoc != null) {
                int retryRawAnchorIndex = rawPathForwardAnchorIndex(rawPath, retryPlayerLoc, rawAnchorIndex);
                clicked = clickRouteBackedShortWalk(rawPath, clickTile, retryPlayerLoc,
                        directClickMaxDistance - 1, retryRawAnchorIndex);
            } else {
                clicked = walkFastCanvasWithAutoRun(clickTile);
            }
            if (!clicked) {
                return WalkerState.MOVING;
            }
            long retryWaitStartedAtMs = System.currentTimeMillis();
            boolean retryMoved = sleepUntil(() -> {
                WorldPoint now = Rs2Player.getWorldLocation();
                return now != null && (now.distanceTo(target) <= finishTh || finishZone.contains(now) || !now.equals(before) || Rs2Player.isMoving());
            }, 800);
            if (firstClick) {
                WebWalkLog.tmark("direct_short_retry_wait",
                        System.currentTimeMillis() - routeState.walkSessionStartedAtMs,
                        target, Rs2Player.getWorldLocation(),
                        "waitMs=" + (System.currentTimeMillis() - retryWaitStartedAtMs)
                                + " moved=" + retryMoved);
            }
        }

        WorldPoint afterClick = Rs2Player.getWorldLocation();
        if (afterClick != null && (afterClick.distanceTo(target) <= finishTh || finishZone.contains(afterClick)
                || arrivedAtBlockedGoalApproach(afterClick, target, end, distance))) {
            setTarget(null, "rs2walker:tryDirectShortWalk:arrived-after-click");
            return WalkerState.ARRIVED;
        }

        return awaitDirectShortArrival(target, end, distance, finishTh, finishZone, firstClick);
    }

    private static WalkerState awaitDirectShortArrival(WorldPoint target, WorldPoint end, int distance, int finishTh,
                                                       Set<WorldPoint> finishZone, boolean firstClick) {
        long arrivalWaitStartedAtMs = System.currentTimeMillis();
        boolean arrivedOrStopped = sleepUntil(() -> {
            WorldPoint now = Rs2Player.getWorldLocation();
            return now != null && (now.distanceTo(target) <= finishTh || finishZone.contains(now) || !Rs2Player.isMoving());
        }, 4000);
        if (firstClick) {
            WebWalkLog.tmark("direct_short_arrival_wait",
                    System.currentTimeMillis() - routeState.walkSessionStartedAtMs,
                    target, Rs2Player.getWorldLocation(),
                    "waitMs=" + (System.currentTimeMillis() - arrivalWaitStartedAtMs)
                            + " arrivedOrStopped=" + arrivedOrStopped);
        }

        WorldPoint afterWalk = Rs2Player.getWorldLocation();
        if (afterWalk != null && (afterWalk.distanceTo(target) <= finishTh || finishZone.contains(afterWalk)
                || arrivedAtBlockedGoalApproach(afterWalk, target, end, distance))) {
            setTarget(null, "rs2walker:tryDirectShortWalk:arrived-after-walk");
            return WalkerState.ARRIVED;
        }

        return WalkerState.MOVING;
    }

    static boolean clickRouteBackedShortWalk(List<WorldPoint> rawPath,
                                                     WorldPoint end,
                                                     WorldPoint playerLoc,
                                                     int maxEuclidean,
                                                     int rawAnchorIndex) {
        boolean directTargetInRange = shouldAttemptDirectMinimapTarget(end, playerLoc, maxEuclidean);
        if (directTargetInRange && walkFastCanvasOnScreenOnly(end, true)) {
            return true;
        }
        if (directTargetInRange && walkMiniMap(end)) {
            return true;
        }

        // distanceTo() is Chebyshev distance, while the minimap clip is effectively circular.
        // A diagonal endpoint can therefore pass the short-walk gate while being well outside the
        // clip. In that case select a normal forward raw-route point immediately instead of first
        // issuing a predictably rejected endpoint click and reporting the continuation as a fallback.
        WorldPoint routeTarget = findFurthestVisibleKnownRawPathPoint(
                rawPath, playerLoc, maxEuclidean, rawAnchorIndex);
        if (routeTarget != null
                && !routeTarget.equals(playerLoc)
                && !routeTarget.equals(end)) {
            if (directTargetInRange) {
                log.debug("[Walker] Direct short-walk target {} was outside the minimap clip; continuing via route {}",
                        end, routeTarget);
            }
            if (walkFastCanvasOnScreenOnly(routeTarget, true)) {
                return true;
            }
            if (walkMiniMap(routeTarget)) {
                return true;
            }
        }
        return walkFastCanvasOnScreenOnly(end, true);
    }

    static boolean shouldAttemptDirectMinimapTarget(WorldPoint target,
                                                    WorldPoint playerLoc,
                                                    int maxEuclidean) {
        if (target == null || playerLoc == null || maxEuclidean < 0
                || target.getPlane() != playerLoc.getPlane()) {
            return false;
        }
        long dx = (long) target.getX() - playerLoc.getX();
        long dy = (long) target.getY() - playerLoc.getY();
        long radius = maxEuclidean;
        return dx * dx + dy * dy <= radius * radius;
    }

    static boolean hasPendingExplicitTransportStepBeforeArrival(List<WorldPoint> path,
                                                                        WorldPoint target,
                                                                        int distance) {
        return hasPendingRouteStepBeforeArrival(path, target, distance, i -> isCatalogBackedTransportSegment(path, i));
    }

    static boolean hasPendingRouteStepBeforeArrival(List<WorldPoint> path,
                                                    WorldPoint target,
                                                    int distance,
                                                    java.util.function.IntPredicate routeStepAtIndex) {
        if (path == null || path.size() < 2 || routeStepAtIndex == null) {
            return false;
        }

        for (int i = 0; i < path.size() - 1; i++) {
            WorldPoint point = path.get(i);
            if (target != null && point != null && point.distanceTo(target) <= distance) {
                return false;
            }
            if (routeStepAtIndex.test(i)) {
                return true;
            }
        }
        return false;
    }

    static boolean localRouteDetoursFromComputedRoute(List<WorldPoint> rawPath,
                                                              WorldPoint end,
                                                              int directClickMaxDistance) {
        if (rawPath == null || rawPath.size() < 2 || end == null) {
            return false;
        }

        WorldPoint playerLoc = Rs2Player.getWorldLocation();
        if (playerLoc == null || playerLoc.getPlane() != end.getPlane()) {
            return false;
        }

        int rawStart = getClosestTileIndex(rawPath, playerLoc);
        if (rawStart < 0 || rawStart >= rawPath.size() - 1) {
            return false;
        }

        int rawEnd = -1;
        for (int i = rawStart; i < rawPath.size(); i++) {
            WorldPoint point = rawPath.get(i);
            if (point == null || point.getPlane() != end.getPlane()) {
                break;
            }
            if (point.equals(end)) {
                rawEnd = i;
                break;
            }
        }
        if (rawEnd < 0) {
            return false;
        }

        int computedSteps = rawEnd - rawStart;
        if (computedSteps <= 0) {
            return false;
        }

        final int detourSlackTiles = 4;
        int searchDistance = Math.max(directClickMaxDistance * 3, computedSteps + detourSlackTiles + 1);
        Integer localSteps = Rs2Tile.getReachableTilesFromTile(playerLoc, searchDistance).get(end);
        return localSteps == null || localSteps > computedSteps + detourSlackTiles;
    }


    static int interimPreclickTiles() {
        try {
            return interimPreclickTiles(Rs2Player.isRunEnabled());
        } catch (Exception e) {
            return INTERIM_PRECLICK_TILES;
        }
    }

    static int interimPreclickTiles(boolean runEnabled) {
        return runEnabled ? INTERIM_RUN_PRECLICK_TILES : INTERIM_PRECLICK_TILES;
    }

    static boolean shouldClearInterimTarget(WorldPoint interim,
                                            WorldPoint playerLoc,
                                            long setAtMs,
                                            long lastProgressAtMs,
                                            long nowMs) {
        return shouldClearInterimTarget(interim, playerLoc, setAtMs, lastProgressAtMs, nowMs, Integer.MAX_VALUE);
    }

    /**
     * @param bestDistanceSeen closest the player has been to {@code interim} while holding it, or
     *                         {@link Integer#MAX_VALUE} when unknown (then the abandon check is inert).
     */
    static boolean shouldClearInterimTarget(WorldPoint interim,
                                            WorldPoint playerLoc,
                                            long setAtMs,
                                            long lastProgressAtMs,
                                            long nowMs,
                                            int bestDistanceSeen) {
        if (interim == null) {
            return false;
        }
        if (playerLoc == null || playerLoc.getPlane() != interim.getPlane()) {
            return true;
        }
        if (playerLoc.distanceTo2D(interim) <= INTERIM_CLOSE_TILES) {
            return true;
        }
        // An interim the player is walking AWAY from is dead, and nothing else here notices.
        // interimLastProgressAtMs is renewed whenever the ROUTE INDEX advances, so a player making
        // honest progress along the route — in the opposite direction to a checkpoint the route has
        // since moved past — renews the interim every pass and the stale-progress escape can never
        // fire. Measured: interim held at (2973,3350) while the player walked 2961,3349 -> 2960,3343,
        // moving=true throughout, renewed until interimAgeMs=9999 and only then "expired" — with a
        // transport dispatch waiting behind it the whole time.
        if (bestDistanceSeen != Integer.MAX_VALUE
                && playerLoc.distanceTo2D(interim) > bestDistanceSeen + INTERIM_ABANDON_MARGIN_TILES) {
            return true;
        }
        if (lastProgressAtMs > 0L && nowMs - lastProgressAtMs > INTERIM_PROGRESS_TIMEOUT_MS) {
            return true;
        }
        return setAtMs > 0L && nowMs - setAtMs > INTERIM_MAX_AGE_MS;
    }

    static int distanceToInterimOrMax(WorldPoint interim, WorldPoint playerLoc) {
        if (interim == null || playerLoc == null || interim.getPlane() != playerLoc.getPlane()) {
            return Integer.MAX_VALUE;
        }
        return playerLoc.distanceTo2D(interim);
    }

    static void recordInterimDistanceProgress(WorldPoint interim, WorldPoint playerLoc, long nowMs) {
        int distance = distanceToInterimOrMax(interim, playerLoc);
        if (distance < routeState.interimLastDistanceToTarget) {
            routeState.interimLastDistanceToTarget = distance;
            routeState.interimLastProgressAtMs = nowMs;
        }
    }

    static boolean clearInterimTargetIfReachedOrExpired(WorldPoint playerLoc,
                                                                 List<WorldPoint> path,
                                                                 long nowMs) {
        WorldPoint interim = routeState.interimTargetWp;
        recordInterimDistanceProgress(interim, playerLoc, nowMs);
        if (interim != null && path != null && !path.isEmpty()) {
            int bestIdxNow = getClosestTileIndex(path, playerLoc);
            if (bestIdxNow > routeState.interimLastBestPathIdx) {
                routeState.interimLastBestPathIdx = bestIdxNow;
                routeState.interimLastProgressAtMs = nowMs;
            }
        }
        boolean readyForNextClick = interim != null && playerLoc != null
                && interim.getPlane() == playerLoc.getPlane()
                && playerLoc.distanceTo2D(interim) <= interimPreclickTiles()
                && nowMs - routeState.interimSetAtMs >= INTERIM_RETARGET_COOLDOWN_MS;
        if (!readyForNextClick && !shouldClearInterimTarget(interim, playerLoc, routeState.interimSetAtMs,
                routeState.interimLastProgressAtMs, nowMs, routeState.interimLastDistanceToTarget)) {
            return false;
        }
        String reason;
        if (playerLoc == null || interim == null || playerLoc.getPlane() != interim.getPlane()) {
            reason = "invalid";
        } else if (readyForNextClick || playerLoc.distanceTo2D(interim) <= INTERIM_CLOSE_TILES) {
            reason = "close";
        } else if (routeState.interimLastDistanceToTarget != Integer.MAX_VALUE
                && playerLoc.distanceTo2D(interim)
                > routeState.interimLastDistanceToTarget + INTERIM_ABANDON_MARGIN_TILES) {
            reason = "moving-away";
        } else if (routeState.interimLastProgressAtMs > 0L && nowMs - routeState.interimLastProgressAtMs > INTERIM_PROGRESS_TIMEOUT_MS) {
            reason = "stale-progress";
        } else {
            reason = "expired";
        }
        clearInterimTarget(reason);
        return true;
    }

    static boolean shouldYieldForInterimCheckpoint(List<WorldPoint> path) {
        return routeState.interimTargetWp != null
                && !clearInterimTargetIfReachedOrExpired(
                        Rs2Player.getWorldLocation(), path, System.currentTimeMillis());
    }

    static boolean shouldYieldForActiveRecoveryInterim(WorldPoint interim,
                                                       WorldPoint playerLoc,
                                                       long setAtMs,
                                                       long lastProgressAtMs,
                                                       long nowMs,
                                                       int bestDistanceSeen,
                                                       long lastMovedAtMs,
                                                       long lastRecoveryClickAtMs,
                                                       boolean playerMoving) {
        if (interim == null) {
            return false;
        }
        if (shouldClearInterimTarget(
                interim, playerLoc, setAtMs, lastProgressAtMs, nowMs, bestDistanceSeen)) {
            return false;
        }
        if (shouldDeferRouteWorkForActiveInterim(interim,
                playerLoc,
                setAtMs,
                lastProgressAtMs,
                nowMs,
                bestDistanceSeen,
                lastMovedAtMs,
                playerMoving,
                INTERIM_CLOSE_TILES)) {
            return true;
        }
        return isRecentEvent(nowMs, lastRecoveryClickAtMs, RECOVERY_MOVEMENT_IN_FLIGHT_MS);
    }

    static boolean shouldYieldForActiveRecoveryInterim(WorldPoint playerLoc,
                                                               List<WorldPoint> path,
                                                               long nowMs) {
        WorldPoint interim = routeState.interimTargetWp;
        if (interim == null) {
            return false;
        }
        recordInterimDistanceProgress(interim, playerLoc, nowMs);
        if (playerLoc != null && path != null && !path.isEmpty()) {
            int bestIdxNow = getClosestTileIndex(path, playerLoc);
            if (bestIdxNow > routeState.interimLastBestPathIdx) {
                routeState.interimLastBestPathIdx = bestIdxNow;
                routeState.interimLastProgressAtMs = nowMs;
            }
        }
        return shouldYieldForActiveRecoveryInterim(interim,
                playerLoc,
                routeState.interimSetAtMs,
                routeState.interimLastProgressAtMs,
                nowMs,
                routeState.interimLastDistanceToTarget,
                routeState.lastMovedTimeMs,
                routeState.lastUnreachableRecoveryClickAtMs,
                Rs2Player.isMoving());
    }

    static boolean shouldYieldForActiveRouteInterim(WorldPoint playerLoc,
                                                            List<WorldPoint> path,
                                                            long nowMs) {
        WorldPoint interim = routeState.interimTargetWp;
        if (interim == null) {
            return false;
        }
        recordInterimDistanceProgress(interim, playerLoc, nowMs);
        if (playerLoc != null && path != null && !path.isEmpty()) {
            int bestIdxNow = getClosestTileIndex(path, playerLoc);
            if (bestIdxNow > routeState.interimLastBestPathIdx) {
                routeState.interimLastBestPathIdx = bestIdxNow;
                routeState.interimLastProgressAtMs = nowMs;
            }
        }
        return shouldDeferRouteWorkForActiveInterim(interim,
                playerLoc,
                routeState.interimSetAtMs,
                routeState.interimLastProgressAtMs,
                nowMs,
                routeState.interimLastDistanceToTarget,
                routeState.lastMovedTimeMs,
                Rs2Player.isMoving(),
                INTERIM_CLOSE_TILES);
    }

    static void clearInterimTarget(String reason) {
        WorldPoint old = routeState.interimTargetWp;
        if (old != null) {
            if ("close".equals(reason)) {
                WebWalkLog.spDebug("interim_clear | reason={} interim={}", reason, compactWorldPoint(old));
            } else {
                WebWalkLog.spInfo("interim_clear | reason={} interim={}", reason, compactWorldPoint(old));
            }
        }
        routeState.interimTargetWp = null;
        routeState.interimTargetIdx = -1;
        routeState.interimSetAtMs = 0L;
        routeState.interimLastProgressAtMs = 0L;
        routeState.interimLastBestPathIdx = -1;
        routeState.interimLastDistanceToTarget = Integer.MAX_VALUE;
        routeState.interimLastRetargetAtMs = 0L;
    }

    /**
     * Ceiling for how long the inventory-only path may be before a "close" target (&le;100
     * chebyshev) loses its right to skip the bank compare. 3x straight-line absorbs honest
     * wall-hugging and indoor zigzags; the 60-tile floor keeps tiny distances from tripping
     * on ordinary detours around buildings. Anything above this is a real detour — a gate the
     * player lacks the item/fare for — and the banked flow must get its chance to fetch it.
     */
    static int shortWalkDirectPathCeiling(int chebyshevDistance) {
        return Math.max(60, chebyshevDistance * 3);
    }

    /** An anchor past the canvas search would find nothing and send a tight spot to the minimap. */
    static int sceneScanAnchor(List<WorldPoint> rawPath, WorldPoint playerLoc, int rawAnchorIndex) {
        return playerRouteIndex(rawPath, playerLoc, rawAnchorIndex, () -> getClosestTileIndex(rawPath, playerLoc));
    }

    /** Reads live collision, so it runs on the client thread; a failed read says the tile is not seen. */
    static boolean seesTile(WorldPoint from, WorldPoint to) {
        return Microbot.getClientThread().runOnClientThreadOptional(() -> from.toWorldArea().hasLineOfSightTo(
                Microbot.getClient().getTopLevelWorldView(), to.toWorldArea())).orElse(false);
    }
}
