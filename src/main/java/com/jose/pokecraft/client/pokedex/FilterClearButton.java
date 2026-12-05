package com.jose.pokecraft.client.pokedex;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Botón cuadrado "limpiar filtros": un embudo con una X roja (dibujado con rectángulos, sin textura). */
final class FilterClearButton extends Button {

    static final int SIZE = 16;

    FilterClearButton(int x, int y, Runnable onClear) {
        super(x, y, SIZE, SIZE, Component.translatable("pokecraft.pokedex.filter.clear"), b -> onClear.run(), DEFAULT_NARRATION);
        setTooltip(Tooltip.create(Component.translatable("pokecraft.pokedex.filter.clear")));
    }

    /** El botón no lleva texto: se dibuja el icono en su lugar. */
    @Override
    public void renderString(GuiGraphics g, Font font, int color) {
        int x = getX();
        int y = getY();
        int funnel = active ? 0xFFFFFFFF : 0xFFA0A0A0;

        // Embudo: parte ancha arriba y tallo estrecho abajo.
        g.fill(x + 2, y + 3, x + 11, y + 4, funnel);
        g.fill(x + 3, y + 4, x + 10, y + 5, funnel);
        g.fill(x + 4, y + 5, x + 9, y + 6, funnel);
        g.fill(x + 5, y + 6, x + 8, y + 12, funnel);

        // X roja abajo a la derecha.
        for (int i = 0; i < 5; i++) {
            g.fill(x + 9 + i, y + 9 + i, x + 10 + i, y + 10 + i, 0xFFFF5555);
            g.fill(x + 13 - i, y + 9 + i, x + 14 - i, y + 10 + i, 0xFFFF5555);
        }
    }
}
