package com.jose.pokecraft.ai.goal;

import com.jose.pokecraft.ai.MobOrderManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;

import java.util.function.Predicate;

/**
 * Selección de objetivo del modo Ataque: el vanilla NearestAttackableTargetGoal, marcado como gestionado, con dos
 * diferencias:
 *  - Condiciones NO de combate. Las de combate vanilla exigen además {@code Mob.canAttack/canAttackType/isAlliedTo},
 *    que algunos mobs deniegan para cualquier cosa que no sea su presa habitual. Aquí el filtro lo pone el modo
 *    (aliados, jugadores, PVP...).
 *  - El objetivo se copia a la memoria ATTACK_TARGET del Brain (ver {@link MobOrderManager#assignTarget}).
 *    Ojo: en mobs con Brain {@code Mob.getTarget()} lee esa memoria, así que la víctima elegida se toma del campo
 *    propio de la meta ({@code target}/{@code targetMob}) y no de {@code getTarget()}.
 */
public class AttackTargetGoal extends NearestAttackableTargetGoal<LivingEntity> implements ManagedGoal {
    private final Mob owner;
    private final Predicate<LivingEntity> allowed;

    public AttackTargetGoal(Mob mob, Predicate<LivingEntity> predicate) {
        super(mob, LivingEntity.class, 10, true, false, predicate);
        this.owner = mob;
        this.allowed = predicate;
        this.targetConditions = TargetingConditions.forNonCombat().range(this.getFollowDistance()).selector(predicate);
    }

    @Override
    public void start() {
        super.start();
        LivingEntity picked = this.target;
        if (picked != null) {
            this.targetMob = picked;
            MobOrderManager.assignTarget(owner, picked);
        }
    }

    @Override
    public boolean canContinueToUse() {
        // TargetGoal.canContinueToUse vuelve a exigir Mob.canAttack; aquí solo importa el filtro del modo y el alcance.
        LivingEntity victim = this.targetMob != null ? this.targetMob : owner.getTarget();
        if (victim == null || !victim.isAlive() || !allowed.test(victim)) return false;
        double range = this.getFollowDistance();
        if (owner.distanceToSqr(victim) > range * range) return false;
        this.targetMob = victim;
        MobOrderManager.assignTarget(owner, victim); // repone la memoria si el Brain la borró
        return true;
    }
}
