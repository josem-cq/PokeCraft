package com.jose.pokecraft.mixin;

import com.jose.pokecraft.ai.MobOrderManager;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.breeze.Breeze;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * El cerebro del breeze descarta cualquier objetivo que no sea jugador o golem de hierro
 * ({@code Breeze.canAttackType}). Un breeze aliado acepta además el tipo del objetivo que PokeCraft
 * le asignó (ataque, protección o ataque directo); el resto de tipos sigue como en vanilla.
 */
@Mixin(Breeze.class)
public abstract class BreezeMixin {

    @Inject(method = "canAttackType(Lnet/minecraft/world/entity/EntityType;)Z", at = @At("HEAD"), cancellable = true)
    private void pokecraft$acceptAssignedTarget(EntityType<?> type, CallbackInfoReturnable<Boolean> cir) {
        Breeze self = (Breeze) (Object) this;
        if (!MobOrderManager.isFriendly(self) || MobOrderManager.isVengeance(self)) return;
        LivingEntity target = MobOrderManager.brainTarget(self);
        if (target != null && target.getType() == type) {
            cir.setReturnValue(true);
        }
    }
}
