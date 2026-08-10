# Auto-Repair (Mending via silverfish farm) — design

Date: 2026-08-09
Branch: `feat/auto-repair` (off `auto-clear`, which is already on MC 26.2)

## Problem

Mending tools only repair when you pick up XP orbs. A silverfish farm is a cheap,
always-available XP source, but topping off a pickaxe by hand means: stop mining,
open inventory, drag the pick to the offhand, pick up a sword, swing until full,
put everything back. Auto-Repair does that loop for you.

## Scope

Client-side, single feature, no pathing. It assumes you are standing at your
silverfish farm when it engages. Toggled by a keybind; engages on its own once a
Mending pickaxe drops below a durability threshold.

Explicitly out of scope: walking to the farm (Baritone), building the farm,
repairing non-Mending tools (impossible), armour.

## Behaviour

1. Feature armed via keybind (persisted, like Lava Guard).
2. While armed and mining, watch every Mending damageable tool in the hotbar and
   main inventory. When any drops below `thresholdPct`, engage.
3. On engage: suspend the reach miner, stash the current offhand item, move the
   worst-damaged Mending tool into the offhand, select the best hotbar weapon.
4. Each tick: aim at the nearest silverfish in range (turn-rate clamped), attack
   when the attack-cooldown meter reaches 1.0.
5. When the offhand tool reaches `targetPct`, cycle the next damaged Mending tool
   into the offhand. When none are left, disengage.
6. On disengage (finished, bailout, key toggled off, death, disconnect): restore
   the offhand item to its original slot and the previously selected hotbar slot,
   then resume the miner.

### Bailouts

- Health at or below `healthFloor` (default 8 on the 0–20 scale).
- No silverfish seen for `noTargetSeconds` (default 10).

Deliberately *not* bailouts (user decision): manual movement/clicks, inventory full.

### Mending competition

Mending picks one random equipped item per XP orb, so a Mending weapon in the
main hand halves the pickaxe's repair rate. `preferNonMending` (default on)
picks the best weapon *without* Mending when one exists within a reasonable
damage band, falling back to the outright best weapon otherwise.

## Components

New package `client/autorepair/`, mirroring `client/autoclear/`.

| Class | Responsibility |
|---|---|
| `AutoRepairHandler` | State machine + per-tick driver. Only class holding global state. |
| `MendingScanner` | Finds/ranks damaged Mending tools; threshold and target checks. |
| `OffhandStash` | Stash the offhand occupant to a free slot and restore it exactly. |
| `SilverfishTargeter` | Nearest silverfish, clamped aim, swing cadence. |

State machine: `IDLE → ARMING → SWINGING → CYCLING → RESTORING → IDLE`.

## Inventory mechanics

All swaps go through `ContainerInput.SWAP` on `player.inventoryMenu`, the same
mechanism the existing tool-restock path uses. Button `40` addresses the offhand
slot. Requires no other screen open (`containerMenu == inventoryMenu`).

Stash: `SWAP(freeSlot, 40)` moves the offhand item to `freeSlot`.
Arm: `SWAP(toolSlot, 40)` moves the tool into the offhand.
Restore reverses both, in reverse order. Restore is retried each tick until it
succeeds, so a failed swap never strands the offhand item.

## Config (new "Repair" tab)

| Key | Default | Range |
|---|---|---|
| `autoRepairThresholdPct` | 25 | 1–99 |
| `autoRepairTargetPct` | 100 | 50–100 |
| `autoRepairHealthFloor` | 8 | 1–19 |
| `autoRepairNoTargetSeconds` | 10 | 1–60 |
| `autoRepairPreferNonMending` | true | — |
| `autoRepairEnabled` | false | — |

Keybind `key.assist-excavation.autorepair`, default unbound (matches Lava Guard
and Auto-Clear precedent — avoids collisions with the user's existing binds).

HUD: one extra `StatsHud` line showing engaged state and remaining tool count.

## Testing

The repo has no test harness (client-side Minecraft mod, manually verified) — this
feature follows that. Verification is `./gradlew build` plus in-game checks:
arm at a farm, confirm swap/repair/restore round-trips, confirm both bailouts
restore the offhand, confirm toggling off mid-session restores cleanly.

## Note

Automated combat swings may violate anti-macro rules on multiplayer servers.
Raised with the user; they chose to proceed.
