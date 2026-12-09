package com.jose.pokecraft.ai;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Indicador de modo al apuntar con el bastón (mano principal) a un aliado propio.
 *
 * Se resuelve en el SERVIDOR porque el modo vive en el NBT persistente del mob, que no se sincroniza al cliente.
 * Muestra el modo y, debajo, el estado PVP/PVE (dos líneas independientes, ver {@link MobStatusDisplay}) como un
 * PULSO único: solo cuando la mirada pasa a posarse sobre una entidad distinta de la anterior. Mantener la mirada
 * fija no lo repite; apartarla (a otra entidad, al vacío, o guardar el bastón) reinicia el estado, así que volver a
 * mirar al mismo mob lo muestra otra vez.
 */
public final class LookIndicatorManager {
    /** Alcance de la mirada, en bloques. */
    public static final double LOOK_RANGE = 80.0D;
    private static final int CHECK_INTERVAL_TICKS = 2;

    /** Jugador -> última entidad aliada sobre la que se mostró el indicador (solo hilo del servidor). */
    private static final Map<UUID, UUID> LAST_LOOKED = new HashMap<>();

    private LookIndicatorManager() {}

    public static void tick(ServerPlayer player) {
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) return;

        Mob looked = player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get()) ? findLookedAlly(player) : null;
        UUID lookedId = looked == null ? null : looked.getUUID();

        // put() devuelve la entidad anterior; remove() también. Si no hay aliado enfocado se olvida el estado.
        UUID previous = lookedId == null
                ? LAST_LOOKED.remove(player.getUUID())
                : LAST_LOOKED.put(player.getUUID(), lookedId);

        if (looked != null && !lookedId.equals(previous)) {
            MobStatusDisplay.showLook(player, looked);
        }
    }

    /** Hace que el indicador vuelva a salir (si sigue apuntando a un aliado) tras cerrarse la rueda. */
    public static void rearm(UUID playerId) {
        LAST_LOOKED.remove(playerId);
    }

    public static void forget(UUID playerId) {
        LAST_LOOKED.remove(playerId);
        AimRay.forget(playerId);
    }

    /**
     * Entidad a la que apunta el jugador (la más cercana en su línea de mirada, sin atravesar bloques); solo se
     * devuelve si es un aliado capturado de este jugador. Que otra criatura se interponga tapa al aliado.
     */
    public static Mob findLookedAlly(ServerPlayer player) {
        if (findLookedEntity(player) instanceof Mob mob
                && MobOrderManager.isFriendly(mob)
                && player.getUUID().equals(MobOrderManager.getOwnerId(mob))) {
            return mob;
        }
        return null;
    }

    /**
     * La entidad viva más cercana en la línea de mira (ver {@link AimRay}), hasta el alcance del bastón
     * ({@link StaffEnchants#reach}), sin atravesar bloques. Con Resonancia II los aliados propios (que brillan) también
     * se alcanzan a través de bloques hasta {@link StaffEnchants#RESONANCE_RANGE}. Un mob en el aire tiene el triple
     * de tolerancia de puntería.
     */
    public static LivingEntity findLookedEntity(ServerPlayer player) {
        AimRay.Aim aim = AimRay.of(player);
        Vec3 eye = aim.origin();
        Vec3 look = aim.direction();
        double reach = StaffEnchants.reach(player);
        Vec3 end = eye.add(look.scale(reach));

        double limitSqr = reach * reach;
        HitResult blockHit = player.level().clip(
                new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (blockHit.getType() != HitResult.Type.MISS) {
            limitSqr = blockHit.getLocation().distanceToSqr(eye);
        }

        AABB search = new AABB(eye, end).inflate(1.0D);
        LivingEntity nearest = null;
        double nearestSqr = limitSqr;
        for (LivingEntity candidate : player.level().getEntitiesOfClass(LivingEntity.class, search,
                e -> e != player && e.isAlive() && !e.isSpectator() && e.isPickable())) {
            double distSqr = hitDistanceSqr(candidate, eye, end);
            if (distSqr >= 0.0D && distSqr <= nearestSqr) {
                nearest = candidate;
                nearestSqr = distSqr;
            }
        }

        // Resonancia II: aliados propios a través de bloques (solo ganan si están más cerca que lo visible).
        if (StaffEnchants.pierces(player)) {
            double range = StaffEnchants.RESONANCE_RANGE;
            Vec3 farEnd = eye.add(look.scale(range));
            double bestSqr = nearest == null ? range * range : Math.min(nearestSqr, range * range);
            boolean found = false;
            for (Mob ally : player.level().getEntitiesOfClass(Mob.class, new AABB(eye, farEnd).inflate(2.0D),
                    m -> m.isAlive() && !m.isSpectator() && MobOrderManager.isFriendly(m)
                            && player.getUUID().equals(MobOrderManager.getOwnerId(m)))) {
                double distSqr = hitDistanceSqr(ally, eye, farEnd);
                if (distSqr >= 0.0D && distSqr < bestSqr) {
                    bestSqr = distSqr;
                    nearest = ally;
                    found = true;
                }
            }
            if (!found && nearest == null) return null;
        }

        return nearest;
    }

    /** Distancia² del ojo al punto de impacto del rayo en la caja (con tolerancia), o -1 si no impacta. */
    private static double hitDistanceSqr(LivingEntity candidate, Vec3 eye, Vec3 end) {
        AABB box = candidate.getBoundingBox().inflate(0.1D * StaffEnchants.aimToleranceFactor(candidate));
        if (box.contains(eye)) return 0.0D;
        Optional<Vec3> hit = box.clip(eye, end);
        return hit.isPresent() ? eye.distanceToSqr(hit.get()) : -1.0D;
    }
}
