package com.jose.pokecraft.ai;

import com.jose.pokecraft.ai.goal.AttackTargetGoal;
import com.jose.pokecraft.ai.goal.DirectApproachGoal;
import com.jose.pokecraft.ai.goal.DirectTargetGoal;
import com.jose.pokecraft.ai.goal.FollowOwnerMobGoal;
import com.jose.pokecraft.ai.goal.ManagedGoal;
import com.jose.pokecraft.ai.goal.NativeTargetStashGoal;
import com.jose.pokecraft.ai.goal.ProtectTargetGoal;
import com.jose.pokecraft.ai.goal.StayPutGoal;
import com.jose.pokecraft.ai.goal.TargetGuardGoal;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Gestor central de órdenes. Es el ÚNICO sitio que toca goalSelector / targetSelector de un mob de PokeCraft.
 *
 * Persistencia: dueño, bandera de aliado, modo, estado PVP/PVE y ataque directo viven en
 * {@link Entity#getPersistentData()} (NeoForge lo serializa con la entidad, y por eso también viaja dentro del NBT
 * "CapturedEntity" de la Poké Ball). Las metas NO se serializan, así que {@link #apply} se vuelve a llamar en
 * EntityJoinLevelEvent (carga de chunk, reinicio, dimensión, liberación desde la bola).
 *
 * Ataque directo: es una SUPERPOSICIÓN sobre el modo, no un modo nuevo. El modo guardado (MobOrderState) no se toca,
 * así que al terminar el ataque basta con volver a llamar a {@link #apply} para regresar exactamente al modo previo.
 *
 * Estado PVP/PVE: es INDEPENDIENTE del modo. Por defecto un mob es PVE: no ataca a jugadores ni a aliados de otros
 * jugadores. Todas las reglas de objetivo pasan por {@link #isAllowedTarget} / {@link #isTargetAllowed}, así que los
 * goals (ProtectTargetGoal, AttackTargetGoal, TargetGuardGoal...) las heredan sin cambios.
 */
public final class MobOrderManager {
    public static final String KEY_FRIENDLY = "PokeCraftFriendly";
    public static final String KEY_OWNER = "OwnerUUID";
    public static final String KEY_ORDER = "MobOrderState";
    /** Estado PVP (true) / PVE (false, por defecto). Independiente del modo de orden. */
    public static final String KEY_PVP = "PokeCraftPvp";
    /** Última vez (gameTime) que el mob tuvo un objetivo de ataque válido. */
    public static final String KEY_LAST_COMBAT = "PokeCraftLastCombat";
    /** UUID de la entidad marcada con el bastón (ataque directo activo) y su nombre para los mensajes. */
    public static final String KEY_DIRECT_TARGET = "PokeCraftDirectTarget";
    public static final String KEY_DIRECT_NAME = "PokeCraftDirectName";
    /** Muertes del jugador marcado (estadística vanilla) al empezar el ataque directo: si cambian, ese jugador murió. */
    public static final String KEY_DIRECT_DEATHS = "PokeCraftDirectDeaths";
    /** Modo Venganza activo (ver {@link VengeanceManager}). Es una bandera aparte, NO un valor de {@link MobOrder}. */
    public static final String KEY_VENGEANCE = "PokeCraftVengeance";
    /** Clave con la que NeoForge guarda {@link Entity#getPersistentData()} dentro del NBT de una entidad guardada. */
    public static final String ENTITY_PERSISTENT_TAG = "NeoForgeData";

    /** Distancias de seguimiento (bloques). */
    private static final float FOLLOW_START = 6.0F;
    private static final float FOLLOW_STOP = 2.5F;
    private static final float FOLLOW_TELEPORT = 24.0F;
    private static final double FOLLOW_SPEED = 1.2D;

    /** En modo ATTACK, ¿puede atacar SIEMPRE a jugadores que no sean el dueño? Por defecto no (solo si el mob está en PVP). */
    private static final boolean ATTACK_OTHER_PLAYERS = false;

    /**
     * Mobs cuyo modo hay que reaplicar al final del tick. Las metas no pueden reinstalarse desde dentro de su propio
     * tick (se modificaría el conjunto de metas mientras el GoalSelector lo recorre).
     */
    private static final List<Mob> PENDING_REFRESH = new ArrayList<>();

    private MobOrderManager() {}

    // ---------------------------------------------------------------------------------------------
    // Datos persistentes
    // ---------------------------------------------------------------------------------------------

    public static boolean isFriendly(Entity entity) {
        return entity.getPersistentData().getBoolean(KEY_FRIENDLY);
    }

    /** ¿Está el mob en Modo Venganza? (hostil hacia su dueño, inmune a captura, órdenes y recogida). */
    public static boolean isVengeance(Entity entity) {
        return entity.getPersistentData().getBoolean(KEY_VENGEANCE);
    }

    @Nullable
    public static UUID getOwnerId(Entity entity) {
        CompoundTag data = entity.getPersistentData();
        return data.hasUUID(KEY_OWNER) ? data.getUUID(KEY_OWNER) : null;
    }

    /** El dueño, solo si está conectado y en la misma dimensión. */
    @Nullable
    public static Player getOwner(Mob mob) {
        UUID id = getOwnerId(mob);
        return id == null ? null : mob.level().getPlayerByUUID(id);
    }

    public static MobOrder getOrder(Entity entity) {
        return MobOrder.byId(entity.getPersistentData().getInt(KEY_ORDER));
    }

    /**
     * Modo guardado dentro del NBT de una entidad capturada (Poké Ball / Mob Jar). Los datos persistentes viajan en
     * "NeoForgeData", así que el modo sobrevive a capturas, tarros, inventarios y reinicios. Si la entidad no tiene
     * modo (mob salvaje recién capturado) se devuelve el de por defecto, que es con el que saldrá al liberarse.
     */
    public static MobOrder getOrderFromSavedEntity(CompoundTag entityTag) {
        if (!entityTag.contains(ENTITY_PERSISTENT_TAG, Tag.TAG_COMPOUND)) return MobOrder.FOLLOW;
        return MobOrder.byId(entityTag.getCompound(ENTITY_PERSISTENT_TAG).getInt(KEY_ORDER));
    }

    /**
     * Guarda el modo y lo aplica de inmediato. Cambiar el modo a mano termina cualquier ataque directo en curso.
     * No toca el estado PVP/PVE.
     */
    public static void setOrder(Mob mob, MobOrder order) {
        // Venganza: ignora cualquier orden (individual o global).
        if (isVengeance(mob)) return;
        clearDirectTarget(mob);
        mob.getPersistentData().putInt(KEY_ORDER, order.ordinal());
        apply(mob, order);
    }

    /** Pasa al siguiente modo del ciclo, lo aplica y lo devuelve. */
    public static MobOrder cycleOrder(Mob mob) {
        if (isVengeance(mob)) return getOrder(mob);
        MobOrder next = getOrder(mob).next();
        setOrder(mob, next);
        return next;
    }

    // ---------------------------------------------------------------------------------------------
    // Estado PVP / PVE (independiente del modo)
    // ---------------------------------------------------------------------------------------------

    /** ¿Está el mob en PVP? false = PVE (valor por defecto, también para mobs sin el dato guardado). */
    public static boolean isPvp(Entity entity) {
        return entity.getPersistentData().getBoolean(KEY_PVP);
    }

    /**
     * Estado PVP/PVE guardado dentro del NBT de una entidad capturada. Igual que el modo, viaja en "NeoForgeData"
     * y por eso sobrevive a bolas, tarros, inventarios y reinicios. Sin dato = PVE.
     */
    public static boolean isPvpFromSavedEntity(CompoundTag entityTag) {
        if (!entityTag.contains(ENTITY_PERSISTENT_TAG, Tag.TAG_COMPOUND)) return false;
        return entityTag.getCompound(ENTITY_PERSISTENT_TAG).getBoolean(KEY_PVP);
    }

    /**
     * Fija el estado PVP/PVE. No cambia el modo. Al pasar a PVE se suelta de inmediato cualquier objetivo que el
     * nuevo estado ya no permita (un jugador, un aliado de otro jugador, o la víctima del ataque directo si lo es).
     */
    public static void setPvp(Mob mob, boolean pvp) {
        mob.getPersistentData().putBoolean(KEY_PVP, pvp);
        if (pvp || mob.level().isClientSide) return;

        // Ataque directo contra un objetivo protegido: se cancela y se reinstala el modo guardado.
        UUID directId = getDirectTargetId(mob);
        if (directId != null && mob.level() instanceof ServerLevel level
                && level.getEntity(directId) instanceof LivingEntity victim && isPvpProtected(victim)) {
            clearDirectTarget(mob);
            apply(mob, getOrder(mob));
            return;
        }

        LivingEntity target = mob.getTarget();
        if (target != null && !isTargetAllowed(mob, target, getOrder(mob))) {
            dropTarget(mob);
        }
    }

    /** Alterna PVP/PVE y devuelve el estado nuevo (true = PVP). */
    public static boolean togglePvp(Mob mob) {
        boolean next = !isPvp(mob);
        setPvp(mob, next);
        return next;
    }

    /**
     * Objetivos que un mob en PVE nunca ataca ni daña: jugadores y aliados capturados de cualquier dueño. Un mob en
     * Modo Venganza se rebeló contra su dueño, así que deja de estar protegido.
     */
    public static boolean isPvpProtected(LivingEntity target) {
        return target instanceof Player || (isFriendly(target) && !isVengeance(target));
    }

    /** Regla PVP/PVE pura: en PVP todo vale; en PVE no se puede apuntar a objetivos protegidos. */
    public static boolean pvpRuleAllows(Mob mob, LivingEntity target) {
        return isPvp(mob) || !isPvpProtected(target);
    }

    // ---------------------------------------------------------------------------------------------
    // Ataque directo
    // ---------------------------------------------------------------------------------------------

    @Nullable
    public static UUID getDirectTargetId(Entity entity) {
        CompoundTag data = entity.getPersistentData();
        return data.hasUUID(KEY_DIRECT_TARGET) ? data.getUUID(KEY_DIRECT_TARGET) : null;
    }

    public static String getDirectTargetName(Entity entity) {
        return entity.getPersistentData().getString(KEY_DIRECT_NAME);
    }

    /** Marca a la víctima y reinstala la IA del mob con la superposición de ataque directo. */
    public static void setDirectTarget(Mob mob, LivingEntity victim) {
        if (isVengeance(mob)) return; // su único objetivo es el dueño
        CompoundTag data = mob.getPersistentData();
        data.putUUID(KEY_DIRECT_TARGET, victim.getUUID());
        data.putString(KEY_DIRECT_NAME, victim.getName().getString());
        if (victim instanceof ServerPlayer player) {
            data.putInt(KEY_DIRECT_DEATHS, deathsOf(player));
        } else {
            data.remove(KEY_DIRECT_DEATHS);
        }
        apply(mob, getOrder(mob));
    }

    /** Solo borra los datos; quien llama decide cuándo reinstalar la IA. */
    public static void clearDirectTarget(Mob mob) {
        CompoundTag data = mob.getPersistentData();
        data.remove(KEY_DIRECT_TARGET);
        data.remove(KEY_DIRECT_NAME);
        data.remove(KEY_DIRECT_DEATHS);
    }

    /** Muertes totales del jugador (estadística vanilla: persiste entre reaparecer, reconectar y reinicios). */
    private static int deathsOf(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.DEATHS));
    }

    /** La víctima si sigue viva, cargada y en la misma dimensión; si no, null. */
    @Nullable
    public static LivingEntity resolveDirectTarget(Mob mob) {
        UUID id = getDirectTargetId(mob);
        if (id == null || !(mob.level() instanceof ServerLevel level)) return null;
        Entity found = level.getEntity(id);
        if (!(found instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()) return null;
        // Un jugador que murió y reapareció tiene el mismo UUID: el ataque directo NO se reanuda (solo con una orden nueva).
        CompoundTag data = mob.getPersistentData();
        if (living instanceof ServerPlayer player && data.contains(KEY_DIRECT_DEATHS)
                && deathsOf(player) != data.getInt(KEY_DIRECT_DEATHS)) {
            return null;
        }
        return living;
    }

    /**
     * Quien murió (o se guardó en su bola de reserva) deja de ser objetivo de los aliados: se les cancela el ataque
     * directo sobre él y se les quita de objetivo. NO se llama con un tótem (ahí no hay muerte: el combate sigue).
     * Los mobs en Modo Venganza quedan fuera: siguen a por su anterior dueño aunque muera. La reinstalación de la IA
     * se aplaza al final del tick (la muerte puede ocurrir dentro del tick de las metas del propio atacante).
     */
    public static void clearTargetsOn(LivingEntity victim) {
        if (!(victim.level() instanceof ServerLevel level)) return;
        UUID id = victim.getUUID();
        List<Mob> attackers = new ArrayList<>(level.getEntities(EntityTypeTest.forClass(Mob.class), mob -> mob != victim
                && isFriendly(mob) && !isVengeance(mob)
                && (id.equals(getDirectTargetId(mob)) || mob.getTarget() == victim)));
        for (Mob mob : attackers) {
            if (id.equals(getDirectTargetId(mob))) {
                finishDirectAttack(mob);
            }
            if (mob.getTarget() == victim) {
                dropTarget(mob);
            }
        }
    }

    /**
     * Jugador en creativo o espectador: los aliados lo ignoran como objetivo (y el ataque directo/venganza sobre él se
     * pausa) hasta que vuelva a supervivencia o aventura.
     */
    public static boolean isIgnoredPlayer(Entity entity) {
        return entity instanceof Player player && (player.isCreative() || player.isSpectator());
    }

    /**
     * La víctima murió, desapareció o se descargó: termina el ataque directo. Se llama desde dentro de las metas, así
     * que la reinstalación de la IA (vuelta al modo previo) se aplaza al final del tick.
     */
    public static void finishDirectAttack(Mob mob) {
        clearDirectTarget(mob);
        if (!PENDING_REFRESH.contains(mob)) PENDING_REFRESH.add(mob);
    }

    /** Se llama en ServerTickEvent.Post. */
    public static void flushPendingRefresh() {
        if (PENDING_REFRESH.isEmpty()) return;
        List<Mob> mobs = new ArrayList<>(PENDING_REFRESH);
        PENDING_REFRESH.clear();
        for (Mob mob : mobs) {
            if (mob.isAlive() && !mob.isRemoved() && isFriendly(mob)) {
                apply(mob, getOrder(mob));
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Combate (para decidir cuándo se puede teletransportar)
    // ---------------------------------------------------------------------------------------------

    /** Lo llama TargetGuardGoal cada tick mientras el mob tiene un objetivo válido. */
    public static void markCombat(Mob mob) {
        mob.getPersistentData().putLong(KEY_LAST_COMBAT, mob.level().getGameTime());
    }

    /**
     * Ticks desde el último combate: el menor entre (a) la última vez que tuvo objetivo, (b) la última vez que
     * recibió daño de una entidad y (c) la última vez que hirió a una entidad.
     */
    public static long ticksSinceCombat(Mob mob) {
        long result = Long.MAX_VALUE;

        CompoundTag data = mob.getPersistentData();
        if (data.contains(KEY_LAST_COMBAT)) {
            result = Math.min(result, mob.level().getGameTime() - data.getLong(KEY_LAST_COMBAT));
        }
        if (mob.getLastHurtByMob() != null) {
            result = Math.min(result, mob.tickCount - mob.getLastHurtByMobTimestamp());
        }
        if (mob.getLastHurtMob() != null) {
            result = Math.min(result, mob.tickCount - mob.getLastHurtMobTimestamp());
        }
        return result;
    }

    // ---------------------------------------------------------------------------------------------
    // Reglas de objetivos
    // ---------------------------------------------------------------------------------------------

    /** Aliado del dueño: él mismo, mobs de PokeCraft con ese dueño o mascotas vanilla de ese dueño. */
    public static boolean isAlly(@Nullable UUID ownerId, Entity entity) {
        if (ownerId == null) return false;
        if (ownerId.equals(entity.getUUID())) return true;
        if (entity instanceof OwnableEntity ownable && ownerId.equals(ownable.getOwnerUUID())) return true;
        // Un mob en Venganza se rebeló contra su dueño: deja de ser aliado (puede ser objetivo y recibir daño).
        return isFriendly(entity) && !isVengeance(entity) && ownerId.equals(getOwnerId(entity));
    }

    /** Objetivo válido en general: ni él mismo, ni un aliado del dueño y, en PVE, ni jugadores ni aliados ajenos. */
    public static boolean isAllowedTarget(Mob mob, LivingEntity target) {
        if (target == mob || !target.isAlive() || isIgnoredPlayer(target)) return false;
        if (isAlly(getOwnerId(mob), target)) return false;
        return pvpRuleAllows(mob, target);
    }

    public static boolean isTargetAllowed(Mob mob, LivingEntity target, MobOrder order) {
        // Jugadores en creativo/espectador: ignorados siempre (también en Venganza, que solo se pausa).
        if (isIgnoredPlayer(target)) return false;
        // Venganza: el dueño es el ÚNICO objetivo válido, sea cual sea el modo guardado (ignora PVP/PVE).
        if (isVengeance(mob)) {
            return target.getUUID().equals(getOwnerId(mob));
        }
        // La víctima marcada con el bastón siempre es válida, sea cual sea el modo (excepto Quieto, que ignora la orden).
        // Un mob en PVE tampoco persigue a jugadores ni a aliados ajenos aunque estén marcados.
        UUID direct = getDirectTargetId(mob);
        if (direct != null && direct.equals(target.getUUID())) {
            return order != MobOrder.STAY && !isAlly(getOwnerId(mob), target) && pvpRuleAllows(mob, target);
        }
        return order.allowsTargeting() && isAllowedTarget(mob, target);
    }

    private static boolean isAttackModeTarget(Mob mob, LivingEntity target) {
        if (!isAllowedTarget(mob, target)) return false;
        if (target instanceof ArmorStand) return false;
        // Jugadores: solo si el mob está en PVP (o si el interruptor global está activo).
        return ATTACK_OTHER_PLAYERS || isPvp(mob) || !(target instanceof Player);
    }

    // ---------------------------------------------------------------------------------------------
    // Aplicación de un modo (el método centralizado de limpieza y reasignación)
    // ---------------------------------------------------------------------------------------------

    /**
     * Un aliado capturado solo puede desaparecer por Shift + clic derecho (bola/frasco) o por muerte. Marca el mob
     * como persistente: {@code Mob.checkDespawn} lo salta (ni distancia, ni inactividad) y {@code NaturalSpawner}
     * deja de contarlo para el mobcap. Se llama al liberarlo y en cada carga del mob (chunk, reinicio, dimensión).
     * La bandera se guarda sola en el NBT ("PersistenceRequired"). Idempotente y barato.
     */
    public static void protectFromDespawn(Mob mob) {
        if (mob.level().isClientSide) return;
        if (!mob.isPersistenceRequired()) {
            mob.setPersistenceRequired();
        }
        // El mercader errante lleva su propio temporizador de desaparición, independiente de la persistencia.
        if (mob instanceof WanderingTrader trader && trader.getDespawnDelay() > 0) {
            trader.setDespawnDelay(0);
        }
    }

    public static void apply(Mob mob, MobOrder order) {
        if (mob.level().isClientSide) return;

        // Un aliado no debe perderse por una conversión vanilla: piglin/hoglin se zombifican a los 15 s en el
        // Overworld y el resultado ya no es un aliado.
        if (mob instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin piglin) {
            piglin.setImmuneToZombification(true);
        } else if (mob instanceof net.minecraft.world.entity.monster.hoglin.Hoglin hoglin) {
            hoglin.setImmuneToZombification(true);
        }

        // 0. Guardar (una sola vez) las metas de objetivo nativas, para poder restaurarlas en el modo FREE.
        NativeTargetStashGoal stash = ensureNativeStash(mob);

        // 1. Parar lo que esté ejecutándose (libera las banderas MOVE/LOOK/TARGET y deja de perseguir).
        stopRunningGoals(mob.goalSelector);
        stopRunningGoals(mob.targetSelector);

        // 2. Quitar SOLO nuestras metas del goalSelector (la IA nativa de movimiento y combate se conserva)
        //    y VACIAR el targetSelector. Así se neutraliza la IA de selección de blancos original
        //    (zombie contra aldeanos, HurtByTarget, ira de neutrales...). Cada modo pone la suya.
        mob.goalSelector.getAvailableGoals().removeIf(w -> w.getGoal() instanceof ManagedGoal);
        mob.targetSelector.getAvailableGoals().clear();

        // 3. Borrar el estado de IA arrastrado del modo anterior.
        dropTarget(mob);
        mob.setLastHurtByMob(null);
        mob.getNavigation().stop();
        clearBrainWalkTarget(mob);

        // 4. Instalar las metas.
        mob.goalSelector.addGoal(0, new TargetGuardGoal(mob, order));

        // 4-venganza. Modo Venganza: sustituye a cualquier modo y al ataque directo. Reutiliza las MISMAS metas de
        //     aproximación y de objetivo del ataque directo, pero con el dueño como único objetivo. Al no instalarse
        //     FollowOwnerMobGoal no hay teletransporte: se avanza con la navegación normal hasta que la IA nativa
        //     (melé / disparo) toma el control.
        if (isVengeance(mob)) {
            mob.goalSelector.addGoal(1, new DirectApproachGoal(mob, VengeanceManager::resolveTarget));
            mob.targetSelector.addGoal(0, new DirectTargetGoal(mob, VengeanceManager::resolveTarget, null));
            return;
        }

        // 4a. Ataque directo activo (el modo Quieto lo ignora): máxima prioridad, sin metas del modo. Al no
        //     instalarse FollowOwnerMobGoal no hay teletransporte posible; se avanza con la navegación normal.
        if (order != MobOrder.STAY && getDirectTargetId(mob) != null) {
            mob.goalSelector.addGoal(1, new DirectApproachGoal(mob));
            mob.targetSelector.addGoal(0, new DirectTargetGoal(mob));
            return;
        }

        // 4a-bis. Los voladores no deben subir sin límite ni alejarse en vertical (hipogrifo): correa de altura.
        if (order != MobOrder.FREE) {
            mob.goalSelector.addGoal(0, new com.jose.pokecraft.ai.goal.AltitudeLeashGoal(mob, order));
        }

        // 4b. Metas del modo.
        switch (order) {
            case STAY -> mob.goalSelector.addGoal(0, new StayPutGoal(mob));
            case FOLLOW -> mob.goalSelector.addGoal(3, followGoal(mob));
            case PROTECT -> {
                mob.goalSelector.addGoal(3, followGoal(mob));
                mob.targetSelector.addGoal(1, new ProtectTargetGoal(mob, ProtectTargetGoal.Role.SELF));
                mob.targetSelector.addGoal(2, new ProtectTargetGoal(mob, ProtectTargetGoal.Role.OWNER));
            }
            case ATTACK -> mob.targetSelector.addGoal(2,
                    new AttackTargetGoal(mob, target -> isAttackModeTarget(mob, target)));
            // FREE: sin metas de movimiento y con la IA de objetivos original. El TargetGuardGoal (y el
            // LivingChangeTargetEvent) impiden que elija al dueño, a sus aliados y, en PVE, a jugadores y aliados ajenos.
            case FREE -> mob.targetSelector.getAvailableGoals().addAll(stash.getStashed());
        }
    }

    private static FollowOwnerMobGoal followGoal(Mob mob) {
        return new FollowOwnerMobGoal(mob, FOLLOW_SPEED, FOLLOW_START, FOLLOW_STOP, FOLLOW_TELEPORT);
    }

    /**
     * Devuelve el guardián de metas nativas del mob; si no existe (primer apply tras crearse/cargarse el mob),
     * lo crea con las metas de objetivo que tiene ahora mismo, que todavía son las originales.
     */
    private static NativeTargetStashGoal ensureNativeStash(Mob mob) {
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof NativeTargetStashGoal existing) {
                return existing;
            }
        }
        List<WrappedGoal> natives = mob.targetSelector.getAvailableGoals().stream()
                .filter(w -> !(w.getGoal() instanceof ManagedGoal))
                .toList();
        NativeTargetStashGoal stash = new NativeTargetStashGoal(natives);
        mob.goalSelector.addGoal(Integer.MAX_VALUE, stash);
        return stash;
    }

    /**
     * WrappedGoal.stop() deja running = false; el GoalSelector libera las banderas bloqueadas de goals
     * parados en su siguiente tick, por eso hay que parar ANTES de eliminar.
     */
    private static void stopRunningGoals(GoalSelector selector) {
        selector.getAvailableGoals().stream()
                .filter(WrappedGoal::isRunning)
                .toList()
                .forEach(WrappedGoal::stop);
    }

    // ---------------------------------------------------------------------------------------------
    // Volver a salvaje
    // ---------------------------------------------------------------------------------------------

    /** Datos persistentes que definen a un aliado (dueño, modo, PVP/PVE, ataque directo, venganza...). */
    private static final String[] ALLY_KEYS = {
            KEY_FRIENDLY, KEY_OWNER, KEY_ORDER, KEY_PVP, KEY_LAST_COMBAT, KEY_DIRECT_TARGET, KEY_DIRECT_NAME,
            KEY_DIRECT_DEATHS, KEY_VENGEANCE, "PokeCraftOwnerHits", "PokeCraftOwnerHitsDay", "PokeCraftOwnerHitWindow"
    };

    /**
     * Quita al mob todo lo de aliado: borra esos datos y devuelve a su selector de objetivos las metas nativas que
     * se guardaron al hacerlo aliado, sin metas nuestras. Todo lo demás (nivel, XP, slots, equipo, atributos,
     * persistencia/mobcap...) se conserva intacto.
     */
    public static void releaseToWild(Mob mob) {
        if (mob.level().isClientSide) return;
        PENDING_REFRESH.remove(mob);

        stopRunningGoals(mob.goalSelector);
        stopRunningGoals(mob.targetSelector);

        NativeTargetStashGoal stash = null;
        for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof NativeTargetStashGoal existing) {
                stash = existing;
                break;
            }
        }
        mob.goalSelector.getAvailableGoals().removeIf(w -> w.getGoal() instanceof ManagedGoal
                || w.getGoal() instanceof NativeTargetStashGoal);
        mob.targetSelector.getAvailableGoals().clear();
        if (stash != null) {
            mob.targetSelector.getAvailableGoals().addAll(stash.getStashed());
        }

        dropTarget(mob);
        mob.setLastHurtByMob(null);
        mob.getNavigation().stop();
        clearBrainWalkTarget(mob);

        CompoundTag data = mob.getPersistentData();
        for (String key : ALLY_KEYS) {
            data.remove(key);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Utilidades de IA
    // ---------------------------------------------------------------------------------------------

    /**
     * Fija el objetivo de ataque de un aliado. Además del campo nativo ({@code Mob.setTarget}) lo copia a la memoria
     * ATTACK_TARGET del Brain: los mobs con Brain (warden, hoglin, piglin, rana, breeze...) atacan según esa memoria
     * y no según el campo, así que sin esto una meta de objetivo "elegía" a la víctima y el mob ni se enteraba.
     * Para mobs sin Brain propio la parte del Brain no hace nada.
     */
    public static void assignTarget(Mob mob, LivingEntity target) {
        if (mob.getTarget() != target) mob.setTarget(target);
        syncBrainTarget(mob, target);
    }

    /** Copia el objetivo del campo nativo a la memoria ATTACK_TARGET (y, en el warden, a su gestor de ira). */
    public static void syncBrainTarget(Mob mob, @Nullable LivingEntity target) {
        if (target == null) return;
        var brain = mob.getBrain();
        // Brain.getMemory LANZA una excepción si el mob no registra esa memoria (p. ej. el allay): se comprueba antes.
        boolean already = brainTarget(mob) == target;
        boolean refresh = !already || mob.tickCount % 20 == 0;
        if (!already) {
            brain.setMemory(MemoryModuleType.ATTACK_TARGET, target);
        }
        // Piglin, hoglin y similares borran ATTACK_TARGET en cada tick si la víctima no es su ANGRY_AT (o un jugador):
        // el objetivo parpadeaba (el piglin subía y bajaba el arma sin atacar). Con ANGRY_AT el Brain lo da por válido.
        if (refresh) {
            brain.setMemoryWithExpiry(MemoryModuleType.ANGRY_AT, target.getUUID(), 600L);
        }
        // La rana herida entra en pánico (IS_PANICKING) y ShootTongue no arranca mientras dure: un aliado en combate no huye.
        if (refresh && mob instanceof net.minecraft.world.entity.animal.frog.Frog) {
            brain.eraseMemory(MemoryModuleType.IS_PANICKING);
        }
        // El warden recalcula su objetivo desde su gestor de ira en cada tick: hay que enfadarlo con la víctima
        // (así "oye/huele" al atacante aunque no haga ruido ni esté cerca).
        if (refresh && mob instanceof net.minecraft.world.entity.monster.warden.Warden warden) {
            warden.increaseAngerAt(target, net.minecraft.world.entity.monster.warden.AngerLevel.ANGRY.getMinimumAnger() + 20, false);
        }
    }

    /** Memoria ATTACK_TARGET del Brain, o null si no la tiene o el mob no la registra (sin excepción). */
    @Nullable
    public static LivingEntity brainTarget(Mob mob) {
        var brain = mob.getBrain();
        if (!brain.checkMemory(MemoryModuleType.ATTACK_TARGET, net.minecraft.world.entity.ai.memory.MemoryStatus.VALUE_PRESENT)) {
            return null;
        }
        return brain.getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null);
    }

    public static void dropTarget(Mob mob) {
        mob.setTarget(null);
        if (mob instanceof NeutralMob neutral) {
            neutral.stopBeingAngry();
        }
        mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
    }

    public static void haltMovement(Mob mob) {
        mob.getNavigation().stop();
        mob.setZza(0.0F);
        mob.setXxa(0.0F);
        clearBrainWalkTarget(mob);
    }

    /** Mobs con Brain (aldeano, piglin, warden, cabra...) guardan su destino en memorias, no en goals. */
    private static void clearBrainWalkTarget(Mob mob) {
        mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
    }
}