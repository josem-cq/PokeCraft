package com.jose.pokecraft.pokedex;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StrengthClassifierTest {

    @Test
    void scoreUsesHealthArmorAndAttack() {
        // 20 * (1 + 2) * 3
        assertEquals(180.0D, StrengthClassifier.score(MobKind.HOSTILE, 20f, 2f, 3f), 1e-9);
    }

    @Test
    void hostileWithoutAttackCountsAttackAsOne() {
        assertEquals(100.0D, StrengthClassifier.score(MobKind.HOSTILE, 100f, 0f, 0f), 1e-9);
        assertEquals(100.0D, StrengthClassifier.score(MobKind.NEUTRAL, 100f, 0f, 0f), 1e-9);
    }

    @Test
    void passiveWithoutAttackIsForcedToLowestWithScoreZero() {
        assertTrue(StrengthClassifier.forcedLowest(MobKind.PASSIVE, 0f));
        assertEquals(0.0D, StrengthClassifier.score(MobKind.PASSIVE, 10f, 0f, 0f), 0.0);
        assertFalse(StrengthClassifier.forcedLowest(MobKind.PASSIVE, 2f));
        assertFalse(StrengthClassifier.forcedLowest(MobKind.HOSTILE, 0f));
    }

    @Test
    void passiveWithAttackUsesNormalFormula() {
        assertEquals(10.0D * 1.0D * 2.0D, StrengthClassifier.score(MobKind.PASSIVE, 10f, 0f, 2f), 1e-9);
    }

    @Test
    void negativeStatsAreClampedToZero() {
        assertEquals(0.0D, StrengthClassifier.score(MobKind.HOSTILE, -5f, 0f, 2f), 0.0);
        assertEquals(10.0D * 1.0D * 2.0D, StrengthClassifier.score(MobKind.HOSTILE, 10f, -3f, 2f), 1e-9);
    }

    @Test
    void emptyPopulationPutsEverythingInLowestTier() {
        StrengthClassifier.Snapshot snapshot = StrengthClassifier.buildSnapshot(new double[0]);
        assertEquals(MobStrength.VERY_WEAK, snapshot.tierOf(0.0D, false));
        assertEquals(MobStrength.VERY_WEAK, snapshot.tierOf(1e9D, false));
        assertEquals(0, snapshot.rankedCount());
    }

    @Test
    void forcedLowestAlwaysReturnsLowestTier() {
        double[] scores = new double[100];
        for (int i = 0; i < scores.length; i++) scores[i] = i + 1;
        StrengthClassifier.Snapshot snapshot = StrengthClassifier.buildSnapshot(scores);
        assertEquals(MobStrength.VERY_WEAK, snapshot.tierOf(1e9D, true));
    }

    @Test
    void allTiedPopulationSplitsAroundTheSingleValue() {
        StrengthClassifier.Snapshot snapshot = StrengthClassifier.buildSnapshot(new double[]{50, 50, 50});
        assertEquals(MobStrength.VERY_WEAK, snapshot.tierOf(49.0D, false));
        assertEquals(MobStrength.NORMAL, snapshot.tierOf(50.0D, false));
        assertEquals(MobStrength.LEGENDARY, snapshot.tierOf(51.0D, false));
    }

    @Test
    void thresholdsNeverDecrease() {
        double[] scores = new double[250];
        for (int i = 0; i < scores.length; i++) scores[i] = Math.pow(i + 1, 1.7);
        double[] thresholds = StrengthClassifier.buildSnapshot(scores).thresholds();
        for (int i = 1; i < thresholds.length; i++) {
            assertTrue(thresholds[i] >= thresholds[i - 1], "umbral " + i + " menor que el anterior");
        }
    }

    @Test
    void distinctScoresFormAStrictlyShrinkingPyramid() {
        double[] scores = new double[100];
        for (int i = 0; i < scores.length; i++) scores[i] = i + 1;
        StrengthClassifier.Snapshot snapshot = StrengthClassifier.buildSnapshot(scores);

        int[] counts = new int[MobStrength.values().length];
        for (double score : scores) counts[snapshot.tierOf(score, false).ordinal()]++;

        for (int i = 0; i < counts.length; i++) assertTrue(counts[i] > 0, "categoría vacía: " + i);
        for (int i = 1; i < counts.length; i++) {
            assertTrue(counts[i] < counts[i - 1], "la categoría " + i + " no es menor que la anterior");
        }
    }

    @Test
    void tierNeverDecreasesWithScore() {
        double[] scores = new double[80];
        for (int i = 0; i < scores.length; i++) scores[i] = (i + 1) * 3.5;
        StrengthClassifier.Snapshot snapshot = StrengthClassifier.buildSnapshot(scores);
        int previous = 0;
        for (double score = 0; score <= 300; score += 1.5) {
            int tier = snapshot.tierOf(score, false).ordinal();
            assertTrue(tier >= previous, "baja de categoría en " + score);
            previous = tier;
        }
    }

    @Test
    void equalScoresNeverLandInDifferentTiers() {
        double[] scores = {1, 1, 1, 1, 2, 2, 2, 5, 5, 9, 9, 9, 9, 20, 20, 40, 80, 80, 160, 320};
        StrengthClassifier.Snapshot snapshot = StrengthClassifier.buildSnapshot(scores);
        // tierOf depende solo del valor, así que lo que importa es que los cortes caigan en bordes de grupo.
        for (double threshold : snapshot.thresholds()) {
            if (Double.isInfinite(threshold)) continue;
            boolean isGroupStart = false;
            for (double score : scores) if (score == threshold) isGroupStart = true;
            assertTrue(isGroupStart, "el umbral " + threshold + " no es un valor de la población");
        }
    }

    @Test
    void nonFiniteScoresDoNotBreakAnything() {
        assertDoesNotThrow(() -> {
            StrengthClassifier.Snapshot snapshot = StrengthClassifier.buildSnapshot(
                    new double[]{Double.NaN, Double.POSITIVE_INFINITY, -4, 10, 20});
            snapshot.tierOf(Double.NaN, false);
        });
    }
}
