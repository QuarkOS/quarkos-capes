package dev.quarkos.capes.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.quarkos.capes.DevFlags;
import dev.quarkos.capes.client.McBridge;
import dev.quarkos.capes.client.local.ClientSettings;
import dev.quarkos.capes.client.local.OwnerCape;
import dev.quarkos.capes.sim.CapeGeometry;
import dev.quarkos.capes.sim.CapeLift;
import dev.quarkos.capes.sim.PreviewCloth;
import dev.quarkos.capes.sim.StripFrames;
import dev.quarkos.capes.sim.WaveCloth;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
//? if <1.21.2 {
/*import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
*///?}
//? if >=1.21.11 {
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
//?}

/** One draw path for the world and the picker preview. */
public final class CapeDraw {
    public static final String TRY_ON_TEXTURE = "try-on";
    private static final float SHOULDER_Z = 2f / 16f;
    private static final TextureSlot LOCAL = new TextureSlot("local");
    private static final TextureSlot PREVIEW = new TextureSlot("preview");
    private static final List<CapeGeometry.Quad> FLAT = CapeGeometry.flat(0, 1, false);
    private static final ThreadLocal<Quaternionf> ROTATION = ThreadLocal.withInitial(Quaternionf::new);
    private static final ThreadLocal<WaveCloth.State> PREVIEW_CLOTH = ThreadLocal.withInitial(WaveCloth.State::new);
    private static final boolean DEFAULT_SMOOTHING = !DevFlags.HARNESS
            || !"false".equalsIgnoreCase(System.getProperty("quarkos_capes.smooth"));
    private static boolean smoothing = DEFAULT_SMOOTHING;
    private record TryOn(LocalPlayer player, CameraType previousCamera, CapeBook.Choice choice) { }
    private static TryOn tryOn;

    private CapeDraw() {
    }

    public static void syncLocal() {
        LOCAL.sync(OwnerCape.get().png);
    }

    public static boolean tryOn(Minecraft client, OwnerCape cape) {
        if (client.player == null) return false;
        tickTryOn(client);
        var texture = CapeTextures.upload(TRY_ON_TEXTURE, cape.png, false, false);
        if (texture == null) return false;
        tryOn = new TryOn(client.player, client.options.getCameraType(), CapeBook.local(cape, texture));
        client.setScreen(null);
        McBridge.thirdPerson(client.options);
        return true;
    }

    public static void tickTryOn(Minecraft client) {
        if (tryOn == null || (client.player == tryOn.player() && client.screen == null)) return;
        if (client.options.getCameraType() == CameraType.THIRD_PERSON_BACK) {
            client.options.setCameraType(tryOn.previousCamera());
        }
        tryOn = null;
        CapeTextures.clear(TRY_ON_TEXTURE);
    }

    public static void clearPreview() {
        PREVIEW.clear();
    }

    public static void harnessSmoothing(Boolean enabled) {
        if (DevFlags.HARNESS) smoothing = enabled == null ? DEFAULT_SMOOTHING : enabled;
    }

    private static final class TextureSlot {
        private final String key;
        private byte[] current;
        private byte[] rejected;

        private TextureSlot(String key) { this.key = key; }

        private CapeTextures.Image sync(byte[] png) {
            CapeTextures.Image image = CapeTextures.get(key);
            if (png == current && (png.length == 0 || image != null || png == rejected)) return image;
            current = png;
            image = png.length == 0 ? null : CapeTextures.upload(key, png, false, false);
            rejected = image == null ? png : null;
            if (image == null) CapeTextures.clear(key);
            return image;
        }

        private void clear() {
            current = null;
            rejected = null;
            CapeTextures.clear(key);
        }
    }

    //? if <1.21.2 {
    /*private record LegacyCapeAngles(float lean, float flap, float sway) {
        private static final LegacyCapeAngles RESTING = new LegacyCapeAngles(0f, 0f, 0f);
    }

    private static LegacyCapeAngles legacyCapeAngles(AbstractClientPlayer player, float partial) {
        // These versions compute the cape angles directly in CapeLayer.
        double dx = Mth.lerp(partial, player.xCloakO, player.xCloak) - Mth.lerp(partial, player.xo, player.getX());
        double dy = Mth.lerp(partial, player.yCloakO, player.yCloak) - Mth.lerp(partial, player.yo, player.getY());
        double dz = Mth.lerp(partial, player.zCloakO, player.zCloak) - Mth.lerp(partial, player.zo, player.getZ());
        float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        float sin = Mth.sin(yaw), cos = -Mth.cos(yaw);
        float lean = Mth.clamp((float) (dx * sin + dz * cos) * 100f, 0f, 150f);
        float sway = Mth.clamp((float) (dx * cos - dz * sin) * 100f, -20f, 20f);
        float bob = Mth.lerp(partial, player.oBob, player.bob);
        float flap = Mth.clamp((float) dy * 10f, -6f, 32f)
                + Mth.sin(Mth.lerp(partial, player.walkDistO, player.walkDist) * 6f) * 32f * bob;
        if (player.isCrouching()) flap += 25f;
        return new LegacyCapeAngles(lean, flap, sway);
    }

    public static float legacyRigidPitch(AbstractClientPlayer player, float partial) {
        LegacyCapeAngles angles = legacyCapeAngles(player, partial);
        return rigidPitch(PlayerFacts.byUuid(player.getUUID()), partial,
                angles.lean(), angles.flap(), angles.sway(), player.isFallFlying());
    }

    public static void emit(PoseStack pose, VertexConsumer consumer, int light, AbstractClientPlayer player,
                            CapeBook.Choice choice, boolean preview, float partial) {
        LegacyCapeAngles angles = preview || choice.kind() == CapeBook.Kind.CLOTH
                ? LegacyCapeAngles.RESTING : legacyCapeAngles(player, partial);
        emit(pose, consumer, light, player.getUUID(), choice, preview, partial,
                angles.lean(), angles.flap(), angles.sway(), player.isFallFlying());
    }
    *///?}

    //? if <1.21.11 {
    /*private static final class DirectClothSink implements CapeGeometry.QuadSink {
        VertexConsumer consumer;
        PoseStack.Pose pose;
        int light;

        @Override
        public void accept(
                float x0, float y0, float z0,
                float x1, float y1, float z1,
                float x2, float y2, float z2,
                float x3, float y3, float z3,
                float u0, float v0, float u1, float v1,
                float nx, float ny, float nz
        ) {
            McBridge.quad(consumer, pose, light,
                    x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3,
                    u0, v0, u1, v1, nx, ny, nz);
        }
    }

    private static final ThreadLocal<DirectClothSink> DIRECT_CLOTH_SINK = ThreadLocal.withInitial(DirectClothSink::new);

    public static void emit(PoseStack pose, VertexConsumer consumer, int light, UUID id, CapeBook.Choice choice,
                            boolean preview, float partial, float lean, float flap, float sway, boolean flying) {
        if (choice.kind() == CapeBook.Kind.NONE || choice.texture() == null) return;
        int frame = animationFrame(choice);
        if (choice.kind() == CapeBook.Kind.CLOTH) {
            DirectClothSink sink = DIRECT_CLOTH_SINK.get();
            sink.consumer = consumer;
            sink.pose = pose.last();
            sink.light = light;
            try {
                emitClothQuads(pose.last(), id, choice, preview, partial, frame, sink);
            } finally {
                sink.consumer = null;
                sink.pose = null;
            }
            CapeBook.drawn(id, choice.texture(), preview, frame);
            return;
        }
        List<CapeGeometry.Quad> quads = rigidGeometry(choice);
        if (quads.isEmpty()) return;
        float pitch = preview ? WaveCloth.REST_ANGLE_DEGREES : rigidPitch(PlayerFacts.byUuid(id), partial, lean, flap, sway, flying);
        rotateRigid(pose, pitch, preview ? 0f : sway);
        draw(quads, pose.last(), consumer, light, id, choice, preview, frame);
    }
    *///?}

    //? if >=1.21.11 {
    private static final int MAX_POOL = 256;
    private static final int MAX_CLOTH_QUADS = 30;
    private static final int FLOATS_PER_QUAD = 19;
    private static final ClothDrawSlot[] CLOTH_POOL = new ClothDrawSlot[MAX_POOL];
    private static int clothPoolSize;
    private static final RigidDrawSlot[] RIGID_POOL = new RigidDrawSlot[MAX_POOL];
    private static int rigidPoolSize;

    static final class ClothDrawSlot implements CapeGeometry.QuadSink, SubmitNodeCollector.CustomGeometryRenderer {
        final float[] data = new float[MAX_CLOTH_QUADS * FLOATS_PER_QUAD];
        int quadCount;
        int light;
        UUID id;
        CapeBook.Choice choice;
        boolean preview;
        int frame;

        void init(int light, UUID id, CapeBook.Choice choice, boolean preview, int frame) {
            this.quadCount = 0;
            this.light = light;
            this.id = id;
            this.choice = choice;
            this.preview = preview;
            this.frame = frame;
        }

        void reset() {
            this.quadCount = 0;
            this.id = null;
            this.choice = null;
        }

        @Override
        public void accept(
                float x0, float y0, float z0,
                float x1, float y1, float z1,
                float x2, float y2, float z2,
                float x3, float y3, float z3,
                float u0, float v0, float u1, float v1,
                float nx, float ny, float nz
        ) {
            if (quadCount >= MAX_CLOTH_QUADS) return;
            int off = quadCount * FLOATS_PER_QUAD;
            data[off] = x0;
            data[off + 1] = y0;
            data[off + 2] = z0;
            data[off + 3] = x1;
            data[off + 4] = y1;
            data[off + 5] = z1;
            data[off + 6] = x2;
            data[off + 7] = y2;
            data[off + 8] = z2;
            data[off + 9] = x3;
            data[off + 10] = y3;
            data[off + 11] = z3;
            data[off + 12] = u0;
            data[off + 13] = v0;
            data[off + 14] = u1;
            data[off + 15] = v1;
            data[off + 16] = nx;
            data[off + 17] = ny;
            data[off + 18] = nz;
            quadCount++;
        }

        List<CapeGeometry.Quad> toQuads() {
            List<CapeGeometry.Quad> quads = new ArrayList<>(quadCount);
            for (int i = 0, off = 0; i < quadCount; i++, off += FLOATS_PER_QUAD) {
                quads.add(new CapeGeometry.Quad(
                        data[off], data[off + 1], data[off + 2],
                        data[off + 3], data[off + 4], data[off + 5],
                        data[off + 6], data[off + 7], data[off + 8],
                        data[off + 9], data[off + 10], data[off + 11],
                        data[off + 12], data[off + 13], data[off + 14], data[off + 15],
                        data[off + 16], data[off + 17], data[off + 18]
                ));
            }
            return quads;
        }

        @Override
        public void render(PoseStack.Pose entry, VertexConsumer consumer) {
            try {
                for (int i = 0, off = 0; i < quadCount; i++, off += FLOATS_PER_QUAD) {
                    McBridge.quad(consumer, entry, light,
                            data[off], data[off + 1], data[off + 2],
                            data[off + 3], data[off + 4], data[off + 5],
                            data[off + 6], data[off + 7], data[off + 8],
                            data[off + 9], data[off + 10], data[off + 11],
                            data[off + 12], data[off + 13], data[off + 14], data[off + 15],
                            data[off + 16], data[off + 17], data[off + 18]);
                }
                CapeBook.drawn(id, choice.texture(), preview, frame);
                if (DevFlags.HARNESS && !preview && !CapeRenderPass.shadow()) {
                    dev.quarkos.capes.client.harness.CapeMotionCapture.cloth(id, toQuads());
                }
            } finally {
                releaseClothSlot(this);
            }
        }
    }

    static final class RigidDrawSlot implements SubmitNodeCollector.CustomGeometryRenderer {
        List<CapeGeometry.Quad> quads;
        int light;
        UUID id;
        CapeBook.Choice choice;
        boolean preview;
        int frame;
        float pitch;
        float sway;

        void init(List<CapeGeometry.Quad> quads, int light, UUID id, CapeBook.Choice choice,
                  boolean preview, int frame, float pitch, float sway) {
            this.quads = quads;
            this.light = light;
            this.id = id;
            this.choice = choice;
            this.preview = preview;
            this.frame = frame;
            this.pitch = pitch;
            this.sway = sway;
        }

        void reset() {
            this.quads = null;
            this.id = null;
            this.choice = null;
        }

        @Override
        public void render(PoseStack.Pose entry, VertexConsumer consumer) {
            try {
                draw(quads, entry, consumer, light, id, choice, preview, frame);
                if (DevFlags.HARNESS && !preview && !CapeRenderPass.shadow()) {
                    dev.quarkos.capes.client.harness.CapeMotionCapture.rigid(id, choice.kind(), pitch, sway);
                }
            } finally {
                releaseRigidSlot(this);
            }
        }
    }

    static ClothDrawSlot acquireClothSlot() {
        synchronized (CLOTH_POOL) {
            if (clothPoolSize > 0) {
                ClothDrawSlot slot = CLOTH_POOL[--clothPoolSize];
                CLOTH_POOL[clothPoolSize] = null;
                return slot;
            }
        }
        return new ClothDrawSlot();
    }

    static void releaseClothSlot(ClothDrawSlot slot) {
        slot.reset();
        synchronized (CLOTH_POOL) {
            if (clothPoolSize < CLOTH_POOL.length) {
                CLOTH_POOL[clothPoolSize++] = slot;
            }
        }
    }

    static RigidDrawSlot acquireRigidSlot() {
        synchronized (RIGID_POOL) {
            if (rigidPoolSize > 0) {
                RigidDrawSlot slot = RIGID_POOL[--rigidPoolSize];
                RIGID_POOL[rigidPoolSize] = null;
                return slot;
            }
        }
        return new RigidDrawSlot();
    }

    static void releaseRigidSlot(RigidDrawSlot slot) {
        slot.reset();
        synchronized (RIGID_POOL) {
            if (rigidPoolSize < RIGID_POOL.length) {
                RIGID_POOL[rigidPoolSize++] = slot;
            }
        }
    }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, AvatarRenderState state,
                              UUID id, CapeBook.Choice choice, boolean preview) {
        if (choice.kind() == CapeBook.Kind.NONE || choice.texture() == null) return;
        boolean cloth = choice.kind() == CapeBook.Kind.CLOTH;
        PlayerFacts.Fact fact = preview ? null : PlayerFacts.byUuid(id);
        float partial = preview ? 1f : McBridge.playerPartialTick();
        if (cloth && fact != null && !smoothing) {
            partial = state.ageInTicks - fact.tickAge();
        }
        int frame = animationFrame(choice);
        int drawLight = preview ? 15728880 : light;
        if (cloth) {
            ClothDrawSlot slot = acquireClothSlot();
            try {
                slot.init(drawLight, id, choice, preview, frame);
                emitClothQuads(pose.last(), id, choice, preview, partial, frame, slot);
                if (slot.quadCount == 0) {
                    releaseClothSlot(slot);
                    return;
                }
                collector.submitCustomGeometry(pose, McBridge.cutout(choice.texture(), choice.kind()), slot);
            } catch (RuntimeException failure) {
                releaseClothSlot(slot);
                throw failure;
            }
            return;
        }
        List<CapeGeometry.Quad> quads = rigidGeometry(choice);
        if (quads.isEmpty()) return;

        float pitch = preview ? WaveCloth.REST_ANGLE_DEGREES
                : rigidPitch(fact, partial, state.capeLean, state.capeFlap, state.capeLean2, state.isFallFlying);
        float sway = preview ? 0f : state.capeLean2;
        rotateRigid(pose, pitch, sway);
        RigidDrawSlot slot = acquireRigidSlot();
        try {
            slot.init(quads, drawLight, id, choice, preview, frame, pitch, sway);
            collector.submitCustomGeometry(pose, McBridge.cutout(choice.texture(), choice.kind()), slot);
        } catch (RuntimeException failure) {
            releaseRigidSlot(slot);
            throw failure;
        }
    }
    //?}

    public static void clearPools() {
        //? if >=1.21.11 {
        synchronized (CLOTH_POOL) {
            Arrays.fill(CLOTH_POOL, 0, clothPoolSize, null);
            clothPoolSize = 0;
        }
        synchronized (RIGID_POOL) {
            Arrays.fill(RIGID_POOL, 0, rigidPoolSize, null);
            rigidPoolSize = 0;
        }
        //?}
    }

    /** Vanilla adds half of capeLean to the resting pitch. */
    public static float rigidLean(PlayerFacts.Fact fact, float vanillaLean, boolean flying, float partial) {
        if (fact == null || flying) return vanillaLean;
        float lift = smoothing ? fact.capeLift().at(partial) : CapeLift.target(fact.x() - fact.px(), fact.z() - fact.pz());
        return 2f * (lift - WaveCloth.REST_ANGLE_DEGREES);
    }

    /** Limit the combined pitch and sway in the extracted vanilla pose. */
    public static float boundedFlap(float lean, float flap, float sway, boolean flying) {
        if (flying) return flap;
        float basePitch = WaveCloth.REST_ANGLE_DEGREES + lean / 2f;
        return Math.min(flap, WaveCloth.maxPitchDegrees(sway / 2f) - basePitch);
    }

    private static float rigidPitch(PlayerFacts.Fact fact, float partial, float vanillaLean, float flap, float sway, boolean flying) {
        float lean = rigidLean(fact, vanillaLean, flying, partial);
        return WaveCloth.REST_ANGLE_DEGREES + lean / 2f + boundedFlap(lean, flap, sway, flying);
    }

    public static Quaternionf rigidRotation(Quaternionf rotation, float pitch, float sway) {
        float pitchRadians = (float) Math.toRadians(pitch);
        float rollRadians = (float) Math.toRadians(sway / 2f);
        // The vanilla model starts with a 180-degree yaw on its cape part.
        return rotation.rotationX(pitchRadians).rotateZ(rollRadians).rotateY(-rollRadians);
    }

    private static void rotateRigid(PoseStack pose, float pitch, float sway) {
        Quaternionf rotation = rigidRotation(ROTATION.get(), pitch, sway);
        pose.translate(0f, 0f, SHOULDER_Z);
        //? if >=26.1 {
        /*pose.rotate(rotation);
        *///?} else {
        pose.mulPose(rotation);
        //?}
        pose.translate(0f, 0f, -SHOULDER_Z);
    }

    private static int animationFrame(CapeBook.Choice choice) {
        return choice.animate() && choice.frames() > 1 ? StripFrames.index(System.currentTimeMillis(), choice.delays()) : 0;
    }

    private static List<CapeGeometry.Quad> rigidGeometry(CapeBook.Choice choice) {
        if (choice.kind() == CapeBook.Kind.MODEL) {
            return CapeGeometry.model(choice.modelJson(), 0, 1, choice.frameWidth(), choice.frameHeight(), false);
        }
        return FLAT;
    }

    private static void emitClothQuads(PoseStack.Pose pose, UUID id, CapeBook.Choice choice,
                                       boolean preview, float partial, int frame, CapeGeometry.QuadSink sink) {
        WaveCloth.Settings settings = ClientSettings.get().cloth;
        if (!preview) {
            rememberGravity(pose, id);
            ClothSim.markDrawn(id);
        }
        WaveCloth.State state;
        WaveCloth.ClassicPose classic = null;
        if (preview) {
            state = PREVIEW_CLOTH.get();
            PreviewCloth.pose(state, settings, System.nanoTime() / 1_000_000L);
        } else {
            state = ClothSim.state(id);
            if (!smoothing && settings.movement() == WaveCloth.Movement.CLASSIC) {
                PlayerFacts.Fact fact = PlayerFacts.byUuid(id);
                WaveCloth.Motion motion = fact == null ? WaveCloth.Motion.still() : ClothSim.motion(fact);
                classic = WaveCloth.classic(settings, motion, state);
            }
        }
        CapeGeometry.emitCloth(
                state,
                settings,
                classic == null ? null : classic.pitch(),
                classic == null ? null : classic.roll(),
                frame,
                choice.frames(),
                choice.vertical(),
                settings.mesh() == WaveCloth.Mesh.BLOCKY,
                preview ? 1f : partial,
                sink
        );
    }

    private static void draw(List<CapeGeometry.Quad> quads, PoseStack.Pose pose, VertexConsumer consumer,
                             int light, UUID id, CapeBook.Choice choice, boolean preview, int frame) {
        float scaleU = 1f, scaleV = 1f, offsetU = 0f, offsetV = 0f;
        // Rigid geometry uses UVs for one frame. Only the sampled part of the texture changes.
        if (choice.kind() != CapeBook.Kind.CLOTH && choice.frames() > 1) {
            float scale = 1f / choice.frames();
            float offset = frame * scale;
            if (choice.vertical()) {
                scaleV = scale;
                offsetV = offset;
            } else {
                scaleU = scale;
                offsetU = offset;
            }
        }
        for (int i = 0; i < quads.size(); i++) {
            McBridge.quad(consumer, pose, light, quads.get(i), offsetU, offsetV, scaleU, scaleV);
        }
        CapeBook.drawn(id, choice.texture(), preview, frame);
    }

    public static CapeBook.Choice resolve(UUID id, boolean local, Identifier vanillaCape) {
        return resolve(id, local, vanillaCape, CapeRenderPass.guiDepth > 0 || CapeBook.renderingPreview);
    }

    public static CapeBook.Choice resolve(UUID id, boolean local, Identifier vanillaCape, boolean preview) {
        if (local) {
            Minecraft client = Minecraft.getInstance();
            PlayerFacts.Fact fact = PlayerFacts.byUuid(id);
            // The synced customization byte starts at 0, so isModelPartShown(CAPE) is false
            // until the server applies client settings. Options are the local player's choice.
            boolean capeOn = client.options.isModelPartEnabled(PlayerModelPart.CAPE);
            if (!capeOn || (fact != null && fact.elytra())) {
                return CapeBook.none();
            }
            if (!preview && tryOn != null && client.player == tryOn.player()) return tryOn.choice();
//? if dev_catalog {
            /*if (LabyWear.showing()) {
                return LabyWear.choice();
            }
*///?}
            OwnerCape worn = OwnerCape.get();
            OwnerCape cape = preview && CapeBook.preview && CapeBook.draft != null ? CapeBook.draft : worn;
            TextureSlot slot = cape == worn ? LOCAL : PREVIEW;
            return CapeBook.local(cape, slot.sync(cape.png));
        }
        PlayerFacts.Fact fact = PlayerFacts.byUuid(id);
        if (fact != null && (fact.elytra() || !fact.capePart())) {
            return CapeBook.none();
        }
        return CapeBook.other(id, vanillaCape, true);
    }

    private static void rememberGravity(PoseStack.Pose pose, UUID id) {
        if (!ClientSettings.get().cloth.computeGravityVector() || id == null) {
            return;
        }
        Matrix4f matrix = pose.pose();
        // Project world down onto the model axes. The sim uses negative Y for down.
        float x = -matrix.m01(), y = matrix.m11(), z = -matrix.m21();
        float length = (float) Math.sqrt(x * x + y * y + z * z);
        if (length > 0f) ClothSim.gravity(id, x / length, y / length, z / length);
    }
}
