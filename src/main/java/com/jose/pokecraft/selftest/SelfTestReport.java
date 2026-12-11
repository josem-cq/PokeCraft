package com.jose.pokecraft.selftest;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Todo lo que el selftest guarda en disco, en {@code <juego>/pokecraft-selftest/<ejecución>/}:
 * <ul>
 *   <li>{@code journal.tsv}: START/END de cada mob (se escribe y cierra en el acto: sobrevive a un crash).</li>
 *   <li>{@code steps.tsv}: un resultado por paso.</li>
 *   <li>{@code stats.tsv}: atributos y datos de cada mob (clave/valor), ver {@link MobStatsProbe}.</li>
 *   <li>{@code details.log}: trazas completas de excepciones.</li>
 *   <li>{@code report.txt}: informe legible (se reescribe tras cada mob).</li>
 *   <li>{@code mobs.csv}: una fila por mob y una columna por dato/atributo, para ordenar y filtrar en una hoja de
 *       cálculo (se reescribe junto con {@code report.txt}).</li>
 *   <li>{@code backup.dat}: PokéDex y manos del jugador originales, para restaurarlas aunque el juego se cierre.</li>
 * </ul>
 * Además {@code pokecraft-selftest/state.properties} guarda la última ejecución y las reglas originales del mundo.
 * El texto de los ficheros es diagnóstico (no es texto de interfaz).
 */
public final class SelfTestReport {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final Path ROOT = FMLPaths.GAMEDIR.get().resolve("pokecraft-selftest");

    /** Separador del CSV. Con Excel en configuración regional española cámbialo a ';'. */
    public static final char CSV_DELIMITER = ',';

    private final Path dir;

    public SelfTestReport(Path dir) {
        this.dir = dir;
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            LOGGER.error("No se pudo crear {}", dir, e);
        }
    }

    public static SelfTestReport create() {
        String name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        return new SelfTestReport(ROOT.resolve(name));
    }

    /** La última ejecución registrada en el estado, o null. */
    @Nullable
    public static SelfTestReport openLast() {
        String run = readState().getProperty("run");
        if (run == null || run.isBlank()) return null;
        Path path = ROOT.resolve(run);
        return Files.isDirectory(path) ? new SelfTestReport(path) : null;
    }

    public Path dir() { return dir; }

    public Path reportFile() { return dir.resolve("report.txt"); }

    public Path statsCsvFile() { return dir.resolve("mobs.csv"); }

    public Path backupFile() { return dir.resolve("backup.dat"); }

    public String runName() { return dir.getFileName().toString(); }

    /** Ruta del informe relativa a la carpeta del juego, para mostrarla en el chat. */
    public String reportPathForChat() {
        return "pokecraft-selftest/" + runName() + "/report.txt";
    }

    // ---------------------------------------------------------------------------------------------
    // Estado global
    // ---------------------------------------------------------------------------------------------

    public static Properties readState() {
        Properties props = new Properties();
        Path file = ROOT.resolve("state.properties");
        if (Files.exists(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (IOException e) {
                LOGGER.error("No se pudo leer el estado del selftest", e);
            }
        }
        return props;
    }

    public static void writeState(Properties props) {
        try {
            Files.createDirectories(ROOT);
            try (Writer writer = Files.newBufferedWriter(ROOT.resolve("state.properties"), StandardCharsets.UTF_8)) {
                props.store(writer, "PokeCraft selftest");
            }
        } catch (IOException e) {
            LOGGER.error("No se pudo escribir el estado del selftest", e);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Diario y pasos
    // ---------------------------------------------------------------------------------------------

    private void append(String file, String line) {
        try {
            Files.writeString(dir.resolve(file), line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOGGER.error("No se pudo escribir {}", file, e);
        }
    }

    private static String clean(String text) {
        return text == null ? "" : text.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    public void markStart(String mobId) {
        append("journal.tsv", System.currentTimeMillis() + "\tSTART\t" + mobId);
    }

    public void markEnd(String mobId, String status) {
        append("journal.tsv", System.currentTimeMillis() + "\tEND\t" + mobId + "\t" + status);
    }

    public void recordStep(String mobId, String step, SelfTestStatus status, long ticks, String detail) {
        append("steps.tsv", mobId + "\t" + step + "\t" + status + "\t" + ticks + "\t" + clean(detail));
    }

    /** Guarda los datos de un mob (columna -> valor) en {@code stats.tsv}; el CSV se construye a partir de él. */
    public void recordStats(String mobId, Map<String, String> values) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (sb.length() > 0) sb.append(System.lineSeparator());
            sb.append(mobId).append('\t').append(clean(e.getKey())).append('\t').append(clean(e.getValue()));
        }
        if (sb.length() > 0) append("stats.tsv", sb.toString());
    }

    public void detail(String text) {
        append("details.log", text);
    }

    private List<String[]> readTsv(String file, int cols) {
        List<String[]> rows = new ArrayList<>();
        Path path = dir.resolve(file);
        if (!Files.exists(path)) return rows;
        try {
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) rows.add(line.split("\t", cols));
            }
        } catch (IOException e) {
            LOGGER.error("No se pudo leer {}", file, e);
        }
        return rows;
    }

    /** Ids de mob ya terminados (con END, incluidos los que acabaron en CRASH). */
    public Set<String> finishedIds() {
        Set<String> done = new HashSet<>();
        for (String[] row : readTsv("journal.tsv", 4)) {
            if (row.length >= 3 && row[1].equals("END")) done.add(row[2]);
        }
        return done;
    }

    /** Mob cuyo START no tiene END (el juego se cerró o crasheó durante su prueba): {id, millis}, o null. */
    @Nullable
    public String[] dangling() {
        Map<String, String> open = new LinkedHashMap<>();
        for (String[] row : readTsv("journal.tsv", 4)) {
            if (row.length < 3) continue;
            if (row[1].equals("START")) open.put(row[2], row[0]);
            else if (row[1].equals("END")) open.remove(row[2]);
        }
        if (open.isEmpty()) return null;
        Map.Entry<String, String> last = null;
        for (Map.Entry<String, String> e : open.entrySet()) last = e;
        return new String[]{last.getKey(), last.getValue()};
    }

    /** Registra que el mob {@code id} terminó en crash del juego (o cierre inesperado). */
    public void recordCrash(String id, @Nullable Path crashFile) {
        String detail = crashFile != null
                ? "El juego se cerró durante la prueba de este mob. Informe de crash del juego: " + crashFile
                : "El juego se cerró durante la prueba de este mob (no se encontró un informe en crash-reports).";
        recordStep(id, "crash", SelfTestStatus.FAIL, 0, detail);
        markEnd(id, "CRASH");
    }

    /** El informe de crash del juego más reciente creado desde {@code sinceMillis}, o null. */
    @Nullable
    public static Path findCrashReport(long sinceMillis) {
        Path crashDir = FMLPaths.GAMEDIR.get().resolve("crash-reports");
        if (!Files.isDirectory(crashDir)) return null;
        try (Stream<Path> files = Files.list(crashDir)) {
            Path best = null;
            long bestTime = Long.MIN_VALUE;
            for (Path p : (Iterable<Path>) files::iterator) {
                long t = Files.getLastModifiedTime(p).toMillis();
                if (t >= sinceMillis - 2000L && t > bestTime) {
                    best = p;
                    bestTime = t;
                }
            }
            return best;
        } catch (IOException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Informe
    // ---------------------------------------------------------------------------------------------

    public record Counts(int ok, int warn, int fail, int crash, int skip, int tested) {}

    /** Resultado por mob, en orden de aparición. */
    private Map<String, SelfTestStatus> mobStatuses(Set<String> crashed) {
        Map<String, SelfTestStatus> map = new LinkedHashMap<>();
        for (String[] row : readTsv("steps.tsv", 5)) {
            if (row.length < 3) continue;
            SelfTestStatus s = SelfTestStatus.valueOf(row[2]);
            map.merge(row[0], s, SelfTestStatus::worse);
        }
        for (String[] row : readTsv("journal.tsv", 4)) {
            if (row.length >= 4 && row[1].equals("END") && row[3].equals("CRASH")) crashed.add(row[2]);
        }
        return map;
    }

    public Counts counts() {
        Set<String> crashed = new HashSet<>();
        int ok = 0, warn = 0, fail = 0, skip = 0;
        for (Map.Entry<String, SelfTestStatus> e : mobStatuses(crashed).entrySet()) {
            if (crashed.contains(e.getKey())) continue;
            switch (e.getValue()) {
                case PASS -> ok++;
                case WARN -> warn++;
                case FAIL -> fail++;
                case SKIP -> skip++;
            }
        }
        int total = ok + warn + fail + skip + crashed.size();
        return new Counts(ok, warn, fail, crashed.size(), skip, total);
    }

    /**
     * Reescribe {@code report.txt}.
     *
     * @param complete  true si se probaron todos los mobs de la cola
     * @param total     mobs de la cola completa (0 si se desconoce)
     * @param note      motivo de la interrupción (o null)
     */
    public void writeReport(boolean complete, int total, @Nullable String note) {
        Set<String> crashed = new HashSet<>();
        Map<String, SelfTestStatus> statuses = mobStatuses(crashed);
        List<String[]> steps = readTsv("steps.tsv", 5);
        Counts c = counts();

        StringBuilder sb = new StringBuilder();
        sb.append("=== POKECRAFT SELFTEST ===\n");
        sb.append("Ejecución: ").append(runName()).append('\n');
        sb.append("CSV por mob (atributos y datos): mobs.csv\n");
        sb.append("Estado: ").append(complete ? "COMPLETO" : "INCOMPLETO").append('\n');
        if (note != null) sb.append("Motivo: ").append(note).append('\n');
        sb.append("Mobs probados: ").append(c.tested());
        if (total > 0) sb.append(" de ").append(total);
        sb.append('\n');
        sb.append("Resumen: OK ").append(c.ok()).append(" | AVISOS ").append(c.warn())
                .append(" | FALLOS ").append(c.fail()).append(" | CRASH ").append(c.crash())
                .append(" | SIN PRUEBAS ").append(c.skip()).append("\n\n");

        sb.append("--- Mobs con problemas ---\n");
        boolean any = false;
        for (Map.Entry<String, SelfTestStatus> e : statuses.entrySet()) {
            String id = e.getKey();
            boolean isCrash = crashed.contains(id);
            if (!isCrash && e.getValue() != SelfTestStatus.FAIL && e.getValue() != SelfTestStatus.WARN) continue;
            any = true;
            sb.append(isCrash ? "[CRASH] " : "[" + e.getValue() + "] ").append(id).append('\n');
            for (String[] row : steps) {
                if (row.length < 5 || !row[0].equals(id)) continue;
                if (row[2].equals("FAIL") || row[2].equals("WARN")) {
                    sb.append("    - ").append(row[1]).append(" ").append(row[2]).append(": ").append(row[4]).append('\n');
                }
            }
        }
        if (!any) sb.append("(ninguno)\n");

        sb.append("\n--- Detalle por mob ---\n");
        for (Map.Entry<String, SelfTestStatus> e : statuses.entrySet()) {
            String id = e.getKey();
            sb.append(id).append("  [").append(crashed.contains(id) ? "CRASH" : e.getValue().toString()).append("]\n");
            for (String[] row : steps) {
                if (row.length < 5 || !row[0].equals(id)) continue;
                sb.append("    ").append(row[1]).append(" ").append(row[2]).append(" (").append(row[3]).append(" ticks)");
                if (!row[4].isEmpty()) sb.append(" - ").append(row[4]);
                sb.append('\n');
            }
        }

        sb.append("\n--- Que NO cubre esta prueba ---\n");
        sb.append("Mesa de entrenamiento (menu, slots, pocion, bola de reserva), apariencia/renders/GUI,\n");
        sb.append("sincronizacion en multijugador, y combate de mobs acuaticos (se prueban en tierra).\n");
        sb.append("Trazas completas de excepciones: details.log\n");

        try {
            Files.writeString(reportFile(), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("No se pudo escribir el informe", e);
        }

        writeStatsCsv(statuses, crashed, steps);
    }

    // ---------------------------------------------------------------------------------------------
    // CSV por mob
    // ---------------------------------------------------------------------------------------------

    /**
     * Escribe {@code mobs.csv}: una fila por mob y una columna por dato. Las primeras columnas son el id, el mod, el
     * resultado del selftest y los pasos con aviso o fallo; después las de {@link MobStatsProbe#LEADING_COLUMNS} y por
     * último todas las demás en orden alfabético (atributos, tags de entidad, interfaces...). El NOMBRE de cada columna
     * dice dónde se guarda el dato en el juego y la celda es su valor; una celda vacía significa "este mob no lo tiene".
     */
    private void writeStatsCsv(Map<String, SelfTestStatus> statuses, Set<String> crashed, List<String[]> steps) {
        List<String[]> rows = readTsv("stats.tsv", 3);
        if (rows.isEmpty()) return;

        Map<String, Map<String, String>> perMob = new LinkedHashMap<>();
        Set<String> extra = new TreeSet<>();
        for (String[] row : rows) {
            if (row.length < 3) continue;
            perMob.computeIfAbsent(row[0], k -> new HashMap<>()).put(row[1], row[2]);
            if (!MobStatsProbe.LEADING_COLUMNS.contains(row[1])) extra.add(row[1]);
        }

        Map<String, List<String>> problems = new HashMap<>();
        for (String[] row : steps) {
            if (row.length >= 3 && (row[2].equals("FAIL") || row[2].equals("WARN"))) {
                problems.computeIfAbsent(row[0], k -> new ArrayList<>()).add(row[1] + ":" + row[2]);
            }
        }

        List<String> header = new ArrayList<>(List.of("mob_id", "mod", "selftest.status", "selftest.problem_steps"));
        int fixed = header.size();
        header.addAll(MobStatsProbe.LEADING_COLUMNS);
        header.addAll(extra);

        Set<String> ids = new LinkedHashSet<>(perMob.keySet());
        ids.addAll(statuses.keySet());

        StringBuilder sb = new StringBuilder();
        appendCsvLine(sb, header);
        for (String id : ids) {
            Map<String, String> data = perMob.getOrDefault(id, Map.of());
            List<String> cells = new ArrayList<>(header.size());
            int colon = id.indexOf(':');
            cells.add(id);
            cells.add(colon > 0 ? id.substring(0, colon) : "");
            SelfTestStatus status = statuses.get(id);
            cells.add(crashed.contains(id) ? "CRASH" : status != null ? status.toString() : "");
            cells.add(String.join(" ", problems.getOrDefault(id, List.of())));
            for (int i = fixed; i < header.size(); i++) {
                String column = header.get(i);
                String value = data.get(column);
                if (value == null) value = column.startsWith(MobStatsProbe.TAG_PREFIX) ? "0" : "";
                cells.add(value);
            }
            appendCsvLine(sb, cells);
        }

        try {
            Files.writeString(statsCsvFile(), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("No se pudo escribir mobs.csv", e);
        }
    }

    private static void appendCsvLine(StringBuilder sb, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) sb.append(CSV_DELIMITER);
            sb.append(csv(cells.get(i)));
        }
        sb.append('\n');
    }

    private static String csv(@Nullable String value) {
        if (value == null || value.isEmpty()) return "";
        boolean quote = value.indexOf(CSV_DELIMITER) >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        return quote ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }
}
