package com.jose.pokecraft.client.pokedex;
 
import com.jose.pokecraft.network.EntityConfigEditPayload;
import com.jose.pokecraft.network.EntityConfigSavePayload;
import com.jose.pokecraft.pokedex.EntityConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
 
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
 
/**
 * Pantalla de la PokéDex. Estructura:
 *  - Pestañas superiores: "Búsqueda" (todos los mods) + una por namespace, con flechas si no caben.
 *  - Buscador + orden (criterio y dirección) y filtros múltiples (Tipo, Categoría, Mod solo en Búsqueda, Estado).
 *  - Cuadrícula con scroll: nombre (cifrado si está bloqueado) y estadísticas compactas debajo.
 *  - Tooltip completo al pasar el ratón sobre un mob desbloqueado.
 *
 * Todo se filtra y ordena en memoria sobre una lista cacheada ({@link PokedexGrid}) que solo se recalcula cuando
 * cambia la pestaña, el texto, un filtro o el orden.
 */
public class PokedexScreen extends Screen {
 
 
    private static final int PAD = 8;
    /** Ancho máximo de cada filtro de la segunda fila (se reduce si no caben todos) y separación entre ellos. */
    private static final int FILTER_MAX_W = 78;
    private static final int FILTER_GAP = 4;
 
    private final Screen parent;
    /** Variante de creativo: todo desbloqueado, sin datos de registro y los clics entregan huevos al cursor. */
    private final boolean creative;
    /** Inventario del jugador y cursor (variante de creativo y ítem del cursor); ver PokedexInventory. */
    private final PokedexInventory inv;
    /** Se vuelve a pedir a MobCatalog en onDataUpdated(): al cambiar EntityConfig cambian las categorías de fortaleza. */
    private List<MobEntry> catalog;
    /** Barra de pestañas (ver PokedexTabs). */
    private final PokedexTabs tabs = new PokedexTabs();
    /** Cuadrícula de mobs con su scroll (ver PokedexGrid). */
    private final PokedexGrid grid;
 
    /** Filtros, criterio y dirección de orden (ver PokedexFilters). */
    private final PokedexFilters filters;
 
 
    private EditBox searchBox;
    /** Texto de búsqueda con el que se abre la pantalla (el guardado de la sesión, o vacío). */
    private String initialSearch = "";
    private Button directionButton;
    private Button saveButton;
    /** Hay cambios hechos en esta sesión que aún no se han escrito al archivo. */
    private boolean unsaved = false;
 
    private int tabTotal = 0;
    private int tabUnlocked = 0;
 
    // Geometría calculada en init()
    private int panelX, panelY, panelW, panelH;
 
    public PokedexScreen(Screen parent) {
        this(parent, false);
    }
 
    public PokedexScreen(Screen parent, boolean creative) {
        super(Component.translatable("gui.pokecraft.pokedex"));
        this.parent = parent;
        this.creative = creative;
        this.grid = new PokedexGrid(creative, this::canEdit, this::isUnlocked);
        this.catalog = MobCatalog.entries();
 
        // En creativo recoge el ítem que ya tuviera el cursor en el inventario creativo (ver PokedexInventory).
        this.inv = new PokedexInventory(creative, parent);
 
        // Mods presentes (para el filtro "Mod"): "minecraft" y el resto por orden alfabético.
        Set<String> namespaces = new TreeSet<>();
        for (MobEntry entry : catalog) namespaces.add(entry.namespace());
        List<String> ordered = new ArrayList<>(namespaces);
        ordered.sort(Comparator.comparing((String ns) -> !ns.equals("minecraft"))
                .thenComparing(MobCatalog::modName, String.CASE_INSENSITIVE_ORDER));
        rebuildTabs();
 
        // Filtros y orden. Cada cambio refiltra al instante.
        filters = new PokedexFilters(creative, ordered, () -> refresh(true));

        // Al reabrir la PokéDex en el mismo mundo se recupera pestaña, búsqueda, filtros, orden y scroll.
        PokedexSession.State saved = PokedexSession.get(creative);
        if (saved != null) {
            filters.restore(saved);
            initialSearch = saved.search();
            grid.setScrollRow(saved.scrollRow());
            tabs.selectKey(saved.tabKey());
        }
    }
 
    // ---------------------------------------------------------------------------------------------
    // Permisos, visibilidad y pestañas
    // ---------------------------------------------------------------------------------------------
 
    /** Operador (nivel 2+) en la PokéDex de creativo: ve todas las entidades y puede activarlas/desactivarlas. */
    private boolean canEdit() {
        var player = Minecraft.getInstance().player;
        return creative && player != null && player.hasPermissions(2);
    }
 
    /** Sin permisos solo se ven las entidades activas; con permisos (creativo) se ven todas. */
    private boolean isVisible(MobEntry entry) {
        return canEdit() || EntityConfig.isEnabled(entry.id());
    }
 
    /** Reconstruye las pestañas según lo que hay que mostrar (la configuración puede cambiar en vivo). */
    private void rebuildTabs() {
        tabs.rebuild(catalog, creative, canEdit(), this::isVisible);
    }

    // ---------------------------------------------------------------------------------------------
    // Ciclo de vida
    // ---------------------------------------------------------------------------------------------
 
    @Override
    protected void init() {
        panelW = Mth.clamp(width - 24, 280, 420);
        panelX = (width - panelW) / 2;
        if (creative) {
            // La PokéDex sube y deja sitio debajo para el inventario del jugador (27 slots + hotbar).
            panelH = Mth.clamp(height - PokedexTabs.TAB_H - PokedexInventory.INV_GAP - PokedexInventory.INV_H - 12, 120, 260);
            int total = PokedexTabs.TAB_H + panelH + PokedexInventory.INV_GAP + PokedexInventory.INV_H;
            panelY = Math.max(4, (height - total) / 2) + PokedexTabs.TAB_H;
            inv.setOrigin((width - PokedexInventory.INV_W) / 2, panelY + panelH + PokedexInventory.INV_GAP);
        } else {
            panelH = Mth.clamp(height - 56, 190, 260);
            panelY = Mth.clamp((height - panelH) / 2 + 10, PokedexTabs.TAB_H + 4, Math.max(PokedexTabs.TAB_H + 4, height - panelH - 4));
        }
 
        tabs.setBounds(panelX, panelY, panelW);

        int rowA = panelY + 18;
        int rowB = rowA + 22;
        int directionW = 44;
        int sortW = 96;
        int searchW = panelW - 2 * PAD - directionW - sortW - 8;
 
        String previous = searchBox == null ? initialSearch : searchBox.getValue();
        searchBox = new EditBox(font, panelX + PAD, rowA, searchW, 16, Component.translatable("pokecraft.pokedex.search"));
        searchBox.setHint(Component.translatable("pokecraft.pokedex.search_hint").withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setMaxLength(48);
        searchBox.setValue(previous);
        searchBox.setResponder(text -> refresh(true));
        addRenderableWidget(searchBox);
        setInitialFocus(searchBox);
 
        filters.sort.setBounds(panelX + PAD + searchW + 4, rowA, sortW, 16);
        directionButton = addRenderableWidget(Button.builder(directionLabel(), button -> {
            filters.ascending = !filters.ascending;
            button.setMessage(directionLabel());
            refresh(true);
        }).bounds(panelX + panelW - PAD - directionW, rowA, directionW, 16).build());
 
        layoutFilters(rowB);
        addRenderableWidget(new FilterClearButton(panelX + panelW - PAD - FilterClearButton.SIZE, rowB, () -> {
            filters.clearFilters();
            for (Dropdown<?> dropdown : visibleDropdowns()) dropdown.close();
            refresh(true);
        }));
 
        saveButton = null;
        if (canEdit()) {
            int saveW = 56;
            saveButton = addRenderableWidget(Button.builder(saveLabel(), button -> {
                PacketDistributor.sendToServer(EntityConfigSavePayload.INSTANCE);
                unsaved = false;
                button.setMessage(saveLabel());
            }).bounds(panelX + PAD + font.width(title) + 10, panelY + 3, saveW, 14).build());
        }
 
        int gridTop = rowB + 22;
        grid.setBounds(panelX + PAD, gridTop, panelW - 2 * PAD - PokedexGrid.SCROLLBAR_W - 2,
                panelY + panelH - PAD - gridTop);

        refresh(false);
    }
 
    /**
     * Coloca los filtros de la segunda fila. Con hasta 4 filtros a la vez (Tipo, Categoría, Mod en Búsqueda y
     * Estado/Activo) el ancho de cada uno se reparte para que quepan en el panel más estrecho.
     */
    private void layoutFilters(int rowB) {
        List<Dropdown<?>> filters = visibleFilters();
        // A la derecha de los filtros queda el botón de limpiar filtros.
        int available = panelW - 2 * PAD - FilterClearButton.SIZE - FILTER_GAP;
        int fw = Math.min(FILTER_MAX_W, (available - FILTER_GAP * (filters.size() - 1)) / filters.size());
        int fx = panelX + PAD;
        for (Dropdown<?> filter : filters) {
            filter.setBounds(fx, rowB, fw, 16);
            fx += fw + FILTER_GAP;
        }
    }
 
    /** Filtros visibles de la segunda fila, en el orden en que se dibujan. "Mod" solo existe en la pestaña de Búsqueda. */
    private List<Dropdown<?>> visibleFilters() {
        List<Dropdown<?>> list = new ArrayList<>();
        list.add(filters.kind);
        list.add(filters.strength);
        if (tabs.active().isSearch()) list.add(filters.mod);
        if (!creative) list.add(filters.state);
        else if (canEdit()) list.add(filters.enabled);
        return list;
    }
 
    private List<Dropdown<?>> visibleDropdowns() {
        List<Dropdown<?>> list = visibleFilters();
        list.add(filters.sort);
        return list;
    }
 
    @Nullable
    private Dropdown<?> openDropdown() {
        for (Dropdown<?> dropdown : visibleDropdowns()) {
            if (dropdown.isOpen()) return dropdown;
        }
        return null;
    }
 
    private Component saveLabel() {
        Component label = Component.translatable("pokecraft.pokedex.save");
        return unsaved ? Component.empty().append(label).append("*") : label;
    }
 
    private Component directionLabel() {
        return Component.translatable(filters.ascending ? "pokecraft.pokedex.asc" : "pokecraft.pokedex.desc");
    }
 
    /** En creativo todo está desbloqueado; en supervivencia depende del progreso del jugador. */
    private boolean isUnlocked(MobEntry entry) {
        return creative || ClientPokedexData.isUnlocked(entry.id());
    }
 
    /** Llamado cuando llegan descubrimientos nuevos con la pantalla ya abierta. */
    public void onDataUpdated() {
        catalog = MobCatalog.entries(); // incluye la reclasificación de fortaleza si cambió la configuración
        rebuildTabs();
        refresh(false);
    }
 
    @Override
    public void onClose() {
        minecraft.setScreen(parent);
        // Al volver al inventario creativo, el ítem del cursor vuelve con el jugador.
        inv.giveCursorBack(parent);
    }
 
    /** Se llama al cerrar o reemplazar la pantalla (no al cambiar el tamaño de la ventana): guarda el estado. */
    @Override
    public void removed() {
        PokedexSession.save(creative, filters.capture(tabs.activeKey(), searchBox == null ? initialSearch : searchBox.getValue(), grid.scrollRow()));
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
 
    // ---------------------------------------------------------------------------------------------
    // Filtrado y ordenamiento (en memoria)
    // ---------------------------------------------------------------------------------------------
 
    private void refresh(boolean resetScroll) {
        PokedexTabs.Tab tab = tabs.active();
 
        // Totales de la pestaña (sin filtros) para el contador "Registrados".
        tabTotal = 0;
        tabUnlocked = 0;
        List<MobEntry> source = new ArrayList<>();
        for (MobEntry entry : catalog) {
            if (!isVisible(entry) || !tab.accepts(entry, creative)) continue;
            source.add(entry);
            tabTotal++;
            if (isUnlocked(entry)) tabUnlocked++;
        }
 
        String query = searchBox == null ? "" : searchBox.getValue().trim().toLowerCase(Locale.ROOT);
        boolean searching = !query.isEmpty();
 
        List<MobEntry> result = new ArrayList<>();
        for (MobEntry entry : source) {
            boolean unlocked = isUnlocked(entry);
 
            // Restricción estricta: una búsqueda con texto NUNCA encuentra ni muestra mobs bloqueados.
            if (searching) {
                if (!unlocked) continue;
                if (!entry.sortName().toLowerCase(Locale.ROOT).contains(query)) continue;
            }
            if (!filters.matches(entry, unlocked, tab.isSearch(), canEdit())) continue;

            result.add(entry);
        }
 
        result.sort(filters.comparator(this::isUnlocked));
 
        grid.setEntries(result, resetScroll);
    }

    /** La pestaña activa cambió: se cierran los menús, se recolocan los filtros (Mod solo en Búsqueda) y se refiltra. */
    private void onTabChanged() {
        for (Dropdown<?> dropdown : visibleDropdowns()) dropdown.close();
        layoutFilters(panelY + 18 + 22);
        refresh(true);
    }

    // ---------------------------------------------------------------------------------------------
    // Dibujo
    // ---------------------------------------------------------------------------------------------
 
    private int tabY() {
        return panelY - PokedexTabs.TAB_H;
    }
 
    /** Fondo + panel + pestañas. Se pinta aquí para quedar DEBAJO de los widgets (Screen.render llama a esto primero). */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        PokedexUi.raised(g, panelX, panelY, panelW, panelH, PokedexUi.PANEL_FILL);
        tabs.render(g, font, mouseX, mouseY);
 
        g.drawString(font, title, panelX + PAD, panelY + 6, PokedexUi.TEXT_DARK, false);
        Component counter = creative
                ? Component.translatable("pokecraft.pokedex.creative_count", tabTotal)
                : Component.translatable("pokecraft.pokedex.registered_count", tabUnlocked, tabTotal);
        g.drawString(font, counter, panelX + panelW - PAD - font.width(counter), panelY + 6, PokedexUi.TEXT_DARK, false);
    }
 
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick); // fondo + panel + buscador + botón de dirección
 
        for (Dropdown<?> dropdown : visibleDropdowns()) {
            dropdown.renderButton(g, font, mouseX, mouseY);
        }
 
        grid.render(g, mouseX, mouseY, !creative && !searchBox.getValue().isBlank());
        if (creative) inv.render(g, mouseX, mouseY, openDropdown() == null);
 
        Dropdown<?> open = openDropdown();
        if (open != null) {
            open.renderPopup(g, font, mouseX, mouseY); // con un menú abierto no se muestran tooltips por debajo
        } else {
            MobEntry hovered = grid.entryAt(mouseX, mouseY);
            if (hovered != null && grid.toggleAt(mouseX, mouseY) != null) {
                g.renderComponentTooltip(font, List.of(
                        Component.translatable("pokecraft.pokedex.toggle.title"),
                        Component.translatable("pokecraft.pokedex.toggle.hint").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
            } else if (hovered != null) {
                g.renderComponentTooltip(font, PokedexTooltips.build(hovered, creative), mouseX, mouseY);
            } else {
                ItemStack hoveredItem = creative ? inv.stackAt(mouseX, mouseY) : ItemStack.EMPTY;
                PokedexTabs.Tab tab = tabs.tabAt(mouseX, mouseY);
                if (!hoveredItem.isEmpty()) g.renderTooltip(font, hoveredItem, mouseX, mouseY);
                else if (tab != null) g.renderComponentTooltip(font, tab.tooltip(), mouseX, mouseY);
            }
        }
 
        inv.renderCarried(g, mouseX, mouseY);
    }
 
    // ---------------------------------------------------------------------------------------------
    // Límites de la interfaz
    // ---------------------------------------------------------------------------------------------
 
    /** ¿El punto está dentro de la interfaz (panel, pestañas o bloque de inventario)? Fuera = soltar el ítem al mundo. */
    private boolean isInsideInterface(double mouseX, double mouseY) {
        if (mouseX >= panelX && mouseX < panelX + panelW && mouseY >= tabY() && mouseY < panelY + panelH) return true;
        return creative && inv.contains(mouseX, mouseY);
    }
 
    /** Cambia el valor en vivo (el servidor valida el permiso y lo reenvía a todos); "Guardar" lo escribe al archivo. */
    private void toggle(MobEntry entry) {
        boolean value = !EntityConfig.isEnabled(entry.id());
        EntityConfig.set(entry.id(), value); // reflejo inmediato en esta pantalla
        PacketDistributor.sendToServer(new EntityConfigEditPayload(entry.id(), value));
        unsaved = true;
        if (saveButton != null) saveButton.setMessage(saveLabel());
        onDataUpdated();
    }
 
    // ---------------------------------------------------------------------------------------------
    // Entrada
    // ---------------------------------------------------------------------------------------------
 
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 1. Con un menú abierto, él se queda con el clic (elige una casilla o se cierra).
        Dropdown<?> open = openDropdown();
        if (open != null) {
            open.mouseClicked(mouseX, mouseY, button);
            return true;
        }
 
        // 2. Botones de los menús desplegables.
        for (Dropdown<?> dropdown : visibleDropdowns()) {
            if (dropdown.mouseClicked(mouseX, mouseY, button)) return true;
        }
 
        // 2b. Selector true/false de una entidad (operadores en creativo).
        if (button == 0) {
            MobEntry toggled = grid.toggleAt(mouseX, mouseY);
            if (toggled != null) {
                toggle(toggled);
                return true;
            }
        }
 
        // 2c. Creativo: clic sobre una casilla de mob (huevo al cursor, descartar, acumular) o del inventario.
        if (creative) {
            MobEntry cell = grid.entryAt(mouseX, mouseY);
            if (cell != null) {
                inv.handleCreativeClick(cell, button);
                return true;
            }
            int slotIndex = inv.slotAt(mouseX, mouseY);
            if (slotIndex >= 0) {
                inv.startInteraction(slotIndex, button);
                return true;
            }
        }
 
        if (button == 0) {
            // 3. Pestañas y sus flechas.
            PokedexTabs.Click tabClick = tabs.mouseClicked(mouseX, mouseY);
            if (tabClick == PokedexTabs.Click.CHANGED) onTabChanged();
            if (tabClick != PokedexTabs.Click.IGNORED) return true;

            // 4. Barra de desplazamiento.
            if (grid.mouseClicked(mouseX, mouseY)) return true;
        }

        // Fuera de toda la interfaz: se suelta el ítem del cursor al mundo.
        if (!isInsideInterface(mouseX, mouseY)) {
            inv.dropCursorItem(button);
            return true;
        }
 
        return super.mouseClicked(mouseX, mouseY, button);
    }
 
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (inv.onDrag(mouseX, mouseY)) return true;
        if (grid.mouseDragged(mouseY)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }
 
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (inv.onRelease(button)) return true;
        grid.mouseReleased();
        return super.mouseReleased(mouseX, mouseY, button);
    }
 
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Dropdown<?> open = openDropdown();
        if (open != null) {
            open.mouseScrolled(mouseX, mouseY, scrollY);
            return true;
        }
        if (tabs.mouseScrolled(mouseX, mouseY, scrollY)) return true;
        grid.mouseScrolled(scrollY);
        return true;
    }
 
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            Dropdown<?> open = openDropdown();
            if (open != null) {
                open.close();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}