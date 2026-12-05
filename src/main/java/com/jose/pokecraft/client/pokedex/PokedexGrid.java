package com.jose.pokecraft.client.pokedex;

import com.jose.pokecraft.pokedex.EntityConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Cuadrícula de mobs de la PokéDex: casillas con nombre y estadísticas, selector true/false (operadores en creativo),
 * barra de desplazamiento y scroll. Solo conoce la lista que se le da; el filtrado y el orden lo hace la pantalla.
 */
final class PokedexGrid {

    // Fuente de la mesa de encantamientos (alfabeto galáctico estándar).
    private static final ResourceLocation ALT_FONT = ResourceLocation.withDefaultNamespace("alt");
    private static final ResourceLocation HEART_SPRITE = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private static final ResourceLocation ARMOR_SPRITE = ResourceLocation.withDefaultNamespace("hud/armor_full");

    static final int CELL_H = 28;
    static final int MIN_CELL_W = 118;
    static final int SCROLLBAR_W = 6;
    private static final int TOGGLE_SIZE = 14;
    private static final float STATS_SCALE = 0.72F;

    private final Font font = Minecraft.getInstance().font;
    private final boolean creative;
    private final BooleanSupplier canEdit;
    private final Predicate<MobEntry> isUnlocked;
    private final ItemStack swordIcon = new ItemStack(Items.IRON_SWORD);

    /** Lista filtrada y ordenada que se muestra. */
    private List<MobEntry> entries = List.of();
    private int scrollRow = 0;
    private boolean draggingScrollbar = false;

    // Geometría (la pone la pantalla en init)
    private int gridX, gridY, gridW, gridH;
    private int cols = 1, cellW = MIN_CELL_W, visibleRows = 1;

    PokedexGrid(boolean creative, BooleanSupplier canEdit, Predicate<MobEntry> isUnlocked) {
        this.creative = creative;
        this.canEdit = canEdit;
        this.isUnlocked = isUnlocked;
    }

    // ---------------------------------------------------------------------------------------------
    // Estado
    // ---------------------------------------------------------------------------------------------

    /** Área de casillas (sin la barra de desplazamiento, que queda 2 px a su derecha). */
    void setBounds(int x, int y, int w, int h) {
        gridX = x;
        gridY = y;
        gridW = w;
        gridH = h;
        cols = Math.max(1, gridW / MIN_CELL_W);
        cellW = gridW / cols;
        visibleRows = Math.max(1, gridH / CELL_H);
        // El scroll se ajusta en setEntries (aquí la lista puede estar aún vacía al restaurar el estado guardado).
    }

    /** Cambia la lista mostrada. Con resetScroll vuelve arriba; si no, solo se ajusta al nuevo largo. */
    void setEntries(List<MobEntry> list, boolean resetScroll) {
        entries = list;
        if (resetScroll) scrollRow = 0;
        scrollRow = Mth.clamp(scrollRow, 0, maxScrollRow());
    }

    int scrollRow() {
        return scrollRow;
    }

    /** Fija el scroll sin ajustarlo (se ajusta al llegar la lista con setEntries). */
    void setScrollRow(int row) {
        scrollRow = Math.max(0, row);
    }

    private int totalRows() {
        return (entries.size() + cols - 1) / cols;
    }

    private int maxScrollRow() {
        return Math.max(0, totalRows() - visibleRows);
    }

    // ---------------------------------------------------------------------------------------------
    // Entrada
    // ---------------------------------------------------------------------------------------------

    /** Clic izquierdo sobre la barra de desplazamiento: empieza a arrastrarla. */
    boolean mouseClicked(double mouseX, double mouseY) {
        int trackX = gridX + gridW + 2;
        if (maxScrollRow() > 0 && mouseX >= trackX && mouseX < trackX + SCROLLBAR_W
                && mouseY >= gridY && mouseY < gridY + gridH) {
            draggingScrollbar = true;
            scrollToMouse(mouseY);
            return true;
        }
        return false;
    }

    boolean mouseDragged(double mouseY) {
        if (!draggingScrollbar) return false;
        scrollToMouse(mouseY);
        return true;
    }

    void mouseReleased() {
        draggingScrollbar = false;
    }

    void mouseScrolled(double scrollY) {
        scrollRow = Mth.clamp(scrollRow - (int) Math.signum(scrollY), 0, maxScrollRow());
    }

    // ---------------------------------------------------------------------------------------------
    // Dibujo y consultas (extraídos de PokedexScreen)
    // ---------------------------------------------------------------------------------------------

    void render(GuiGraphics g, int mouseX, int mouseY, boolean showSearchHint) {
        PokedexUi.inset(g, gridX - 1, gridY - 1, gridW + 2, gridH + 2, 0xFF2B2B2B);
 
        if (entries.isEmpty()) {
            Component message = Component.translatable("pokecraft.pokedex.empty");
            g.drawCenteredString(font, message, gridX + gridW / 2, gridY + gridH / 2 - 8, 0xFFAAAAAA);
            if (showSearchHint) {
                g.drawCenteredString(font, Component.translatable("pokecraft.pokedex.empty_search_hint"),
                        gridX + gridW / 2, gridY + gridH / 2 + 4, 0xFF777777);
            }
            return;
        }
 
        g.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        int first = scrollRow * cols;
        int last = Math.min(entries.size(), first + visibleRows * cols);
        for (int i = first; i < last; i++) {
            int slot = i - first;
            int cx = gridX + (slot % cols) * cellW;
            int cy = gridY + (slot / cols) * CELL_H;
            boolean hover = mouseX >= cx && mouseX < cx + cellW && mouseY >= cy && mouseY < cy + CELL_H
                    && mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH;
            renderCell(g, entries.get(i), cx, cy, hover);
        }
        g.disableScissor();
 
        renderScrollbar(g);
    }
 
    private void renderCell(GuiGraphics g, MobEntry entry, int x, int y, boolean hover) {
        boolean unlocked = isUnlocked.test(entry);
        g.fill(x + 1, y + 1, x + cellW - 1, y + CELL_H - 1, hover ? 0xFF5C5C6E : 0xFF444444);
 
        // Icono: huevo del mob si está desbloqueado (en creativo, el de depuración si no tiene); interrogación si no.
        ItemStack shownIcon = creative ? entry.giveStack() : entry.icon();
        if (unlocked && !shownIcon.isEmpty()) {
            g.renderItem(shownIcon, x + 4, y + 6);
        } else {
            g.drawString(font, unlocked ? "·" : "?", x + 10, y + 10, 0xFF777777, false);
        }
 
        int textX = x + 24;
        int maxWidth = cellW - 28 - (canEdit.getAsBoolean() ? TOGGLE_SIZE + 4 : 0);
 
        if (canEdit.getAsBoolean()) renderToggle(g, entry, x + cellW - TOGGLE_SIZE - 4, y + 4);
 
        // El color de la categoría de fortaleza se muestra también con el mob bloqueado (ver censoredName).
        Component name = unlocked ? entry.strength().colorize(entry.displayName()) : censoredName(entry);
        FormattedCharSequence line = Language.getInstance().getVisualOrder(font.substrByWidth(name, maxWidth));
        g.drawString(font, line, textX, y + 5, unlocked ? 0xFFFFFFFF : 0xFFAAAAAA, true);
 
        if (unlocked) {
            drawCompactStats(g, entry, textX, y + 16);
        } else {
            drawScaled(g, Component.translatable("pokecraft.pokedex.locked"), textX, y + 16, 0xFF777777);
        }
    }
 
    private void renderToggle(GuiGraphics g, MobEntry entry, int x, int y) {
        boolean enabled = EntityConfig.isEnabled(entry.id());
        PokedexUi.inset(g, x, y, TOGGLE_SIZE, TOGGLE_SIZE, enabled ? 0xFF2E7D32 : 0xFF9E2A2A);
        String letter = enabled ? "T" : "F";
        g.drawString(font, letter, x + (TOGGLE_SIZE - font.width(letter)) / 2 + 1, y + 3, 0xFFFFFFFF, false);
    }
 
    /** Entrada cuyo selector true/false está bajo el ratón (solo con permisos), o null. */
    @Nullable
    MobEntry toggleAt(double mouseX, double mouseY) {
        if (!canEdit.getAsBoolean()) return null;
        MobEntry entry = entryAt(mouseX, mouseY);
        if (entry == null) return null;
        int col = (int) ((mouseX - gridX) / cellW);
        int row = (int) ((mouseY - gridY) / CELL_H);
        int cellX = gridX + col * cellW;
        int cellY = gridY + row * CELL_H;
        int tx = cellX + cellW - TOGGLE_SIZE - 4;
        int ty = cellY + 4;
        return mouseX >= tx && mouseX < tx + TOGGLE_SIZE && mouseY >= ty && mouseY < ty + TOGGLE_SIZE ? entry : null;
    }
 
    /**
     * Nombre de un mob bloqueado: su nombre real escrito con la fuente de la mesa de encantamientos, pintado con el
     * color de su categoría de fortaleza (la categoría es visible aunque el mob no esté descubierto).
     */
    private static Component censoredName(MobEntry entry) {
        return Component.literal(entry.sortName())
                .withStyle(Style.EMPTY.withFont(ALT_FONT).withColor(entry.strength().color()));
    }
 
    private void drawScaled(GuiGraphics g, Component text, int x, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(STATS_SCALE, STATS_SCALE, 1.0F);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }
 
    /** "Neutral  ❤4  🛡0  ⚔2" dibujado con los iconos vanilla (corazón, armadura, espada) a escala reducida. */
    private void drawCompactStats(GuiGraphics g, MobEntry entry, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(STATS_SCALE, STATS_SCALE, 1.0F);
 
        int cx = 0;
        Component kind = entry.kind().label();
        g.drawString(font, kind, cx, 0, 0xFFFFFFFF, false);
        cx += font.width(kind) + 5;
 
        g.blitSprite(HEART_SPRITE, cx, -1, 9, 9);
        cx += 10;
        String hearts = PokedexTooltips.number(entry.hearts());
        g.drawString(font, hearts, cx, 0, 0xFFFFFFFF, false);
        cx += font.width(hearts) + 5;
 
        g.blitSprite(ARMOR_SPRITE, cx, -1, 9, 9);
        cx += 10;
        String shields = PokedexTooltips.number(entry.shields());
        g.drawString(font, shields, cx, 0, 0xFFFFFFFF, false);
        cx += font.width(shields) + 5;
 
        g.pose().pushPose();
        g.pose().translate(cx, -1, 0);
        g.pose().scale(9.0F / 16.0F, 9.0F / 16.0F, 1.0F);
        g.renderItem(swordIcon, 0, 0);
        g.pose().popPose();
        cx += 10;
        g.drawString(font, PokedexTooltips.number(entry.damage()), cx, 0, 0xFFFFFFFF, false);
 
        g.pose().popPose();
    }
 
    private void renderScrollbar(GuiGraphics g) {
        int trackX = gridX + gridW + 2;
        g.fill(trackX, gridY, trackX + SCROLLBAR_W, gridY + gridH, 0xFF1A1A1A);
 
        int max = maxScrollRow();
        if (max <= 0) {
            g.fill(trackX, gridY, trackX + SCROLLBAR_W, gridY + gridH, 0xFF555555);
            return;
        }
        int thumbH = scrollbarThumbHeight();
        int thumbY = gridY + (int) ((gridH - thumbH) * (scrollRow / (float) max));
        g.fill(trackX, thumbY, trackX + SCROLLBAR_W, thumbY + thumbH, 0xFF000000);
        g.fill(trackX, thumbY, trackX + SCROLLBAR_W - 1, thumbY + thumbH - 1, 0xFFC6C6C6);
        g.fill(trackX + 1, thumbY + 1, trackX + SCROLLBAR_W - 1, thumbY + thumbH - 1, 0xFF8B8B8B);
    }
 
    private int scrollbarThumbHeight() {
        return Math.max(16, (int) (gridH * (visibleRows / (float) Math.max(visibleRows, totalRows()))));
    }
 
    @Nullable
    MobEntry entryAt(double mouseX, double mouseY) {
        if (mouseX < gridX || mouseX >= gridX + gridW || mouseY < gridY || mouseY >= gridY + gridH) return null;
        int col = (int) ((mouseX - gridX) / cellW);
        int row = (int) ((mouseY - gridY) / CELL_H);
        if (col >= cols || row >= visibleRows) return null;
        int index = (row + scrollRow) * cols + col;
        return index >= 0 && index < entries.size() ? entries.get(index) : null;
    }
 

    private void scrollToMouse(double mouseY) {
        int max = maxScrollRow();
        int thumbH = scrollbarThumbHeight();
        double fraction = (mouseY - gridY - thumbH / 2.0) / Math.max(1, gridH - thumbH);
        scrollRow = Mth.clamp((int) Math.round(fraction * max), 0, max);
    }
}
