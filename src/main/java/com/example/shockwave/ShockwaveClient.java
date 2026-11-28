package com.example.shockwave;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryUtil;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;

/** Shader Visuals: toggleable visual modules with a menu (default key: Right Shift). */
public class ShockwaveClient implements ClientModInitializer {

    static final int   LIFETIME   = 24;
    static final float SPEED      = 0.35f;
    static final float THICKNESS  = 0.06f;
    static final int   SEGMENTS   = 64;
    static final int   RINGS      = 3;
    static final int   RING_DELAY = 3;
    static final int   TINT_ALPHA = 0x30;

    static float R = 0.4f, G = 0.9f, B = 1.0f; // theme colour, set from the menu

    static final Map<String, Integer> PRESETS = new LinkedHashMap<>();
    static {
        PRESETS.put("pink", 0xFF6EB4);   PRESETS.put("purple", 0xB060FF);
        PRESETS.put("blue", 0x4080FF);   PRESETS.put("cyan", 0x66E6FF);
        PRESETS.put("green", 0x50FF80);  PRESETS.put("gold", 0xFFD040);
        PRESETS.put("red", 0xFF4040);    PRESETS.put("white", 0xFFFFFF);
    }

    private static final String MOD_ID = "shockwave";

    private static class Wave {
        final Vec3 origin;
        int age;
        Wave(Vec3 origin, int age) { this.origin = origin; this.age = age; }
    }

    private final List<Wave> waves = new ArrayList<>();
    private boolean wasOnGround = true;
    private KeyMapping openKey;

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath(MOD_ID, "pipeline/shader_visuals"))
                    .withCull(false)
                    .build());

    private static final ByteBufferBuilder allocator = new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE);
    private static final Vector4f COLOR_MODULATOR = new Vector4f(1f, 1f, 1f, 1f);
    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();
    private MappableRingBuffer vertexBuffer;

    // ---------- colour ----------
    /** Select the colour of a module as the "current" R,G,B used by the draw helpers. */
    static void use(String id) {
        int c = Modules.color(id);
        R = ((c >> 16) & 0xFF) / 255f; G = ((c >> 8) & 0xFF) / 255f; B = (c & 0xFF) / 255f;
    }
    static int tintArgb() { return (TINT_ALPHA << 24) | Modules.color("tint"); }
    static float lt(float c) { return Math.min(1f, c * 0.4f + 0.6f); }

    // ---------- init ----------
    @Override
    public void onInitializeClient() {
        Modules.load();

        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        openKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.shockwave.open_menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.consumeClick()) client.setScreen(new ModulesScreen(null));

            LocalPlayer p = client.player;
            if (p == null || client.level == null) { waves.clear(); return; }

            boolean jumped = wasOnGround && !p.onGround() && p.getDeltaMovement().y > 0;
            if (jumped && Modules.on("shockwave")) {
                Vec3 feet = p.position();
                for (int i = 0; i < RINGS; i++) waves.add(new Wave(feet, -i * RING_DELAY));
            }
            if (jumped && Modules.on("stardust")) sparkle(client, p, 14);
            if (Modules.on("stardust") && p.tickCount % 2 == 0) sparkle(client, p, 1);
            if (Modules.on("petals") && p.tickCount % 3 == 0) petal(client, p);
            if (Modules.on("energy")) energy(client, p);
            wasOnGround = p.onGround();

            Iterator<Wave> it = waves.iterator();
            while (it.hasNext()) if (++it.next().age > LIFETIME) it.remove();
        });

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClientSide() && Modules.on("hitparticles")) {
                for (int i = 0; i < 10; i++) {
                    double r = 0.15;
                    world.addParticle(new DustParticleOptions(Modules.color("hitparticles"), 1.2f),
                            entity.getX(), entity.getY() + entity.getBbHeight() * 0.6, entity.getZ(),
                            (world.getRandom().nextDouble() - 0.5) * r * 4, world.getRandom().nextDouble() * r * 2,
                            (world.getRandom().nextDouble() - 0.5) * r * 4);
                }
            }
            return InteractionResult.PASS;
        });

        WorldRenderEvents.BEFORE_TRANSLUCENT.register(this::render);

        HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath(MOD_ID, "tint"),
                (g, tick) -> { if (Modules.on("tint")) g.fill(0, 0, g.guiWidth(), g.guiHeight(), tintArgb()); });

        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> close());
    }

    // ---------- particles ----------
    private static void sparkle(Minecraft client, LocalPlayer p, int n) {
        for (int i = 0; i < n; i++) {
            double x = p.getX() + (p.getRandom().nextDouble() - 0.5) * 1.2;
            double y = p.getY() + p.getRandom().nextDouble() * 2.0;
            double z = p.getZ() + (p.getRandom().nextDouble() - 0.5) * 1.2;
            client.level.addParticle(new DustParticleOptions(Modules.color("stardust"), 1.0f), x, y, z, 0, 0.02, 0);
        }
    }

    private static void petal(Minecraft client, LocalPlayer p) {
        double x = p.getX() + (p.getRandom().nextDouble() - 0.5) * 8;
        double z = p.getZ() + (p.getRandom().nextDouble() - 0.5) * 8;
        client.level.addParticle(ParticleTypes.CHERRY_LEAVES, x, p.getY() + 3 + p.getRandom().nextDouble() * 2, z, 0, 0, 0);
    }

    private static void energy(Minecraft client, LocalPlayer p) {
        double a = p.getRandom().nextDouble() * Math.PI * 2;
        client.level.addParticle(ParticleTypes.END_ROD,
                p.getX() + Math.cos(a) * 0.7, p.getY() + 0.1, p.getZ() + Math.sin(a) * 0.7, 0, 0.12, 0);
    }

    // ---------- world rendering ----------
    private void render(WorldRenderContext context) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return;

        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        PoseStack matrices = context.matrices();
        Vec3 cam = context.worldState().cameraRenderState.pos;
        boolean thirdPerson = !mc.options.getCameraType().isFirstPerson();
        float time = player.tickCount + partial;

        BufferBuilder buffer = new BufferBuilder(allocator, PIPELINE.getVertexFormatMode(), PIPELINE.getVertexFormat());
        boolean any = false;

        matrices.pushPose();
        matrices.translate(-cam.x, -cam.y, -cam.z);
        Matrix4fc m = matrices.last().pose();
        Vec3 pos = player.getPosition(partial);

        for (Wave w : waves) {
            if (w.age < 0) continue;
            use("shockwave");
            float t = w.age + partial;
            addRing(m, buffer, w.origin.x, w.origin.y + 0.05, w.origin.z, 0.5f + t * SPEED, THICKNESS, R, G, B,
                    Math.max(0f, 1f - t / LIFETIME));
            any = true;
        }

        if (thirdPerson) {
            double yaw = Math.toRadians(Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot));
            if (Modules.on("halo")) {
                use("halo");
                addRing(m, buffer, pos.x, pos.y + 2.25, pos.z, 0.3f, 0.03f,
                        Math.min(1f, R + 0.3f), Math.min(1f, G + 0.3f), Math.min(1f, B + 0.3f), 0.95f);
                any = true;
            }
            if (Modules.on("wings")) {
                use("wings");
                addWings(m, buffer, pos.x, pos.y + (player.isCrouching() ? 1.15 : 1.35), pos.z, yaw, time * 0.12f);
                any = true;
            }
            if (Modules.on("chinahat")) {
                use("chinahat");
                addCone(m, buffer, pos.x, pos.y + 1.95, pos.z, 0.5f, 0.32f);
                any = true;
            }
            if (Modules.on("shield")) {
                use("shield");
                float pulse = 0.3f + 0.12f * (float) Math.sin(time * 0.15);
                for (int k = -4; k <= 4; k++) {
                    double h = k * 0.25;
                    addRing(m, buffer, pos.x, pos.y + 0.9 + h, pos.z, (float) Math.sqrt(1.1 * 1.1 - h * h), 0.012f, R, G, B, pulse);
                }
                any = true;
            }
        }

        if (Modules.on("grid")) { use("grid"); addGrid(m, buffer, pos); any = true; }

        if (Modules.on("blockoverlay") && mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
            use("blockoverlay");
            addFace(m, buffer, bhr.getBlockPos(), bhr.getDirection());
            any = true;
        }

        if (Modules.on("reticle")) {
            Entity target = mc.crosshairPickEntity;
            if (target != null) {
                use("reticle");
                Vec3 tp = target.getPosition(partial);
                float rad = target.getBbWidth() * 0.9f + 0.2f + 0.05f * (float) Math.sin(time * 0.3);
                addRing(m, buffer, tp.x, tp.y + 0.05, tp.z, rad, 0.04f, R, G, B, 0.9f);
                addRing(m, buffer, tp.x, tp.y + 0.05, tp.z, rad + 0.25f, 0.02f, lt(R), lt(G), lt(B), 0.6f);
                any = true;
            }
        }
        matrices.popPose();

        if (!any) { MeshData empty = buffer.build(); if (empty != null) empty.close(); return; }
        draw(mc, buffer);
    }

    private static void v(Matrix4fc m, BufferBuilder b, double x, double y, double z, float r, float g, float bl, float a) {
        b.addVertex(m, (float) x, (float) y, (float) z).setColor(r, g, bl, a);
    }

    private static void addRing(Matrix4fc m, BufferBuilder b, double cx, double cy, double cz,
                                float r, float thick, float cr, float cg, float cb, float a) {
        float inner = Math.max(0f, r - thick), outer = r + thick;
        for (int i = 0; i < SEGMENTS; i++) {
            double a0 = Math.PI * 2 * i / SEGMENTS, a1 = Math.PI * 2 * (i + 1) / SEGMENTS;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            v(m, b, cx + c0 * inner, cy, cz + s0 * inner, cr, cg, cb, a);
            v(m, b, cx + c0 * outer, cy, cz + s0 * outer, cr, cg, cb, a);
            v(m, b, cx + c1 * outer, cy, cz + s1 * outer, cr, cg, cb, a);
            v(m, b, cx + c1 * inner, cy, cz + s1 * inner, cr, cg, cb, a);
        }
    }

    private static void addCone(Matrix4fc m, BufferBuilder b, double cx, double cy, double cz, float radius, float height) {
        int n = 24;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            v(m, b, cx + Math.cos(a0) * radius, cy, cz + Math.sin(a0) * radius, R, G, B, 0.85f);
            v(m, b, cx + Math.cos(a1) * radius, cy, cz + Math.sin(a1) * radius, R, G, B, 0.85f);
            v(m, b, cx, cy + height, cz, lt(R), lt(G), lt(B), 0.85f);
            v(m, b, cx, cy + height, cz, lt(R), lt(G), lt(B), 0.85f);
        }
    }

    private static void addWings(Matrix4fc m, BufferBuilder b, double px, double py, double pz, double yaw, float time) {
        double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        double bx = Math.sin(yaw),  bz = -Math.cos(yaw);
        double rootX = px + bx * 0.18, rootZ = pz + bz * 0.18;
        double flap = Math.sin(time) * 0.12;
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < 5; i++) {
                double ang = Math.toRadians(75 - i * 20) + flap;
                double len = 0.55 + i * 0.16 + (i == 0 ? 0.1 : 0);
                double out = Math.cos(ang) * len * side, up = Math.sin(ang) * len;
                double sweep = 0.10 + i * 0.05, w = 0.07;
                double tx = rootX + rx * out + bx * sweep, tz = rootZ + rz * out + bz * sweep, ty = py + up;
                v(m, b, rootX - bx * w, py, rootZ - bz * w, lt(R), lt(G), lt(B), 0.92f);
                v(m, b, rootX + bx * w, py, rootZ + bz * w, R, G, B, 0.92f);
                v(m, b, tx + bx * w * 0.6, ty, tz + bz * w * 0.6, R, G, B, 0.75f);
                v(m, b, tx - bx * w * 0.6, ty, tz - bz * w * 0.6, lt(R), lt(G), lt(B), 0.75f);
            }
        }
    }

    private static void addGrid(Matrix4fc m, BufferBuilder b, Vec3 pos) {
        int cx = (int) Math.floor(pos.x), cz = (int) Math.floor(pos.z);
        double y = pos.y + 0.02, hw = 0.015;
        int rad = 6;
        for (int i = -rad; i <= rad + 1; i++) {
            for (int j = -rad; j <= rad; j++) {
                // segment along Z at x = cx+i, from z = cz+j to cz+j+1
                gridQuad(m, b, pos, cx + i - hw, y, cz + j, cx + i + hw, y, cz + j + 1, rad);
                // segment along X at z = cz+i, from x = cx+j to cx+j+1
                gridQuad(m, b, pos, cx + j, y, cz + i - hw, cx + j + 1, y, cz + i + hw, rad);
            }
        }
    }

    private static void gridQuad(Matrix4fc m, BufferBuilder b, Vec3 pos, double x0, double y, double z0, double x1, double y1, double z1, int rad) {
        double dx = (x0 + x1) / 2 - pos.x, dz = (z0 + z1) / 2 - pos.z;
        float a = (float) Math.max(0, 1 - Math.sqrt(dx * dx + dz * dz) / rad) * 0.6f;
        if (a <= 0.01f) return;
        v(m, b, x0, y, z0, R, G, B, a);
        v(m, b, x1, y, z0, R, G, B, a);
        v(m, b, x1, y, z1, R, G, B, a);
        v(m, b, x0, y, z1, R, G, B, a);
    }

    private static void addFace(Matrix4fc m, BufferBuilder b, BlockPos bp, Direction d) {
        double e = 0.003, x = bp.getX(), y = bp.getY(), z = bp.getZ();
        float a = 0.28f;
        switch (d) {
            case UP, DOWN -> {
                double fy = d == Direction.UP ? y + 1 + e : y - e;
                v(m, b, x, fy, z, R, G, B, a); v(m, b, x + 1, fy, z, R, G, B, a);
                v(m, b, x + 1, fy, z + 1, R, G, B, a); v(m, b, x, fy, z + 1, R, G, B, a);
            }
            case NORTH, SOUTH -> {
                double fz = d == Direction.SOUTH ? z + 1 + e : z - e;
                v(m, b, x, y, fz, R, G, B, a); v(m, b, x + 1, y, fz, R, G, B, a);
                v(m, b, x + 1, y + 1, fz, R, G, B, a); v(m, b, x, y + 1, fz, R, G, B, a);
            }
            default -> {
                double fx = d == Direction.EAST ? x + 1 + e : x - e;
                v(m, b, fx, y, z, R, G, B, a); v(m, b, fx, y + 1, z, R, G, B, a);
                v(m, b, fx, y + 1, z + 1, R, G, B, a); v(m, b, fx, y, z + 1, R, G, B, a);
            }
        }
    }

    // ---------- drawing ----------
    private void draw(Minecraft client, BufferBuilder buffer) {
        MeshData mesh = buffer.buildOrThrow();
        MeshData.DrawState state = mesh.drawState();
        VertexFormat format = state.format();

        int size = state.vertexCount() * format.getVertexSize();
        if (vertexBuffer == null || vertexBuffer.size() < size) {
            if (vertexBuffer != null) vertexBuffer.close();
            vertexBuffer = new MappableRingBuffer(() -> MOD_ID + " buffer",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE, size);
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        try (GpuBuffer.MappedView view = encoder.mapBuffer(
                vertexBuffer.currentBuffer().slice(0, mesh.vertexBuffer().remaining()), false, true)) {
            MemoryUtil.memCopy(mesh.vertexBuffer(), view.data());
        }
        GpuBuffer vertices = vertexBuffer.currentBuffer();

        mesh.sortQuads(allocator, RenderSystem.getProjectionType().vertexSorting());
        GpuBuffer indices = PIPELINE.getVertexFormat().uploadImmediateIndexBuffer(mesh.indexBuffer());
        VertexFormat.IndexType indexType = mesh.drawState().indexType();

        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms()
                .writeTransform(RenderSystem.getModelViewMatrix(), COLOR_MODULATOR, MODEL_OFFSET, TEXTURE_MATRIX);

        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> MOD_ID + " pass",
                client.getMainRenderTarget().getColorTextureView(), OptionalInt.empty(),
                client.getMainRenderTarget().getDepthTextureView(), OptionalDouble.empty())) {
            pass.setPipeline(PIPELINE);
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DynamicTransforms", transforms);
            pass.setVertexBuffer(0, vertices);
            pass.setIndexBuffer(indices, indexType);
            pass.drawIndexed(0, 0, state.indexCount(), 1);
        }

        mesh.close();
        vertexBuffer.rotate();
    }

    private void close() {
        allocator.close();
        if (vertexBuffer != null) { vertexBuffer.close(); vertexBuffer = null; }
    }
}
