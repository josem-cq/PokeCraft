package com.jose.pokecraft.client.renderer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;

/**
 * Render types propios para el núcleo de energía del bastón (misma técnica que usa Iron's Spellbooks en su
 * bastón de Pyrium).
 *
 * Por qué una clase que EXTIENDE RenderType: los estados (shader, culling, transparencia...) son miembros
 * "protected static" de RenderStateShard/RenderType y solo se pueden usar desde una subclase.
 *
 * Usa el shader de energía (RENDERTYPE_ENERGY_SWIRL_SHADER): no sombrea las caras según su orientación,
 * así que todas se ven con el mismo tono desde cualquier ángulo. Respeta el alfa de la textura (cubo exterior de
 * cristal) y escribe profundidad (estado por defecto), por lo que se ordena bien respecto a la pokebola.
 */
public class StaffRenderTypes extends RenderType {
    private StaffRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize,
                             boolean affectsCrumbling, boolean sortOnUpload, Runnable setup, Runnable clear) {
        super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setup, clear);
    }

    private static final Function<ResourceLocation, RenderType> ENERGY_TRANSLUCENT = Util.memoize(tex -> create(
            "pokecraft_energy_translucent", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_ENERGY_SWIRL_SHADER)
                    .setTextureState(new RenderStateShard.TextureStateShard(tex, false, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setCullState(CULL)
                    .setLightmapState(LIGHTMAP)
                    .setOverlayState(OVERLAY)
                    .createCompositeState(false)));

    public static RenderType energyTranslucent(ResourceLocation texture) { return ENERGY_TRANSLUCENT.apply(texture); }
}
