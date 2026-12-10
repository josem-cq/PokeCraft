package com.jose.pokecraft.ai;

import com.jose.pokecraft.item.CapturedBall;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** Guarda un aliado propio en su bola de origen (antes Shift + clic derecho; ahora una opción de la rueda). */
public final class MobRetrieval {
    private MobRetrieval() {}

    /** La bola de origen con el mob dentro (sin quitarlo del mundo). */
    public static ItemStack toBall(LivingEntity target) {
        CompoundTag entityTag = new CompoundTag();
        target.save(entityTag);
        entityTag.remove("UUID");

        // La bola de origen, el modo y el estado PVP/PVE viajan en los datos persistentes del mob
        // ("NeoForgeData"), que target.save() ya incluye en el NBT. CapturedBall lee de ahí la bola y la graba
        // también en la clave de primer nivel que usan el tarro y los tooltips.
        return CapturedBall.createFilled(CapturedBall.resolve(entityTag), entityTag,
                target.hasCustomName() ? target.getCustomName() : null);
    }

    public static void retrieve(ServerPlayer player, LivingEntity target) {
        ItemStack filledPokeball = toBall(target);

        if (!player.addItem(filledPokeball)) {
            player.drop(filledPokeball, false);
        }

        target.level().playSound(null, target.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1.0f, 1.0f);
        target.discard();
    }
}
