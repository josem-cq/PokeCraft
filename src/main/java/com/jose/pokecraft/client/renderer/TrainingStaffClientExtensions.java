package com.jose.pokecraft.client.renderer;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

/** Conecta el Bastón de Entrenamiento con su renderer propio (solo cliente). */
public class TrainingStaffClientExtensions implements IClientItemExtensions {
    private TrainingStaffRenderer renderer;

    @Override
    public BlockEntityWithoutLevelRenderer getCustomRenderer() {
        if (renderer == null) renderer = new TrainingStaffRenderer();
        return renderer;
    }
}
