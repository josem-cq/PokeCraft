package com.jose.pokecraft.selftest;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.item.PokeballItem;
import com.jose.pokecraft.level.MobLevelManager;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Estado y utilidades de la prueba de UN mob: arena, sujeto, blanco de prueba, manos e inventario del jugador. */
public final class SelfTestContext {
    /** Etiqueta de los blancos de prueba (cerdos sin IA). */
    public static final String DUMMY_TAG = "pokecraft_selftest_dummy";
    /** Marca en los datos persistentes del mob liberado para localizarlo (viaja con bolas y tarros; es inocua). */
    public static final String SUBJECT_KEY = "PokeCraftSelfTestSubject";

    public final MinecraftServer server;
    public final ServerLevel level;
    public final ServerPlayer player;
    public final EntityType<?> type;
    public final String typeId;
    public final BlockPos origin;
    public final int jarSlot;

    public ItemStack ball = ItemStack.EMPTY;
    @Nullable
    public CompoundTag entityTag;
    public boolean releaseOk;
    public boolean jarPlaced;

    @Nullable
    private Entity subject;
    @Nullable
    private LivingEntity dummy;

    public SelfTestContext(MinecraftServer server, ServerLevel level, ServerPlayer player, EntityType<?> type,
                           String typeId, BlockPos origin, int jarSlot) {
        this.server = server;
        this.level = level;
        this.player = player;
        this.type = type;
        this.typeId = typeId;
        this.origin = origin;
        this.jarSlot = jarSlot;
    }

    // ---------------------------------------------------------------------------------------------
    // Arena
    // ---------------------------------------------------------------------------------------------

    private BlockPos ground(int x, int z) {
        level.getChunkAt(new BlockPos(x, 0, z)); // fuerza la carga del chunk (los tarros pueden quedar lejos)
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new BlockPos(x, y, z);
    }

    /** Donde aparece/se libera el mob de prueba: 4 bloques al este del jugador. */
    public BlockPos subjectPos() {
        return ground(origin.getX() + 4, origin.getZ());
    }

    /** Blanco de prueba: 6 bloques al sur del mob. */
    public BlockPos dummyPos() {
        return ground(origin.getX() + 4, origin.getZ() + 6);
    }

    /** Tarro final de este mob: una línea a lo largo de X, 8 bloques al norte del jugador, cada 2 bloques. */
    public BlockPos jarPos() {
        return ground(origin.getX() + 2 * jarSlot, origin.getZ() - 8);
    }

    // ---------------------------------------------------------------------------------------------
    // Sujeto (el mob liberado) y blanco
    // ---------------------------------------------------------------------------------------------

    @Nullable
    public Entity subject() {
        return subject;
    }

    @Nullable
    public Mob subjectMob() {
        return subject instanceof Mob mob ? mob : null;
    }

    /** Libera un mob nuevo desde la bola capturada (descarta el anterior). Null si no se pudo. */
    @Nullable
    public Entity spawnSubject() {
        return entityTag == null ? null : spawnSubjectFrom(entityTag);
    }

    /** Libera un mob desde un NBT de entidad guardada con el flujo real del mod ({@code releaseEntity}). */
    @Nullable
    public Entity spawnSubjectFrom(CompoundTag source) {
        discardSubject();
        CompoundTag tag = source.copy();
        tag.remove("UUID");
        CompoundTag persistent = tag.contains(MobOrderManager.ENTITY_PERSISTENT_TAG, Tag.TAG_COMPOUND)
                ? tag.getCompound(MobOrderManager.ENTITY_PERSISTENT_TAG) : new CompoundTag();
        persistent.putBoolean(SUBJECT_KEY, true);
        tag.put(MobOrderManager.ENTITY_PERSISTENT_TAG, persistent);

        BlockPos pos = subjectPos();
        if (!PokeballItem.releaseEntity(level, tag, pos, player)) {
            return null;
        }
        List<Entity> found = level.getEntities((Entity) null, new AABB(pos).inflate(10.0D),
                e -> !e.isRemoved() && e.getPersistentData().getBoolean(SUBJECT_KEY));
        if (found.isEmpty()) {
            return null;
        }
        subject = found.get(0);
        return subject;
    }

    public void discardSubject() {
        if (subject != null && !subject.isRemoved()) {
            subject.discard();
        }
        subject = null;
    }

    /** Cerdo sin IA con 6 de vida: no contraataca y muere rápido. */
    @Nullable
    public LivingEntity spawnDummy() {
        discardDummy();
        Pig pig = EntityType.PIG.create(level);
        if (pig == null) return null;
        BlockPos pos = dummyPos();
        pig.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0F, 0.0F);
        pig.setNoAi(true);
        AttributeInstance max = pig.getAttribute(Attributes.MAX_HEALTH);
        if (max != null) max.setBaseValue(6.0D);
        pig.setHealth(6.0F);
        pig.addTag(DUMMY_TAG);
        pig.setPersistenceRequired();
        pig.setSilent(true);
        level.addFreshEntity(pig);
        dummy = pig;
        return pig;
    }

    @Nullable
    public LivingEntity dummy() {
        return dummy;
    }

    public void discardDummy() {
        if (dummy != null && !dummy.isRemoved()) {
            dummy.discard();
        }
        dummy = null;
    }

    // ---------------------------------------------------------------------------------------------
    // Manos, inventario y eventos
    // ---------------------------------------------------------------------------------------------

    public void clearHands() {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
    }

    /** Deja solo {@code main} en la mano principal (la secundaria vacía). */
    public void holdOnly(ItemStack main) {
        player.setItemInHand(InteractionHand.MAIN_HAND, main);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
    }

    public List<ItemStack> snapshotInventory() {
        Inventory inv = player.getInventory();
        List<ItemStack> list = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            list.add(inv.getItem(i).copy());
        }
        return list;
    }

    /**
     * Saca del inventario la bola llena que apareció tras una acción (slot que estaba vacío y ahora tiene un mob).
     * Si el inventario estaba lleno y la bola cayó al suelo, la recoge de ahí. Nunca toca bolas del jugador.
     */
    @Nullable
    public ItemStack takeNewBall(List<ItemStack> before) {
        Inventory inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize() && i < before.size(); i++) {
            ItemStack now = inv.getItem(i);
            if (before.get(i).isEmpty() && !now.isEmpty() && MobLevelManager.hasCapturedMob(now)) {
                ItemStack taken = now.copy();
                inv.setItem(i, ItemStack.EMPTY);
                return taken;
            }
        }
        List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(4.0D),
                ie -> MobLevelManager.hasCapturedMob(ie.getItem()));
        if (!drops.isEmpty()) {
            ItemStack taken = drops.get(0).getItem().copy();
            drops.get(0).discard();
            return taken;
        }
        return null;
    }

    public static Item ballItem(PokeballItem.Tier tier) {
        return switch (tier) {
            case POKEBALL -> PokeCraftMod.POKEBALL.get();
            case GREATBALL -> PokeCraftMod.GREATBALL.get();
            case SUPERBALL -> PokeCraftMod.SUPERBALL.get();
            case ULTRABALL -> PokeCraftMod.ULTRABALL.get();
            case MASTERBALL -> PokeCraftMod.MASTERBALL.get();
        };
    }

    /** Publica un evento en el bus del juego, igual que lo haría el servidor. */
    public <E extends Event> E post(E event) {
        return NeoForge.EVENT_BUS.post(event);
    }

    /** Limpieza final del mob: nada de la prueba debe quedar suelto en el mundo ni en las manos. */
    public void cleanup() {
        discardSubject();
        discardDummy();
        clearHands();
        player.setShiftKeyDown(false);
        level.getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(16.0D),
                ie -> MobLevelManager.hasCapturedMob(ie.getItem())).forEach(Entity::discard);
    }
}
