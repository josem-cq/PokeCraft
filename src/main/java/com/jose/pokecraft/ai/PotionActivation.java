package com.jose.pokecraft.ai;

import com.jose.pokecraft.level.MobLevelData;
import com.jose.pokecraft.level.MobLevelManager;
import com.jose.pokecraft.pokedex.MobStrengthManager;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Mob;

/** Activación del efecto del slot de poción con el botón central del ratón mirando a un aliado propio. */
public final class PotionActivation {
    private PotionActivation() {}

    public static void fromLook(ServerPlayer player) {
        Mob mob = LookIndicatorManager.findLookedAlly(player);
        if (mob == null) {
            player.displayClientMessage(Component.translatable("message.pokecraft.potion.no_target",
                    (int) LookIndicatorManager.LOOK_RANGE), true);
            return;
        }
        Component name = MobStrengthManager.coloredName(mob, mob.hasCustomName() ? mob.getCustomName() : mob.getDisplayName());
        if (MobOrderManager.isVengeance(mob)) {
            player.displayClientMessage(Component.translatable("message.pokecraft.vengeance.untouchable", name), true);
            return;
        }

        switch (MobLevelManager.activatePotion(mob)) {
            case NO_POTION -> player.displayClientMessage(Component.translatable("message.pokecraft.potion.none", name), true);
            case COOLDOWN -> player.displayClientMessage(Component.translatable("message.pokecraft.potion.cooldown",
                    name, MobLevelManager.formatTicks(MobLevelManager.potionCooldownLeft(mob))), true);
            case OK -> {
                MobLevelData data = MobLevelManager.readLive(mob);
                player.displayClientMessage(Component.translatable("message.pokecraft.potion.applied",
                        name, MobLevelManager.formatTicks(MobLevelManager.potionDuration(data))), true);
                if (mob.level() instanceof ServerLevel level) {
                    level.sendParticles(ParticleTypes.WITCH, mob.getX(), mob.getY(0.6D), mob.getZ(), 14, 0.4D, 0.4D, 0.4D, 0.02D);
                    level.playSound(null, mob.blockPosition(), SoundEvents.BREWING_STAND_BREW, SoundSource.NEUTRAL, 0.8F, 1.2F);
                }
            }
        }
    }
}
