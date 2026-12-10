package com.jose.pokecraft.ai;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

/**
 * Encantamientos del bastón (datapack, ver data/pokecraft/enchantment) y sus efectos. Funciona en cliente y servidor.
 *  - Alcance (1-3): sin él, el alcance del jugador; nivel 1 = 24, 2 = 48, 3 = 80 bloques.
 *  - Resonancia (1-2): los aliados propios brillan (solo para su dueño) a través de bloques dentro del alcance del
 *    bastón (el de Alcance); el nivel 2 permite además ordenarles a través de bloques. No modifica el alcance.
 */
public final class StaffEnchants {
    public static final ResourceKey<Enchantment> REACH = key("reach");
    public static final ResourceKey<Enchantment> RESONANCE = key("resonance");

    /** Distancia máxima hasta la que se avisa de "fuera de alcance" al apuntar a un mob. */
    public static final double OUT_OF_REACH_PROBE = 128.0D;
    private static final double[] REACH_BY_LEVEL = {0.0D, 24.0D, 48.0D, 80.0D};

    private StaffEnchants() {}

    private static ResourceKey<Enchantment> key(String path) {
        return ResourceKey.create(Registries.ENCHANTMENT, ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, path));
    }

    /** El bastón sostenido (mano principal; si no, la secundaria) o vacío. */
    public static ItemStack staff(LivingEntity entity) {
        ItemStack main = entity.getMainHandItem();
        if (main.is(PokeCraftMod.TRAINING_STAFF.get())) return main;
        ItemStack off = entity.getOffhandItem();
        return off.is(PokeCraftMod.TRAINING_STAFF.get()) ? off : ItemStack.EMPTY;
    }

    public static int level(LivingEntity entity, ResourceKey<Enchantment> enchantment) {
        ItemStack staff = staff(entity);
        if (staff.isEmpty()) return 0;
        return entity.level().registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolder(enchantment)
                .map((Holder<Enchantment> h) -> staff.getEnchantments().getLevel(h)).orElse(0);
    }

    /** Alcance efectivo del bastón en bloques para todas sus funciones. */
    public static double reach(LivingEntity entity) {
        int lvl = Math.min(level(entity, REACH), 3);
        double vanilla = entity instanceof Player p
                ? Math.max(p.entityInteractionRange(), p.blockInteractionRange()) : 4.5D;
        return Math.max(vanilla, REACH_BY_LEVEL[Math.max(lvl, 0)]);
    }

    public static boolean glows(LivingEntity entity) {
        return level(entity, RESONANCE) >= 1;
    }

    /** Resonancia nivel 2: órdenes a aliados propios a través de bloques. */
    public static boolean pierces(LivingEntity entity) {
        return level(entity, RESONANCE) >= 2;
    }

    /** Un mob en el aire (volando o cayendo) es más difícil de apuntar: tolerancia x3. */
    public static double aimToleranceFactor(LivingEntity target) {
        boolean air = !target.onGround() && !target.isInWater() && !target.isInLava() && !target.onClimbable();
        return air ? 3.0D : 1.0D;
    }
}
