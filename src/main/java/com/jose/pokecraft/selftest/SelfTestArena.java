package com.jose.pokecraft.selftest;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * La zona de pruebas: se muestrea una columna del terreno extraplano al empezar y, antes de cada paso, se restaura
 * todo el cuadrado a su alrededor a ese estado (suelo igual que el original, aire hasta {@link #HEIGHT} bloques por
 * encima). Así los bloques que generen o destruyan los mobs (magma, fuego, cráteres...) no afectan a la prueba
 * siguiente. Los tarros se colocan lejos, detrás de una barrera de bedrock.
 */
public final class SelfTestArena {
    /** Radio (en bloques) del cuadrado que se restaura alrededor del jugador. */
    public static final int RADIUS = 24;
    /** Altura sobre el suelo que se deja libre de bloques. */
    public static final int HEIGHT = 40;
    /** Altura de la barrera de bedrock sobre el suelo. */
    public static final int WALL_HEIGHT = 20;
    /** Distancia (hacia el norte) a la que está la barrera y a la que quedan los tarros. */
    public static final int WALL_OFFSET = 28;
    public static final int JAR_OFFSET = 31;
    /** Fila de cofres con las bolas de los aliados del jugador: detrás de la barrera y de los tarros. */
    public static final int CHEST_OFFSET = 34;

    /** Sin actualizaciones de vecinos ni drops: solo cliente + forma conocida. */
    private static final int FLAGS = 2 | 16;

    private final ServerLevel level;
    private final BlockPos origin;
    private final int minY;
    private final int topY;
    private final BlockState[] layers;

    public SelfTestArena(ServerLevel level, BlockPos origin) {
        this.level = level;
        this.origin = origin;
        this.minY = level.getMinBuildHeight();
        int sx = origin.getX() + 4;
        int sz = origin.getZ();
        level.getChunkAt(new BlockPos(sx, 0, sz));
        this.topY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz);
        this.layers = new BlockState[Math.max(0, topY - minY)];
        for (int y = minY; y < topY; y++) {
            layers[y - minY] = level.getBlockState(new BlockPos(sx, y, sz));
        }
    }

    /** Restaura el cuadrado de pruebas. Devuelve cuántos bloques se cambiaron. */
    public int reset() {
        int changed = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int x = origin.getX() - RADIUS; x <= origin.getX() + RADIUS; x++) {
            for (int z = origin.getZ() - RADIUS; z <= origin.getZ() + RADIUS; z++) {
                for (int y = minY; y < topY; y++) {
                    pos.set(x, y, z);
                    BlockState want = layers[y - minY];
                    if (level.getBlockState(pos) != want) {
                        level.setBlock(pos, want, FLAGS);
                        changed++;
                    }
                }
                for (int y = topY; y <= topY + HEIGHT; y++) {
                    pos.set(x, y, z);
                    if (!level.getBlockState(pos).isAir()) {
                        level.setBlock(pos, air, FLAGS);
                        changed++;
                    }
                }
            }
        }
        return changed;
    }

    /** Quita lo que haya sobre el suelo en la fila de tarros (restos de ejecuciones anteriores). */
    public void clearJarRow(int count) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int z = origin.getZ() - JAR_OFFSET;
        for (int x = origin.getX(); x <= origin.getX() + 2 * count + 1; x++) {
            level.getChunkAt(new BlockPos(x, 0, z));
            for (int y = topY; y <= topY + 4; y++) {
                pos.set(x, y, z);
                if (!level.getBlockState(pos).isAir()) {
                    level.setBlock(pos, air, FLAGS);
                }
            }
        }
    }

    /**
     * Quita tarros y barrera de bedrock de una ejecución (cargue o no la zona: fuerza la carga de cada chunk) y deja el
     * suelo como el original. Recorre {@code count} mobs de ancho (2 bloques por tarro). Incluye la fila antigua
     * de tarros (8 bloques al norte) solo por encima del suelo. Devuelve cuántos bloques se cambiaron.
     */
    public int cleanRow(int count) {
        return cleanRow(count, true);
    }

    /** Como {@link #cleanRow(int)}; con {@code includeChests} false deja intacta la fila de cofres. */
    public int cleanRow(int count, boolean includeChests) {
        int changed = 0;
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int fromX = origin.getX() - 1;
        int toX = origin.getX() + 2 * count + 2;
        int[] rows = includeChests
                ? new int[] {origin.getZ() - JAR_OFFSET, origin.getZ() - WALL_OFFSET, origin.getZ() - WALL_OFFSET - 1, origin.getZ() - CHEST_OFFSET}
                : new int[] {origin.getZ() - JAR_OFFSET, origin.getZ() - WALL_OFFSET, origin.getZ() - WALL_OFFSET - 1};
        for (int x = fromX; x <= toX; x++) {
            for (int z : rows) {
                level.getChunkAt(new BlockPos(x, 0, z));
                for (int y = minY; y <= topY + WALL_HEIGHT + 4; y++) {
                    pos.set(x, y, z);
                    BlockState want = y < topY ? layers[y - minY] : air;
                    if (level.getBlockState(pos) != want) {
                        level.setBlock(pos, want, FLAGS);
                        changed++;
                    }
                }
            }
            int legacyZ = origin.getZ() - 8;
            level.getChunkAt(new BlockPos(x, 0, legacyZ));
            for (int y = topY; y <= topY + 4; y++) {
                pos.set(x, y, legacyZ);
                if (!level.getBlockState(pos).isAir()) {
                    level.setBlock(pos, air, FLAGS);
                    changed++;
                }
            }
        }
        return changed;
    }

    /** Barrera de bedrock (2 de grosor) desde el fondo del mundo hasta {@link #WALL_HEIGHT} sobre el suelo. */
    public void buildWall(int fromX, int toX) {
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = fromX; x <= toX; x++) {
            for (int dz = 0; dz < 2; dz++) {
                int z = origin.getZ() - WALL_OFFSET - dz;
                level.getChunkAt(new BlockPos(x, 0, z));
                for (int y = minY; y <= topY + WALL_HEIGHT; y++) {
                    pos.set(x, y, z);
                    if (level.getBlockState(pos) != bedrock) {
                        level.setBlock(pos, bedrock, FLAGS);
                    }
                }
            }
        }
    }

    private BlockPos chestPos(int slot) {
        return new BlockPos(origin.getX() + 2 * slot, topY, origin.getZ() - CHEST_OFFSET);
    }

    /**
     * Guarda los objetos en cofres de la fila detrás de la barrera (reutiliza los que ya haya con hueco y coloca
     * los que hagan falta). Construye también la barrera de bedrock delante de ellos. Devuelve cuántos cofres hay.
     */
    public int storeInChests(List<ItemStack> items) {
        if (items.isEmpty()) return 0;
        int chestsNeeded = (items.size() + 26) / 27 + 8;
        buildWall(origin.getX() - 1, origin.getX() + 2 * chestsNeeded + 1);
        int idx = 0;
        int slot = 0;
        int used = 0;
        while (idx < items.size()) {
            BlockPos pos = chestPos(slot);
            level.getChunkAt(pos);
            if (!level.getBlockState(pos).is(Blocks.CHEST)) {
                level.setBlock(pos, Blocks.CHEST.defaultBlockState(), FLAGS);
            }
            if (level.getBlockEntity(pos) instanceof Container chest) {
                for (int i = 0; i < chest.getContainerSize() && idx < items.size(); i++) {
                    if (chest.getItem(i).isEmpty()) chest.setItem(i, items.get(idx++));
                }
                chest.setChanged();
                used = slot + 1;
            }
            slot++;
            if (slot > 4000) break;
        }
        return used;
    }

    /** Vacía los cofres de la fila (en un ancho de {@code count} mobs) y devuelve su contenido. */
    public List<ItemStack> takeChestItems(int count) {
        List<ItemStack> out = new ArrayList<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int z = origin.getZ() - CHEST_OFFSET;
        for (int x = origin.getX() - 1; x <= origin.getX() + 2 * count + 2; x++) {
            level.getChunkAt(new BlockPos(x, 0, z));
            pos.set(x, topY, z);
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof Container chest) {
                for (int i = 0; i < chest.getContainerSize(); i++) {
                    ItemStack st = chest.getItem(i);
                    if (!st.isEmpty()) {
                        out.add(st.copy());
                        chest.setItem(i, ItemStack.EMPTY);
                    }
                }
                chest.setChanged();
            }
        }
        return out;
    }
}
