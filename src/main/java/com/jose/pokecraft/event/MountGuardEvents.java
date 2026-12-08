package com.jose.pokecraft.event;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.pokedex.CaptureRules;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Con el bastón de entrenamiento en la mano, un clic sobre un aliado propio es una orden: nunca debe montarlo
 * (p. ej. el amphithere de Ice and Fire se dejaba montar y el jugador quedaba atrapado). Sin el bastón el
 * comportamiento del mob original no cambia.
 */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID)
public class MountGuardEvents {

    private static boolean holdsStaff(Player player) {
        return player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())
                || player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get());
    }

    private static boolean isOwnAlly(Player player, Entity entity) {
        LivingEntity target = CaptureRules.resolveTarget(entity);
        return target != null
                && MobOrderManager.isFriendly(target)
                && player.getUUID().equals(MobOrderManager.getOwnerId(target));
    }

    /** Clic "específico" (interactAt): algunos mobs montan aquí antes del evento normal. PASS deja seguir al clic normal. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getLevel().isClientSide()) return;
        Player player = event.getEntity();
        if (holdsStaff(player) && isOwnAlly(player, event.getTarget())) {
            event.setCancellationResult(InteractionResult.PASS);
            event.setCanceled(true);
        }
    }

    /** Red de seguridad: ningún montaje del dueño sobre su aliado mientras sostiene el bastón. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onMount(EntityMountEvent event) {
        if (event.getLevel().isClientSide() || !event.isMounting()) return;
        if (!(event.getEntityMounting() instanceof Player player)) return;
        if (holdsStaff(player) && isOwnAlly(player, event.getEntityBeingMounted())) {
            event.setCanceled(true);
        }
    }
}
