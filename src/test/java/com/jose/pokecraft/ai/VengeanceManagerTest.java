package com.jose.pokecraft.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VengeanceManagerTest {

    @Test
    void startsAtTheBaseChance() {
        assertEquals(VengeanceManager.BASE_CHANCE, VengeanceManager.chanceFor(0), 1e-12);
        assertEquals(VengeanceManager.BASE_CHANCE, VengeanceManager.chanceFor(VengeanceManager.HITS_PER_DOUBLING - 1), 1e-12);
    }

    @Test
    void doublesEveryBlockOfHits() {
        int step = VengeanceManager.HITS_PER_DOUBLING;
        assertEquals(VengeanceManager.BASE_CHANCE * 2, VengeanceManager.chanceFor(step), 1e-12);
        assertEquals(VengeanceManager.BASE_CHANCE * 4, VengeanceManager.chanceFor(step * 2), 1e-12);
        assertEquals(VengeanceManager.BASE_CHANCE * 8, VengeanceManager.chanceFor(step * 3), 1e-12);
    }

    @Test
    void neverExceedsOneHundredPercent() {
        assertEquals(1.0D, VengeanceManager.chanceFor(10_000), 0.0);
        assertEquals(1.0D, VengeanceManager.chanceFor(Integer.MAX_VALUE), 0.0);
    }

    @Test
    void neverDecreasesWithMoreHits() {
        double previous = 0.0D;
        for (int hits = 0; hits <= 400; hits++) {
            double chance = VengeanceManager.chanceFor(hits);
            assertTrue(chance >= previous);
            previous = chance;
        }
    }
}
