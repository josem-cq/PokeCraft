package com.jose.pokecraft.client.renderer;

import com.jose.pokecraft.client.StaffArmPose;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/**
 * Conecta un ítem con su renderer propio y su pose de brazo (solo cliente).
 *
 * Un ítem declara "mis extensiones de cliente son éstas" en su método initializeClient (ver TrainingStaffItem y
 * TrainingStaffPreviewItem). Cuando el juego va a dibujar el ítem y su modelo es "builtin/entity", le pregunta a
 * esta clase quién lo dibuja: getCustomRenderer() devuelve TrainingStaffRenderer.
 *
 * Se crea el renderer la PRIMERA vez que se necesita (no en el constructor) porque el renderer usa Minecraft.getInstance(),
 * que todavía no está listo cuando se crean los ítems al arrancar el juego.
 */
public class TrainingStaffClientExtensions implements IClientItemExtensions {
    private TrainingStaffRenderer renderer;

    @Override
    public BlockEntityWithoutLevelRenderer getCustomRenderer() {
        if (renderer == null) renderer = new TrainingStaffRenderer();
        return renderer;
    }

    /**
     * Pose del brazo que sostiene el bastón: 45° hacia adelante (ver StaffArmPose).
     * Se devuelve null mientras el jugador usa el ítem (clic derecho mantenido), para no cambiar esa animación.
     */
    @Override
    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        if (entity.isUsingItem() && entity.getUsedItemHand() == hand) return null;
        return StaffArmPose.POSE_PARAMS.getValue();
    }
}
