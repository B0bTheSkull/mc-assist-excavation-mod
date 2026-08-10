# Filter search + lava flow plugging — design

Date: 2026-08-10
Branch: `feat/auto-repair`

Two independent fixes, built together.

## 1. Filter tab: long whitelists

Adding blocks is easy; finding one again to remove it means mouse-wheeling a
five-row window. Two additions:

- **Search box** over the whitelist. Case-insensitive substring match against both
  the raw block id and its localised display name, so `gold` and `deepslate` both
  narrow the list. Empty box shows everything, as before. `filterScroll` applies to
  the matching subset and resets to 0 on every keystroke, so a freshly-narrowed
  list never starts mid-scroll.
- **Clear all**, sharing a row with Add so the search box costs no extra height.
  Two-click confirm: the first click relabels the button and arms it, the second
  empties the list. Switching tabs disarms it, so a stray click can't wipe a
  whitelist.

Both act on the screen's local copy, so Cancel still discards. The Safety tab's
blacklist has the same pattern and the same problem; left alone deliberately —
out of scope for this request.

## 2. Lava guard: unreachable sources

### The actual problem

The guard only recognised lava **source** blocks, and placement is hard-bounded by
`BLOCK_INTERACTION_RANGE` (~4.5). A source pouring in from ten blocks up is both
invisible to the scan and unreachable, so the guard did nothing while lava ran
down onto the player.

### Fix

- **Cap flowing lava, not just sources.** Flowing lava is replaceable exactly like
  a source, so one block dropped into the stream stops everything below it. The
  source never needs to be touched.
- **Trace upstream before placing.** From the nearest reachable lava, walk toward
  the origin — straight up first (falling lava always comes from above), then
  toward higher fluid levels (closer to the source) — as far as reach allows. The
  plug lands above the player instead of beside their feet, and the lava already in
  flight drains away.
- **Prefer plugs outside the excavation region.** Where candidates tie, pick one
  outside the volume the miner is working, so the plug sits in the ceiling or wall
  rather than in the middle of the dig.

New `LavaFlowTracer` owns scanning, tracing and ranking. `LavaGuardHandler` keeps
placement only (silent rotation, slot switch, restore), and drops its superseded
source-only finder.

### Design change made during implementation

The presented design added a separate, larger detection radius. That turned out to
be dead weight: a plug target must be placeable, so the seed scan is bounded by
reach regardless of how far the radius reaches. A wider sweep cannot surface a
usable target, so no second setting was added and `lavaGuardRadius` keeps its
existing bounds. The `anyLavaNearby` helper written for the wide sweep was deleted
rather than shipped unused.

### Bug fixed alongside

`PlacedBlockRegistry.prune()` drops protected positions once they leave reach.
Harmless for auto-bridge blocks; dangerous for lava plugs — walk away and back and
the miner would break the plug, re-opening the stream overhead. Plugs now go
through `recordPermanent()`, which survives pruning, backed by an insertion-ordered
set capped at 512 entries (oldest evicted) and cleared on world change.

## Testing

No test harness in this repo (client-side Minecraft mod, manually verified).
Verification is `./gradlew clean build` plus in-game checks: search narrows and
clears correctly, Clear all needs two clicks and disarms on tab switch, a ceiling
lava stream gets plugged above head height, and the miner leaves plugs alone after
walking away and returning.
