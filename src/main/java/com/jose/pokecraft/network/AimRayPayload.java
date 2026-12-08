package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Cliente -> servidor: rayo con el que el jugador está apuntando AHORA con el bastón (origen y dirección).
 *
 * Con cámaras de tercera persona desacopladas (Shoulder Surfing y similares) la mira no coincide con los ojos ni con
 * la rotación del jugador, así que el servidor no puede deducirla. El servidor la valida y acota (ver
 * {@link com.jose.pokecraft.ai.AimRay}); si no llega ninguna, usa los ojos y la dirección de mirada vanilla.
 */
public record AimRayPayload(double ox, double oy, double oz, float dx, float dy, float dz) implements CustomPacketPayload {
    public static final Type<AimRayPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "aim_ray"));
    public static final StreamCodec<ByteBuf, AimRayPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, AimRayPayload::ox,
            ByteBufCodecs.DOUBLE, AimRayPayload::oy,
            ByteBufCodecs.DOUBLE, AimRayPayload::oz,
            ByteBufCodecs.FLOAT, AimRayPayload::dx,
            ByteBufCodecs.FLOAT, AimRayPayload::dy,
            ByteBufCodecs.FLOAT, AimRayPayload::dz,
            AimRayPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
