package com.jose.pokecraft.client.wheel;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Iconos de la rueda de órdenes: píxel art de 16x16 dibujado con rectángulos (sin texturas), como el embudo de la
 * PokéDex. Cada fila es una cadena de 16 caracteres: '.' = transparente, el resto indexa {@link #colorOf}.
 */
public final class WheelIcons {
    public static final int FOLLOW = 0;
    public static final int STAY = 1;
    public static final int PROTECT = 2;
    public static final int ATTACK = 3;
    public static final int FREE = 4;
    public static final int RETRIEVE = 5;
    public static final int DIRECT = 6;
    public static final int CANCEL = 7;
    public static final int POTION = 8;
    public static final int SWAP = 9;

    private static final int SIZE = 16;

    private static final String[][] BITMAPS = {
        { // FOLLOW
            "................",
            "................",
            "................",
            "................",
            ".........G......",
            ".........GG.....",
            ".GGGG....GGGG...",
            ".GGGGGGGGGGGGG..",
            ".GGGGGGGGGGGGG..",
            ".GGGG....GGGG...",
            ".........GG.....",
            ".........G......",
            "................",
            "................",
            "................",
            "................",
        },
        { // STAY
            "................",
            "................",
            "................",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "...YYYY..YYYY...",
            "................",
            "................",
            "................",
        },
        { // PROTECT
            "................",
            "................",
            "..WWWWWWWWWWW...",
            "..WWBBBBBBBBW...",
            "..WWBBBBBBBBW...",
            "..WWBBBWWBBBW...",
            "..WWBWWWWWWBW...",
            "..WWBWWWWWWBW...",
            "...WWBBWWBBWW...",
            "....WWBWWBWW....",
            ".....WBBBBW.....",
            ".....WWBBWW.....",
            "......WWWW......",
            ".......WW.......",
            "................",
            "................",
        },
        { // ATTACK
            "................",
            ".............W..",
            "............WWW.",
            "...........WWW..",
            "..........WWW...",
            ".........WWW....",
            "........WWW.....",
            ".......WWW......",
            "....OOWWW.......",
            "...O.OOW........",
            "....O.OO........",
            ".....DDOO.......",
            "....DDO.OO......",
            "...DD..O........",
            "..DD............",
            "................",
        },
        { // FREE
            "................",
            "................",
            "........G.......",
            ".......GG.......",
            "......G.GG......",
            ".....G..G.G.....",
            "....G...G..G....",
            ".......WW.......",
            "..GGGGGWW.GGGGG.",
            "....G......G....",
            ".....G..G.G.....",
            "......G.GG......",
            "........G.......",
            "........G.......",
            "........G.......",
            "................",
        },
        { // RETRIEVE
            "................",
            "................",
            ".....RRRRRR.....",
            "...RRRRRRRRRR...",
            "...RRRRRRRRRR...",
            "..RRRRRRRRRRRR..",
            "..RRRRKKKKRRRR..",
            ".KKKKKKWWKKKKKK.",
            ".KKKKKKWWKKKKKK.",
            "..WWWWKKKKWWWW..",
            "..WWWWWWWWWWWW..",
            "...WWWWWWWWWW...",
            "...WWWWWWWWWW...",
            ".....WWWWWW.....",
            "................",
            "................",
        },
        { // DIRECT
            "................",
            "........R.......",
            "......RRRR......",
            "....RRR.RRRR....",
            "...RR...R..RR...",
            "...R....R...R...",
            "..RR........RR..",
            "..R....RR....R..",
            ".RRRRR.RR..RRRRR",
            "..RR........RR..",
            "...R........R...",
            "...RR...R..RR...",
            "....RRR.RRRR....",
            "......RRRR......",
            "........R.......",
            "........R.......",
        },
        { // CANCEL
            "................",
            "......RRRR......",
            "....RRR..RRR....",
            "...RR......RR...",
            "..RR........RR..",
            "..R..R....R..R..",
            ".RR...R..R...RR.",
            ".R.....RR.....R.",
            ".R.....RR.....R.",
            ".RR...R..R...RR.",
            "..R..R....R..R..",
            "..RR........RR..",
            "...RR......RR...",
            "....RRR..RRR....",
            "......RRRR......",
            "................",
        },
        { // POTION
            "................",
            ".....YYYYYY.....",
            "......WWWW......",
            "......WWWW......",
            "......WWWW......",
            ".....WWWWWW.....",
            ".....WKKKKW.....",
            ".....WKKKKW.....",
            "....WWKKKKWW....",
            "....WPPPPPPW....",
            "...WWPPPPPPWW...",
            "...WPPPPPPPPW...",
            "...WPPPPPPPPW...",
            "..WWWWWWWWWWWW..",
            "................",
            "................",
        },
        { // SWAP
            "................",
            "................",
            "................",
            "..........B.....",
            "...........B....",
            "..BBBBBBBBBBB...",
            "...........B....",
            "..........B.....",
            "................",
            ".....O..........",
            "....O...........",
            "...OOOOOOOOOOO..",
            "....O...........",
            ".....O..........",
            "................",
            "................",
        },
    };

    private WheelIcons() {}

    private static int colorOf(char c) {
        return switch (c) {
            case 'W' -> 0xFFFFFFFF;
            case 'G' -> 0xFF6FE06F;
            case 'R' -> 0xFFFF5555;
            case 'Y' -> 0xFFFFD84A;
            case 'B' -> 0xFF6FB4FF;
            case 'O' -> 0xFFFF9F43;
            case 'S' -> 0xFFB0B0B0;
            case 'D' -> 0xFF707070;
            case 'P' -> 0xFFC77DFF;
            default -> 0xFF3C3C3C; // 'K'
        };
    }

    /**
     * Dibuja el icono centrado en (cx, cy) con un tamaño de {@code pixel} píxeles de pantalla por píxel del icono.
     * {@code dim} (0..1) lo oscurece mezclándolo con negro.
     */
    public static void draw(GuiGraphics g, int icon, int cx, int cy, int pixel, float dim) {
        String[] rows = BITMAPS[icon];
        int x0 = cx - SIZE * pixel / 2;
        int y0 = cy - SIZE * pixel / 2;
        for (int y = 0; y < SIZE; y++) {
            String row = rows[y];
            for (int x = 0; x < SIZE; x++) {
                char c = row.charAt(x);
                if (c == '.') continue;
                int argb = colorOf(c);
                if (dim > 0.0F) {
                    int r = (int) ((argb >> 16 & 0xFF) * (1.0F - dim));
                    int gr = (int) ((argb >> 8 & 0xFF) * (1.0F - dim));
                    int b = (int) ((argb & 0xFF) * (1.0F - dim));
                    argb = 0xFF000000 | r << 16 | gr << 8 | b;
                }
                g.fill(x0 + x * pixel, y0 + y * pixel, x0 + (x + 1) * pixel, y0 + (y + 1) * pixel, argb);
            }
        }
    }
}
