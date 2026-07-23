# Block Filter (Whitelist) — Design

Date: 2026-07-23
Status: Approved

## Goal

Let the player restrict assist excavation to only mine chosen block types within the
radius (e.g. "grass blocks only"), via a picker menu modeled on the autotrader mod's
`ItemPickerScreen`. Multi-block whitelist capability; typical use is a single block.

## Config state (`Common.java`)

- `blockFilterEnabled` — boolean, default `false`.
- `blockWhitelist` — `LinkedHashSet<String>` of block registry ids
  (e.g. `minecraft:grass_block`), mirroring the existing `blockBlacklist` pattern
  (accessors: `getBlockWhitelist()`, `setBlockWhitelist(Collection<String>)`).

Persistence: both fields added to `ConfigManager.ConfigData`, `apply()`, and
`snapshot()`, so they survive restarts and are captured in named presets. Absent
fields in old config files deserialize to the defaults (Gson leaves field
initializers untouched), so existing configs keep working.

## Mining logic (`ExcavationHandler`)

Add one check to the two existing filter points, `tryMine()` and
`isBreakableCandidate()` (a small shared helper `passesBlockFilter(BlockState)`):

- Filter ON and whitelist non-empty → skip any block whose registry id is not in
  the whitelist.
- Filter ON but whitelist empty → treated as OFF (mine everything); the player can
  never soft-lock into "mine nothing".
- Applies in all modes (rect / sphere / tunnel / vein). In vein mode the crosshair
  seed block must also pass the filter, otherwise nothing is mined.
- The preview overlay reflects the filter automatically because it shares
  `isBreakableCandidate()`.
- The blacklist still wins: a block both whitelisted and blacklisted is not mined
  (blacklist check is unchanged and independent).

## UI

### New "Filter" tab (`AssistExcavationConfigScreen`)

Sixth tab (`TAB_FILTER`, key `"filter"`) since the Mining tab is full:

- **Block Filter: ON/OFF** toggle (pending-value pattern like every other setting;
  flushed to `Common` on Done).
- **Add Block…** button → opens `BlockPickerScreen`; the picked id is added to the
  pending whitelist and the screen returns.
- One row per whitelisted entry: block icon + display name, with a **✕** remove
  button on the right. Rows render in insertion order. If entries exceed the
  visible space, scroll within the list region (expected list size is 1–3, so
  scrolling is an edge case, not the common path).

Whitelist edits follow the same pending-until-Done model as the rest of the screen.

### `BlockPickerScreen` (new)

Adapted from autotrader's `ItemPickerScreen`:

- Iterates `BuiltInRegistries.BLOCK` (skipping air), not the item registry.
- Search box filters by registry id and display name.
- Scrollable icon grid (blocks rendered via `new ItemStack(block)`); hover
  highlight + tooltip; click reports the block id through a `Consumer<String>`
  and returns to the parent screen. Blocks with no item form may render blank but
  remain pickable via search by name.
- Cancel button / Esc returns without picking.

### Localization

New keys in `en_us.json` and `zh_cn.json`: tab label, filter toggle, add-block
button, picker title, empty-list hint, remove tooltip.

## Testing

- `./gradlew build` must pass.
- In-game check: deploy the built jar to the Prism instance mods folder; verify
  (1) picker search + pick, (2) only whitelisted block mined in rect mode,
  (3) toggle OFF restores mine-everything while keeping the list, (4) preview
  overlay matches, (5) config survives restart.

## Out of scope

- Hotkey for toggling the filter.
- Tag-based filtering (e.g. `#minecraft:ores`).
- "Nearby blocks" quick-pick row in the picker.
