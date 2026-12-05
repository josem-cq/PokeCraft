package com.jose.pokecraft.client.renderer;

import com.jose.pokecraft.PokeCraftMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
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
 * ============================ CÓMO FUNCIONA EL BASTÓN (LEE ESTO PRIMERO) ============================
 *
 * Un ítem normal de Minecraft se dibuja con UN modelo JSON estático. Aquí queremos piezas que se muevan
 * (la pokebola flotando, orbes que giran...), y un JSON no puede animarse. Por eso hacemos esto:
 *
 *  1) models/item/training_staff.json dice "parent": "builtin/entity". Eso significa: "este ítem no se dibuja
 *     con el JSON; lo dibuja una clase Java". Esa clase es ESTA (un BlockEntityWithoutLevelRenderer, "BEWLR").
 *  2) Cada pieza (cuerpo, pokebola, orbe...) es un JSON normal "suelto". Se registra en
 *     registerModels(...) para que el juego los cargue aunque ningún ítem los use directamente.
 *  3) En renderByItem(...) dibujamos el cuerpo quieto y luego cada pieza animada, moviéndola/girándola/
 *     escalándola un poco distinto en cada fotograma (la animación es solo matemática con el tiempo "t").
 *
 * Idea clave para modelar: separa en un JSON todo lo que se queda quieto (el cuerpo) y en JSONs aparte
 * lo que se mueve. Cada JSON de pieza móvil se modela CENTRADO en (8, 8, 8): el centro del modelo es el
 * punto sobre el que gira y escala. Luego aquí le dices a qué altura (y) colocarlo.
 *
 * Las alturas y desplazamientos de abajo están en VOXELES (16 voxeles = 1 bloque) y deben coincidir con
 * la cabeza que modelaste en training_staff_body.json.
 */
public class TrainingStaffRenderer extends BlockEntityWithoutLevelRenderer {

    /** Modelo del cuerpo quieto del bastón (models/item/training_staff_body.json). */
    private static final String BODY = "training_staff_body";

    /**
     * Una pieza animada. Se crea con el nombre de su modelo y se configura encadenando métodos:
     *   new Part("training_staff_ball").y(25.5f).bob(1.0f, 0.13f).spin(0, 2f, 0)
     * Todo lo que no configures queda en 0 (sin efecto). Unidades:
     *   - posiciones: voxeles (16 = 1 bloque)
     *   - ángulos: grados; velocidades de giro: grados POR TICK (20 ticks = 1 segundo)
     *   - frecuencias: radianes por tick dentro de un seno (0.1 ≈ una oscilación cada ~63 ticks = ~3 s)
     */
    private static final class Part {
        /** Nombre del JSON de la pieza (sin ".json"), dentro de models/item/. */
        final String model;
        /** true = se dibuja a máximo brillo (parece que emite luz): orbes, chispas, brasas. */
        boolean glow;
        /** Posición base de la pieza: y = altura del CENTRO de la pieza; ox/oz = desplazamiento lateral. */
        float y, ox, oz;
        /** Cuántas copias dibujar (motas, gotas...). dy = separación vertical entre copias. */
        int count = 1;
        float dy;
        /**
         * Órbita circular alrededor del eje del bastón (o de ox/oz): radio, velocidad (°/tick) e inclinación
         * del plano de la órbita (0 = horizontal).
         */
        float orbitR, orbitSpeed, orbitTilt;
        /**
         * Vaivén vertical: amplitud (voxeles) y frecuencia. bob2 es un segundo vaivén más rápido que se suma,
         * para que el movimiento no se vea tan regular. copyPhase desfasa cada copia (si count > 1).
         */
        float bobAmp, bobFreq, bob2Amp, bob2Freq, copyPhase = 2.1f;
        /** Inclinación FIJA inicial (grados) en X y Z, aplicada antes de girar. Sirve para aros ladeados. */
        float rotX0, rotZ0;
        /** Giro continuo en cada eje (grados por tick). Y es el eje vertical. */
        float spinX, spinY, spinZ;
        /** true = las copias impares giran al revés (engranajes que se engranan). */
        boolean alt;
        /** Giro OSCILANTE en Y (como "mirar a los lados"): amplitud en grados y frecuencia. */
        float swayAmp, swayFreq;
        /** Inclinación fija en X aplicada DESPUÉS del giro en Y (hace que un cubo gire "en diamante"). */
        float tiltX;
        /** Balanceo en Z (como un péndulo): amplitud en grados y frecuencia. */
        float rockAmp, rockFreq;
        /** Escala base (1 = tamaño del modelo) y pulso: la escala varía entre scale±pulseAmp. */
        float scale = 1f, pulseAmp, pulseFreq;
        /**
         * Caída/ascenso en bucle (nieve, brasas, arena): recorre "fallRange" voxeles a "fallSpeed" ciclos por
         * tick. Positivo cae, negativo asciende. shrink = la pieza se encoge a lo largo del recorrido (parece
         * que se desvanece).
         */
        float fallRange, fallSpeed;
        boolean shrink;

        Part(String model) { this.model = model; }

        // Métodos "encadenables": cada uno guarda un valor y devuelve la propia Part para poder seguir encadenando.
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

    /**
     * Piezas animadas del bastón: pokebola que flota y gira y el núcleo de energía debajo de ella.
     * Para ajustar la animación, cambia los números (ver los comentarios de la clase Part).
     */
    private static final Part[] PARTS = {
            new Part("training_staff_ball").y(26.0f).bob(0.5f, 0.13f).spin(0, 1.0f, 0).rock(4f, 0.09f),
            new Part("training_staff_core").y(20f).spin(0, 6f, 0).tilt(35f).scale(0.6f).pulse(0.07f, 0.25f).glow()
    };

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, path);
    }

    /** Dirección del modelo del CUERPO: pokecraft:item/training_staff_body. */
    private static ModelResourceLocation bodyLoc() {
        return ModelResourceLocation.standalone(id("item/" + BODY));
    }

    /** Dirección de un modelo de pieza: models/item/<model>.json */
    private static ModelResourceLocation partLoc(String model) {
        return ModelResourceLocation.standalone(id("item/" + model));
    }

    /**
     * Le dice al juego qué modelos sueltos debe cargar. SI UN JSON NO SE REGISTRA AQUÍ, el juego no lo carga
     * y la pieza sale como el cubo rosa y negro. Se registran los cuerpos y todos los modelos que usan las partes
     * (sin repetir: el LinkedHashSet descarta nombres duplicados). Lo llama ClientModEvents.
     */
    public static void registerModels(ModelEvent.RegisterAdditional event) {
        Set<String> names = new LinkedHashSet<>();
        for (Part p : PARTS) names.add(p.model);
        event.register(bodyLoc());
        for (String name : names) event.register(partLoc(name));
    }

    public TrainingStaffRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    /**
     * El juego llama a este método cada vez que hay que dibujar el bastón (en la mano, en el inventario, en el
     * suelo, en un marco...). "ctx" dice en cuál de esos casos estamos; el propio juego ya aplicó los "display"
     * de training_staff.json (posición/rotación/escala por contexto) ANTES de llamarnos.
     */
    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack pose, MultiBufferSource buffers,
                             int light, int overlay) {
        Minecraft mc = Minecraft.getInstance();
        ItemRenderer ir = mc.getItemRenderer();
        ModelManager models = ir.getItemModelShaper().getModelManager();
        // En la mano izquierda los modelos deben espejarse; ItemRenderer.render necesita saberlo.
        boolean left = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND || ctx == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        // Tiempo para las animaciones, en "ticks" (50 ms = 1 tick). Se usa el reloj real y no el del mundo para que
        // también se anime en el inventario y con el juego en pausa. El % evita números enormes.
        float t = (Util.getMillis() % 1_000_000L) / 50f;

        // PoseStack = pila de transformaciones (mover/girar/escalar). push/pop guardan y restauran el estado.
        pose.pushPose();
        // El juego nos entrega el origen en la ESQUINA del modelo (0,0,0); lo movemos al CENTRO (8,8,8 voxeles =
        // 0.5 bloques), porque así es como están pensados los modelos y las rotaciones.
        pose.translate(0.5f, 0.5f, 0.5f);

        // 1) Cuerpo estático (mango + cabeza).
        BakedModel body = models.getModel(bodyLoc());
        ir.render(stack, ctx, left, pose, buffers, light, overlay, body);

        // 2) Cada pieza animada del bastón.
        for (Part p : PARTS) {
            BakedModel model = models.getModel(partLoc(p.model));
            renderPart(p, model, ir, stack, ctx, left, pose, buffers, light, overlay, t);
        }

        pose.popPose();
    }

    /**
     * Dibuja una pieza (y sus copias). Para cada copia calcula posición, giros y escala en ESTE orden y luego
     * dibuja el modelo. El orden importa: cada rotación se aplica sobre las anteriores.
     */
    private void renderPart(Part p, BakedModel model, ItemRenderer ir, ItemStack stack, ItemDisplayContext ctx,
                            boolean left, PoseStack pose, MultiBufferSource buffers, int light, int overlay, float t) {
        // Las piezas "glow" se dibujan con el brillo máximo; el resto, con la luz del entorno.
        int partLight = p.glow ? LightTexture.FULL_BRIGHT : light;
        for (int i = 0; i < p.count; i++) {
            float ph = i * p.copyPhase; // desfase de esta copia (para que no se muevan todas igual)
            float x = p.ox;
            float y = p.y + i * p.dy;
            float z = p.oz;

            // --- Órbita: un punto que da vueltas en un círculo de radio orbitR. Cada copia empieza en un ángulo
            // distinto (i * 360/count) para repartirlas. Luego se inclina el plano de la órbita.
            if (p.orbitR != 0f) {
                double ang = Math.toRadians(t * p.orbitSpeed + i * 360.0 / p.count);
                float lx = (float) Math.cos(ang) * p.orbitR;
                float lz = (float) Math.sin(ang) * p.orbitR;
                double tilt = Math.toRadians(p.orbitTilt);
                x += lx;
                y += (float) (-lz * Math.sin(tilt));
                z += (float) (lz * Math.cos(tilt));
            }

            // --- Caída/ascenso: "frac" va de 0 a 1 y vuelve a 0 (diente de sierra). La altura se desplaza de
            // +range/2 a -range/2 a lo largo de ese ciclo.
            float frac = 0f;
            if (p.fallRange != 0f) {
                float f = t * p.fallSpeed + i / (float) p.count;
                frac = f - (float) Math.floor(f);
                y += p.fallRange * (0.5f - frac);
            }

            // --- Vaivén vertical: seno del tiempo. Es lo que hace "flotar" la bola.
            y += p.bobAmp * (float) Math.sin(t * p.bobFreq + ph) + p.bob2Amp * (float) Math.sin(t * p.bob2Freq + ph * 1.7f);

            // --- Escala: base + pulso. Con shrink, se encoge hasta ~15% al final del recorrido de caída.
            float s = p.scale + p.pulseAmp * (float) Math.sin(t * p.pulseFreq + ph);
            if (p.shrink) s *= 1f - 0.85f * frac;
            float dir = (p.alt && (i & 1) == 1) ? -1f : 1f; // sentido de giro (alt invierte las copias impares)

            pose.pushPose();
            // Mover la pieza a su sitio. Las posiciones están en voxeles; el juego mide en bloques, de ahí /16.
            // "y - 8" porque ya estamos en el centro (8) del modelo: y=8 significaría "sin desplazar".
            pose.translate(x / 16f, (y - 8f) / 16f, z / 16f);
            // Orden de rotaciones: inclinación fija inicial -> giro en Y -> inclinación interior en X -> giro en X
            // -> giro/balanceo en Z -> escala. Cada una se aplica sobre el resultado de las anteriores.
            if (p.rotX0 != 0f) pose.mulPose(Axis.XP.rotationDegrees(p.rotX0));
            if (p.rotZ0 != 0f) pose.mulPose(Axis.ZP.rotationDegrees(p.rotZ0));
            float yaw = t * p.spinY * dir + p.swayAmp * (float) Math.sin(t * p.swayFreq + ph);
            if (yaw != 0f) pose.mulPose(Axis.YP.rotationDegrees(yaw));
            if (p.tiltX != 0f) pose.mulPose(Axis.XP.rotationDegrees(p.tiltX));
            if (p.spinX != 0f) pose.mulPose(Axis.XP.rotationDegrees(t * p.spinX * dir));
            float roll = t * p.spinZ * dir + p.rockAmp * (float) Math.sin(t * p.rockFreq + ph);
            if (roll != 0f) pose.mulPose(Axis.ZP.rotationDegrees(roll));
            if (s != 1f) pose.scale(s, s, s);
            // Dibujar el modelo ya transformado. ItemRenderer.render se encarga de la textura, el brillo y el
            // "foil" (brillo de encantamiento si el ítem lo tuviera).
            if (p.glow) {
                // Piezas "de energía": render type propio SIN iluminación por cara (ver StaffRenderTypes). Todas las
                // caras salen con el mismo tono desde cualquier ángulo y escribe profundidad. Al no pasar por
                // ItemRenderer.render, hay que hacer a mano el "-0.5" que él aplica.
                pose.translate(-0.5f, -0.5f, -0.5f);
                ir.renderModelLists(model, stack, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, pose,
                        buffers.getBuffer(StaffRenderTypes.energyTranslucent(TextureAtlas.LOCATION_BLOCKS)));
            } else {
                ir.render(stack, ctx, left, pose, buffers, partLight, overlay, model);
            }
            pose.popPose();
        }
    }
}
