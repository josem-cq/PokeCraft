package com.jose.pokecraft.ai;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Rayo de apuntado de un jugador para las acciones del bastón (indicador, rueda, ataque directo, poción).
 *
 * Por defecto es el vanilla: ojos + vector de mirada. Si el cliente ha enviado hace poco su rayo real
 * ({@link com.jose.pokecraft.network.AimRayPayload}) se usa ese, que es el que el jugador ve en pantalla cuando la
 * cámara va desacoplada del jugador (p. ej. Shoulder Surfing). Nunca se confía a ciegas en el cliente:
 * el rayo se normaliza, caduca a los pocos ticks y su origen se acerca al plano de los ojos del jugador, rechazándose
 * si queda lejos de él (así no se puede "mirar desde" otro sitio).
 */
public final class AimRay {
    /** Rayo resuelto: origen y dirección unitaria. */
    public record Aim(Vec3 origin, Vec3 direction) {}

    private record Stored(Vec3 origin, Vec3 direction, long tick) {}

    /** Ticks que sigue siendo válido un rayo recibido (el cliente lo reenvía con mucha más frecuencia). */
    private static final long MAX_AGE_TICKS = 10;
    /** Distancia máxima cámara -> ojos aceptada al recibirlo (la cámara de tercera persona queda a pocos bloques). */
    private static final double MAX_ORIGIN_DISTANCE = 16.0D;
    /** Una vez llevado al plano de los ojos, distancia lateral máxima a los ojos (desplazamiento de hombro). */
    private static final double MAX_SIDE_OFFSET = 4.0D;

    /** Jugador -> último rayo recibido (solo hilo del servidor). */
    private static final Map<UUID, Stored> RAYS = new HashMap<>();

    private AimRay() {}

    /** Guarda el rayo enviado por el cliente si es razonable; si no, lo descarta. */
    public static void update(ServerPlayer player, double ox, double oy, double oz, float dx, float dy, float dz) {
        if (!Double.isFinite(ox) || !Double.isFinite(oy) || !Double.isFinite(oz)
                || !Float.isFinite(dx) || !Float.isFinite(dy) || !Float.isFinite(dz)) {
            RAYS.remove(player.getUUID());
            return;
        }
        Vec3 dir = new Vec3(dx, dy, dz);
        double length = dir.length();
        Vec3 origin = new Vec3(ox, oy, oz);
        if (length < 0.5D || length > 2.0D || origin.distanceToSqr(player.getEyePosition()) > MAX_ORIGIN_DISTANCE * MAX_ORIGIN_DISTANCE) {
            RAYS.remove(player.getUUID());
            return;
        }
        RAYS.put(player.getUUID(), new Stored(origin, dir.scale(1.0D / length), player.level().getGameTime()));
    }

    /** Rayo de apuntado actual del jugador (el enviado por su cliente, o el vanilla si no hay uno válido). */
    public static Aim of(ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Stored stored = RAYS.get(player.getUUID());
        if (stored != null && player.level().getGameTime() - stored.tick() <= MAX_AGE_TICKS) {
            // Se lleva el origen al plano de los ojos: lo que quede entre la cámara y el jugador (muros, su propia
            // cabeza...) no cuenta, igual que en la mira de la cámara.
            double along = stored.direction().dot(eye.subtract(stored.origin()));
            Vec3 origin = along > 0.0D ? stored.origin().add(stored.direction().scale(along)) : stored.origin();
            if (origin.distanceToSqr(eye) <= MAX_SIDE_OFFSET * MAX_SIDE_OFFSET) {
                return new Aim(origin, stored.direction());
            }
        }
        return new Aim(eye, player.getViewVector(1.0F));
    }

    public static void forget(UUID playerId) {
        RAYS.remove(playerId);
    }
}
