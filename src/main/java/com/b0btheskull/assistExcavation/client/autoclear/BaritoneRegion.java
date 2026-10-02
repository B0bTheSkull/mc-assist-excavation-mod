package com.b0btheskull.assistExcavation.client.autoclear;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.b0btheskull.assistExcavation.client.autoclear.BaritoneBridge.LOGGER;
import static com.b0btheskull.assistExcavation.client.autoclear.BaritoneBridge.NO_ARGS;

/**
 * Region Clear's half of the Baritone bridge: marking selection corners, reading the selection
 * boxes, handing the builder a mask of blocks to clear, and reading the build settings that would
 * move or reshape that mask. Same rules as {@link BaritoneBridge}: reflection only, every call
 * guarded, and a failure reports the feature unavailable instead of escaping into the tick loop.
 *
 * <h2>The mask</h2>
 * Baritone has no "mine these blocks inside this box". Its builder does the equivalent, though: a
 * schematic that wants air exactly where a target block stands, and says "not part of the build"
 * everywhere else, so the builder breaks the targets and treats the rest as ordinary terrain it may
 * path through, dig or scaffold on. {@code ISchematic} is an interface, so the schematic is a class
 * generated at runtime to implement it ({@link InterfaceImplementor}) — no Baritone type is ever
 * named in this mod's bytecode.
 *
 * <p>The builder queries the schematic with the live block state, from its path-calculation thread
 * as well as the client thread, so a mask must be safe to call concurrently and must not assume the
 * world is the one it saw when the run started.
 *
 * <h2>Obfuscation</h2>
 * <ul>
 *   <li>{@code ISchematic} has three no-arg int getters (width, height, length). They are told apart
 *       by building a throwaway schematic of size 1×2×3 and reading which getter returns which. If
 *       that fails the schematic is declared as a cube, which is correct but slower on flat areas.
 *   <li>{@code ISelectionManager} has two no-arg {@code ISelection[]} methods, one of which removes
 *       every selection. Rather than guess, the selections are read from the manager's cached array
 *       field, the only public field of that type.
 *   <li>A {@code Settings.Setting}'s current value is its only public non-final {@code Object} field;
 *       the default value next to it is final.
 * </ul>
 */
@Environment(EnvType.CLIENT)
public final class BaritoneRegion {
    /** Baritone's own default for {@code acceptableThrowawayItems}, used when the live list can't be read. */
    private static final List<Item> DEFAULT_THROWAWAY =
            List.of(Items.DIRT, Items.COBBLESTONE, Items.NETHERRACK, Items.STONE);

    /** Decides, per block, whether a build should clear it. Coordinates are world coordinates. */
    @FunctionalInterface
    public interface ClearMask {
        boolean shouldClear(int x, int y, int z, BlockState current);
    }

    // Tri-state resolve cache: null = not tried, TRUE/FALSE = outcome of tryResolve().
    private static Boolean resolved = null;

    private static Method getSelectionManager;
    private static Method getSelections;   // readable builds
    private static Field selectionsField;  // obfuscated builds: the manager's cached ISelection[]
    private static Method selectionAabb;
    private static Method getBuilderProcess;
    private static Method build;
    private static Class<?> iSchematic;
    private static InterfaceImplementor schematicImpl;
    private static Method widthX;
    private static Method heightY;
    private static Method lengthZ;
    private static boolean cubeDimensions = false;
    private static Method getSettings;
    private static Field settingValue;

    private static boolean warnedSelections = false;

    private BaritoneRegion() {
    }

    /** Whether the selection and builder API resolved. Cheap after the first call (cached). */
    public static boolean isAvailable() {
        if (!BaritoneBridge.isAvailable()) {
            return false;
        }
        if (resolved == null) {
            resolved = tryResolve();
        }
        return resolved;
    }

    private static boolean tryResolve() {
        try {
            Class<?> iBaritone = Class.forName("baritone.api.IBaritone");
            Class<?> iSelectionManager = Class.forName("baritone.api.selection.ISelectionManager");
            Class<?> iSelection = Class.forName("baritone.api.selection.ISelection");
            Class<?> iBuilder = Class.forName("baritone.api.process.IBuilderProcess");
            iSchematic = Class.forName("baritone.api.schematic.ISchematic");

            getSelectionManager = BaritoneBridge.resolve(iBaritone, "getSelectionManager", iSelectionManager, NO_ARGS);
            if (getSelectionManager != null) {
                Class<?> selectionArray = iSelection.arrayType();
                getSelections = BaritoneBridge.named(iSelectionManager, "getSelections", selectionArray, NO_ARGS);
                if (getSelections == null) {
                    selectionsField = uniquePublicField(getSelectionManager.getReturnType(), selectionArray, false);
                }
            }
            selectionAabb = BaritoneBridge.resolve(iSelection, "aabb", AABB.class, NO_ARGS);
            getBuilderProcess = BaritoneBridge.resolve(iBaritone, "getBuilderProcess", iBuilder, NO_ARGS);
            build = BaritoneBridge.resolve(iBuilder, "build", void.class,
                    new Class<?>[]{String.class, iSchematic, Vec3i.class});

            boolean core = getSelectionManager != null && (getSelections != null || selectionsField != null)
                    && selectionAabb != null && getBuilderProcess != null && build != null;
            if (!core) {
                LOGGER.info("Baritone selection/builder API did not resolve (selMgr={} selections={} aabb={} builder={} build={});"
                                + " Region Clear disabled", getSelectionManager != null,
                        getSelections != null || selectionsField != null, selectionAabb != null,
                        getBuilderProcess != null, build != null);
                return false;
            }

            schematicImpl = new InterfaceImplementor(iSchematic);
            calibrateDimensions();
            resolveSettings();
            LOGGER.info("Baritone builder API resolved (schematic size: {})", cubeDimensions ? "cube fallback" : "exact");
            return true;
        } catch (Throwable t) {
            LOGGER.info("Baritone builder API unavailable ({}); Region Clear disabled", t.getClass().getSimpleName());
            return false;
        }
    }

    /** Work out which of ISchematic's three no-arg int getters is width, height and length. */
    private static void calibrateDimensions() {
        widthX = BaritoneBridge.named(iSchematic, "widthX", int.class, NO_ARGS);
        heightY = BaritoneBridge.named(iSchematic, "heightY", int.class, NO_ARGS);
        lengthZ = BaritoneBridge.named(iSchematic, "lengthZ", int.class, NO_ARGS);
        if (widthX != null && heightY != null && lengthZ != null) {
            return;
        }
        // A CompositeSchematic grows to fit what is put into it: each axis becomes offset + the inner
        // schematic's size on that axis. Put an empty schematic at offset (10, 20, 30) and the
        // composite's getters read 10, 20 and 30 — one per axis, no world or registry access needed.
        widthX = heightY = lengthZ = null;
        try {
            Class<?> composite = Class.forName("baritone.api.schematic.CompositeSchematic");
            Method put = BaritoneBridge.resolve(composite, "put", void.class,
                    new Class<?>[]{iSchematic, int.class, int.class, int.class});
            if (put != null) {
                Object probe = composite.getConstructor().newInstance();
                put.invoke(probe, emptySchematic(), 10, 20, 30);
                for (Method m : BaritoneBridge.resolveAll(iSchematic, int.class, NO_ARGS)) {
                    Object v = m.invoke(probe);
                    if (Integer.valueOf(10).equals(v)) {
                        widthX = m;
                    } else if (Integer.valueOf(20).equals(v)) {
                        heightY = m;
                    } else if (Integer.valueOf(30).equals(v)) {
                        lengthZ = m;
                    }
                }
            }
        } catch (Throwable ignored) {
            // leave them unmapped; the cube fallback covers it
        }
        cubeDimensions = widthX == null || heightY == null || lengthZ == null;
    }

    /** A size-0 ISchematic with no content, used only to calibrate the dimension getters. */
    private static Object emptySchematic() {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(proxy, method, args, "assist-excavation calibration schematic");
            }
            Class<?> ret = method.getReturnType();
            if (ret == int.class) {
                return 0;
            }
            if (ret == boolean.class) {
                return false;
            }
            return ret == BlockState.class ? args[3] : null;
        };
        return schematicImpl.newInstance(handler);
    }

    /** equals/hashCode/toString for a proxy, which would otherwise reach the handler unanswered. */
    private static Object objectMethod(Object proxy, Method method, Object[] args, String label) {
        return switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> label;
        };
    }

    private static void resolveSettings() {
        try {
            Class<?> api = Class.forName("baritone.api.BaritoneAPI");
            Class<?> settings = Class.forName("baritone.api.Settings");
            Class<?> setting = Class.forName("baritone.api.Settings$Setting");
            getSettings = BaritoneBridge.resolve(api, "getSettings", settings, NO_ARGS);
            try {
                settingValue = setting.getField("value");
            } catch (NoSuchFieldException e) {
                settingValue = uniquePublicField(setting, Object.class, true);
            }
        } catch (Throwable ignored) {
            getSettings = null;
            settingValue = null;
        }
    }

    /** The only public instance field of exactly {@code type} (non-final ones only when asked), else null. */
    private static Field uniquePublicField(Class<?> owner, Class<?> type, boolean nonFinalOnly) {
        Field found = null;
        for (Field f : owner.getFields()) {
            int mod = f.getModifiers();
            if (f.getType() != type || Modifier.isStatic(mod) || (nonFinalOnly && Modifier.isFinal(mod))) {
                continue;
            }
            if (found != null) {
                return null; // ambiguous
            }
            found = f;
        }
        return found;
    }

    /** A Baritone setting's current value, or null when it can't be read. */
    private static Object setting(String name) {
        if (getSettings == null || settingValue == null) {
            return null;
        }
        try {
            Object settings = getSettings.invoke(null);
            Object s = settings.getClass().getField(name).get(settings);
            return s == null ? null : settingValue.get(s);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Set a selection corner with Baritone's own {@code sel} command (1 or 2). Plain coordinates are
     * absolute to that command; only {@code ~} makes them relative.
     */
    public static boolean markCorner(int corner, BlockPos pos) {
        Object b = BaritoneBridge.baritone();
        if (b == null) {
            return false;
        }
        return BaritoneBridge.run(b, "sel " + corner + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ());
    }

    /** Send Baritone walking toward a column ({@code goto x z}), to load a part of the box that isn't loaded yet. */
    public static boolean travelTo(int x, int z) {
        Object b = BaritoneBridge.baritone();
        return b != null && BaritoneBridge.run(b, "goto " + x + " " + z);
    }

    /** Every selection box Baritone is showing, as inclusive block bounds. Empty when there are none. */
    public static List<BoundingBox> selections() {
        List<BoundingBox> out = new ArrayList<>();
        Object b = BaritoneBridge.baritone();
        if (b == null || !isAvailable()) {
            return out;
        }
        try {
            Object manager = getSelectionManager.invoke(b);
            Object array = getSelections != null ? getSelections.invoke(manager) : selectionsField.get(manager);
            if (array instanceof Object[] selections) {
                for (Object selection : selections) {
                    if (selectionAabb.invoke(selection) instanceof AABB box) {
                        // Baritone's selection AABB runs from the min corner to max corner + 1.
                        out.add(new BoundingBox(
                                (int) Math.floor(box.minX), (int) Math.floor(box.minY), (int) Math.floor(box.minZ),
                                (int) Math.floor(box.maxX) - 1, (int) Math.floor(box.maxY) - 1,
                                (int) Math.floor(box.maxZ) - 1));
                    }
                }
            }
        } catch (Throwable t) {
            if (!warnedSelections) {
                LOGGER.warn("Baritone: reading selections failed", t);
                warnedSelections = true;
            }
            out.clear();
        }
        return out;
    }

    /**
     * A message key naming a Baritone build setting that would transform the mask away from the
     * selection (so the builder would clear the wrong blocks), or null when none does.
     */
    public static String buildBlocker() {
        if (getSettings == null || settingValue == null) {
            return "message.assist-excavation.regionclear.settings_unreadable";
        }
        Object mirror = setting("buildSchematicMirror");
        Object rotation = setting("buildSchematicRotation");
        if ((mirror != null && mirror != Mirror.NONE) || (rotation != null && rotation != Rotation.NONE)) {
            return "message.assist-excavation.regionclear.transformed";
        }
        return null;
    }

    /** The items Baritone will pillar and bridge with ({@code acceptableThrowawayItems}). */
    public static List<Item> throwawayItems() {
        Object value = setting("acceptableThrowawayItems");
        if (!(value instanceof List<?> list)) {
            return DEFAULT_THROWAWAY;
        }
        List<Item> items = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof Item item) {
                items.add(item);
            }
        }
        return items;
    }

    /**
     * Start the builder clearing whatever {@code mask} accepts inside {@code bounds}. Returns true if
     * Baritone took the build.
     */
    public static boolean startBuild(String name, BoundingBox bounds, ClearMask mask) {
        Object b = BaritoneBridge.baritone();
        if (b == null || !isAvailable()) {
            return false;
        }
        int sx = bounds.getXSpan();
        int sy = bounds.getYSpan();
        int sz = bounds.getZSpan();
        if (cubeDimensions) {
            sx = sy = sz = Math.max(sx, Math.max(sy, sz));
        }
        // With schematicOrientationX/Y/Z on, the builder shifts the origin by the schematic's size
        // along that axis. Pre-subtract it so the build still starts at the selection's min corner.
        int ox = bounds.minX() - (Boolean.TRUE.equals(setting("schematicOrientationX")) ? sx : 0);
        int oy = bounds.minY() - (Boolean.TRUE.equals(setting("schematicOrientationY")) ? sy : 0);
        int oz = bounds.minZ() - (Boolean.TRUE.equals(setting("schematicOrientationZ")) ? sz : 0);
        // Once a block has been part of the build, it must stay part of it. The builder only takes a
        // spot off its to-do list while the schematic still claims that spot; a mask that let go the
        // moment the block was broken ("current state isn't a target any more") left every cleared
        // spot listed forever, and the builder then ended each build with "Unable to do it. Pausing"
        // instead of "Done building".
        Set<Long> claimed = ConcurrentHashMap.newKeySet();
        ClearMask sticky = (x, y, z, state) -> {
            long key = BlockPos.asLong(x, y, z);
            if (claimed.contains(key)) {
                return true;
            }
            if (mask.shouldClear(x, y, z, state)) {
                claimed.add(key);
                return true;
            }
            return false;
        };
        try {
            Object schematic = maskSchematic(sx, sy, sz, bounds, sticky);
            build.invoke(getBuilderProcess.invoke(b), name, schematic, new Vec3i(ox, oy, oz));
            return true;
        } catch (Throwable t) {
            LOGGER.warn("Baritone: starting build '{}' failed", name, t);
            return false;
        }
    }

    /** Whether the builder process reports active: TRUE/FALSE, or null while that can't be read. */
    public static Boolean builderActive() {
        Object b = BaritoneBridge.baritone();
        if (b == null || getBuilderProcess == null) {
            return null;
        }
        try {
            return BaritoneBridge.processActive(getBuilderProcess.invoke(b));
        } catch (Throwable t) {
            return null;
        }
    }

    /** An ISchematic proxy of the given declared size whose only content is "clear what the mask accepts". */
    private static Object maskSchematic(int sx, int sy, int sz, BoundingBox bounds, ClearMask mask) {
        BlockState air = Blocks.AIR.defaultBlockState();
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return objectMethod(proxy, method, args, "assist-excavation region mask " + bounds);
            }
            Class<?> ret = method.getReturnType();
            int n = method.getParameterCount();
            if (n == 0 && ret == void.class) {
                return null; // reset()
            }
            if (n == 0 && ret == int.class) {
                if (cubeDimensions || method.equals(widthX)) {
                    return sx;
                }
                return method.equals(heightY) ? sy : sz;
            }
            if (n == 4 && ret == boolean.class) {
                return clears(args, bounds, mask); // inSchematic(x, y, z, current)
            }
            if (n == 5 && ret == BlockState.class) {
                return clears(args, bounds, mask) ? air : args[3]; // desiredState(x, y, z, current, placeable)
            }
            throw new UnsupportedOperationException("ISchematic method " + method);
        };
        return schematicImpl.newInstance(handler);
    }

    /** Schematic-relative (x, y, z, current) args → whether that world block is to be cleared. */
    private static boolean clears(Object[] args, BoundingBox bounds, ClearMask mask) {
        int x = bounds.minX() + (Integer) args[0];
        int y = bounds.minY() + (Integer) args[1];
        int z = bounds.minZ() + (Integer) args[2];
        return bounds.isInside(x, y, z) && args[3] instanceof BlockState state && mask.shouldClear(x, y, z, state);
    }
}
