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
 * Las variantes se prueban en juego con /staffmodel <n>. Para dejar una fija, cambia DEFAULT_VARIANT.
 * Las alturas y desplazamientos de abajo están en VOXELES (16 voxeles = 1 bloque) y deben coincidir con
 * la cabeza que modelaste en cada training_staff_N.json.
 */
public class TrainingStaffRenderer extends BlockEntityWithoutLevelRenderer {

    /** Cuántas variantes existen. Si añades una variante nueva, súbelo en 1 y añade su fila en VARIANTS. */
    public static final int VARIANT_COUNT = 17;
    /** Variante que se usa al abrir el juego (antes de escribir /staffmodel). */
    public static final int DEFAULT_VARIANT = 17;
    /** Variante activa. volatile = seguro si la cambia el comando mientras se dibuja. */
    private static volatile int variant = DEFAULT_VARIANT;

    /**
     * Una pieza animada. Se crea con el nombre de su modelo y se configura encadenando métodos:
     *   new Part("training_staff_9_ball").y(22f).bob(0.8f, 0.11f).spin(0, 2.5f, 0)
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
     * Atajo para las variantes 1-8, que comparten el mismo esquema: una pokebola que sube y baja
     * (training_staff_ball), un orbe magnético pulsante (training_staff_orb) y varias motas pequeñas que
     * orbitan (el mismo orbe, escalado a 0.3). Los parámetros dicen a qué altura va cada cosa.
     */
    private static Part[] classic(float ballY, float orbY, int motes, float moteR, float moteAmp, float moteSpeed) {
        return new Part[]{
                // Pokebola: sube y baja 1 voxel, gira despacio sobre sí misma y se balancea 4 grados.
                new Part("training_staff_ball").y(ballY).bob(1.0f, 0.13f).spin(0, 2f, 0).rock(4f, 0.09f),
                // Orbe: gira rápido, está inclinado 35°, late entre 0.8 y 1.0 de tamaño y brilla.
                new Part("training_staff_orb").y(orbY).spin(0, 6f, 0).tilt(35f).scale(0.9f).pulse(0.1f, 0.25f).glow(),
                // Motas: copias pequeñas del orbe que dan vueltas alrededor de la bola.
                new Part("training_staff_orb").y(ballY).count(motes).orbit(moteR, moteSpeed).bob(moteAmp, 0.1f)
                        .spin(0, 9f, 0).scale(0.3f).glow()
        };
    }

    /**
     * La tabla de variantes: VARIANTS[0] es la variante 1, VARIANTS[1] la 2, etc.
     * Cada fila es la lista de piezas ANIMADAS de esa variante (el cuerpo quieto no se lista: se carga solo
     * a partir del número, training_staff_N.json). Para crear tu variante nueva, añade una fila al final.
     */
    private static final Part[][] VARIANTS = {
            classic(23.5f, 18.0f, 3, 4.5f, 1.5f, 5f),    // 1 garra
            classic(26.5f, 19.5f, 4, 5.0f, 0.5f, 3f),    // 2 imán
            classic(25.0f, 17.25f, 3, 5.0f, 1.0f, -6f),  // 3 jaula
            classic(22.5f, 17.0f, 2, 4.5f, 2.0f, 4f),    // 4 luna
            classic(24.0f, 18.0f, 4, 6.5f, 1.0f, 3f),    // 5 astrolabio
            classic(25.0f, 19.5f, 3, 4.5f, 1.5f, 5f),    // 6 cáliz
            classic(22.5f, 17.2f, 2, 5.5f, 2.0f, -4f),   // 7 rama
            classic(26.5f, 20.8f, 4, 5.0f, 0.5f, 8f),    // 8 bobina

            // A partir de la 9 cada variante define sus propias piezas, con su propio modelo de bola.

            // 9 cayado de bambú + Great Ball: la bola flota dentro del gancho (off = 4.7 voxeles a un lado)
            // y gotas caen alrededor, encogiéndose.
            new Part[]{
                    new Part("training_staff_9_ball").y(22f).off(4.7f, 0).bob(0.8f, 0.11f).spin(0, 2.5f, 0).rock(6f, 0.08f),
                    new Part("training_staff_9_fx").y(21.5f).off(4.7f, 0).count(3).orbit(3.8f, 2.5f)
                            .fall(9f, 0.02f, true).scale(0.55f)
            },
            // 10 pararrayos + Ultra Ball: la bola vibra (frecuencias altas), saltan arcos y chispas
            new Part[]{
                    new Part("training_staff_10_ball").y(25.5f).bob(0.5f, 1.3f).spin(0, 10f, 0).rock(9f, 1.9f),
                    new Part("training_staff_10_arc").y(22.2f).count(2).orbit(0.7f, 20f).rot0(0, 20f)
                            .spin(0, 30f, 0).scale(0.8f).pulse(0.7f, 2.3f).glow(),
                    new Part("training_staff_10_fx").y(25.5f).count(4).orbit(4.2f, 22f).bob(1.0f, 0.9f)
                            .spin(0, 15f, 0).scale(0.3f).glow()
            },
            // 11 cristal de hielo + bola helada: gira al revés (spin negativo) y nieva alrededor
            new Part[]{
                    new Part("training_staff_11_ball").y(26.5f).bob(0.9f, 0.09f).spin(0, -1.2f, 0).rock(3f, 0.07f),
                    new Part("training_staff_11_fx").y(24f).count(6).orbit(4.8f, 1.6f).fall(14f, 0.012f, false)
                            .scale(0.55f).spin(0, 4f, 0)
            },
            // 12 brasero + bola de magma: la bola son DOS piezas (base y tapa). La tapa sube y baja más que la
            // base, así la bola "se abre"; el núcleo brillante late en medio y suben brasas (fall negativo).
            new Part[]{
                    new Part("training_staff_12_ball").y(25.5f).bob(0.5f, 0.12f).spin(0, 1.5f, 0),
                    new Part("training_staff_12_lid").y(26.7f).bob(1.2f, 0.18f).spin(0, -2.5f, 0).rock(5f, 0.15f),
                    new Part("training_staff_12_fx").y(25.4f).scale(1.4f).pulse(0.25f, 0.4f).spin(0, 5f, 0).tilt(35f).glow(),
                    new Part("training_staff_12_fx").y(22f).count(6).orbit(2.6f, 6f).fall(-10f, 0.018f, true)
                            .scale(0.25f).glow()
            },
            // 13 reloj de arena + bola Premier: la bola rueda sobre sí misma (spin en X), agujas giran en Z
            new Part[]{
                    new Part("training_staff_13_ball").y(19.85f).bob(0.3f, 0.15f).spin(6f, 0, 0),
                    new Part("training_staff_13_fx").y(20f).count(5).orbit(2.6f, 3f).fall(8f, 0.015f, true).scale(0.5f),
                    new Part("training_staff_13_hand").y(19.85f).scale(0.7f).spin(0, 0, -0.5f),
                    new Part("training_staff_13_hand").y(19.85f).scale(0.8f).spin(0, 0, -6f)
            },
            // 14 planetario + Master Ball: la bola ORBITA el sol (orbit con radio 3.6 = el aro del cuerpo)
            new Part[]{
                    new Part("training_staff_14_fx").y(21f).scale(1.3f).pulse(0.15f, 0.3f).spin(0, 4f, 0).tilt(35f).glow(),
                    new Part("training_staff_14_ball").y(21f).orbit(3.6f, 3f).bob(0.5f, 0.2f).spin(0, -6f, 0),
                    new Part("training_staff_14_fx").y(21f).count(2).orbit(6.5f, -1.7f).orbitTilt(20f)
                            .scale(0.35f).spin(0, 6f, 0)
            },
            // 15 espectral + Dusk Ball: la bola "mira" a los lados (sway), vaivén irregular (bob + bob2) y
            // fuegos fatuos que ascienden
            new Part[]{
                    new Part("training_staff_15_ball").y(23.4f).bob(0.8f, 0.1f).bob2(0.4f, 0.27f).sway(35f, 0.04f).rock(8f, 0.21f),
                    new Part("training_staff_15_fx").y(23.5f).count(5).orbit(4.6f, 3f).orbitTilt(25f)
                            .fall(-10f, 0.014f, true).scale(0.5f).glow()
            },
            // 16 giroscopio + Net Ball: el mismo modelo de aro se dibuja 3 veces a distinto tamaño y eje de giro;
            // dos engranajes (count 2 + alt) giran en sentidos opuestos en el mango (y = 6.5 y 9.5)
            new Part[]{
                    new Part("training_staff_16_ball").y(26f).spin(0, 3f, 0),
                    new Part("training_staff_16_ring").y(26f).scale(0.85f).spin(0, 4f, 0),
                    new Part("training_staff_16_ring").y(26f).scale(1.05f).spin(3f, 0, 0),
                    new Part("training_staff_16_ring").y(26f).scale(1.25f).rot0(0, 35f).spin(0, -3f, 0),
                    new Part("training_staff_16_gear").y(6.5f).dy(3f).count(2).alt().spin(0, 5f, 0)
            },

            // 17 DEFINITIVO (modelado por ti): mango de madera con empuñadura gris, tres piezas de cobre flotando y tu
            // bola de 6.5 voxeles. Animación igual que las variantes 1-8: la bola sube y baja girando, el orbe
            // magnético (entre el tope y la bola) late y tres motas orbitan la bola.
            new Part[]{
                    new Part("training_staff_17_ball").y(25.5f).bob(1.0f, 0.13f).spin(0, 2f, 0).rock(4f, 0.09f),
                    new Part("training_staff_17_fx").y(20f).spin(0, 6f, 0).tilt(35f).scale(0.9f).pulse(0.1f, 0.25f).glow(),
                    new Part("training_staff_17_fx").y(25.5f).count(3).orbit(5.0f, 5f).bob(1.5f, 0.1f)
                            .spin(0, 9f, 0).scale(0.3f).glow()
            },
    };

    /** Crea una ResourceLocation "pokecraft:<path>". */
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(PokeCraftMod.MOD_ID, path);
    }

    /**
     * Dirección del modelo del CUERPO de la variante v: pokecraft:item/training_staff_<v>, que corresponde al
     * archivo assets/pokecraft/models/item/training_staff_<v>.json. "standalone" = modelo suelto, no ligado a un ítem.
     */
    private static ModelResourceLocation bodyLoc(int v) {
        return ModelResourceLocation.standalone(id("item/training_staff_" + v));
    }

    /** Dirección de un modelo de pieza: models/item/<model>.json */
    private static ModelResourceLocation partLoc(String model) {
        return ModelResourceLocation.standalone(id("item/" + model));
    }

    public static int getVariant() { return variant; }

    /** Cambia la variante activa (la llama el comando /staffmodel). Se limita al rango 1..VARIANT_COUNT. */
    public static void setVariant(int v) {
        variant = Math.max(1, Math.min(VARIANT_COUNT, v));
    }

    /**
     * Le dice al juego qué modelos sueltos debe cargar. SI UN JSON NO SE REGISTRA AQUÍ, el juego no lo carga
     * y la pieza sale como el cubo rosa y negro. Se registran los cuerpos y todos los modelos que usan las partes
     * (sin repetir: el LinkedHashSet descarta nombres duplicados). Lo llama ClientModEvents.
     */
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
        // Los ítems de vista previa llevan su variante fija; el bastón real usa la elegida con /staffmodel
        int v = stack.getItem() instanceof TrainingStaffPreviewItem preview ? preview.getVariant() : variant;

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
        BakedModel body = models.getModel(bodyLoc(v));
        ir.render(stack, ctx, left, pose, buffers, light, overlay, body);

        // 2) Cada pieza animada de esta variante.
        for (Part p : VARIANTS[v - 1]) {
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
            ir.render(stack, ctx, left, pose, buffers, partLight, overlay, model);
            pose.popPose();
        }
    }
}
