package com.jose.pokecraft.ai;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Aliado que vuelve a ser salvaje: conserva todo lo suyo, pero durante 24 horas del juego (un día = 24000 ticks) no
 * ataca a su anterior dueño. Los aliados del anterior dueño NO están protegidos y los puede atacar desde el primer
 * segundo. Si el anterior dueño le hace daño, la protección termina al instante.
 */
public final class WildReleaseManager {
    public static final String KEY_FORMER_OWNER = "PokeCraftFormerOwner";
    public static final String KEY_NO_ATTACK_UNTIL = "PokeCraftNoAttackUntil";
    public static final long GRACE_TICKS = 24000L;

    private WildReleaseManager() {}

    /** Lo devuelve a salvaje (ver {@link MobOrderManager#releaseToWild}) y empieza la protección del anterior dueño. */
    public static void release(Mob mob, UUID formerOwner) {
        MobOrderManager.releaseToWild(mob);
        CompoundTag data = mob.getPersistentData();
        data.putUUID(KEY_FORMER_OWNER, formerOwner);
        data.putLong(KEY_NO_ATTACK_UNTIL, mob.level().getGameTime() + GRACE_TICKS);
    }

    /** ¿Debe este mob abstenerse de atacar a {@code target}? Solo el anterior dueño, y solo mientras dure el plazo. */
    public static boolean isSpared(Mob mob, @Nullable Entity target) {
        if (target == null) return false;
        CompoundTag data = mob.getPersistentData();
        if (!data.contains(KEY_NO_ATTACK_UNTIL) || !data.hasUUID(KEY_FORMER_OWNER)) return false;
        if (mob.level().getGameTime() >= data.getLong(KEY_NO_ATTACK_UNTIL)) {
            endGrace(mob); // caducó: se limpian los datos
            return false;
        }
        return target.getUUID().equals(data.getUUID(KEY_FORMER_OWNER));
    }

    /** ¿{@code attacker} es el anterior dueño de este mob (con la protección todavía en curso)? */
    public static boolean isFormerOwner(Mob mob, Entity attacker) {
        CompoundTag data = mob.getPersistentData();
        return data.hasUUID(KEY_FORMER_OWNER) && data.getUUID(KEY_FORMER_OWNER).equals(attacker.getUUID());
    }

    public static boolean hasGrace(Mob mob) {
        return mob.getPersistentData().contains(KEY_NO_ATTACK_UNTIL);
    }

    public static void endGrace(Mob mob) {
        CompoundTag data = mob.getPersistentData();
        data.remove(KEY_NO_ATTACK_UNTIL);
        data.remove(KEY_FORMER_OWNER);
    }
}
