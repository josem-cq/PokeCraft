package com.jose.pokecraft.event;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.client.hud.ModeStatusOverlay;
import com.jose.pokecraft.client.renderer.MobJarRenderer;
import com.jose.pokecraft.client.renderer.TrainingStaffClientExtensions;
import com.jose.pokecraft.client.renderer.TrainingStaffRenderer;
import com.jose.pokecraft.client.screen.TrainingTableScreen;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

// Sin "bus": NeoForge detecta solo que estos eventos son del bus de mod (el parámetro está obsoleto en 1.21.1).
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID, value = Dist.CLIENT)
public class ClientModEvents {

    @SubscribeEvent
    public static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(PokeCraftMod.MOB_JAR_BE.get(), MobJarRenderer::new);
    }

    /** Capa de HUD del indicador de dos líneas (modo + estado PVP/PVE) de los aliados. */
    @SubscribeEvent
    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "mode_status"),
                ModeStatusOverlay::render);
    }

    /** Modelos sueltos del Bastón de Entrenamiento (cuerpos, pokebola y orbe) que dibuja su renderer. */
    @SubscribeEvent
    public static void registerAdditionalModels(ModelEvent.RegisterAdditional event) {
        TrainingStaffRenderer.registerModels(event);
    }

    /** Renderer propio (pokebola flotante animada) y pose de brazo del Bastón de Entrenamiento. */
    @SubscribeEvent
    public static void registerClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new TrainingStaffClientExtensions(), PokeCraftMod.TRAINING_STAFF.get());
    }

    /** Pantalla de la Mesa de Entrenamiento. */
    @SubscribeEvent
    public static void registerMenuScreens(RegisterMenuScreensEvent event) {
        event.register(PokeCraftMod.TRAINING_TABLE_MENU.get(), TrainingTableScreen::new);
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ItemBlockRenderTypes.setRenderLayer(PokeCraftMod.MOB_JAR_BLOCK.get(), RenderType.translucent());
        });
    }
}