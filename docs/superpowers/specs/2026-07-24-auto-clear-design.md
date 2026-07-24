# Auto-Clear (Baritone-driven) — Design

Date: 2026-07-24
Status: Approved

## Goal

Add an **Auto-Clear** feature: one keypress that makes the game walk itself around and
clear **every block in the Filter-tab whitelist** it can reach — digging, bridging, and
routing through any terrain — by driving an installed **Baritone** pathfinder as the
"legs." The mod stays the brain: it feeds Baritone the block list, adds safety guards,
surfaces status in the HUD, and coordinates with the existing reach-based miner.

This is the "auto-move + clear nearby" the user asked for, at **unlimited range** (as far
as Baritone can find/reach targets), with four self-stop guards.

## Non-goals / out of scope (v1)

- Bundling or auto-installing Baritone (user installs a 26.2 Baritone fork themselves).
- Our own pathfinder (Baritone owns all movement/mining in this mode).
- Per-block Y-level limits, mob avoidance beyond the health guard, a bounded-radius cap
  (user chose unlimited; a `maxRange` knob is deferred).
- A live "Baritone cleared: N" HUD counter (Baritone's breaks bypass our
  `sessionBlocksMined`; the quantity target is enforced by Baritone itself). The existing
  HUD "Mined" counter stays a manual-mining stat.

## Behavior

**Engage** (Auto-Clear keybind pressed while disengaged):
1. If Baritone is not present → overlay message "Auto-Clear needs Baritone installed",
   do not engage.
2. Read `Common.getBlockWhitelist()`. If empty → overlay message "Add blocks in the
   Filter tab first", do not engage. (Auto-Clear targets the **whitelist contents**
   directly; it does **not** require the block-filter *toggle* to be on.)
3. Engage: tell Baritone to mine those block ids (with the optional quantity and the
   explore setting), suspend our own excavator, show "Auto-Clear enabled".

**Each tick while engaged**, a watchdog checks the guards (each a config toggle):
- **Low health / damage** (`autoClearStopLowHealth`, default on) — health ≤ threshold
  (`autoClearHealthThreshold`, default 6 = 3 hearts) **or** health dropped since last
  tick (took a hit) → stop, reason "low health".
- **Inventory full** (`autoClearStopInventoryFull`, default on) — no empty slot in the
  main inventory (slots 0..35) → stop, reason "inventory full".
- **No targets left** (`autoClearStopNoTargets`, default on) — after a startup grace
  period, Baritone reports idle (not pathing / mine process inactive) for a few
  consecutive ticks → stop, reason "done".
- **Quantity target** (`autoClearQuantity`, default 0 = unlimited) — passed straight into
  Baritone's `mine N …`; Baritone enforces it and goes idle when reached, which the idle
  check above catches. Idle-stop fires when `stopNoTargets` **or** `quantity > 0`, so a
  quantity run still stops even if "no targets" is off.

**Disengage** (keybind again, or any guard fires): tell Baritone to stop, resume the
normal miner (if its own toggle is still on), show the stop reason.

While engaged, the existing reach-based `ExcavationHandler` is **suspended** (Baritone
owns mining + tool switching), so the two never fight.

## Baritone integration — reflection command-bridge

All Baritone interop lives in **one** class, `BaritoneBridge`, which references Baritone
**only through `java.lang.reflect`** — no compile-time dependency, no jar in `libs/`, no
`build.gradle` change. The mod compiles and runs byte-for-byte as today when Baritone is
absent. This mirrors how Mod Menu is already an optional `compileOnly` dependency, but is
even looser (pure reflection), which is what makes it robust across the different 26.x
Baritone forks (dysnasia/baritone-26.2, XMRhapsody0807/NewBaritone, …): they share the
stable `baritone.api` surface and the `mine`/`stop`/`set` command interface.

`BaritoneBridge` API (all methods swallow reflection errors, log once, and degrade to
"unavailable" on hard failure):

- `boolean isAvailable()` — `Class.forName("baritone.api.BaritoneAPI")` resolves **and**
  `getProvider().getPrimaryBaritone()` is non-null. Class resolution (not the Fabric mod
  id) is the ground truth, so forks with a different mod id still work.
- `void startMine(List<String> blockIds, int quantity, boolean explore)` — resolves
  `IBaritone` → `getCommandManager()` → `execute(String)`, then runs, in order:
  `set exploreForBlocks <explore>` and `mine [quantity] id id …`. Commands are passed
  **without** the `#` prefix (that is chat-layer only). Block ids are the full whitelist
  ids (e.g. `minecraft:grass_block`); Baritone's `mine` parser resolves them.
  Fallback if command-execution reflection fails: `getMineProcess().mineByName(int,
  String[])`.
- `void stop()` — `execute("stop")`; fallback `getPathingBehavior().cancelEverything()`.
- `boolean isActive()` — `getPathingBehavior().isPathing()` **or**
  `getMineProcess().isActive()`; used by the idle/no-targets check. If neither resolves,
  returns `true` (never falsely reports "done").

The exact reflective signatures are confirmed at implementation time against the actual
installed Baritone jar; the layered fallbacks and try/catch keep a signature mismatch from
crashing — worst case the feature reports "unavailable" and logs why.

## New components

```
client/autoclear/
  AutoClearHandler.java   // client-tick controller: engaged state machine, the watchdog,
                          //   engage/disengage, user overlay messages, isEngaged() for
                          //   the excavator and HUD to read.
  BaritoneBridge.java     // the ONLY class touching Baritone, via reflection. Never
                          //   loaded/exercised unless Baritone is present.
```

**Keybind** — new `Toggle Auto-Clear` bind in `AssistExcavationKeyBindings`, **unbound by
default** (consistent with Lava Guard; avoids clashing with the user's heavily-bound
setup — free letters on the instance are Q/R/T). Edge-detected in the existing keybindings
tick; delegates engage/disengage to `AutoClearHandler`.

**Wiring** (`AssistExcavationClient`) — register `AutoClearHandler.tick()` on
`END_CLIENT_TICK` **before** the excavation tick, so the excavator sees an up-to-date
engaged flag. `ExcavationHandler.handleExcavation()` gains an early
`if (AutoClearHandler.isEngaged()) { resetState(); return; }` so it suspends cleanly
(restoring any tool slot before Baritone takes over).

## Config state (`Common` + `ConfigManager.ConfigData`)

New persisted fields (same pattern as existing settings; old configs deserialize to
defaults; presets capture them automatically):

| Field | Type | Default | Meaning |
|---|---|---|---|
| `autoClearStopLowHealth` | boolean | `true` | enable the health/damage guard |
| `autoClearHealthThreshold` | int | `6` | health floor (0–20 scale; 6 = 3 hearts) |
| `autoClearStopInventoryFull` | boolean | `true` | enable the inventory-full guard |
| `autoClearStopNoTargets` | boolean | `true` | stop when Baritone goes idle |
| `autoClearQuantity` | int | `0` | 0 = unlimited, else stop after N |
| `autoClearExplore` | boolean | `false` | map to Baritone `exploreForBlocks` (wander into unloaded chunks). Off keeps the clean "no targets left" stop. |

Bounds constants in `Common` (e.g. `MIN/MAX_AUTOCLEAR_HEALTH = 1..19`,
`MIN/MAX_AUTOCLEAR_QUANTITY = 0..4096`). Engaged/disengaged is **runtime** state in
`AutoClearHandler`, not persisted (fresh each session, like the mining toggle).

## UI

**New "Auto" tab** (`TAB_AUTO = 6`, key `"auto"`) in `AssistExcavationConfigScreen` — the
tab row already auto-sizes to `TAB_KEYS.length`, so a 7th short label fits. Controls
(pending-until-Done pattern like the rest):
- **Stop on Low Health: ON/OFF** toggle.
- **Health Threshold** slider (1–19; `AutoClearHealthSlider`, styled like the durability
  slider), shown as hearts/half-hearts in its label.
- **Stop when Inventory Full: ON/OFF** toggle.
- **Stop when No Targets: ON/OFF** toggle.
- **Explore for more: ON/OFF** toggle.
- **Quantity** — numeric `EditBox` (0 = unlimited), digits only.
- Info line: if Baritone is absent, a greyed **"Requires Baritone"** hint (mirrors the
  Filter tab's empty hint via `extractRenderState`); otherwise a one-liner reminding the
  user to bind/press the Auto-Clear key. When absent, the interactive controls are set
  `active = false`.

**HUD** (`StatsHud`) — add a 6th line, `Auto-Clear: On/Off` (green/red like the State
line), reading `AutoClearHandler.isEngaged()`; bump `LINES` to 6. When engaged it also
shows the target type count, e.g. `Auto-Clear: On (3)`.

**Lang** — new keys in **both** `en_us.json` and `zh_cn.json`: keybind name, tab label,
the six control labels, the "requires Baritone" hint, the engage/disengage overlay
messages and their stop reasons, and the HUD line.

**`fabric.mod.json`** — add `"suggests": { "baritone": "*" }` (optional metadata for
discoverability; **not** `depends`, so the mod still loads without Baritone).

## Versioning

Minor bump `1.9.0+mc26.2` → `1.10.0+mc26.2` in `gradle.properties` (new user-facing
feature). Deploy filename and README update to match.

## Testing

- `./gradlew build` passes **with no Baritone anywhere** (reflection bridge = no compile
  dep) and **with no `libs/` change**.
- Deploy `assist-excavation-1.10.0+mc26.2.jar` to the Prism 26.2 instance mods folder
  (remove the old jar; never copy `-sources.jar`).
- In-game with a Baritone 26.2 fork installed:
  1. Auto tab renders; toggles/slider/quantity edit and persist across restart.
  2. Pick blocks in the Filter tab → press the (bound) Auto-Clear key → Baritone walks
     and clears those blocks.
  3. Each guard: drop health below threshold / take a hit → stops; fill inventory →
     stops; let it exhaust targets → stops "done"; set quantity = N → stops at N.
  4. Toggle off mid-run → Baritone stops, normal `J` mining resumes when its toggle is on.
  5. With Baritone **absent**: Auto tab shows the greyed "Requires Baritone" hint; pressing
     the key shows the "needs Baritone" overlay and does nothing; normal mining unaffected.
