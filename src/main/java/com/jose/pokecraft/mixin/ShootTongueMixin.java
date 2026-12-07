package com.jose.pokecraft.mixin;

import com.jose.pokecraft.ai.MobOrderManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.frog.Frog;
import net.minecraft.world.entity.animal.frog.ShootTongue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Una rana aliada de PokeCraft puede usar su lengua contra el objetivo que le ordenó el jugador,
 * aunque no sea "comida de rana" (vanilla solo deja ShootTongue empezar si {@code Frog.canEat(target)}).
 *
 * Todo lo demás es vanilla: animación y sonido de la lengua, daño con ATTACK_DAMAGE mediante
 * {@code doHurtTarget} y, si el golpe mata al objetivo, {@code remove(KILLED)} (parece que se lo comió).
 * Si no lo mata, solo recibe el daño normal.
 */
@Mixin(ShootTongue.class)
public abstract class ShootTongueMixin {

    @Inject(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/animal/frog/Frog;)Z",
            at = @At("RETURN"), cancellable = true)
    private void pokecraft$allowOrderedTargets(ServerLevel level, Frog frog, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) return;
        if (!MobOrderManager.isFriendly(frog) || MobOrderManager.isVengeance(frog)) return;
        // Si el camino falló, vanilla ya borró el objetivo: brainTarget() devuelve null y no se hace nada.
        LivingEntity target = MobOrderManager.brainTarget(frog);
        if (target == null || !MobOrderManager.isAllowedTarget(frog, target)) return;
        if (frog.getPose() != Pose.CROAKING) {
            cir.setReturnValue(true);
        }
    }
}
