package com.b0btheskull.assistExcavation.client.config.GUI;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import com.mojang.blaze3d.platform.InputConstants;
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
        // MC 26.3 numbers mouse buttons 1=left, 2=middle, 3=right (not GLFW's 0-based);
        // the old `button == 0` never matched a left click, so picks did nothing.
        if (button == InputConstants.MOUSE_BUTTON_LEFT && mouseX >= left && mouseY >= top) {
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
