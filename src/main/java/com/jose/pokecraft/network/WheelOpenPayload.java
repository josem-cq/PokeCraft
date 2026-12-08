package com.jose.pokecraft.network;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Servidor -> cliente: qué rueda abrir (o refrescar) y sobre qué mob.
 *
 * @param entityId       id de la entidad apuntada
 * @param kind           {@link #KIND_NONE}, {@link #KIND_OWN} (aliado propio) o {@link #KIND_OTHER} (cualquier otro mob)
 * @param order          ordinal del modo actual (solo rueda de aliado propio)
 * @param pvp            estado PVP (true) / PVE (false) (solo rueda de aliado propio)
 * @param refresh        true = actualiza la rueda ya abierta (tras W / S) en lugar de abrir una nueva
 * @param potion         ítem del slot de poción (vacío si no hay una utilizable)
 * @param ball           bola de origen del mob (icono del hueco "Guardar")
 * @param potionEffects  efectos de la poción, ya traducidos
 * @param potionDuration duración de la poción en ticks (0 = sin poción utilizable)
 * @param cooldownLeft   ticks que le quedan al cooldown de la poción (0 = lista)
 */
public record WheelOpenPayload(int entityId, int kind, int order, boolean pvp, boolean refresh,
                               ItemStack potion, ItemStack ball, Component potionEffects, int potionDuration, int cooldownLeft)
        implements CustomPacketPayload {
    public static final int KIND_NONE = 0;
    public static final int KIND_OWN = 1;
    public static final int KIND_OTHER = 2;

    public static final Type<WheelOpenPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "wheel_open"));

    // Son más campos de los que admite StreamCodec.composite (6), así que se codifica a mano.
    public static final StreamCodec<RegistryFriendlyByteBuf, WheelOpenPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                ByteBufCodecs.VAR_INT.encode(buf, p.entityId);
                ByteBufCodecs.VAR_INT.encode(buf, p.kind);
                ByteBufCodecs.VAR_INT.encode(buf, p.order);
                ByteBufCodecs.BOOL.encode(buf, p.pvp);
                ByteBufCodecs.BOOL.encode(buf, p.refresh);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.potion);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.ball);
                ComponentSerialization.STREAM_CODEC.encode(buf, p.potionEffects);
                ByteBufCodecs.VAR_INT.encode(buf, p.potionDuration);
                ByteBufCodecs.VAR_INT.encode(buf, p.cooldownLeft);
            },
            buf -> new WheelOpenPayload(
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.BOOL.decode(buf),
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(buf),
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(buf),
                    ComponentSerialization.STREAM_CODEC.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf),
                    ByteBufCodecs.VAR_INT.decode(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
