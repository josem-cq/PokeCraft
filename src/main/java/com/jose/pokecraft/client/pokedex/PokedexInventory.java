package com.jose.pokecraft.client.pokedex;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inventario del jugador que la PokeDex dibuja bajo el panel en creativo, y el ítem "en el cursor".
 * Reúne el estado del cursor, el arrastre (repartir, uno a uno, rellenar, borrar) y los clics sobre el catálogo.
 * La pantalla solo le pasa la geometría y los eventos de ratón.
 */
final class PokedexInventory {

    // 3 filas + hotbar, como en el inventario vanilla.
    static final int INV_W = 9 * 18 + 14;
    static final int INV_H = 7 + 3 * 18 + 4 + 18 + 7;
    static final int INV_GAP = 6;

    private enum DragMode { NONE, SPLIT, ONE, FILL, DELETE }

    private final Minecraft minecraft = Minecraft.getInstance();
    private final boolean creative;

    /** Ítem que "sostiene" el cursor en la variante de creativo (se devuelve al inventario creativo al cerrar). */
    private ItemStack carried = ItemStack.EMPTY;

    private int invX, invY;

    private static final long DOUBLE_CLICK_MS = 250L;
    private long lastClickTime;
    private int lastClickSlot = -1;

    private DragMode dragMode = DragMode.NONE;
    private int dragButton = -1;
    private int dragStartSlot = -1;
    /** Casillas recorridas durante el arrastre (sin repetir, en orden de paso). */
    private final Set<Integer> dragSlots = new LinkedHashSet<>();

    PokedexInventory(boolean creative, @Nullable Screen parent) {
        this.creative = creative;
        // Creativo: se recoge el ítem que ya tuviera el cursor en el inventario creativo (solo en su pantalla propia,
        // porque ahí el cursor es 100% cliente; en un menú normal desincronizaría con el servidor).
        if (creative && parent instanceof CreativeModeInventoryScreen creativeScreen) {
            carried = creativeScreen.getMenu().getCarried().copy();
            creativeScreen.getMenu().setCarried(ItemStack.EMPTY);
        }
    }

    void setOrigin(int x, int y) {
        invX = x;
        invY = y;
    }

    boolean contains(double mouseX, double mouseY) {
        return mouseX >= invX && mouseX < invX + INV_W && mouseY >= invY && mouseY < invY + INV_H;
    }

    /** Al volver al inventario creativo, el ítem del cursor vuelve con el jugador. */
    void giveCursorBack(@Nullable Screen parent) {
        if (creative && parent instanceof CreativeModeInventoryScreen creativeScreen) {
            creativeScreen.getMenu().setCarried(carried);
            carried = ItemStack.EMPTY;
        }
    }

    /** Arrastre en curso: aplica borrar/rellenar a las casillas que atraviesa. Devuelve true si lo consumió. */
    boolean onDrag(double mouseX, double mouseY) {
        if (dragMode == DragMode.NONE || minecraft.player == null) return false;
        int index = slotAt(mouseX, mouseY);
        if (index >= 0 && dragSlots.add(index)) {
            Inventory inventory = minecraft.player.getInventory();
            if (dragMode == DragMode.DELETE) deleteSlot(inventory, index);
            else if (dragMode == DragMode.FILL) fillSlot(inventory, index);
        }
        return true;
    }

    /** Fin del arrastre al soltar el botón que lo inició. Devuelve true si lo consumió. */
    boolean onRelease(int button) {
        if (dragMode != DragMode.NONE && button == dragButton) {
            finishDrag();
            return true;
        }
        return false;
    }

    /** Posición (esquina superior izquierda) de la casilla del inventario del jugador con ese índice (0-8 hotbar, 9-35). */
    private int invSlotX(int index) {
        return invX + 7 + (index % 9) * 18;
    }
 
    private int invSlotY(int index) {
        if (index < 9) return invY + 7 + 3 * 18 + 4;          // hotbar, separada 4 px
        return invY + 7 + ((index - 9) / 9) * 18;             // 3 filas principales
    }
 
    void render(GuiGraphics g, int mouseX, int mouseY, boolean hoverEnabled) {
        if (minecraft == null || minecraft.player == null) return;
        Inventory inventory = minecraft.player.getInventory();
        PokedexUi.raised(g, invX, invY, INV_W, INV_H, PokedexUi.PANEL_FILL);
        // Reparto en curso: se previsualiza cuánto recibirá cada casilla antes de soltar.
        DragResult preview = (dragMode == DragMode.SPLIT || dragMode == DragMode.ONE) && dragSlots.size() > 1
                ? computeDrag(dragMode) : null;
        for (int index = 0; index < 36; index++) {
            int x = invSlotX(index);
            int y = invSlotY(index);
            PokedexUi.inset(g, x, y, 18, 18, PokedexUi.BUTTON_FILL);
            ItemStack stack = inventory.getItem(index);
            Integer previewAdd = preview != null ? preview.adds().get(index) : null;
            if (previewAdd != null) {
                stack = stack.isEmpty() ? carried.copyWithCount(previewAdd) : stack.copyWithCount(stack.getCount() + previewAdd);
                g.fill(x + 1, y + 1, x + 17, y + 17, 0x6080FF80);
            }
            if (!stack.isEmpty()) {
                g.renderItem(stack, x + 1, y + 1);
                g.renderItemDecorations(minecraft.font, stack, x + 1, y + 1);
            }
            if (mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18 && hoverEnabled) {
                g.fill(x + 1, y + 1, x + 17, y + 17, 0x80FFFFFF);
            }
        }
    }
 
    /** Índice de Inventory (0-8 hotbar, 9-35 principal) bajo el ratón, o -1. */
    int slotAt(double mouseX, double mouseY) {
        for (int index = 0; index < 36; index++) {
            int x = invSlotX(index);
            int y = invSlotY(index);
            if (mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) return index;
        }
        return -1;
    }
 
    ItemStack stackAt(int mouseX, int mouseY) {
        if (minecraft == null || minecraft.player == null) return ItemStack.EMPTY;
        int index = slotAt(mouseX, mouseY);
        return index < 0 ? ItemStack.EMPTY : minecraft.player.getInventory().getItem(index);
    }
 
    /**
     * Clic en una casilla del inventario con las reglas del inventario creativo (cursor local, cada cambio se
     * envía al servidor): izq. = recoger/colocar/apilar/intercambiar todo; der. = recoger la mitad / colocar 1.
     */
    private void clickInventorySlot(int index, int button, boolean allowDelete) {
        if (minecraft == null || minecraft.player == null || minecraft.gameMode == null) return;
        if (!minecraft.gameMode.hasInfiniteItems() || (button != 0 && button != 1)) return;
        Inventory inventory = minecraft.player.getInventory();
        ItemStack slot = inventory.getItem(index);
 
        // Shift+clic: descarta (elimina) el contenido de la casilla, sin tocar el cursor.
        if (allowDelete && Screen.hasShiftDown()) {
            if (slot.isEmpty()) return;
            inventory.setItem(index, ItemStack.EMPTY);
            syncInventorySlot(inventory, index);
            return;
        }
 
        boolean same = !slot.isEmpty() && !carried.isEmpty() && ItemStack.isSameItemSameComponents(slot, carried);
 
        if (button == 0) {
            if (carried.isEmpty()) {
                if (slot.isEmpty()) return;
                carried = slot.copy();
                inventory.setItem(index, ItemStack.EMPTY);
            } else if (slot.isEmpty()) {
                inventory.setItem(index, carried);
                carried = ItemStack.EMPTY;
            } else if (same) {
                int moved = Math.min(slot.getMaxStackSize() - slot.getCount(), carried.getCount());
                if (moved <= 0) return;
                slot.grow(moved);
                carried.shrink(moved);
                if (carried.isEmpty()) carried = ItemStack.EMPTY;
            } else {
                ItemStack previous = slot.copy();
                inventory.setItem(index, carried);
                carried = previous;
            }
        } else {
            if (carried.isEmpty()) {
                if (slot.isEmpty()) return;
                carried = slot.split((slot.getCount() + 1) / 2);
                if (slot.isEmpty()) inventory.setItem(index, ItemStack.EMPTY);
            } else if (slot.isEmpty()) {
                inventory.setItem(index, carried.split(1));
                if (carried.isEmpty()) carried = ItemStack.EMPTY;
            } else if (same) {
                if (slot.getCount() >= slot.getMaxStackSize()) return;
                slot.grow(1);
                carried.shrink(1);
                if (carried.isEmpty()) carried = ItemStack.EMPTY;
            } else {
                ItemStack previous = slot.copy();
                inventory.setItem(index, carried);
                carried = previous;
            }
        }
        syncInventorySlot(inventory, index);
    }
 
    // ---------------------------------------------------------------------------------------------
    // Arrastre sobre el inventario (reglas del inventario creativo vanilla)
    // ---------------------------------------------------------------------------------------------
 
    private record DragResult(Map<Integer, Integer> adds, int remainder) {}
 
    /**
     * Pulsación sobre una casilla del inventario:
     *  - Shift + clic izq./der.: elimina la casilla y sigue eliminando las que atraviese el arrastre.
     *  - Rueda con el cursor vacío: coge un stack completo de lo que hay en la casilla (sin quitarlo).
     *  - Rueda con ítems en el cursor: pone un stack completo en la casilla y en cada una que atraviese el arrastre.
     *  - Clic izq. con ítems en el cursor: empieza un reparto en partes iguales (se aplica al soltar).
     *  - Clic der. con ítems en el cursor: empieza un reparto de uno en uno (se aplica al soltar).
     *  - Si no, un clic normal (recoger, colocar, intercambiar...).
     */
    void startInteraction(int index, int button) {
        if (minecraft == null || minecraft.player == null || minecraft.gameMode == null) return;
        if (!minecraft.gameMode.hasInfiniteItems()) return;
        Inventory inventory = minecraft.player.getInventory();
        ItemStack slot = inventory.getItem(index);

        // Doble clic (izq., misma casilla, < 250 ms): junta en el cursor los stacks sueltos del mismo ítem.
        long now = Util.getMillis();
        boolean doubleClick = button == 0 && !Screen.hasShiftDown() && index == lastClickSlot
                && now - lastClickTime < DOUBLE_CLICK_MS;
        lastClickSlot = index;
        lastClickTime = now;
        if (doubleClick) {
            lastClickSlot = -1; // un tercer clic rápido no cuenta como otro doble clic
            dragMode = DragMode.NONE;
            dragSlots.clear();
            dragStartSlot = -1;
            dragButton = -1;
            if (carried.isEmpty() && !slot.isEmpty()) clickInventorySlot(index, 0, false); // coge el stack de la casilla
            collectSimilar(inventory);
            return;
        }

        dragSlots.clear();
        dragStartSlot = index;
        dragButton = button;
        dragMode = DragMode.NONE;
 
        if (Screen.hasShiftDown() && (button == 0 || button == 1)) {
            dragMode = DragMode.DELETE;
            dragSlots.add(index);
            deleteSlot(inventory, index);
            return;
        }
        if (button == 2) {
            if (carried.isEmpty()) {
                if (!slot.isEmpty()) carried = slot.copyWithCount(slot.getMaxStackSize());
                return;
            }
            dragMode = DragMode.FILL;
            dragSlots.add(index);
            fillSlot(inventory, index);
            return;
        }
        if ((button == 0 || button == 1) && !carried.isEmpty()) {
            dragMode = button == 0 ? DragMode.SPLIT : DragMode.ONE;
            dragSlots.add(index);
            return;
        }
        clickInventorySlot(index, button, false);
    }
 
    /**
     * Como el doble clic vanilla (PICKUP_ALL): completa el stack del cursor con los demás del mismo ítem, en orden de
     * casillas (hotbar y luego filas). Primero toma de los stacks incompletos y después de los completos.
     */
    private void collectSimilar(Inventory inventory) {
        if (carried.isEmpty()) return;
        for (int pass = 0; pass < 2 && carried.getCount() < carried.getMaxStackSize(); pass++) {
            for (int index = 0; index < 36 && carried.getCount() < carried.getMaxStackSize(); index++) {
                ItemStack other = inventory.getItem(index);
                if (other.isEmpty() || !ItemStack.isSameItemSameComponents(carried, other)) continue;
                if (pass == 0 && other.getCount() == other.getMaxStackSize()) continue;
                int moved = Math.min(other.getCount(), carried.getMaxStackSize() - carried.getCount());
                carried.grow(moved);
                other.shrink(moved);
                if (other.isEmpty()) inventory.setItem(index, ItemStack.EMPTY);
                syncInventorySlot(inventory, index);
            }
        }
    }

    private void deleteSlot(Inventory inventory, int index) {
        if (inventory.getItem(index).isEmpty()) return;
        inventory.setItem(index, ItemStack.EMPTY);
        syncInventorySlot(inventory, index);
    }
 
    /** Rueda: deja la casilla con un stack completo del ítem del cursor (si estaba vacía o ya tenía ese ítem). */
    private void fillSlot(Inventory inventory, int index) {
        ItemStack slot = inventory.getItem(index);
        if (!slot.isEmpty() && !ItemStack.isSameItemSameComponents(slot, carried)) return;
        if (!slot.isEmpty() && slot.getCount() >= slot.getMaxStackSize()) return;
        inventory.setItem(index, carried.copyWithCount(carried.getMaxStackSize()));
        syncInventorySlot(inventory, index);
    }
 
    /**
     * Reparte el cursor entre las casillas recorridas (solo las vacías o con el mismo ítem):
     * SPLIT = partes iguales (lo que sobra se queda en el cursor); ONE = una unidad por casilla.
     */
    private DragResult computeDrag(DragMode mode) {
        Map<Integer, Integer> adds = new LinkedHashMap<>();
        if (minecraft == null || minecraft.player == null || carried.isEmpty()) return new DragResult(adds, carried.getCount());
        Inventory inventory = minecraft.player.getInventory();
 
        List<Integer> eligible = new ArrayList<>();
        for (int index : dragSlots) {
            ItemStack slot = inventory.getItem(index);
            if (slot.isEmpty() || ItemStack.isSameItemSameComponents(slot, carried)) eligible.add(index);
        }
 
        int total = carried.getCount();
        int max = carried.getMaxStackSize();
        int remaining = total;
        int share = eligible.isEmpty() ? 0 : total / eligible.size();
        for (int index : eligible) {
            int room = max - inventory.getItem(index).getCount();
            int add = mode == DragMode.SPLIT ? Math.min(share, room) : Math.min(1, room);
            if (add <= 0 || add > remaining) continue;
            adds.put(index, add);
            remaining -= add;
        }
        return new DragResult(adds, remaining);
    }
 
    private void finishDrag() {
        DragMode mode = dragMode;
        dragMode = DragMode.NONE;
        if (mode == DragMode.SPLIT || mode == DragMode.ONE) {
            if (dragSlots.size() <= 1) {
                // Sin arrastre real: es un clic normal sobre la casilla.
                clickInventorySlot(dragStartSlot, dragButton, false);
            } else if (minecraft != null && minecraft.player != null) {
                DragResult result = computeDrag(mode);
                Inventory inventory = minecraft.player.getInventory();
                result.adds().forEach((index, add) -> {
                    ItemStack slot = inventory.getItem(index);
                    if (slot.isEmpty()) inventory.setItem(index, carried.copyWithCount(add));
                    else slot.grow(add);
                    syncInventorySlot(inventory, index);
                });
                carried = result.remainder() > 0 ? carried.copyWithCount(result.remainder()) : ItemStack.EMPTY;
            }
        }
        dragSlots.clear();
        dragStartSlot = -1;
        dragButton = -1;
    }
 

    /** Clic fuera de la interfaz con un ítem en el cursor: lo suelta (izq. todo, der. una unidad), como el vanilla. */
    void dropCursorItem(int button) {
        if (minecraft == null || minecraft.player == null || minecraft.gameMode == null) return;
        if (button != 0 && button != 1) return;
        if (creative) {
            if (carried.isEmpty() || !minecraft.gameMode.hasInfiniteItems()) return;
            ItemStack dropped = button == 0 ? carried : carried.split(1);
            minecraft.gameMode.handleCreativeModeItemDrop(dropped.copy());
            if (button == 0 || carried.isEmpty()) carried = ItemStack.EMPTY;
        } else {
            var menu = minecraft.player.containerMenu;
            if (menu.getCarried().isEmpty()) return;
            // Clic fuera (slot -999) del menú del inventario: el servidor lo suelta igual que en la pantalla vanilla.
            minecraft.gameMode.handleInventoryMouseClick(menu.containerId, -999, button, ClickType.PICKUP, minecraft.player);
        }
    }
 
    /**
     * Shift+clic: manda un stack completo del huevo al inventario del jugador en este orden: hotbar de izquierda a
     * derecha y después las 3 filas principales (fila de arriba primero, de izquierda a derecha). Primero completa los
     * stacks que ya tiene del mismo huevo y luego ocupa las casillas vacías. Se sincroniza con el servidor igual
     * que el inventario creativo vanilla (paquete de "set creative slot").
     */
    private void giveToInventory(ItemStack egg) {
        if (minecraft == null || minecraft.player == null || minecraft.gameMode == null) return;
        if (!minecraft.gameMode.hasInfiniteItems()) return;
        Inventory inventory = minecraft.player.getInventory();
        ItemStack remaining = egg.copyWithCount(egg.getMaxStackSize());
 
        // Orden de índices de Inventory: 0-8 hotbar, 9-35 principal (ya va de izquierda a derecha, fila a fila).
        for (int index = 0; index < 36 && !remaining.isEmpty(); index++) {
            ItemStack existing = inventory.getItem(index);
            if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(existing, remaining)) continue;
            int room = existing.getMaxStackSize() - existing.getCount();
            if (room <= 0) continue;
            int moved = Math.min(room, remaining.getCount());
            existing.grow(moved);
            remaining.shrink(moved);
            syncInventorySlot(inventory, index);
        }
        for (int index = 0; index < 36 && !remaining.isEmpty(); index++) {
            if (!inventory.getItem(index).isEmpty()) continue;
            int moved = Math.min(remaining.getMaxStackSize(), remaining.getCount());
            inventory.setItem(index, remaining.copyWithCount(moved));
            remaining.shrink(moved);
            syncInventorySlot(inventory, index);
        }
    }
 
    /** Envía al servidor el contenido de una casilla (id de slot del menú del jugador: hotbar 36-44, principal 9-35). */
    private void syncInventorySlot(Inventory inventory, int index) {
        int menuSlot = index < 9 ? 36 + index : index;
        minecraft.gameMode.handleCreativeModeItemAdd(inventory.getItem(index).copy(), menuSlot);
    }
 
    /** Ítem en el cursor: el local en creativo; en supervivencia el del menú del inventario del jugador. */
    private ItemStack cursorStack() {
        if (creative) {
            if ((dragMode == DragMode.SPLIT || dragMode == DragMode.ONE) && dragSlots.size() > 1) {
                int remainder = computeDrag(dragMode).remainder(); // lo que sobra del reparto sigue en el cursor
                return remainder > 0 ? carried.copyWithCount(remainder) : ItemStack.EMPTY;
            }
            return carried;
        }
        return minecraft != null && minecraft.player != null ? minecraft.player.containerMenu.getCarried() : ItemStack.EMPTY;
    }
 
    void renderCarried(GuiGraphics g, int mouseX, int mouseY) {
        ItemStack stack = cursorStack();
        if (stack.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 450.0F);
        g.renderItem(stack, mouseX - 8, mouseY - 8);
        g.renderItemDecorations(minecraft.font, stack, mouseX - 8, mouseY - 8);
        g.pose().popPose();
    }
 

    /**
     * Reglas del inventario creativo vanilla sobre una casilla (huevo de aparición del mob):
     *  - Cursor vacío: clic izq. = 1 huevo; rueda = stack completo al cursor.
     *  - Shift+clic izq.: un stack completo directo al inventario del jugador (hotbar y luego filas, ver giveToInventory).
     *  - Mismo ítem en el cursor: clic izq. +1; rueda = stack completo; clic der. -1.
     *  - Otro ítem en el cursor: clic izq. lo descarta; clic der. descarta 1 unidad.
     */
    void handleCreativeClick(MobEntry entry, int button) {
        ItemStack egg = entry.giveStack(); // huevo real, o el de depuración ("Generar [entidad]") si no tiene
        boolean hasEgg = !egg.isEmpty();
        boolean same = hasEgg && !carried.isEmpty() && ItemStack.isSameItemSameComponents(carried, egg);
 
        if (button == 1) { // clic derecho: quita 1 unidad del cursor (sea el mismo ítem u otro)
            if (!carried.isEmpty()) {
                carried.shrink(1);
                if (carried.isEmpty()) carried = ItemStack.EMPTY;
            }
            return;
        }
 
        if (button == 2) { // rueda: stack completo, solo con el cursor vacío o con ese mismo ítem
            if (hasEgg && (carried.isEmpty() || same)) {
                carried = egg.copyWithCount(egg.getMaxStackSize());
            }
            return;
        }
 
        if (button != 0) return;
 
        if (Screen.hasShiftDown()) { // Shift+clic: stack completo directo al inventario, sin tocar el cursor
            if (hasEgg) giveToInventory(egg);
            return;
        }
 
        if (same) {
            if (carried.getCount() < carried.getMaxStackSize()) {
                carried.grow(1);
            }
        } else if (!carried.isEmpty()) {
            carried = ItemStack.EMPTY; // ítem distinto: se descarta el del cursor
        } else if (hasEgg) {
            carried = egg.copyWithCount(1);
        }
    }
}
