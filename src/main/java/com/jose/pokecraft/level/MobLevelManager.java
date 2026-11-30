package com.jose.pokecraft.level;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.ai.MobStatusDisplay;
import com.jose.pokecraft.item.CapturedBall;
import com.jose.pokecraft.item.PokeballItem;
import com.jose.pokecraft.pokedex.MobStrength;
import com.jose.pokecraft.pokedex.MobStrengthManager;
import com.jose.pokecraft.pokedex.StrengthClassifier;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.SuspiciousStewEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lógica del sistema de niveles de los aliados: XP, bonificaciones de atributos, equipamiento en el NBT de una
 * entidad guardada, poción permanente y bola de reserva.
 *
 * Dos formas de acceder a los datos (ver {@link MobLevelData}):
 *  - mob VIVO: {@link #readLive} / {@link #writeLive} sobre Entity#getPersistentData();
 *  - mob GUARDADO (NBT "CapturedEntity" de una bola/tarro): {@link #persistentOf} devuelve el compuesto "NeoForgeData".
 */
public final class MobLevelManager {
    /** Radio (bloques) alrededor de la víctima dentro del cual los aliados reciben la XP. */
    public static final double XP_RADIUS = 32.0D;

    // Bonificaciones lineales por nivel (0..8, sin restar 1; ajustables aquí).
    public static final double HEALTH_PER_LEVEL = 0.15D;   // +15 % de la vida base por nivel (ADD_MULTIPLIED_BASE): +120 % a nivel 8
    public static final double DAMAGE_PER_LEVEL = 0.15D;   // +15 % del ataque base por nivel (ADD_MULTIPLIED_BASE): +120 % a nivel 8
    public static final double ARMOR_PER_LEVEL = 0.5D;     // +0,5 de armadura por nivel (ADD_VALUE): +4 a nivel 8
    /** La golosina de XP da esta fracción de {@code multiplicador * fortaleza} (el coste del hito 1). */
    public static final double TREAT_XP_FACTOR = 0.75D;

    /** Fracción de la vida máxima con la que el mob sale de la bola de reserva tras un golpe letal. */
    public static final float RESERVE_REVIVE_FRACTION = 0.25F;
    /** Duración (ticks) con la que se renueva cada 40 ticks el efecto de la poción permanente. */

    private static final ResourceLocation ID_HEALTH = ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "level_health");
    private static final ResourceLocation ID_DAMAGE = ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "level_damage");
    private static final ResourceLocation ID_ARMOR = ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, "level_armor");

    private MobLevelManager() {}

    // ---------------------------------------------------------------------------------------------
    // Acceso a datos
    // ---------------------------------------------------------------------------------------------

    public static MobLevelData readLive(Mob mob) {
        return MobLevelData.read(mob.getPersistentData(), mob.registryAccess());
    }

    public static void writeLive(Mob mob, MobLevelData data) {
        data.write(mob.getPersistentData(), mob.registryAccess());
    }

    /** Datos persistentes ("NeoForgeData") de un NBT de entidad guardada; si no existen, un compuesto vacío NO enlazado. */
    public static CompoundTag persistentOf(CompoundTag entityTag) {
        return entityTag.contains(MobOrderManager.ENTITY_PERSISTENT_TAG, Tag.TAG_COMPOUND)
                ? entityTag.getCompound(MobOrderManager.ENTITY_PERSISTENT_TAG)
                : new CompoundTag();
    }

    public static boolean hasCapturedMob(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains(CapturedBall.CAPTURED_KEY, Tag.TAG_COMPOUND);
    }

    /** Copia del NBT de la entidad guardada en una bola, o null si la bola está vacía. */
    @Nullable
    public static CompoundTag capturedEntityOf(ItemStack ball) {
        CustomData data = ball.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag root = data.copyTag();
        return root.contains(CapturedBall.CAPTURED_KEY, Tag.TAG_COMPOUND) ? root.getCompound(CapturedBall.CAPTURED_KEY) : null;
    }

    // ---------------------------------------------------------------------------------------------
    // Equipamiento real en el NBT de una entidad guardada
    // ---------------------------------------------------------------------------------------------

    public static ItemStack getEquipment(CompoundTag entityTag, MobSlot slot, HolderLookup.Provider registries) {
        if (slot.equipment() == null) return ItemStack.EMPTY;
        ListTag list = entityTag.getList(listKey(slot), Tag.TAG_COMPOUND);
        if (slot.tagIndex() >= list.size()) return ItemStack.EMPTY;
        CompoundTag itemTag = list.getCompound(slot.tagIndex());
        return itemTag.isEmpty() ? ItemStack.EMPTY : ItemStack.parseOptional(registries, itemTag);
    }

    public static void setEquipment(CompoundTag entityTag, MobSlot slot, ItemStack stack, HolderLookup.Provider registries) {
        if (slot.equipment() == null) return;
        String key = listKey(slot);
        int size = slot.isHand() ? 2 : 4;
        ListTag source = entityTag.getList(key, Tag.TAG_COMPOUND);
        ListTag list = new ListTag();
        for (int i = 0; i < size; i++) {
            list.add(i < source.size() ? source.getCompound(i) : new CompoundTag());
        }
        list.set(slot.tagIndex(), stack.isEmpty() ? new CompoundTag() : stack.save(registries));
        entityTag.put(key, list);
    }

    private static String listKey(MobSlot slot) {
        return slot.isHand() ? "HandItems" : "ArmorItems";
    }

    // ---------------------------------------------------------------------------------------------
    // XP
    // ---------------------------------------------------------------------------------------------

    /**
     * Fortaleza para los cálculos de XP: Vida * (1 + Armadura) * Ataque BASE, tomando ataque 1 si es 0 (también para
     * los pasivos). Es SOLO para la XP: la fortaleza real que muestra la PokéDex no cambia.
     */
    public static double xpStrength(EntityType<?> type, Level level) {
        StrengthClassifier.BaseStats stats = MobStrengthManager.baseStats(type, level);
        double attack = stats.damage() > 0.0F ? stats.damage() : 1.0D;
        return Math.max(0.0D, stats.health()) * (1.0D + Math.max(0.0D, stats.armor())) * attack;
    }

    /** Unidad de XP de un mob: {@code multiplicador_categoria * fortaleza_xp}. El coste de cada nivel es esta unidad por el hito de Fibonacci. */
    public static double xpUnit(EntityType<?> type, Level level) {
        MobStrength tier = MobStrengthManager.tierOf(type, level);
        double multiplier = switch (tier) {
            case LEGENDARY -> 1.0D;
            case STRONG -> 1.3D;
            case NORMAL -> 1.8D;
            case WEAK -> 2.5D;
            case VERY_WEAK -> 1.0D;
        };
        return Math.max(1.0D, Math.abs(multiplier * xpStrength(type, level)));
    }

    /**
     * Una entidad murió: su fortaleza se suma como XP a TODOS los aliados del dueño que estén a menos de
     * {@link #XP_RADIUS} bloques de ella. El dueño es quien la mató (jugador) o el dueño del aliado que la mató.
     */
    public static void awardKillXp(LivingEntity dead, @Nullable Entity killer) {
        if (!(dead instanceof Mob) || !(dead.level() instanceof ServerLevel level)) return;
        if (MobOrderManager.isFriendly(dead)) return;

        UUID ownerId = null;
        if (killer instanceof ServerPlayer player) {
            ownerId = player.getUUID();
        } else if (killer instanceof Mob ally && MobOrderManager.isFriendly(ally) && !MobOrderManager.isVengeance(ally)) {
            ownerId = MobOrderManager.getOwnerId(ally);
        }
        if (ownerId == null) return;

        double xp = xpStrength(dead.getType(), level);
        if (!(xp > 0.0D)) return;

        final UUID owner = ownerId;
        double radiusSqr = XP_RADIUS * XP_RADIUS;
        List<Mob> allies = level.getEntitiesOfClass(Mob.class, dead.getBoundingBox().inflate(XP_RADIUS),
                mob -> mob != dead && mob.isAlive() && MobOrderManager.isFriendly(mob) && !MobOrderManager.isVengeance(mob)
                        && owner.equals(MobOrderManager.getOwnerId(mob)) && mob.distanceToSqr(dead) <= radiusSqr);
        for (Mob ally : allies) {
            MobLevelData data = readLive(ally);
            int gained = data.addXp(xp, xpUnit(ally.getType(), level));
            writeLive(ally, data);
            if (gained > 0) onLevelUp(ally, data);
        }
    }

    /** Tras subir de nivel un mob vivo: reaplica sus bonificaciones y avisa al dueño por el indicador del mod. */
    public static void onLevelUp(Mob mob, MobLevelData data) {
        refresh(mob);
        if (ownerOf(mob) instanceof ServerPlayer owner) {
            MobStatusDisplay.showLevelUp(owner, mob, data.level, data.pendingUnlocks());
        }
    }

    /** XP de la golosina: {@code 0,75 * multiplicador * fortaleza}. */
    public static double treatXp(EntityType<?> type, Level level) {
        return TREAT_XP_FACTOR * xpUnit(type, level);
    }

    // ---------------------------------------------------------------------------------------------
    // Atributos
    // ---------------------------------------------------------------------------------------------

    /**
     * Aplica las bonificaciones de nivel a un mapa de atributos (quitando antes las que hubiera, para no acumular).
     * {@code permanent = true} para un mob vivo (se guardan en su NBT y se reponen solas); false para calcular
     * estadísticas de un mob guardado sin tocar su NBT (tooltips).
     */
    public static void applyLevelBonuses(AttributeMap attributes, int level, boolean permanent) {
        int extra = Math.max(0, Math.min(MobLevelData.MAX_LEVEL, level));
        setBonus(attributes, Attributes.MAX_HEALTH, ID_HEALTH, extra * HEALTH_PER_LEVEL,
                AttributeModifier.Operation.ADD_MULTIPLIED_BASE, permanent);
        setBonus(attributes, Attributes.ATTACK_DAMAGE, ID_DAMAGE, extra * DAMAGE_PER_LEVEL,
                AttributeModifier.Operation.ADD_MULTIPLIED_BASE, permanent);
        setBonus(attributes, Attributes.ARMOR, ID_ARMOR, extra * ARMOR_PER_LEVEL,
                AttributeModifier.Operation.ADD_VALUE, permanent);
    }

    private static void setBonus(AttributeMap map, Holder<Attribute> attribute, ResourceLocation id, double amount,
                                 AttributeModifier.Operation operation, boolean permanent) {
        AttributeInstance instance = map.getInstance(attribute);
        if (instance == null) return;
        instance.removeModifier(id);
        if (amount == 0.0D) return;
        AttributeModifier modifier = new AttributeModifier(id, amount, operation);
        if (permanent) {
            instance.addPermanentModifier(modifier);
        } else {
            instance.addTransientModifier(modifier);
        }
    }

    /**
     * Reaplica al mob vivo todo lo que depende de su nivel y slots (al cargarse o liberarse): bonificaciones de
     * atributos (conservando la proporción de vida) y probabilidad de drop del equipamiento (2.0 = siempre y sin
     * desgaste, para que el equipo colocado en la mesa no se pierda si el mob muere).
     */
    public static void refresh(Mob mob) {
        if (mob.level().isClientSide) return;
        MobLevelData data = readLive(mob);

        double oldMax = mob.getMaxHealth();
        float health = mob.getHealth();
        applyLevelBonuses(mob.getAttributes(), data.level, true);
        double newMax = mob.getMaxHealth();
        if (oldMax > 0.0D && health > 0.0F && Math.abs(newMax - oldMax) > 1.0E-6D) {
            mob.setHealth((float) (health * newMax / oldMax));
        }

        for (MobSlot slot : MobSlot.values()) {
            if (slot.equipment() != null && data.isUnlocked(slot) && !mob.getItemBySlot(slot.equipment()).isEmpty()) {
                mob.setDropChance(slot.equipment(), 2.0F);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Poción permanente
    // ---------------------------------------------------------------------------------------------

    /**
     * Efectos CON TEMPORIZADOR que declara un ítem en sus componentes: pociones (normal, de salpicadura, persistente,
     * flecha con efecto...), comidas con efectos y estofado sospechoso. Los instantáneos no cuentan.
     */
    public static List<MobEffectInstance> componentEffects(ItemStack stack) {
        List<MobEffectInstance> result = new ArrayList<>();
        if (stack.isEmpty()) return result;

        PotionContents potion = stack.get(DataComponents.POTION_CONTENTS);
        if (potion != null) {
            for (MobEffectInstance effect : potion.getAllEffects()) addTimed(result, effect);
        }
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food != null) {
            for (FoodProperties.PossibleEffect possible : food.effects()) addTimed(result, possible.effect());
        }
        SuspiciousStewEffects stew = stack.get(DataComponents.SUSPICIOUS_STEW_EFFECTS);
        if (stew != null) {
            for (SuspiciousStewEffects.Entry entry : stew.effects()) addTimed(result, entry.createEffectInstance());
        }
        return result;
    }

    private static void addTimed(List<MobEffectInstance> list, MobEffectInstance effect) {
        if (!effect.getEffect().value().isInstantenous()) list.add(effect);
    }

    private static boolean isDrinkOrEat(ItemStack stack) {
        UseAnim animation = stack.getUseAnimation();
        return animation == UseAnim.DRINK || animation == UseAnim.EAT;
    }

    /** Resultados ya calculados por ítem+componentes (solo servidor; se vacía si crece demasiado). */
    private static final Map<Integer, List<MobEffectInstance>> RESOLVED = new HashMap<>();

    /**
     * Efectos con temporizador de CUALQUIER ítem comestible o bebible, sea de vanilla o de un mod, sin conocer ningún
     * mod: primero los componentes; si no declaran nada, se CONSUME una copia del ítem sobre una entidad de usar y
     * tirar (un cerdo fuera del mundo y, si no funciona, el jugador falso de NeoForge) y se leen los efectos que le
     * quedan. Solo en el servidor; el cliente nunca llama a código de consumo.
     */
    public static List<MobEffectInstance> resolveEffects(ItemStack stack, Level level) {
        List<MobEffectInstance> direct = componentEffects(stack);
        if (!direct.isEmpty() || stack.isEmpty() || !(level instanceof ServerLevel server) || !isDrinkOrEat(stack)) {
            return direct;
        }
        ItemStack one = stack.copyWithCount(1);
        int key = ItemStack.hashItemAndComponents(one);
        List<MobEffectInstance> cached = RESOLVED.get(key);
        if (cached != null) return cached;

        List<MobEffectInstance> found = consumeOn(one, server, EntityType.PIG.create(server));
        if (found.isEmpty()) {
            FakePlayer fake = FakePlayerFactory.getMinecraft(server);
            found = consumeOn(one, server, fake);
        }
        if (RESOLVED.size() > 512) RESOLVED.clear();
        RESOLVED.put(key, found);
        return found;
    }

    private static List<MobEffectInstance> consumeOn(ItemStack stack, ServerLevel level, @Nullable LivingEntity user) {
        List<MobEffectInstance> out = new ArrayList<>();
        if (user == null) return out;
        try {
            user.removeAllEffects();
            stack.copy().finishUsingItem(level, user);
            for (MobEffectInstance effect : user.getActiveEffects()) addTimed(out, new MobEffectInstance(effect));
        } catch (Exception | LinkageError ignored) {
            // el consumo de algún mod falló con una entidad ajena: el ítem simplemente no se admite
        } finally {
            user.removeAllEffects();
        }
        return out;
    }

    /**
     * ¿Se puede colocar en el slot de poción? El servidor decide con {@link #resolveEffects}; el cliente solo hace una
     * comprobación orientativa (componentes o ítem comestible/bebible) y el servidor corrige si no coincide.
     */
    public static boolean canHoldEffects(ItemStack stack, Level level) {
        if (stack.isEmpty()) return false;
        if (level.isClientSide) {
            return !componentEffects(stack).isEmpty() || isDrinkOrEat(stack);
        }
        return !resolveEffects(stack, level).isEmpty();
    }

    /** Cooldown restante (ticks) de la poción del mob. Vive en sus datos persistentes: sobrevive a cambiar de ítem y a las bolas. */
    public static final String KEY_POTION_COOLDOWN = "PokeCraftPotionCooldown";
    /** Duración que se da a un efecto "infinito" de un ítem (no se admiten efectos eternos). */
    private static final int INFINITE_EFFECT_TICKS = 3600;

    /** El cooldown dura 2,5 veces la duración de la poción (5/2, en enteros para no perder precisión con long). */
    private static final long COOLDOWN_FACTOR_NUM = 5L;
    private static final long COOLDOWN_FACTOR_DEN = 2L;

    public enum PotionUse { OK, NO_POTION, COOLDOWN }

    /**
     * Nombres de los efectos del ítem del slot para los mensajes: "Velocidad II, Fuerza" (con el nivel si no es el
     * primero y existe su traducción vanilla "potion.potency.N"). Sin repetir y en el idioma de cada jugador.
     */
    public static Component effectsText(MobLevelData data) {
        MutableComponent text = Component.empty();
        List<String> seen = new ArrayList<>();
        for (MobEffectInstance effect : data.effects()) {
            MutableComponent name = effect.getEffect().value().getDisplayName().copy();
            int amplifier = effect.getAmplifier();
            if (amplifier >= 1 && amplifier <= 4) {
                name.append(" ").append(Component.translatable("potion.potency." + amplifier));
            }
            String key = name.getString();
            if (seen.contains(key)) continue;
            if (!seen.isEmpty()) text.append(", ");
            seen.add(key);
            text.append(name);
        }
        return text;
    }

    private static int effectTicks(MobEffectInstance effect) {
        return effect.isInfiniteDuration() ? INFINITE_EFFECT_TICKS : Math.max(1, effect.getDuration());
    }

    /** Duración de la poción del slot en ticks: la del efecto más largo. 0 si el slot está bloqueado o vacío. */
    public static int potionDuration(MobLevelData data) {
        if (!data.isUnlocked(MobSlot.POTION)) return 0;
        int longest = 0;
        for (MobEffectInstance effect : data.effects()) longest = Math.max(longest, effectTicks(effect));
        return longest;
    }

    public static int potionCooldownLeft(Mob mob) {
        return Math.max(0, mob.getPersistentData().getInt(KEY_POTION_COOLDOWN));
    }

    /**
     * Descuenta 1 tick del cooldown. Solo avanza mientras el mob está en el mundo y se procesa (aliado cargado y vivo):
     * dentro de una bola, un tarro o un chunk descargado queda congelado, igual que los efectos de poción del mob.
     */
    public static void tickPotionCooldown(Mob mob) {
        CompoundTag data = mob.getPersistentData();
        int left = data.getInt(KEY_POTION_COOLDOWN);
        if (left <= 0) {
            if (data.contains(KEY_POTION_COOLDOWN)) data.remove(KEY_POTION_COOLDOWN);
        } else if (left == 1) {
            data.remove(KEY_POTION_COOLDOWN);
        } else {
            data.putInt(KEY_POTION_COOLDOWN, left - 1);
        }
    }

    /**
     * El dueño activa la poción del slot (el ítem NO se gasta). Cada efecto se aplica una vez con la duración que
     * indica el ítem, SUMADO a lo que el mob ya tenga (nunca se quita ni se sustituye nada; si ya existe el mismo
     * efecto, el motor conserva el más fuerte), con partículas visibles. Después empieza un cooldown de 2,5 veces la
     * duración del efecto más largo, contado desde la activación y que NO se pierde al quitar o cambiar el ítem: solo
     * al terminar puede activarse otra poción, y su cooldown será 2,5 veces SU duración.
     */
    public static PotionUse activatePotion(Mob mob) {
        MobLevelData data = readLive(mob);
        int duration = potionDuration(data);
        if (duration <= 0) return PotionUse.NO_POTION;
        if (potionCooldownLeft(mob) > 0) return PotionUse.COOLDOWN;

        for (MobEffectInstance effect : data.effects()) {
            mob.addEffect(new MobEffectInstance(effect.getEffect(), effectTicks(effect), effect.getAmplifier(),
                    false, true, true));
        }
        mob.getPersistentData().putInt(KEY_POTION_COOLDOWN, (int) Math.min(Integer.MAX_VALUE, duration * COOLDOWN_FACTOR_NUM / COOLDOWN_FACTOR_DEN));
        return PotionUse.OK;
    }

    /** Ticks -> "m:ss" (redondeando hacia arriba a segundos enteros). */
    public static String formatTicks(int ticks) {
        int seconds = Math.max(0, (ticks + 19) / 20);
        return (seconds / 60) + ":" + String.format("%02d", seconds % 60);
    }

    // ---------------------------------------------------------------------------------------------
    // Recogida de ítems del suelo
    // ---------------------------------------------------------------------------------------------

    private static final String LOOT_GATE_KEY = "PokeCraftLootGate";

    /**
     * Un aliado no recoge del suelo un ítem cuyo slot de equipo ya está ocupado (ni siquiera uno mejor): se apaga su
     * "recoger botín" solo durante este tick si hay uno de esos ítems a su alcance. Si el slot está libre, el mob
     * recoge y equipa con la mecánica vanilla de siempre. Se llama antes del tick del mob y se deshace después
     * ({@link #endPickupGate}); entre ambos el estado nunca se guarda en disco.
     */
    public static void beginPickupGate(Mob mob) {
        if (!mob.canPickUpLoot() || !mob.isAlive()) return;
        List<ItemEntity> items = mob.level().getEntitiesOfClass(ItemEntity.class, mob.getBoundingBox().inflate(2.0D, 1.0D, 2.0D));
        for (ItemEntity item : items) {
            ItemStack stack = item.getItem();
            // Caja más ancha que el alcance vanilla (el mob se mueve antes de recoger) y sin mirar el retardo de
            // recogida (puede acabar entre esta comprobación y la recogida).
            if (item.isRemoved() || stack.isEmpty()) continue;
            if (!mob.getItemBySlot(mob.getEquipmentSlotForItem(stack)).isEmpty()) {
                mob.setCanPickUpLoot(false);
                mob.getPersistentData().putBoolean(LOOT_GATE_KEY, true);
                return;
            }
        }
    }

    public static void endPickupGate(Mob mob) {
        if (mob.getPersistentData().getBoolean(LOOT_GATE_KEY)) {
            mob.getPersistentData().remove(LOOT_GATE_KEY);
            mob.setCanPickUpLoot(true);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Bola de reserva
    // ---------------------------------------------------------------------------------------------

    /**
     * Golpe letal contra un aliado con la bola de reserva desbloqueada y cargada: en vez de morir, se guarda en esa
     * bola, que cae al mundo en su posición exacta con todo su NBT (igual que con Shift + clic derecho, pero sin
     * pasar por el inventario). Si tenía un tótem en la mano secundaria el motor ya lo consumió antes de llegar aquí.
     *
     * @return true si el mob fue guardado (el llamador debe cancelar la muerte).
     */
    public static boolean tryReserveCapture(Mob mob) {
        if (mob.level().isClientSide || !(mob.level() instanceof ServerLevel level)) return false;
        if (!MobOrderManager.isFriendly(mob) || MobOrderManager.isVengeance(mob)) return false;

        MobLevelData data = readLive(mob);
        if (!data.isUnlocked(MobSlot.RESERVE_BALL)) return false;
        ItemStack reserve = data.reserve;
        if (reserve.isEmpty() || !(reserve.getItem() instanceof PokeballItem) || hasCapturedMob(reserve)) return false;

        // La bola de reserva es solo el "permiso" para esta acción: se gasta (así no queda anidada en el mob guardado)
        // y NO sustituye a la bola original: la que cae es la bola con la que se capturó el mob.
        data.reserve = ItemStack.EMPTY;
        writeLive(mob, data);

        if (mob.isPassenger()) mob.stopRiding();
        if (mob.isLeashed()) mob.dropLeash(true, false);
        mob.setHealth(Math.max(1.0F, mob.getMaxHealth() * RESERVE_REVIVE_FRACTION));

        CompoundTag entityTag = new CompoundTag();
        mob.save(entityTag);
        entityTag.remove("UUID");

        ItemStack filled = CapturedBall.createFilled(CapturedBall.resolve(entityTag), entityTag,
                mob.hasCustomName() ? mob.getCustomName() : null);
        ItemEntity drop = new ItemEntity(level, mob.getX(), mob.getY(), mob.getZ(), filled);
        drop.setPickUpDelay(20);
        level.addFreshEntity(drop);

        level.playSound(null, mob.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 1.0F, 0.8F);
        mob.discard();
        return true;
    }

    /** Dueño conectado de un mob aliado (para mensajes). */
    @Nullable
    public static Player ownerOf(Mob mob) {
        return MobOrderManager.getOwner(mob);
    }
}
