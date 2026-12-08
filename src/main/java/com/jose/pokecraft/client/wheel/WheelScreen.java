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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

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

    private record Slot(int action, int icon, Component label, boolean current) {}

    private final int entityId;
    private final boolean own;
    private final List<Slot[]> pages = new ArrayList<>();
    private int page;
    private boolean finished;
    private long lastKeyMs;

    // Estado que puede refrescar el servidor mientras la rueda está abierta (teclas W y S).
    private boolean pvp;
    private ItemStack potion;
    private int potionDuration;
    private int cooldownLeft;

    // Medidas calculadas en init().
    private int slotW;
    private int slotH;
    private int textH;
    private int rx;
    private int ry;
    private int cx;
    private int cy;

    public WheelScreen(WheelOpenPayload data) {
        super(Component.empty());
        this.entityId = data.entityId();
        this.own = data.kind() == WheelOpenPayload.KIND_OWN;
        update(data);

        // Página 1. Posiciones fijas desde arriba y en sentido horario; null = hueco sin función.
        Slot[] first = new Slot[SLOTS];
        if (own) {
            first[0] = orderSlot(MobOrder.FOLLOW, WheelIcons.FOLLOW, "follow", data.order());
            first[1] = orderSlot(MobOrder.STAY, WheelIcons.STAY, "stay", data.order());
            first[2] = orderSlot(MobOrder.PROTECT, WheelIcons.PROTECT, "protect", data.order());
            first[3] = orderSlot(MobOrder.ATTACK, WheelIcons.ATTACK, "attack", data.order());
            first[4] = orderSlot(MobOrder.FREE, WheelIcons.FREE, "free", data.order());
            first[5] = new Slot(WheelActions.ACTION_RETRIEVE, WheelIcons.RETRIEVE,
                    Component.translatable("gui.pokecraft.wheel.retrieve"), false);
        } else {
            first[0] = new Slot(WheelActions.ACTION_DIRECT_ATTACK, WheelIcons.DIRECT,
                    Component.translatable("gui.pokecraft.wheel.direct_attack"), false);
            first[1] = new Slot(WheelActions.ACTION_CANCEL, WheelIcons.CANCEL,
                    Component.translatable("gui.pokecraft.wheel.cancel"), false);
        }
        pages.add(first);
    }

    private static Slot orderSlot(MobOrder order, int icon, String key, int currentOrdinal) {
        return new Slot(order.ordinal(), icon, Component.translatable("gui.pokecraft.wheel.order." + key),
                order.ordinal() == currentOrdinal);
    }

    /** Aplica los datos variables (PVP/PVE y poción); también al refrescar la rueda ya abierta. */
    public void update(WheelOpenPayload data) {
        this.pvp = data.pvp();
        this.potion = data.potion();
        this.potionDuration = data.potionDuration();
        this.cooldownLeft = data.cooldownLeft();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        // El tamaño se limita para que los huecos de la esquina inferior izquierda no choquen con la rueda.
        double h = Math.min((height / 2.0D - 36.0D) / 2.5D, width * 0.2D / PHI);
        slotH = (int) Math.max(30, Math.min(56, h));
        slotW = (int) Math.round(slotH * PHI);
        textH = font.lineHeight + 4;
        rx = (int) Math.round((slotW + GAP) / INV_SQRT2);
        ry = (int) Math.round((slotH + GAP) / INV_SQRT2);
        cx = width / 2;
        cy = height / 2 + 10;
    }

    // ---------------------------------------------------------------------------------------------
    // Selección
    // ---------------------------------------------------------------------------------------------

    private Slot[] slots() {
        return pages.get(page);
    }

    /** Hueco hacia el que apunta el cursor (0 = arriba, en sentido horario) o -1 en la zona central o en un hueco vacío. */
    private int hoveredIndex(double mouseX, double mouseY) {
        double dx = (mouseX - cx) / rx;
        double dy = (mouseY - cy) / ry;
        if (dx * dx + dy * dy < 0.3D * 0.3D) return -1;
        double step = 2.0D * Math.PI / SLOTS;
        double angle = Math.atan2(dx, -dy);
        if (angle < 0) angle += 2.0D * Math.PI;
        int index = (int) Math.round(angle / step) % SLOTS;
        return slots()[index] == null ? -1 : index;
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
            double angle = i * 2.0D * Math.PI / SLOTS;
            int x = cx + (int) Math.round(rx * Math.sin(angle)) - slotW / 2;
            int y = cy - (int) Math.round(ry * Math.cos(angle)) - slotH / 2;
            Slot slot = slots[i];
            if (slot == null) {
                drawSlot(g, x, y, -1, ItemStack.EMPTY, Component.empty(), TEXT_COLOR, 0x30FFFFFF, 0x18FFFFFF, 0.0F);
            } else if (i == hovered) {
                drawSlot(g, x, y, slot.icon(), ItemStack.EMPTY, slot.label(), 0xFFFFFFFF, 0xFFFFFF55, 0x70FFFFFF, 0.0F);
            } else if (slot.current()) {
                drawSlot(g, x, y, slot.icon(), ItemStack.EMPTY, slot.label(), 0xFF9FFF9F, 0xFF55FF55, 0x4C7FD97F, 0.0F);
            } else {
                drawSlot(g, x, y, slot.icon(), ItemStack.EMPTY, slot.label(), TEXT_COLOR, 0x60FFFFFF, 0x38FFFFFF, 0.0F);
            }
        }

        renderStats(g);
        renderPageIndicator(g);
        if (own) renderOwnSlots(g);

        g.drawCenteredString(font, Component.translatable("gui.pokecraft.wheel.hint"), width / 2, 23, TEXT_GRAY);
    }

    /**
     * Un hueco: rectángulo áureo con la sección del icono arriba (fondo claro sobre el desenfoque) y la franja del
     * nombre debajo (casi negra). {@code icon} -1 = sin icono; {@code dim} oscurece la sección del icono.
     */
    private void drawSlot(GuiGraphics g, int x, int y, int icon, ItemStack stack, Component label, int labelColor,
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
        } else if (icon >= 0) {
            WheelIcons.draw(g, icon, icx, icy, pixel, dim);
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
            drawSlot(g, potionX, y, WheelIcons.POTION, ItemStack.EMPTY,
                    Component.translatable("gui.pokecraft.wheel.potion_none"), TEXT_GRAY, 0x40FFFFFF, 0x20FFFFFF, 0.65F);
        } else if (cooldownLeft > 0) {
            drawSlot(g, potionX, y, -1, potion,
                    Component.translatable("gui.pokecraft.wheel.potion_cooldown", MobLevelManager.formatTicks(cooldownLeft)),
                    TEXT_RED, 0x80FF5555, 0x38FFFFFF, 0.6F);
        } else {
            drawSlot(g, potionX, y, -1, potion,
                    Component.translatable("gui.pokecraft.wheel.potion_ready", potion.getHoverName(),
                            MobLevelManager.formatTicks(potionDuration)),
                    TEXT_COLOR, 0x60FFFFFF, 0x38FFFFFF, 0.0F);
        }
        keyHint(g, mc.options.keyUp.getTranslatedKeyMessage(), potionX + slotW / 2, y + slotH + 3);

        // PVP / PVE.
        drawSlot(g, pvpX, y, WheelIcons.SWAP, ItemStack.EMPTY, MobStatusDisplay.pvpLabel(pvp), TEXT_COLOR,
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

        String none = Component.translatable("gui.pokecraft.wheel.stat.none").getString();
        String health = none;
        String armor = none;
        String attack = none;
        if (target instanceof LivingEntity living) {
            health = Component.translatable("gui.pokecraft.wheel.stat.health_values",
                    number(living.getHealth()), number(living.getMaxHealth())).getString();
            if (living.getAttribute(Attributes.ARMOR) != null) armor = number(living.getArmorValue());
            if (living.getAttribute(Attributes.ATTACK_DAMAGE) != null) attack = number(living.getAttributeValue(Attributes.ATTACK_DAMAGE));
        }
        List<Component> lines = List.of(
                target.getDisplayName(),
                Component.literal(BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()).toString()),
                Component.translatable("gui.pokecraft.wheel.stat.health", health),
                Component.translatable("gui.pokecraft.wheel.stat.armor", armor),
                Component.translatable("gui.pokecraft.wheel.stat.attack", attack));

        int w = 0;
        for (Component line : lines) w = Math.max(w, font.width(line));
        int lineH = font.lineHeight + 2;
        g.fill(6, 6, 6 + w + 10, 6 + lines.size() * lineH + 8, 0xB0080808);
        for (int i = 0; i < lines.size(); i++) {
            int color = i == 0 ? 0xFFFFFFFF : i == 1 ? TEXT_GRAY : TEXT_COLOR;
            g.drawString(font, lines.get(i), 11, 10 + i * lineH, color, false);
        }
    }

    /** 12 -> "12", 12,5 -> "12,5" (según el idioma). */
    private static String number(double value) {
        return Math.abs(value - Math.rint(value)) < 0.05D ? String.valueOf((long) Math.rint(value)) : String.format("%.1f", value);
    }
}
