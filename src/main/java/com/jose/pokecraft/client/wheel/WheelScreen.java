package com.jose.pokecraft.client.wheel;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrder;
import com.jose.pokecraft.ai.MobStatusDisplay;
import com.jose.pokecraft.ai.WheelActions;
import com.jose.pokecraft.level.MobLevelManager;
import com.jose.pokecraft.network.WheelOpenPayload;
import com.jose.pokecraft.network.WheelSelectPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Rueda de órdenes. Se abre mientras se mantiene el clic derecho con el bastón y la opción resaltada se elige al
 * soltarlo. Siempre tiene 8 huecos de posición FIJA (un hueco sin función se queda vacío): cada uno es un rectángulo
 * horizontal de proporción áurea con el icono arriba y el nombre en una franja oscura debajo.
 *
 * Aliado propio: modos, guardar en bola; abajo a la izquierda, la poción (W) y PVP/PVE (S). A / D cambian de página.
 * Cualquier otro mob: ordenar ataque directo o cancelarlo. Arriba a la izquierda, las estadísticas del mob.
 */
public class WheelScreen extends Screen {
    private static final int SLOTS = 8;
    private static final double PHI = 1.6180339887D;
    private static final int GAP = 4;
    private static final long KEY_REPEAT_GUARD_MS = 250L;
    private static final double INV_SQRT2 = 0.70710678D;

    private static final int TEXT_COLOR = 0xFFE6E6E6;
    private static final int TEXT_RED = 0xFFFF5555;
    private static final int TEXT_GRAY = 0xFF9A9A9A;

    /** Un hueco: icono como ítem (si {@code item} da uno) o como textura, y su nombre. */
    private record Slot(int action, ResourceLocation texture, Supplier<ItemStack> item, Component label, boolean current) {}

    private final int entityId;
    private final boolean own;
    private final List<Slot[]> pages = new ArrayList<>();
    private int page;
    private boolean finished;
    private long lastKeyMs;

    // Estado que puede refrescar el servidor mientras la rueda está abierta (teclas W y S).
    private boolean pvp;
    private ItemStack potion;
    private ItemStack ball;
    private int potionDuration;
    private int cooldownLeft;

    // Medidas calculadas en init().
    private int slotW;
    private int slotH;
    private int textH;
    private int ringRadius;
    private int cx;
    private int cy;
    /** Centro de cada hueco respecto al centro de la rueda (0 = arriba, sentido horario). */
    private final int[] offsetX = new int[SLOTS];
    private final int[] offsetY = new int[SLOTS];

    public WheelScreen(WheelOpenPayload data) {
        super(Component.empty());
        this.entityId = data.entityId();
        this.own = data.kind() == WheelOpenPayload.KIND_OWN;
        update(data);

        // Página 1. Posiciones fijas desde arriba y en sentido horario; null = hueco sin función.
        Slot[] first = new Slot[SLOTS];
        if (own) {
            ItemStack shield = new ItemStack(Items.SHIELD);
            first[0] = orderSlot(MobOrder.FOLLOW, WheelIcons.FOLLOW, null, "follow", data.order());
            first[1] = orderSlot(MobOrder.STAY, WheelIcons.STAY, null, "stay", data.order());
            first[2] = orderSlot(MobOrder.PROTECT, null, () -> shield, "protect", data.order());
            first[3] = orderSlot(MobOrder.ATTACK, WheelIcons.ATTACK, this::weaponOfTarget, "attack", data.order());
            first[4] = orderSlot(MobOrder.FREE, WheelIcons.FREE, null, "free", data.order());
            first[5] = new Slot(WheelActions.ACTION_RETRIEVE, null, () -> ball,
                    Component.translatable("gui.pokecraft.wheel.retrieve"), false);
        } else {
            first[0] = new Slot(WheelActions.ACTION_DIRECT_ATTACK, WheelIcons.DIRECT_ATTACK, null,
                    Component.translatable("gui.pokecraft.wheel.direct_attack"), false);
            first[1] = new Slot(WheelActions.ACTION_CANCEL, WheelIcons.CANCEL, null,
                    Component.translatable("gui.pokecraft.wheel.cancel"), false);
        }
        pages.add(first);
    }

    private static Slot orderSlot(MobOrder order, ResourceLocation texture, Supplier<ItemStack> item, String key,
                                  int currentOrdinal) {
        return new Slot(order.ordinal(), texture, item, Component.translatable("gui.pokecraft.wheel.order." + key),
                order.ordinal() == currentOrdinal);
    }

    /** Arma que el mob lleva en la mano principal (vacío si no lleva ninguna): icono de "Atacar". */
    private ItemStack weaponOfTarget() {
        Minecraft mc = Minecraft.getInstance();
        Entity target = mc.level == null ? null : mc.level.getEntity(entityId);
        if (target instanceof LivingEntity living && isWeapon(living.getMainHandItem())) {
            return living.getMainHandItem();
        }
        return ItemStack.EMPTY;
    }

    /** Arma = arco/ballesta o cualquier ítem que sume daño de ataque (espadas, hachas, herramientas, tridente...). */
    private static boolean isWeapon(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getItem() instanceof ProjectileWeaponItem) return true;
        ItemAttributeModifiers modifiers = stack.getAttributeModifiers();
        for (ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
            if (entry.attribute().equals(Attributes.ATTACK_DAMAGE) && entry.modifier().amount() > 0.0D) return true;
        }
        return false;
    }

    /** Aplica los datos variables (PVP/PVE y poción); también al refrescar la rueda ya abierta. */
    public void update(WheelOpenPayload data) {
        this.pvp = data.pvp();
        this.potion = data.potion();
        this.ball = data.ball();
        this.potionDuration = data.potionDuration();
        this.cooldownLeft = data.cooldownLeft();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        // Los centros de los 8 huecos están en una circunferencia de radio R. Arriba, abajo y a los lados van a
        // 0/90/180/270 grados y las diagonales a un ángulo tal que la separación es la MISMA (GAP) entre un hueco
        // de arriba y su diagonal (en horizontal) que entre la diagonal y el hueco lateral (en vertical):
        //   R·sen(a) = W + GAP,   R·cos(a) = H + GAP   ->   R = hipotenusa(W + GAP, H + GAP)
        // El tamaño se reduce hasta que la rueda cabe en alto y no choca con los huecos de la esquina inferior izquierda.
        int h = 28;
        for (int candidate = 60; candidate >= 28; candidate--) {
            int w = (int) Math.round(candidate * PHI);
            double r = Math.hypot(w + GAP, candidate + GAP);
            if (2.0D * r + candidate <= height - 40 && 3.5D * w + GAP + 14 <= width / 2.0D) {
                h = candidate;
                break;
            }
        }
        slotH = h;
        slotW = (int) Math.round(h * PHI);
        textH = font.lineHeight + 4;
        double r = Math.hypot(slotW + GAP, slotH + GAP);
        ringRadius = (int) Math.round(r);
        int dx = slotW + GAP;
        int dy = slotH + GAP;
        int[][] offsets = {{0, -ringRadius}, {dx, -dy}, {ringRadius, 0}, {dx, dy},
                {0, ringRadius}, {-dx, dy}, {-ringRadius, 0}, {-dx, -dy}};
        for (int i = 0; i < SLOTS; i++) {
            offsetX[i] = offsets[i][0];
            offsetY[i] = offsets[i][1];
        }
        cx = width / 2;
        cy = (30 + height - 8) / 2;
    }

    // ---------------------------------------------------------------------------------------------
    // Selección
    // ---------------------------------------------------------------------------------------------

    private Slot[] slots() {
        return pages.get(page);
    }

    /** Hueco más cercano al cursor (0 = arriba, sentido horario) o -1 en la zona central o en un hueco vacío. */
    private int hoveredIndex(double mouseX, double mouseY) {
        double fromCenterX = mouseX - cx;
        double fromCenterY = mouseY - cy;
        if (fromCenterX * fromCenterX + fromCenterY * fromCenterY < 0.3D * ringRadius * 0.3D * ringRadius) return -1;
        int best = -1;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < SLOTS; i++) {
            double ox = fromCenterX - offsetX[i];
            double oy = fromCenterY - offsetY[i];
            double distance = ox * ox + oy * oy;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best >= 0 && slots()[best] != null ? best : -1;
    }

    private double guiMouseX() {
        Minecraft mc = Minecraft.getInstance();
        return mc.mouseHandler.xpos() * (double) mc.getWindow().getGuiScaledWidth() / (double) mc.getWindow().getScreenWidth();
    }

    private double guiMouseY() {
        Minecraft mc = Minecraft.getInstance();
        return mc.mouseHandler.ypos() * (double) mc.getWindow().getGuiScaledHeight() / (double) mc.getWindow().getScreenHeight();
    }

    private void finish(int hovered) {
        if (finished) return;
        finished = true;
        if (hovered >= 0) {
            PacketDistributor.sendToServer(new WheelSelectPayload(entityId, slots()[hovered].action()));
        }
        onClose();
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            finish(hoveredIndex(mouseX, mouseY));
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void tick() {
        if (cooldownLeft > 0) cooldownLeft--;

        Minecraft mc = Minecraft.getInstance();
        Entity target = mc.level == null ? null : mc.level.getEntity(entityId);
        boolean holdsStaff = mc.player != null
                && (mc.player.getMainHandItem().is(PokeCraftMod.TRAINING_STAFF.get())
                || mc.player.getOffhandItem().is(PokeCraftMod.TRAINING_STAFF.get()));
        if (target == null || !target.isAlive() || !holdsStaff) {
            finished = true;
            onClose();
            return;
        }
        // Respaldo por si el evento de soltar no llega (p. ej. se soltó justo al abrirse la pantalla).
        if (!finished && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_RELEASE) {
            finish(hoveredIndex(guiMouseX(), guiMouseY()));
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        Minecraft mc = Minecraft.getInstance();
        boolean left = mc.options.keyLeft.matches(keyCode, scanCode);
        boolean right = mc.options.keyRight.matches(keyCode, scanCode);
        boolean down = mc.options.keyDown.matches(keyCode, scanCode);
        boolean up = mc.options.keyUp.matches(keyCode, scanCode);
        if (left || right || down || up) {
            // Mantener la tecla repite el evento: se limita para no alternar el PVP ni gastar la poción sin querer.
            long now = System.currentTimeMillis();
            if (now - lastKeyMs < KEY_REPEAT_GUARD_MS) return true;
            lastKeyMs = now;
            if (left && pages.size() > 1) {
                page = (page - 1 + pages.size()) % pages.size();
            } else if (right && pages.size() > 1) {
                page = (page + 1) % pages.size();
            } else if (down && own) {
                PacketDistributor.sendToServer(new WheelSelectPayload(entityId, WheelActions.ACTION_TOGGLE_PVP));
            } else if (up && own) {
                PacketDistributor.sendToServer(new WheelSelectPayload(entityId, WheelActions.ACTION_POTION));
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ---------------------------------------------------------------------------------------------
    // Dibujo
    // ---------------------------------------------------------------------------------------------

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Fondo borroso (según el ajuste "Desenfoque del fondo del menú") y un velo oscuro suave.
        renderBlurredBackground(partialTick);
        g.fill(0, 0, width, height, 0x40000000);

        int hovered = hoveredIndex(mouseX, mouseY);
        Slot[] slots = slots();
        for (int i = 0; i < SLOTS; i++) {
            int x = cx + offsetX[i] - slotW / 2;
            int y = cy + offsetY[i] - slotH / 2;
            Slot slot = slots[i];
            if (slot == null) {
                drawSlot(g, x, y, null, ItemStack.EMPTY, Component.empty(), TEXT_COLOR, 0x30FFFFFF, 0x18FFFFFF, 0.0F);
                continue;
            }
            ItemStack stack = slot.item() == null ? ItemStack.EMPTY : slot.item().get();
            if (i == hovered) {
                drawSlot(g, x, y, slot.texture(), stack, slot.label(), 0xFFFFFFFF, 0xFFFFFF55, 0x70FFFFFF, 0.0F);
            } else if (slot.current()) {
                drawSlot(g, x, y, slot.texture(), stack, slot.label(), 0xFF9FFF9F, 0xFF55FF55, 0x4C7FD97F, 0.0F);
            } else {
                drawSlot(g, x, y, slot.texture(), stack, slot.label(), TEXT_COLOR, 0x60FFFFFF, 0x38FFFFFF, 0.0F);
            }
        }

        renderStats(g);
        renderPageIndicator(g);
        if (own) renderOwnSlots(g);

        g.drawCenteredString(font, Component.translatable("gui.pokecraft.wheel.hint"), width / 2, height - 11, TEXT_GRAY);
    }

    /**
     * Un hueco: rectángulo áureo con la sección del icono arriba (fondo claro sobre el desenfoque) y la franja del
     * nombre debajo (casi negra). Si hay ítem se dibuja el ítem; si no, la textura (o nada si es null).
     * {@code dim} oscurece la sección del icono.
     */
    private void drawSlot(GuiGraphics g, int x, int y, ResourceLocation texture, ItemStack stack, Component label, int labelColor,
                          int outline, int iconBg, float dim) {
        int iconH = slotH - textH;
        // Sección del icono (clara) y franja del texto (oscura).
        g.fill(x, y, x + slotW, y + iconH, iconBg);
        g.fill(x, y + iconH, x + slotW, y + slotH, 0xE6080808);

        int pixel = Math.max(1, (iconH - 4) / 16);
        int icx = x + slotW / 2;
        int icy = y + iconH / 2;
        if (!stack.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(icx - 8 * pixel, icy - 8 * pixel, 0.0F);
            g.pose().scale(pixel, pixel, 1.0F);
            g.renderItem(stack, 0, 0);
            g.pose().popPose();
        } else if (texture != null) {
            WheelIcons.draw(g, texture, icx, icy, pixel * 16, dim);
        }
        if (dim > 0.0F) {
            g.fill(x, y, x + slotW, y + iconH, ((int) (dim * 200.0F) << 24));
        }

        // Nombre: una línea centrada en la franja; si no cabe se encoge (sin perder nitidez).
        if (!label.getString().isEmpty()) {
            int w = font.width(label);
            float scale = Math.min(1.0F, (slotW - 4) / (float) w);
            g.pose().pushPose();
            g.pose().translate(x + slotW / 2.0F, y + iconH + textH / 2.0F, 0.0F);
            g.pose().scale(scale, scale, 1.0F);
            g.drawString(font, label, -w / 2, -font.lineHeight / 2, labelColor, false);
            g.pose().popPose();
        }

        // Borde.
        g.fill(x, y, x + slotW, y + 1, outline);
        g.fill(x, y + slotH - 1, x + slotW, y + slotH, outline);
        g.fill(x, y, x + 1, y + slotH, outline);
        g.fill(x + slotW - 1, y, x + slotW, y + slotH, outline);
    }

    /** Esquina inferior izquierda: poción (W) y PVP/PVE (S), con la tecla que los activa debajo. */
    private void renderOwnSlots(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        int y = height - 20 - slotH;
        int potionX = 8;
        int pvpX = potionX + slotW + 6;

        // Poción.
        boolean hasPotion = potionDuration > 0 && !potion.isEmpty();
        if (!hasPotion) {
            drawSlot(g, potionX, y, WheelIcons.POTION_EMPTY, ItemStack.EMPTY,
                    Component.translatable("gui.pokecraft.wheel.potion_none"), TEXT_GRAY, 0x40FFFFFF, 0x20FFFFFF, 0.65F);
        } else if (cooldownLeft > 0) {
            drawSlot(g, potionX, y, null, potion,
                    Component.translatable("gui.pokecraft.wheel.potion_cooldown", MobLevelManager.formatTicks(cooldownLeft)),
                    TEXT_RED, 0x80FF5555, 0x38FFFFFF, 0.6F);
        } else {
            drawSlot(g, potionX, y, null, potion,
                    Component.translatable("gui.pokecraft.wheel.potion_ready", potion.getHoverName(),
                            MobLevelManager.formatTicks(potionDuration)),
                    TEXT_COLOR, 0x60FFFFFF, 0x38FFFFFF, 0.0F);
        }
        keyHint(g, mc.options.keyUp.getTranslatedKeyMessage(), potionX + slotW / 2, y + slotH + 3);

        // PVP / PVE.
        drawSlot(g, pvpX, y, WheelIcons.PVP_SWAP, ItemStack.EMPTY, MobStatusDisplay.pvpLabel(pvp), TEXT_COLOR,
                0x60FFFFFF, 0x38FFFFFF, 0.0F);
        keyHint(g, mc.options.keyDown.getTranslatedKeyMessage(), pvpX + slotW / 2, y + slotH + 3);
    }

    private void keyHint(GuiGraphics g, Component key, int centerX, int y) {
        g.drawCenteredString(font, Component.literal("[").append(key).append("]"), centerX, y, 0xFFCCCCCC);
    }

    /** Arriba en el centro: número de páginas y teclas para cambiarlas. */
    private void renderPageIndicator(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        Component text = Component.translatable("gui.pokecraft.wheel.pages",
                mc.options.keyLeft.getTranslatedKeyMessage(), page + 1, pages.size(),
                mc.options.keyRight.getTranslatedKeyMessage());
        g.drawCenteredString(font, text, width / 2, 10, pages.size() > 1 ? 0xFFFFFFFF : TEXT_GRAY);
    }

    /** Arriba a la izquierda: nombre, entidad, salud, defensa y ataque del mob apuntado. */
    private void renderStats(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        Entity target = mc.level == null ? null : mc.level.getEntity(entityId);
        if (target == null) return;

        // Mismo formato que el tooltip de la bola y el tarro: etiqueta gris, valor blanco y el símbolo detrás.
        Component none = Component.translatable("gui.pokecraft.wheel.stat.none").withStyle(ChatFormatting.WHITE);
        Component health = none;
        Component armor = none;
        Component attack = none;
        if (target instanceof LivingEntity living) {
            health = Component.literal((int) Math.ceil(living.getHealth()) + " / " + (int) Math.ceil(living.getMaxHealth()))
                    .withStyle(ChatFormatting.WHITE).append(Component.literal(" ❤").withStyle(ChatFormatting.RED));
            armor = Component.literal(number(living.getArmorValue()) + " 🛡").withStyle(ChatFormatting.WHITE);
            if (living.getAttribute(Attributes.ATTACK_DAMAGE) != null) {
                attack = Component.literal(number(living.getAttributeValue(Attributes.ATTACK_DAMAGE)) + " ⚔")
                        .withStyle(ChatFormatting.WHITE);
            }
        }
        List<Component> lines = List.of(
                target.getDisplayName(),
                Component.literal(BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString()),
                Component.translatable("tooltip.pokecraft.health", health).withStyle(ChatFormatting.GRAY),
                Component.translatable("tooltip.pokecraft.armor", armor).withStyle(ChatFormatting.GRAY),
                Component.translatable("tooltip.pokecraft.damage", attack).withStyle(ChatFormatting.GRAY));

        int w = 0;
        for (Component line : lines) w = Math.max(w, font.width(line));
        int lineH = font.lineHeight + 2;
        g.fill(6, 6, 6 + w + 10, 6 + lines.size() * lineH + 8, 0xB0080808);
        for (int i = 0; i < lines.size(); i++) {
            int color = i == 0 ? 0xFFFFFFFF : i == 1 ? TEXT_GRAY : 0xFFFFFFFF;
            g.drawString(font, lines.get(i), 11, 10 + i * lineH, color, false);
        }
    }

    /** 12 -> "12", 12,5 -> "12,5" (según el idioma). */
    private static String number(double value) {
        return Math.abs(value - Math.rint(value)) < 0.05D ? String.valueOf((long) Math.rint(value)) : String.format("%.1f", value);
    }
}
