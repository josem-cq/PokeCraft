package com.jose.pokecraft.client.pokedex;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Construcción del tooltip detallado de la PokéDex y utilidades de formato (sin estado, solo funciones). */
final class PokedexTooltips {
    private PokedexTooltips() {}

 
    /**
     * Tooltip completo de un mob. En la variante de creativo no hay datos de registro (todo está desbloqueado y
     * se omiten lugar, dimensión y fecha).
     */
    static List<Component> build(MobEntry entry, boolean creative) {
        List<Component> lines = new ArrayList<>();
        ClientPokedexData.Discovery discovery = creative ? null : ClientPokedexData.get(entry.id());
 
        if (!creative && discovery == null) {
            // Bloqueado: no se revela nada del mob.
            lines.add(Component.translatable("pokecraft.pokedex.locked").withStyle(ChatFormatting.GRAY));
            // La categoría ya se ve en el color del nombre, así que mostrarla aquí no revela nada más.
            lines.add(Component.translatable("pokecraft.pokedex.tooltip.strength", entry.strength().label()).withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("pokecraft.pokedex.locked_hint").withStyle(ChatFormatting.DARK_GRAY));
            return lines;
        }
 
        lines.add(entry.strength().colorize(entry.displayName()).withStyle(ChatFormatting.BOLD));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.kind", entry.kind().label()).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.mod", MobCatalog.modName(entry.namespace())).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.strength", entry.strength().label()).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.strength_score", number((float) entry.strengthScore())).withStyle(ChatFormatting.GRAY));
        lines.add(Component.empty());
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.health", number(entry.health()), number(entry.hearts()))
                .withStyle(ChatFormatting.RED));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.armor", number(entry.armor()), number(entry.shields()))
                .withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.damage", number(entry.damage()))
                .withStyle(ChatFormatting.GOLD));
        // En creativo no hay "primer registro": se omiten lugar, dimensión y fecha.
        if (creative) return lines;
 
        lines.add(Component.empty());
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.registered").withStyle(ChatFormatting.YELLOW));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.position", discovery.x(), discovery.y(), discovery.z())
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.dimension", dimensionName(discovery.dimension()))
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("pokecraft.pokedex.tooltip.date", day(discovery.dayTime()), clock(discovery.dayTime()))
                .withStyle(ChatFormatting.GRAY));
        return lines;
    }
 
    private static Component dimensionName(ResourceLocation dimension) {
        String id = dimension.toString();
        return switch (id) {
            case "minecraft:overworld" -> Component.translatable("pokecraft.pokedex.dim.overworld");
            case "minecraft:the_nether" -> Component.translatable("pokecraft.pokedex.dim.the_nether");
            case "minecraft:the_end" -> Component.translatable("pokecraft.pokedex.dim.the_end");
            default -> Component.literal(id);
        };
    }
 
    /** Día de juego (empieza en 1). */
    private static long day(long dayTime) {
        return Math.max(0L, dayTime) / 24000L + 1L;
    }
 
    /** Hora del reloj del juego: el tick 0 del día es las 06:00. */
    private static String clock(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        long hour = (t / 1000L + 6L) % 24L;
        long minute = (t % 1000L) * 60L / 1000L;
        return String.format(Locale.ROOT, "%02d:%02d", hour, minute);
    }
 
    /** 4 -> "4", 2.5 -> "2.5". */
    static String number(float value) {
        float rounded = Math.round(value);
        if (Math.abs(value - rounded) < 0.05F) return Integer.toString((int) rounded);
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
