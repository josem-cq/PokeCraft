package com.jose.pokecraft.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** Micro Circuito Integrado de Bolsillo: componente de las Poké Balls y del ítem para devolver un aliado a salvaje. */
public class PocketMicrocircuitItem extends Item {
    public PocketMicrocircuitItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.pokecraft.pocket_microcircuit").withStyle(ChatFormatting.GRAY));
    }
}
