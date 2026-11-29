package com.jose.pokecraft.level;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Los aliados no gastan su equipo. Se vigila tick a tick (sin depender de quién lo gaste, vanilla o mods):
 *  - herramientas, armas y armaduras (todo lo que tiene durabilidad): si pierden durabilidad se les devuelve la que
 *    tenían, y si se rompen o desaparecen del slot se reponen. Si se reparan (Reparación...), la nueva durabilidad
 *    pasa a ser la de referencia, así que no se "repara gratis" nada;
 *  - flechas y cohetes de la mano secundaria: nunca se gastan al disparar. Solo el tótem se consume (lo hace el motor
 *    y aquí no se repone), y la bola de reserva vive aparte, en los datos del mob.
 * Todo vive en memoria (se olvida al descargar el mob) y solo actúa sobre aliados vivos.
 */
public final class MobGearGuard {
    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();
    private static final Map<Mob, State> STATES = new WeakHashMap<>();

    private static final class State {
        final ItemStack[] gear = new ItemStack[SLOTS.length];
        ItemStack ammo = ItemStack.EMPTY;
    }

    private MobGearGuard() {}

    public static void tick(Mob mob) {
        if (!mob.isAlive() || mob.isDeadOrDying()) {
            STATES.remove(mob);
            return;
        }
        State state = STATES.computeIfAbsent(mob, m -> new State());
        for (EquipmentSlot slot : SLOTS) {
            int i = slot.ordinal();
            ItemStack current = mob.getItemBySlot(slot);

            if (current.isEmpty()) {
                ItemStack restore = state.gear[i];
                if (restore == null && slot == EquipmentSlot.OFFHAND && !state.ammo.isEmpty()) restore = state.ammo;
                if (restore != null) mob.setItemSlot(slot, restore.copy());
                continue;
            }

            if (current.isDamageableItem()) {
                if (slot == EquipmentSlot.OFFHAND) state.ammo = ItemStack.EMPTY;
                ItemStack snapshot = state.gear[i];
                if (snapshot != null && ItemStack.isSameItem(current, snapshot)) {
                    int reference = snapshot.getDamageValue();
                    if (current.getDamageValue() > reference) {
                        current.setDamageValue(reference);
                    } else {
                        snapshot.setDamageValue(current.getDamageValue());
                    }
                } else {
                    state.gear[i] = current.copy();
                }
                continue;
            }

            state.gear[i] = null;
            if (slot == EquipmentSlot.OFFHAND) {
                if (isAmmo(current)) {
                    ItemStack ammo = state.ammo;
                    if (!ammo.isEmpty() && ItemStack.isSameItemSameComponents(current, ammo) && current.getCount() < ammo.getCount()) {
                        current.setCount(ammo.getCount());
                    } else {
                        state.ammo = current.copy();
                    }
                } else {
                    state.ammo = ItemStack.EMPTY; // tótem u otro ítem: lo que se gaste no se repone
                }
            }
        }
    }

    private static boolean isAmmo(ItemStack stack) {
        return stack.getItem() instanceof ArrowItem || stack.is(Items.FIREWORK_ROCKET);
    }
}