package com.jose.pokecraft.ai;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.item.CapturedBall;
import com.jose.pokecraft.level.MobLevelData;
import com.jose.pokecraft.level.MobLevelManager;
import com.jose.pokecraft.network.WheelOpenPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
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

    /** La rueda se cierra sin elegir nada (suelta fuera de las opciones): solo se vuelve a mostrar el indicador. */
    public static final int ACTION_CLOSE = 30;

    /** Margen sobre el alcance para tolerar el movimiento durante la rueda. */
    private static final double DISTANCE_MARGIN = 10.0D;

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
        if (looked == null) {
            // ¿Hay un mob en la mira pero más allá del alcance del bastón?
            LivingEntity far = LookIndicatorManager.findEntityWithin(player, StaffEnchants.OUT_OF_REACH_PROBE);
            if (far != null && !(far instanceof ArmorStand)) {
                player.displayClientMessage(Component.translatable("message.pokecraft.out_of_reach",
                        (int) StaffEnchants.reach(player)), true);
            }
            return;
        }
        if (looked instanceof ArmorStand) return;

        if (looked instanceof Mob mob && MobOrderManager.isFriendly(mob)
                && player.getUUID().equals(MobOrderManager.getOwnerId(mob))) {
            if (MobOrderManager.isVengeance(mob)) {
                player.displayClientMessage(Component.translatable(
                        "message.pokecraft.vengeance.untouchable", mob.getDisplayName()), true);
                return;
            }
            PacketDistributor.sendToPlayer(player, ownPayload(mob, false));
            return;
        } else if (MobOrderManager.isAlly(player.getUUID(), looked)) {
            // Mascota vanilla del jugador u otro aliado suyo: no es un objetivo ni tiene rueda propia.
            return;
        }
        PacketDistributor.sendToPlayer(player, new WheelOpenPayload(looked.getId(), WheelOpenPayload.KIND_OTHER, 0, false,
                false, ItemStack.EMPTY, ItemStack.EMPTY, Component.empty(), 0, 0));
    }

    /** Datos de la rueda de un aliado propio: modo, PVP/PVE y estado de la poción (ítem, duración y cooldown). */
    private static WheelOpenPayload ownPayload(Mob mob, boolean refresh) {
        MobLevelData data = MobLevelManager.readLive(mob);
        int duration = MobLevelManager.potionDuration(data);
        boolean usable = duration > 0 && !data.potion.isEmpty();
        return new WheelOpenPayload(mob.getId(), WheelOpenPayload.KIND_OWN, MobOrderManager.getOrder(mob).ordinal(),
                MobOrderManager.isPvp(mob), refresh,
                usable ? data.potion.copy() : ItemStack.EMPTY,
                new ItemStack(CapturedBall.resolve(mob.getPersistentData())),
                usable ? MobLevelManager.effectsText(data) : Component.empty(),
                usable ? duration : 0,
                usable ? MobLevelManager.potionCooldownLeft(mob) : 0);
    }

    /** El jugador soltó el clic derecho sobre una opción de la rueda (o la cerró sin elegir). */
    public static void select(ServerPlayer player, int entityId, int action) {
        if (!holdsStaff(player)) return;
        run(player, entityId, action);
        // Las opciones W/S dejan la rueda abierta; con cualquier otra (o al cerrarla) el indicador vuelve a salir.
        if (action != ACTION_POTION && action != ACTION_TOGGLE_PVP) {
            LookIndicatorManager.rearm(player.getUUID());
        }
    }

    private static void run(ServerPlayer player, int entityId, int action) {
        if (action == ACTION_CLOSE) return;

        // "Cancelar" es global y no necesita el mob apuntado.
        if (action == ACTION_CANCEL) {
            DirectAttackManager.cancelDirectAttack(player);
            return;
        }

        Entity entity = player.serverLevel().getEntity(entityId);
        double maxDistance = StaffEnchants.reach(player) + DISTANCE_MARGIN;
        if (!(entity instanceof LivingEntity target) || !target.isAlive()
                || target.distanceToSqr(player) > maxDistance * maxDistance) return;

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
            mob.level().playSound(null, mob.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(),
                    SoundSource.PLAYERS, 0.8f, 1.2f);
        } else if (action == ACTION_TOGGLE_PVP) {
            boolean pvp = MobOrderManager.togglePvp(mob);
            mob.level().playSound(null, mob.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(),
                    SoundSource.PLAYERS, 0.8f, pvp ? 0.8f : 1.4f);
            // La rueda sigue abierta (tecla S): se le manda el estado nuevo.
            PacketDistributor.sendToPlayer(player, ownPayload(mob, true));
        } else if (action == ACTION_POTION) {
            PotionActivation.forMob(player, mob);
            // La rueda sigue abierta (tecla W): se le manda el cooldown nuevo.
            PacketDistributor.sendToPlayer(player, ownPayload(mob, true));
        } else if (action == ACTION_RETRIEVE) {
            MobRetrieval.retrieve(player, mob);
        }
    }
}
