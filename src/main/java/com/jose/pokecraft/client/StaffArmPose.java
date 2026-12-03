package com.jose.pokecraft.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.neoforge.client.IArmPoseTransformer;
import net.neoforged.fml.common.asm.enumextension.EnumProxy;

/**
 * Pose de brazo propia para el Bastón de Entrenamiento (la que ven los demás jugadores y tú en tercera persona).
 *
 * Minecraft no deja crear poses nuevas con código normal: ArmPose es un enum. NeoForge permite "extender" un enum
 * desde el archivo META-INF/enumextensions.json (ver ese archivo), que apunta a la constante POSE_PARAMS de esta clase.
 * Por eso esta clase debe vivir aparte y no cargar nada del juego al arrancar.
 *
 * El valor real de la pose se obtiene con POSE_PARAMS.getValue() (lo usa TrainingStaffClientExtensions.getArmPose).
 */
public final class StaffArmPose {
    /** Inclinación del brazo hacia adelante respecto a la vertical del jugador, en grados. */
    public static final float ARM_FORWARD_DEGREES = 45f;

    /**
     * Parámetros del constructor ArmPose(boolean twoHanded, IArmPoseTransformer).
     * false = una sola mano. El transformador pone el brazo a ARM_FORWARD_DEGREES.
     */
    public static final EnumProxy<HumanoidModel.ArmPose> POSE_PARAMS = new EnumProxy<>(
            HumanoidModel.ArmPose.class, false, (IArmPoseTransformer) StaffArmPose::apply);

    /**
     * En el modelo del jugador, xRot negativo = brazo hacia adelante. Vanilla (ITEM) usa "xRot*0.5 - 18°".
     * Aquí se conserva el balanceo al caminar (xRot*0.5) pero la base es ARM_FORWARD_DEGREES.
     */
    private static void apply(HumanoidModel<?> model, net.minecraft.world.entity.LivingEntity entity, HumanoidArm arm) {
        var part = arm == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        part.xRot = part.xRot * 0.5F - (float) Math.toRadians(ARM_FORWARD_DEGREES);
    }

    private StaffArmPose() {}
}
