package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Servidor -> cliente: qué rueda abrir y sobre qué mob.
 *
 * @param entityId id de la entidad apuntada
 * @param kind     {@link #KIND_NONE}, {@link #KIND_OWN} (aliado propio) o {@link #KIND_OTHER} (cualquier otro mob)
 * @param order    ordinal del modo actual (solo rueda de aliado propio)
 * @param pvp      estado PVP (true) / PVE (false) (solo rueda de aliado propio)
 */
public record WheelOpenPayload(int entityId, int kind, int order, boolean pvp) implements CustomPacketPayload {
    public static final int KIND_NONE = 0;
    public static final int KIND_OWN = 1;
    public static final int KIND_OTHER = 2;

    public static final Type<WheelOpenPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "wheel_open"));
    public static final StreamCodec<ByteBuf, WheelOpenPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, WheelOpenPayload::entityId,
            ByteBufCodecs.VAR_INT, WheelOpenPayload::kind,
            ByteBufCodecs.VAR_INT, WheelOpenPayload::order,
            ByteBufCodecs.BOOL, WheelOpenPayload::pvp,
            WheelOpenPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
