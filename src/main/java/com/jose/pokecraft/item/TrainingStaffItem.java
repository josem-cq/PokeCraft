package com.jose.pokecraft.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

import java.util.List;
import java.util.function.Consumer;

/**
 * Bastón de Entrenamiento: sustituye al palo vanilla como herramienta de órdenes del mod (cambio de modo, PVP/PVE,
 * ataque directo, cancelar, todos quietos e indicador de mirada). La lógica vive en los eventos y gestores que antes
 * miraban el palo (ModEventHandlers, ClientForgeEvents, ModNetwork, LookIndicatorManager); este ítem solo es la
 * herramienta que comprueban y su guía de controles.
 */
public class TrainingStaffItem extends Item {
    public TrainingStaffItem(Properties properties) {
        super(properties);
    }

    /** Renderer propio (pokebola flotante animada). Solo se ejecuta en el cliente. */
    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new com.jose.pokecraft.client.renderer.TrainingStaffClientExtensions());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.pokecraft.training_staff.title").withStyle(ChatFormatting.GOLD));
        for (int i = 1; i <= 7; i++) {
            tooltip.add(Component.translatable("tooltip.pokecraft.training_staff." + i).withStyle(ChatFormatting.GRAY));
        }
    }
}
