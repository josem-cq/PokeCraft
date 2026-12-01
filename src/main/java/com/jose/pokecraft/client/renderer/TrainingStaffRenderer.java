package com.jose.pokecraft.client.renderer;

import com.jose.pokecraft.PokeCraftMod;
import com.jose.pokecraft.item.TrainingStaffPreviewItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ModelEvent;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Renderer propio del Bastón de Entrenamiento. El cuerpo (mango + cabeza) es un modelo estático
 * (models/item/training_staff_N.json) y cada variante define una lista de "partes" animadas (pokebola, orbes, motas,
 * anillos, engranajes...) que son modelos sueltos dibujados aparte con su propia animación.
 *
 * Las variantes se prueban en juego con /staffmodel <n>. Para dejar una fija, cambia DEFAULT_VARIANT.
 * Las alturas/desplazamientos están en voxeles del modelo (16 = 1 bloque) y deben coincidir con la cabeza de cada variante.
 */
public class TrainingStaffRenderer extends BlockEntityWithoutLevelRenderer {

    public static final int VARIANT_COUNT = 16;
    public static final int DEFAULT_VARIANT = 1;
    private static volatile int variant = DEFAULT_VARIANT;

    /** Una pieza animada. Todo se configura con métodos encadenables; t está en "ticks" suaves. */
    private static final class Part {
        final String model;
        boolean glow;
        float y, ox, oz;
        int count = 1;
        float dy;
        float orbitR, orbitSpeed, orbitTilt;
        float bobAmp, bobFreq, bob2Amp, bob2Freq, copyPhase = 2.1f;
        float rotX0, rotZ0;
        float spinX, spinY, spinZ;
        boolean alt;
        float swayAmp, swayFreq;
        float tiltX;
        float rockAmp, rockFreq;
        float scale = 1f, pulseAmp, pulseFreq;
        float fallRange, fallSpeed;
        boolean shrink;

        Part(String model) { this.model = model; }
        Part y(float v) { y = v; return this; }
        Part off(float x, float z) { ox = x; oz = z; return this; }
        Part count(int n) { count = n; return this; }
        Part dy(float v) { dy = v; return this; }
        Part orbit(float r, float speed) { orbitR = r; orbitSpeed = speed; return this; }
        Part orbitTilt(float deg) { orbitTilt = deg; return this; }
        Part bob(float amp, float freq) { bobAmp = amp; bobFreq = freq; return this; }
        Part bob2(float amp, float freq) { bob2Amp = amp; bob2Freq = freq; return this; }
        Part rot0(float x, float z) { rotX0 = x; rotZ0 = z; return this; }
        Part spin(float x, float y, float z) { spinX = x; spinY = y; spinZ = z; return this; }
        Part alt() { alt = true; return this; }
        Part sway(float amp, float freq) { swayAmp = amp; swayFreq = freq; return this; }
        Part tilt(float x) { tiltX = x; return this; }
        Part rock(float amp, float freq) { rockAmp = amp; rockFreq = freq; return this; }
        Part scale(float s) { scale = s; return this; }
        Part pulse(float amp, float freq) { pulseAmp = amp; pulseFreq = freq; return this; }
        /** range>0 cae, range<0 asciende; shrink = se encoge a lo largo del recorrido. */
        Part fall(float range, float speed, boolean shrink) { fallRange = range; fallSpeed = speed; this.shrink = shrink; return this; }
        Part glow() { glow = true; return this; }
    }

    /** Variantes 1-8: pokebola que sube y baja, orbe magnético pulsante y motas orbitales. */
    private static Part[] classic(float ballY, float orbY, int motes, float moteR, float moteAmp, float moteSpeed) {
        return new Part[]{
                new Part("training_staff_ball").y(ballY).bob(1.0f, 0.13f).spin(0, 2f, 0).rock(4f, 0.09f),
                new Part("training_staff_orb").y(orbY).spin(0, 6f, 0).tilt(35f).scale(0.9f).pulse(0.1f, 0.25f).glow(),
                new Part("training_staff_orb").y(ballY).count(motes).orbit(moteR, moteSpeed).bob(moteAmp, 0.1f)
                        .spin(0, 9f, 0).scale(0.3f).glow()
        };
    }

    private static final Part[][] VARIANTS = {
            classic(23.5f, 18.0f, 3, 4.5f, 1.5f, 5f),    // 1 garra
            classic(26.5f, 19.5f, 4, 5.0f, 0.5f, 3f),    // 2 imán
            classic(25.0f, 17.25f, 3, 5.0f, 1.0f, -6f),  // 3 jaula
            classic(22.5f, 17.0f, 2, 4.5f, 2.0f, 4f),    // 4 luna
            classic(24.0f, 18.0f, 4, 6.5f, 1.0f, 3f),    // 5 astrolabio
            classic(25.0f, 19.5f, 3, 4.5f, 1.5f, 5f),    // 6 cáliz
            classic(22.5f, 17.2f, 2, 5.5f, 2.0f, -4f),   // 7 rama
            classic(26.5f, 20.8f, 4, 5.0f, 0.5f, 8f),    // 8 bobina

            // 9 cayado de bambú + Great Ball: la bola flota dentro del gancho y gotas caen alrededor
            new Part[]{
                    new Part("training_staff_9_ball").y(22f).off(4.7f, 0).bob(0.8f, 0.11f).spin(0, 2.5f, 0).rock(6f, 0.08f),
                    new Part("training_staff_9_fx").y(21.5f).off(4.7f, 0).count(3).orbit(3.8f, 2.5f)
                            .fall(9f, 0.02f, true).scale(0.55f)
            },
            // 10 pararrayos + Ultra Ball: la bola vibra, saltan arcos y chispas
            new Part[]{
                    new Part("training_staff_10_ball").y(25.5f).bob(0.5f, 1.3f).spin(0, 10f, 0).rock(9f, 1.9f),
                    new Part("training_staff_10_arc").y(22.2f).count(2).orbit(0.7f, 20f).rot0(0, 20f)
                            .spin(0, 30f, 0).scale(0.8f).pulse(0.7f, 2.3f).glow(),
                    new Part("training_staff_10_fx").y(25.5f).count(4).orbit(4.2f, 22f).bob(1.0f, 0.9f)
                            .spin(0, 15f, 0).scale(0.3f).glow()
            },
            // 11 cristal de hielo + bola helada: gira al revés y nieva alrededor
            new Part[]{
                    new Part("training_staff_11_ball").y(26.5f).bob(0.9f, 0.09f).spin(0, -1.2f, 0).rock(3f, 0.07f),
                    new Part("training_staff_11_fx").y(24f).count(6).orbit(4.8f, 1.6f).fall(14f, 0.012f, false)
                            .scale(0.55f).spin(0, 4f, 0)
            },
            // 12 brasero + bola de magma: la tapa se abre y se cierra, el núcleo late y suben brasas
            new Part[]{
                    new Part("training_staff_12_ball").y(25.5f).bob(0.5f, 0.12f).spin(0, 1.5f, 0),
                    new Part("training_staff_12_lid").y(26.7f).bob(1.2f, 0.18f).spin(0, -2.5f, 0).rock(5f, 0.15f),
                    new Part("training_staff_12_fx").y(25.4f).scale(1.4f).pulse(0.25f, 0.4f).spin(0, 5f, 0).tilt(35f).glow(),
                    new Part("training_staff_12_fx").y(22f).count(6).orbit(2.6f, 6f).fall(-10f, 0.018f, true)
                            .scale(0.25f).glow()
            },
            // 13 reloj de arena + bola Premier: rueda sobre sí misma, agujas y arena cayendo
            new Part[]{
                    new Part("training_staff_13_ball").y(19.85f).bob(0.3f, 0.15f).spin(6f, 0, 0),
                    new Part("training_staff_13_fx").y(20f).count(5).orbit(2.6f, 3f).fall(8f, 0.015f, true).scale(0.5f),
                    new Part("training_staff_13_hand").y(19.85f).scale(0.7f).spin(0, 0, -0.5f),
                    new Part("training_staff_13_hand").y(19.85f).scale(0.8f).spin(0, 0, -6f)
            },
            // 14 planetario + Master Ball: la bola orbita un sol sobre un aro, con dos planetas
            new Part[]{
                    new Part("training_staff_14_fx").y(21f).scale(1.3f).pulse(0.15f, 0.3f).spin(0, 4f, 0).tilt(35f).glow(),
                    new Part("training_staff_14_ball").y(21f).orbit(3.6f, 3f).bob(0.5f, 0.2f).spin(0, -6f, 0),
                    new Part("training_staff_14_fx").y(21f).count(2).orbit(6.5f, -1.7f).orbitTilt(20f)
                            .scale(0.35f).spin(0, 6f, 0)
            },
            // 15 espectral + Dusk Ball: la bola "mira" a los lados, vaivén errático y fuegos fatuos ascendentes
            new Part[]{
                    new Part("training_staff_15_ball").y(23.4f).bob(0.8f, 0.1f).bob2(0.4f, 0.27f).sway(35f, 0.04f).rock(8f, 0.21f),
                    new Part("training_staff_15_fx").y(23.5f).count(5).orbit(4.6f, 3f).orbitTilt(25f)
                            .fall(-10f, 0.014f, true).scale(0.5f).glow()
            },
            // 16 giroscopio + Net Ball: tres aros giran en ejes distintos y dos engranajes contrarrotan en el mango
            new Part[]{
                    new Part("training_staff_16_ball").y(26f).spin(0, 3f, 0),
                    new Part("training_staff_16_ring").y(26f).scale(0.85f).spin(0, 4f, 0),
                    new Part("training_staff_16_ring").y(26f).scale(1.05f).spin(3f, 0, 0),
                    new Part("training_staff_16_ring").y(26f).scale(1.25f).rot0(0, 35f).spin(0, -3f, 0),
                    new Part("training_staff_16_gear").y(6.5f).dy(3f).count(2).alt().spin(0, 5f, 0)
            },
    };

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, path);
    }

    private static ModelResourceLocation bodyLoc(int v) {
        return ModelResourceLocation.standalone(id("item/training_staff_" + v));
    }

    private static ModelResourceLocation partLoc(String model) {
        return ModelResourceLocation.standalone(id("item/" + model));
    }

    public static int getVariant() { return variant; }

    public static void setVariant(int v) {
        variant = Math.max(1, Math.min(VARIANT_COUNT, v));
    }

    /** Registra los modelos sueltos (evento ModelEvent.RegisterAdditional, bus del mod, solo cliente). */
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        Set<String> names = new LinkedHashSet<>();
        for (Part[] parts : VARIANTS) {
            for (Part p : parts) names.add(p.model);
        }
        for (int v = 1; v <= VARIANT_COUNT; v++) event.register(bodyLoc(v));
        for (String name : names) event.register(partLoc(name));
    }

    public TrainingStaffRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay) {
        Minecraft mc = Minecraft.getInstance();
        ItemRenderer ir = mc.getItemRenderer();
        ModelManager models = ir.getItemModelShaper().getModelManager();
        // Los ítems de vista previa llevan su variante fija; el bastón real usa la elegida con /staffmodel
        int v = stack.getItem() instanceof TrainingStaffPreviewItem preview ? preview.getVariant() : variant;

        boolean left = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        float t = (Util.getMillis() % 1_000_000L) / 50f; // "ticks" suaves, sin depender del reloj del mundo

        pose.pushPose();
        pose.translate(0.5f, 0.5f, 0.5f);

        // Cuerpo estático
        BakedModel body = models.getModel(bodyLoc(v));
        ir.render(stack, ctx, left, pose, buffers, light, overlay, body);

        // Partes animadas
        for (Part p : VARIANTS[v - 1]) {
            BakedModel model = models.getModel(partLoc(p.model));
            renderPart(p, model, ir, stack, ctx, left, pose, buffers, light, overlay, t);
        }

        pose.popPose();
    }

    private void renderPart(Part p, BakedModel model, ItemRenderer ir, ItemStack stack, ItemDisplayContext ctx,
                            boolean left, PoseStack pose, MultiBufferSource buffers, int light, int overlay, float t) {
        int partLight = p.glow ? LightTexture.FULL_BRIGHT : light;
        for (int i = 0; i < p.count; i++) {
            float ph = i * p.copyPhase;
            float x = p.ox;
            float y = p.y + i * p.dy;
            float z = p.oz;

            if (p.orbitR != 0f) {
                double ang = Math.toRadians(t * p.orbitSpeed + i * 360.0 / p.count);
                float lx = (float) Math.cos(ang) * p.orbitR;
                float lz = (float) Math.sin(ang) * p.orbitR;
                double tilt = Math.toRadians(p.orbitTilt);
                x += lx;
                y += (float) (-lz * Math.sin(tilt));
                z += (float) (lz * Math.cos(tilt));
            }

            float frac = 0f;
            if (p.fallRange != 0f) {
                float f = t * p.fallSpeed + i / (float) p.count;
                frac = f - (float) Math.floor(f);
                y += p.fallRange * (0.5f - frac);
            }

            y += p.bobAmp * (float) Math.sin(t * p.bobFreq + ph) + p.bob2Amp * (float) Math.sin(t * p.bob2Freq + ph * 1.7f);

            float s = p.scale + p.pulseAmp * (float) Math.sin(t * p.pulseFreq + ph);
            if (p.shrink) s *= 1f - 0.85f * frac;
            float dir = (p.alt && (i & 1) == 1) ? -1f : 1f;

            pose.pushPose();
            pose.translate(x / 16f, (y - 8f) / 16f, z / 16f);
            if (p.rotX0 != 0f) pose.mulPose(Axis.XP.rotationDegrees(p.rotX0));
            if (p.rotZ0 != 0f) pose.mulPose(Axis.ZP.rotationDegrees(p.rotZ0));
            float yaw = t * p.spinY * dir + p.swayAmp * (float) Math.sin(t * p.swayFreq + ph);
            if (yaw != 0f) pose.mulPose(Axis.YP.rotationDegrees(yaw));
            if (p.tiltX != 0f) pose.mulPose(Axis.XP.rotationDegrees(p.tiltX));
            if (p.spinX != 0f) pose.mulPose(Axis.XP.rotationDegrees(t * p.spinX * dir));
            float roll = t * p.spinZ * dir + p.rockAmp * (float) Math.sin(t * p.rockFreq + ph);
            if (roll != 0f) pose.mulPose(Axis.ZP.rotationDegrees(roll));
            if (s != 1f) pose.scale(s, s, s);
            ir.render(stack, ctx, left, pose, buffers, partLight, overlay, model);
            pose.popPose();
        }
    }
}
