package com.jose.pokecraft.client.pokedex;
 
import com.jose.pokecraft.network.EntityConfigEditPayload;
import com.jose.pokecraft.network.EntityConfigSavePayload;
import com.jose.pokecraft.pokedex.EntityConfig;
import com.jose.pokecraft.pokedex.MobKind;
import com.jose.pokecraft.pokedex.MobStrength;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
 
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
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
 * Todo se filtra y ordena en memoria sobre una lista cacheada ({@link #filtered}) que solo se recalcula cuando
 * cambia la pestaña, el texto, un filtro o el orden.
 */
public class PokedexScreen extends Screen {
 
    // Fuente de la mesa de encantamientos (alfabeto galáctico estándar).
    private static final ResourceLocation ALT_FONT = ResourceLocation.withDefaultNamespace("alt");
    private static final ResourceLocation HEART_SPRITE = ResourceLocation.withDefaultNamespace("hud/heart/full");
    private static final ResourceLocation ARMOR_SPRITE = ResourceLocation.withDefaultNamespace("hud/armor_full");
 
    private static final int CELL_H = 28;
    private static final int TOGGLE_SIZE = 14;
    private static final int MIN_CELL_W = 118;
    private static final int TAB_W = 28;
    /** Clave de la pestaña "Otros" (entidades sin huevo, solo creativo). */
    private static final String OTHERS_KEY = "#others";
    private static final int TAB_H = 22;
    private static final int PAD = 8;
    private static final int SCROLLBAR_W = 6;
    private static final float STATS_SCALE = 0.72F;
    /** Ancho máximo de cada filtro de la segunda fila (se reduce si no caben todos) y separación entre ellos. */
    private static final int FILTER_MAX_W = 78;
    private static final int FILTER_GAP = 4;
 
    /**
     * Pestaña con el icono de la pestaña de creativo correspondiente (la Búsqueda lleva una brújula). El nombre del mod
     * (y el de la pestaña de creativo si el mod tiene varias) va en el tooltip.
     */
    private record Tab(@Nullable String key, ItemStack icon, List<Component> tooltip) {
        boolean isSearch() {
            return key == null;
        }
 
        boolean isOthers() {
            return OTHERS_KEY.equals(key);
        }
    }
 
    private final Screen parent;
    /** Variante de creativo: todo desbloqueado, sin datos de registro y los clics entregan huevos al cursor. */
    private final boolean creative;
    /** Inventario del jugador y cursor (variante de creativo y ítem del cursor); ver PokedexInventory. */
    private final PokedexInventory inv;
    private final ItemStack swordIcon = new ItemStack(Items.IRON_SWORD);
    /** Se vuelve a pedir a MobCatalog en onDataUpdated(): al cambiar EntityConfig cambian las categorías de fortaleza. */
    private List<MobEntry> catalog;
    private final List<Tab> tabs = new ArrayList<>();
 
    private final Dropdown<MobKind> kindFilter;
    /** Filtro por categoría de fortaleza (Muy Débil ... Muy Fuerte); sirve en Supervivencia y en Creativo. */
    private final Dropdown<MobStrength> strengthFilter;
    private final Dropdown<String> modFilter;
    private final Dropdown<LockState> stateFilter;
    private final Dropdown<Boolean> enabledFilter;
    private final Dropdown<SortKey> sortDropdown;
    private boolean ascending = true;
 
    private int activeTab = 0;
    private int tabScroll = 0;
 
    private EditBox searchBox;
    private Button directionButton;
    private Button saveButton;
    /** Hay cambios hechos en esta sesión que aún no se han escrito al archivo. */
    private boolean unsaved = false;
 
    /** Lista filtrada y ordenada de la pestaña actual (caché). */
    private List<MobEntry> filtered = List.of();
    private int tabTotal = 0;
    private int tabUnlocked = 0;
    private int scrollRow = 0;
    private boolean draggingScrollbar = false;
 
    // Geometría calculada en init()
    private int panelX, panelY, panelW, panelH;
    private int gridX, gridY, gridW, gridH;
    private int cols = 1, cellW = MIN_CELL_W, visibleRows = 1;
 
    public PokedexScreen(Screen parent) {
        this(parent, false);
    }
 
    public PokedexScreen(Screen parent, boolean creative) {
        super(Component.translatable("gui.pokecraft.pokedex"));
        this.parent = parent;
        this.creative = creative;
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
        List<Dropdown.Option<MobKind>> kinds = new ArrayList<>();
        for (MobKind kind : MobKind.values()) kinds.add(new Dropdown.Option<>(kind, kind.plainLabel()));
        kindFilter = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.kind"), kinds, true, () -> refresh(true));
 
        // Categorías de fortaleza, con su color en la lista (de la más débil a la más fuerte).
        List<Dropdown.Option<MobStrength>> strengths = new ArrayList<>();
        for (MobStrength strength : MobStrength.values()) strengths.add(new Dropdown.Option<>(strength, strength.label()));
        strengthFilter = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.category"), strengths, true, () -> refresh(true));
 
        List<Dropdown.Option<String>> mods = new ArrayList<>();
        for (String ns : ordered) mods.add(new Dropdown.Option<>(ns, Component.literal(MobCatalog.modName(ns))));
        modFilter = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.mod"), mods, true, () -> refresh(true));
 
        List<Dropdown.Option<LockState>> states = new ArrayList<>();
        for (LockState state : LockState.values()) states.add(new Dropdown.Option<>(state, state.label()));
        stateFilter = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.state"), states, true, () -> refresh(true));
 
        List<Dropdown.Option<Boolean>> flags = new ArrayList<>();
        flags.add(new Dropdown.Option<>(Boolean.TRUE, Component.translatable("pokecraft.pokedex.enabled.true")));
        flags.add(new Dropdown.Option<>(Boolean.FALSE, Component.translatable("pokecraft.pokedex.enabled.false")));
        enabledFilter = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.enabled"), flags, true, () -> refresh(true));
 
        List<Dropdown.Option<SortKey>> sorts = new ArrayList<>();
        for (SortKey key : SortKey.values()) {
            // Sin progreso que consultar: "Estado de bloqueo" y "Fecha de descubierto" no tienen sentido en creativo.
            if (creative && (key == SortKey.STATE || key == SortKey.DISCOVERED)) continue;
            sorts.add(new Dropdown.Option<>(key, key.label()));
        }
        sortDropdown = new Dropdown<>(Component.translatable("pokecraft.pokedex.sort"), sorts, false, () -> refresh(true));
        sortDropdown.select(SortKey.NAME);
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
        String previous = tabs.isEmpty() || activeTab >= tabs.size() ? null : tabs.get(activeTab).key();
        tabs.clear();
        tabs.add(new Tab(null, new ItemStack(Items.COMPASS),
                List.of(Component.translatable("pokecraft.pokedex.tab.search"))));
 
        Set<String> usedKeys = new HashSet<>();
        boolean anyOthers = false;
        for (MobEntry entry : catalog) {
            if (!isVisible(entry)) continue;
            if (creative && !entry.hasEgg()) anyOthers = true;
            else usedKeys.add(entry.tabKey());
        }
 
        List<MobCatalog.TabInfo> infos = new ArrayList<>();
        for (MobCatalog.TabInfo info : MobCatalog.tabs()) {
            if (usedKeys.contains(info.key())) infos.add(info);
        }
        java.util.Map<String, Integer> perMod = new java.util.HashMap<>();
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
        if (creative && (anyOthers || canEdit())) {
            tabs.add(new Tab(OTHERS_KEY, new ItemStack(Items.BARRIER), List.of(
                    Component.translatable("pokecraft.pokedex.tab.others"),
                    Component.translatable("pokecraft.pokedex.tab.others_hint").withStyle(ChatFormatting.GRAY))));
        }
 
        activeTab = 0;
        if (previous != null) {
            for (int i = 0; i < tabs.size(); i++) {
                if (previous.equals(tabs.get(i).key())) {
                    activeTab = i;
                    break;
                }
            }
        }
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
            panelH = Mth.clamp(height - TAB_H - PokedexInventory.INV_GAP - PokedexInventory.INV_H - 12, 120, 260);
            int total = TAB_H + panelH + PokedexInventory.INV_GAP + PokedexInventory.INV_H;
            panelY = Math.max(4, (height - total) / 2) + TAB_H;
            inv.setOrigin((width - PokedexInventory.INV_W) / 2, panelY + panelH + PokedexInventory.INV_GAP);
        } else {
            panelH = Mth.clamp(height - 56, 190, 260);
            panelY = Mth.clamp((height - panelH) / 2 + 10, TAB_H + 4, Math.max(TAB_H + 4, height - panelH - 4));
        }
 
        int rowA = panelY + 18;
        int rowB = rowA + 22;
        int directionW = 44;
        int sortW = 96;
        int searchW = panelW - 2 * PAD - directionW - sortW - 8;
 
        String previous = searchBox == null ? "" : searchBox.getValue();
        searchBox = new EditBox(font, panelX + PAD, rowA, searchW, 16, Component.translatable("pokecraft.pokedex.search"));
        searchBox.setHint(Component.translatable("pokecraft.pokedex.search_hint").withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setMaxLength(48);
        searchBox.setValue(previous);
        searchBox.setResponder(text -> refresh(true));
        addRenderableWidget(searchBox);
        setInitialFocus(searchBox);
 
        sortDropdown.setBounds(panelX + PAD + searchW + 4, rowA, sortW, 16);
        directionButton = addRenderableWidget(Button.builder(directionLabel(), button -> {
            ascending = !ascending;
            button.setMessage(directionLabel());
            refresh(true);
        }).bounds(panelX + panelW - PAD - directionW, rowA, directionW, 16).build());
 
        layoutFilters(rowB);
 
        saveButton = null;
        if (canEdit()) {
            int saveW = 56;
            saveButton = addRenderableWidget(Button.builder(saveLabel(), button -> {
                PacketDistributor.sendToServer(EntityConfigSavePayload.INSTANCE);
                unsaved = false;
                button.setMessage(saveLabel());
            }).bounds(panelX + PAD + font.width(title) + 10, panelY + 3, saveW, 14).build());
        }
 
        gridX = panelX + PAD;
        gridY = rowB + 22;
        gridW = panelW - 2 * PAD - SCROLLBAR_W - 2;
        gridH = panelY + panelH - PAD - gridY;
        cols = Math.max(1, gridW / MIN_CELL_W);
        cellW = gridW / cols;
        visibleRows = Math.max(1, gridH / CELL_H);
 
        refresh(false);
    }
 
    /**
     * Coloca los filtros de la segunda fila. Con hasta 4 filtros a la vez (Tipo, Categoría, Mod en Búsqueda y
     * Estado/Activo) el ancho de cada uno se reparte para que quepan en el panel más estrecho.
     */
    private void layoutFilters(int rowB) {
        List<Dropdown<?>> filters = visibleFilters();
        int available = panelW - 2 * PAD;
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
        list.add(kindFilter);
        list.add(strengthFilter);
        if (tabs.get(activeTab).isSearch()) list.add(modFilter);
        if (!creative) list.add(stateFilter);
        else if (canEdit()) list.add(enabledFilter);
        return list;
    }
 
    private List<Dropdown<?>> visibleDropdowns() {
        List<Dropdown<?>> list = visibleFilters();
        list.add(sortDropdown);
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
        return Component.translatable(ascending ? "pokecraft.pokedex.asc" : "pokecraft.pokedex.desc");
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
 
    @Override
    public boolean isPauseScreen() {
        return false;
    }
 
    // ---------------------------------------------------------------------------------------------
    // Filtrado y ordenamiento (en memoria)
    // ---------------------------------------------------------------------------------------------
 
    private void refresh(boolean resetScroll) {
        Tab tab = tabs.get(activeTab);
 
        // Totales de la pestaña (sin filtros) para el contador "Registrados".
        tabTotal = 0;
        tabUnlocked = 0;
        List<MobEntry> source = new ArrayList<>();
        for (MobEntry entry : catalog) {
            if (!isVisible(entry) || !inTab(tab, entry)) continue;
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
            if (!kindFilter.selected().isEmpty() && !kindFilter.selected().contains(entry.kind())) continue;
            // La categoría ya es visible en el color del nombre aunque el mob esté bloqueado, así que filtrar por ella
            // no revela nada nuevo (los bloqueados siguen mostrándose censurados).
            if (!strengthFilter.selected().isEmpty() && !strengthFilter.selected().contains(entry.strength())) continue;
            if (tab.isSearch() && !modFilter.selected().isEmpty() && !modFilter.selected().contains(entry.namespace())) continue;
            if (canEdit() && !enabledFilter.selected().isEmpty()
                    && !enabledFilter.selected().contains(EntityConfig.isEnabled(entry.id()))) continue;
            if (!stateFilter.selected().isEmpty()
                    && !stateFilter.selected().contains(unlocked ? LockState.UNLOCKED : LockState.LOCKED)) continue;
 
            result.add(entry);
        }
 
        result.sort(buildComparator());
        filtered = result;
 
        if (resetScroll) scrollRow = 0;
        scrollRow = Mth.clamp(scrollRow, 0, maxScrollRow());
    }
 
    private boolean inTab(Tab tab, MobEntry entry) {
        if (tab.isSearch()) return true;
        if (tab.isOthers()) return !entry.hasEgg();
        // En creativo las pestañas normales solo tienen entidades con huevo; las demás van a "Otros".
        return entry.tabKey().equals(tab.key()) && (!creative || entry.hasEgg());
    }
 
    private Comparator<MobEntry> buildComparator() {
        SortKey key = sortDropdown.single() == null ? SortKey.NAME : sortDropdown.single();
 
        Comparator<MobEntry> byName = Comparator.comparing(MobEntry::sortName, String.CASE_INSENSITIVE_ORDER);
 
        // Para los criterios con datos del mob, los bloqueados valen 0: así no se puede deducir nada de ellos.
        Comparator<MobEntry> inner = switch (key) {
            case NAME -> byName;
            case KIND -> Comparator.comparingInt(e -> e.kind().ordinal());
            case MOD -> Comparator.comparing((MobEntry e) -> MobCatalog.modName(e.namespace()), String.CASE_INSENSITIVE_ORDER);
            case STATE -> Comparator.comparingInt(e -> isUnlocked(e) ? 0 : 1);
            case HEALTH -> Comparator.comparingDouble(e -> isUnlocked(e) ? e.health() : 0);
            case ARMOR -> Comparator.comparingDouble(e -> isUnlocked(e) ? e.armor() : 0);
            case DAMAGE -> Comparator.comparingDouble(e -> isUnlocked(e) ? e.damage() : 0);
            case DISCOVERED -> Comparator.comparingLong(e -> {
                ClientPokedexData.Discovery d = ClientPokedexData.get(e.id());
                return d == null ? 0L : d.tick();
            });
        };
        if (!ascending) inner = inner.reversed();
 
        if (key.lockedLast()) {
            Comparator<MobEntry> unlockedFirst = Comparator.comparingInt(e -> isUnlocked(e) ? 0 : 1);
            return unlockedFirst.thenComparing(inner).thenComparing(byName);
        }
        return inner.thenComparing(byName);
    }
 
    private int totalRows() {
        return (filtered.size() + cols - 1) / cols;
    }
 
    private int maxScrollRow() {
        return Math.max(0, totalRows() - visibleRows);
    }
 
    private void selectTab(int index) {
        if (index == activeTab) return;
        activeTab = index;
        scrollRow = 0;
        for (Dropdown<?> dropdown : visibleDropdowns()) dropdown.close();
        layoutFilters(panelY + 18 + 22);
        refresh(true);
    }
 
    // ---------------------------------------------------------------------------------------------
    // Dibujo
    // ---------------------------------------------------------------------------------------------
 
    private int tabAreaX() {
        return panelX + 16;
    }
 
    private int visibleTabCount() {
        return Math.max(1, (panelW - 32) / TAB_W);
    }
 
    private int tabY() {
        return panelY - TAB_H;
    }
 
    /** Fondo + panel + pestañas. Se pinta aquí para quedar DEBAJO de los widgets (Screen.render llama a esto primero). */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        PokedexUi.raised(g, panelX, panelY, panelW, panelH, PokedexUi.PANEL_FILL);
        renderTabs(g, mouseX, mouseY);
 
        g.drawString(font, title, panelX + PAD, panelY + 6, PokedexUi.TEXT_DARK, false);
        Component counter = creative
                ? Component.translatable("pokecraft.pokedex.creative_count", tabTotal)
                : Component.translatable("pokecraft.pokedex.registered_count", tabUnlocked, tabTotal);
        g.drawString(font, counter, panelX + panelW - PAD - font.width(counter), panelY + 6, PokedexUi.TEXT_DARK, false);
    }
 
    private void renderTabs(GuiGraphics g, int mouseX, int mouseY) {
        int visible = visibleTabCount();
        tabScroll = Mth.clamp(tabScroll, 0, Math.max(0, tabs.size() - visible));
 
        for (int i = 0; i < visible; i++) {
            int index = i + tabScroll;
            if (index >= tabs.size()) break;
            int x = tabAreaX() + i * TAB_W;
            boolean active = index == activeTab;
            boolean hover = mouseX >= x && mouseX < x + TAB_W && mouseY >= tabY() && mouseY < tabY() + TAB_H;
 
            // La pestaña activa baja 2 px para tapar el borde superior del panel y fundirse con él.
            int top = active ? tabY() : tabY() + 3;
            int bottom = active ? panelY + 2 : panelY;
            g.fill(x, top, x + TAB_W, bottom, 0xFF000000);
            g.fill(x + 1, top + 1, x + TAB_W - 1, bottom, 0xFFFFFFFF);
            g.fill(x + 2, top + 2, x + TAB_W - 2, bottom, active ? PokedexUi.PANEL_FILL : (hover ? 0xFFA6A6A6 : 0xFF8B8B8B));
 
            g.renderItem(tabs.get(index).icon(), x + (TAB_W - 16) / 2, top + (active ? 4 : 2));
        }
 
        // Flechas de desplazamiento de pestañas
        boolean canLeft = tabScroll > 0;
        boolean canRight = tabScroll + visible < tabs.size();
        g.drawString(font, "<", panelX + 5, tabY() + 10, canLeft ? 0xFFFFFFFF : 0xFF606060, true);
        g.drawString(font, ">", panelX + panelW - 11, tabY() + 10, canRight ? 0xFFFFFFFF : 0xFF606060, true);
    }
 
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick); // fondo + panel + buscador + botón de dirección
 
        for (Dropdown<?> dropdown : visibleDropdowns()) {
            dropdown.renderButton(g, font, mouseX, mouseY);
        }
 
        renderGrid(g, mouseX, mouseY);
        if (creative) inv.render(g, mouseX, mouseY, openDropdown() == null);
 
        Dropdown<?> open = openDropdown();
        if (open != null) {
            open.renderPopup(g, font, mouseX, mouseY); // con un menú abierto no se muestran tooltips por debajo
        } else {
            MobEntry hovered = entryAt(mouseX, mouseY);
            if (hovered != null && toggleAt(mouseX, mouseY) != null) {
                g.renderComponentTooltip(font, List.of(
                        Component.translatable("pokecraft.pokedex.toggle.title"),
                        Component.translatable("pokecraft.pokedex.toggle.hint").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
            } else if (hovered != null) {
                g.renderComponentTooltip(font, PokedexTooltips.build(hovered, creative), mouseX, mouseY);
            } else {
                ItemStack hoveredItem = creative ? inv.stackAt(mouseX, mouseY) : ItemStack.EMPTY;
                Tab tab = tabAtMouse(mouseX, mouseY);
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
 
    private void renderGrid(GuiGraphics g, int mouseX, int mouseY) {
        PokedexUi.inset(g, gridX - 1, gridY - 1, gridW + 2, gridH + 2, 0xFF2B2B2B);
 
        if (filtered.isEmpty()) {
            Component message = Component.translatable("pokecraft.pokedex.empty");
            g.drawCenteredString(font, message, gridX + gridW / 2, gridY + gridH / 2 - 8, 0xFFAAAAAA);
            if (!creative && !searchBox.getValue().isBlank()) {
                g.drawCenteredString(font, Component.translatable("pokecraft.pokedex.empty_search_hint"),
                        gridX + gridW / 2, gridY + gridH / 2 + 4, 0xFF777777);
            }
            return;
        }
 
        g.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        int first = scrollRow * cols;
        int last = Math.min(filtered.size(), first + visibleRows * cols);
        for (int i = first; i < last; i++) {
            int slot = i - first;
            int cx = gridX + (slot % cols) * cellW;
            int cy = gridY + (slot / cols) * CELL_H;
            boolean hover = mouseX >= cx && mouseX < cx + cellW && mouseY >= cy && mouseY < cy + CELL_H
                    && mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH;
            renderCell(g, filtered.get(i), cx, cy, hover);
        }
        g.disableScissor();
 
        renderScrollbar(g);
    }
 
    private void renderCell(GuiGraphics g, MobEntry entry, int x, int y, boolean hover) {
        boolean unlocked = isUnlocked(entry);
        g.fill(x + 1, y + 1, x + cellW - 1, y + CELL_H - 1, hover ? 0xFF5C5C6E : 0xFF444444);
 
        // Icono: huevo del mob si está desbloqueado (en creativo, el de depuración si no tiene); interrogación si no.
        ItemStack shownIcon = creative ? entry.giveStack() : entry.icon();
        if (unlocked && !shownIcon.isEmpty()) {
            g.renderItem(shownIcon, x + 4, y + 6);
        } else {
            g.drawString(font, unlocked ? "·" : "?", x + 10, y + 10, 0xFF777777, false);
        }
 
        int textX = x + 24;
        int maxWidth = cellW - 28 - (canEdit() ? TOGGLE_SIZE + 4 : 0);
 
        if (canEdit()) renderToggle(g, entry, x + cellW - TOGGLE_SIZE - 4, y + 4);
 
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
    private MobEntry toggleAt(double mouseX, double mouseY) {
        if (!canEdit()) return null;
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
 
    /** Cambia el valor en vivo (el servidor valida el permiso y lo reenvía a todos); "Guardar" lo escribe al archivo. */
    private void toggle(MobEntry entry) {
        boolean value = !EntityConfig.isEnabled(entry.id());
        EntityConfig.set(entry.id(), value); // reflejo inmediato en esta pantalla
        PacketDistributor.sendToServer(new EntityConfigEditPayload(entry.id(), value));
        unsaved = true;
        if (saveButton != null) saveButton.setMessage(saveLabel());
        onDataUpdated();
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
 
    // ---------------------------------------------------------------------------------------------
    // Entrada
    // ---------------------------------------------------------------------------------------------
 
    @Nullable
    private MobEntry entryAt(double mouseX, double mouseY) {
        if (mouseX < gridX || mouseX >= gridX + gridW || mouseY < gridY || mouseY >= gridY + gridH) return null;
        int col = (int) ((mouseX - gridX) / cellW);
        int row = (int) ((mouseY - gridY) / CELL_H);
        if (col >= cols || row >= visibleRows) return null;
        int index = (row + scrollRow) * cols + col;
        return index >= 0 && index < filtered.size() ? filtered.get(index) : null;
    }
 
    @Nullable
    private Tab tabAtMouse(double mouseX, double mouseY) {
        if (mouseY < tabY() || mouseY >= panelY) return null;
        int slot = (int) ((mouseX - tabAreaX()) / TAB_W);
        if (mouseX < tabAreaX() || slot < 0 || slot >= visibleTabCount()) return null;
        int index = slot + tabScroll;
        return index < tabs.size() ? tabs.get(index) : null;
    }
 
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
            MobEntry toggled = toggleAt(mouseX, mouseY);
            if (toggled != null) {
                toggle(toggled);
                return true;
            }
        }
 
        // 2c. Creativo: clic sobre una casilla de mob (huevo al cursor, descartar, acumular) o del inventario.
        if (creative) {
            MobEntry cell = entryAt(mouseX, mouseY);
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
            if (mouseY >= tabY() && mouseY < panelY) {
                if (mouseX >= panelX && mouseX < panelX + 16) {
                    tabScroll = Math.max(0, tabScroll - 1);
                    return true;
                }
                if (mouseX >= panelX + panelW - 16 && mouseX < panelX + panelW) {
                    tabScroll = Math.min(Math.max(0, tabs.size() - visibleTabCount()), tabScroll + 1);
                    return true;
                }
                int slot = (int) ((mouseX - tabAreaX()) / TAB_W);
                if (mouseX >= tabAreaX() && slot >= 0 && slot < visibleTabCount() && slot + tabScroll < tabs.size()) {
                    selectTab(slot + tabScroll);
                    return true;
                }
            }
 
            // 4. Barra de desplazamiento.
            int trackX = gridX + gridW + 2;
            if (maxScrollRow() > 0 && mouseX >= trackX && mouseX < trackX + SCROLLBAR_W
                    && mouseY >= gridY && mouseY < gridY + gridH) {
                draggingScrollbar = true;
                scrollToMouse(mouseY);
                return true;
            }
        }
 
        // Fuera de toda la interfaz: se suelta el ítem del cursor al mundo.
        if (!isInsideInterface(mouseX, mouseY)) {
            inv.dropCursorItem(button);
            return true;
        }
 
        return super.mouseClicked(mouseX, mouseY, button);
    }
 
    private void scrollToMouse(double mouseY) {
        int max = maxScrollRow();
        int thumbH = scrollbarThumbHeight();
        double fraction = (mouseY - gridY - thumbH / 2.0) / Math.max(1, gridH - thumbH);
        scrollRow = Mth.clamp((int) Math.round(fraction * max), 0, max);
    }
 
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (inv.onDrag(mouseX, mouseY)) return true;
        if (draggingScrollbar) {
            scrollToMouse(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }
 
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (inv.onRelease(button)) return true;
        draggingScrollbar = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }
 
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Dropdown<?> open = openDropdown();
        if (open != null) {
            open.mouseScrolled(mouseX, mouseY, scrollY);
            return true;
        }
        if (mouseY >= tabY() && mouseY < panelY) {
            tabScroll = Mth.clamp(tabScroll - (int) Math.signum(scrollY), 0, Math.max(0, tabs.size() - visibleTabCount()));
            return true;
        }
        scrollRow = Mth.clamp(scrollRow - (int) Math.signum(scrollY), 0, maxScrollRow());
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