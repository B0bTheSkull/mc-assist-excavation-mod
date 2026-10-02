package com.b0btheskull.assistExcavation.client.autoclear;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The core of the Baritone bridge, purely through reflection so the mod compiles and runs with no
 * Baritone present (no compile dependency, no jar in libs/). Baritone is reached via its stable
 * command interface — resolve IBaritone, get its command manager, run "mine ...", "stop",
 * "set ..." — the surface shared across the various 26.x Baritone forks. {@link BaritoneRegion}
 * builds Region Clear's selection/builder calls on top of the helpers here; between them, these two
 * classes are the only code that touches Baritone.
 *
 * <h2>Obfuscated forks</h2>
 * Some 26.2 builds (dysnasia/baritone-26.2) ship with method names minified — every method on
 * {@code IBaritone} is {@code a()}, {@code ICommandManager.execute} is {@code a(String)}, and so on.
 * Looking methods up by name fails outright there. So every lookup goes through
 * {@link #resolve}, which tries the readable name first and falls back to matching on
 * <em>signature</em>: parameter types exactly, return type by assignability. Class names and field
 * names survive obfuscation (Baritone's own settings system needs them), so the interface types are
 * reliable anchors even when the methods are not.
 *
 * <p>Two lookups cannot be made unambiguous by signature alone, and both are handled specially
 * rather than guessed at:
 * <ul>
 *   <li>{@code IBaritoneProcess} declares two no-arg boolean methods — {@code isActive()} and
 *       {@code isTemporary()}. Both are side-effect-free getters, so we probe: right after a mine or
 *       build starts, whichever candidate reads {@code true} is {@code isActive()} (neither process
 *       is ever "temporary"). See {@link #processActive}.
 *   <li>{@code IPathingBehavior} declares three no-arg booleans, one of which is
 *       {@code cancelEverything()} — probing it would cancel the run. We never touch them under
 *       obfuscation. Instead we read its no-arg {@code Optional<Double>} methods
 *       ({@code ticksRemainingInSegment} / {@code estimatedTicksToGoal}); both are empty when idle
 *       and present when pathing, so either one answers the question without disambiguation.
 * </ul>
 *
 * <p>All method handles are resolved against Baritone's <em>interfaces</em>, never against the
 * concrete return types — under obfuscation {@code IBaritone.getCommandManager()} is declared to
 * return the impl class {@code baritone.command.manager.CommandManager}, which may not be public;
 * looking the method up there would blow up with IllegalAccessException at invoke time.
 *
 * <p>This is a hard isolation boundary: every reflective call catches {@link Throwable}, logs once, and
 * reports the bridge unavailable. That is deliberate. {@code Class.forName("baritone.api.BaritoneAPI")}
 * runs Baritone's static initializer (it resolves its provider via a ServiceLoader), so a broken /
 * partial / mismatched fork can throw an {@link Error} (ExceptionInInitializerError, NoClassDefFoundError,
 * ServiceConfigurationError) rather than a {@link ReflectiveOperationException}. Catching only the
 * latter would let those escape into the client tick / render loop and crash the game — the exact
 * failure this bridge exists to prevent. So we degrade to "Auto-Clear needs Baritone" instead.
 */
@Environment(EnvType.CLIENT)
public final class BaritoneBridge {
    static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");

    static final Class<?>[] NO_ARGS = new Class<?>[0];

    // Tri-state resolve cache: null = not tried, TRUE/FALSE = outcome of tryResolve().
    private static Boolean resolved = null;

    // Core (required): BaritoneAPI.getProvider() -> getPrimaryBaritone() -> getCommandManager() -> execute(String)
    private static Method getProvider;
    private static Method getPrimaryBaritone;
    private static Method getCommandManager;
    private static Method execute;
    // Optional (best-effort): idle detection + a process-API mine fallback.
    private static Method getMineProcess;
    private static Method processIsActive;
    private static Method mineByName;
    private static Method getPathingBehavior;
    private static Method isPathing;

    /** isActive()/isTemporary() candidates, pending the probe in {@link #processActive}. */
    private static List<Method> processActiveCandidates;
    /** No-arg Optional-returning IPathingBehavior methods, used when isPathing() can't be named. */
    private static List<Method> pathingProgressSignals;
    /** True when idle detection is running on the degraded (probe / pathing-only) signals. */
    private static boolean coarseIdleSignal = false;

    private static boolean warnedExecute = false;

    private BaritoneBridge() {
    }

    /** Whether Baritone is present and its API resolved. Cheap after the first call (cached). */
    public static boolean isAvailable() {
        if (resolved == null) {
            resolved = tryResolve();
        }
        return resolved && baritone() != null;
    }

    /**
     * True when the "no targets left" signal is the degraded one (an obfuscated fork, where we are
     * probing for isActive() or reading pathing progress instead). Mining can look briefly idle
     * between path segments on this signal, so callers should require a longer idle confirmation.
     */
    public static boolean idleSignalIsCoarse() {
        return coarseIdleSignal;
    }

    private static boolean tryResolve() {
        try {
            Class<?> api = Class.forName("baritone.api.BaritoneAPI");
            Class<?> iProvider = Class.forName("baritone.api.IBaritoneProvider");
            Class<?> iBaritone = Class.forName("baritone.api.IBaritone");
            Class<?> iCommandManager = Class.forName("baritone.api.command.manager.ICommandManager");

            getProvider = resolve(api, "getProvider", iProvider, NO_ARGS);
            getPrimaryBaritone = resolve(iProvider, "getPrimaryBaritone", iBaritone, NO_ARGS);
            getCommandManager = resolve(iBaritone, "getCommandManager", iCommandManager, NO_ARGS);
            execute = resolve(iCommandManager, "execute", boolean.class, new Class<?>[]{String.class});

            if (getProvider == null || getPrimaryBaritone == null || getCommandManager == null || execute == null) {
                LOGGER.info("Baritone found but its command API did not resolve (provider={} primary={} cmdMgr={} execute={});"
                                + " Auto-Clear disabled", getProvider != null, getPrimaryBaritone != null,
                        getCommandManager != null, execute != null);
                return false;
            }

            resolveIdleSignals(iBaritone);

            LOGGER.info("Baritone API resolved (idle signal: {})", coarseIdleSignal ? "degraded/probed" : "direct");
            return true;
        } catch (Throwable t) {
            // Includes ClassNotFoundException (no Baritone) and any Error from static init on a broken
            // fork. Cache FALSE so we never retry-and-rethrow, and the feature stays disabled cleanly.
            LOGGER.info("Baritone API unavailable ({}); Auto-Clear disabled until a working Baritone is installed",
                    t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Resolve the optional idle-detection surface. A failure anywhere here (including a LinkageError
     * from a return type that won't load) must NOT disable the resolved core.
     */
    private static void resolveIdleSignals(Class<?> iBaritone) {
        try {
            // Resolved on the IBaritoneProcess interface, so the same handle answers for the mine
            // process (Auto-Clear) and the builder process (Region Clear).
            Class<?> iProcess = Class.forName("baritone.api.process.IBaritoneProcess");
            processIsActive = named(iProcess, "isActive", boolean.class, NO_ARGS);
            if (processIsActive == null) {
                // isActive() and isTemporary() are indistinguishable by signature. Both are pure
                // getters, so collect them and let processActive() probe which is which at runtime.
                processActiveCandidates = resolveAll(iProcess, boolean.class, NO_ARGS);
                if (processActiveCandidates.isEmpty()) {
                    processActiveCandidates = null;
                }
            }
            Class<?> iMineProcess = Class.forName("baritone.api.process.IMineProcess");
            getMineProcess = resolve(iBaritone, "getMineProcess", iMineProcess, NO_ARGS);
            if (getMineProcess != null) {
                // Process-API mine fallback. Signature varies across forks (some take a
                // BlockOptionalMetaLookup we can't build reflectively), so name-based only.
                mineByName = named(iMineProcess, "mineByName", null, new Class<?>[]{int.class, String[].class});
            }
        } catch (Throwable ignored) {
            // leave whichever resolved; the ones that didn't stay null and are guarded at use.
        }

        try {
            Class<?> iPathing = Class.forName("baritone.api.behavior.IPathingBehavior");
            getPathingBehavior = resolve(iBaritone, "getPathingBehavior", iPathing, NO_ARGS);
            if (getPathingBehavior != null) {
                isPathing = named(iPathing, "isPathing", boolean.class, NO_ARGS);
                if (isPathing == null) {
                    // Do NOT signature-probe the booleans here: one of them is cancelEverything().
                    // The no-arg Optional<Double> getters are safe and all mean "path in progress".
                    pathingProgressSignals = resolveAll(iPathing, Optional.class, NO_ARGS);
                    if (pathingProgressSignals.isEmpty()) {
                        pathingProgressSignals = null;
                    }
                }
            }
        } catch (Throwable ignored) {
            getPathingBehavior = null;
            isPathing = null;
            pathingProgressSignals = null;
        }

        coarseIdleSignal = (processIsActive == null);
    }

    /** Look a method up by its readable name only, checking the return type. Null if absent. */
    static Method named(Class<?> owner, String name, Class<?> returnType, Class<?>[] params) {
        try {
            Method m = owner.getMethod(name, params);
            if (returnType == null || compatible(returnType, m.getReturnType())) {
                return m;
            }
        } catch (Throwable ignored) {
            // obfuscated build, or a fork without this method
        }
        return null;
    }

    /**
     * Resolve a method by readable name, falling back to a unique signature match (exact parameter
     * types, return type by assignability). Returns null if nothing matches or the match is
     * ambiguous — an ambiguous guess is worse than a disabled feature.
     */
    static Method resolve(Class<?> owner, String name, Class<?> returnType, Class<?>[] params) {
        Method byName = named(owner, name, returnType, params);
        if (byName != null) {
            return byName;
        }
        List<Method> matches = resolveAll(owner, returnType, params);
        if (matches.size() == 1) {
            return matches.get(0);
        }
        if (matches.size() > 1) {
            LOGGER.warn("Baritone: {}.{} is ambiguous by signature ({} candidates); leaving it unresolved",
                    owner.getSimpleName(), name, matches.size());
        }
        return null;
    }

    /** Every public method on {@code owner} with exactly these parameters and a compatible return. */
    static List<Method> resolveAll(Class<?> owner, Class<?> returnType, Class<?>[] params) {
        List<Method> matches = new ArrayList<>();
        for (Method m : owner.getMethods()) {
            if (m.isSynthetic() || m.isBridge() || m.getDeclaringClass() == Object.class) {
                continue;
            }
            if (!Arrays.equals(m.getParameterTypes(), params)) {
                continue;
            }
            if (returnType != null && !compatible(returnType, m.getReturnType())) {
                continue;
            }
            matches.add(m);
        }
        return matches;
    }

    private static boolean compatible(Class<?> want, Class<?> got) {
        return want.isPrimitive() ? want == got : want.isAssignableFrom(got);
    }

    /** The primary IBaritone instance, or null if unavailable / not in a world yet. */
    static Object baritone() {
        if (getProvider == null || getPrimaryBaritone == null) {
            return null;
        }
        try {
            Object provider = getProvider.invoke(null);
            return provider == null ? null : getPrimaryBaritone.invoke(provider);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Run a Baritone command (no leading '#'; that prefix is chat-layer only). */
    static boolean run(Object baritone, String command) {
        try {
            Object cm = getCommandManager.invoke(baritone);
            Object ok = execute.invoke(cm, command);
            return !(ok instanceof Boolean) || (Boolean) ok;
        } catch (Throwable t) {
            if (!warnedExecute) {
                LOGGER.warn("Baritone command '{}' failed via reflection", command, t);
                warnedExecute = true;
            }
            return false;
        }
    }

    /**
     * Start Baritone mining the given block ids. Sets exploreForBlocks first, then issues
     * "mine [quantity] id id ...". Falls back to the process API (mineByName) if the command
     * is rejected. Returns true if a mine was started.
     */
    public static boolean startMine(List<String> blockIds, int quantity, boolean explore) {
        Object b = baritone();
        if (b == null || blockIds == null || blockIds.isEmpty()) {
            return false;
        }
        // Setting names are real field names even on obfuscated forks (Baritone's own settings
        // system reads them reflectively), so "set <name> <value>" survives minification.
        run(b, "set exploreForBlocks " + explore);
        StringBuilder sb = new StringBuilder("mine ");
        if (quantity > 0) {
            sb.append(quantity).append(' ');
        }
        sb.append(String.join(" ", blockIds));
        if (run(b, sb.toString())) {
            return true;
        }
        // Fallback: drive the mine process directly.
        if (getMineProcess != null && mineByName != null) {
            try {
                Object mp = getMineProcess.invoke(b);
                if (mp != null) {
                    mineByName.invoke(mp, quantity, blockIds.toArray(new String[0]));
                    return true;
                }
            } catch (Throwable t) {
                LOGGER.warn("Baritone mineByName fallback failed", t);
            }
        }
        return false;
    }

    /** Stop all Baritone activity. */
    public static void stop() {
        Object b = baritone();
        if (b != null) {
            run(b, "stop");
        }
    }

    /** Pause Baritone where it stands; {@link #resume()} picks the same process back up. */
    public static void pause() {
        Object b = baritone();
        if (b != null) {
            run(b, "pause");
        }
    }

    /** Resume after {@link #pause()}. */
    public static void resume() {
        Object b = baritone();
        if (b != null) {
            run(b, "resume");
        }
    }

    /**
     * Whether Baritone is still actively pathing/mining. Returns true if EITHER the mine process
     * or the pathing behaviour reports active; false only when at least one signal resolved and
     * all resolved signals say "not working". If nothing resolved, returns true so we never
     * falsely report "done".
     *
     * <p>On an obfuscated fork this also doubles as the probe that calibrates which
     * {@code IBaritoneProcess} boolean is {@code isActive()} — call it every tick, including during
     * the caller's startup grace period, so the probe gets a chance to see a running mine.
     */
    public static boolean isActive() {
        Object b = baritone();
        if (b == null) {
            return false;
        }
        boolean known = false;

        Object mp = null;
        if (getMineProcess != null) {
            try {
                mp = getMineProcess.invoke(b);
            } catch (Throwable ignored) {
                // fall through to the pathing signal
            }
        }
        Boolean mining = processActive(mp);
        if (Boolean.TRUE.equals(mining)) {
            return true;
        }
        known |= mining != null;

        Boolean pathing = pathingSignal(b);
        if (Boolean.TRUE.equals(pathing)) {
            return true;
        }
        known |= pathing != null;

        return !known; // known && both-not-working -> idle (false); nothing resolved -> active (true)
    }

    /** Whether Baritone is executing a path right now. False when it isn't, or when that can't be read. */
    public static boolean isPathing() {
        Object b = baritone();
        return b != null && Boolean.TRUE.equals(pathingSignal(b));
    }

    /**
     * Whether a Baritone process reports itself active: TRUE/FALSE, or null while the signal can't
     * be read. On an obfuscated build this is also the probe: isActive() reads true while a process
     * runs and isTemporary() is always false for mine and build, so the first candidate seen true IS
     * isActive(). Until one is, the answer stays "unknown" so an uncalibrated run is never called idle.
     */
    static Boolean processActive(Object process) {
        if (process == null) {
            return null;
        }
        if (processIsActive != null) {
            try {
                Object a = processIsActive.invoke(process);
                return a instanceof Boolean ? (Boolean) a : null;
            } catch (Throwable ignored) {
                return null;
            }
        }
        if (processActiveCandidates != null) {
            for (Method candidate : processActiveCandidates) {
                try {
                    Object a = candidate.invoke(process);
                    if (a instanceof Boolean && (Boolean) a) {
                        processIsActive = candidate;
                        processActiveCandidates = null;
                        LOGGER.info("Baritone: calibrated isActive() on an obfuscated build");
                        return true;
                    }
                } catch (Throwable ignored) {
                    // try the next candidate
                }
            }
        }
        return null;
    }

    /** Whether the pathing behaviour has a path in progress: TRUE/FALSE, or null when unreadable. */
    private static Boolean pathingSignal(Object baritone) {
        if (getPathingBehavior == null) {
            return null;
        }
        try {
            Object pb = getPathingBehavior.invoke(baritone);
            if (pb == null) {
                return null;
            }
            if (isPathing != null) {
                Object p = isPathing.invoke(pb);
                return p instanceof Boolean ? (Boolean) p : null;
            }
            if (pathingProgressSignals != null) {
                boolean anyResolved = false;
                for (Method signal : pathingProgressSignals) {
                    Object o = signal.invoke(pb);
                    if (o instanceof Optional) {
                        anyResolved = true;
                        if (((Optional<?>) o).isPresent()) {
                            return true;
                        }
                    }
                }
                return anyResolved ? Boolean.FALSE : null;
            }
        } catch (Throwable ignored) {
            // unreadable this tick
        }
        return null;
    }
}
