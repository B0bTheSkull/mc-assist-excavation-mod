# Auto-Clear (Baritone-driven) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an **Auto-Clear** toggle that drives an installed Baritone pathfinder to walk around and mine every block in the Filter-tab whitelist, with four self-stop guards, a config tab, and a HUD line.

**Architecture:** A single reflection-only `BaritoneBridge` reaches Baritone through its stable `mine`/`stop`/`set` command interface (no compile dependency, no jar in `libs/`). An `AutoClearHandler` runs a per-tick watchdog: it engages/disengages on a keybind, feeds `Common.getBlockWhitelist()` to Baritone, and stops on low-health/damage, inventory-full, no-targets (Baritone idle), or a quantity target (enforced by Baritone). While engaged, the existing reach-based `ExcavationHandler` is suspended so the two miners never fight.

**Tech Stack:** Fabric / MC 26.2, Mojang mappings, Java 25 (Gradle toolchain auto-provisions), Gson config. Baritone is reached purely via `java.lang.reflect` at runtime.

**Spec:** `docs/superpowers/specs/2026-07-24-auto-clear-design.md`

## Global Constraints

- No unit-test harness exists in this repo. Per-task gate is `./gradlew compileJava -q` (fast) or `./gradlew build -q`; correctness is confirmed by a final in-game checklist (Task 6).
- Run gradle from repo root: `/home/cameron/projects/minecraft_mods/mc-assist-excavation-mod`.
- `BaritoneBridge` must reference Baritone **only** through reflection (`java.lang.reflect`) — never `import baritone.*` — so the mod compiles and runs with no Baritone present. Every reflective call fails soft (try/catch, log once, report unavailable).
- All user-facing text goes through translatable keys in BOTH `en_us.json` and `zh_cn.json` (all added in Task 5; missing keys only render the raw key, they never break compilation).
- Config values follow the pending-until-Done pattern in `AssistExcavationConfigScreen` (edit local fields; flush to `Common` + `ConfigManager.save()` only in `saveConfig()`).
- MC 26.2 GUI API: screens override `extractRenderState(GuiGraphicsExtractor, int, int, float)` (NOT `render`); overlay/action-bar text is `client.player.sendOverlayMessage(Component)` (single-arg — `displayClientMessage` is gone in 26.2).
- Auto-Clear targets the **whitelist contents** directly; it does NOT require the block-filter *toggle* (`blockFilterEnabled`) to be on.
- Baritone-driven mining is blatant automation (bannable on servers). This is intended and documented; it is NOT gated by Server-Safe mode.

---

### Task 1: Config state + persistence + version bump

**Files:**
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/Common.java`
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/config/ConfigManager.java`
- Modify: `gradle.properties`

**Interfaces:**
- Produces (used by Tasks 3 & 5):
  - `Common.isAutoClearStopLowHealth()` / `setAutoClearStopLowHealth(boolean)`
  - `Common.getAutoClearHealthThreshold()` (Integer) / `setAutoClearHealthThreshold(Integer)`
  - `Common.isAutoClearStopInventoryFull()` / `setAutoClearStopInventoryFull(boolean)`
  - `Common.isAutoClearStopNoTargets()` / `setAutoClearStopNoTargets(boolean)`
  - `Common.getAutoClearQuantity()` (Integer) / `setAutoClearQuantity(Integer)`
  - `Common.isAutoClearExplore()` / `setAutoClearExplore(boolean)`
  - Constants: `Common.MIN_AUTOCLEAR_HEALTH=1`, `MAX_AUTOCLEAR_HEALTH=19`, `MIN_AUTOCLEAR_QUANTITY=0`, `MAX_AUTOCLEAR_QUANTITY=4096`.

- [ ] **Step 1: Add bounds constants to `Common.java`**

After the lava-guard radius bounds (after line `public static final int MAX_LAVA_GUARD_RADIUS = 6;`), add:

```java
    public static final int MIN_AUTOCLEAR_HEALTH = 1;    // Auto-Clear health floor bounds (0-20 scale)
    public static final int MAX_AUTOCLEAR_HEALTH = 19;
    public static final int MIN_AUTOCLEAR_QUANTITY = 0;  // 0 = unlimited
    public static final int MAX_AUTOCLEAR_QUANTITY = 4096;
```

- [ ] **Step 2: Add fields to `Common.java`**

After the `hudStats` field (`private static boolean hudStats = false;`), add:

```java
    // Auto-Clear (Baritone-driven): persisted OPTIONS for driving an installed Baritone pathfinder
    // to clear the whitelist. Engaged/disengaged is runtime state in AutoClearHandler, not here.
    private static boolean autoClearStopLowHealth = true;
    private static Integer autoClearHealthThreshold = 6;   // 0-20 half-heart scale; 6 = 3 hearts
    private static boolean autoClearStopInventoryFull = true;
    private static boolean autoClearStopNoTargets = true;
    private static Integer autoClearQuantity = 0;          // 0 = unlimited
    private static boolean autoClearExplore = false;       // maps to Baritone exploreForBlocks
```

- [ ] **Step 3: Add accessors to `Common.java`**

After the `hudStats` getter/setter (after the `setHudStats` method, before the closing brace of the class), add:

```java
    // autoClearStopLowHealth getter/setter
    public static boolean isAutoClearStopLowHealth() {
        return autoClearStopLowHealth;
    }

    public static void setAutoClearStopLowHealth(boolean v) {
        Common.autoClearStopLowHealth = v;
    }

    // autoClearHealthThreshold getter/setter
    public static Integer getAutoClearHealthThreshold() {
        return autoClearHealthThreshold;
    }

    public static void setAutoClearHealthThreshold(Integer v) {
        if (v != null) {
            Common.autoClearHealthThreshold = Math.max(MIN_AUTOCLEAR_HEALTH, Math.min(MAX_AUTOCLEAR_HEALTH, v));
        }
    }

    // autoClearStopInventoryFull getter/setter
    public static boolean isAutoClearStopInventoryFull() {
        return autoClearStopInventoryFull;
    }

    public static void setAutoClearStopInventoryFull(boolean v) {
        Common.autoClearStopInventoryFull = v;
    }

    // autoClearStopNoTargets getter/setter
    public static boolean isAutoClearStopNoTargets() {
        return autoClearStopNoTargets;
    }

    public static void setAutoClearStopNoTargets(boolean v) {
        Common.autoClearStopNoTargets = v;
    }

    // autoClearQuantity getter/setter
    public static Integer getAutoClearQuantity() {
        return autoClearQuantity;
    }

    public static void setAutoClearQuantity(Integer v) {
        if (v != null) {
            Common.autoClearQuantity = Math.max(MIN_AUTOCLEAR_QUANTITY, Math.min(MAX_AUTOCLEAR_QUANTITY, v));
        }
    }

    // autoClearExplore getter/setter
    public static boolean isAutoClearExplore() {
        return autoClearExplore;
    }

    public static void setAutoClearExplore(boolean v) {
        Common.autoClearExplore = v;
    }
```

- [ ] **Step 4: Persist in `ConfigManager.java`**

In `ConfigData` (after the `boolean hudStats = false;` field), add:

```java
        boolean autoClearStopLowHealth = true;
        int autoClearHealthThreshold = 6;
        boolean autoClearStopInventoryFull = true;
        boolean autoClearStopNoTargets = true;
        int autoClearQuantity = 0;
        boolean autoClearExplore = false;
```

In `apply(ConfigData d)` (after `Common.setHudStats(d.hudStats);`), add:

```java
        Common.setAutoClearStopLowHealth(d.autoClearStopLowHealth);
        Common.setAutoClearHealthThreshold(d.autoClearHealthThreshold);
        Common.setAutoClearStopInventoryFull(d.autoClearStopInventoryFull);
        Common.setAutoClearStopNoTargets(d.autoClearStopNoTargets);
        Common.setAutoClearQuantity(d.autoClearQuantity);
        Common.setAutoClearExplore(d.autoClearExplore);
```

In `snapshot()` (after `d.hudStats = Common.isHudStats();`), add:

```java
        d.autoClearStopLowHealth = Common.isAutoClearStopLowHealth();
        d.autoClearHealthThreshold = Common.getAutoClearHealthThreshold();
        d.autoClearStopInventoryFull = Common.isAutoClearStopInventoryFull();
        d.autoClearStopNoTargets = Common.isAutoClearStopNoTargets();
        d.autoClearQuantity = Common.getAutoClearQuantity();
        d.autoClearExplore = Common.isAutoClearExplore();
```

(Old config files lacking these keys deserialize to the field initializers — defaults preserved, no migration. Presets capture them automatically since they reuse `ConfigData`.)

- [ ] **Step 5: Bump the mod version**

In `gradle.properties`, change:

```
mod_version=1.9.0+mc26.2
```

to:

```
mod_version=1.10.0+mc26.2
```

- [ ] **Step 6: Compile gate**

Run: `./gradlew compileJava -q`
Expected: BUILD SUCCESSFUL

- [ ] **Step 7: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/Common.java src/main/java/com/b0btheskull/assistExcavation/client/config/ConfigManager.java gradle.properties
git commit -m "feat: auto-clear config state + persistence; bump to 1.10.0"
```

---

### Task 2: BaritoneBridge (reflection-only interop)

**Files:**
- Create: `src/main/java/com/b0btheskull/assistExcavation/client/autoclear/BaritoneBridge.java`

**Interfaces:**
- Produces (used by Tasks 3 & 5):
  - `BaritoneBridge.isAvailable()` → boolean
  - `BaritoneBridge.startMine(List<String> blockIds, int quantity, boolean explore)` → boolean
  - `BaritoneBridge.stop()` → void
  - `BaritoneBridge.isActive()` → boolean (true = still pathing/mining; false = idle/done)

- [ ] **Step 1: Write the full class**

Create `src/main/java/com/b0btheskull/assistExcavation/client/autoclear/BaritoneBridge.java`:

```java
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
 * Every method fails soft: on any reflection error it logs once and reports the bridge unavailable,
 * so a signature mismatch in some fork degrades to "Auto-Clear needs Baritone" instead of crashing.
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

            // Optional: mine process (idle signal + fallback start).
            try {
                getMineProcess = ibaritone.getMethod("getMineProcess");
                Class<?> mineProc = getMineProcess.getReturnType();
                mineIsActive = mineProc.getMethod("isActive");
                mineByName = mineProc.getMethod("mineByName", int.class, String[].class);
            } catch (ReflectiveOperationException ignored) {
                // leave whichever resolved; the ones that didn't stay null and are guarded at use.
            }
            // Optional: pathing behaviour (secondary idle signal).
            try {
                getPathingBehavior = ibaritone.getMethod("getPathingBehavior");
                isPathing = getPathingBehavior.getReturnType().getMethod("isPathing");
            } catch (ReflectiveOperationException ignored) {
                getPathingBehavior = null;
                isPathing = null;
            }
            return true;
        } catch (ReflectiveOperationException e) {
            LOGGER.info("Baritone API not found ({}); Auto-Clear disabled until Baritone is installed",
                    e.getClass().getSimpleName());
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
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Run a Baritone command (no leading '#'; that prefix is chat-layer only). */
    private static boolean run(Object baritone, String command) {
        try {
            Object cm = getCommandManager.invoke(baritone);
            Object ok = execute.invoke(cm, command);
            return !(ok instanceof Boolean) || (Boolean) ok;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!warnedExecute) {
                LOGGER.warn("Baritone command '{}' failed via reflection", command, e);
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
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOGGER.warn("Baritone mineByName fallback failed", e);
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
            } catch (ReflectiveOperationException | RuntimeException ignored) {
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
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // fall through
            }
        }
        return !known; // known && both-not-working -> idle (false); nothing resolved -> active (true)
    }
}
```

- [ ] **Step 2: Compile gate**

Run: `./gradlew compileJava -q`
Expected: BUILD SUCCESSFUL (no Baritone on the classpath — all access is reflective)

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/autoclear/BaritoneBridge.java
git commit -m "feat: reflection-only BaritoneBridge (mine/stop/idle)"
```

---

### Task 3: AutoClearHandler + suspend the reach miner

**Files:**
- Create: `src/main/java/com/b0btheskull/assistExcavation/client/autoclear/AutoClearHandler.java`
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/excavation/ExcavationHandler.java`

**Interfaces:**
- Consumes: Task 1 `Common` accessors; Task 2 `BaritoneBridge`.
- Produces (used by Tasks 4 & 5):
  - `AutoClearHandler.isEngaged()` → boolean
  - `AutoClearHandler.targetTypeCount()` → int
  - `AutoClearHandler.requestToggle()` → void (engage/disengage from the keybind)
  - `AutoClearHandler.tick()` → void (per-tick watchdog)

- [ ] **Step 1: Write the full controller class**

Create `src/main/java/com/b0btheskull/assistExcavation/client/autoclear/AutoClearHandler.java`:

```java
package com.b0btheskull.assistExcavation.client.autoclear;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.b0btheskull.assistExcavation.client.Common;

import java.util.ArrayList;
import java.util.List;

/**
 * Auto-Clear controller. Toggled by its keybind, it hands the Filter-tab whitelist to Baritone via
 * {@link BaritoneBridge} and runs a per-tick watchdog that stops the run when any enabled guard
 * trips (low health / damage, inventory full, no targets left, quantity reached). Engaged state is
 * runtime-only. While engaged the reach-based miner is suspended (see ExcavationHandler).
 */
@Environment(EnvType.CLIENT)
public final class AutoClearHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("assist-excavation");
    private static final Minecraft client = Minecraft.getInstance();

    // Ticks after engaging before we trust Baritone's "idle" signal (it needs time to spin up).
    private static final int STARTUP_GRACE_TICKS = 40;
    // Consecutive idle ticks (after grace) required before we call the run finished.
    private static final int IDLE_CONFIRM_TICKS = 20;

    private static boolean engaged = false;
    private static int targetTypeCount = 0;    // how many block types this run targets (for the HUD)
    private static int graceTicks = 0;
    private static int idleTicks = 0;
    private static float lastHealth = 0f;

    private AutoClearHandler() {
    }

    /** Whether Auto-Clear is currently driving Baritone. Read by ExcavationHandler and StatsHud. */
    public static boolean isEngaged() {
        return engaged;
    }

    /** Number of block types the active run targets (0 when disengaged). For the HUD. */
    public static int targetTypeCount() {
        return targetTypeCount;
    }

    /** Toggle Auto-Clear on/off (called from the keybind). */
    public static void requestToggle() {
        if (engaged) {
            disengage("message.assist-excavation.autoclear.stopped.manual");
        } else {
            engage();
        }
    }

    private static void engage() {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        if (!BaritoneBridge.isAvailable()) {
            overlay("message.assist-excavation.autoclear.no_baritone");
            return;
        }
        List<String> ids = new ArrayList<>(Common.getBlockWhitelist());
        if (ids.isEmpty()) {
            overlay("message.assist-excavation.autoclear.no_blocks");
            return;
        }
        boolean started = BaritoneBridge.startMine(ids, Common.getAutoClearQuantity(), Common.isAutoClearExplore());
        if (!started) {
            overlay("message.assist-excavation.autoclear.no_baritone");
            return;
        }
        engaged = true;
        targetTypeCount = ids.size();
        graceTicks = STARTUP_GRACE_TICKS;
        idleTicks = 0;
        lastHealth = player.getHealth();
        overlayToggle(true);
        LOGGER.info("Auto-Clear engaged: mining {} block type(s) via Baritone", ids.size());
    }

    private static void disengage(String reasonKey) {
        BaritoneBridge.stop();
        engaged = false;
        targetTypeCount = 0;
        graceTicks = 0;
        idleTicks = 0;
        overlay(reasonKey);
        LOGGER.info("Auto-Clear disengaged: {}", reasonKey);
    }

    /** Per-tick watchdog. Registered on END_CLIENT_TICK BEFORE the excavation tick. */
    public static void tick() {
        if (!engaged) {
            return;
        }
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            // Lost the world/player: drop out quietly (Baritone is gone with the world too).
            engaged = false;
            targetTypeCount = 0;
            return;
        }

        float health = player.getHealth();

        // Guard: low health / took damage.
        if (Common.isAutoClearStopLowHealth()) {
            boolean tookDamage = health < lastHealth;
            boolean belowFloor = health <= Common.getAutoClearHealthThreshold();
            if (tookDamage || belowFloor) {
                lastHealth = health;
                disengage("message.assist-excavation.autoclear.stopped.health");
                return;
            }
        }
        lastHealth = health;

        // Guard: inventory full (no empty slot in the 36-slot main inventory).
        if (Common.isAutoClearStopInventoryFull() && isInventoryFull(player)) {
            disengage("message.assist-excavation.autoclear.stopped.inventory");
            return;
        }

        // Guard: no targets left / quantity reached — detected as Baritone going idle. Fires when
        // "stop on no targets" is on OR a quantity target is set (Baritone stops itself at N).
        if (graceTicks > 0) {
            graceTicks--;
        } else if (Common.isAutoClearStopNoTargets() || Common.getAutoClearQuantity() > 0) {
            if (BaritoneBridge.isActive()) {
                idleTicks = 0;
            } else if (++idleTicks >= IDLE_CONFIRM_TICKS) {
                disengage("message.assist-excavation.autoclear.stopped.done");
            }
        }
    }

    /** True when every slot of the main inventory (0..35) holds an item. */
    private static boolean isInventoryFull(LocalPlayer player) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            if (inv.getItem(i).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void overlay(String key) {
        if (client.player != null) {
            client.player.sendOverlayMessage(Component.translatable(key));
        }
    }

    private static void overlayToggle(boolean on) {
        if (client.player != null) {
            client.player.sendOverlayMessage(
                    Component.translatable("message.assist-excavation.autoclear.toggle",
                            Component.translatable(on ? "message.assist-excavation.enabled"
                                    : "message.assist-excavation.disabled")));
        }
    }
}
```

- [ ] **Step 2: Suspend the reach miner while Auto-Clear is engaged**

In `ExcavationHandler.java`, add the import near the other `com.b0btheskull` import:

```java
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
```

At the very top of `handleExcavation()` (before the `if (!AssistExcavationKeyBindings.isExcavationEnabled())` block), add:

```java
        // Auto-Clear (Baritone) owns the player while engaged; suspend the reach-based miner so the
        // two don't fight over breaking/tool-switching. resetState() restores any switched tool slot.
        if (AutoClearHandler.isEngaged()) {
            resetState();
            return;
        }
```

- [ ] **Step 3: Compile gate**

Run: `./gradlew compileJava -q`
Expected: BUILD SUCCESSFUL

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/autoclear/AutoClearHandler.java src/main/java/com/b0btheskull/assistExcavation/client/excavation/ExcavationHandler.java
git commit -m "feat: AutoClearHandler watchdog; suspend reach miner while engaged"
```

---

### Task 4: Keybind + client wiring + HUD line

**Files:**
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/config/HotKey/AssistExcavationKeyBindings.java`
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/AssistExcavationClient.java`
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/hud/StatsHud.java`

**Interfaces:**
- Consumes: Task 3 `AutoClearHandler.requestToggle()`, `isEngaged()`, `targetTypeCount()`.

- [ ] **Step 1: Register the Auto-Clear keybind**

In `AssistExcavationKeyBindings.java`, add the import near the other `com.b0btheskull` import:

```java
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
```

After the `toggleLavaGuardKey` field declaration, add:

```java
    // Auto-Clear (Baritone) toggle key. Defaults to unbound; delegates to AutoClearHandler.
    public static KeyMapping toggleAutoClearKey;
```

In `registerKeyBindings()`, after the Lava Guard registration block (after the `toggleLavaGuardKey = ...` statement), add:

```java
        // Auto-Clear toggle (default unbound)
        toggleAutoClearKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.assist-excavation.autoclear",
                GLFW.GLFW_KEY_UNKNOWN,
                CATEGORY
        ));
```

Inside the `END_CLIENT_TICK` lambda in `registerKeyBindings()`, after the Lava Guard `while (toggleLavaGuardKey.consumeClick()) { ... }` block, add:

```java
            // Auto-Clear toggle key: engages/disengages the Baritone-driven clear.
            while (toggleAutoClearKey.consumeClick()) {
                AutoClearHandler.requestToggle();
            }
```

- [ ] **Step 2: Register the watchdog tick BEFORE the excavation tick**

In `AssistExcavationClient.java`, add the import near the other `com.b0btheskull` imports:

```java
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
```

In `onInitializeClient()`, replace this block:

```java
        // Register client-tick handlers. Bridging runs after mining so the bridge's temporary
        // slot switch/restore doesn't interfere with mining's tool-switch.
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        ClientTickEvents.END_CLIENT_TICK.register(client -> BridgeHandler.handleBridge());
```

with:

```java
        // Register client-tick handlers. The Auto-Clear watchdog runs FIRST so the excavator sees
        // an up-to-date engaged flag the same tick. Bridging runs after mining so the bridge's
        // temporary slot switch/restore doesn't interfere with mining's tool-switch.
        ClientTickEvents.END_CLIENT_TICK.register(client -> AutoClearHandler.tick());
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        ClientTickEvents.END_CLIENT_TICK.register(client -> BridgeHandler.handleBridge());
```

- [ ] **Step 3: Add the HUD line**

In `StatsHud.java`, add the import near the other `com.b0btheskull` imports:

```java
import com.b0btheskull.assistExcavation.client.autoclear.AutoClearHandler;
```

Change the line count constant from:

```java
    private static final int LINES = 5; // title, state, mode, tool, mined
```

to:

```java
    private static final int LINES = 6; // title, state, mode, tool, mined, auto-clear
```

At the end of `extractRenderState(...)`, the current last block draws the "Session blocks mined" line **without** a trailing `y += LINE_HEIGHT;`. Replace that final block:

```java
        // Session blocks mined
        drawRight(extractor, font,
                Component.translatable("hud.assist-excavation.stats.mined",
                        ExcavationHandler.getSessionBlocksMined()),
                right, y, LABEL_COLOR);
    }
```

with:

```java
        // Session blocks mined
        drawRight(extractor, font,
                Component.translatable("hud.assist-excavation.stats.mined",
                        ExcavationHandler.getSessionBlocksMined()),
                right, y, LABEL_COLOR);
        y += LINE_HEIGHT;

        // Auto-Clear (Baritone) state
        boolean autoOn = AutoClearHandler.isEngaged();
        Component autoVal = autoOn
                ? Component.translatable("hud.assist-excavation.stats.autoclear.on",
                        AutoClearHandler.targetTypeCount())
                : Component.translatable("options.off");
        drawRight(extractor, font,
                Component.translatable("hud.assist-excavation.stats.autoclear", autoVal),
                right, y, autoOn ? ENABLED_COLOR : DISABLED_COLOR);
    }
```

- [ ] **Step 4: Compile gate**

Run: `./gradlew compileJava -q`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/config/HotKey/AssistExcavationKeyBindings.java src/main/java/com/b0btheskull/assistExcavation/client/AssistExcavationClient.java src/main/java/com/b0btheskull/assistExcavation/client/hud/StatsHud.java
git commit -m "feat: Auto-Clear keybind, tick wiring, HUD line"
```

---

### Task 5: Config "Auto" tab + localization

**Files:**
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/config/GUI/AssistExcavationConfigScreen.java`
- Modify: `src/main/resources/assets/assist-excavation/lang/en_us.json`
- Modify: `src/main/resources/assets/assist-excavation/lang/zh_cn.json`

**Interfaces:**
- Consumes: Task 1 `Common` accessors + bounds constants; Task 2 `BaritoneBridge.isAvailable()`.

- [ ] **Step 1: Add the tab constant + import**

In `AssistExcavationConfigScreen.java`, add the import near the other `com.b0btheskull` imports:

```java
import com.b0btheskull.assistExcavation.client.autoclear.BaritoneBridge;
```

Change the tab constants/keys block from:

```java
    private static final int TAB_PRESETS = 4;
    private static final int TAB_FILTER = 5;
    private static final String[] TAB_KEYS = {"mining", "tools", "safety", "display", "presets", "filter"};
```

to:

```java
    private static final int TAB_PRESETS = 4;
    private static final int TAB_FILTER = 5;
    private static final int TAB_AUTO = 6;
    private static final String[] TAB_KEYS = {"mining", "tools", "safety", "display", "presets", "filter", "auto"};
```

- [ ] **Step 2: Add pending fields**

Next to the other pending fields (after `private final LinkedHashSet<String> blockWhitelist = new LinkedHashSet<>();`), add:

```java
    private boolean autoClearStopLowHealth;
    private int autoClearHealthThreshold;
    private boolean autoClearStopInventoryFull;
    private boolean autoClearStopNoTargets;
    private int autoClearQuantity;
    private boolean autoClearExplore;
    private EditBox autoClearQuantityBox;
```

- [ ] **Step 3: Load / save / reset the pending fields**

In `loadFromCommon()` (after the block-whitelist load), add:

```java
        this.autoClearStopLowHealth = Common.isAutoClearStopLowHealth();
        this.autoClearHealthThreshold = Common.getAutoClearHealthThreshold();
        this.autoClearStopInventoryFull = Common.isAutoClearStopInventoryFull();
        this.autoClearStopNoTargets = Common.isAutoClearStopNoTargets();
        this.autoClearQuantity = Common.getAutoClearQuantity();
        this.autoClearExplore = Common.isAutoClearExplore();
```

In `saveConfig()` (after `Common.setBlockWhitelist(blockWhitelist);`, before `ConfigManager.save();`), add:

```java
        Common.setAutoClearStopLowHealth(autoClearStopLowHealth);
        Common.setAutoClearHealthThreshold(autoClearHealthThreshold);
        Common.setAutoClearStopInventoryFull(autoClearStopInventoryFull);
        Common.setAutoClearStopNoTargets(autoClearStopNoTargets);
        Common.setAutoClearQuantity(autoClearQuantity);
        Common.setAutoClearExplore(autoClearExplore);
```

In `resetConfig()` (after `blockWhitelist.clear();`, before `filterScroll = 0;`), add:

```java
        autoClearStopLowHealth = true;
        autoClearHealthThreshold = 6;
        autoClearStopInventoryFull = true;
        autoClearStopNoTargets = true;
        autoClearQuantity = 0;
        autoClearExplore = false;
```

- [ ] **Step 4: Add the Auto tab case in `init()`**

In the `switch (category)` block, add before `default -> { }`:

```java
            case TAB_AUTO -> {
                boolean hasBaritone = BaritoneBridge.isAvailable();

                Button lowHp = toggle(x, y, colW, h, this::getAutoLowHealthText,
                        () -> autoClearStopLowHealth = !autoClearStopLowHealth);
                lowHp.active = hasBaritone;
                addRenderableWidget(lowHp);
                y += pitch;

                AutoHealthSlider hpSlider = new AutoHealthSlider(x, y, colW, h, getAutoHealthText(),
                        (double) (autoClearHealthThreshold - Common.MIN_AUTOCLEAR_HEALTH)
                                / (Common.MAX_AUTOCLEAR_HEALTH - Common.MIN_AUTOCLEAR_HEALTH));
                hpSlider.active = hasBaritone;
                addRenderableWidget(hpSlider);
                y += pitch;

                Button invFull = toggle(x, y, colW, h, this::getAutoInventoryText,
                        () -> autoClearStopInventoryFull = !autoClearStopInventoryFull);
                invFull.active = hasBaritone;
                addRenderableWidget(invFull);
                y += pitch;

                Button noTargets = toggle(x, y, colW, h, this::getAutoNoTargetsText,
                        () -> autoClearStopNoTargets = !autoClearStopNoTargets);
                noTargets.active = hasBaritone;
                addRenderableWidget(noTargets);
                y += pitch;

                Button explore = toggle(x, y, colW, h, this::getAutoExploreText,
                        () -> autoClearExplore = !autoClearExplore);
                explore.active = hasBaritone;
                addRenderableWidget(explore);
                y += pitch;

                autoClearQuantityBox = new EditBox(this.font, x, y, colW, h,
                        Component.translatable("screen.assist-excavation.config.autoclear.quantity_hint"));
                autoClearQuantityBox.setMaxLength(5);
                autoClearQuantityBox.setHint(Component.translatable("screen.assist-excavation.config.autoclear.quantity_hint"));
                autoClearQuantityBox.setValue(Integer.toString(autoClearQuantity));
                autoClearQuantityBox.setFilter(s -> s.isEmpty() || s.chars().allMatch(Character::isDigit));
                autoClearQuantityBox.setResponder(s -> {
                    int parsed = 0;
                    if (!s.isEmpty()) {
                        try {
                            parsed = Integer.parseInt(s);
                        } catch (NumberFormatException ignored) {
                            parsed = 0;
                        }
                    }
                    autoClearQuantity = parsed;
                });
                autoClearQuantityBox.setEditable(hasBaritone);
                addRenderableWidget(autoClearQuantityBox);
                y += pitch;
            }
```

- [ ] **Step 5: Add label helpers**

Next to the other `get*Text()` helpers (e.g. after `getBlockFilterText()`), add:

```java
    private MutableComponent getAutoLowHealthText() {
        return onOff("screen.assist-excavation.config.autoclear.lowHealth", autoClearStopLowHealth);
    }

    private MutableComponent getAutoHealthText() {
        // Health is a 0-20 half-heart scale; show the floor in hearts.
        String hearts = String.format(java.util.Locale.ROOT, "%.1f", autoClearHealthThreshold / 2.0);
        return Component.translatable("screen.assist-excavation.config.autoclear.healthThreshold", hearts);
    }

    private MutableComponent getAutoInventoryText() {
        return onOff("screen.assist-excavation.config.autoclear.inventoryFull", autoClearStopInventoryFull);
    }

    private MutableComponent getAutoNoTargetsText() {
        return onOff("screen.assist-excavation.config.autoclear.noTargets", autoClearStopNoTargets);
    }

    private MutableComponent getAutoExploreText() {
        return onOff("screen.assist-excavation.config.autoclear.explore", autoClearExplore);
    }
```

- [ ] **Step 6: Add the Baritone-absent hint**

In `extractRenderState(...)`, after the existing Filter empty-hint block (the `if (category == TAB_FILTER && blockWhitelist.isEmpty())` block), add:

```java
        if (category == TAB_AUTO && !BaritoneBridge.isAvailable()) {
            extractor.centeredText(this.font,
                    Component.translatable("screen.assist-excavation.config.autoclear.requires_baritone"),
                    this.width / 2, this.infoY - 12, 0xFFAA55);
        }
```

- [ ] **Step 7: Add the health slider inner class**

After the `LavaRadiusSlider` inner class (before the final class-closing brace), add:

```java
    // Custom slider for the Auto-Clear health floor (MIN_AUTOCLEAR_HEALTH..MAX_AUTOCLEAR_HEALTH)
    private class AutoHealthSlider extends AbstractSliderButton {
        public AutoHealthSlider(int x, int y, int width, int height, Component text, double value) {
            super(x, y, width, height, text, value);
            autoClearHealthThreshold = (int) Math.round(value
                    * (Common.MAX_AUTOCLEAR_HEALTH - Common.MIN_AUTOCLEAR_HEALTH))
                    + Common.MIN_AUTOCLEAR_HEALTH;
        }

        @Override
        protected void updateMessage() {
            autoClearHealthThreshold = (int) Math.round(this.value
                    * (Common.MAX_AUTOCLEAR_HEALTH - Common.MIN_AUTOCLEAR_HEALTH))
                    + Common.MIN_AUTOCLEAR_HEALTH;
            this.setMessage(getAutoHealthText());
        }

        @Override
        protected void applyValue() {
        }
    }
```

- [ ] **Step 8: Localization — `en_us.json`**

Add these keys (place next to the existing `config.tab.filter` / message / HUD keys — JSON key order doesn't matter, but keep the file valid: add commas correctly):

```json
  "key.assist-excavation.autoclear": "Toggle Auto-Clear (Baritone)",
  "screen.assist-excavation.config.tab.auto": "Auto",
  "screen.assist-excavation.config.autoclear.lowHealth": "Stop on Low Health: %s",
  "screen.assist-excavation.config.autoclear.healthThreshold": "Health Floor: %s hearts",
  "screen.assist-excavation.config.autoclear.inventoryFull": "Stop when Inventory Full: %s",
  "screen.assist-excavation.config.autoclear.noTargets": "Stop when No Targets: %s",
  "screen.assist-excavation.config.autoclear.explore": "Explore for More: %s",
  "screen.assist-excavation.config.autoclear.quantity_hint": "Quantity (0 = unlimited)",
  "screen.assist-excavation.config.autoclear.requires_baritone": "Requires Baritone — install a 26.2 Baritone build",
  "message.assist-excavation.autoclear.toggle": "§6Auto-Clear %s",
  "message.assist-excavation.autoclear.no_baritone": "§cAuto-Clear needs Baritone installed",
  "message.assist-excavation.autoclear.no_blocks": "§eAuto-Clear: add blocks in the Filter tab first",
  "message.assist-excavation.autoclear.stopped.manual": "§6Auto-Clear stopped",
  "message.assist-excavation.autoclear.stopped.health": "§cAuto-Clear stopped: low health",
  "message.assist-excavation.autoclear.stopped.inventory": "§eAuto-Clear stopped: inventory full",
  "message.assist-excavation.autoclear.stopped.done": "§aAuto-Clear finished: no targets left",
  "hud.assist-excavation.stats.autoclear": "Auto-Clear: %s",
  "hud.assist-excavation.stats.autoclear.on": "On (%d)",
```

- [ ] **Step 9: Localization — `zh_cn.json`**

Add the matching keys:

```json
  "key.assist-excavation.autoclear": "切换自动清理 (Baritone)",
  "screen.assist-excavation.config.tab.auto": "自动",
  "screen.assist-excavation.config.autoclear.lowHealth": "低血量时停止: %s",
  "screen.assist-excavation.config.autoclear.healthThreshold": "血量下限: %s 颗心",
  "screen.assist-excavation.config.autoclear.inventoryFull": "背包已满时停止: %s",
  "screen.assist-excavation.config.autoclear.noTargets": "无目标时停止: %s",
  "screen.assist-excavation.config.autoclear.explore": "探索更多: %s",
  "screen.assist-excavation.config.autoclear.quantity_hint": "数量 (0 = 无限)",
  "screen.assist-excavation.config.autoclear.requires_baritone": "需要 Baritone — 请安装 26.2 版本",
  "message.assist-excavation.autoclear.toggle": "§6自动清理 %s",
  "message.assist-excavation.autoclear.no_baritone": "§c自动清理需要安装 Baritone",
  "message.assist-excavation.autoclear.no_blocks": "§e自动清理: 请先在过滤标签页添加方块",
  "message.assist-excavation.autoclear.stopped.manual": "§6自动清理已停止",
  "message.assist-excavation.autoclear.stopped.health": "§c自动清理已停止: 血量过低",
  "message.assist-excavation.autoclear.stopped.inventory": "§e自动清理已停止: 背包已满",
  "message.assist-excavation.autoclear.stopped.done": "§a自动清理完成: 没有剩余目标",
  "hud.assist-excavation.stats.autoclear": "自动清理: %s",
  "hud.assist-excavation.stats.autoclear.on": "开启 (%d)",
```

- [ ] **Step 10: Full build gate**

Run: `./gradlew build -q`
Expected: BUILD SUCCESSFUL; jar at `build/libs/assist-excavation-1.10.0+mc26.2.jar`

If `EditBox.setFilter(...)` fails to resolve on this mapping, delete the `setFilter(...)` line (the responder already coerces non-numeric input to 0) and rebuild.

- [ ] **Step 11: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/config/GUI/AssistExcavationConfigScreen.java src/main/resources/assets/assist-excavation/lang/en_us.json src/main/resources/assets/assist-excavation/lang/zh_cn.json
git commit -m "feat: Auto config tab + localization (en/zh)"
```

---

### Task 6: fabric.mod.json + README + deploy + in-game verification

**Files:**
- Modify: `src/main/resources/fabric.mod.json`
- Modify: `README.md`

- [ ] **Step 1: Declare Baritone as an optional suggestion**

In `fabric.mod.json`, change the `depends` block (add a `suggests` block after it):

```json
  "depends": {
    "fabricloader": ">=0.19.0",
    "fabric-api": ">=0.150.0",
    "minecraft": ">=26.2-"
  },
  "suggests": {
    "baritone": "*"
  }
```

- [ ] **Step 2: Build gate (fabric.mod.json parses)**

Run: `./gradlew build -q`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: README — feature bullet + keybind row + anti-cheat note**

In `README.md`, add to the Features list (after the Block filter bullet):

```markdown
- **Auto-Clear (auto-move)** — one keypress hands your Filter-tab block list to an installed
  **[Baritone](https://github.com/cabaletta/baritone)** pathfinder, which walks around and clears
  every one of those blocks it can reach (digging, bridging, routing through terrain) at unlimited
  range. Self-stops on low health / taking damage, a full inventory, a quantity target, or when no
  targets remain. Configured in the **Auto** tab; needs a Baritone 26.2 build installed (the toggle
  is greyed with a hint otherwise). Baritone-driven mining is blatant automation — singleplayer /
  your-own-server only.
```

In the Keybinds table, add a row:

```markdown
| Toggle Auto-Clear | unbound (needs Baritone) |
```

In the "⚠️ Detectable techniques and anti-cheat" section, add a bullet:

```markdown
- **Auto-Clear** drives Baritone directly — this is full automation and **not** covered by
  Server-Safe mode. Use it only where you accept that.
```

- [ ] **Step 4: Commit docs + meta**

```bash
git add src/main/resources/fabric.mod.json README.md
git commit -m "docs: README + fabric.mod.json cover Auto-Clear (Baritone suggests)"
```

- [ ] **Step 5: Deploy the jar to the Prism 26.2 instance**

```bash
rm -f "/home/cameron/.local/share/PrismLauncher/instances/26.2/minecraft/mods/assist-excavation-"*.jar
cp build/libs/assist-excavation-1.10.0+mc26.2.jar "/home/cameron/.local/share/PrismLauncher/instances/26.2/minecraft/mods/"
ls "/home/cameron/.local/share/PrismLauncher/instances/26.2/minecraft/mods/" | grep assist-excavation
```

Expected: exactly one `assist-excavation-1.10.0+mc26.2.jar` (do NOT copy the `-sources.jar`).

- [ ] **Step 6: User in-game checklist (hand to Cameron)**

Baritone-absent checks (work right away):
1. Config → new **Auto** tab renders; with no Baritone installed, its controls are greyed and the orange "Requires Baritone" hint shows.
2. Bind **Toggle Auto-Clear** in Options → Controls (under Assist Excavation) to a free key (Q/R/T are free on this instance). Press it in-world with no Baritone → red "needs Baritone installed" overlay; nothing else happens; normal `J` mining still works.

Baritone-present checks (install a **26.2 Baritone** build into the same mods folder first):
3. Auto tab controls are enabled; toggles/slider/quantity edit and survive a restart (check `config/assist-excavation.json` gained the `autoClear*` keys).
4. Filter tab → add e.g. Grass Block (and/or an ore). Press Auto-Clear → Baritone walks around and clears those blocks; HUD (if on) shows `Auto-Clear: On (N)`.
5. Guards: drop below the health floor or take a hit → stops with the red health message; fill your inventory → stops "inventory full"; let it run out of targets → stops "finished: no targets left"; set Quantity = 8 → stops after ~8.
6. Press Auto-Clear again mid-run → Baritone stops; if `J` was on, normal reach mining resumes.

- [ ] **Step 7: Final branch state**

Report the branch (`auto-clear`) and the commit list to Cameron; offer to merge to `block-filter`/main or open a PR (see finishing-a-development-branch).

---

## Self-Review

**Spec coverage:**
- Behavior (engage/whitelist/guards/disengage) → Tasks 3 (watchdog) + 4 (keybind). ✓
- Baritone reflection command-bridge → Task 2. ✓
- New components (`AutoClearHandler`, `BaritoneBridge`) → Tasks 2, 3. ✓
- Keybind unbound + wiring + suspend → Tasks 3 (suspend), 4 (keybind/tick). ✓
- Config state (6 fields + bounds) + persistence → Task 1. ✓
- UI Auto tab + Baritone-absent greying + HUD + lang + fabric.mod.json suggests → Tasks 4 (HUD), 5 (tab/lang), 6 (suggests). ✓
- Versioning 1.10.0 → Task 1 (bump) + Task 5/6 (jar name). ✓
- Testing (build w/o Baritone; in-game w/ + w/o) → Task 6. ✓

**Placeholder scan:** No TBD/TODO; every code step shows full code. ✓

**Type consistency:** `AutoClearHandler.isEngaged()/targetTypeCount()/requestToggle()/tick()` used identically in Tasks 3–5. `BaritoneBridge.isAvailable()/startMine(List<String>,int,boolean)/stop()/isActive()` used identically in Tasks 2–5. `Common` accessor names match Task 1 across Tasks 3 & 5. `TAB_AUTO`/`"auto"` consistent. ✓
