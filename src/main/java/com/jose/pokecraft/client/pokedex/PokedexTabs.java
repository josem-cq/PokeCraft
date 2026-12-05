package com.jose.pokecraft.client.pokedex;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Barra de pestañas de la PokéDex: "Búsqueda" (todos los mods) + una por pestaña de creativo con mobs + "Otros"
 * (entidades sin huevo, solo creativo). Guarda cuál está activa y el desplazamiento, y se encarga de dibujarse,
 * de los clics y de la rueda sobre la barra.
 */
final class PokedexTabs {

    static final int TAB_W = 28;
    static final int TAB_H = 22;
    /** Clave de la pestaña "Otros" (entidades sin huevo, solo creativo). */
    static final String OTHERS_KEY = "#others";

    /**
     * Pestaña con el icono de la pestaña de creativo correspondiente (la Búsqueda lleva una brújula). El nombre del mod
     * (y el de la pestaña de creativo si el mod tiene varias) va en el tooltip.
     */
    record Tab(@Nullable String key, ItemStack icon, List<Component> tooltip) {
        boolean isSearch() {
            return key == null;
        }

        boolean isOthers() {
            return OTHERS_KEY.equals(key);
        }

        /** Si la entrada se muestra en esta pestaña. */
        boolean accepts(MobEntry entry, boolean creative) {
            if (isSearch()) return true;
            if (isOthers()) return !entry.hasEgg();
            // En creativo las pestañas normales solo tienen entidades con huevo; las demás van a "Otros".
            return entry.tabKey().equals(key) && (!creative || entry.hasEgg());
        }
    }

    /** Resultado de un clic sobre la barra. */
    enum Click { IGNORED, CONSUMED, CHANGED }

    private final List<Tab> tabs = new ArrayList<>();
    private int active = 0;
    private int scroll = 0;
    private int panelX, panelY, panelW;

    void setBounds(int panelX, int panelY, int panelW) {
        this.panelX = panelX;
        this.panelY = panelY;
        this.panelW = panelW;
    }

    // ---------------------------------------------------------------------------------------------
    // Estado
    // ---------------------------------------------------------------------------------------------

    Tab active() {
        return tabs.get(active);
    }

    /** Clave de la pestaña activa ({@code null} = Búsqueda). */
    @Nullable
    String activeKey() {
        return active().key();
    }

    /** Activa la pestaña con esa clave si existe (si no, no cambia nada). */
    void selectKey(@Nullable String key) {
        for (int i = 0; i < tabs.size(); i++) {
            if (java.util.Objects.equals(key, tabs.get(i).key())) {
                active = i;
                return;
            }
        }
    }

    /**
     * Reconstruye las pestañas según lo que hay que mostrar (la configuración puede cambiar en vivo) y conserva la
     * activa si sigue existiendo.
     */
    void rebuild(List<MobEntry> catalog, boolean creative, boolean canEdit, Predicate<MobEntry> visible) {
        String previous = tabs.isEmpty() || active >= tabs.size() ? null : tabs.get(active).key();
        tabs.clear();
        tabs.add(new Tab(null, new ItemStack(Items.COMPASS),
                List.of(Component.translatable("pokecraft.pokedex.tab.search"))));

        Set<String> usedKeys = new HashSet<>();
        boolean anyOthers = false;
        for (MobEntry entry : catalog) {
            if (!visible.test(entry)) continue;
            if (creative && !entry.hasEgg()) anyOthers = true;
            else usedKeys.add(entry.tabKey());
        }

        List<MobCatalog.TabInfo> infos = new ArrayList<>();
        for (MobCatalog.TabInfo info : MobCatalog.tabs()) {
            if (usedKeys.contains(info.key())) infos.add(info);
        }
        Map<String, Integer> perMod = new HashMap<>();
        for (MobCatalog.TabInfo info : infos) perMod.merge(info.namespace(), 1, Integer::sum);

        for (MobCatalog.TabInfo info : infos) {
            List<Component> tooltip = new ArrayList<>();
            if (perMod.get(info.namespace()) > 1) {
                tooltip.add(info.name().copy().withStyle(ChatFormatting.WHITE));
                tooltip.add(Component.literal(MobCatalog.modName(info.namespace())).withStyle(ChatFormatting.GRAY));
            } else {
                tooltip.add(Component.literal(MobCatalog.modName(info.namespace())));
            }
            tabs.add(new Tab(info.key(), info.icon(), tooltip));
        }

        // "Otros": entidades sin huevo (depuración). Sin permisos solo aparece si hay alguna activa.
        if (creative && (anyOthers || canEdit)) {
            tabs.add(new Tab(OTHERS_KEY, new ItemStack(Items.BARRIER), List.of(
                    Component.translatable("pokecraft.pokedex.tab.others"),
                    Component.translatable("pokecraft.pokedex.tab.others_hint").withStyle(ChatFormatting.GRAY))));
        }

        active = 0;
        if (previous != null) selectKey(previous);
    }

    // ---------------------------------------------------------------------------------------------
    // Geometría
    // ---------------------------------------------------------------------------------------------

    private int areaX() {
        return panelX + 16;
    }

    private int visibleCount() {
        return Math.max(1, (panelW - 32) / TAB_W);
    }

    private int tabY() {
        return panelY - TAB_H;
    }

    private int maxScroll() {
        return Math.max(0, tabs.size() - visibleCount());
    }

    /** ¿El punto está en la franja de pestañas (encima del panel)? */
    boolean contains(double mouseX, double mouseY) {
        return mouseY >= tabY() && mouseY < panelY;
    }

    @Nullable
    Tab tabAt(double mouseX, double mouseY) {
        int index = indexAt(mouseX, mouseY);
        return index >= 0 ? tabs.get(index) : null;
    }

    private int indexAt(double mouseX, double mouseY) {
        if (!contains(mouseX, mouseY)) return -1;
        int slot = (int) ((mouseX - areaX()) / TAB_W);
        if (mouseX < areaX() || slot < 0 || slot >= visibleCount()) return -1;
        int index = slot + scroll;
        return index < tabs.size() ? index : -1;
    }

    // ---------------------------------------------------------------------------------------------
    // Entrada
    // ---------------------------------------------------------------------------------------------

    /** Clic izquierdo: flechas, o selección de pestaña (CHANGED solo si cambia la activa). */
    Click mouseClicked(double mouseX, double mouseY) {
        if (!contains(mouseX, mouseY)) return Click.IGNORED;
        if (mouseX >= panelX && mouseX < panelX + 16) {
            scroll = Math.max(0, scroll - 1);
            return Click.CONSUMED;
        }
        if (mouseX >= panelX + panelW - 16 && mouseX < panelX + panelW) {
            scroll = Math.min(maxScroll(), scroll + 1);
            return Click.CONSUMED;
        }
        int index = indexAt(mouseX, mouseY);
        if (index < 0) return Click.IGNORED;
        if (index == active) return Click.CONSUMED;
        active = index;
        return Click.CHANGED;
    }

    /** Rueda sobre la barra: desplaza las pestañas. Devuelve true si el ratón estaba sobre ella. */
    boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        if (!contains(mouseX, mouseY)) return false;
        scroll = Mth.clamp(scroll - (int) Math.signum(scrollY), 0, maxScroll());
        return true;
    }

    // ---------------------------------------------------------------------------------------------
    // Dibujo
    // ---------------------------------------------------------------------------------------------

    void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        int visible = visibleCount();
        scroll = Mth.clamp(scroll, 0, maxScroll());

        for (int i = 0; i < visible; i++) {
            int index = i + scroll;
            if (index >= tabs.size()) break;
            int x = areaX() + i * TAB_W;
            boolean isActive = index == active;
            boolean hover = mouseX >= x && mouseX < x + TAB_W && mouseY >= tabY() && mouseY < tabY() + TAB_H;

            // La pestaña activa baja 2 px para tapar el borde superior del panel y fundirse con él.
            int top = isActive ? tabY() : tabY() + 3;
            int bottom = isActive ? panelY + 2 : panelY;
            g.fill(x, top, x + TAB_W, bottom, 0xFF000000);
            g.fill(x + 1, top + 1, x + TAB_W - 1, bottom, 0xFFFFFFFF);
            g.fill(x + 2, top + 2, x + TAB_W - 2, bottom, isActive ? PokedexUi.PANEL_FILL : (hover ? 0xFFA6A6A6 : 0xFF8B8B8B));

            g.renderItem(tabs.get(index).icon(), x + (TAB_W - 16) / 2, top + (isActive ? 4 : 2));
        }

        // Flechas de desplazamiento de pestañas
        boolean canLeft = scroll > 0;
        boolean canRight = scroll + visible < tabs.size();
        g.drawString(font, "<", panelX + 5, tabY() + 10, canLeft ? 0xFFFFFFFF : 0xFF606060, true);
        g.drawString(font, ">", panelX + panelW - 11, tabY() + 10, canRight ? 0xFFFFFFFF : 0xFF606060, true);
    }
}
