package com.jose.pokecraft.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Inhibidor de Vínculo: se usa con clic derecho sobre un aliado propio para devolverlo a estado salvaje. La
 * interacción la resuelve WildReleaseEvents (con las mismas reglas de prioridad que el resto de ítems sobre aliados).
 */
public class WildReleaseItem extends Item {
    public WildReleaseItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        for (int i = 1; i <= 4; i++) {
            tooltip.add(Component.translatable("tooltip.pokecraft.wild_release." + i).withStyle(ChatFormatting.GRAY));
        }
    }
}
