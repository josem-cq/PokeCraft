package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Cliente -> servidor: "mantengo el clic derecho con el bastón". El servidor traza por su cuenta el rayo (80 bloques,
 * mismo autoapuntado que el indicador) para saber a qué mob se mira y responde con {@link WheelOpenPayload}.
 * No lleva datos: el cliente no puede falsear el objetivo.
 */
public record WheelOpenRequestPayload() implements CustomPacketPayload {
    public static final Type<WheelOpenRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "wheel_open_request"));
    public static final WheelOpenRequestPayload INSTANCE = new WheelOpenRequestPayload();
    public static final StreamCodec<ByteBuf, WheelOpenRequestPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
