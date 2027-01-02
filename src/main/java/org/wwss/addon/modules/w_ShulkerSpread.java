package org.wwss.addon.modules;

import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.DyeColor;
import net.minecraft.util.collection.DefaultedList;
import org.joml.Matrix3x2fStack;
import org.wwss.addon.wwssAddon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * w_ShulkerSpread: spreads the contents of every shulker box in the
 * open container screen as panels on the left side of the screen,
 * one panel per box in a 9-column grid. Mechanism inspired by the
 * Lotus addon's preview tool (closed source; reimplemented from
 * scratch, no code copied): box contents are read client-side from
 * the item's container component, so nothing is placed, opened or
 * sent to the server for the preview itself. Identical boxes are
 * deduplicated with an xN counter, compact mode merges equal items,
 * hovering a spread item shows its full tooltip, and clicking a
 * panel takes that box out (quick-move into the player inventory,
 * or pickup to the cursor when the box is already in the inventory).
 */
public class w_ShulkerSpread extends Module {
    private static final int COLUMNS = 9;
    private static final int CELL = 18;
    private static final int PADDING = 2;
    private static final int STRIP = 1;
    private static final int PANEL_WIDTH = COLUMNS * CELL + PADDING * 2;
    private static final int BOX_SLOTS = 27;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<Boolean> compact = sgGeneral.add(new BoolSetting.Builder()
        .name("Compact")
        .description("Merge equal items inside a box into one cell with the total count and skip empty cells. Off keeps the original slot layout padded to 27 cells.")
        .defaultValue(true)
        .build());

    private final Setting<Integer> leftMargin = sgGeneral.add(new IntSetting.Builder()
        .name("Left Margin")
        .description("Distance of the spread panels from the left edge of the screen.")
        .defaultValue(6).min(0).max(500).sliderMin(0).sliderMax(500)
        .build());

    private final Setting<Integer> topMargin = sgGeneral.add(new IntSetting.Builder()
        .name("Top Margin")
        .description("Distance of the first spread panel from the top edge of the screen.")
        .defaultValue(6).min(0).max(100).sliderMin(0).sliderMax(100)
        .build());

    private final Setting<Integer> gap = sgGeneral.add(new IntSetting.Builder()
        .name("Gap")
        .description("Vertical gap between spread panels.")
        .defaultValue(4).min(0).max(10).sliderMin(0).sliderMax(10)
        .build());

    private final Setting<Double> scale = sgGeneral.add(new DoubleSetting.Builder()
        .name("Scale")
        .description("Scale of the spread panels.")
        .defaultValue(1.0).min(0.5).max(1.5).sliderMin(0.5).sliderMax(1.5)
        .build());

    private final Setting<Integer> backgroundAlpha = sgGeneral.add(new IntSetting.Builder()
        .name("Background Alpha")
        .description("Opacity of the panel background, 0 is fully transparent and 255 is fully opaque.")
        .defaultValue(30).min(0).max(255).sliderMin(0).sliderMax(255)
        .build());

    private record DisplayItem(ItemStack stack, int count) {}

    private static final class Panel {
        final int slotIndex;
        final boolean fromPlayerInventory;
        final int stripColor;
        final List<DisplayItem> items;
        final int rows;
        int boxCount = 1;
        int y;
        int height;

        Panel(int slotIndex, boolean fromPlayerInventory, int stripColor, List<DisplayItem> items, int rows) {
            this.slotIndex = slotIndex;
            this.fromPlayerInventory = fromPlayerInventory;
            this.stripColor = stripColor;
            this.items = items;
            this.rows = rows;
            this.height = STRIP + PADDING + rows * CELL + PADDING;
        }
    }

    /** Dedup key: the 27 box contents compared by item, components and count. */
    private record ContentsKey(List<ItemStack> contents) {
        @Override
        public boolean equals(Object other) {
            if (!(other instanceof ContentsKey that)) return false;
            if (contents.size() != that.contents.size()) return false;
            for (int i = 0; i < contents.size(); i++) {
                if (!ItemStack.areEqual(contents.get(i), that.contents.get(i))) return false;
            }
            return true;
        }

        @Override
        public int hashCode() {
            int hash = 1;
            for (ItemStack stack : contents) {
                hash = 31 * hash + (stack.isEmpty() ? 0
                    : Objects.hash(stack.getItem(), stack.getComponents(), stack.getCount()));
            }
            return hash;
        }
    }

    private final List<Panel> panels = new ArrayList<>();
    private int lastSyncId = Integer.MIN_VALUE;
    private double scroll;
    private int totalHeight;

    public w_ShulkerSpread() {
        super(wwssAddon.CATEGORY, "w_ShulkerSpread", "Spreads shulker box contents as panels on the left of container screens. Hover an item for its tooltip, click a panel to take that box out.");
    }

    @Override
    public void onDeactivate() {
        panels.clear();
        scroll = 0;
        lastSyncId = Integer.MIN_VALUE;
    }

    private static boolean isShulkerBox(ItemStack stack) {
        return !stack.isEmpty()
            && stack.getItem() instanceof BlockItem blockItem
            && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    private static int stripColor(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem blockItem
            && blockItem.getBlock() instanceof ShulkerBoxBlock shulker) {
            DyeColor color = shulker.getColor();
            if (color != null) return 0xFF000000 | color.getEntityColor();
        }
        return 0xFF8E6B9E;
    }

    private void rebuild(ScreenHandler handler) {
        panels.clear();
        Map<ContentsKey, Panel> seen = new HashMap<>();

        List<Slot> slots = handler.slots;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            ItemStack stack = slot.getStack();
            if (!isShulkerBox(stack)) continue;

            DefaultedList<ItemStack> contents = DefaultedList.ofSize(BOX_SLOTS, ItemStack.EMPTY);
            ContainerComponent container = stack.get(DataComponentTypes.CONTAINER);
            if (container != null) container.copyTo(contents);

            List<ItemStack> copies = new ArrayList<>(BOX_SLOTS);
            for (ItemStack content : contents) copies.add(content.copy());

            ContentsKey key = new ContentsKey(copies);
            Panel existing = seen.get(key);
            if (existing != null) {
                existing.boxCount++;
                continue;
            }

            List<DisplayItem> items = new ArrayList<>();
            int rows;
            if (compact.get()) {
                for (ItemStack content : copies) {
                    if (content.isEmpty()) continue;
                    int merged = -1;
                    for (int j = 0; j < items.size(); j++) {
                        if (ItemStack.areItemsAndComponentsEqual(items.get(j).stack(), content)) {
                            merged = j;
                            break;
                        }
                    }
                    if (merged >= 0) {
                        DisplayItem old = items.get(merged);
                        items.set(merged, new DisplayItem(old.stack(), old.count() + content.getCount()));
                    } else {
                        items.add(new DisplayItem(content, content.getCount()));
                    }
                }
                rows = Math.max(1, (items.size() + COLUMNS - 1) / COLUMNS);
            } else {
                for (ItemStack content : copies) {
                    items.add(content.isEmpty() ? null : new DisplayItem(content, content.getCount()));
                }
                rows = BOX_SLOTS / COLUMNS;
            }

            Panel panel = new Panel(i, slot.inventory instanceof PlayerInventory, stripColor(stack), items, rows);
            seen.put(key, panel);
            panels.add(panel);
        }

        int y = 0;
        for (Panel panel : panels) {
            panel.y = y;
            y += panel.height + gap.get();
        }
        totalHeight = panels.isEmpty() ? 0 : y - gap.get();
    }

    private double minScroll(int screenHeight) {
        double visible = (screenHeight - topMargin.get()) / scale.get();
        return Math.min(0, visible - totalHeight);
    }

    private void clampScroll(int screenHeight) {
        scroll = Math.max(minScroll(screenHeight), Math.min(0, scroll));
    }

    public void renderSpread(HandledScreen<?> screen, DrawContext context, int mouseX, int mouseY) {
        ScreenHandler handler = screen.getScreenHandler();
        if (handler.syncId != lastSyncId) {
            lastSyncId = handler.syncId;
            scroll = 0;
        }
        rebuild(handler);
        if (panels.isEmpty()) return;

        int screenHeight = mc.getWindow().getScaledHeight();
        clampScroll(screenHeight);

        double s = scale.get();
        Matrix3x2fStack matrices = context.getMatrices();
        matrices.pushMatrix();
        matrices.translate(leftMargin.get(), (float) (topMargin.get() + scroll * s));
        matrices.scale((float) s, (float) s);

        int background = (backgroundAlpha.get() << 24);
        for (Panel panel : panels) {
            context.fill(0, panel.y, PANEL_WIDTH, panel.y + panel.height, background);
            context.fill(0, panel.y, PANEL_WIDTH, panel.y + STRIP, panel.stripColor);

            for (int i = 0; i < panel.items.size(); i++) {
                DisplayItem item = panel.items.get(i);
                if (item == null) continue;
                int cellX = PADDING + (i % COLUMNS) * CELL;
                int cellY = panel.y + STRIP + PADDING + (i / COLUMNS) * CELL;
                context.drawItem(item.stack(), cellX + 1, cellY + 1);
                if (item.count() != 1) {
                    String text = formatCount(item.count());
                    int textX = cellX + CELL - 1 - mc.textRenderer.getWidth(text);
                    context.drawText(mc.textRenderer, text, textX, cellY + CELL - 9, 0xFFFFFFFF, true);
                }
            }

            if (panel.boxCount > 1) {
                String text = "x" + panel.boxCount;
                int textX = PANEL_WIDTH - PADDING - mc.textRenderer.getWidth(text);
                context.drawText(mc.textRenderer, text, textX, panel.y + panel.height - 10, 0xFF55FF55, true);
            }
        }
        matrices.popMatrix();

        DisplayItem hovered = hoveredItem(mouseX, mouseY);
        if (hovered != null) {
            context.drawItemTooltip(mc.textRenderer, hovered.stack(), mouseX, mouseY);
        }
    }

    private static String formatCount(int count) {
        if (count >= 1000) return String.format("%.1fk", count / 1000.0);
        return Integer.toString(count);
    }

    /** Mouse position in unscaled panel coordinates, or null outside the panel column. */
    private double[] panelCoords(double mouseX, double mouseY) {
        double s = scale.get();
        double x = (mouseX - leftMargin.get()) / s;
        double y = (mouseY - topMargin.get()) / s - scroll;
        if (x < 0 || x >= PANEL_WIDTH) return null;
        return new double[]{x, y};
    }

    private Panel panelAt(double mouseX, double mouseY) {
        double[] coords = panelCoords(mouseX, mouseY);
        if (coords == null) return null;
        for (Panel panel : panels) {
            if (coords[1] >= panel.y && coords[1] < panel.y + panel.height) return panel;
        }
        return null;
    }

    private DisplayItem hoveredItem(double mouseX, double mouseY) {
        double[] coords = panelCoords(mouseX, mouseY);
        if (coords == null) return null;
        Panel panel = panelAt(mouseX, mouseY);
        if (panel == null) return null;
        int col = (int) ((coords[0] - PADDING) / CELL);
        int row = (int) ((coords[1] - panel.y - STRIP - PADDING) / CELL);
        if (col < 0 || col >= COLUMNS || row < 0 || row >= panel.rows) return null;
        int index = row * COLUMNS + col;
        if (index >= panel.items.size()) return null;
        return panel.items.get(index);
    }

    /** Returns true when the click landed on a panel and was handled. */
    public boolean clickSpread(HandledScreen<?> screen, double mouseX, double mouseY, int button) {
        if (button != 0 || panels.isEmpty()) return false;
        Panel panel = panelAt(mouseX, mouseY);
        if (panel == null) return false;

        ScreenHandler handler = screen.getScreenHandler();
        if (panel.slotIndex >= handler.slots.size()) return true;
        Slot slot = handler.slots.get(panel.slotIndex);
        if (!isShulkerBox(slot.getStack())) return true;
        if (mc.player == null || mc.interactionManager == null) return true;

        if (panel.fromPlayerInventory) {
            // Already in the backpack: pick it up onto the cursor.
            if (!handler.getCursorStack().isEmpty()) {
                warning("Cursor is holding an item, cannot take the shulker box.");
                return true;
            }
            mc.interactionManager.clickSlot(handler.syncId, panel.slotIndex, 0, SlotActionType.PICKUP, mc.player);
        } else {
            // Quick-move into the player inventory, but only when a
            // free slot exists so the box cannot get stuck or lost.
            if (mc.player.getInventory().getEmptySlot() == -1) {
                warning("Inventory is full, cannot take the shulker box.");
                return true;
            }
            mc.interactionManager.clickSlot(handler.syncId, panel.slotIndex, 0, SlotActionType.QUICK_MOVE, mc.player);
        }
        return true;
    }

    /** Returns true when the wheel event was consumed for scrolling the panels. */
    public boolean scrollSpread(double mouseX, double mouseY, double vertical) {
        if (panels.isEmpty() || panelCoords(mouseX, mouseY) == null) return false;
        scroll += vertical * 15;
        clampScroll(mc.getWindow().getScaledHeight());
        return true;
    }
}
