package com.jose.pokecraft.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MobLevelDataTest {

    /** MobLevelData guarda ItemStack vacíos, y ItemStack necesita los registros de Minecraft inicializados. */
    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void milestonesAreTheFibonacciSequence() {
        int[] expected = {1, 2, 3, 5, 8, 13, 21, 34};
        for (int n = 1; n <= 8; n++) assertEquals(expected[n - 1], MobLevelData.milestoneValue(n));
    }

    @Test
    void milestoneIndexIsClamped() {
        assertEquals(1, MobLevelData.milestoneValue(0));
        assertEquals(34, MobLevelData.milestoneValue(99));
    }

    @Test
    void xpNeededScalesWithTheNextMilestone() {
        MobLevelData data = new MobLevelData();
        assertEquals(10.0D, data.xpNeeded(10.0D), 1e-9);   // nivel 0 -> hito 1
        data.level = 3;
        assertEquals(50.0D, data.xpNeeded(10.0D), 1e-9);   // nivel 3 -> hito 4 (5)
        data.level = MobLevelData.MAX_LEVEL;
        assertEquals(0.0D, data.xpNeeded(10.0D), 0.0);
    }

    @Test
    void fullBarLevelsUpAndResetsTheBar() {
        MobLevelData data = new MobLevelData();
        assertEquals(1, data.addXp(10.0D, 10.0D));
        assertEquals(1, data.level);
        assertEquals(0.0D, data.xp, 1e-9);
    }

    @Test
    void partialXpKeepsTheLevel() {
        MobLevelData data = new MobLevelData();
        assertEquals(0, data.addXp(4.0D, 10.0D));
        assertEquals(0, data.level);
        assertEquals(0.4F, data.progress(10.0D), 1e-6F);
    }

    @Test
    void surplusXpChainsSeveralLevels() {
        MobLevelData data = new MobLevelData();
        // costes con unit 10: 10, 20, 30, 50 ...
        assertEquals(3, data.addXp(100.0D, 10.0D));
        assertEquals(3, data.level);
        assertEquals(40.0D, data.xp, 1e-9);
    }

    @Test
    void maxLevelStopsAccumulatingAndShowsFullBar() {
        MobLevelData data = new MobLevelData();
        data.addXp(1e9D, 1.0D);
        assertTrue(data.isMaxLevel());
        assertEquals(MobLevelData.MAX_LEVEL, data.level);
        assertEquals(0.0D, data.xp, 0.0);
        assertEquals(1.0F, data.progress(1.0D));
        assertEquals(0, data.addXp(100.0D, 1.0D));
    }

    @Test
    void invalidAmountsAreIgnored() {
        MobLevelData data = new MobLevelData();
        assertEquals(0, data.addXp(0.0D, 10.0D));
        assertEquals(0, data.addXp(-5.0D, 10.0D));
        assertEquals(0, data.addXp(Double.NaN, 10.0D));
        assertEquals(0, data.addXp(10.0D, 0.0D));
        assertEquals(0.0D, data.xp, 0.0);
    }

    @Test
    void eachLevelGivesOneSlotUnlock() {
        MobLevelData data = new MobLevelData();
        assertEquals(0, data.pendingUnlocks());
        data.level = 3;
        assertEquals(3, data.pendingUnlocks());

        assertTrue(data.unlock(MobSlot.HEAD));
        assertEquals(2, data.pendingUnlocks());
        assertTrue(data.isUnlocked(MobSlot.HEAD));
        assertFalse(data.isUnlocked(MobSlot.CHEST));
    }

    @Test
    void cannotUnlockTheSameSlotTwiceNorWithoutPendingUnlocks() {
        MobLevelData data = new MobLevelData();
        assertFalse(data.unlock(MobSlot.HEAD)); // nivel 0: sin desbloqueos
        data.level = 2;
        assertTrue(data.unlock(MobSlot.HEAD));
        assertFalse(data.unlock(MobSlot.HEAD));
        assertTrue(data.unlock(MobSlot.POTION));
        assertFalse(data.unlock(MobSlot.RESERVE_BALL)); // ya gastó los 2
    }
}
