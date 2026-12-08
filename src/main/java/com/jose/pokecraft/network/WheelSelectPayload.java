package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Cliente -> servidor: la opción elegida en la rueda (ver {@code WheelActions} para los ids). El servidor lo
 * revalida todo (bastón, dueño, distancia, Venganza): nunca se confía en lo que dice el cliente.
 */
public record WheelSelectPayload(int entityId, int action) implements CustomPacketPayload {
    public static final Type<WheelSelectPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "wheel_select"));
    public static final StreamCodec<ByteBuf, WheelSelectPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, WheelSelectPayload::entityId,
            ByteBufCodecs.VAR_INT, WheelSelectPayload::action,
            WheelSelectPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
