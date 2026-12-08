package com.jose.pokecraft.client.wheel;

import com.jose.pokecraft.PokeCraftMod;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Texturas (16x16) de los iconos de la rueda que no son un ítem. Los huecos con ítem (escudo, arma, bola, poción)
 * dibujan el ítem.
 */
public final class WheelIcons {
    public static final ResourceLocation FOLLOW = texture("follow");
    public static final ResourceLocation STAY = texture("stay");
    public static final ResourceLocation FREE = texture("free");
    public static final ResourceLocation DIRECT_ATTACK = texture("direct_attack");
    public static final ResourceLocation CANCEL = texture("cancel");
    public static final ResourceLocation PVP_SWAP = texture("pvp_swap");

    private WheelIcons() {}

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "textures/gui/wheel/" + name + ".png");
    }

    /** Dibuja la textura centrada en (cx, cy) a {@code size} x {@code size} píxeles; {@code dim} (0..1) la oscurece. */
    public static void draw(GuiGraphics g, ResourceLocation texture, int cx, int cy, int size, float dim) {
        draw(g, texture, cx, cy, size, dim, 1.0F);
    }

    /** Igual que {@link #draw(GuiGraphics, ResourceLocation, int, int, int, float)} con transparencia (0..1). */
    public static void draw(GuiGraphics g, ResourceLocation texture, int cx, int cy, int size, float dim, float alpha) {
        float shade = 1.0F - dim;
        RenderSystem.enableBlend();
        g.setColor(shade, shade, shade, alpha);
        g.blit(texture, cx - size / 2, cy - size / 2, size, size, 0.0F, 0.0F, 16, 16, 16, 16);
        g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
