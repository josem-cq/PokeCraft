package com.jose.pokecraft.pokedex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CaptureChanceTest {

    @Test
    void alwaysBetweenZeroAndOne() {
        float[] healths = {0f, 1f, 4f, 11.9f, 12f, 20f, 100f, 300f, 1000f};
        float[] bonuses = {1.0f, 1.3f, 1.8f, 2.5f, 10.0f};
        for (float hp : healths) {
            for (float bonus : bonuses) {
                for (boolean negative : new boolean[]{false, true}) {
                    for (boolean neutral : new boolean[]{false, true}) {
                        float rate = CaptureChance.catchRate(hp, hp / 2, bonus, negative, neutral);
                        assertTrue(rate >= 0.0f && rate <= 1.0f, "fuera de rango: " + rate);
                    }
                }
            }
        }
    }

    @Test
    void lowerHealthMeansHigherChance() {
        float full = CaptureChance.catchRate(100f, 100f, 1.0f, false, false);
        float half = CaptureChance.catchRate(100f, 50f, 1.0f, false, false);
        float low = CaptureChance.catchRate(100f, 5f, 1.0f, false, false);
        assertTrue(full < half && half < low);
    }

    @Test
    void betterBallMeansHigherChance() {
        float pokeball = CaptureChance.catchRate(40f, 40f, 1.0f, false, false);
        float greatball = CaptureChance.catchRate(40f, 40f, 1.3f, false, false);
        float superball = CaptureChance.catchRate(40f, 40f, 1.8f, false, false);
        float ultraball = CaptureChance.catchRate(40f, 40f, 2.5f, false, false);
        assertTrue(pokeball < greatball && greatball < superball && superball < ultraball);
    }

    @Test
    void negativeEffectAndNeutralKindIncreaseTheChance() {
        float base = CaptureChance.catchRate(40f, 40f, 1.0f, false, false);
        assertTrue(CaptureChance.catchRate(40f, 40f, 1.0f, true, false) > base);
        assertEquals(base + 0.20f, CaptureChance.catchRate(40f, 40f, 1.0f, false, true), 1e-5);
    }

    @Test
    void smallMobsUseTheSimpleFormula() {
        // hpMax < 12: ((5*hpMax - hp) / (5*hpMax)) * bonus
        assertEquals((5f * 10f - 10f) / (5f * 10f), CaptureChance.catchRate(10f, 10f, 1.0f, false, false), 1e-6);
    }

    @Test
    void strongerMobsAreHarderToCatchAtFullHealth() {
        float cow = CaptureChance.catchRate(20f, 20f, 1.0f, false, false);
        float warden = CaptureChance.catchRate(500f, 500f, 1.0f, false, false);
        assertTrue(warden < cow);
    }

    @Test
    void zeroMaxHealthDoesNotProduceNaN() {
        float rate = CaptureChance.catchRate(0f, 0f, 1.0f, false, false);
        assertTrue(rate >= 0.0f && rate <= 1.0f);
    }
}
