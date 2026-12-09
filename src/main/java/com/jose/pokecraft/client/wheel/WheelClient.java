package com.jose.pokecraft.client.wheel;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.StaffEnchants;
import com.jose.pokecraft.client.AimClient;
import com.jose.pokecraft.client.AllyGlowClient;
import com.jose.pokecraft.client.hud.ModeStatusOverlay;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.Optional;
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
 * El clic derecho con el bastón se cancela aquí cuando hay un mob en la mira: no llega ninguna interacción al mob
 * (no se monta...). Si se apunta a un bloque sin mob delante, el clic llega al bloque (mesa, botón, palanca...). Shift + clic derecho no se toca: es la orden global "Todos quietos".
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

        // Apuntando a un bloque cercano (mesa de crafteo, botón, palanca, redstone...) sin ningún mob delante,
        // el clic derecho funciona como siempre.
        if (!aimsAtMob(mc, player)) return;

        event.setCanceled(true);
        event.setSwingHand(false);
        if (!holding) {
            holding = true;
            AimClient.sendNow();
            PacketDistributor.sendToServer(WheelOpenRequestPayload.INSTANCE);
        }
    }

    /**
     * ¿Hay una entidad viva en la mira antes que el bloque que se señala? Con Resonancia II los aliados que brillan
     * cuentan aunque haya bloques por medio. Si la mira apunta a un bloque a su alcance y no hay mob delante, el
     * clic derecho se deja pasar al bloque. Sin bloque a la vista siempre se intenta la rueda (el servidor decide).
     */
    private static boolean aimsAtMob(Minecraft mc, LocalPlayer player) {
        if (!(mc.hitResult instanceof BlockHitResult block) || block.getType() != HitResult.Type.BLOCK || mc.level == null) {
            return true;
        }
        Vec3[] ray = AimClient.currentRay(mc, player);
        Vec3 eye = ray[0];
        Vec3 look = ray[1];
        double blockSqr = block.getLocation().distanceToSqr(eye);
        double reach = StaffEnchants.reach(player);
        boolean pierce = StaffEnchants.pierces(player);
        double range = pierce ? Math.max(reach, StaffEnchants.RESONANCE_RANGE) : reach;
        Vec3 end = eye.add(look.scale(range));
        for (LivingEntity e : mc.level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, end).inflate(2.0D),
                x -> x != player && x.isAlive() && !x.isSpectator() && x.isPickable())) {
            AABB box = e.getBoundingBox().inflate(0.1D * StaffEnchants.aimToleranceFactor(e));
            Optional<Vec3> hit = box.clip(eye, end);
            if (hit.isEmpty() && !box.contains(eye)) continue;
            double d = box.contains(eye) ? 0.0D : eye.distanceToSqr(hit.get());
            if (d < blockSqr || (pierce && AllyGlowClient.has(e.getId()))) return true;
        }
        return false;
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
        if (!payload.refresh()) ModeStatusOverlay.clear();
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
