package com.jose.pokecraft.mixin;

import com.jose.pokecraft.ai.MobOrderManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.AnimalPanic;
import net.minecraft.world.entity.animal.frog.Frog;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Una rana aliada no huye al recibir daño: se queda y se defiende. Vanilla la pone en pánico ({@link AnimalPanic}),
 * lo que corta su ataque de lengua y la hace correr varios segundos. Con este mixin el pánico nunca empieza
 * (y se detiene si ya estaba en marcha) solo para ranas aliadas; las salvajes siguen igual.
 */
@Mixin(AnimalPanic.class)
public abstract class AnimalPanicMixin {

    @Inject(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/PathfinderMob;)Z",
            at = @At("HEAD"), cancellable = true)
    private void pokecraft$noPanicStart(ServerLevel level, PathfinderMob mob, CallbackInfoReturnable<Boolean> cir) {
        if (pokecraft$isFriendlyFrog(mob)) cir.setReturnValue(false);
    }

    @Inject(method = "canStillUse(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/PathfinderMob;J)Z",
            at = @At("HEAD"), cancellable = true)
    private void pokecraft$noPanicContinue(ServerLevel level, PathfinderMob mob, long gameTime, CallbackInfoReturnable<Boolean> cir) {
        if (pokecraft$isFriendlyFrog(mob)) cir.setReturnValue(false);
    }

    private static boolean pokecraft$isFriendlyFrog(PathfinderMob mob) {
        return mob instanceof Frog && MobOrderManager.isFriendly(mob) && !MobOrderManager.isVengeance(mob);
    }
}
