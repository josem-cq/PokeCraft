package com.jose.pokecraft.client;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.network.AimRayPayload;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.lang.reflect.Method;

/**
 * Envía al servidor el rayo con el que se apunta con el bastón, para que coincida con lo que se ve en pantalla.
 *
 * Con la cámara de tercera persona normal o desacoplada del jugador (Shoulder Surfing...) la mira está en el centro
 * de la pantalla y sale de la CÁMARA, no de los ojos ni de la rotación del jugador. En primera persona, en la vista
 * frontal (F5, la cámara mira hacia atrás) o con una mira que sigue la dirección del jugador, el rayo es el vanilla.
 * Sin ninguna dependencia de otros mods: lo único opcional es una consulta por reflexión a Shoulder Surfing para
 * saber si su mira es "dinámica" (sigue al jugador) y, si falla, se asume la mira estática.
 */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID, value = Dist.CLIENT)
public final class AimClient {
    private static final String SHOULDER_SURFING_ID = "shouldersurfing";
    private static final String SS_API = "com.github.exopandora.shouldersurfing.api.client.IShoulderSurfing";
    private static final String SS_CROSSHAIR_API = "com.github.exopandora.shouldersurfing.api.client.renderer.ICrosshairRenderer";

    /** Ticks máximos sin reenviar el rayo aunque no cambie (el servidor lo hace caducar a los 10). */
    private static final int HEARTBEAT_TICKS = 4;
    private static final double MIN_ORIGIN_CHANGE_SQR = 1.0E-4D;
    private static final double MIN_DIRECTION_CHANGE_SQR = 1.0E-6D;

    private static Vec3 lastOrigin;
    private static Vec3 lastDirection;
    private static int ticksSinceSent;

    private static Method ssGetInstance;
    private static Method ssGetCrosshairRenderer;
    private static Method ssIsCrosshairDynamic;
    private static boolean ssLookupDone;

    private AimClient() {}

    private static boolean holdsStaff(LocalPlayer player) {
        return player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())
                || player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get());
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.screen != null || !holdsStaff(player)) {
            lastOrigin = null;
            return;
        }
        ticksSinceSent++;
        send(mc, player, false);
    }

    /**
     * Envía el rayo ahora mismo (justo antes de una petición al servidor: abrir la rueda, ataque directo...), para
     * que el servidor no use uno de hace unos ticks.
     */
    public static void sendNow() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player != null) {
            send(mc, player, true);
        }
    }

    /** Rayo de apuntado actual: {origen, dirección unitaria}. */
    public static Vec3[] currentRay(Minecraft mc, LocalPlayer player) {
        Camera camera = mc.gameRenderer.getMainCamera();
        if (useCameraRay(mc, camera)) {
            return new Vec3[] {camera.getPosition(), new Vec3(camera.getLookVector())};
        }
        return new Vec3[] {player.getEyePosition(1.0F), player.getViewVector(1.0F)};
    }

    private static void send(Minecraft mc, LocalPlayer player, boolean force) {
        Vec3[] ray = currentRay(mc, player);
        Vec3 origin = ray[0];
        Vec3 direction = ray[1];

        boolean changed = lastOrigin == null
                || origin.distanceToSqr(lastOrigin) > MIN_ORIGIN_CHANGE_SQR
                || direction.distanceToSqr(lastDirection) > MIN_DIRECTION_CHANGE_SQR;
        if (!force && !changed && ticksSinceSent < HEARTBEAT_TICKS) return;

        lastOrigin = origin;
        lastDirection = direction;
        ticksSinceSent = 0;
        PacketDistributor.sendToServer(new AimRayPayload(origin.x, origin.y, origin.z,
                (float) direction.x, (float) direction.y, (float) direction.z));
    }

    /** La cámara es el origen de la mira en tercera persona "por la espalda" (la normal y la de Shoulder Surfing). */
    private static boolean useCameraRay(Minecraft mc, Camera camera) {
        CameraType type = mc.options.getCameraType();
        if (!camera.isInitialized() || type.isFirstPerson() || type.isMirrored()) return false;
        return !crosshairFollowsPlayer();
    }

    /**
     * Shoulder Surfing con la mira "dinámica": la mira se dibuja donde apunta el jugador (no en el centro), así que
     * el rayo es el del jugador. Cualquier fallo (otra versión, mod ausente) se interpreta como "no dinámica".
     */
    private static boolean crosshairFollowsPlayer() {
        if (!ssLookupDone) {
            ssLookupDone = true;
            if (ModList.get().isLoaded(SHOULDER_SURFING_ID)) {
                try {
                    Class<?> api = Class.forName(SS_API);
                    Class<?> crosshair = Class.forName(SS_CROSSHAIR_API);
                    ssGetInstance = api.getMethod("getInstance");
                    ssGetCrosshairRenderer = api.getMethod("getCrosshairRenderer");
                    ssIsCrosshairDynamic = crosshair.getMethod("isCrosshairDynamic");
                } catch (Throwable t) {
                    ssGetInstance = null;
                }
            }
        }
        if (ssGetInstance == null) return false;
        try {
            Object renderer = ssGetCrosshairRenderer.invoke(ssGetInstance.invoke(null));
            return Boolean.TRUE.equals(ssIsCrosshairDynamic.invoke(renderer));
        } catch (Throwable t) {
            ssGetInstance = null;
            return false;
        }
    }
}
