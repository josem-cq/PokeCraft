package com.jose.pokecraft.selftest;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrder;
import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.ai.WheelActions;
import com.jose.pokecraft.block.MobJarBlockEntity;
import com.jose.pokecraft.item.CapturedBall;
import com.jose.pokecraft.item.PokeballItem;
import com.jose.pokecraft.level.MobLevelData;
import com.jose.pokecraft.level.MobLevelManager;
import com.jose.pokecraft.selftest.SelfTestStep.Need;
import com.jose.pokecraft.selftest.SelfTestStep.Verdict;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Los pasos de prueba de un mob capturable, en el orden en que se ejecutan. */
public final class MobTestSteps {
    private MobTestSteps() {}

    /** Ticks máximos hasta que el mob apunta al blanco, y hasta que lo elimina. */
    private static final int AGGRO_LIMIT = 200;
    private static final int KILL_LIMIT = 1200;

    public static List<SelfTestStep> build(boolean quick) {
        List<SelfTestStep> steps = new ArrayList<>();
        steps.add(capture());
        steps.add(release());
        steps.add(modes());
        steps.add(stayAll());
        steps.add(otherOwnerRejectsCapture());
        steps.add(ownerHits());
        steps.add(noHealInCombat());
        steps.add(xpTreat());
        steps.add(xpKill());
        steps.add(levelUp());
        steps.add(new PhaseStep());
        steps.add(followOwner());
        if (!quick) {
            steps.add(new CombatStep("protect_self", CombatStep.Scenario.PROTECT_SELF));
            steps.add(new CombatStep("protect_owner", CombatStep.Scenario.PROTECT_OWNER));
            steps.add(new CombatStep("attack", CombatStep.Scenario.ATTACK));
            steps.add(new CombatStep("direct_attack", CombatStep.Scenario.DIRECT));
            steps.add(new CombatStep("attack_same_type", CombatStep.Scenario.SAME_TYPE));
            steps.add(directCancel());
        }
        steps.add(recapturePersist());
        steps.add(wildReleaseItem());
        steps.add(jar());
        return steps;
    }

    // ---------------------------------------------------------------------------------------------
    // Utilidades
    // ---------------------------------------------------------------------------------------------

    private static Verdict summary(List<String> problems, List<String> warnings, String okText) {
        if (!problems.isEmpty()) return Verdict.fail(String.join("; ", problems));
        if (!warnings.isEmpty()) return Verdict.warn(String.join("; ", warnings));
        return Verdict.pass(okText);
    }

    private static boolean canFight(SelfTestContext c, Mob mob) {
        return mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE);
    }

    /** Distancia en el plano horizontal (el jugador puede estar a otra altura que el suelo de la arena). */
    private static double horizontal(Entity a, Entity b) {
        return Math.sqrt(a.distanceToSqr(b.getX(), a.getY(), b.getZ()));
    }

    /** Objetivo del mob: el campo nativo o, en mobs con Brain, la memoria ATTACK_TARGET. */
    private static LivingEntity currentTarget(Mob mob) {
        LivingEntity t = mob.getTarget();
        if (t != null) return t;
        return com.jose.pokecraft.ai.MobOrderManager.brainTarget(mob);
    }

    /** Datos para entender por qué un mob no elige un blanco (se añaden al mensaje del fallo). */
    private static String diag(Mob mob, LivingEntity dummy) {
        StringBuilder sb = new StringBuilder("[diag ").append(mob.getClass().getSimpleName());
        try {
            sb.append(" canAttack=").append(mob.canAttack(dummy));
            sb.append(" canAttackType=").append(mob.canAttackType(dummy.getType()));
            sb.append(" aliado=").append(mob.isAlliedTo(dummy));
            sb.append(" followRange=").append(mob.getAttributes().hasAttribute(Attributes.FOLLOW_RANGE)
                    ? Math.round(mob.getAttributeValue(Attributes.FOLLOW_RANGE)) : "-");
            sb.append(" dist=").append(Math.round(mob.distanceTo(dummy)));
            sb.append(" LoS=").append(mob.getSensing().hasLineOfSight(dummy));
            sb.append(" hijo=").append(mob.isBaby());
            sb.append(" metas=");
            mob.targetSelector.getAvailableGoals().forEach(w -> sb.append(w.getGoal().getClass().getSimpleName())
                    .append(w.isRunning() ? "(activa)" : "").append(','));
            sb.append(" memoria=").append((com.jose.pokecraft.ai.MobOrderManager.brainTarget(mob) != null));
        } catch (RuntimeException e) {
            sb.append(" error=").append(e.getClass().getSimpleName());
        }
        return sb.append(']').toString();
    }

    private static boolean isWaterType(SelfTestContext c) {
        MobCategory cat = c.type.getCategory();
        return cat == MobCategory.WATER_CREATURE || cat == MobCategory.WATER_AMBIENT
                || cat == MobCategory.UNDERGROUND_WATER_CREATURE || cat == MobCategory.AXOLOTLS;
    }

    /** Si el combate no se puede probar con este mob, el motivo; si sí, null. */
    private static String combatSkipReason(SelfTestContext c, Entity s) {
        if (!(s instanceof Mob mob)) return "no es un Mob (sin IA de metas)";
        if (isWaterType(c)) return "criatura acuática: el combate se prueba en tierra";
        if (!canFight(c, mob)) return "sin atributo de daño de ataque";
        return null;
    }

    private static String deathCause(LivingEntity e) {
        DamageSource src = e.getLastDamageSource();
        if (src == null) return "causa desconocida";
        String attacker = src.getEntity() != null ? " por " + src.getEntity().getType().builtInRegistryHolder().key().location() : "";
        return src.getMsgId() + attacker;
    }

    private static Entity partOrSelf(LivingEntity s) {
        if (s.isMultipartEntity()) {
            PartEntity<?>[] parts = s.getParts();
            if (parts != null && parts.length > 0) return parts[0];
        }
        return s;
    }

    // ---------------------------------------------------------------------------------------------
    // 1. Captura
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep capture() {
        return SelfTestStep.instant("capture", Need.NONE, c -> {
            Entity spawned = c.type.spawn(c.level, c.subjectPos(), MobSpawnType.COMMAND);
            if (spawned == null) return Verdict.fail("EntityType.spawn devolvió null: no se pudo crear el mob");
            if (!(spawned instanceof LivingEntity living)) {
                spawned.discard();
                return Verdict.skip("no es un ser vivo: las bolas no lo capturan");
            }
            boolean ok = PokeballItem.attemptCatch(living, c.player, PokeballItem.Tier.MASTERBALL,
                    new ItemStack(PokeCraftMod.MASTERBALL.get()));
            if (!ok) {
                if (!living.isRemoved()) living.discard();
                return Verdict.fail("attemptCatch con la Masterball devolvió false");
            }
            List<ItemEntity> drops = c.level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(living.blockPosition()).inflate(8.0D), ie -> MobLevelManager.hasCapturedMob(ie.getItem()));
            if (drops.isEmpty()) return Verdict.fail("la captura dijo true pero no apareció la bola con el mob");
            ItemStack stack = drops.get(0).getItem().copy();
            drops.forEach(Entity::discard);

            List<String> problems = new ArrayList<>();
            CompoundTag tag = MobLevelManager.capturedEntityOf(stack);
            if (tag == null) return Verdict.fail("la bola no contiene CapturedEntity");
            if (!c.typeId.equals(tag.getString("id"))) problems.add("id guardado '" + tag.getString("id") + "'");
            if (CapturedBall.resolve(tag) != PokeCraftMod.MASTERBALL.get()) problems.add("la bola de origen no es la Masterball");
            if (!living.isRemoved()) problems.add("el mob original sigue en el mundo");

            c.ball = stack;
            c.entityTag = tag;
            return summary(problems, List.of(), "capturado con Masterball; la bola guarda el mob");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 2. Despliegue
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep release() {
        return SelfTestStep.instant("release", Need.BALL, c -> {
            Entity s = c.spawnSubject();
            if (s == null) return Verdict.fail("releaseEntity falló o el mob liberado no apareció");
            c.releaseOk = true;
            List<String> problems = new ArrayList<>();
            if (s.getType() != c.type) problems.add("el tipo liberado es distinto");
            if (!MobOrderManager.isFriendly(s)) problems.add("no quedó marcado como aliado");
            if (!c.player.getUUID().equals(MobOrderManager.getOwnerId(s))) problems.add("dueño incorrecto");
            if (MobOrderManager.getOrder(s) != MobOrder.FOLLOW) problems.add("modo inicial " + MobOrderManager.getOrder(s));
            if (MobOrderManager.isPvp(s)) problems.add("sale en PVP en vez de PVE");
            if (s instanceof Mob m && !m.isPersistenceRequired()) problems.add("no es persistente (podría despawnear)");
            if (!s.isAlive()) problems.add("no está vivo");
            return summary(problems, List.of(), "liberado como aliado propio en modo seguir (PVE)");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 3. Órdenes
    // ---------------------------------------------------------------------------------------------

    /** Bastón de prueba con Alcance III: las órdenes globales alcanzan a los aliados de la zona (80 bloques). */
    private static ItemStack staff(SelfTestContext c) {
        ItemStack stack = new ItemStack(PokeCraftMod.TRAINING_STAFF.get());
        stack.enchant(c.level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getHolderOrThrow(com.jose.pokecraft.ai.StaffEnchants.REACH), 3);
        return stack;
    }

    private static SelfTestStep modes() {
        final int window = 15;
        final MobOrder[] orders = MobOrder.values();
        return new SelfTestStep("modes", window * orders.length + 40, Need.RELEASE) {
            private final List<String> problems = new ArrayList<>();
            private final List<String> warnings = new ArrayList<>();
            private Mob mob;
            private Vec3 stayStart = Vec3.ZERO;

            @Override
            public void begin(SelfTestContext c) {
                mob = null;
                Entity s = c.spawnSubject();
                if (s instanceof Mob m) mob = m;
            }

            @Override
            public Verdict poll(SelfTestContext c, int elapsed) {
                if (mob == null) return Verdict.skip("no es un Mob o no se pudo liberar");
                int idx = elapsed / window;
                int phase = elapsed % window;
                if (idx < orders.length) {
                    MobOrder order = orders[idx];
                    if (phase == 0) {
                        MobOrderManager.setOrder(mob, order);
                        if (MobOrderManager.getOrder(mob) != order) problems.add("no acepta el modo " + order);
                        if (mob.getPersistentData().getInt(MobOrderManager.KEY_ORDER) != order.ordinal()) {
                            problems.add("el modo " + order + " no se guarda en el NBT");
                        }
                        stayStart = mob.position();
                    } else if (phase == window - 1) {
                        if (!mob.isAlive()) {
                            String cause = deathCause(mob);
                            problems.add("murió en modo " + order + " (" + cause + ")");
                            if (cause.contains("desconocida")) {
                                // Se destruye solo (temporizador, autodestrucción...): no es un fallo del modo.
                                return Verdict.warn(String.join("; ", problems) + ": ¿mob con autodestrucción?");
                            }
                            return Verdict.fail(String.join("; ", problems));
                        }
                        if (order == MobOrder.STAY) {
                            double dx = mob.getX() - stayStart.x;
                            double dz = mob.getZ() - stayStart.z;
                            if (Math.sqrt(dx * dx + dz * dz) > 1.0D) warnings.add("se movió en modo quieto");
                        }
                    }
                    return null;
                }
                // Rueda de órdenes: cada modo elegido con el bastón en la mano debe aplicarse.
                MobOrderManager.setOrder(mob, MobOrder.STAY);
                c.holdOnly(staff(c));
                try {
                    for (MobOrder order : orders) {
                        if (MobOrderManager.getOrder(mob) == order) continue; // la rueda no repite el modo actual
                        WheelActions.select(c.player, mob.getId(), order.ordinal());
                        if (MobOrderManager.getOrder(mob) != order) {
                            problems.add("la rueda no aplicó el modo " + order + " (quedó en " + MobOrderManager.getOrder(mob) + ")");
                        }
                    }
                } finally {
                    c.clearHands();
                }
                return summary(problems, warnings, "los 5 modos se aplican y guardan; la rueda del bastón los cambia");
            }
        };
    }

    private static SelfTestStep stayAll() {
        return SelfTestStep.instant("stay_all", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof Mob mob)) return Verdict.skip("no es un Mob");
            List<String> problems = new ArrayList<>();
            MobOrderManager.setOrder(mob, MobOrder.FOLLOW);
            c.holdOnly(staff(c));
            try {
                // Shift + bastón sobre el mob NO debe recogerlo (es la orden global).
                c.player.setShiftKeyDown(true);
                c.post(new PlayerInteractEvent.EntityInteract(c.player, InteractionHand.MAIN_HAND, mob));
                if (mob.isRemoved()) problems.add("Shift + bastón sobre el mob lo recogió en vez de ser 'todos quietos'");
                c.post(new PlayerInteractEvent.RightClickItem(c.player, InteractionHand.MAIN_HAND));
            } finally {
                c.player.setShiftKeyDown(false);
                c.clearHands();
            }
            if (MobOrderManager.getOrder(mob) != MobOrder.STAY) {
                problems.add("'todos quietos' no lo dejó en quieto (" + MobOrderManager.getOrder(mob) + ")");
            }
            return summary(problems, List.of(), "Shift + bastón lo deja en quieto");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 4. Captura de un mob con dueño
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep otherOwnerRejectsCapture() {
        return SelfTestStep.instant("other_owner_rejects_capture", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof LivingEntity living)) return Verdict.skip("no es un ser vivo");
            living.getPersistentData().putUUID(MobOrderManager.KEY_OWNER, UUID.randomUUID());
            List<String> problems = new ArrayList<>();
            for (PokeballItem.Tier tier : PokeballItem.Tier.values()) {
                boolean caught = PokeballItem.attemptCatch(living, c.player, tier, new ItemStack(SelfTestContext.ballItem(tier)));
                if (caught || living.isRemoved()) {
                    problems.add("la bola " + tier + " capturó un aliado de otro jugador");
                    break;
                }
            }
            c.level.getEntitiesOfClass(ItemEntity.class, new AABB(living.blockPosition()).inflate(8.0D),
                    ie -> MobLevelManager.hasCapturedMob(ie.getItem())).forEach(Entity::discard);
            return summary(problems, List.of(), "las 5 bolas rechazan un mob con dueño ajeno");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 5. Daño del dueño
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep ownerHits() {
        return SelfTestStep.instant("owner_hits", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof Mob mob)) return Verdict.skip("no es un Mob");
            DamageSource src = c.level.damageSources().playerAttack(c.player);
            Entity target = partOrSelf(mob);
            List<String> problems = new ArrayList<>();
            List<String> warnings = new ArrayList<>();

            MobOrderManager.setOrder(mob, MobOrder.FOLLOW);
            float h0 = mob.getHealth();
            mob.invulnerableTime = 0;
            target.hurt(src, 2.0F);
            if (mob.getHealth() < h0 - 0.001F) problems.add("en modo seguir el dueño pudo dañar a su aliado");

            MobOrderManager.setOrder(mob, MobOrder.STAY);
            float h1 = mob.getHealth();
            mob.invulnerableTime = 0;
            target.hurt(src, 2.0F);
            if (!(mob.getHealth() < h1 - 0.001F)) {
                // ¿Bloqueado por el mod o inmune por sí mismo? Control con un daño sin atacante.
                float h2 = mob.getHealth();
                mob.invulnerableTime = 0;
                mob.hurt(c.level.damageSources().generic(), 2.0F);
                if (mob.getHealth() < h2 - 0.001F) {
                    problems.add("en modo quieto el dueño NO pudo dañarlo (un daño genérico sí): bloqueo del mod");
                } else {
                    warnings.add("el mob es inmune al daño ahora (invulnerabilidad propia): no concluyente");
                }
            }
            if (MobOrderManager.isVengeance(mob)) problems.add("un solo golpe activó la Venganza");
            return summary(problems, warnings, "bloqueado en seguir, permitido en quieto");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 6. Sin curación en combate
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep noHealInCombat() {
        return new SelfTestStep("no_heal_in_combat", 80, Need.RELEASE) {
            private LivingEntity living;
            private float base;
            private boolean controlOk;
            private String skip;

            @Override
            public void begin(SelfTestContext c) {
                living = null;
                skip = null;
                if (!(c.spawnSubject() instanceof LivingEntity l)) {
                    skip = "no es un ser vivo";
                    return;
                }
                if (l.getMaxHealth() <= 2.0F) {
                    skip = "vida máxima demasiado baja para medir curación";
                    return;
                }
                living = l;
                l.setHealth(l.getMaxHealth() * 0.5F);
                c.spawnDummy();
            }

            @Override
            public Verdict poll(SelfTestContext c, int elapsed) {
                if (skip != null) return Verdict.skip(skip);
                if (elapsed == 5) {
                    // (tickCount > 0 es necesario: un timestamp 0 significa "nunca herido")
                    float before = living.getHealth();
                    living.heal(1.0F);
                    controlOk = living.getHealth() > before;
                    living.setHealth(before);

                    living.setLastHurtByMob(c.dummy());
                    base = living.getHealth();
                    living.heal(1.0F);
                    if (living.getHealth() > base + 0.001F) {
                        return Verdict.fail("heal() curó al aliado mientras estaba en combate");
                    }
                    living.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 4));
                    return null;
                }
                if (elapsed >= 45) {
                    boolean effect = living.hasEffect(MobEffects.REGENERATION);
                    living.removeEffect(MobEffects.REGENERATION);
                    if (living.getHealth() > base + 0.001F) {
                        return Verdict.fail("la Regeneración lo curó durante el combate (vida " + base + " -> " + living.getHealth() + ")");
                    }
                    if (!controlOk) return Verdict.warn("control fuera de combate no concluyente (heal() no curó ni sin combate)");
                    if (!effect) return Verdict.pass("heal() bloqueado en combate (el mob es inmune a Regeneración, como los no-muertos; solo se verificó heal() directo)");
                    return Verdict.pass("heal() y Regeneración bloqueados en combate; curación normal fuera de combate");
                }
                return null;
            }
        };
    }

    // ---------------------------------------------------------------------------------------------
    // 7. XP y niveles
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep xpTreat() {
        return SelfTestStep.instant("xp_treat", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof Mob mob)) return Verdict.skip("no es un Mob");
            double unit = MobLevelManager.xpUnit(mob.getType(), c.level);
            if (Double.isNaN(unit) || Double.isInfinite(unit) || unit <= 0.0D) {
                return Verdict.fail("unidad de XP inválida: " + unit);
            }
            MobLevelData before = MobLevelManager.readLive(mob);
            c.holdOnly(new ItemStack(PokeCraftMod.XP_TREAT.get()));
            PlayerInteractEvent.EntityInteract ev = c.post(
                    new PlayerInteractEvent.EntityInteract(c.player, InteractionHand.MAIN_HAND, mob));
            c.clearHands();
            MobLevelData after = MobLevelManager.readLive(mob);
            List<String> problems = new ArrayList<>();
            if (!ev.isCanceled()) problems.add("el evento no se consumió");
            if (!(after.level > before.level || after.xp > before.xp)) problems.add("la golosina no dio XP");
            return summary(problems, List.of(), "la golosina da XP (unidad " + Math.round(unit) + ")");
        });
    }

    private static SelfTestStep xpKill() {
        return SelfTestStep.instant("xp_kill", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof Mob mob)) return Verdict.skip("no es un Mob");
            LivingEntity dummy = c.spawnDummy();
            if (dummy == null) return Verdict.fail("no se pudo crear el blanco");
            MobLevelData before = MobLevelManager.readLive(mob);
            MobLevelManager.awardKillXp(dummy, c.player);
            MobLevelData after = MobLevelManager.readLive(mob);
            if (!(after.level > before.level || after.xp > before.xp)) {
                return Verdict.fail("matar a un mob no dio XP al aliado cercano");
            }
            return Verdict.pass("el aliado recibe XP por una muerte del dueño");
        });
    }

    private static SelfTestStep levelUp() {
        return SelfTestStep.instant("level_up", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof Mob mob)) return Verdict.skip("no es un Mob");
            double unit = MobLevelManager.xpUnit(mob.getType(), c.level);
            AttributeInstance maxHealth = mob.getAttribute(Attributes.MAX_HEALTH);
            double hp0 = maxHealth != null ? maxHealth.getValue() : 0.0D;

            MobLevelData data = MobLevelManager.readLive(mob);
            for (int i = 0; i < 20 && !data.isMaxLevel(); i++) {
                int gained = data.addXp(data.xpNeeded(unit), unit);
                MobLevelManager.writeLive(mob, data);
                if (gained > 0) MobLevelManager.onLevelUp(mob, data);
                data = MobLevelManager.readLive(mob);
            }
            List<String> problems = new ArrayList<>();
            if (data.level != MobLevelData.MAX_LEVEL) problems.add("no llegó al nivel máximo (nivel " + data.level + ")");
            if (maxHealth != null && !(maxHealth.getValue() > hp0 + 1.0E-6D)) {
                problems.add("la vida máxima no aumentó (" + hp0 + " -> " + maxHealth.getValue() + ")");
            }
            return summary(problems, List.of(), "sube hasta el nivel " + MobLevelData.MAX_LEVEL + " y aplica bonificaciones");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 8. Combate
    // ---------------------------------------------------------------------------------------------

    /** Protección (propia / del dueño), ataque y ataque directo contra un cerdo sin IA. */
    private static final class CombatStep extends SelfTestStep {
        enum Scenario { PROTECT_SELF, PROTECT_OWNER, ATTACK, DIRECT, SAME_TYPE }

        private final Scenario scenario;
        private Mob mob;
        private LivingEntity dummy;
        private Verdict early;
        private int aggroTick;
        private int deadTick;
        private String otherTarget;
        private boolean damaged;

        CombatStep(String id, Scenario scenario) {
            super(id, KILL_LIMIT, Need.RELEASE);
            this.scenario = scenario;
        }

        @Override
        public void begin(SelfTestContext c) {
            early = null;
            aggroTick = -1;
            deadTick = -1;
            otherTarget = null;
            damaged = false;
            Entity s = c.spawnSubject();
            String reason = combatSkipReason(c, s);
            if (reason != null) {
                early = Verdict.skip(reason);
                return;
            }
            mob = (Mob) s;
            dummy = scenario == Scenario.SAME_TYPE ? c.spawnWildTwin() : c.spawnDummy();
            if (dummy == null) {
                early = scenario == Scenario.SAME_TYPE
                        ? Verdict.skip("no se pudo crear una copia salvaje del mismo tipo")
                        : Verdict.fail("no se pudo crear el blanco");
                return;
            }
            c.markBaseline();
            switch (scenario) {
                case PROTECT_SELF, PROTECT_OWNER -> MobOrderManager.setOrder(mob, MobOrder.PROTECT);
                case ATTACK, SAME_TYPE -> MobOrderManager.setOrder(mob, MobOrder.ATTACK);
                case DIRECT -> {
                    c.holdOnly(staff(c));
                    c.post(new AttackEntityEvent(c.player, dummy));
                    c.clearHands();
                    if (!dummy.getUUID().equals(MobOrderManager.getDirectTargetId(mob))) {
                        early = Verdict.fail("el ataque directo no se registró en el mob");
                    }
                }
            }
        }

        @Override
        public Verdict poll(SelfTestContext c, int elapsed) {
            if (early != null) return early;
            if (!mob.isAlive()) {
                // Kamikazes (creeper, bombas...) mueren al atacar: no es un fallo del mod si ya había apuntado.
                List<LivingEntity> spawned = c.newLivingSinceBaseline();
                if (!spawned.isEmpty()) {
                    return Verdict.warn("CAMBIO DE FASE: el aliado dejó de existir y apareció " + SelfTestContext.describe(spawned)
                            + (spawned.stream().anyMatch(e -> e.getType() == EntityType.ZOMBIFIED_PIGLIN || e.getType() == EntityType.ZOGLIN)
                            ? " (zombificación vanilla en el Overworld)" : "")
                            + " (tick " + elapsed + ", agro " + (aggroTick >= 0 ? "sí" : "no") + ")");
                }
                String cause = deathCause(mob);
                if (aggroTick >= 0 || (dummy != null && !dummy.isAlive())) {
                    return Verdict.warn("el aliado murió al atacar (" + cause + "): ¿mob kamikaze/explosivo?");
                }
                if (cause.contains("desconocida")) {
                    return Verdict.warn("el aliado murió por sí solo antes de apuntar (" + cause + "): ¿mob con autodestrucción?");
                }
                return Verdict.fail("el aliado murió antes de apuntar al blanco (" + cause + ")");
            }

            if (elapsed == 3) {
                // Se espera unos ticks: las metas ignoran el combate anterior a su instalación.
                if (scenario == Scenario.PROTECT_SELF) {
                    mob.hurt(c.level.damageSources().mobAttack(dummy), 0.5F);
                    mob.setLastHurtByMob(dummy);
                } else if (scenario == Scenario.PROTECT_OWNER) {
                    c.player.setLastHurtByMob(dummy);
                }
            }
            if (aggroTick < 0 && currentTarget(mob) != null) {
                aggroTick = elapsed;
                if (currentTarget(mob) != dummy) otherTarget = currentTarget(mob).getType().builtInRegistryHolder().key().location().toString();
            }
            if (!damaged && dummy.getHealth() < dummy.getMaxHealth() - 0.001F) damaged = true;
            if (deadTick < 0 && !dummy.isAlive()) deadTick = elapsed;

            if (deadTick >= 0) {
                String seen = aggroTick >= 0 ? "agro en tick " + aggroTick : "murió sin observar objetivo";
                if (scenario != Scenario.DIRECT) {
                    return Verdict.pass(seen + ", blanco eliminado en tick " + deadTick
                            + (scenario == Scenario.SAME_TYPE ? " (copia salvaje del mismo tipo)" : ""));
                }
                if (MobOrderManager.getDirectTargetId(mob) == null) {
                    return Verdict.pass(seen + ", blanco eliminado en tick " + deadTick + ", ataque directo limpiado");
                }
                if (elapsed - deadTick > 60) {
                    return Verdict.warn("blanco eliminado pero el ataque directo no se limpió en 60 ticks");
                }
                return null;
            }
            if (aggroTick < 0 && elapsed > AGGRO_LIMIT && scenario == Scenario.SAME_TYPE
                    && (mob.isAlliedTo(dummy) || !mob.canAttack(dummy))) {
                // Regla del juego/mod (misma facción o equipo): no es un fallo de PokeCraft.
                return Verdict.warn("el mob considera aliada a su copia salvaje (misma facción/equipo) y no puede atacarla: regla del juego o del mod original");
            }
            if (aggroTick < 0 && elapsed > AGGRO_LIMIT && !mob.canAttackType(dummy.getType())) {
                return Verdict.warn("este mob no ataca ese tipo de blanco (canAttackType=false): regla del juego, no de PokeCraft " + diag(mob, dummy));
            }
            if (aggroTick < 0 && elapsed > AGGRO_LIMIT && mob.distanceTo(dummy) > 48.0F) {
                return Verdict.warn("el mob se alejó volando/caminando del blanco (" + Math.round(mob.distanceTo(dummy))
                        + " bloques): no concluyente " + diag(mob, dummy));
            }
            if (aggroTick < 0 && elapsed > AGGRO_LIMIT) {
                return Verdict.fail("no apuntó al blanco en " + AGGRO_LIMIT + " ticks (objetivo actual: " + currentTarget(mob) + ") " + diag(mob, dummy));
            }
            return null;
        }

        @Override
        public Verdict onTimeout(SelfTestContext c) {
            if (scenario == Scenario.SAME_TYPE && aggroTick >= 0 && !damaged) {
                return Verdict.warn("apuntó a la copia salvaje del mismo tipo pero no le hizo daño en " + KILL_LIMIT + " ticks");
            }
            if (aggroTick >= 0) {
                return Verdict.warn((otherTarget != null ? "apuntó a otro objetivo (" + otherTarget + ")" : "apuntó al blanco")
                        + " en el tick " + aggroTick + " pero el blanco no murió en " + KILL_LIMIT
                        + " ticks (¿ataque a distancia, sin daño a cerdos o sin alcance?)");
            }
            return Verdict.fail("no apuntó al blanco");
        }
    }

    private static SelfTestStep directCancel() {
        return SelfTestStep.instant("direct_cancel_and_stay_all", Need.RELEASE, c -> {
            Entity s = c.spawnSubject();
            String reason = combatSkipReason(c, s);
            if (reason != null) return Verdict.skip(reason);
            Mob mob = (Mob) s;
            LivingEntity dummy = c.spawnDummy();
            if (dummy == null) return Verdict.fail("no se pudo crear el blanco");
            List<String> problems = new ArrayList<>();
            try {
                c.holdOnly(staff(c));
                c.post(new AttackEntityEvent(c.player, dummy));
                if (!dummy.getUUID().equals(MobOrderManager.getDirectTargetId(mob))) {
                    return Verdict.fail("el ataque directo no se registró");
                }
                c.player.setShiftKeyDown(true);
                c.post(new AttackEntityEvent(c.player, dummy));
                c.player.setShiftKeyDown(false);
                if (MobOrderManager.getDirectTargetId(mob) != null) problems.add("Shift + clic izquierdo no canceló el ataque directo");

                // Todos quietos en pleno ataque directo.
                c.post(new AttackEntityEvent(c.player, dummy));
                c.player.setShiftKeyDown(true);
                c.post(new PlayerInteractEvent.RightClickItem(c.player, InteractionHand.MAIN_HAND));
                c.player.setShiftKeyDown(false);
                if (MobOrderManager.getOrder(mob) != MobOrder.STAY) problems.add("'todos quietos' no lo dejó en quieto");
                if (MobOrderManager.getDirectTargetId(mob) != null) problems.add("'todos quietos' no canceló el ataque directo");
            } finally {
                c.player.setShiftKeyDown(false);
                c.clearHands();
            }
            return summary(problems, List.of(), "cancelar y 'todos quietos' detienen el ataque directo");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 9. Re-encapsulado y liberación salvaje
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep recapturePersist() {
        return SelfTestStep.instant("recapture_persist", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof Mob mob)) return Verdict.skip("no es un Mob");
            MobOrderManager.setOrder(mob, MobOrder.STAY);
            MobOrderManager.setPvp(mob, true);
            double unit = MobLevelManager.xpUnit(mob.getType(), c.level);
            MobLevelData data = MobLevelManager.readLive(mob);
            data.addXp(data.xpNeeded(unit), unit);
            MobLevelManager.writeLive(mob, data);
            int levelBefore = MobLevelManager.readLive(mob).level;

            List<ItemStack> before = c.snapshotInventory();
            List<String> problems = new ArrayList<>();
            c.holdOnly(staff(c));
            try {
                WheelActions.select(c.player, mob.getId(), WheelActions.ACTION_RETRIEVE);
            } finally {
                c.clearHands();
            }
            if (!mob.isRemoved()) return Verdict.fail("la opción «recoger» de la rueda no recogió al mob");
            ItemStack got = c.takeNewBall(before);
            if (got == null) return Verdict.fail("el mob desapareció pero no llegó ninguna bola al inventario");

            CompoundTag tag = MobLevelManager.capturedEntityOf(got);
            if (tag == null) return Verdict.fail("la bola recuperada está vacía");
            CompoundTag persistent = MobLevelManager.persistentOf(tag);
            if (persistent.getInt(MobOrderManager.KEY_ORDER) != MobOrder.STAY.ordinal()) problems.add("la bola no conserva el modo");
            if (!persistent.getBoolean(MobOrderManager.KEY_PVP)) problems.add("la bola no conserva PVP");
            if (levelBefore > 0 && MobLevelData.read(persistent, c.level.registryAccess()).level != levelBefore) {
                problems.add("la bola no conserva el nivel");
            }
            Item origin = CapturedBall.resolve(tag);
            if (origin != PokeCraftMod.MASTERBALL.get()) problems.add("la bola recuperada no es la de origen (Masterball)");

            Entity again = c.spawnSubjectFrom(tag);
            if (again == null) {
                problems.add("la bola recuperada no se puede volver a liberar");
            } else {
                if (MobOrderManager.getOrder(again) != MobOrder.STAY) problems.add("al volver a liberar pierde el modo");
                if (!MobOrderManager.isPvp(again)) problems.add("al volver a liberar pierde PVP");
                if (again instanceof Mob m2 && levelBefore > 0 && MobLevelManager.readLive(m2).level != levelBefore) {
                    problems.add("al volver a liberar pierde el nivel");
                }
            }
            return summary(problems, List.of(), "recoger desde la rueda devuelve la bola y conserva modo, PVP y nivel");
        });
    }

    private static SelfTestStep wildReleaseItem() {
        return SelfTestStep.instant("wild_release_item", Need.RELEASE, c -> {
            if (!(c.spawnSubject() instanceof Mob mob)) return Verdict.skip("no es un Mob");
            c.holdOnly(new ItemStack(PokeCraftMod.WILD_RELEASE.get()));
            PlayerInteractEvent.EntityInteract ev = c.post(
                    new PlayerInteractEvent.EntityInteract(c.player, InteractionHand.MAIN_HAND, mob));
            c.clearHands();
            List<String> problems = new ArrayList<>();
            if (!ev.isCanceled()) problems.add("el evento no se consumió");
            if (MobOrderManager.isFriendly(mob)) problems.add("sigue siendo aliado tras el ítem de liberación");
            if (!mob.isAlive()) problems.add("el mob murió al liberarse");
            return summary(problems, List.of(), "el ítem devuelve el mob a estado salvaje");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // 10. Tarro (queda colocado al final para la revisión visual)
    // ---------------------------------------------------------------------------------------------

    private static SelfTestStep jar() {
        return SelfTestStep.instant("jar", Need.BALL, c -> {
            List<String> problems = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            BlockPos pos = c.jarPos();
            BlockState state = PokeCraftMod.MOB_JAR_BLOCK.get().defaultBlockState();
            c.level.setBlock(pos, state, 3);
            if (!(c.level.getBlockEntity(pos) instanceof MobJarBlockEntity jar)) {
                return Verdict.fail("el tarro no creó su entidad de bloque");
            }
            c.jarPlaced = true;
            c.jarBlockPos = pos;
            c.arena.buildWall(pos.getX(), pos.getX() + 1);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);

            // Insertar
            ItemInteractionResult in = c.level.getBlockState(pos)
                    .useItemOn(c.ball.copy(), c.level, c.player, InteractionHand.MAIN_HAND, hit);
            if (!in.consumesAction() || !jar.hasStoredEntity()) {
                problems.add("el tarro no aceptó la bola llena");
            } else if (!c.typeId.equals(jar.getStoredEntityTag().getString("id"))) {
                problems.add("el tarro guardó un id distinto");
            }

            // Extraer (Shift + manos vacías)
            if (jar.hasStoredEntity()) {
                List<ItemStack> before = c.snapshotInventory();
                c.clearHands();
                InteractionResult out;
                try {
                    c.player.setShiftKeyDown(true);
                    out = c.level.getBlockState(pos).useWithoutItem(c.level, c.player, hit);
                } finally {
                    c.player.setShiftKeyDown(false);
                }
                ItemStack back = c.takeNewBall(before);
                if (!out.consumesAction() || back == null) {
                    problems.add("no se pudo sacar el mob del tarro");
                } else {
                    if (jar.hasStoredEntity()) problems.add("el tarro conserva el mob tras sacarlo");
                    CompoundTag tag = MobLevelManager.capturedEntityOf(back);
                    if (tag == null || !c.typeId.equals(tag.getString("id"))) problems.add("la bola extraída no contiene el mob");
                    else if (CapturedBall.resolve(tag) != PokeCraftMod.MASTERBALL.get()) problems.add("la bola extraída no es la de origen");
                    // Volver a meterlo para dejarlo en la fila final.
                    c.level.getBlockState(pos).useItemOn(back, c.level, c.player, InteractionHand.MAIN_HAND, hit);
                }
            }

            // Garantiza que el tarro final tenga el mob aunque algo fallara.
            if (!jar.hasStoredEntity() && c.entityTag != null) {
                jar.setStoredEntityTag(c.entityTag.copy());
                warnings.add("el mob se colocó en el tarro por código para la fila final");
            }
            jar.setCustomName(c.type.getDescription());
            return summary(problems, warnings, "meter y sacar del tarro funciona; tarro " + c.jarSlot + " colocado");
        });
    }

    // ---------------------------------------------------------------------------------------------
    // Seguir al dueño
    // ---------------------------------------------------------------------------------------------

    /** El aliado aparece a 16 bloques del dueño en modo seguir y debe acercarse al menos 5 bloques. */
    private static SelfTestStep followOwner() {
        return new SelfTestStep("follow_owner", 1200, Need.RELEASE) {
            private Mob mob;
            private String skip;
            private double start;
            private double best;

            @Override
            public void begin(SelfTestContext c) {
                skip = null;
                mob = null;
                Entity s = c.entityTag == null ? null : c.spawnSubjectAt(c.entityTag, c.farPos());
                if (!(s instanceof Mob m)) {
                    skip = "no es un Mob";
                    return;
                }
                if (isWaterType(c) || m instanceof net.minecraft.world.entity.monster.Guardian) {
                    skip = "criatura acuática: no se mueve en tierra";
                    return;
                }
                double speed = 0.0D;
                if (m.getAttributes().hasAttribute(Attributes.MOVEMENT_SPEED)) speed = m.getAttributeValue(Attributes.MOVEMENT_SPEED);
                if (m.getAttributes().hasAttribute(Attributes.FLYING_SPEED)) speed = Math.max(speed, m.getAttributeValue(Attributes.FLYING_SPEED));
                if (m.getType() == EntityType.SHULKER) {
                    skip = "el shulker no se desplaza por sí mismo (solo se teletransporta)";
                    return;
                }
                if (speed <= 0.0D) {
                    skip = "el mob no se mueve (velocidad 0)";
                    return;
                }
                mob = m;
                MobOrderManager.setOrder(mob, MobOrder.FOLLOW);
                start = horizontal(mob, c.player);
                best = start;
            }

            @Override
            public Verdict poll(SelfTestContext c, int elapsed) {
                if (skip != null) return Verdict.skip(skip);
                if (!mob.isAlive()) return Verdict.fail("el aliado murió mientras seguía al dueño (" + deathCause(mob) + ")");
                best = Math.min(best, horizontal(mob, c.player));
                if (start - best >= 5.0D) {
                    return Verdict.pass("siguió al dueño: de " + Math.round(start) + " a " + Math.round(best) + " bloques (tick " + elapsed + ")");
                }
                return null;
            }

            @Override
            public Verdict onTimeout(SelfTestContext c) {
                if (start - best >= 2.0D) {
                    return Verdict.warn("se acercó poco al dueño: de " + Math.round(start) + " a " + Math.round(best) + " bloques");
                }
                return Verdict.fail("no siguió al dueño en modo seguir (distancia inicial " + Math.round(start) + ", mejor " + Math.round(best) + ")");
            }
        };
    }

    // ---------------------------------------------------------------------------------------------
    // Cambio de fase al bajar la vida
    // ---------------------------------------------------------------------------------------------

    /**
     * Baja la vida del aliado de forma progresiva (10 % de la vida máxima cada 5 ticks, con daño sin atacante para no
     * activar la Venganza) y observa si genera entidades o se transforma: jefes que invocan, mobs con segunda fase...
     * Si el aliado deja de existir y aparece otra entidad, el mob ha perdido su condición de aliado: se informa.
     */
    private static final class PhaseStep extends SelfTestStep {
        private LivingEntity living;
        private float max;
        private String skip;
        private List<LivingEntity> summoned = List.of();
        private int summonPct = -1;

        PhaseStep() {
            super("phase_change", 400, Need.RELEASE);
        }

        @Override
        public void begin(SelfTestContext c) {
            skip = null;
            summoned = List.of();
            summonPct = -1;
            Entity s = c.spawnSubject();
            if (!(s instanceof LivingEntity l)) {
                skip = "no es un ser vivo";
                return;
            }
            living = l;
            max = Math.max(1.0F, l.getMaxHealth());
            if (s instanceof Mob m) MobOrderManager.setOrder(m, MobOrder.STAY);
            c.markBaseline();
        }

        private int pct() {
            return Math.round(100.0F * living.getHealth() / max);
        }

        @Override
        public Verdict poll(SelfTestContext c, int elapsed) {
            if (skip != null) return Verdict.skip(skip);
            if (!living.isAlive()) {
                List<LivingEntity> spawned = c.newLivingSinceBaseline();
                if (!spawned.isEmpty()) {
                    return Verdict.warn("CAMBIO DE FASE: al llegar a " + pct() + "% de vida el aliado dejó de existir y apareció "
                            + SelfTestContext.describe(spawned) + " (el aliado se pierde)");
                }
                return Verdict.pass("murió sin generar otras entidades");
            }
            List<LivingEntity> now = c.newLivingSinceBaseline();
            if (!now.isEmpty() && summoned.isEmpty()) {
                summoned = now;
                summonPct = pct();
            }
            if (elapsed % 5 == 0) {
                living.invulnerableTime = 0;
                partOrSelf(living).hurt(c.level.damageSources().generic(), Math.max(1.0F, max * 0.1F));
            }
            if (elapsed == 60 && living.getHealth() >= max - 0.001F) {
                return Verdict.warn("inmune al daño: no se pudo comprobar el cambio de fase");
            }
            if (living.getHealth() <= max * 0.05F) {
                if (!summoned.isEmpty()) {
                    return Verdict.pass("invocó " + SelfTestContext.describe(summoned) + " al " + summonPct
                            + "% de vida; el aliado sigue siendo aliado");
                }
                return Verdict.pass("bajó al " + pct() + "% de vida sin cambio de fase ni invocaciones");
            }
            return null;
        }

        @Override
        public Verdict onTimeout(SelfTestContext c) {
            return Verdict.warn("la vida no llegó al 5% en el tiempo previsto (" + pct() + "%)");
        }
    }
}
