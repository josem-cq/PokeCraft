package com.jose.pokecraft.selftest;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.block.MobJarBlockEntity;
import com.jose.pokecraft.pokedex.EntityConfig;
import com.jose.pokecraft.pokedex.PokedexManager;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * Motor del selftest: prueba un mob a la vez, un paso por tick, y deja todo escrito en disco al instante.
 *
 * <p>Qué se considera cada cosa:
 * <ul>
 *   <li>Un paso que falla o lanza una {@link Exception}: FAIL de ese paso; la prueba continúa.</li>
 *   <li>Un {@link Error} (o cualquier fallo del propio motor): CRASH. Se detiene todo, se restaura el mundo y se
 *       escribe {@code crash-report.txt} con la traza completa.</li>
 *   <li>Un crash real del juego (excepción en el tick del servidor): el diario queda con un START sin END; el
 *       siguiente {@code run/resume/status} lo detecta, lo marca CRASH, adjunta el informe de crash del juego y
 *       restaura el estado del jugador y del mundo.</li>
 * </ul>
 */
public final class SelfTestRun {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int WATCHDOG_TICKS = 9000;

    @Nullable
    private static SelfTestRun current;

    @Nullable
    public static SelfTestRun current() {
        return current;
    }

    private final MinecraftServer server;
    private final UUID ownerId;
    private final ServerPlayer player;
    private final ServerLevel level;
    private final SelfTestReport report;
    private final List<EntityType<?>> queue;
    private final int totalForReport;
    private final BlockPos origin;
    private final long startMillis = System.currentTimeMillis();
    private SelfTestArena arena;
    private final List<JarRecord> jars = new ArrayList<>();

    private record JarRecord(BlockPos pos, CompoundTag tag, Component name) {}

    private int idx;
    private int placedJars;
    @Nullable
    private SelfTestContext ctx;
    private List<SelfTestStep> steps = List.of();
    private int stepIdx;
    private boolean began;
    private int stepTick;
    private int mobTicks;
    private boolean watchdogTripped;
    private SelfTestStatus mobWorst = SelfTestStatus.SKIP;
    private boolean finished;
    private String currentStepId = "";

    private SelfTestRun(ServerPlayer player, SelfTestReport report, List<EntityType<?>> queue, int total, @Nullable BlockPos fixedOrigin) {
        this.server = player.server;
        this.ownerId = player.getUUID();
        this.player = player;
        this.level = player.serverLevel();
        this.report = report;
        this.queue = queue;
        this.totalForReport = total;
        this.origin = fixedOrigin != null ? fixedOrigin : player.blockPosition();
    }

    public static String idOf(EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
    }

    // ---------------------------------------------------------------------------------------------
    // Arranque
    // ---------------------------------------------------------------------------------------------

    /**
     * ¿El tipo cumple el filtro? El filtro es una lista separada por comas: {@code mod:all} (todo el mod),
     * {@code mod:entidad} (id exacto) o, sin ":", una subcadena del id. Vacío o {@code all} = todos.
     */
    public static boolean matchesFilter(@Nullable String filter, EntityType<?> type) {
        if (filter == null || filter.isBlank()) return true;
        String id = idOf(type);
        String ns = BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace();
        for (String raw : filter.split(",")) {
            String token = raw.trim().toLowerCase(java.util.Locale.ROOT);
            if (token.isEmpty() || token.equals("all") || token.equals("*")) return true;
            int colon = token.indexOf(':');
            if (colon < 0) {
                if (id.contains(token)) return true;
            } else if (token.endsWith(":all") || token.endsWith(":*")) {
                if (ns.equals(token.substring(0, colon))) return true;
            } else if (id.equals(token)) {
                return true;
            }
        }
        return false;
    }

    /** Tipos capturables (true en EntityConfig) que cumplen el filtro y no están ya terminados: minecraft primero, luego alfabético. */
    public static List<EntityType<?>> buildQueue(@Nullable String filter, Set<String> skipIds) {
        List<EntityType<?>> list = new ArrayList<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            if (type == EntityType.PLAYER || !EntityConfig.isEnabled(type)) continue;
            String id = idOf(type);
            if (!matchesFilter(filter, type)) continue;
            if (skipIds.contains(id)) continue;
            list.add(type);
        }
        list.sort(Comparator.<EntityType<?>, Boolean>comparing(t -> !BuiltInRegistries.ENTITY_TYPE.getKey(t).getNamespace().equals("minecraft"))
                .thenComparing(SelfTestRun::idOf));
        return list;
    }

    /** Arranca una ejecución (las comprobaciones previas las hace el comando). */
    public static SelfTestRun start(ServerPlayer player, SelfTestReport report, List<EntityType<?>> queue,
                                    int total, @Nullable String filter, boolean quick, @Nullable BlockPos fixedOrigin) {
        SelfTestRun run = new SelfTestRun(player, report, queue, total, fixedOrigin);
        run.quick = quick;
        run.prepare(filter);
        current = run;
        return run;
    }

    private boolean quick;
    private int storedAllies;
    private int chestCount;

    /** Aliados del jugador que se guardaron en cofres al empezar. */
    public int storedAllies() { return storedAllies; }

    /**
     * Las órdenes globales afectarían a los aliados del jugador: se guardan en bolas dentro de cofres detrás de la
     * barrera de bedrock (se generan los cofres que hagan falta). {@code clean} o la siguiente ejecución los devuelve.
     */
    private void storeAllies() {
        List<Mob> allies = new ArrayList<>(level.getEntities(EntityTypeTest.forClass(Mob.class),
                m -> m.isAlive() && MobOrderManager.isFriendly(m) && ownerId.equals(MobOrderManager.getOwnerId(m))
                        && !m.getPersistentData().getBoolean(SelfTestContext.SUBJECT_KEY)));
        Properties old = SelfTestReport.readState();
        try {
            chestCount = Integer.parseInt(old.getProperty("chestCount", "0"));
        } catch (NumberFormatException e) {
            chestCount = 0;
        }
        if (allies.isEmpty()) return;
        List<ItemStack> balls = new ArrayList<>();
        for (Mob mob : allies) {
            balls.add(com.jose.pokecraft.ai.MobRetrieval.toBall(mob));
            mob.discard();
        }
        storedAllies = balls.size();
        chestCount = Math.max(chestCount, arena.storeInChests(balls));
    }

    /** Velocidad del servidor durante la prueba (equivale a {@code /tick rate 10000}: lo más rápido posible). */
    private static final float TEST_TICK_RATE = 10000.0F;

    /** Noche y cielo despejado (equivale a {@code time set night} + {@code weather clear}); se repite tras cada mob. */
    private void applyEnvironment() {
        level.setWeatherParameters(6000, 0, false, false);
        level.setDayTime(18000L); // de noche: los no-muertos no arden con el sol durante la prueba
    }

    private void prepare(@Nullable String filter) {
        boolean fresh = queue.size() == totalForReport;
        if (fresh) {
            // ejecución nueva (no resume): quita tarros y barrera de ejecuciones anteriores antes de medir el terreno
            Properties old = SelfTestReport.readState();
            if (old.getProperty("origin.x") != null) cleanZone(server, old, player);
        }
        arena = new SelfTestArena(level, origin);
        if (fresh) {
            arena.clearJarRow(totalForReport);
        }
        storeAllies();
        CompoundTag backup = new CompoundTag();
        backup.put("pokedex", PokedexManager.get(player).serializeNBT(server.registryAccess()));
        backup.put("main", player.getMainHandItem().saveOptional(server.registryAccess()));
        backup.put("off", player.getOffhandItem().saveOptional(server.registryAccess()));
        try {
            NbtIo.write(backup, report.backupFile());
        } catch (IOException e) {
            LOGGER.error("No se pudo escribir la copia de seguridad del selftest", e);
        }

        GameRules rules = server.getGameRules();
        Properties st = new Properties();
        st.setProperty("active", "true");
        st.setProperty("player", ownerId.toString());
        st.setProperty("run", report.runName());
        st.setProperty("dim", level.dimension().location().toString());
        st.setProperty("rule.mobGriefing", Boolean.toString(rules.getBoolean(GameRules.RULE_MOBGRIEFING)));
        st.setProperty("rule.doMobSpawning", Boolean.toString(rules.getBoolean(GameRules.RULE_DOMOBSPAWNING)));
        st.setProperty("rule.doDaylightCycle", Boolean.toString(rules.getBoolean(GameRules.RULE_DAYLIGHT)));
        st.setProperty("dayTime", Long.toString(level.getDayTime()));
        st.setProperty("filter", filter == null ? "" : filter);
        st.setProperty("quick", Boolean.toString(quick));
        st.setProperty("total", Integer.toString(totalForReport));
        st.setProperty("origin.x", Integer.toString(origin.getX()));
        st.setProperty("origin.y", Integer.toString(origin.getY()));
        st.setProperty("origin.z", Integer.toString(origin.getZ()));
        st.setProperty("jarCount", Integer.toString(totalForReport));
        st.setProperty("chestCount", Integer.toString(chestCount));
        st.setProperty("rule.doWeatherCycle", Boolean.toString(rules.getBoolean(GameRules.RULE_WEATHER_CYCLE)));
        st.setProperty("tickRate", Float.toString(server.tickRateManager().tickrate()));
        SelfTestReport.writeState(st);

        rules.getRule(GameRules.RULE_MOBGRIEFING).set(false, server);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        server.tickRateManager().setTickRate(TEST_TICK_RATE);
        applyEnvironment();

        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        report.writeReport(false, totalForReport, "en curso");
    }

    // ---------------------------------------------------------------------------------------------
    // Restauración (también tras un crash del juego)
    // ---------------------------------------------------------------------------------------------

    /**
     * Restaura reglas, hora, PokéDex y manos de una ejecución activa (la actual, una interrumpida o tras un crash).
     * Si {@code player} es null o no es el dueño, las partes del jugador se conservan para la próxima vez.
     */
    public static void restoreState(MinecraftServer server, @Nullable ServerPlayer player) {
        Properties st = SelfTestReport.readState();
        if (!"true".equals(st.getProperty("active"))) return;

        GameRules rules = server.getGameRules();
        rules.getRule(GameRules.RULE_MOBGRIEFING).set(Boolean.parseBoolean(st.getProperty("rule.mobGriefing", "true")), server);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(Boolean.parseBoolean(st.getProperty("rule.doMobSpawning", "true")), server);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(Boolean.parseBoolean(st.getProperty("rule.doDaylightCycle", "true")), server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(Boolean.parseBoolean(st.getProperty("rule.doWeatherCycle", "true")), server);
        try {
            String rate = st.getProperty("tickRate");
            if (rate != null) server.tickRateManager().setTickRate(Float.parseFloat(rate));
        } catch (RuntimeException e) {
            LOGGER.warn("No se pudo restaurar el tick rate", e);
        }
        try {
            ServerLevel dim = server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(st.getProperty("dim", "minecraft:overworld"))));
            if (dim != null) dim.setDayTime(Long.parseLong(st.getProperty("dayTime", "1000")));
        } catch (RuntimeException e) {
            LOGGER.warn("No se pudo restaurar la hora del mundo", e);
        }

        boolean playerRestored = true;
        SelfTestReport last = SelfTestReport.openLast();
        if (last != null && Files.exists(last.backupFile())) {
            if (player != null && player.getUUID().toString().equals(st.getProperty("player"))) {
                try {
                    CompoundTag backup = NbtIo.read(last.backupFile());
                    if (backup != null) {
                        player.setItemInHand(InteractionHand.MAIN_HAND,
                                ItemStack.parseOptional(server.registryAccess(), backup.getCompound("main")));
                        player.setItemInHand(InteractionHand.OFF_HAND,
                                ItemStack.parseOptional(server.registryAccess(), backup.getCompound("off")));
                        PokedexManager.get(player).deserializeNBT(server.registryAccess(), backup.getCompound("pokedex"));
                        PokedexManager.syncTo(player);
                    }
                    Files.deleteIfExists(last.backupFile());
                } catch (IOException | RuntimeException e) {
                    LOGGER.error("No se pudo restaurar el estado del jugador tras el selftest", e);
                    playerRestored = false;
                }
            } else {
                playerRestored = false; // el dueño no está disponible: se intentará en el próximo comando suyo
            }
        }
        if (playerRestored) {
            st.setProperty("active", "false");
            SelfTestReport.writeState(st);
        }
    }

    /**
     * Si la ejecución anterior terminó sin cerrarse (crash o cierre del juego), la cierra: marca el mob en curso como
     * CRASH, adjunta el informe de crash del juego, regenera el informe y restaura el estado.
     *
     * @return el id del mob que estaba en curso, o null si no había nada pendiente.
     */
    @Nullable
    public static String recoverPrevious(MinecraftServer server, @Nullable ServerPlayer player) {
        if (current != null) return null;
        SelfTestReport last = SelfTestReport.openLast();
        String recovered = null;
        if (last != null) {
            String[] dangling = last.dangling();
            if (dangling != null) {
                long since = Long.parseLong(dangling[1]);
                last.recordCrash(dangling[0], SelfTestReport.findCrashReport(since));
                Properties st = SelfTestReport.readState();
                int total = Integer.parseInt(st.getProperty("total", "0"));
                last.writeReport(false, total, "el juego se cerró durante la prueba de " + dangling[0]);
                recovered = dangling[0];
            }
        }
        restoreState(server, player);
        return recovered;
    }

    /**
     * Quita tarros y muro de bedrock (a lo largo de los mobs probados, estén cargados o no los chunks) y deja plana la
     * zona de pruebas. Usa el origen y la cantidad guardados en el estado; si faltan, usa la posición del jugador y
     * 300 mobs. Devuelve cuántos bloques se cambiaron.
     */
    public static int cleanZone(MinecraftServer server, Properties st, @Nullable ServerPlayer player) {
        ServerLevel dim = null;
        BlockPos origin = null;
        int count = 300;
        try {
            if (st.getProperty("origin.x") != null) {
                origin = new BlockPos(Integer.parseInt(st.getProperty("origin.x")),
                        Integer.parseInt(st.getProperty("origin.y", "0")), Integer.parseInt(st.getProperty("origin.z")));
                dim = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                        ResourceLocation.parse(st.getProperty("dim", "minecraft:overworld"))));
                count = Integer.parseInt(st.getProperty("jarCount", "300"));
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Estado del selftest ilegible; se usa la posición del jugador", e);
            origin = null;
            dim = null;
        }
        if (origin == null || dim == null) {
            if (player == null) return 0;
            dim = player.serverLevel();
            origin = player.blockPosition();
        }
        SelfTestArena zone = new SelfTestArena(dim, origin);
        int chests = 0;
        try {
            chests = Integer.parseInt(st.getProperty("chestCount", "0"));
        } catch (NumberFormatException ignored) {
            // sin cofres guardados
        }
        int span = Math.max(count, chests);
        // Las bolas de los aliados guardados vuelven al jugador antes de quitar los cofres; sin jugador se dejan.
        boolean includeChests = player != null;
        if (includeChests) {
            for (ItemStack ball : zone.takeChestItems(span)) {
                if (!player.addItem(ball)) player.drop(ball, false);
            }
        }
        return zone.cleanRow(span, includeChests) + zone.reset();
    }

    /** Elimina del mundo los blancos y mobs de prueba. Devuelve cuántos. */
    public static int cleanEntities(ServerLevel level) {
        List<? extends Entity> found = level.getEntities(EntityTypeTest.forClass(Entity.class),
                e -> e.getTags().contains(SelfTestContext.DUMMY_TAG) || e.getPersistentData().getBoolean(SelfTestContext.SUBJECT_KEY));
        found.forEach(Entity::discard);
        return found.size();
    }

    // ---------------------------------------------------------------------------------------------
    // Tick
    // ---------------------------------------------------------------------------------------------

    public ServerPlayer owner() { return player; }

    public UUID ownerId() { return ownerId; }

    public SelfTestReport report() { return report; }

    public int done() { return idx; }

    public int total() { return queue.size(); }

    public String currentMob() { return idx < queue.size() ? idOf(queue.get(idx)) : "-"; }

    public String currentStep() { return currentStepId; }

    public void tick() {
        if (finished) return;
        ServerPlayer p = server.getPlayerList().getPlayer(ownerId);
        if (p == null || p != player || p.isRemoved() || !p.isAlive() || p.serverLevel() != level) {
            abort("jugador desconectado, muerto o en otra dimensión", "aborted");
            return;
        }
        try {
            tickInner();
        } catch (Throwable t) {
            crash(t);
        }
    }

    private void tickInner() {
        if (ctx == null) {
            if (idx >= queue.size()) {
                finish();
            } else {
                startMob();
            }
            return;
        }
        SelfTestStep step = steps.get(stepIdx);
        currentStepId = step.id();
        if (!began) {
            SelfTestStep.Verdict gate = gate(step);
            if (gate != null) {
                complete(step, gate, 0);
                return;
            }
            began = true;
            stepTick = 0;
            try {
                step.begin(ctx);
            } catch (Exception e) {
                complete(step, failFrom(e), 0);
                return;
            }
        }
        SelfTestStep.Verdict verdict;
        try {
            verdict = step.poll(ctx, stepTick);
        } catch (Exception e) {
            verdict = failFrom(e);
        }
        if (verdict == null) {
            stepTick++;
            if (stepTick > step.timeoutTicks()) {
                try {
                    verdict = step.onTimeout(ctx);
                } catch (Exception e) {
                    verdict = failFrom(e);
                }
            }
        }
        mobTicks++;
        if (verdict == null && mobTicks > WATCHDOG_TICKS) {
            verdict = SelfTestStep.Verdict.fail("el mob superó el límite de " + WATCHDOG_TICKS + " ticks; se abandonan sus pasos restantes");
            watchdogTripped = true;
        }
        if (verdict != null) {
            complete(step, verdict, stepTick);
        }
    }

    @Nullable
    private SelfTestStep.Verdict gate(SelfTestStep step) {
        if (step.need() == SelfTestStep.Need.BALL && ctx.ball.isEmpty()) {
            return SelfTestStep.Verdict.skip("sin bola (la captura no funcionó)");
        }
        if (step.need() == SelfTestStep.Need.RELEASE && !ctx.releaseOk) {
            return SelfTestStep.Verdict.skip("sin mob liberado (el despliegue no funcionó)");
        }
        return null;
    }

    private SelfTestStep.Verdict failFrom(Exception e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        report.detail("[" + (ctx != null ? ctx.typeId : "?") + " / " + currentStepId + "] " + sw);
        return SelfTestStep.Verdict.fail("excepción " + e.getClass().getSimpleName() + ": " + e.getMessage());
    }

    private void startMob() {
        EntityType<?> type = queue.get(idx);
        String id = idOf(type);
        arena.reset();
        ctx = new SelfTestContext(server, level, player, type, id, origin, placedJars, arena);
        steps = MobTestSteps.build(quick);
        stepIdx = 0;
        began = false;
        mobTicks = 0;
        watchdogTripped = false;
        mobWorst = SelfTestStatus.SKIP;
        report.markStart(id);
        recordStats(type, id);
        if (idx % 10 == 0) {
            player.sendSystemMessage(Component.translatable("message.pokecraft.selftest.progress", idx, queue.size(), id));
        }
    }

    /**
     * Guarda los atributos y datos del tipo para el {@code mobs.csv}. Nunca debe tumbar la prueba: si algo falla (un mob
     * de mod con constructor problemático) se anota el error en una columna y se sigue.
     */
    private void recordStats(EntityType<?> type, String id) {
        try {
            report.recordStats(id, MobStatsProbe.collect(type, level));
        } catch (Exception | LinkageError e) {
            report.detail("[" + id + " / stats] " + e);
            report.recordStats(id, Map.of("selftest.stats_error", String.valueOf(e)));
        }
    }

    private void complete(SelfTestStep step, SelfTestStep.Verdict verdict, int ticks) {
        try {
            step.cleanup(ctx);
        } catch (RuntimeException e) {
            LOGGER.warn("Fallo limpiando el paso {}", step.id(), e);
        }
        report.recordStep(ctx.typeId, step.id(), verdict.status(), ticks, verdict.detail());
        mobWorst = mobWorst.worse(verdict.status());
        stepIdx++;
        began = false;
        if (stepIdx >= steps.size() || watchdogTripped) {
            finishMob();
        }
    }

    private void finishMob() {
        ctx.cleanup();
        if (ctx.jarPlaced && ctx.jarBlockPos != null && ctx.entityTag != null) {
            jars.add(new JarRecord(ctx.jarBlockPos, ctx.entityTag.copy(), ctx.type.getDescription()));
        }
        String repaired = repairJars();
        if (!repaired.isEmpty()) {
            report.recordStep(ctx.typeId, "jar_integrity", SelfTestStatus.WARN, 0,
                    "este mob destruyó o vació tarros ya colocados (reparados): " + repaired);
            mobWorst = mobWorst.worse(SelfTestStatus.WARN);
        }
        report.markEnd(ctx.typeId, mobWorst.toString());
        if (ctx.jarPlaced) placedJars++;
        ctx = null;
        idx++;
        applyEnvironment(); // por si el mob cambió la hora o el clima
        report.writeReport(false, totalForReport, "en curso");
    }

    /** Repara los tarros cargados que hayan desaparecido o quedado vacíos. Devuelve sus posiciones. */
    private String repairJars() {
        List<String> fixed = new ArrayList<>();
        for (JarRecord jar : jars) {
            if (!level.isLoaded(jar.pos())) continue;
            boolean ok = level.getBlockState(jar.pos()).is(PokeCraftMod.MOB_JAR_BLOCK.get())
                    && level.getBlockEntity(jar.pos()) instanceof MobJarBlockEntity be && be.hasStoredEntity();
            if (ok) continue;
            level.setBlock(jar.pos(), PokeCraftMod.MOB_JAR_BLOCK.get().defaultBlockState(), 3);
            if (level.getBlockEntity(jar.pos()) instanceof MobJarBlockEntity be) {
                be.setStoredEntityTag(jar.tag().copy());
                be.setCustomName(jar.name());
            }
            fixed.add(jar.pos().toShortString());
        }
        return String.join(" | ", fixed);
    }

    // ---------------------------------------------------------------------------------------------
    // Final, parada y crash
    // ---------------------------------------------------------------------------------------------

    private void shutdown() {
        finished = true;
        if (ctx != null) {
            try {
                ctx.cleanup();
            } catch (RuntimeException e) {
                LOGGER.warn("Fallo en la limpieza final del selftest", e);
            }
        }
        cleanEntities(level);
        if (arena != null) arena.reset(); // deja la zona de pruebas limpia y plana
        restoreState(server, player);
        if (current == this) current = null;
    }

    private void finish() {
        shutdown();
        report.writeReport(true, totalForReport, null);
        SelfTestReport.Counts c = report.counts();
        player.sendSystemMessage(Component.translatable("message.pokecraft.selftest.finished",
                c.ok(), c.warn(), c.fail(), c.crash(), report.reportPathForChat()));
    }

    /** Parada ordenada (por el usuario o por una condición como desconexión). {@code kind}: "stopped" o "aborted". */
    public void abort(String reason, String kind) {
        if (finished) return;
        shutdown();
        report.writeReport(false, totalForReport, reason);
        if (kind.equals("stopped")) {
            player.sendSystemMessage(Component.translatable("message.pokecraft.selftest.stopped", report.reportPathForChat()));
        } else {
            player.sendSystemMessage(Component.translatable("message.pokecraft.selftest.aborted", reason, report.reportPathForChat()));
        }
    }

    /** El servidor se está cerrando con la prueba en marcha (cierre del mundo, o crash del juego). */
    public void interrupted() {
        if (finished) return;
        String id = ctx != null ? ctx.typeId : null;
        Path crashFile = SelfTestReport.findCrashReport(startMillis);
        finished = true;
        try {
            if (ctx != null) ctx.cleanup();
        } catch (RuntimeException e) {
            LOGGER.warn("Fallo en la limpieza del selftest al cerrar", e);
        }
        if (id != null && crashFile != null) {
            report.recordCrash(id, crashFile);
        }
        cleanEntities(level);
        restoreState(server, player);
        report.writeReport(false, totalForReport, crashFile != null
                ? "el servidor se cerró por un crash: " + crashFile
                : "el servidor se cerró con la prueba en marcha (reanuda con /pokecraft selftest resume)");
        if (current == this) current = null;
    }

    private void crash(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        String id = ctx != null ? ctx.typeId : "(ninguno)";
        LOGGER.error("Crash en el selftest durante {} / {}", id, currentStepId, t);
        report.detail("[CRASH " + id + " / " + currentStepId + "] " + sw);
        try {
            Files.writeString(report.dir().resolve("crash-report.txt"),
                    "POKECRAFT SELFTEST - CRASH\nMob: " + id + "\nPaso: " + currentStepId + "\n\n" + sw);
        } catch (IOException e) {
            LOGGER.error("No se pudo escribir crash-report.txt", e);
        }
        if (ctx != null) {
            report.recordStep(id, currentStepId.isEmpty() ? "crash" : currentStepId, SelfTestStatus.FAIL, stepTick,
                    "CRASH: " + t);
            report.markEnd(id, "CRASH");
            ctx = null;
        }
        shutdown();
        report.writeReport(false, totalForReport, "detenido por un crash en " + id + " (ver crash-report.txt)");
        player.sendSystemMessage(Component.translatable("message.pokecraft.selftest.crash", id,
                "pokecraft-selftest/" + report.runName() + "/crash-report.txt"));
    }
}
