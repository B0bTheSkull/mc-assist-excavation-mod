# Block Filter (Whitelist) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a toggleable block whitelist ("only mine grass blocks") with a searchable block-picker menu, modeled on the autotrader mod's `ItemPickerScreen`.

**Architecture:** Two new config fields in `Common` (persisted via `ConfigManager`), one shared filter check in `ExcavationHandler` used by both the miner and the preview overlay, a new `BlockPickerScreen`, and a new "Filter" tab in the existing tabbed config screen.

**Tech Stack:** Fabric / MC 26.2, Mojang mappings, Java 25 (Gradle toolchain auto-provisions), Gson config. No unit-test harness exists in this repo — each task's gate is `./gradlew compileJava` (fast) or `./gradlew build`, plus a final in-game checklist.

**Spec:** `docs/superpowers/specs/2026-07-23-block-filter-design.md`

## Global Constraints

- MC 26.2 GUI API: screens override `extractRenderState(GuiGraphicsExtractor, int, int, float)` (NOT `render`); `mouseClicked(MouseButtonEvent event, boolean doubleClick)` with `event.x()/y()/button()`; switch screens with `this.minecraft.setScreenAndShow(screen)`.
- All user-facing text goes through translatable keys in BOTH `en_us.json` and `zh_cn.json`.
- Config values follow the pending-until-Done pattern in `AssistExcavationConfigScreen` (edit fields, flush to `Common` + `ConfigManager.save()` only in `saveConfig()`).
- Empty whitelist with filter ON must behave as filter OFF (never "mine nothing").
- Run gradle from repo root: `/home/cameron/projects/minecraft_mods/mc-assist-excavation-mod`.

---

### Task 1: Config state + persistence

**Files:**
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/Common.java`
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/config/ConfigManager.java`

**Interfaces:**
- Produces: `Common.isBlockFilterEnabled()` / `setBlockFilterEnabled(boolean)`, `Common.getBlockWhitelist()` returning the live `Set<String>` / `setBlockWhitelist(Collection<String>)` — used by Tasks 2 and 4.

- [ ] **Step 1: Add fields + accessors to `Common.java`**

Below the existing `blockBlacklist` declaration (after line 35), add:

```java
    // Block filter (whitelist): when enabled and non-empty, ONLY these block ids are mined.
    private static boolean blockFilterEnabled = false;
    private static final Set<String> blockWhitelist = new LinkedHashSet<>();
```

Below the `setBlockBlacklist` method, add accessors following the same pattern:

```java
    // blockFilterEnabled getter/setter
    public static boolean isBlockFilterEnabled() {
        return blockFilterEnabled;
    }

    public static void setBlockFilterEnabled(boolean blockFilterEnabled) {
        Common.blockFilterEnabled = blockFilterEnabled;
    }

    // blockWhitelist accessors
    public static Set<String> getBlockWhitelist() {
        return blockWhitelist;
    }

    public static void setBlockWhitelist(java.util.Collection<String> ids) {
        blockWhitelist.clear();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.isBlank()) {
                    blockWhitelist.add(id.trim());
                }
            }
        }
    }
```

- [ ] **Step 2: Persist in `ConfigManager.java`**

In `ConfigData` (after the `blockBlacklist` field):

```java
        boolean blockFilterEnabled = false;
        List<String> blockWhitelist = new ArrayList<>();
```

In `apply()` (after the `setBlockBlacklist` call):

```java
        Common.setBlockFilterEnabled(d.blockFilterEnabled);
        Common.setBlockWhitelist(d.blockWhitelist);
```

In `snapshot()` (after the `blockBlacklist` line):

```java
        d.blockFilterEnabled = Common.isBlockFilterEnabled();
        d.blockWhitelist = new ArrayList<>(Common.getBlockWhitelist());
```

(Old config files lacking these keys deserialize to the field initializers — defaults preserved, no migration needed. Presets capture the new fields automatically since they reuse `ConfigData`.)

- [ ] **Step 3: Compile gate**

Run: `./gradlew compileJava -q`
Expected: BUILD SUCCESSFUL

- [ ] **Step 4: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/Common.java src/main/java/com/b0btheskull/assistExcavation/client/config/ConfigManager.java
git commit -m "feat: block-filter config state + persistence"
```

---

### Task 2: Mining filter logic

**Files:**
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/excavation/ExcavationHandler.java`

**Interfaces:**
- Consumes: `Common.isBlockFilterEnabled()`, `Common.getBlockWhitelist()` (Task 1).
- Produces: filtering behavior only (no new public API).

- [ ] **Step 1: Add the shared filter check**

Next to `isProtectedBlock(BlockState)` add:

```java
    /**
     * Block-filter whitelist: when the filter is enabled and non-empty, only whitelisted block
     * ids may be mined. An empty whitelist counts as filter-off so the player can never
     * soft-lock into "mine nothing".
     */
    private static boolean passesBlockFilter(BlockState state) {
        if (!Common.isBlockFilterEnabled()) {
            return true;
        }
        Set<String> whitelist = Common.getBlockWhitelist();
        if (whitelist.isEmpty()) {
            return true;
        }
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        return whitelist.contains(id);
    }
```

- [ ] **Step 2: Apply it in `tryMine()`**

In `tryMine`, directly after the vein-mode `requiredBlock` check (`if (requiredBlock != null && !state.is(requiredBlock)) { return MINE_NONE; }`), add:

```java
        // Block filter: when active, only whitelisted block types are mined (all modes).
        if (!passesBlockFilter(state)) {
            return MINE_NONE;
        }
```

- [ ] **Step 3: Apply it in `isBreakableCandidate()`**

After its `requiredBlock` check (`if (requiredBlock != null && !state.is(requiredBlock)) { return false; }`), add:

```java
        if (!passesBlockFilter(state)) {
            return false; // preview must mirror the whitelist filter
        }
```

(This automatically makes the preview overlay honor the filter; the vein seed also passes through `tryMine`, so a non-whitelisted seed mines nothing — per spec.)

- [ ] **Step 4: Compile gate**

Run: `./gradlew compileJava -q`
Expected: BUILD SUCCESSFUL

- [ ] **Step 5: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/excavation/ExcavationHandler.java
git commit -m "feat: apply block-filter whitelist in mining + preview"
```

---

### Task 3: BlockPickerScreen

**Files:**
- Create: `src/main/java/com/b0btheskull/assistExcavation/client/config/GUI/BlockPickerScreen.java`

**Interfaces:**
- Produces: `new BlockPickerScreen(Screen parent, Consumer<String> onPick)` — on click it calls `onPick.accept("<namespace>:<path>")` then returns to `parent`. Used by Task 4.
- Consumes: lang keys `screen.assist-excavation.blockpicker.title` and `screen.assist-excavation.blockpicker.count` (added in Task 4 — until then the raw keys render; compile is unaffected).

- [ ] **Step 1: Write the screen (full file)**

```java
package com.b0btheskull.assistExcavation.client.config.GUI;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** Modal block chooser (adapted from the autotrader mod's ItemPickerScreen). Lists all non-air
 *  blocks, filters by a search box, lays them out in a scrollable icon grid, and reports the
 *  chosen block's registry id through {@code onPick}. */
@Environment(EnvType.CLIENT)
public class BlockPickerScreen extends Screen {

    private static final int CELL = 18;        // pixels per block cell
    private static final int COLS = 13;
    private static final int GRID_TOP = 56;

    private final Screen parent;
    private final Consumer<String> onPick;

    private final List<Block> allBlocks = new ArrayList<>();
    private List<Block> filtered = new ArrayList<>();
    private EditBox search;
    private int scrollRow = 0;

    public BlockPickerScreen(Screen parent, Consumer<String> onPick) {
        super(Component.translatable("screen.assist-excavation.blockpicker.title"));
        this.parent = parent;
        this.onPick = onPick;
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!block.defaultBlockState().isAir()) {
                allBlocks.add(block);
            }
        }
    }

    @Override
    protected void init() {
        search = new EditBox(this.font, this.width / 2 - 100, 24, 200, 18,
                Component.literal("search"));
        search.setResponder(this::applyFilter);
        addRenderableWidget(search);
        setInitialFocus(search);

        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(this.width / 2 - 50, this.height - 28, 100, 20).build());

        applyFilter(search.getValue());
    }

    private void applyFilter(String query) {
        String q = query.toLowerCase(Locale.ROOT).trim();
        filtered = new ArrayList<>();
        for (Block block : allBlocks) {
            if (q.isEmpty()) {
                filtered.add(block);
                continue;
            }
            String id = BuiltInRegistries.BLOCK.getKey(block).toString();
            String name = block.getName().getString().toLowerCase(Locale.ROOT);
            if (id.contains(q) || name.contains(q)) {
                filtered.add(block);
            }
        }
        scrollRow = 0;
    }

    private int gridLeft() {
        return (this.width - COLS * CELL) / 2;
    }

    private int visibleRows() {
        return Math.max(1, (this.height - GRID_TOP - 40) / CELL);
    }

    private int maxScrollRow() {
        int totalRows = (filtered.size() + COLS - 1) / COLS;
        return Math.max(0, totalRows - visibleRows());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scrollRow = Math.max(0, Math.min(maxScrollRow(), scrollRow - (int) Math.signum(scrollY)));
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mouseX = event.x();
        double mouseY = event.y();
        int button = event.button();
        int left = gridLeft();
        int top = GRID_TOP;
        if (button == 0 && mouseX >= left && mouseY >= top) {
            int col = (int) ((mouseX - left) / CELL);
            int row = (int) ((mouseY - top) / CELL);
            if (col >= 0 && col < COLS && row >= 0 && row < visibleRows()) {
                int idx = (scrollRow + row) * COLS + col;
                if (idx >= 0 && idx < filtered.size()) {
                    Block picked = filtered.get(idx);
                    String id = BuiltInRegistries.BLOCK.getKey(picked).toString();
                    onPick.accept(id);
                    this.minecraft.setScreenAndShow(parent);
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFF);

        int left = gridLeft();
        int top = GRID_TOP;
        int rows = visibleRows();
        Block hovered = null;

        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < COLS; col++) {
                int idx = (scrollRow + row) * COLS + col;
                if (idx >= filtered.size()) break;
                int x = left + col * CELL;
                int y = top + row * CELL;
                // Blocks without an item form (fire, portals, ...) render blank but stay
                // hoverable/pickable — their name shows in the hover line below.
                g.item(new ItemStack(filtered.get(idx)), x, y);
                if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
                    g.fill(x, y, x + 16, y + 16, 0x55FFFFFF);
                    hovered = filtered.get(idx);
                }
            }
        }

        g.text(this.font,
                Component.translatable("screen.assist-excavation.blockpicker.count", filtered.size()).getString(),
                this.width / 2 - 100, this.height - 40, 0xAAAAAA, false);

        if (hovered != null) {
            ItemStack stack = new ItemStack(hovered);
            if (!stack.isEmpty()) {
                g.setTooltipForNextFrame(this.font, stack, mouseX, mouseY);
            } else {
                g.text(this.font, hovered.getName().getString(),
                        this.width / 2 - 100, this.height - 50, 0xFFFFFF, false);
            }
        }
    }

    @Override
    public void onClose() {
        this.minecraft.setScreenAndShow(parent);
    }
}
```

- [ ] **Step 2: Compile gate**

Run: `./gradlew compileJava -q`
Expected: BUILD SUCCESSFUL

- [ ] **Step 3: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/config/GUI/BlockPickerScreen.java
git commit -m "feat: searchable block picker screen"
```

---

### Task 4: Filter tab + localization

**Files:**
- Modify: `src/main/java/com/b0btheskull/assistExcavation/client/config/GUI/AssistExcavationConfigScreen.java`
- Modify: `src/main/resources/assets/assist-excavation/lang/en_us.json`
- Modify: `src/main/resources/assets/assist-excavation/lang/zh_cn.json`

**Interfaces:**
- Consumes: Task 1 accessors, Task 3 `BlockPickerScreen(Screen, Consumer<String>)`.

- [ ] **Step 1: Add tab constant + pending state**

In `AssistExcavationConfigScreen`, change the tab constants/keys:

```java
    private static final int TAB_PRESETS = 4;
    private static final int TAB_FILTER = 5;
    private static final String[] TAB_KEYS = {"mining", "tools", "safety", "display", "presets", "filter"};
```

Add imports:

```java
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import java.util.ArrayList;
import java.util.LinkedHashSet;
```

Add pending fields next to the other pending config values:

```java
    private boolean blockFilterEnabled;
    private final LinkedHashSet<String> blockWhitelist = new LinkedHashSet<>();
    // First visible whitelist row on the Filter tab (mouse-wheel scrolled).
    private int filterScroll = 0;
    private static final int MAX_FILTER_ROWS = 5;
```

In `loadFromCommon()` add:

```java
        this.blockFilterEnabled = Common.isBlockFilterEnabled();
        this.blockWhitelist.clear();
        this.blockWhitelist.addAll(Common.getBlockWhitelist());
```

In `saveConfig()` (before `ConfigManager.save()`):

```java
        Common.setBlockFilterEnabled(blockFilterEnabled);
        Common.setBlockWhitelist(blockWhitelist);
```

In `resetConfig()` (before `rebuildWidgets()`):

```java
        blockFilterEnabled = false;
        blockWhitelist.clear();
        filterScroll = 0;
```

- [ ] **Step 2: Add the Filter tab case in `init()`**

Add before `default -> { }` in the switch:

```java
            case TAB_FILTER -> {
                addRenderableWidget(toggle(x, y, colW, h, this::getBlockFilterText,
                        () -> blockFilterEnabled = !blockFilterEnabled));
                y += pitch;

                addRenderableWidget(Button.builder(
                        Component.translatable("screen.assist-excavation.config.filter.add"),
                        btn -> this.minecraft.setScreenAndShow(
                                new BlockPickerScreen(this, blockWhitelist::add)))
                        .bounds(x, y, colW, h).build());
                y += pitch;

                // One row per whitelisted block; clicking a row removes it.
                if (filterScroll > Math.max(0, blockWhitelist.size() - MAX_FILTER_ROWS)) {
                    filterScroll = Math.max(0, blockWhitelist.size() - MAX_FILTER_ROWS);
                }
                int idx = 0;
                int shown = 0;
                for (String id : new ArrayList<>(blockWhitelist)) {
                    if (idx++ < filterScroll) continue;
                    if (shown >= MAX_FILTER_ROWS) break;
                    final String entry = id;
                    addRenderableWidget(Button.builder(getFilterRowText(entry), btn -> {
                        blockWhitelist.remove(entry);
                        rebuildWidgets();
                    }).bounds(x, y, colW, h).build());
                    y += pitch;
                    shown++;
                }
            }
```

(The picker's `onPick` mutates `blockWhitelist`; returning to this screen re-runs `init()`, which rebuilds the rows. Pending values survive because it's the same screen instance.)

- [ ] **Step 3: Add label helpers + empty-list hint + scroll**

Next to the other `get*Text()` helpers:

```java
    private MutableComponent getBlockFilterText() {
        return onOff("screen.assist-excavation.config.filter", blockFilterEnabled);
    }

    /** Row label: "✕ <block display name>", falling back to the raw id if unresolvable. */
    private Component getFilterRowText(String id) {
        Identifier ident = Identifier.tryParse(id);
        Block block = ident != null
                ? BuiltInRegistries.BLOCK.getOptional(ident).orElse(null) : null;
        Component name = block != null ? block.getName() : Component.literal(id);
        return Component.translatable("screen.assist-excavation.config.filter.entry", name);
    }
```

In `extractRenderState(...)`, after the real-reach line, add the empty-list hint:

```java
        if (category == TAB_FILTER && blockWhitelist.isEmpty()) {
            extractor.centeredText(this.font,
                    Component.translatable("screen.assist-excavation.config.filter.empty"),
                    this.width / 2, this.infoY - 12, 0xAAAAAA);
        }
```

Add the scroll override (whole method, new to this class):

```java
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (category == TAB_FILTER && blockWhitelist.size() > MAX_FILTER_ROWS) {
            int maxScroll = blockWhitelist.size() - MAX_FILTER_ROWS;
            int next = Math.max(0, Math.min(maxScroll, filterScroll - (int) Math.signum(scrollY)));
            if (next != filterScroll) {
                filterScroll = next;
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }
```

- [ ] **Step 4: Lang keys**

`en_us.json` — add (next to the other `config.tab.*` / screen keys):

```json
  "screen.assist-excavation.config.tab.filter": "Filter",
  "screen.assist-excavation.config.filter": "Block Filter: %s",
  "screen.assist-excavation.config.filter.add": "Add Block…",
  "screen.assist-excavation.config.filter.entry": "✕ %s",
  "screen.assist-excavation.config.filter.empty": "No blocks selected — mining everything",
  "screen.assist-excavation.blockpicker.title": "Pick a Block",
  "screen.assist-excavation.blockpicker.count": "Showing %d blocks (scroll to see more)",
```

`zh_cn.json` — add:

```json
  "screen.assist-excavation.config.tab.filter": "过滤",
  "screen.assist-excavation.config.filter": "方块过滤: %s",
  "screen.assist-excavation.config.filter.add": "添加方块…",
  "screen.assist-excavation.config.filter.entry": "✕ %s",
  "screen.assist-excavation.config.filter.empty": "未选择方块 — 挖掘所有方块",
  "screen.assist-excavation.blockpicker.title": "选择方块",
  "screen.assist-excavation.blockpicker.count": "显示 %d 个方块（滚动查看更多）",
```

- [ ] **Step 5: Full build gate**

Run: `./gradlew build -q`
Expected: BUILD SUCCESSFUL; jar at `build/libs/assist-excavation-1.9.0+mc26.2.jar`

- [ ] **Step 6: Commit**

```bash
git add src/main/java/com/b0btheskull/assistExcavation/client/config/GUI/AssistExcavationConfigScreen.java src/main/resources/assets/assist-excavation/lang/en_us.json src/main/resources/assets/assist-excavation/lang/zh_cn.json
git commit -m "feat: Filter tab with block whitelist UI + lang"
```

---

### Task 5: Deploy + in-game verification + docs

**Files:**
- Modify: `README.md` (add the Block Filter to the feature list, matching its existing tone)

- [ ] **Step 1: Deploy the jar**

```bash
rm -f "/home/cameron/.local/share/PrismLauncher/instances/26.2/minecraft/mods/assist-excavation-"*.jar
cp build/libs/assist-excavation-1.9.0+mc26.2.jar "/home/cameron/.local/share/PrismLauncher/instances/26.2/minecraft/mods/"
```

Expected: exactly one `assist-excavation` jar in the mods folder (`ls` to confirm; do NOT copy `-sources.jar`).

- [ ] **Step 2: User in-game checklist (hand to Cameron)**

1. Config screen → new **Filter** tab renders; toggle flips ON/OFF.
2. **Add Block…** → picker opens; search "grass"; click Grass Block → returns with a "✕ Grass Block" row.
3. Filter ON, rect mode: only grass blocks in radius get mined; preview overlay outlines only grass.
4. Filter OFF: mines everything again; the row is still listed.
5. Clicking the row removes it; filter ON + empty list mines everything (hint text shows).
6. Restart the game: toggle + list survive (check `config/assist-excavation.json` gains `blockFilterEnabled` / `blockWhitelist`).

- [ ] **Step 3: README + commit**

Add one bullet to the README feature list, e.g.:

```markdown
- **Block Filter** — whitelist one or more block types (e.g. only grass blocks) via a searchable picker; the assist then mines only those within the radius. Toggle it off to mine everything again without losing the list.
```

```bash
git add README.md
git commit -m "docs: README covers block filter"
```
