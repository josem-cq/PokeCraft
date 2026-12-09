package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Servidor -> cliente: ids de los aliados propios que deben brillar (solo en el cliente de su dueño). Vacío = ninguno. */
public record AllyGlowPayload(List<Integer> ids) implements CustomPacketPayload {
    public static final Type<AllyGlowPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "ally_glow"));

    public static final StreamCodec<RegistryFriendlyByteBuf, AllyGlowPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(512)), AllyGlowPayload::ids,
            AllyGlowPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
