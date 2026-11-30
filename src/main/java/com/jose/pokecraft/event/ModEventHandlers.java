package com.jose.pokecraft.event;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.DirectAttackManager;
import com.jose.pokecraft.ai.MobOrder;
import com.jose.pokecraft.ai.LookIndicatorManager;
import com.jose.pokecraft.ai.MobOrderManager;
import com.jose.pokecraft.ai.MobStatusDisplay;
import com.jose.pokecraft.ai.VengeanceManager;
import com.jose.pokecraft.item.CapturedBall;
import com.jose.pokecraft.item.PokeballItem;
import com.jose.pokecraft.pokedex.CaptureRules;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.MobDespawnEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.UUID;

@EventBusSubscriber(modid = PokeCraftMod.MOD_ID)
public class ModEventHandlers {

    /**
     * Las metas (Goal) no se serializan: tras cargar un chunk, reiniciar el servidor, cambiar de dimensión o
     * liberar el mob desde la bola, el mob vuelve con su IA vanilla. Aquí se reinstala la IA del modo guardado.
     */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof Mob mob && MobOrderManager.isFriendly(mob)) {
            // También cubre aliados guardados antes de este cambio: al cargarse quedan protegidos.
            MobOrderManager.protectFromDespawn(mob);
            MobOrderManager.apply(mob, MobOrderManager.getOrder(mob));
        }
    }

    /**
     * Red de seguridad: si algún mod o regla de despawn llegase a evaluar a un aliado capturado, se prohíbe.
     * (La persistencia ya hace que vanilla ni lo evalúe; esto cubre lógica de otros mods.)
     */
    @SubscribeEvent
    public static void onMobDespawn(MobDespawnEvent event) {
        Mob mob = event.getEntity();
        if (!mob.level().isClientSide && MobOrderManager.isFriendly(mob)) {
            event.setResult(MobDespawnEvent.Result.DENY);
        }
    }

    /**
     * Filtro previo a cualquier cambio de objetivo de un mob de PokeCraft, venga de donde venga (metas nativas,
     * ira de neutrales, otros mods): si el modo actual no permite ese objetivo (cualquiera en Seguir/Quieto;
     * el dueño y sus aliados en el resto; y en PVE tampoco jugadores ni aliados de otros jugadores), se sustituye
     * por "sin objetivo". Es lo que permite que el modo Libre conserve la IA nativa sin que el mob llegue a
     * apuntar al dueño ni un instante.
     */
    @SubscribeEvent
    public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide()) return;
        LivingEntity newTarget = event.getNewAboutToBeSetTarget();
        if (newTarget == null || !MobOrderManager.isFriendly(mob)) return;
        if (!MobOrderManager.isTargetAllowed(mob, newTarget, MobOrderManager.getOrder(mob))) {
            event.setNewAboutToBeSetTarget(null);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Órdenes con el bastón en la mano principal
    // ---------------------------------------------------------------------------------------------

    /**
     * Clic izquierdo con el bastón en la mano principal:
     *  - Con Shift: cancela el ataque directo (el golpe vanilla no se toca).
     *  - Sobre un aliado propio en modo Quieto: no se alterna nada; el golpe vanilla funciona como daño normal.
     *  - Sobre un aliado propio en cualquier otro modo: alterna su estado PVP/PVE (se guarda en sus datos
     *    persistentes y viaja con la bola / el tarro) y se cancela el golpe.
     *  - Sobre cualquier otra entidad: ataque directo de todos los aliados (el golpe vanilla se ejecuta igual).
     * (Con el bastón en la mano secundaria no se hace nada: el ataque siempre usa la mano principal.)
     */
    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) return;

        if (player.isShiftKeyDown()) {
            DirectAttackManager.cancelDirectAttack(player);
            return;
        }

        // Los mobs multi-parte reciben el golpe en una PartEntity: se sube al padre.
        LivingEntity clicked = CaptureRules.resolveTarget(event.getTarget());
        if (clicked instanceof Mob ally
                && MobOrderManager.isFriendly(ally)
                && !MobOrderManager.isVengeance(ally)
                && player.getUUID().equals(MobOrderManager.getOwnerId(ally))) {
            // Quieto: el clic es un golpe normal (el dueño solo puede dañar a su aliado en este modo).
            if (MobOrderManager.getOrder(ally) == MobOrder.STAY) return;

            boolean pvp = MobOrderManager.togglePvp(ally);
            MobStatusDisplay.showPvpToggled(player, ally, pvp);
            event.getEntity().level().playSound(null, ally.blockPosition(),
                    SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.8f, pvp ? 0.8f : 1.4f);
            event.setCanceled(true);
            return;
        }

        DirectAttackManager.startDirectAttack(player, event.getTarget());
    }

    /** Shift + clic izquierdo con el bastón sobre un bloque: también cancela (no hace falta apuntar a una entidad). */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (player.isShiftKeyDown() && player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) {
            DirectAttackManager.cancelDirectAttack(player);
        }
    }

    /**
     * Shift + clic derecho con el bastón: "Todos quietos". RightClickItem se dispara una vez por mano; solo se
     * procesa la principal. Se dispara tanto al aire como apuntando a un bloque o a una entidad (el cliente
     * pasa de la interacción a "usar objeto" cuando la interacción no se consume).
     */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.isShiftKeyDown() && player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())) {
            DirectAttackManager.stayAll(player);
        }
    }

    /** Reinstala el modo de los mobs cuyo ataque directo terminó (no se puede hacer dentro del tick de sus metas). */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MobOrderManager.flushPendingRefresh();
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide()) return;
        Player player = event.getEntity();
        ItemStack mainHand = player.getMainHandItem();
        ItemStack offHand = player.getOffhandItem();
        ItemStack heldItem = event.getItemStack();

        // Los mobs multi-parte (Ender Dragon, Ice Spider...) reciben el clic en una PartEntity: se sube al padre.
        LivingEntity target = CaptureRules.resolveTarget(event.getTarget());
        if (target != null) {
            CompoundTag persistent = target.getPersistentData();

            // Verificar que sea un aliado leal de este jugador
            if (!persistent.contains("PokeCraftFriendly")) return;
            if (!player.getUUID().equals(persistent.getUUID("OwnerUUID"))) return;

            // Shift + palo en la mano principal es la orden "Todos quietos" (se resuelve en onRightClickItem, que el
            // cliente dispara a continuación porque aquí no se consume la interacción). Tiene prioridad sobre
            // recuperar al mob; para recuperarlo hay que agacharse con cualquier otro objeto o con la mano vacía.
            if (player.isShiftKeyDown() && mainHand.is(PokeCraftMod.TRAINING_STAFF.get())) return;

            // 1. RECUPERAR AL MOB: Solo si el jugador está agachado (Shift + Clic derecho)
            if (player.isShiftKeyDown()) {
                CompoundTag entityTag = new CompoundTag();
                target.save(entityTag);
                entityTag.remove("UUID");

                // La bola de origen, el modo y el estado PVP/PVE viajan en los datos persistentes del mob
                // ("NeoForgeData"), que target.save() ya incluye en el NBT. CapturedBall lee de ahí la bola y la graba
                // también en la clave de primer nivel que usan el tarro y los tooltips (sin ella el tarro devolvía
                // siempre una Poké Ball básica).
                ItemStack filledPokeball = CapturedBall.createFilled(CapturedBall.resolve(entityTag), entityTag,
                        target.hasCustomName() ? target.getCustomName() : null);

                if (!player.addItem(filledPokeball)) {
                    player.drop(filledPokeball, false);
                }

                event.getLevel().playSound(null, target.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1.0f, 1.0f);
                target.discard();

                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }

            // 2. DAR ÓRDENES TÁCTICAS CON EL PALO (Mano principal o secundaria)
            boolean mainHasStick = mainHand.is(PokeCraftMod.TRAINING_STAFF.get());
            boolean offHasStick = offHand.is(PokeCraftMod.TRAINING_STAFF.get());

            if (mainHasStick || offHasStick) {
                // Vanilla envía UN paquete de interacción POR MANO por cada clic derecho (el cliente no
                // consume la interacción, así que prueba main hand y luego off hand). Hay que cambiar de modo
                // solo en el evento de la mano que realmente sostiene el bastón; si no, un clic con el bastón en la
                // mano principal avanzaba el ciclo DOS veces y con 4 modos solo se veían 2 de ellos.
                boolean handlesThisEvent = event.getItemStack().is(PokeCraftMod.TRAINING_STAFF.get())
                        && (event.getHand() == InteractionHand.MAIN_HAND || !mainHasStick);

                if (!handlesThisEvent) {
                    // Evento de la otra mano: se absorbe sin hacer nada (evita acciones vanilla con esa mano).
                    event.setCancellationResult(InteractionResult.SUCCESS);
                    event.setCanceled(true);
                    return;
                }

                // Las órdenes solo tienen sentido en Mob (los que tienen IA de metas)
                if (target instanceof Mob mob) {
                    // Cambia al siguiente modo (seguir -> quieto -> proteger -> ataque -> libre), lo guarda en el NBT
                    // persistente y reinstala la IA del mob en el mismo tick. El estado PVP/PVE no se toca.
                    MobOrder newOrder = MobOrderManager.cycleOrder(mob);

                    // Dos líneas independientes: el modo y, debajo, el estado PVP/PVE.
                    if (player instanceof ServerPlayer serverPlayer) {
                        MobStatusDisplay.showOrderChanged(serverPlayer, mob, newOrder);
                    }

                    event.getLevel().playSound(null, target.blockPosition(), SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.8f, 1.2f);
                }
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }

            // 3. CURAR AL MOB CON COMIDA (si sostiene comida válida)
            FoodProperties food = heldItem.getFoodProperties(target);
            if (food != null && target.getHealth() < target.getMaxHealth()) {
                target.heal(food.nutrition() * 2);
                if (!player.getAbilities().instabuild) {
                    heldItem.shrink(1);
                }
                event.getLevel().playSound(null, target.blockPosition(), SoundEvents.GENERIC_EAT, SoundSource.NEUTRAL, 1.0f, 1.0f);
                event.setCancellationResult(InteractionResult.SUCCESS);
                event.setCanceled(true);
                return;
            }

            // 4. SI NO TIENE PALO, NO SE DA SHIFT Y NO ES COMIDA -> NO SUCEDE NADA
            //event.setCancellationResult(InteractionResult.SUCCESS);
            //event.setCanceled(true);
        }
    }

    // Prevenir que los mobs aliados ataquen a su dueño y limpiar su objetivo hostil
    @SubscribeEvent
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        Entity attacker = event.getSource().getEntity();
        if (attacker == null || attacker == victim) return;

        // 0. PVE: un aliado en PVE (que no esté en Venganza) nunca daña a jugadores ni a aliados capturados de otros
        //    jugadores, ni siquiera por accidente (explosiones, flechas, daño de área...). getEntity() ya resuelve
        //    al dueño de proyectiles. Se limpia su objetivo para que no insista.
        if (attacker instanceof Mob allyAttacker
                && MobOrderManager.isFriendly(allyAttacker)
                && !MobOrderManager.isVengeance(allyAttacker)
                && !MobOrderManager.isPvp(allyAttacker)
                && MobOrderManager.isPvpProtected(victim)) {
            event.setCanceled(true);
            allyAttacker.setTarget(null);
            return;
        }

        // 1. Aliado -> su dueño: sin daño. Excepción: un mob en Modo Venganza SÍ puede dañar a su dueño.
        if (victim instanceof Player player) {
            if (attacker instanceof LivingEntity livingAttacker
                    && MobOrderManager.isFriendly(livingAttacker)
                    && !MobOrderManager.isVengeance(livingAttacker)
                    && player.getUUID().equals(MobOrderManager.getOwnerId(livingAttacker))) {
                event.setCanceled(true);
                if (livingAttacker instanceof Mob mob) {
                    mob.setTarget(null);
                }
            }
            return;
        }

        // 2. Daño recibido por un aliado capturado. En Venganza el mob recibe daño normal de todos (dueño y resto).
        if (!MobOrderManager.isFriendly(victim) || MobOrderManager.isVengeance(victim)) return;
        UUID ownerId = MobOrderManager.getOwnerId(victim);
        if (ownerId == null) return;

        boolean block;
        if (ownerId.equals(attacker.getUUID())) {
            // El dueño solo puede dañar a su aliado si está estrictamente en modo "quieto".
            block = MobOrderManager.getOrder(victim) != MobOrder.STAY;
        } else {
            // Aliados del MISMO dueño no se dañan entre sí. Con dueños distintos el combate es normal
            // (salvo que el atacante esté en PVE, que ya se bloqueó arriba).
            block = MobOrderManager.isFriendly(attacker)
                    && !MobOrderManager.isVengeance(attacker)
                    && ownerId.equals(MobOrderManager.getOwnerId(attacker));
        }

        if (block) {
            event.setCanceled(true);
            if (attacker instanceof Mob attackerMob) {
                attackerMob.setTarget(null);
            }
        }
    }

    /**
     * Cuenta los golpes que el dueño asesta a su aliado en modo "quieto" y evalúa el Modo Venganza. Se hace DESPUÉS
     * del daño (Post) para contar solo golpes reales (no los absorbidos por los ticks de invulnerabilidad) y para
     * que la curación completa de la activación no se vea pisada por el propio golpe.
     */
    @SubscribeEvent
    public static void onLivingDamagePost(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide()) return;
        if (event.getNewDamage() <= 0.0F) return;
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (!MobOrderManager.isFriendly(mob) || !player.getUUID().equals(MobOrderManager.getOwnerId(mob))) return;
        VengeanceManager.recordOwnerHit(mob, player);
    }

    /**
     * Un mob en Modo Venganza no se puede guardar ni recibir órdenes: bloquea la recogida (Shift + clic derecho), el
     * cambio de modo con el bastón y el almacenamiento vanilla (cubo de agua en peces/ajolotes/renacuajos, correa).
     * Prioridad alta y cancelando el evento, así el manejador normal de abajo ni siquiera se ejecuta.
     * Shift + palo (orden global "Todos quietos") no se bloquea: ese mob simplemente la ignora.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onVengeanceInteract(PlayerInteractEvent.EntityInteract event) {
        // Mismo criterio que en onEntityInteract: un mob multi-parte en Venganza también debe quedar bloqueado.
        if (!(CaptureRules.resolveTarget(event.getTarget()) instanceof Mob mob) || !MobOrderManager.isVengeance(mob)) return;
        Player player = event.getEntity();
        boolean isOwner = player.getUUID().equals(MobOrderManager.getOwnerId(mob));
        boolean holdsStick = player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get()) || player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get());

        // Almacenamiento vanilla: peces, ajolotes y renacuajos se recogen con un cubo de agua.
        boolean storage = event.getItemStack().is(Items.WATER_BUCKET);
        boolean leash = event.getItemStack().is(Items.LEAD);
        boolean ownerPickup = isOwner && player.isShiftKeyDown() && !player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get());
        boolean ownerOrder = isOwner && !player.isShiftKeyDown() && holdsStick;
        if (!(storage || leash || ownerPickup || ownerOrder)) return;

        if (!event.getLevel().isClientSide() && isOwner && event.getHand() == InteractionHand.MAIN_HAND) {
            player.displayClientMessage(
                    Component.translatable("message.pokecraft.vengeance.untouchable", mob.getDisplayName()), true);
        }
        event.setCancellationResult(InteractionResult.FAIL);
        event.setCanceled(true);
    }

    /**
     * Muerte real de un jugador o de un aliado capturado (con un tótem o una bola de reserva el evento no llega aquí,
     * o llega cancelado): quienes lo atacaban por ataque directo u objetivo lo sueltan, y un jugador que reaparece
     * NO vuelve a ser objetivo salvo una orden nueva. Prioridad baja y sin recibir cancelados.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide()) return;
        if (dead instanceof Player || MobOrderManager.isFriendly(dead)) {
            MobOrderManager.clearTargetsOn(dead);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Indicador de modo al apuntar con el bastón
    // ---------------------------------------------------------------------------------------------

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LookIndicatorManager.tick(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LookIndicatorManager.forget(event.getEntity().getUUID());
    }

    // Sincronización de nombre en Yunque
    @SubscribeEvent
    public static void onAnvilUpdate(AnvilUpdateEvent event) {
        ItemStack left = event.getLeft();
        if (left.getItem() instanceof PokeballItem) {
            CustomData customData = left.get(DataComponents.CUSTOM_DATA);
            if (customData != null) {
                CompoundTag tag = customData.copyTag();
                if (tag.contains("CapturedEntity") && event.getName() != null && !event.getName().isEmpty()) {
                    ItemStack output = left.copy();
                    Component newName = Component.literal(event.getName());
                    output.set(DataComponents.CUSTOM_NAME, newName);

                    CompoundTag entityTag = tag.getCompound("CapturedEntity");
                    var registries = ServerLifecycleHooks.getCurrentServer() != null ?
                        ServerLifecycleHooks.getCurrentServer().registryAccess() : null;
                    if (registries != null) {
                        entityTag.putString("CustomName", Component.Serializer.toJson(newName, registries));
                    }
                    tag.put("CapturedEntity", entityTag);
                    output.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));

                    event.setOutput(output);
                    event.setCost(5);
                    event.setMaterialCost(1);
                }
            }
        }
    }
}