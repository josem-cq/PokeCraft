package com.jose.pokecraft.level;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Progreso de nivel de UN mob aliado. Vive en los datos persistentes de la entidad (Entity#getPersistentData), que
 * NeoForge guarda bajo "NeoForgeData": por eso viaja solo con el mob dentro de la Poké Ball, del tarro y de la mesa.
 *
 * Reglas:
 *  - Niveles 0..{@link #MAX_LEVEL} (8); se empieza en el 0. Cada nivel del 1 al 8 es un hito con un valor de la
 *    sucesión de Fibonacci ({@link #MILESTONE_VALUES}): la XP para pasar del nivel N al N+1 es
 *    {@code multiplicador * hito(N + 1) * fortaleza} (ver {@link #xpNeeded}).
 *  - Al llenar la barra se sube de nivel SOLO; el sobrante pasa a la barra del siguiente nivel (y puede encadenar
 *    varias subidas). En el nivel 8 la barra queda llena y ya no acumula nada.
 *  - Cada nivel subido da UN desbloqueo de slot a elegir por el jugador en la mesa ({@link #pendingUnlocks}).
 */
public final class MobLevelData {
    public static final int MAX_LEVEL = 8;
    /** Hito 1..8 = índice 0..7: coste relativo de pasar al nivel 1..8. */
    public static final int[] MILESTONE_VALUES = {1, 2, 3, 5, 8, 13, 21, 34};

    public static final String KEY_LEVEL = "PokeCraftLevel";
    public static final String KEY_XP = "PokeCraftXp";
    public static final String KEY_UNLOCKED = "PokeCraftUnlockedSlots";
    public static final String KEY_POTION = "PokeCraftPotionSlot";
    public static final String KEY_RESERVE = "PokeCraftReserveSlot";
    public static final String KEY_POTION_EFFECTS = "PokeCraftPotionEffects";

    public int level = 0;
    /** XP acumulada dentro de la barra actual (siempre menor que la XP por nivel). */
    public double xp = 0.0D;
    public int unlockedMask = 0;
    public ItemStack potion = ItemStack.EMPTY;
    /**
     * Efectos que da el ítem del slot de poción, resueltos por el SERVIDOR al colocarlo y guardados aquí para que el
     * cliente (tooltips, mesa) y el mob vivo vean exactamente los mismos, también con ítems de mods cuyos efectos solo
     * se conocen ejecutando su código de consumo (algo que el cliente no puede hacer).
     */
    public List<MobEffectInstance> potionEffects = new ArrayList<>();
    public ItemStack reserve = ItemStack.EMPTY;

    /** Lee los datos de un compuesto persistente. Sin registros (null) no se interpretan los ítems de los slots. */
    public static MobLevelData read(CompoundTag persistent, @Nullable HolderLookup.Provider registries) {
        MobLevelData data = new MobLevelData();
        if (persistent.contains(KEY_LEVEL, Tag.TAG_ANY_NUMERIC)) {
            data.level = Math.max(0, Math.min(MAX_LEVEL, persistent.getInt(KEY_LEVEL))); // datos antiguos: se recortan a 0..8
        }
        data.xp = Math.max(0.0D, persistent.getDouble(KEY_XP));
        data.unlockedMask = persistent.getInt(KEY_UNLOCKED) & 0xFF;
        if (registries != null) {
            data.potion = readStack(persistent, KEY_POTION, registries);
            data.reserve = readStack(persistent, KEY_RESERVE, registries);
        }
        if (persistent.contains(KEY_POTION_EFFECTS, Tag.TAG_LIST)) {
            ListTag list = persistent.getList(KEY_POTION_EFFECTS, Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                MobEffectInstance effect = MobEffectInstance.load(list.getCompound(i));
                if (effect != null) data.potionEffects.add(effect);
            }
        }
        return data;
    }

    private static ItemStack readStack(CompoundTag persistent, String key, HolderLookup.Provider registries) {
        if (!persistent.contains(key, Tag.TAG_COMPOUND)) return ItemStack.EMPTY;
        return ItemStack.parseOptional(registries, persistent.getCompound(key));
    }

    public void write(CompoundTag persistent, @Nullable HolderLookup.Provider registries) {
        persistent.putInt(KEY_LEVEL, level);
        persistent.putDouble(KEY_XP, xp);
        persistent.remove("PokeCraftAvailable"); // clave del sistema anterior (niveles disponibles)
        persistent.putInt(KEY_UNLOCKED, unlockedMask);
        if (registries != null) {
            writeStack(persistent, KEY_POTION, potion, registries);
            writeStack(persistent, KEY_RESERVE, reserve, registries);
        }
        if (potion.isEmpty() || potionEffects.isEmpty()) {
            persistent.remove(KEY_POTION_EFFECTS);
        } else {
            ListTag list = new ListTag();
            for (MobEffectInstance effect : potionEffects) list.add(effect.save());
            persistent.put(KEY_POTION_EFFECTS, list);
        }
    }

    /**
     * Efectos con temporizador del slot de poción: los guardados al colocar el ítem o, en datos anteriores, los que se
     * deducen de sus componentes.
     */
    public List<MobEffectInstance> effects() {
        if (potion.isEmpty()) return List.of();
        return potionEffects.isEmpty() ? MobLevelManager.componentEffects(potion) : potionEffects;
    }

    private static void writeStack(CompoundTag persistent, String key, ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) {
            persistent.remove(key);
        } else {
            persistent.put(key, stack.save(registries));
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Slots
    // ---------------------------------------------------------------------------------------------

    public boolean isUnlocked(MobSlot slot) {
        return (unlockedMask & slot.bit()) != 0;
    }

    /** Desbloqueos que el jugador todavía puede repartir: un nivel = un desbloqueo, menos los slots ya abiertos. */
    public int pendingUnlocks() {
        return Math.max(0, Math.min(MobSlot.values().length, level - Integer.bitCount(unlockedMask)));
    }

    public boolean unlock(MobSlot slot) {
        if (pendingUnlocks() <= 0 || isUnlocked(slot)) return false;
        unlockedMask |= slot.bit();
        return true;
    }

    // ---------------------------------------------------------------------------------------------
    // XP y niveles
    // ---------------------------------------------------------------------------------------------

    public boolean isMaxLevel() {
        return level >= MAX_LEVEL;
    }

    /** Valor del hito {@code n} (1..8) de la sucesión de Fibonacci. */
    public static int milestoneValue(int n) {
        return MILESTONE_VALUES[Math.max(1, Math.min(MAX_LEVEL, n)) - 1];
    }

    /**
     * XP que falta llenar para completar el nivel actual: {@code unit * hito(nivel + 1)}, donde {@code unit} es
     * {@code multiplicador_categoria * fortaleza_xp} del mob. 0 si ya está en el nivel máximo.
     */
    public double xpNeeded(double unit) {
        return isMaxLevel() ? 0.0D : unit * milestoneValue(level + 1);
    }

    /**
     * Suma XP a la barra y sube de nivel automáticamente cada vez que se llena; el sobrante pasa al nivel siguiente.
     * En el nivel máximo la barra se queda llena (xp = 0 y progreso 1) y no acumula nada.
     *
     * @return cuántos niveles se han subido con esta XP (0 si ninguno).
     */
    public int addXp(double amount, double unit) {
        if (isMaxLevel() || !(amount > 0.0D) || !(unit > 0.0D)) return 0;
        xp += amount;
        int gained = 0;
        while (!isMaxLevel() && xp >= xpNeeded(unit)) {
            xp -= xpNeeded(unit);
            level++;
            gained++;
        }
        if (isMaxLevel()) xp = 0.0D;
        return gained;
    }

    /** Progreso de la barra actual (0..1); en el nivel máximo siempre 1. */
    public float progress(double unit) {
        if (isMaxLevel()) return 1.0F;
        double needed = xpNeeded(unit);
        if (!(needed > 0.0D)) return 0.0F;
        return (float) Math.max(0.0D, Math.min(1.0D, xp / needed));
    }
}