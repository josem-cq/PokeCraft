package com.jose.pokecraft.ai.goal;

import com.jose.pokecraft.ai.MobOrder;
import com.jose.pokecraft.ai.MobOrderManager;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Ata a los voladores (hipogrifo...) cuyo propio vuelo los lleva a alturas absurdas aunque estén ordenados:
 * <ul>
 *   <li>Quieto: se guarda el punto donde se ordenó. Si se separa más de {@link #STAY_MAX_UP} hacia arriba o
 *       {@link #STAY_MAX_HORIZONTAL} en horizontal, vuelve a ese punto y pierde la velocidad. Caer o bajar no cuenta.</li>
 *   <li>Seguir / Proteger / Ataque: si está más de {@link #OWNER_MAX_ABOVE} por encima del dueño, desciende; si
 *       además está tranquilo (sin combate) se coloca junto al dueño.</li>
 * </ul>
 * No usa banderas: no interfiere con el movimiento ni el combate de las demás metas.
 */
public class AltitudeLeashGoal extends Goal implements ManagedGoal {
    private static final double STAY_MAX_UP = 2.5D;
    private static final double STAY_MAX_HORIZONTAL = 6.0D;
    private static final double OWNER_MAX_ABOVE = 10.0D;
    private static final int CALM_TICKS = 60;

    private final Mob mob;
    private final MobOrder order;
    private Vec3 anchor;

    public AltitudeLeashGoal(Mob mob, MobOrder order) {
        this.mob = mob;
        this.order = order;
        this.setFlags(EnumSet.noneOf(Goal.Flag.class));
    }

    @Override
    public boolean canUse() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return true;
    }

    @Override
    public boolean isInterruptable() {
        return false;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        this.anchor = mob.position();
    }

    @Override
    public void tick() {
        if (order == MobOrder.STAY) {
            tickStay();
        } else {
            tickOwner();
        }
    }

    private void tickStay() {
        if (anchor == null) anchor = mob.position();
        double dx = mob.getX() - anchor.x;
        double dz = mob.getZ() - anchor.z;
        boolean tooHigh = mob.getY() - anchor.y > STAY_MAX_UP;
        boolean tooFar = dx * dx + dz * dz > STAY_MAX_HORIZONTAL * STAY_MAX_HORIZONTAL;
        if (!tooHigh && !tooFar) return;
        if (!fits(anchor.x, anchor.y, anchor.z)) {
            // El punto original ya no sirve (bloque nuevo): se toma la posición actual como ancla.
            anchor = mob.position();
            return;
        }
        mob.moveTo(anchor.x, anchor.y, anchor.z, mob.getYRot(), mob.getXRot());
        mob.setDeltaMovement(Vec3.ZERO);
        mob.getNavigation().stop();
    }

    private void tickOwner() {
        Player owner = MobOrderManager.getOwner(mob);
        if (owner == null || owner.isFallFlying() || owner.getAbilities().flying) return;
        if (mob.getY() - owner.getY() <= OWNER_MAX_ABOVE) return;

        if (MobOrderManager.ticksSinceCombat(mob) >= CALM_TICKS) {
            for (int i = 0; i < 8; i++) {
                double x = owner.getX() + mob.getRandom().nextIntBetweenInclusive(-3, 3);
                double z = owner.getZ() + mob.getRandom().nextIntBetweenInclusive(-3, 3);
                double y = owner.getY() + 1.0D;
                if (fits(x, y, z)) {
                    mob.moveTo(x, y, z, mob.getYRot(), mob.getXRot());
                    mob.setDeltaMovement(Vec3.ZERO);
                    mob.getNavigation().stop();
                    return;
                }
            }
        }
        // En combate o sin hueco libre: solo se frena la subida y se empuja hacia abajo.
        Vec3 v = mob.getDeltaMovement();
        mob.setDeltaMovement(v.x, Math.min(v.y, -0.25D), v.z);
    }

    private boolean fits(double x, double y, double z) {
        AABB moved = mob.getBoundingBox().move(x - mob.getX(), y - mob.getY(), z - mob.getZ());
        return mob.level().noCollision(mob, moved);
    }
}
