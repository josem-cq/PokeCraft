package com.jose.pokecraft.client;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

import java.util.List;

/** Aliados que brillan en ESTE cliente (resonancia). Lo consulta MinecraftGlowMixin. */
public final class AllyGlowClient {
    private static final long EXPIRE_MS = 3000L;
    private static final IntOpenHashSet IDS = new IntOpenHashSet();
    private static long lastUpdate;

    private AllyGlowClient() {}

    public static void set(List<Integer> ids) {
        IDS.clear();
        IDS.addAll(ids);
        lastUpdate = System.currentTimeMillis();
    }

    public static boolean contains(Entity entity) {
        if (IDS.isEmpty()) return false;
        if (System.currentTimeMillis() - lastUpdate > EXPIRE_MS) {
            IDS.clear();
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && IDS.contains(entity.getId());
    }

    public static boolean has(int entityId) {
        return !IDS.isEmpty() && System.currentTimeMillis() - lastUpdate <= EXPIRE_MS && IDS.contains(entityId);
    }
}
