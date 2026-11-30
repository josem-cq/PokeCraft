package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Servidor -> cliente: las líneas del indicador de un aliado (modo arriba, estado PVP/PVE debajo y, si hay, la de la
 * poción: aplicar efecto / cooldown; vacía = sin tercera línea). Se envían como
 * componentes ya construidos (traducibles), así que cada cliente los muestra en su idioma. La barra de acción vanilla
 * solo admite una línea, por eso este indicador se dibuja con su propia capa de HUD (ModeStatusOverlay).
 */
public record ModeStatusPayload(Component mode, Component pvp, Component potion) implements CustomPacketPayload {

    public static final Type<ModeStatusPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "mode_status"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ModeStatusPayload> STREAM_CODEC = StreamCodec.composite(
            ComponentSerialization.STREAM_CODEC, ModeStatusPayload::mode,
            ComponentSerialization.STREAM_CODEC, ModeStatusPayload::pvp,
            ComponentSerialization.STREAM_CODEC, ModeStatusPayload::potion,
            ModeStatusPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}