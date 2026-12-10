package com.jose.pokecraft.client;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * Descripción de los encantamientos del mod en el tooltip del libro encantado. Usa la misma convención de claves que
 * el mod Enchantment Descriptions ("enchantment.modid.nombre.desc"), así que ese mod la muestra por su cuenta; si
 * está instalado este manejador no añade nada para no duplicarla.
 */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID, value = Dist.CLIENT)
public final class EnchantTooltipClient {
    private EnchantTooltipClient() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        if (ModList.get().isLoaded("enchdesc")) return;
        ItemEnchantments stored = event.getItemStack().get(DataComponents.STORED_ENCHANTMENTS);
        if (stored == null || stored.isEmpty()) return;
        for (Holder<Enchantment> holder : stored.keySet()) {
            var key = holder.unwrapKey();
            if (key.isEmpty() || !PokeCraftMod.MOD_ID.equals(key.get().location().getNamespace())) continue;
            String descKey = "enchantment." + PokeCraftMod.MOD_ID + "." + key.get().location().getPath() + ".desc";
            event.getToolTip().add(Component.translatable(descKey).withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
