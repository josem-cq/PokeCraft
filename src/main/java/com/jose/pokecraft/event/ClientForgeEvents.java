package com.jose.pokecraft.event;
 
import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.network.ApplyPotionRequestPayload;
import com.jose.pokecraft.network.CancelDirectAttackPayload;
import com.jose.pokecraft.network.DirectAttackRequestPayload;
import com.jose.pokecraft.client.renderer.TrainingStaffRenderer;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
 
/** Eventos de juego que solo existen en el cliente. El golpe/animación vanilla nunca se toca. */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID, value = Dist.CLIENT)
public class ClientForgeEvents {
 
    /** /staffmodel <n>: cambia en juego la variante visual del bastón para compararlas sin recompilar. */
    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("staffmodel")
                .then(Commands.argument("n", IntegerArgumentType.integer(1, TrainingStaffRenderer.VARIANT_COUNT))
                        .executes(ctx -> {
                            int n = IntegerArgumentType.getInteger(ctx, "n");
                            TrainingStaffRenderer.setVariant(n);
                            var player = net.minecraft.client.Minecraft.getInstance().player;
                            if (player != null) {
                                player.displayClientMessage(Component.translatable("message.pokecraft.staff_model",
                                        n, TrainingStaffRenderer.VARIANT_COUNT), false);
                            }
                            return n;
                        })));
    }

    /**
     * Clic izquierdo al aire con el bastón en la mano principal (el servidor no recibe ningún evento):
     *  - Con Shift: cancela el ataque directo.
     *  - Sin Shift: pide un ataque directo a lo que haya en la mira, hasta 80 bloques (lo resuelve el servidor).
     * Si el clic golpea una entidad al alcance normal, este evento no se dispara y lo atiende AttackEntityEvent.
     */
    @SubscribeEvent
    public static void onLeftClickEmpty(PlayerInteractEvent.LeftClickEmpty event) {
        Player player = event.getEntity();
        if (!player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) return;
 
        if (player.isShiftKeyDown()) {
            PacketDistributor.sendToServer(CancelDirectAttackPayload.INSTANCE);
        } else {
            PacketDistributor.sendToServer(DirectAttackRequestPayload.INSTANCE);
        }
    }
 
    /**
     * Botón central del ratón (el de "elegir bloque") con el bastón en la mano principal: pide activar el efecto del
     * slot de poción del aliado al que se mira (hasta 80 bloques; lo resuelve el servidor). Se cancela el "elegir
     * bloque" vanilla para que no cambie la mano a la vez.
     */
    @SubscribeEvent
    public static void onPickKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isPickBlock()) return;
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null || !player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) return;
        event.setCanceled(true);
        PacketDistributor.sendToServer(ApplyPotionRequestPayload.INSTANCE);
    }

    /**
     * Clic izquierdo con el bastón apuntando a un bloque cercano: el rayo del servidor decide si hay una entidad
     * visible antes de ese bloque (el bloque la tapa si está delante). Con Shift ya lo cancela el servidor.
     * LeftClickBlock también se publica en el hilo del servidor integrado, por eso se filtra por lado cliente.
     */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getLevel().isClientSide()) return;
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
 
        Player player = event.getEntity();
        if (player.isShiftKeyDown() || !player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) return;
        PacketDistributor.sendToServer(DirectAttackRequestPayload.INSTANCE);
    }
}