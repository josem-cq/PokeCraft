package com.jose.pokecraft.ai;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.network.WheelOpenPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Lógica de servidor de la rueda de órdenes del bastón (clic derecho mantenido sobre un mob):
 * decide qué rueda se abre y ejecuta, revalidada, la opción elegida.
 */
public final class WheelActions {
    /** Ids 0..4 = ordinal de {@link MobOrder} (seguir, quieto, proteger, ataque, libre). */
    public static final int ACTION_POTION = 10;
    public static final int ACTION_RETRIEVE = 11;
    public static final int ACTION_TOGGLE_PVP = 12;
    public static final int ACTION_DIRECT_ATTACK = 20;
    public static final int ACTION_CANCEL = 21;

    /** Margen sobre los 80 bloques de alcance para tolerar el movimiento durante la rueda. */
    private static final double MAX_DISTANCE = 90.0D;
    private static final double MAX_DISTANCE_SQR = MAX_DISTANCE * MAX_DISTANCE;

    private WheelActions() {}

    /** ¿Sostiene el jugador el bastón en alguna mano? */
    public static boolean holdsStaff(ServerPlayer player) {
        return player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())
                || player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get());
    }

    /** El cliente mantiene el clic derecho: se resuelve a qué mob apunta y qué rueda corresponde. */
    public static void openRequest(ServerPlayer player) {
        if (!holdsStaff(player) || player.isShiftKeyDown()) return;

        LivingEntity looked = LookIndicatorManager.findLookedEntity(player);
        if (looked == null || looked instanceof ArmorStand) return;

        int kind;
        int order = 0;
        boolean pvp = false;
        if (looked instanceof Mob mob && MobOrderManager.isFriendly(mob)
                && player.getUUID().equals(MobOrderManager.getOwnerId(mob))) {
            if (MobOrderManager.isVengeance(mob)) {
                player.displayClientMessage(Component.translatable(
                        "message.pokecraft.vengeance.untouchable", mob.getDisplayName()), true);
                return;
            }
            kind = WheelOpenPayload.KIND_OWN;
            order = MobOrderManager.getOrder(mob).ordinal();
            pvp = MobOrderManager.isPvp(mob);
        } else if (MobOrderManager.isAlly(player.getUUID(), looked)) {
            // Mascota vanilla del jugador u otro aliado suyo: no es un objetivo ni tiene rueda propia.
            return;
        } else {
            kind = WheelOpenPayload.KIND_OTHER;
        }
        PacketDistributor.sendToPlayer(player, new WheelOpenPayload(looked.getId(), kind, order, pvp));
    }

    /** El jugador soltó el clic derecho sobre una opción de la rueda. */
    public static void select(ServerPlayer player, int entityId, int action) {
        if (!holdsStaff(player)) return;

        // "Cancelar" es global y no necesita el mob apuntado.
        if (action == ACTION_CANCEL) {
            DirectAttackManager.cancelDirectAttack(player);
            return;
        }

        Entity entity = player.serverLevel().getEntity(entityId);
        if (!(entity instanceof LivingEntity target) || !target.isAlive()
                || target.distanceToSqr(player) > MAX_DISTANCE_SQR) return;

        boolean own = target instanceof Mob m && MobOrderManager.isFriendly(m)
                && player.getUUID().equals(MobOrderManager.getOwnerId(m));

        if (action == ACTION_DIRECT_ATTACK) {
            if (!own) DirectAttackManager.startDirectAttack(player, target);
            return;
        }

        // El resto de opciones solo valen sobre un aliado propio que no esté en Venganza.
        if (!own || !(target instanceof Mob mob)) return;
        if (MobOrderManager.isVengeance(mob)) {
            player.displayClientMessage(Component.translatable(
                    "message.pokecraft.vengeance.untouchable", mob.getDisplayName()), true);
            return;
        }

        if (action >= 0 && action < MobOrder.values().length) {
            MobOrder order = MobOrder.byId(action);
            if (MobOrderManager.getOrder(mob) == order) return;
            MobOrderManager.setOrder(mob, order);
            MobStatusDisplay.showOrderChanged(player, mob, order);
            mob.level().playSound(null, mob.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(),
                    SoundSource.PLAYERS, 0.8f, 1.2f);
        } else if (action == ACTION_TOGGLE_PVP) {
            boolean pvp = MobOrderManager.togglePvp(mob);
            MobStatusDisplay.showPvpToggled(player, mob, pvp);
            mob.level().playSound(null, mob.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(),
                    SoundSource.PLAYERS, 0.8f, pvp ? 0.8f : 1.4f);
        } else if (action == ACTION_POTION) {
            PotionActivation.forMob(player, mob);
        } else if (action == ACTION_RETRIEVE) {
            MobRetrieval.retrieve(player, mob);
        }
    }
}
