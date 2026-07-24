package com.b0btheskull.assistExcavation.client.autoclear;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.List;

/**
 * The ONLY class that talks to Baritone, purely through reflection so the mod compiles and runs
 * with no Baritone present (no compile dependency, no jar in libs/). Baritone is reached via its
 * stable command interface — resolve IBaritone, get its command manager, run "mine ...", "stop",
 * "set ..." — the surface shared across the various 26.x Baritone forks.
 *
 * This is a hard isolation boundary: every reflective call catches {@link Throwable}, logs once, and
 * reports the bridge unavailable. That is deliberate. {@code Class.forName("baritone.api.BaritoneAPI")}
 * runs Baritone's static initializer (it resolves its provider via a ServiceLoader), so a broken /
 * partial / mismatched fork can throw an {@link Error} (ExceptionInInitializerError, NoClassDefFoundError,
 * ServiceConfigurationError) rather than a {@link ReflectiveOperationException}. Catching only the
 * latter would let those escape into the client tick / render loop and crash the game — the exact
 * failure this bridge exists to prevent. So we degrade to "Auto-Clear needs Baritone" instead.
 */
@Environment(EnvType.CLIENT)
public final class BaritoneBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");

    // Tri-state resolve cache: null = not tried, TRUE/FALSE = outcome of tryResolve().
    private static Boolean resolved = null;

    // Core (required): BaritoneAPI.getProvider() -> getPrimaryBaritone() -> getCommandManager() -> execute(String)
    private static Method getProvider;
    private static Method getPrimaryBaritone;
    private static Method getCommandManager;
    private static Method execute;
    // Optional (best-effort): idle detection + a process-API mine fallback.
    private static Method getMineProcess;
    private static Method mineIsActive;
    private static Method mineByName;
    private static Method getPathingBehavior;
    private static Method isPathing;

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

    private static boolean tryResolve() {
        try {
            Class<?> api = Class.forName("baritone.api.BaritoneAPI");
            getProvider = api.getMethod("getProvider");
            Class<?> provider = getProvider.getReturnType();
            getPrimaryBaritone = provider.getMethod("getPrimaryBaritone");
            Class<?> ibaritone = getPrimaryBaritone.getReturnType();
            getCommandManager = ibaritone.getMethod("getCommandManager");
            execute = getCommandManager.getReturnType().getMethod("execute", String.class);

            // Optional: mine process (idle signal + fallback start). A failure here (including a
            // LinkageError from a return type that won't load) must NOT disable the resolved core.
            try {
                getMineProcess = ibaritone.getMethod("getMineProcess");
                Class<?> mineProc = getMineProcess.getReturnType();
                mineIsActive = mineProc.getMethod("isActive");
                mineByName = mineProc.getMethod("mineByName", int.class, String[].class);
            } catch (Throwable ignored) {
                // leave whichever resolved; the ones that didn't stay null and are guarded at use.
            }
            // Optional: pathing behaviour (secondary idle signal).
            try {
                getPathingBehavior = ibaritone.getMethod("getPathingBehavior");
                isPathing = getPathingBehavior.getReturnType().getMethod("isPathing");
            } catch (Throwable ignored) {
                getPathingBehavior = null;
                isPathing = null;
            }
            return true;
        } catch (Throwable t) {
            // Includes ClassNotFoundException (no Baritone) and any Error from static init on a broken
            // fork. Cache FALSE so we never retry-and-rethrow, and the feature stays disabled cleanly.
            LOGGER.info("Baritone API unavailable ({}); Auto-Clear disabled until a working Baritone is installed",
                    t.getClass().getSimpleName());
            return false;
        }
    }

    /** The primary IBaritone instance, or null if unavailable / not in a world yet. */
    private static Object baritone() {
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
    private static boolean run(Object baritone, String command) {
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

    /**
     * Whether Baritone is still actively pathing/mining. Returns true if EITHER the mine process
     * or the pathing behaviour reports active; false only when at least one signal resolved and
     * all resolved signals say "not working". If nothing resolved, returns true so we never
     * falsely report "done".
     */
    public static boolean isActive() {
        Object b = baritone();
        if (b == null) {
            return false;
        }
        boolean known = false;
        if (getMineProcess != null && mineIsActive != null) {
            try {
                Object mp = getMineProcess.invoke(b);
                if (mp != null) {
                    Object a = mineIsActive.invoke(mp);
                    if (a instanceof Boolean) {
                        if ((Boolean) a) return true;
                        known = true;
                    }
                }
            } catch (Throwable ignored) {
                // fall through to the pathing signal
            }
        }
        if (getPathingBehavior != null && isPathing != null) {
            try {
                Object pb = getPathingBehavior.invoke(b);
                if (pb != null) {
                    Object p = isPathing.invoke(pb);
                    if (p instanceof Boolean) {
                        if ((Boolean) p) return true;
                        known = true;
                    }
                }
            } catch (Throwable ignored) {
                // fall through
            }
        }
        return !known; // known && both-not-working -> idle (false); nothing resolved -> active (true)
    }
}
