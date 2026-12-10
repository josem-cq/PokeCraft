package com.jose.pokecraft.ai;

import com.jose.pokecraft.network.AllyGlowPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Resonancia: mientras el dueño sostiene el bastón con el encantamiento, le envía qué aliados suyos (hasta
 * el alcance del bastón ({@link StaffEnchants#reach}) bloques) deben brillar. El brillo es solo del cliente (ver AllyGlowClient):
 * nadie más lo ve y el mob no recibe la etiqueta de brillo real.
 */
public final class AllyGlowManager {
    private static final int INTERVAL_TICKS = 5;
    private static final int HEARTBEAT_TICKS = 40;
    private static final Map<UUID, List<Integer>> LAST = new HashMap<>();
    private static final Map<UUID, Integer> SINCE = new HashMap<>();

    private AllyGlowManager() {}

    public static void tick(ServerPlayer player) {
        if (player.tickCount % INTERVAL_TICKS != 0) return;
        List<Integer> ids = new ArrayList<>();
        if (StaffEnchants.glows(player)) {
            ServerLevel level = player.serverLevel();
            double r = StaffEnchants.reach(player);
            UUID owner = player.getUUID();
            for (Mob mob : level.getEntities(EntityTypeTest.forClass(Mob.class), m -> m.isAlive()
                    && MobOrderManager.isFriendly(m) && owner.equals(MobOrderManager.getOwnerId(m))
                    && m.distanceToSqr(player) <= r * r)) {
                ids.add(mob.getId());
            }
            ids.sort(Integer::compare);
        }
        List<Integer> previous = LAST.get(player.getUUID());
        int since = SINCE.merge(player.getUUID(), INTERVAL_TICKS, Integer::sum);
        boolean changed = previous == null ? !ids.isEmpty() : !previous.equals(ids);
        if (changed || (!ids.isEmpty() && since >= HEARTBEAT_TICKS)) {
            PacketDistributor.sendToPlayer(player, new AllyGlowPayload(ids));
            LAST.put(player.getUUID(), ids);
            SINCE.put(player.getUUID(), 0);
        }
    }

    public static void forget(UUID playerId) {
        LAST.remove(playerId);
        SINCE.remove(playerId);
    }
}
