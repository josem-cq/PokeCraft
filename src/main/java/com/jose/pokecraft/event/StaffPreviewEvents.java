package com.jose.pokecraft.event;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.client.renderer.TrainingStaffRenderer;
import com.jose.pokecraft.item.TrainingStaffPreviewItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Registra un ítem de vista previa por cada variante del bastón (training_staff_preview_1..N) y los añade a la
 * pestaña creativa de Pokecraft. Es temporal: sirve para ver todos los diseños en una sola build. Para quitarlo,
 * borra esta clase, TrainingStaffPreviewItem, los models/item/training_staff_preview_*.json y las dos claves de idioma.
 * Va en el bus del mod y sin restricción de lado, porque los ítems deben existir también en el servidor.
 */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public class StaffPreviewEvents {

    private static final List<Item> PREVIEW_ITEMS = new ArrayList<>();

    @SubscribeEvent
    public static void registerPreviewItems(RegisterEvent event) {
        event.register(Registries.ITEM, helper -> {
            for (int v = 1; v <= TrainingStaffRenderer.VARIANT_COUNT; v++) {
                Item item = new TrainingStaffPreviewItem(new Item.Properties().stacksTo(1), v);
                PREVIEW_ITEMS.add(item);
                helper.register(ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "training_staff_preview_" + v), item);
            }
        });
    }

    @SubscribeEvent
    public static void addToCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (!event.getTabKey().equals(PokeCraftMod.POKECRAFT_TAB.getKey())) return;
        for (Item item : PREVIEW_ITEMS) event.accept(item);
    }
}
