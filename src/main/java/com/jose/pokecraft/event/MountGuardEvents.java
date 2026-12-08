package com.jose.pokecraft.event;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Red de seguridad en el SERVIDOR: con el bastón de entrenamiento en alguna mano, ningún clic derecho sobre un mob
 * (propio, ajeno o salvaje) llega al mob ni lo monta. El cliente ya cancela el clic derecho con el bastón (ver
 * WheelClient: abre la rueda de órdenes), pero esto cubre otros mods, clientes modificados y el clic con Shift, que
 * se deja pasar en el cliente para la orden "Todos quietos".
 *
 * El resultado es PASS (no SUCCESS): así el cliente sigue con el "usar objeto" y Shift + clic derecho llega a
 * "Todos quietos". Sin el bastón el comportamiento de los mobs no cambia.
 */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID)
public class MountGuardEvents {

    private static boolean holdsStaff(Player player) {
        return player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())
                || player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get());
    }

    /** Clic "específico" (interactAt): algunos mobs actúan (montar...) aquí antes del evento normal. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.getLevel().isClientSide()) return;
        if (holdsStaff(event.getEntity())) {
            event.setCancellationResult(InteractionResult.PASS);
            event.setCanceled(true);
        }
    }

    /** Clic normal sobre la entidad: el mob no recibe la interacción (los aliados propios sí se tratan en la rueda). */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide()) return;
        if (holdsStaff(event.getEntity())) {
            event.setCancellationResult(InteractionResult.PASS);
            event.setCanceled(true);
        }
    }

    /** Último recurso: nadie se monta en nada mientras sostiene el bastón. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMount(EntityMountEvent event) {
        if (event.getLevel().isClientSide() || !event.isMounting()) return;
        if (event.getEntityMounting() instanceof Player player && holdsStaff(player)) {
            event.setCanceled(true);
        }
    }
}
