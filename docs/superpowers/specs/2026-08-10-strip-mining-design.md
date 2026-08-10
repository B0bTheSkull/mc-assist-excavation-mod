# Strip mining (overnight-capable) — design

Date: 2026-08-10
Branch: `feat/strip-mine` (off `feat/auto-repair`)

## Goal

Cut a branch-mining pattern unattended for hours: a main corridor with ribs at a
fixed spacing, torches at intervals, stopping safely rather than dying or idling
uselessly when conditions change.

Scoped, like Auto-Clear, to singleplayer or your own server. The README carries
that note already.

## Approach

Two decisions shape everything:

**No Baritone.** The existing `BaritoneBridge` is reflection into a third-party
jar whose method names are minified, and it has already needed hardening against
static-init errors. Fine for a supervised Auto-Clear run; a poor foundation for
eight unattended hours. This feature is self-contained.

**Reuse tunnel mode for digging.** `ExcavationHandler` already mines a 1×2 or 3×3
shaft in the player's look direction, with tool switching, restock, block filter
and lava guard. The strip miner supplies heading, movement, pattern and safety;
the existing miner does the breaking. Nothing about block-breaking is duplicated.

**Movement via vanilla input.** Walking is `options.keyUp.setDown(true)`, so
collision, step-up, falling and physics are ordinary client movement.

## Components

New package `client/stripmine/`.

| Class | Responsibility |
|---|---|
| `StripMineHandler` | Run state machine and per-tick driver; the only global state. |
| `MinePattern` | Pure geometry: corridor and rib schedule, waypoints, progress. |
| `MovementDriver` | Heading lock, forward walking, arrival and stuck detection. |
| `TorchPlacer` | Place a torch every N blocks along the corridor. |
| `RunGuards` | Stop conditions, evaluated once per tick. |

State machine:

```
IDLE → DIG_FACE → ADVANCE ─┬→ (every N blocks) RIB_OUT → RIB_BACK ─┐
                            └────────────────────────────────────────┴→ DIG_FACE
                                             any guard trips → STOPPING → IDLE
```

`DIG_FACE` waits while the existing miner clears what is ahead; `ADVANCE` walks
one block forward; ribs are the same two states with a rotated heading and their
own length budget.

## Pattern geometry

`MinePattern` is deliberately pure — no world access, no player access — so the
schedule can be reasoned about on its own. It holds the run origin, the cardinal
heading, corridor length budget, rib spacing and rib length, and answers: what is
the next waypoint, is a rib due here, how far has the run travelled.

Heading is snapped to a cardinal direction at engage time and never drifts, so a
corridor stays straight over thousands of blocks.

## Guards

Evaluated every tick; any trip routes to `STOPPING`, which releases the movement
keys, restores the previous excavation mode, and reports why.

- Health at or below a floor.
- A hostile mob within a configured radius — the one that matters overnight.
- Inventory full.
- Out of torches (only when torch placement is enabled).
- No usable tool left, after restock and Auto-Repair have both had their chance.
- Corridor length budget reached.
- Stuck: no net forward progress for a timeout, which covers bedrock, an
  unbreakable block, water pushing the player, and a failed step-up.
- Player death, world change, or disconnect — hard stop, no restore attempted.

## Interaction with existing features

The strip miner sets excavation mode to tunnel and enables the miner while it
runs, restoring both on stop. Auto-Repair, lava guard and the block filter all
continue to work unchanged; Auto-Repair suspending the miner mid-run simply
pauses forward progress until it finishes, which is the desired behaviour.

Auto-Clear and strip mining both drive the player, so engaging one disengages the
other.

## Config

New "Strip" tab, and a keybind (unbound by default, matching the others).

| Key | Default | Range |
|---|---|---|
| `stripCorridorLength` | 0 (unlimited) | 0–4096 |
| `stripBranchSpacing` | 3 | 2–16 |
| `stripBranchLength` | 12 | 0–64 (0 disables ribs) |
| `stripTorchInterval` | 8 | 0–32 (0 disables torches) |
| `stripHealthFloor` | 10 | 1–19 |
| `stripMobRadius` | 8 | 0–16 (0 disables the check) |
| `stripStopInventoryFull` | true | — |

Cross-section (1×2 vs 3×3) reuses the existing `tunnel3x3` setting rather than
adding a second one.

HUD gains a strip-mine line: state, blocks travelled, ribs cut.

## Testing

No test harness in this repo (client-side Minecraft mod, manually verified).
Verification is `./gradlew clean build` plus in-game checks: a corridor stays
straight over distance, ribs appear at the right spacing and return to the main
line, torches land at the interval, and each guard actually stops the run and
releases the movement keys.

## Out of scope

Pathing back to a chest, depositing loot, resuming a run after a restart, and
ore-vein detours off the corridor. Each is a feature in its own right; the run
stops cleanly instead, which is the safe behaviour for all of them.
