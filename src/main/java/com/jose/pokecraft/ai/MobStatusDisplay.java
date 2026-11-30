package com.jose.pokecraft.ai;

import com.jose.pokecraft.level.MobLevelData;
import com.jose.pokecraft.level.MobLevelManager;
import com.jose.pokecraft.network.ModeStatusPayload;
import com.jose.pokecraft.pokedex.MobStrengthManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Único punto que construye y envía los mensajes de estado de un aliado capturado al usar el palo.
 *
 * Todos van en DOS líneas independientes (ver ModeStatusOverlay en el cliente):
 *  - línea 1: el modo ("[pepito] ahora está siguiendo" / "[pepito] está protegiendo");
 *  - línea 2: el estado PVP/PVE, debajo del modo.
 * Como cada línea se construye por separado, cambiar el modo nunca borra el estado PVP/PVE y alternar PVP/PVE nunca
 * borra el texto del modo.
 *
 * También ofrece {@link #pvpLabel(boolean)}, que usan los tooltips de bolas y tarros ("Modo: siguiendo, PVE").
 */
public final class MobStatusDisplay {
    private MobStatusDisplay() {}

    /** "PVE" (verde) o "PVP" (rojo), traducible. */
    public static MutableComponent pvpLabel(boolean pvp) {
        return Component.translatable(pvp ? "pokecraft.pvp.pvp" : "pokecraft.pvp.pve")
                .withStyle(pvp ? ChatFormatting.RED : ChatFormatting.GREEN);
    }

    /** Segunda línea de estado: "Estado: PVE". */
    private static Component stateLine(boolean pvp) {
        return Component.translatable("message.pokecraft.pvp_state", pvpLabel(pvp)).withStyle(ChatFormatting.GRAY);
    }

    /** Nombre con el color de su categoría de fortaleza (respeta el nombre personalizado si lo tiene). */
    private static Component name(Mob mob) {
        return MobStrengthManager.coloredName(mob, mob.hasCustomName() ? mob.getCustomName() : mob.getDisplayName());
    }

    /** Nombre del modo actual (o "en modo venganza"). */
    private static Component modeName(Mob mob) {
        return MobOrderManager.isVengeance(mob)
                ? Component.translatable("pokecraft.order.vengeance")
                : MobOrderManager.getOrder(mob).displayName();
    }

    /**
     * Tercera línea: con una poción utilizable en el slot, "Botón central: aplicar efecto [efecto] a [X] (duración)" o,
     * si está en cooldown, "Poción de [X] en cooldown: [efecto] disponible en [tiempo]". Vacía si no hay poción (o el mob está en Venganza).
     */
    private static Component potionLine(Mob mob) {
        if (MobOrderManager.isVengeance(mob)) return Component.empty();
        MobLevelData data = MobLevelManager.readLive(mob);
        int duration = MobLevelManager.potionDuration(data);
        if (duration <= 0) return Component.empty();
        Component effects = MobLevelManager.effectsText(data);
        int left = MobLevelManager.potionCooldownLeft(mob);
        if (left > 0) {
            return Component.translatable("message.pokecraft.potion.line_cooldown", effects, name(mob),
                    MobLevelManager.formatTicks(left)).withStyle(ChatFormatting.RED);
        }
        return Component.translatable("message.pokecraft.potion.line_ready", effects, name(mob),
                MobLevelManager.formatTicks(duration)).withStyle(ChatFormatting.AQUA);
    }

    /** Tras cambiar el modo con el palo: "[X] ahora está siguiendo" + "Estado: PVE". */
    public static void showOrderChanged(ServerPlayer player, Mob mob, MobOrder order) {
        send(player,
                Component.translatable("message.pokecraft.order_changed", name(mob), order.displayName()),
                stateLine(MobOrderManager.isPvp(mob)), potionLine(mob));
    }

    /** Al apuntar con el palo (pulso único): "[X] está siguiendo" + "Estado: PVE". */
    public static void showLook(ServerPlayer player, Mob mob) {
        send(player,
                Component.translatable("message.pokecraft.order_look", name(mob), modeName(mob)),
                stateLine(MobOrderManager.isPvp(mob)), potionLine(mob));
    }

    /** Tras alternar PVP/PVE con clic izquierdo: el modo se mantiene y debajo aparece el estado nuevo. */
    public static void showPvpToggled(ServerPlayer player, Mob mob, boolean pvp) {
        send(player,
                Component.translatable("message.pokecraft.order_look", name(mob), modeName(mob)),
                Component.translatable("message.pokecraft.pvp_changed", pvpLabel(pvp)).withStyle(ChatFormatting.GRAY),
                potionLine(mob));
    }

    /**
     * Al subir de nivel un aliado (por el mismo indicador de dos líneas, sin chat y sin exigir el palo):
     * "[X] subió a nivel N" y, debajo, los slots que quedan por desbloquear (vacía si no hay ninguno).
     */
    public static void showLevelUp(ServerPlayer player, Mob mob, int level, int pendingUnlocks) {
        Component second = pendingUnlocks > 0
                ? Component.translatable("message.pokecraft.level_up_unlocks", pendingUnlocks).withStyle(ChatFormatting.GREEN)
                : Component.empty();
        send(player, Component.translatable("message.pokecraft.level_up", name(mob), level), second, Component.empty());
    }

    private static void send(ServerPlayer player, Component modeLine, Component stateLine, Component potionLine) {
        PacketDistributor.sendToPlayer(player, new ModeStatusPayload(modeLine, stateLine, potionLine));
    }
}