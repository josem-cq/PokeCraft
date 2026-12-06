package com.jose.pokecraft.pokedex;

/**
 * Probabilidad de captura de un mob NO pasivo con una bola. Lógica pura (sin Minecraft) para poder probarla.
 * Los mobs pasivos y la Masterball no pasan por aquí (se capturan siempre).
 */
public final class CaptureChance {
    private CaptureChance() {}

    /**
     * @param hpMax          vida máxima del mob
     * @param hpCurrent      vida actual del mob
     * @param ballBonus      multiplicador de la bola (1.0 / 1.3 / 1.8 / 2.5 ...)
     * @param negativeEffect si el mob tiene algún efecto negativo activo (x1.25)
     * @param neutral        si el mob es neutral (suma 0.20)
     * @return probabilidad entre 0 y 1
     */
    public static float catchRate(float hpMax, float hpCurrent, float ballBonus, boolean negativeEffect, boolean neutral) {
        if (hpMax <= 0.0f) hpMax = 1.0f;
        float statusBonus = negativeEffect ? 1.25f : 1.0f;
        float mobType = neutral ? 0.20f : 0.0f;

        float catchRate;
        double expComponent = 77.0 * (1.0 - Math.exp(-0.033 * 2.0 * Math.sqrt(hpMax)));

        if (hpMax >= 12.0f) {
            catchRate = (float) (((3.0f * hpMax - 2.0f * hpCurrent) / (3.0f * hpMax))
                        * (12.0f / expComponent)
                        * ballBonus * statusBonus + mobType);
        } else {
            catchRate = ((5.0f * hpMax - hpCurrent) / (5.0f * hpMax)) * ballBonus * statusBonus + mobType;
        }

        return Math.clamp(catchRate, 0.0f, 1.0f);
    }
}
