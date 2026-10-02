# Auto-Eat and run defence — design

Date: 2026-09-13
Branch: `feat/region-clear`

## Goal

Long automated runs end for mundane reasons: the food bar empties, or a zombie walks up and the
"took damage" guard stops everything. Keep runs going through both, then return to the task.

Out of scope: restocking scaffold blocks from shulkers via TakeItOut — its shulker extraction is a
server-handled packet, and the server this runs on doesn't have the mod.

## Components (`client/sustain/`)

| Unit | Responsibility |
|---|---|
| `RunSustain` | Per-tick coordinator, registered first. Decides when to eat or defend, pauses/resumes Baritone, exposes `isBusy()`. |
| `AutoEater` | Picks safe food, holds it, eats via the use-item action with the use key held, restores the slot. |
| `RunDefender` | Finds visible hostiles within a radius, fights with the best hotbar weapon via `MeleeTargeter`, ignores ones that never come into reach. |

`MeleeTargeter` gains `attackDamage` (moved from Auto-Repair) and `bestWeaponSlot`.
`BaritoneBridge` gains `pause()` / `resume()` (Baritone's `pause` / `resume` commands).

## When each runs

- Automation = Region Clear, Auto-Clear, strip mine, or the assist miner toggled on. Nothing runs
  outside automation, and nothing runs during an Auto-Repair session (it owns both hands).
- Defence only during Baritone runs (Region Clear, Auto-Clear). The strip miner keeps its
  corridor defence.
- Priority: an ongoing fight → continue; eating with a hostile in melee reach → stop eating;
  otherwise eating continues; then start a fight if a threat is near; then start eating if hungry;
  otherwise resume Baritone if we paused it.

## Eating

Food level ≤ threshold (default 14) and `canEat`. Safe food: has FOOD and CONSUMABLE; no
teleport effect; every applied status effect beneficial; not suspicious stew, golden apple or
enchanted golden apple. Best = highest nutrition + saturation, hotbar first, else a silent swap
from the main inventory into an empty hotbar slot (skipped in server-safe mode; never displaces a
hotbar item). Started with `MultiPlayerGameMode.useItem` so no block is right-clicked; the use key
is held because vanilla releases an in-use item when that key is up. Ends when the item is no
longer in use, after 5 ticks if it never started, or after 100 ticks. "No safe food" warns once
per hungry spell.

## Defence

Threat: alive, `Enemy`, not warden/creaking, enderman only when angry, no other `NeutralMob`;
within the radius (default 6) with line of sight. In melee reach: aim at a capped turn rate and
swing at full charge unless a sword sweep would hit a non-hostile. Out of reach: face it; after
3 s without it closing in, ignore that entity for 30 s (it is still hit if it later walks into
reach). No chasing.

## Interaction with the drivers

- Auto-Clear / Region Clear: with defence on, "took damage" no longer stops the run (the health
  floor still does). While busy, idle and stuck timers are held; Region Clear also restarts its
  grace period so the resumed build isn't judged immediately.
- Assist miner: stands down without its tool restore (which would steal the food slot), stopping
  any in-progress break.
- Strip miner: releases movement and waits.

## Config

Survive tab: Auto-Eat During Automation (on), Eat When Hunger ≤ N/20 (14, 1–19), Defend During
Baritone Runs (on), Defend Within N blocks (6, 2–16).

## Testing

Build; in game: let hunger drop during a Region Clear and watch it pause, eat, resume; hold only
rotten flesh (no eat, one warning); spawn a zombie near a run (pause, weapon switch, kill, resume,
slot restored); skeleton on a ledge (ignored after ~3 s); passive animal next to a zombie with a
sword (no swing while a sweep would hit it).
