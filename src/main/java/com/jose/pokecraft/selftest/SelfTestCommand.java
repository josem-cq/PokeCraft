package com.jose.pokecraft.selftest;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrderManager;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * {@code /pokecraft selftest <run|quick|resume|stop|status|clean>} (operador, nivel 2).
 *
 * <ul>
 *   <li>{@code run [filtro]}: prueba completa de todos los mobs capturables (el filtro es una subcadena del id).</li>
 *   <li>{@code quick [filtro]}: igual pero sin los pasos de combate (mucho más rápido).</li>
 *   <li>{@code resume}: continúa la última ejecución interrumpida (omite mobs terminados y los que crashearon).</li>
 *   <li>{@code stop} / {@code status} / {@code clean}.</li>
 * </ul>
 */
@EventBusSubscriber(modid = PokeCraftMod.MOD_ID)
public final class SelfTestCommand {
    private SelfTestCommand() {}

    private static final String KEY = "message.pokecraft.selftest.";

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("pokecraft")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("selftest")
                        .then(Commands.literal("run")
                                .executes(c -> run(c, null, false, false))
                                .then(Commands.argument("filter", StringArgumentType.word())
                                        .executes(c -> run(c, StringArgumentType.getString(c, "filter"), false, false))))
                        .then(Commands.literal("quick")
                                .executes(c -> run(c, null, true, false))
                                .then(Commands.argument("filter", StringArgumentType.word())
                                        .executes(c -> run(c, StringArgumentType.getString(c, "filter"), true, false))))
                        .then(Commands.literal("resume").executes(c -> run(c, null, false, true)))
                        .then(Commands.literal("stop").executes(SelfTestCommand::stop))
                        .then(Commands.literal("status").executes(SelfTestCommand::status))
                        .then(Commands.literal("clean").executes(SelfTestCommand::clean))));
    }

    private static int fail(CommandContext<CommandSourceStack> c, String key, Object... args) {
        c.getSource().sendFailure(Component.translatable(KEY + key, args));
        return 0;
    }

    private static void say(CommandContext<CommandSourceStack> c, String key, Object... args) {
        c.getSource().sendSuccess(() -> Component.translatable(KEY + key, args), false);
    }

    private static int run(CommandContext<CommandSourceStack> c, String filter, boolean quick, boolean resume) {
        ServerPlayer player = c.getSource().getPlayer();
        if (player == null) return fail(c, "no_player");
        if (SelfTestRun.current() != null) return fail(c, "already_running");
        ServerLevel level = player.serverLevel();

        // Cierra una ejecución anterior que acabó en crash o cierre inesperado.
        String recovered = SelfTestRun.recoverPrevious(c.getSource().getServer(), player);
        SelfTestReport last = SelfTestReport.openLast();
        if (recovered != null && last != null) {
            say(c, "previous_interrupted", recovered, last.reportPathForChat());
        }

        if (!(level.getChunkSource().getGenerator() instanceof FlatLevelSource)) return fail(c, "not_flat");
        if (level.getDifficulty() == Difficulty.PEACEFUL) return fail(c, "peaceful");

        // Las órdenes globales (todos quietos, ataque directo) afectan a TODOS los aliados del jugador.
        SelfTestRun.cleanEntities(level);
        UUID id = player.getUUID();
        List<? extends Mob> allies = level.getEntities(EntityTypeTest.forClass(Mob.class),
                m -> MobOrderManager.isFriendly(m) && id.equals(MobOrderManager.getOwnerId(m)));
        if (!allies.isEmpty()) return fail(c, "allies_present", allies.size());

        SelfTestReport report;
        Set<String> skip = Set.of();
        String usedFilter = filter;
        boolean usedQuick = quick;
        if (resume) {
            report = SelfTestReport.openLast();
            if (report == null) return fail(c, "resume_none");
            Properties st = SelfTestReport.readState();
            usedFilter = st.getProperty("filter", "");
            usedQuick = Boolean.parseBoolean(st.getProperty("quick", "false"));
            skip = report.finishedIds();
        } else {
            report = SelfTestReport.create();
        }

        List<EntityType<?>> queue = SelfTestRun.buildQueue(usedFilter, skip);
        if (queue.isEmpty()) return fail(c, "nothing");

        int total = queue.size() + skip.size();
        SelfTestRun.start(player, report, queue, total, usedFilter, usedQuick);
        say(c, "started", queue.size(), report.reportPathForChat());
        return queue.size();
    }

    private static int stop(CommandContext<CommandSourceStack> c) {
        SelfTestRun run = SelfTestRun.current();
        if (run == null) return fail(c, "not_running");
        run.abort("detenido por el usuario", "stopped");
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        SelfTestRun run = SelfTestRun.current();
        if (run != null) {
            say(c, "status", run.done(), run.total(), run.currentMob(), run.currentStep());
            return 1;
        }
        String recovered = SelfTestRun.recoverPrevious(c.getSource().getServer(), c.getSource().getPlayer());
        SelfTestReport last = SelfTestReport.openLast();
        if (last == null) return fail(c, "status_none");
        if (recovered != null) say(c, "previous_interrupted", recovered, last.reportPathForChat());
        say(c, "status_last", last.reportPathForChat());
        return 1;
    }

    private static int clean(CommandContext<CommandSourceStack> c) {
        if (SelfTestRun.current() != null) return fail(c, "already_running");
        ServerPlayer player = c.getSource().getPlayer();
        SelfTestRun.recoverPrevious(c.getSource().getServer(), player);
        int removed = player != null ? SelfTestRun.cleanEntities(player.serverLevel()) : 0;
        say(c, "cleaned", removed);
        return removed;
    }

    // ---------------------------------------------------------------------------------------------
    // Eventos del motor
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        SelfTestRun run = SelfTestRun.current();
        if (run != null) run.tick();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        SelfTestRun run = SelfTestRun.current();
        if (run != null) run.interrupted();
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        SelfTestRun run = SelfTestRun.current();
        if (run != null && run.ownerId().equals(event.getEntity().getUUID())) {
            run.abort("jugador desconectado", "aborted");
        }
    }
}
