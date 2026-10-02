# Region Clear (Baritone builder) — design

Date: 2026-09-13
Branch: `feat/region-clear` (off `feat/strip-mine`)

## Goal

Mark a box, and have every Filter-tab block inside it cleared — including trees and
blocks that need pillaring or bridging to reach — then remove the scaffolding that took.
Any size of box.

Auto-Clear already drives Baritone, but its `mine` is unbounded, and in practice tree runs
stalled because Baritone only pillars with `acceptableThrowawayItems` (dirt, cobblestone,
stone, netherrack by default) from the hotbar, and the runs had none.

Scoped, like Auto-Clear, to singleplayer or a server that allows it.

## Approach

**Baritone's builder does the work.** Baritone has no "mine these blocks inside a box", but its
builder does the equivalent: a schematic that wants air exactly where a target stands and says
"not part of the build" everywhere else. The builder breaks the targets and treats the rest as
terrain to path through, dig or scaffold on. That buys pillaring, bridging and breaking through
leaves without writing a pathfinder.

**The border is Baritone's selection.** Two keybinds run `sel 1 x y z` / `sel 2 x y z` at the
block under the crosshair (feet when looking at air). Baritone draws the box; `#sel expand`,
`#sel shift` and typing `#sel` by hand all still work. A run uses the most recently added box
only — the first in-game try had a stale earlier box, and "every box" spanned both.

**Worked a chunk column at a time.** The builder recalculates its whole schematic on the client
thread, so one huge build freezes the game (first try hit a 2M-block cap added to avoid exactly
that; the cap is gone). A worker thread scans loaded columns for targets and each column becomes
its own small build, trimmed to the heights its targets occupy.

## Components

| Unit | Responsibility |
|---|---|
| `autoclear/BaritoneBridge` | Existing core. Helpers opened to the package; process-active probe generalised from the mine process to any process. |
| `autoclear/BaritoneRegion` | Corners, reading selections, the mask schematic, build settings, `goto`. |
| `autoclear/InterfaceImplementor` | Generates a hidden class implementing `ISchematic` — `Proxy` can't (see below). |
| `regionclear/RegionScanner` | Worker-thread scan: columns with targets (as pieces), empty columns, nearest unloaded column. |
| `regionclear/RegionSnapshot` | Box and resolved block sets; per-column target scan; watches for placed scaffold and stood-on blocks; cleanup plans. |
| `regionclear/RegionClearHandler` | Pre-start checks, guards, the scan → clear → travel → cleanup state machine. |

## Reflection details (obfuscated dysnasia/baritone-26.2)

- `ISchematic` cannot be a `java.lang.reflect.Proxy`: obfuscated, it has `void a()` and
  `int a()`, which `Proxy` rejects. A hidden class is generated with the JDK 25 class-file API
  instead, forwarding every method to an `InvocationHandler`. Its three no-arg int getters are
  mapped by putting an empty schematic into a `CompositeSchematic` at offset (10, 20, 30) and
  reading which getter returns which; if that fails the schematic is declared as a cube.
- `ISelectionManager` has two no-arg `ISelection[]` methods, one being `removeAllSelections`.
  Selections are read from the manager's public cached array field instead. Selection AABBs
  run min → max+1, so the max corner is decremented.
- A `Setting`'s value is its only public non-final `Object` field.
- `schematicOrientationX/Y/Z` shift the build origin by the schematic size; the origin is
  pre-subtracted. `buildSchematicMirror`/`buildSchematicRotation` would transform the mask, so a
  run refuses to start when either is set.
- The builder calls the mask from its path thread and the scanner from its worker, so masks read
  only fixed data plus a concurrent placed-set.

## Run

Pre-start refusals, each with an overlay message: another driver running, no Baritone, no
selection, empty whitelist, mirror/rotation set, no scaffold item in the hotbar (one is pulled
down from the main inventory when block restock is on and server-safe is off), inventory full.
The first scan finding nothing loaded and nothing unloaded left → "no targets".

States:
- **Scanning** — worker scans loaded columns within 40 chunks, skipping sections whose palette
  can't hold a target. Picks the nearest column with targets that hasn't failed.
- **Clearing** — one build per column. When it goes idle, rescan; if that column's count didn't
  drop, the column is marked failed (out of reach) and skipped. Busy with no movement, breaking or
  path for 15 s is stuck → Baritone stopped, column failed.
- **Travelling** — no loaded column has targets but part of the box isn't loaded: `goto x z` to
  the nearest unloaded, not-yet-visited column, rescanning every 2 s and switching to clearing as
  soon as targets load. Arriving (or failing to) marks that column visited.
- **Cleanup** — once nothing is left: one build per chunk column of scaffold blocks still standing
  that were recorded as placed and were stood on.

Scaffold detection: each tick outside cleanup, blocks within 6 of the player are compared with
the previous tick; a spot that was air and now holds a scaffold item is recorded as placed.
Clearing targets: inside the box, whitelisted, not liquid, not a protected block entity, not
blacklisted, and **not recorded as placed** — so a whitelisted type used as scaffold is never
re-mined.

Guards every tick: Auto-Clear's low-health/damage and inventory-full; death or a world change
stops the run. The finish message reports targets left in failed columns.

The J miner is suspended while a run is active; Region Clear, Auto-Clear and strip mine are
mutually exclusive. Auto-Clear also now refuses to start on a full inventory instead of starting
and stopping on the first tick.

## Config / UI

- `regionClearCleanup` (default true), Auto tab toggle. Other guards reuse Auto-Clear's settings.
- Keybinds (unbound): Mark Region Corner 1, Mark Region Corner 2, Start/Stop Region Clear.
- HUD line: Region Clear: Off / Clearing (N left nearby) / Travelling / Cleaning up.
- en_us and zh_cn strings.

## Known limits

- Baritone may break or scaffold outside the box to reach targets.
- A block the player didn't stand on (e.g. a bridge side block) is not cleaned up.
- Columns are taken nearest-first, not in a sweep, so a very large box involves some back-and-forth.
- Auto-Repair does not yet stand aside for Baritone-driven runs (same as Auto-Clear).

## Testing

No test harness (client mod, manual verification). Offline probes compile the real bridge classes
against the real Baritone jar. In game, with Baritone 26.2:
1. Corner keys set a Baritone box; `#sel` shows it.
2. Oak logs whitelisted, box around tall trees, cobble in hotbar → trees cleared, pillars built.
3. Cleanup removes the pillars and leaves pre-existing dirt/stone alone.
4. `schematicOrientationX true` (as on the live instance) → box still lands in place.
5. A box larger than render distance → travels, clears the far side, no freeze.
6. Refusal messages; manual stop; low-health stop; a column with an unreachable log is skipped.
