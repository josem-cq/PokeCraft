package com.jose.pokecraft.client.wheel;

import com.jose.pokecraft.PokeCraftMod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * Texturas (16x16) de los iconos de la rueda que no son un ítem. Los huecos con ítem (escudo, arma del mob, bola,
 * poción) dibujan el ítem y solo usan estas texturas como respaldo.
 */
public final class WheelIcons {
    public static final ResourceLocation FOLLOW = texture("follow");
    public static final ResourceLocation STAY = texture("stay");
    public static final ResourceLocation FREE = texture("free");
    /** Respaldo de "Atacar" cuando el mob no lleva ningún arma en la mano principal. */
    public static final ResourceLocation ATTACK = texture("attack");
    public static final ResourceLocation DIRECT_ATTACK = texture("direct_attack");
    public static final ResourceLocation CANCEL = texture("cancel");
    public static final ResourceLocation PVP_SWAP = texture("pvp_swap");
    /** Frasco vacío: el slot de poción sin poción. */
    public static final ResourceLocation POTION_EMPTY = texture("potion_empty");

    private WheelIcons() {}

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "textures/gui/wheel/" + name + ".png");
    }

    /** Dibuja la textura centrada en (cx, cy) a {@code size} x {@code size} píxeles; {@code dim} (0..1) la oscurece. */
    public static void draw(GuiGraphics g, ResourceLocation texture, int cx, int cy, int size, float dim) {
        float shade = 1.0F - dim;
        g.setColor(shade, shade, shade, 1.0F);
        g.blit(texture, cx - size / 2, cy - size / 2, size, size, 0.0F, 0.0F, 16, 16, 16, 16);
        g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }
}
