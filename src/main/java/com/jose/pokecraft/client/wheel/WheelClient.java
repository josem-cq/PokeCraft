package com.jose.pokecraft.client.wheel;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.client.AimClient;
import com.jose.pokecraft.network.WheelOpenPayload;
import com.jose.pokecraft.network.WheelOpenRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Entrada de la rueda de órdenes: con el bastón, mantener el clic derecho (sin Shift) pide al servidor la rueda del
 * mob apuntado y, si el botón sigue pulsado cuando llega la respuesta, abre {@link WheelScreen}.
 *
 * El clic derecho con el bastón se cancela aquí por completo: no llega ninguna interacción al mob (no se monta,
 * no se le da el bastón...). Shift + clic derecho no se toca: es la orden global "Todos quietos".
 */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID, value = Dist.CLIENT)
public final class WheelClient {
    private static boolean holding;

    private WheelClient() {}

    private static boolean holdsStaff(LocalPlayer player) {
        return player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())
                || player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get());
    }

    /** Se dispara al pulsar el clic derecho y se repite mientras se mantiene (uso continuo de objetos). */
    @SubscribeEvent
    public static void onUseKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null || !holdsStaff(player) || player.isShiftKeyDown()) return;

        event.setCanceled(true);
        event.setSwingHand(false);
        if (!holding) {
            holding = true;
            AimClient.sendNow();
            PacketDistributor.sendToServer(WheelOpenRequestPayload.INSTANCE);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!holding) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.options.keyUse.isDown()) {
            holding = false;
        }
    }

    /** Respuesta del servidor (llamada desde una lambda de ModNetwork, solo en el cliente). */
    public static void onOpen(WheelOpenPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        // Actualización de una rueda ya abierta (tras W o S): solo cambia sus datos.
        if (payload.refresh()) {
            if (mc.screen instanceof WheelScreen wheel) wheel.update(payload);
            return;
        }
        // Un toque corto (soltado antes de que llegue la respuesta) no abre nada.
        if (!holding || mc.screen != null || mc.player == null) return;
        if (payload.kind() == WheelOpenPayload.KIND_NONE) return;
        mc.setScreen(new WheelScreen(payload));
    }
}
