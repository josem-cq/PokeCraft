package com.jose.pokecraft.mixin;

import com.jose.pokecraft.ai.MobOrderManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * Hace que un mob aliado de PokeCraft cuente a su dueño (y, en PVE, a cualquier jugador) como "aliado"
 * según el propio {@link Entity#isAlliedTo(Entity)} de vanilla.
 *
 * Así las mecánicas que ya consultan esa función dejan de tratar a esos jugadores como amenaza; por ejemplo,
 * el Creaking (que se congela cuando lo miran) ignora al dueño, pero sigue congelándose ante enemigos y,
 * en PVP, ante jugadores ajenos. No depende de ningún mod externo: solo toca una clase de vanilla.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {

    @Inject(method = "isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void pokecraft$allyOfPlayers(Entity other, CallbackInfoReturnable<Boolean> cir) {
        if (!(other instanceof Player player)) return;
        Entity self = (Entity) (Object) this;
        if (!(self instanceof Mob mob) || mob.level().isClientSide()) return;
        if (!MobOrderManager.isFriendly(mob) || MobOrderManager.isVengeance(mob)) return;

        UUID ownerId = MobOrderManager.getOwnerId(mob);
        // El dueño nunca es una amenaza; el resto de jugadores solo lo son en PVP.
        if (player.getUUID().equals(ownerId) || !MobOrderManager.isPvp(mob)) {
            cir.setReturnValue(true);
        }
    }
}
