package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Cliente -> servidor: "botón central con el bastón". El servidor traza por su cuenta el rayo (hasta 80 bloques) para
 * saber a qué aliado se mira, así que el paquete no lleva datos y el cliente no puede falsear el objetivo.
 */
public record ApplyPotionRequestPayload() implements CustomPacketPayload {
    public static final Type<ApplyPotionRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "apply_potion_request"));
    public static final ApplyPotionRequestPayload INSTANCE = new ApplyPotionRequestPayload();
    public static final StreamCodec<ByteBuf, ApplyPotionRequestPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
