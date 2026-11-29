package com.jose.pokecraft.event;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.ai.WildReleaseManager;
import com.jose.pokecraft.item.WildReleaseItem;
import com.jose.pokecraft.pokedex.CaptureRules;
import com.jose.pokecraft.pokedex.MobStrengthManager;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Uso del ítem de liberación y protección temporal del anterior dueño (ver {@link WildReleaseManager}). */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID)
public class WildReleaseEvents {

    /**
     * Clic derecho (sin Shift) con el ítem sobre un mob. Prioridad baja y sin eventos cancelados, igual que la golosina
     * de XP: Shift (recoger al mob) y las órdenes del bastón se resuelven antes en ModEventHandlers.
     * Solo vale para un aliado del propio jugador; con cualquier otro mob se avisa y no se gasta el ítem.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onUse(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide()) return;
        ItemStack held = event.getItemStack();
        if (!(held.getItem() instanceof WildReleaseItem)) return;
        Player player = event.getEntity();
        if (player.isShiftKeyDown()) return;

        LivingEntity target = CaptureRules.resolveTarget(event.getTarget());
        if (target == null) return;

        boolean valid = target instanceof Mob mob
                && MobOrderManager.isFriendly(mob)
                && player.getUUID().equals(MobOrderManager.getOwnerId(mob));
        if (!valid) {
            player.displayClientMessage(Component.translatable("message.pokecraft.wild_release.invalid"), true);
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }

        Mob mob = (Mob) target;
        Component name = MobStrengthManager.coloredName(mob, mob.hasCustomName() ? mob.getCustomName() : mob.getDisplayName());
        WildReleaseManager.release(mob, player.getUUID());

        if (mob.level() instanceof ServerLevel level) {
            level.playSound(null, mob.blockPosition(), SoundEvents.ITEM_BREAK, SoundSource.PLAYERS, 1.0F, 1.0F);
            level.sendParticles(ParticleTypes.SMOKE, mob.getX(), mob.getY(0.6D), mob.getZ(), 12, 0.4D, 0.4D, 0.4D, 0.02D);
        }
        if (!player.getAbilities().instabuild) {
            held.shrink(1);
        }
        player.displayClientMessage(Component.translatable("message.pokecraft.wild_release.done", name), true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    /** Durante el plazo el mob liberado no elige a su anterior dueño como objetivo (viene de donde venga). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide()) return;
        if (WildReleaseManager.isSpared(mob, event.getNewAboutToBeSetTarget())) {
            event.setNewAboutToBeSetTarget(null);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        Entity attacker = event.getSource().getEntity();
        if (attacker == null || victim.level().isClientSide()) return;

        // El anterior dueño ataca al mob liberado: la protección termina y el mob puede responder.
        if (victim instanceof Mob wild && WildReleaseManager.hasGrace(wild) && WildReleaseManager.isFormerOwner(wild, attacker)) {
            WildReleaseManager.endGrace(wild);
        }

        // Daño del mob liberado a su anterior dueño durante el plazo (incluido el accidental): sin daño.
        if (attacker instanceof Mob wildAttacker && WildReleaseManager.isSpared(wildAttacker, victim)) {
            event.setCanceled(true);
            wildAttacker.setTarget(null);
        }
    }
}
