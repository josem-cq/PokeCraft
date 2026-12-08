package com.jose.pokecraft.client.wheel;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.ai.MobOrder;
import com.jose.pokecraft.ai.MobStatusDisplay;
import com.jose.pokecraft.ai.WheelActions;
import com.jose.pokecraft.network.WheelOpenPayload;
import com.jose.pokecraft.network.WheelSelectPayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Rueda radial de órdenes. Se abre mientras se mantiene el clic derecho con el bastón y la opción resaltada se elige
 * al soltarlo. Con un aliado propio: modos, poción y guardar en bola (A / D cambian de página, S alterna PVP / PVE);
 * con cualquier otro mob: ordenar ataque directo o cancelarlo.
 */
public class WheelScreen extends Screen {
    private static final int MAX_PER_PAGE = 8;
    private static final float INNER = 38.0F;
    private static final float OUTER = 82.0F;
    private static final int ARC_STEPS = 14;
    private static final long KEY_REPEAT_GUARD_MS = 250L;

    private record Entry(int action, Component label, boolean current) {}

    private final int entityId;
    private final boolean own;
    private boolean pvp;
    private final List<List<Entry>> pages = new ArrayList<>();
    private int page;
    private boolean finished;
    private long lastKeyMs;

    public WheelScreen(WheelOpenPayload data) {
        super(Component.empty());
        this.entityId = data.entityId();
        this.own = data.kind() == WheelOpenPayload.KIND_OWN;
        this.pvp = data.pvp();

        List<Entry> all = new ArrayList<>();
        if (own) {
            String[] keys = {"follow", "stay", "protect", "attack", "free"};
            for (int i = 0; i < keys.length && i < MobOrder.values().length; i++) {
                all.add(new Entry(i, Component.translatable("gui.pokecraft.wheel.order." + keys[i]), i == data.order()));
            }
            all.add(new Entry(WheelActions.ACTION_POTION, Component.translatable("gui.pokecraft.wheel.potion"), false));
            all.add(new Entry(WheelActions.ACTION_RETRIEVE, Component.translatable("gui.pokecraft.wheel.retrieve"), false));
        } else {
            all.add(new Entry(WheelActions.ACTION_DIRECT_ATTACK, Component.translatable("gui.pokecraft.wheel.direct_attack"), false));
            all.add(new Entry(WheelActions.ACTION_CANCEL, Component.translatable("gui.pokecraft.wheel.cancel"), false));
        }
        for (int i = 0; i < all.size(); i += MAX_PER_PAGE) {
            pages.add(all.subList(i, Math.min(all.size(), i + MAX_PER_PAGE)));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------------------------------------
    // Selección
    // ---------------------------------------------------------------------------------------------

    private List<Entry> entries() {
        return pages.get(page);
    }

    /** Índice de la opción hacia la que apunta el cursor (0 = arriba, en sentido horario) o -1 en la zona central. */
    private int hoveredIndex(double mouseX, double mouseY) {
        double dx = mouseX - width / 2.0D;
        double dy = mouseY - height / 2.0D;
        if (dx * dx + dy * dy < (double) (INNER * INNER)) return -1;
        int n = entries().size();
        double step = 2.0D * Math.PI / n;
        double angle = Math.atan2(dx, -dy);
        if (angle < 0) angle += 2.0D * Math.PI;
        return (int) Math.round(angle / step) % n;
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
        if (hovered >= 0 && hovered < entries().size()) {
            PacketDistributor.sendToServer(new WheelSelectPayload(entityId, entries().get(hovered).action()));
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
        long now = System.currentTimeMillis();
        boolean left = mc.options.keyLeft.matches(keyCode, scanCode);
        boolean right = mc.options.keyRight.matches(keyCode, scanCode);
        boolean down = mc.options.keyDown.matches(keyCode, scanCode);
        if (left || right || down) {
            // Mantener la tecla repite el evento: se limita para no alternar el PVP sin querer.
            if (now - lastKeyMs < KEY_REPEAT_GUARD_MS) return true;
            lastKeyMs = now;
            if (left && pages.size() > 1) {
                page = (page - 1 + pages.size()) % pages.size();
            } else if (right && pages.size() > 1) {
                page = (page + 1) % pages.size();
            } else if (down && own) {
                pvp = !pvp;
                PacketDistributor.sendToServer(new WheelSelectPayload(entityId, WheelActions.ACTION_TOGGLE_PVP));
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
        List<Entry> entries = entries();
        int n = entries.size();
        int hovered = hoveredIndex(mouseX, mouseY);
        float cx = width / 2.0F;
        float cy = height / 2.0F;
        double step = 2.0D * Math.PI / n;
        double gap = n > 1 ? 0.035D : 0.0D;

        for (int i = 0; i < n; i++) {
            double center = i * step;
            double a0 = center - step / 2.0D + gap;
            double a1 = center + step / 2.0D - gap;
            if (n == 1) {
                a0 = 0.0D;
                a1 = 2.0D * Math.PI;
            }
            int color;
            if (i == hovered) {
                color = 0xCC6C8CC8;
            } else if (entries.get(i).current()) {
                color = 0xCC3F6F3F;
            } else {
                color = 0xB0202020;
            }
            drawSector(g, cx, cy, a0, a1, color);
        }

        var font = Minecraft.getInstance().font;

        // Etiquetas fuera del anillo, alineadas hacia fuera según el lado.
        for (int i = 0; i < n; i++) {
            double a = i * step;
            double sin = Math.sin(a);
            double cos = Math.cos(a);
            Component label = entries.get(i).label();
            int w = font.width(label);
            float lx = cx + (float) (sin * (OUTER + 8.0F));
            float ly = cy - (float) (cos * (OUTER + 8.0F)) - font.lineHeight / 2.0F;
            if (sin > 0.3D) {
                // izquierda alineada al borde del anillo
            } else if (sin < -0.3D) {
                lx -= w;
            } else {
                lx -= w / 2.0F;
                ly += cos > 0 ? -6.0F : 6.0F;
            }
            int color = i == hovered ? 0xFFFFFF55 : entries.get(i).current() ? 0xFF7FFF7F : 0xFFFFFFFF;
            g.drawString(font, label, (int) lx, (int) ly, color, true);
        }

        // Centro: nombre del mob, estado PVP/PVE y ayuda.
        Entity target = Minecraft.getInstance().level == null ? null : Minecraft.getInstance().level.getEntity(entityId);
        if (target != null) {
            g.drawCenteredString(font, target.getDisplayName(), (int) cx, (int) cy - 12, 0xFFFFFFFF);
        }
        if (own) {
            g.drawCenteredString(font, Component.translatable("gui.pokecraft.wheel.pvp_state", MobStatusDisplay.pvpLabel(pvp)),
                    (int) cx, (int) cy, 0xFFFFFFFF);
        }
        if (pages.size() > 1) {
            g.drawCenteredString(font, Component.translatable("gui.pokecraft.wheel.page", page + 1, pages.size()),
                    (int) cx, (int) cy + 12, 0xFFAAAAAA);
        }
        g.drawCenteredString(font, Component.translatable(own ? "gui.pokecraft.wheel.hint_own" : "gui.pokecraft.wheel.hint_other"),
                (int) cx, height - 40, 0xFFAAAAAA);
    }

    /** Sector de anillo (ángulos desde arriba en sentido horario), como una tira de triángulos. */
    private static void drawSector(GuiGraphics g, float cx, float cy, double a0, double a1, int argb) {
        int a = argb >>> 24 & 0xFF;
        int r = argb >> 16 & 0xFF;
        int gr = argb >> 8 & 0xFF;
        int b = argb & 0xFF;
        Matrix4f m = g.pose().last().pose();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int j = 0; j <= ARC_STEPS; j++) {
            double ang = a0 + (a1 - a0) * j / ARC_STEPS;
            float s = (float) Math.sin(ang);
            float c = (float) Math.cos(ang);
            buf.addVertex(m, cx + s * OUTER, cy - c * OUTER, 0.0F).setColor(r, gr, b, a);
            buf.addVertex(m, cx + s * INNER, cy - c * INNER, 0.0F).setColor(r, gr, b, a);
        }
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.disableBlend();
    }
}
