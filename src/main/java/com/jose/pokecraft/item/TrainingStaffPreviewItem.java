package com.jose.pokecraft.item;

import com.jose.pokecraft.client.renderer.TrainingStaffClientExtensions;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

import java.util.List;
import java.util.function.Consumer;

/**
 * Ítem SOLO de vista previa: muestra una variante fija (1..16) del diseño del Bastón de Entrenamiento para poder
 * compararlas todas en el inventario. No da órdenes ni hace nada; el bastón real es TrainingStaffItem.
 * Se puede borrar junto con StaffPreviewEvents cuando se elija el diseño definitivo.
 */
public class TrainingStaffPreviewItem extends Item {
    private final int variant;

    public TrainingStaffPreviewItem(Properties properties, int variant) {
        super(properties);
        this.variant = variant;
    }

    public int getVariant() {
        return variant;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.pokecraft.training_staff_preview", variant);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.pokecraft.training_staff_preview").withStyle(ChatFormatting.GRAY));
    }

    /** Mismo renderer animado que el bastón real (solo cliente). */
    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new TrainingStaffClientExtensions());
    }
}
