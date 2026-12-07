package com.jose.pokecraft.ai.goal;
 
import com.jose.pokecraft.ai.MobOrderManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
 
import java.util.EnumSet;
 
/**
 * Equivalente al FollowOwnerGoal vanilla, pero para CUALQUIER {@link Mob} (el vanilla exige TamableAnimal).
 * Solo se ocupa del desplazamiento; no toca el objetivo de ataque.
 * Si el mob tiene un objetivo vivo, cede el control para que las metas nativas (melee, arco...) actúen.
 */
public class FollowOwnerMobGoal extends Goal implements ManagedGoal {
    /** 3 segundos sin combate antes de permitir el teletransporte. */
    private static final int TELEPORT_CALM_TICKS = 60;
 
    private final Mob mob;
    private final double speed;
    private final double startDistSqr;
    private final double stopDistSqr;
    private final double teleportDistSqr;
 
    private Player owner;
    private int timeToRecalcPath;

    /** Cada cuántos ticks se comprueba si el mob avanza; si no lo hace, se le ayuda a moverse. */
    private static final int PROGRESS_CHECK_TICKS = 40;
    private static final double MIN_PROGRESS = 0.75D;
    private static final int ASSIST_TICKS = 60;
    private int progressTimer;
    private double progressRef;
    private int assistTicks;
 
    public FollowOwnerMobGoal(Mob mob, double speed, float startDistance, float stopDistance, float teleportDistance) {
        this.mob = mob;
        this.speed = speed;
        this.startDistSqr = startDistance * startDistance;
        this.stopDistSqr = stopDistance * stopDistance;
        this.teleportDistSqr = teleportDistance * teleportDistance;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }
 
    private boolean hasLiveTarget() {
        LivingEntity target = mob.getTarget();
        return target != null && target.isAlive();
    }
 
    @Override
    public boolean canUse() {
        Player candidate = MobOrderManager.getOwner(mob);
        if (candidate == null || candidate.isSpectator() || !candidate.isAlive()) return false;
        if (hasLiveTarget() || mob.isLeashed() || mob.isPassenger()) return false;
        if (mob.distanceToSqr(candidate) < startDistSqr) return false;
        this.owner = candidate;
        return true;
    }
 
    @Override
    public boolean canContinueToUse() {
        if (owner == null || !owner.isAlive() || hasLiveTarget() || mob.isLeashed() || mob.isPassenger()) return false;
        return mob.distanceToSqr(owner) > stopDistSqr;
    }
 
    @Override
    public void start() {
        timeToRecalcPath = 0;
        progressTimer = 0;
        assistTicks = 0;
        progressRef = owner != null ? horizontalDistance(owner) : 0.0D;
    }
 
    @Override
    public void stop() {
        owner = null;
        mob.getNavigation().stop();
    }
 
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }
 
    @Override
    public void tick() {
        if (owner == null) return;
        mob.getLookControl().setLookAt(owner, 10.0F, mob.getMaxHeadXRot());
        trackProgress();
        if (assistTicks > 0) {
            assistTicks--;
            assistMove();
        }
        if (--timeToRecalcPath > 0) return;
        timeToRecalcPath = adjustedTickDelay(10);
 
        // Solo se teletransporta si lleva TELEPORT_CALM_TICKS sin objetivo ni daño dado/recibido. Si el mob
        // acaba de pelear lejos del dueño, vuelve caminando; así no hay bucle de huir y teletransportarse.
        // Tampoco se teletransporta si el dueño no está en tierra firme (Elytra, nadando, en un bote, volando en
        // creativo...): el destino sería el aire o el agua y el mob moriría por caída o ahogamiento.
        boolean calm = MobOrderManager.ticksSinceCombat(mob) >= TELEPORT_CALM_TICKS;
        if (calm && isOwnerOnSolidGround(owner) && mob.distanceToSqr(owner) >= teleportDistSqr) {
            teleportToOwner();
        } else {
            mob.getNavigation().moveTo(owner, speed);
        }
    }
 
    private double horizontalDistance(Player target) {
        return Math.sqrt(mob.distanceToSqr(target.getX(), mob.getY(), target.getZ()));
    }

    /**
     * Mobs cuyo control de movimiento no obedece a la navegación (ghast, vex, slimes, dragones de mods...) se
     * quedaban quietos en modo seguir. Si en {@value #PROGRESS_CHECK_TICKS} ticks no se acercan al menos
     * {@value #MIN_PROGRESS} bloques, se activa un empuje de apoyo hacia el dueño durante {@value #ASSIST_TICKS} ticks.
     */
    private void trackProgress() {
        if (++progressTimer < PROGRESS_CHECK_TICKS) return;
        progressTimer = 0;
        double now = horizontalDistance(owner);
        if (progressRef - now < MIN_PROGRESS && now > Math.sqrt(stopDistSqr) + 1.0D) {
            assistTicks = ASSIST_TICKS;
        }
        progressRef = now;
    }

    private void assistMove() {
        // El shulker no se desplaza por sí mismo: solo se teletransporta.
        if (mob.getType() == EntityType.SHULKER || mob.isLeashed() || mob.isPassenger()) return;
        Vec3 toOwner = owner.position().subtract(mob.position());
        Vec3 flat = new Vec3(toOwner.x, 0.0D, toOwner.z);
        if (flat.lengthSqr() < 1.0E-4D) return;
        flat = flat.normalize();
        mob.setYRot((float) (Mth.atan2(flat.z, flat.x) * (180.0D / Math.PI)) - 90.0F);
        mob.yHeadRot = mob.getYRot();

        boolean flying = mob.isNoGravity() || mob instanceof FlyingMob || mob instanceof FlyingAnimal
                || mob.getNavigation() instanceof FlyingPathNavigation;
        Vec3 dm = mob.getDeltaMovement();
        if (flying) {
            Vec3 push = toOwner.normalize().scale(0.25D);
            mob.setDeltaMovement(dm.scale(0.5D).add(push.scale(0.5D)));
        } else if (mob.onGround()) {
            // Saltito hacia el dueño (los slimes se mueven a saltos).
            if (mob.tickCount % 10 == 0) {
                mob.setDeltaMovement(flat.x * 0.25D, 0.42D, flat.z * 0.25D);
            }
        } else {
            mob.setDeltaMovement(flat.x * 0.2D, dm.y, flat.z * 0.2D);
        }
        mob.hasImpulse = true;
    }

    private static boolean isOwnerOnSolidGround(Player owner) {
        if (owner.isFallFlying() || owner.getAbilities().flying) return false;
        if (owner.isInWaterOrBubble() || owner.isInLava() || owner.isSwimming()) return false;
 
        // Montado: se mira la montura. Un bote flota sobre agua, así que nunca cuenta como tierra firme.
        Entity base = owner.getVehicle() != null ? owner.getVehicle() : owner;
        if (base instanceof Boat) return false;
        return base.onGround();
    }
 
    private void teleportToOwner() {
        BlockPos base = owner.blockPosition();
        for (int i = 0; i < 10; i++) {
            int dx = mob.getRandom().nextIntBetweenInclusive(-3, 3);
            int dy = mob.getRandom().nextIntBetweenInclusive(-1, 1);
            int dz = mob.getRandom().nextIntBetweenInclusive(-3, 3);
            if (Math.abs(dx) < 2 && Math.abs(dz) < 2) continue;
            if (tryTeleportTo(base.offset(dx, dy, dz))) return;
        }
    }
 
    private boolean tryTeleportTo(BlockPos pos) {
        var level = mob.level();
        boolean aquatic = mob instanceof WaterAnimal;
        boolean flying = mob.isNoGravity() || mob.getType().is(net.minecraft.tags.EntityTypeTags.FALL_DAMAGE_IMMUNE);
 
        if (aquatic) {
            if (!level.getFluidState(pos).is(FluidTags.WATER)) return false;
        } else if (!flying) {
            BlockPos below = pos.below();
            if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        }
 
        AABB moved = mob.getBoundingBox().move(
                pos.getX() + 0.5D - mob.getX(),
                pos.getY() - mob.getY(),
                pos.getZ() + 0.5D - mob.getZ());
        if (!level.noCollision(mob, moved)) return false;
 
        mob.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, mob.getYRot(), mob.getXRot());
        mob.getNavigation().stop();
        return true;
    }
}