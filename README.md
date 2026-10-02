# Assist Excavation — Minecraft 26.1.2 (Fabric)

A port of [zhwuyuhehe/assist-excavation](https://github.com/zhwuyuhehe/assist-excavation)
(originally MC 1.21.4, Yarn mappings) to **Minecraft 26.1.2 / Fabric**, which uses
**Mojang official mappings**. Plus a few extra mining/movement features.

Client-side only.

## Features

**Assist mining** — toggle a BFS auto-miner that breaks blocks around you within a
configurable reach. Original behaviour from upstream, ported intact.

**Excavation modes** — pick the shape the auto-miner targets:

- **Rectangle** — Chebyshev box at/above foot level (the original behaviour).
- **Sphere** — Euclidean radius around your eyes.
- **Tunnel** — a shaft in your look direction for branch mining; switch between a
  1×2 and a 3×3 cross-section.
- **Vein** — only breaks blocks matching the one under your crosshair (classic
  veinminer), spreading through diagonally-touching neighbours.

All modes still respect the server's real interaction range, so nothing is mined
beyond where you could legitimately reach.

Other features (all toggleable unless noted):

- **No inter-block gap** — when a block finishes, the next one starts the same tick
  (instead of idling a tick). Always on.
- **Fast instant-break** — clears every instant-breakable block in range each tick
  (grass, dirt, sand, …), capped at 16/tick.
- **Auto tool switch** — switches to the fastest hotbar tool for the target block
  before breaking it (and syncs the slot to the server). Liquid blocks (lava/water)
  are never targeted, so the miner won't swing uselessly at a lava source.
- **Tool-safety guard** — a durability threshold that stops the miner from finishing
  off a near-broken tool, plus a *Protect Silk/Fortune* option that never auto-switches
  away from a Silk Touch or Fortune tool.
- **Auto-restock tools** — when the held tool hits the durability threshold and no
  fresh tool is left in the hotbar, pulls a suitable replacement tool out of your main
  inventory (a silent inventory swap) and keeps mining, instead of just stopping.
- **Auto-restock blocks** — when Lava Guard or the auto-bridge runs out of building
  blocks in the hotbar, pulls a suitable full block (e.g. netherrack) from your main
  inventory into a free hotbar slot via a silent swap, so they keep working. On by
  default; needs an empty hotbar slot to receive the stack.
- **Lava Guard** — while assist mining, suspends mining to cap the nearest lava
  *source* block within a configurable radius with a block from your hotbar (preferring
  a non-flammable one, and restocking from your inventory if the hotbar's out), so you
  don't dig yourself into a burn. Off by default.
- **Never re-mines its own placements** — blocks the mod places (lava-guard caps and
  auto-bridge blocks) are remembered and excluded from mining, so it won't churn a lava
  cap back open or dig the bridge out from under you.
- **Block protection** — never breaks containers, spawners, and other block-entities
  (toggleable), plus a user block-id blacklist (e.g. `minecraft:bedrock`) edited in
  the config file.
- **Block filter (whitelist)** — restrict the assist to only mine chosen block types
  (e.g. only grass blocks) picked from a searchable block menu in the config's Filter
  tab. Toggle it off to mine everything again without losing the list; an empty list
  also mines everything.
- **Auto-Clear (auto-move)** — one keypress hands your Filter-tab block list to an
  installed **[Baritone](https://github.com/cabaletta/baritone)** pathfinder, which walks
  around and clears every one of those blocks it can reach (digging, bridging, routing
  through terrain) at unlimited range. Self-stops on low health / taking damage, a full
  inventory, a quantity target, or when no targets remain. Configured in the **Auto** tab;
  needs a Baritone 26.2 build installed (the toggle is greyed with a hint otherwise) — tested
  against [dysnasia/baritone-26.2](https://github.com/dysnasia/baritone-26.2), whose jar ships
  with method names minified; the bridge resolves Baritone's API by signature, so obfuscated
  and readable builds both work.
  Baritone-driven mining is blatant automation — singleplayer / your-own-server only.
- **Region Clear (bounded, with scaffold cleanup)** — mark two corners with the *Mark Region
  Corner 1/2* keybinds (they set Baritone's own `#sel` box at the block you're looking at, or
  your feet), then start Region Clear: every Filter-tab block inside the box is cleared by
  Baritone's builder, which pillars, bridges and breaks through leaves to reach high logs and
  awkward spots. When the targets are gone, a second pass removes the scaffolding it built —
  only blocks that were air before the run, are one of Baritone's scaffold items, and that you
  stood on, so pre-existing blocks and other players' builds are left alone (*Region Clear
  Removes Scaffolding* in the Auto tab). Keep dirt/cobblestone/stone/netherrack (Baritone's
  `acceptableThrowawayItems`) in your hotbar — it's pulled down from your inventory when block
  restock is on. The newest box is used, and it can be any size: it's worked a chunk at a time
  (scanned on a background thread), walking to parts that aren't loaded yet, and a spot Baritone
  can't reach is skipped instead of ending the run. Uses Auto-Clear's stop conditions. Won't
  start with `buildSchematicMirror`/`buildSchematicRotation` set.
  Same Baritone requirement and same singleplayer / your-own-server caveat as Auto-Clear.
- **Auto-Eat and run defence** (Survive tab) — while any automation is running (Region Clear,
  Auto-Clear, strip mine, or the assist miner), hunger at or below a threshold (default 14/20)
  eats the most filling *safe* food — never rotten flesh, spider eyes, pufferfish, chorus fruit,
  suspicious stew or golden apples — pulling it into an empty hotbar slot if needed, then puts
  your held slot back. During Region Clear and Auto-Clear, a hostile within the defence radius
  (default 6) that you can see pauses Baritone; you switch to your best hotbar weapon, fight it
  off on full-charge swings (no sword sweeps into animals or players), and Baritone resumes. Mobs
  that never come into reach (a skeleton on a ledge) are ignored after a few seconds rather than
  chased; wardens, creakings and unprovoked neutral mobs are left alone. With defence on, taking
  a hit no longer ends a run — the health floor still does.
- **Auto-Repair (Mending)** — arm it with its keybind and it watches your Mending tools
  while you mine. When one drops below a durability threshold it suspends the miner, parks
  whatever was in your offhand, feeds the worn tool into the offhand, picks the best hotbar
  weapon, and swings at the silverfish farm you're standing at until every damaged Mending
  tool is topped off — then puts your offhand item and selected slot back exactly as they
  were. Self-stops on low health or when no silverfish show up. *Prefer non-Mending weapon*
  (default on) keeps a Mending sword from eating half your XP orbs. Configured in the
  **Repair** tab. There is no pathing: it assumes you're already at the farm.
  Automated combat swings are the kind of thing anti-macro rules cover — singleplayer /
  your-own-server only.
- **Mining preview overlay** — draws a green outline around every block the active
  mode would break, so you can see the target region before it goes.
- **Server-safe mode** — one switch that disables the detectable techniques: it caps
  instant-breaks to one per tick, skips the inventory-swap restocks (tools and blocks),
  and stops the auto-bridge/lava-guard from sending silent-rotation packets (they only
  place when you are already looking near the spot).
- **Auto-bridge (scaffold)** — places a block under your feet as you move so you can
  sprint across gaps without falling. Auto-picks a solid block from your hotbar
  (preferring non-flammable, restocking from your inventory if needed) and switches
  back. **See the warning below.**

Settings persist across restarts (saved to `config/assist-excavation.json`).

## Keybinds (defaults)

| Action            | Key       |
|-------------------|-----------|
| Toggle assist     | `J`       |
| Toggle auto-bridge| `K`       |
| Toggle Lava Guard | unbound   |
| Toggle Auto-Clear | unbound (needs Baritone) |
| Mark Region Corner 1 / 2 | unbound (needs Baritone) |
| Start/Stop Region Clear | unbound (needs Baritone) |
| Open config       | unbound (use Mod Menu, or bind it in Controls) |

Defaults were chosen to avoid conflicts with a heavily-bound setup; rebind freely in
Options → Controls, where all of this mod's binds are grouped under their own
**Assist Excavation** category. All toggles are also in the config screen
(Mod Menu → Assist Excavation).

## ⚠️ Detectable techniques and anti-cheat

A few features rely on packet tricks that anti-cheats (Grim/NCP/Vulcan) can flag:

- **Auto-bridge** and **Lava Guard** place blocks while you look anywhere by sending a
  **silent rotation** to the server (the camera doesn't actually turn).
- **Auto-restock tools/blocks** send an **inventory swap** click with no inventory screen open.
- **Auto-Clear** drives Baritone directly — this is full automation and **not** covered by
  Server-Safe mode. Use it only where you accept that.

On a vanilla / no-anti-cheat server or in singleplayer these are accepted. Elsewhere
they may get you flagged or banned — use them only where you accept that risk.
**Server-Safe mode** disables all of these: it caps instant-breaks to one per tick,
skips the restock inventory swap, and only places (bridge/lava) when you're already
looking near the spot so no silent rotation is sent.

## Building

Requires JDK 25 (Gradle auto-provisions it via the toolchain) and the Mod Menu jar:

1. Drop a `modmenu-*.jar` (the 26.1.2 build) into `libs/` — it's a compile-only
   dependency and is git-ignored, not redistributed here.
2. `./gradlew build`
3. The remapped jar lands in `build/libs/assist-excavation-<version>.jar`.

## Credits & license

This 26.1.2 port is maintained by [B0bTheSkull](https://github.com/B0bTheSkull/mc-assist-excavation-mod).
**Report issues here:** <https://github.com/B0bTheSkull/mc-assist-excavation-mod/issues>.

Based on the original **Assist Excavation** mod by
[zhwuyuhehe](https://github.com/zhwuyuhehe/assist-excavation) © zhwuyuhehe,
licensed Apache-2.0. This port and its additions are distributed under the same
[Apache-2.0 license](LICENSE).
