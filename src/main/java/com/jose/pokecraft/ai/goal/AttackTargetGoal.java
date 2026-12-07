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
 *    que muchos mobs con Brain (rana, hoglin, warden...) deniegan para cualquier cosa que no sea su presa habitual,
 *    así que en modo Ataque nunca elegían nada. Aquí el filtro lo pone el modo (aliados, jugadores, PVP...).
 *  - El objetivo se copia a la memoria ATTACK_TARGET del Brain (ver {@link MobOrderManager#assignTarget}).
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
        MobOrderManager.syncBrainTarget(owner, owner.getTarget());
    }

    @Override
    public boolean canContinueToUse() {
        // TargetGoal.canContinueToUse vuelve a exigir Mob.canAttack; aquí solo importa el filtro del modo y el alcance.
        LivingEntity target = owner.getTarget();
        if (target == null) target = this.targetMob;
        if (target == null || !target.isAlive() || !allowed.test(target)) return false;
        double range = this.getFollowDistance();
        if (owner.distanceToSqr(target) > range * range) return false;
        this.targetMob = target;
        if (owner.getTarget() != target) owner.setTarget(target);
        MobOrderManager.syncBrainTarget(owner, target); // por si el Brain borró su memoria
        return true;
    }
}
