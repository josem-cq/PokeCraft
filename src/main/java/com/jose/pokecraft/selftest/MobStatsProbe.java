package com.jose.pokecraft.selftest;

import com.jose.pokecraft.level.MobLevelManager;
import com.jose.pokecraft.pokedex.EntityConfig;
import com.jose.pokecraft.pokedex.MobStrengthManager;
import com.jose.pokecraft.pokedex.StrengthClassifier;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.monster.CrossbowAttackMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.item.SpawnEggItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Recoge, para UN tipo de entidad, todo lo que sirve para clasificar y limpiar la lista de mobs del mod. Los resultados
 * van al CSV del selftest ({@code mobs.csv}, ver {@link SelfTestReport}).
 *
 * <p>El NOMBRE de cada columna dice DÓNDE se guarda el dato en el juego y la celda es el valor:
 * <ul>
 *   <li>{@code AttributeMap.base[<id>]}: valor base del atributo en una instancia nueva del mob
 *       ({@code LivingEntity#getAttribute(...).getBaseValue()}). Vacío = el mob no tiene ese atributo.</li>
 *   <li>{@code AttributeMap.value[<id>]}: valor final ({@code getValue()}: con modificadores).</li>
 *   <li>{@code EntityType.tag[<id>]}: 1 si el tipo está en ese tag de entidad, 0 si no.</li>
 *   <li>{@code instanceof[<Clase>]}: true/false.</li>
 *   <li>{@code EntityType.*()}, {@code Entity.*()}, {@code Mob.*}, {@code Brain.*}: método o campo de donde sale.</li>
 *   <li>{@code PokeCraft.*}: datos derivados por el propio mod (fortaleza, tipo, unidad de XP...).</li>
 * </ul>
 * La instancia se crea con {@code EntityType#create} y NO se añade al mundo, así que no hay efectos secundarios.
 * Esto es diagnóstico (no es texto de interfaz).
 */
public final class MobStatsProbe {
    private MobStatsProbe() {}

    public static final String COL_KIND = "PokeCraft.kind";
    public static final String COL_TIER = "PokeCraft.strength_tier";
    public static final String COL_SCORE = "PokeCraft.strength_score";
    public static final String COL_HEALTH = "PokeCraft.base_health";
    public static final String COL_ARMOR = "PokeCraft.base_armor";
    public static final String COL_DAMAGE = "PokeCraft.base_damage";
    public static final String COL_XP_UNIT = "PokeCraft.xp_unit";
    public static final String COL_ENABLED = "EntityConfig.isEnabled()";
    public static final String COL_EGG = "SpawnEggItem.byId()!=null";
    public static final String COL_CATEGORY = "EntityType.getCategory()";
    public static final String COL_CLASS = "Entity.getClass()";

    /** Columnas fijas que van primero en el CSV (después de las que añade el informe); el resto se ordena alfabéticamente. */
    public static final List<String> LEADING_COLUMNS = List.of(
            COL_KIND, COL_TIER, COL_SCORE, COL_HEALTH, COL_ARMOR, COL_DAMAGE, COL_XP_UNIT,
            COL_ENABLED, COL_EGG, COL_CATEGORY, COL_CLASS);

    public static final String TAG_PREFIX = "EntityType.tag[";

    @SuppressWarnings("unchecked")
    public static Map<String, String> collect(EntityType<?> type, ServerLevel level) {
        Map<String, String> out = new LinkedHashMap<>();

        // 1. Datos del tipo (no necesitan instancia).
        out.put(COL_CATEGORY, type.getCategory().getName());
        out.put("EntityType.getWidth()", num(type.getWidth()));
        out.put("EntityType.getHeight()", num(type.getHeight()));
        out.put("EntityType.fireImmune()", bool(type.fireImmune()));
        out.put(COL_ENABLED, bool(EntityConfig.isEnabled(type)));
        out.put(COL_EGG, bool(SpawnEggItem.byId(type) != null));
        type.builtInRegistryHolder().tags().forEach(tag -> out.put(TAG_PREFIX + tag.location() + "]", "1"));

        // 2. Datos derivados por PokeCraft.
        try {
            StrengthClassifier.BaseStats base = MobStrengthManager.baseStats(type, level);
            out.put(COL_KIND, base.kind().name());
            out.put(COL_HEALTH, num(base.health()));
            out.put(COL_ARMOR, num(base.armor()));
            out.put(COL_DAMAGE, num(base.damage()));
            out.put(COL_SCORE, num(base.score()));
            out.put(COL_TIER, MobStrengthManager.tierOf(type, level).name());
            out.put(COL_XP_UNIT, num(MobLevelManager.xpUnit(type, level)));
        } catch (RuntimeException e) {
            out.put("PokeCraft.error", String.valueOf(e));
        }

        // 3. Instancia nueva (sin añadir al mundo): clase, interfaces, IA y atributos reales.
        Entity entity = null;
        try {
            entity = type.create(level);
            out.put("Entity.create()", entity == null ? "null" : "ok");
        } catch (RuntimeException e) {
            out.put("Entity.create()", "error: " + e);
        }

        if (entity != null) {
            out.put(COL_CLASS, entity.getClass().getName());
            out.put("Entity.isNoGravity()", bool(entity.isNoGravity()));
            out.put("instanceof[LivingEntity]", bool(entity instanceof LivingEntity));
            out.put("instanceof[Mob]", bool(entity instanceof Mob));
            out.put("instanceof[PathfinderMob]", bool(entity instanceof PathfinderMob));
            out.put("instanceof[Animal]", bool(entity instanceof Animal));
            out.put("instanceof[WaterAnimal]", bool(entity instanceof WaterAnimal));
            out.put("instanceof[NeutralMob]", bool(entity instanceof NeutralMob));
            out.put("instanceof[Enemy]", bool(entity instanceof Enemy));
            out.put("instanceof[RangedAttackMob]", bool(entity instanceof RangedAttackMob));
            out.put("instanceof[CrossbowAttackMob]", bool(entity instanceof CrossbowAttackMob));
            out.put("instanceof[FlyingMob]", bool(entity instanceof FlyingMob));
            out.put("instanceof[FlyingAnimal]", bool(entity instanceof FlyingAnimal));
        }

        if (entity instanceof LivingEntity living) {
            out.put("LivingEntity.isBaby()", bool(living.isBaby()));
            out.put("LivingEntity.canBreatheUnderwater()", bool(living.canBreatheUnderwater()));
        }

        if (entity instanceof Mob mob) {
            try {
                out.put("Mob.getNavigation().getClass()", mob.getNavigation().getClass().getSimpleName());
                out.put("Mob.getMoveControl().getClass()", mob.getMoveControl().getClass().getSimpleName());
                out.put("Mob.goalSelector.size", Integer.toString(mob.goalSelector.getAvailableGoals().size()));
                out.put("Mob.targetSelector.size", Integer.toString(mob.targetSelector.getAvailableGoals().size()));
                out.put("Brain.registers(ATTACK_TARGET)",
                        bool(mob.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)));
            } catch (RuntimeException e) {
                out.put("Mob.error", String.valueOf(e));
            }
        }

        // 4. TODOS los atributos registrados en el juego (vanilla y de mods) que este mob tiene.
        List<Holder.Reference<Attribute>> attributes = BuiltInRegistries.ATTRIBUTE.holders().toList();
        if (entity instanceof LivingEntity living) {
            for (Holder.Reference<Attribute> holder : attributes) {
                AttributeInstance instance = living.getAttribute(holder);
                if (instance == null) continue;
                String id = holder.key().location().toString();
                out.put("AttributeMap.base[" + id + "]", num(instance.getBaseValue()));
                out.put("AttributeMap.value[" + id + "]", num(instance.getValue()));
            }
        } else if (DefaultAttributes.hasSupplier(type)) {
            // Sin instancia: solo los valores base del tipo (AttributeSupplier por defecto).
            AttributeSupplier supplier = DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) type);
            for (Holder.Reference<Attribute> holder : attributes) {
                if (!supplier.hasAttribute(holder)) continue;
                out.put("AttributeMap.base[" + holder.key().location() + "]", num(supplier.getBaseValue(holder)));
            }
        }
        return out;
    }

    private static String bool(boolean value) {
        return value ? "true" : "false";
    }

    /** Número sin ceros sobrantes y siempre con punto decimal ("20", "0.23"). */
    private static String num(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return Double.toString(value);
        return new BigDecimal(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
