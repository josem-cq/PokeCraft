package com.jose.pokecraft.item;

import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.entity.PokeballProjectileEntity;
import com.jose.pokecraft.pokedex.CaptureRules;
import com.jose.pokecraft.pokedex.PokedexManager;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

public class PokeballItem extends Item {
    public enum Tier { POKEBALL, GREATBALL, SUPERBALL, ULTRABALL, MASTERBALL }

    private static final Logger LOGGER = LogUtils.getLogger();

    private final Tier tier;

    public PokeballItem(Properties properties, Tier tier) {
        super(properties);
        this.tier = tier;
    }

    public Tier getTier() {
        return tier;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, net.minecraft.world.InteractionHand hand) {
        ItemStack itemstack = player.getItemInHand(hand);

        level.playSound(null, player.getX(), player.getY(), player.getZ(),
            SoundEvents.SNOWBALL_THROW, SoundSource.NEUTRAL, 0.5F, 0.4F / (level.getRandom().nextFloat() * 0.4F + 0.8F));

        player.getCooldowns().addCooldown(this, 20);

        if (!level.isClientSide()) {
            PokeballProjectileEntity projectile = new PokeballProjectileEntity(level, player, tier);
            projectile.setItem(itemstack);
            projectile.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 1.5F, 1.0F);
            level.addFreshEntity(projectile);
        }

        player.awardStat(Stats.ITEM_USED.get(this));
        if (!player.getAbilities().instabuild) {
            itemstack.shrink(1);
        }

        return InteractionResultHolder.sidedSuccess(itemstack, level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);

        switch (tier) {
            case POKEBALL -> {
                tooltipComponents.add(Component.literal("§7Tier: Poké Ball Básica (Bonus: 1.0x)"));
                tooltipComponents.add(Component.literal("§8-----------------"));
                tooltipComponents.add(Component.literal("§a• Pasivos: §f100% de probabilidad fija."));
                tooltipComponents.add(Component.literal("§e• Neutrales: §fFórmula + 20% extra."));
                tooltipComponents.add(Component.literal("§c• Hostiles: §fFórmula basada en HP max/actual."));
            }
            case GREATBALL -> {
                tooltipComponents.add(Component.literal("§7Tier: Great Ball (Bonus: 1.3x)"));
                tooltipComponents.add(Component.literal("§8-----------------"));
                tooltipComponents.add(Component.literal("§a• Pasivos: §f100% de probabilidad fija."));
                tooltipComponents.add(Component.literal("§e• Neutrales/Hostiles: §fMultiplicador 1.3x."));
            }
            case SUPERBALL -> {
                tooltipComponents.add(Component.literal("§7Tier: Super Ball (Bonus: 1.8x)"));
                tooltipComponents.add(Component.literal("§8-----------------"));
                tooltipComponents.add(Component.literal("§a• Pasivos: §f100% de probabilidad fija."));
                tooltipComponents.add(Component.literal("§e• Neutrales/Hostiles: §fMultiplicador 1.8x."));
            }
            case ULTRABALL -> {
                tooltipComponents.add(Component.literal("§7Tier: Ultra Ball (Bonus: 2.5x)"));
                tooltipComponents.add(Component.literal("§8-----------------"));
                tooltipComponents.add(Component.literal("§a• Pasivos: §f100% de probabilidad fija."));
                tooltipComponents.add(Component.literal("§e• Neutrales/Hostiles: §fMultiplicador 2.5x."));
            }
            case MASTERBALL -> {
                tooltipComponents.add(Component.literal("§6Tier: Master Ball"));
                tooltipComponents.add(Component.literal("§8-----------------"));
                tooltipComponents.add(Component.literal("§b• Todos los Mobs: §fCaptura instantánea del 100%."));
            }
        }

        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData != null && customData.copyTag().contains("CapturedEntity")) {
            CompoundTag entityTag = customData.copyTag().getCompound("CapturedEntity");
            tooltipComponents.add(Component.literal("§8-----------------"));
            // Nombre, Modo (con su estado PVE/PVP), Salud, Armadura, Daño, efectos e ID: todo calculado de forma universal.
            CapturedMobStats.appendTooltip(tooltipComponents, entityTag, context, false);
        }
    }

    public static boolean attemptCatch(LivingEntity target, Player player, Tier tier, ItemStack thrownStack) {
        if (target.level().isClientSide()) return false;

        if (target instanceof Player) {
            return false;
        }

        // No se captura un mob moribundo (las partes de un jefe multi-parte pueden seguir siendo golpeables
        // mientras muere).
        if (target.isDeadOrDying()) {
            return false;
        }

        // Modo Venganza: inmune a la captura con cualquier bola (incluida la Master Ball).
        if (MobOrderManager.isVengeance(target)) {
            player.displayClientMessage(Component.translatable("message.pokecraft.vengeance.no_capture", target.getDisplayName()), true);
            return false;
        }

        // Aliado de OTRO jugador: no se puede capturar con ninguna bola (tampoco con la Master Ball). Un aliado propio
        // sí (la bola lo guarda como siempre) y un mob que volvió a ser salvaje ya no es aliado de nadie.
        UUID allyOwner = MobOrderManager.getOwnerId(target);
        if (MobOrderManager.isFriendly(target) && allyOwner != null && !allyOwner.equals(player.getUUID())) {
            player.displayClientMessage(Component.translatable("message.pokecraft.capture.other_ally", target.getDisplayName()), true);
            return false;
        }

        // Solo se capturan tipos con huevo de aparición (más Ender Dragon y Wither).
        if (!CaptureRules.isCapturable(target.getType())) {
            player.displayClientMessage(Component.translatable("message.pokecraft.not_capturable", target.getType().getDescription()), true);
            return false;
        }

        boolean isEnderDragon = target.getType() == EntityType.ENDER_DRAGON;
        if (tier == Tier.MASTERBALL || isEnderDragon) {
            return executeCatch(target, player, thrownStack);
        }

        boolean isPassive = (target instanceof Animal || target instanceof Villager || target instanceof WaterAnimal)
                && !(target instanceof NeutralMob);
        if (isPassive) {
            return executeCatch(target, player, thrownStack);
        }

        float hpMax = target.getMaxHealth();
        float hpCurrent = target.getHealth();
        if (hpMax <= 0.0f) hpMax = 1.0f;

        float ballBonus = switch (tier) {
            case POKEBALL -> 1.0f;
            case GREATBALL -> 1.3f;
            case SUPERBALL -> 1.8f;
            case ULTRABALL -> 2.5f;
            case MASTERBALL -> 10.0f;
        };

        boolean hasNegativeEffect = target.getActiveEffects().stream()
                .anyMatch(effect -> !effect.getEffect().value().isBeneficial());
        float statusBonus = hasNegativeEffect ? 1.25f : 1.0f;

        boolean isNeutral = target instanceof NeutralMob;
        float mobType = isNeutral ? 0.20f : 0.0f;

        float catchRate;
        double expComponent = 77.0 * (1.0 - Math.exp(-0.033 * 2.0 * Math.sqrt(hpMax)));

        if (hpMax >= 12.0f) {
            catchRate = (float) (((3.0f * hpMax - 2.0f * hpCurrent) / (3.0f * hpMax))
                        * (12.0f / expComponent)
                        * ballBonus * statusBonus + mobType);
        } else {
            catchRate = ((5.0f * hpMax - hpCurrent) / (5.0f * hpMax)) * ballBonus * statusBonus + mobType;
        }

        catchRate = Math.clamp(catchRate, 0.0f, 1.0f);

        if (target.level().getRandom().nextFloat() <= catchRate) {
            return executeCatch(target, player, thrownStack);
        }

        return false;
    }

    private static boolean executeCatch(LivingEntity target, Player player, ItemStack thrownStack) {
        CompoundTag entityTag = new CompoundTag();
        target.save(entityTag);

        entityTag.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString());
        // La bola de origen (la que se lanzó) y el nombre del mob los graba CapturedBall.createFilled.
        ItemStack filledStack = CapturedBall.createFilled(thrownStack.getItem(), entityTag,
                target.hasCustomName() ? target.getCustomName() : null);

        ItemEntity itemEntity = new ItemEntity(target.level(), target.getX(), target.getY(), target.getZ(), filledStack);
        itemEntity.setPickUpDelay(20);
        target.level().addFreshEntity(itemEntity);

        // PokéDex: una captura exitosa desbloquea el mob (se registra donde estaba el mob al capturarlo).
        if (player instanceof ServerPlayer serverPlayer) {
            PokedexManager.unlock(serverPlayer, target);
        }

        target.discard();
        return true;
    }

    /**
     * Libera el mob guardado. Devuelve false si no se pudo (sin dueño, tipo de entidad que ya no existe, NBT que un
     * mod no logra cargar, UUID ya presente...): el llamador debe devolver la bola intacta, nunca destruirla con el
     * mob dentro. No lanza excepciones: un mob de otro mod con datos inesperados no debe tumbar el servidor.
     */
    public static boolean releaseEntity(ServerLevel level, CompoundTag entityTag, BlockPos pos, @Nullable Player player) {
        // Sin dueño (se desconectó con la bola en el aire) no hay a quién asignar el mob: antes era un NPE.
        if (player == null) {
            return false;
        }

        try {
            Entity entity = EntityType.loadEntityRecursive(entityTag, level, e -> {
                e.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, level.getRandom().nextFloat() * 360.0F, 0.0F);
                return e;
            });
            if (entity == null) {
                return false;
            }

            if (entity instanceof LivingEntity living) {
                CompoundTag persistent = living.getPersistentData();
                persistent.putBoolean("PokeCraftFriendly", true);
                persistent.putUUID("OwnerUUID", player.getUUID());
                // El modo (seguir / quieto / proteger...) viaja dentro del NBT guardado ("NeoForgeData") a través de
                // bolas, tarros, inventarios y reinicios: se conserva tal cual. Solo un mob sin modo guardado (salvaje
                // recién capturado) sale con el de por defecto, "siguiendo". Se reescribe normalizado por si el valor
                // guardado no fuese válido.
                persistent.putInt(MobOrderManager.KEY_ORDER, MobOrderManager.getOrder(living).ordinal());
                // El estado PVP/PVE viaja igual, de forma independiente del modo. Sin dato guardado (mob salvaje
                // recién capturado) sale en PVE; se reescribe explícito para que quede siempre normalizado.
                persistent.putBoolean(MobOrderManager.KEY_PVP, MobOrderManager.isPvpFromSavedEntity(entityTag));
                // La bola de origen viaja con el mob vivo en sus datos persistentes (ver CapturedBall).
                CapturedBall.stamp(persistent, CapturedBall.resolve(entityTag));
            }
            // Nunca despawnea ni cuenta para el mobcap: solo desaparece por captura (Shift + clic derecho) o muerte.
            if (entity instanceof Mob mob) {
                MobOrderManager.protectFromDespawn(mob);
            }

            if (!level.addFreshEntity(entity)) {
                return false;
            }
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.NEUTRAL, 1.0f, 1.0f);
            return true;
        } catch (RuntimeException ex) {
            LOGGER.error("No se pudo liberar la entidad guardada '{}'", entityTag.getString("id"), ex);
            return false;
        }
    }
}