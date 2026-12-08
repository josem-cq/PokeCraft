package com.jose.pokecraft.client.wheel;

import com.jose.pokecraft.PokeCraftMod;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;

/**
 * Icono "fantasma" en gris de un ítem, igual que el de los slots vacíos de la mesa de entrenamiento: lee las texturas
 * reales del ítem, las pasa a escala de grises (conservando la transparencia) y las apila en una sola textura.
 */
final class WheelGhost {
    private WheelGhost() {}

    /**
     * Registra una textura con ese nombre y devuelve su id, o null si no se pudo generar (el hueco queda sin icono).
     * Quien la pide debe liberarla con {@code getTextureManager().release(id)} al cerrar la pantalla.
     *
     * @param sources texturas de ítem, de abajo a arriba (p. ej. {@code item/potion_overlay}, {@code item/potion})
     */
    @Nullable
    static ResourceLocation build(Minecraft minecraft, String key, List<ResourceLocation> sources) {
        NativeImage out = null;
        try {
            for (ResourceLocation id : sources) {
                Optional<Resource> resource = minecraft.getResourceManager().getResource(id.withPrefix("textures/").withSuffix(".png"));
                if (resource.isEmpty()) continue;
                try (InputStream in = resource.get().open(); NativeImage layer = NativeImage.read(in)) {
                    if (out == null) out = new NativeImage(layer.getWidth(), layer.getHeight(), true);
                    if (layer.getWidth() != out.getWidth() || layer.getHeight() != out.getHeight()) continue;
                    for (int py = 0; py < layer.getHeight(); py++) {
                        for (int px = 0; px < layer.getWidth(); px++) {
                            int pixel = layer.getPixelRGBA(px, py); // ABGR
                            int alpha = (pixel >>> 24) & 0xFF;
                            if (alpha == 0) continue;
                            int r = pixel & 0xFF;
                            int gr = (pixel >> 8) & 0xFF;
                            int b = (pixel >> 16) & 0xFF;
                            int luma = (int) (0.299D * r + 0.587D * gr + 0.114D * b);
                            int gray = 60 + luma * 150 / 255; // gris medio: se ve "apagado"
                            out.setPixelRGBA(px, py, (alpha << 24) | (gray << 16) | (gray << 8) | gray);
                        }
                    }
                }
            }
            if (out == null) return null;
            ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "gui/ghost/" + key);
            minecraft.getTextureManager().register(texture, new DynamicTexture(out));
            out = null; // ahora es de la textura
            return texture;
        } catch (IOException | RuntimeException e) {
            return null; // sin icono: nunca debe romper la pantalla
        } finally {
            if (out != null) out.close();
        }
    }
}
