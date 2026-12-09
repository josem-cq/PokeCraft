package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.AimRay;
import com.jose.pokecraft.ai.DirectAttackManager;
import com.jose.pokecraft.ai.PotionActivation;
import com.jose.pokecraft.ai.WheelActions;
import com.jose.pokecraft.client.wheel.WheelClient;
import com.jose.pokecraft.client.hud.ModeStatusOverlay;
import com.jose.pokecraft.client.pokedex.ClientPokedexHandler;
import com.jose.pokecraft.pokedex.EntityConfig;
import com.jose.pokecraft.pokedex.PokedexManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.Map;

// Sin "bus": NeoForge detecta solo que RegisterPayloadHandlersEvent es un evento del bus de mod.
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID)
public class ModNetwork {

    @SubscribeEvent
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(CancelDirectAttackPayload.TYPE, CancelDirectAttackPayload.STREAM_CODEC, ModNetwork::handleCancel);
        registrar.playToServer(DirectAttackRequestPayload.TYPE, DirectAttackRequestPayload.STREAM_CODEC, ModNetwork::handleDirectAttack);
        registrar.playToServer(ApplyPotionRequestPayload.TYPE, ApplyPotionRequestPayload.STREAM_CODEC, ModNetwork::handleApplyPotion);

        // Rayo de apuntado real del cliente (cámaras de tercera persona desacopladas, p. ej. Shoulder Surfing).
        registrar.playToServer(AimRayPayload.TYPE, AimRayPayload.STREAM_CODEC, ModNetwork::handleAimRay);

        // Rueda de órdenes del bastón: petición (mantener clic derecho), respuesta con la rueda y opción elegida.
        registrar.playToServer(WheelOpenRequestPayload.TYPE, WheelOpenRequestPayload.STREAM_CODEC, ModNetwork::handleWheelOpen);
        registrar.playToServer(WheelSelectPayload.TYPE, WheelSelectPayload.STREAM_CODEC, ModNetwork::handleWheelSelect);
        // La lambda evita cargar la clase de cliente en un servidor dedicado.
        registrar.playToClient(WheelOpenPayload.TYPE, WheelOpenPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> WheelClient.onOpen(payload)));

        // Resonancia: aliados que brillan en el cliente de su dueño.
        registrar.playToClient(AllyGlowPayload.TYPE, AllyGlowPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> com.jose.pokecraft.client.AllyGlowClient.set(payload.ids())));

        // PokéDex: el cliente pide sus datos al abrirla y el servidor responde con el mapa completo.
        registrar.playToServer(PokedexRequestPayload.TYPE, PokedexRequestPayload.STREAM_CODEC, ModNetwork::handlePokedexRequest);
        // La lambda (y no una referencia a método) evita cargar la clase de cliente en un servidor dedicado.
        registrar.playToClient(PokedexSyncPayload.TYPE, PokedexSyncPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPokedexHandler.handleSync(payload)));

        // Configuración de entidades activas: edición (solo operadores), guardado y copia hacia los clientes.
        registrar.playToServer(EntityConfigEditPayload.TYPE, EntityConfigEditPayload.STREAM_CODEC, ModNetwork::handleConfigEdit);
        registrar.playToServer(EntityConfigSavePayload.TYPE, EntityConfigSavePayload.STREAM_CODEC, ModNetwork::handleConfigSave);
        registrar.playToClient(EntityConfigSyncPayload.TYPE, EntityConfigSyncPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ClientPokedexHandler.handleConfigSync(payload)));

        // Indicador de dos líneas de un aliado (modo + estado PVP/PVE). Misma razón para la lambda.
        registrar.playToClient(ModeStatusPayload.TYPE, ModeStatusPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> ModeStatusOverlay.show(payload.mode(), payload.pvp(), payload.potion())));
    }

    /** Nivel de permisos mínimo para editar la configuración (operador). */
    private static final int EDIT_PERMISSION_LEVEL = 2;

    private static void handleConfigEdit(EntityConfigEditPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.hasPermissions(EDIT_PERMISSION_LEVEL)) return;
            if (BuiltInRegistries.ENTITY_TYPE.getOptional(payload.id()).isEmpty()) return;
            EntityConfig.set(payload.id(), payload.value());
            PacketDistributor.sendToAllPlayers(new EntityConfigSyncPayload(false, Map.of(payload.id(), payload.value())));
        });
    }

    private static void handleConfigSave(EntityConfigSavePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !player.hasPermissions(EDIT_PERMISSION_LEVEL)) return;
            boolean saved = EntityConfig.save();
            player.displayClientMessage(Component.translatable(
                    saved ? "message.pokecraft.config_saved" : "message.pokecraft.config_save_failed"), true);
        });
    }

    private static void handlePokedexRequest(PokedexRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                PokedexManager.syncTo(player);
            }
        });
    }

    private static void handleDirectAttack(DirectAttackRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            // Se revalida en el servidor: palo en la mano principal y sin Shift (con Shift es "cancelar").
            if (context.player() instanceof ServerPlayer player
                    && !player.isShiftKeyDown()
                    && player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) {
                DirectAttackManager.startDirectAttackFromLook(player);
            }
        });
    }

    private static void handleAimRay(AimRayPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            // Solo tiene sentido con el bastón en alguna mano; AimRay valida y acota el rayo.
            if (context.player() instanceof ServerPlayer player
                    && (player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())
                    || player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get()))) {
                AimRay.update(player, payload.ox(), payload.oy(), payload.oz(), payload.dx(), payload.dy(), payload.dz());
            }
        });
    }

    private static void handleWheelOpen(WheelOpenRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                WheelActions.openRequest(player);
            }
        });
    }

    private static void handleWheelSelect(WheelSelectPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                WheelActions.select(player, payload.entityId(), payload.action());
            }
        });
    }

    private static void handleApplyPotion(ApplyPotionRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            // Se revalida en el servidor: bastón en la mano principal.
            if (context.player() instanceof ServerPlayer player
                    && player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) {
                PotionActivation.fromLook(player);
            }
        });
    }

    private static void handleCancel(CancelDirectAttackPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            // Se revalida en el servidor: nunca se confía solo en lo que dice el cliente.
            if (context.player() instanceof ServerPlayer player
                    && player.isShiftKeyDown()
                    && player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) {
                DirectAttackManager.cancelDirectAttack(player);
            }
        });
    }
}