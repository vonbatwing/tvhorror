package com.tvhorror.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.tvhorror.ModRegistry;
import com.tvhorror.TvHorror;
import com.tvhorror.block.MirrorBlock;
import com.tvhorror.block.MirrorBlockEntity;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.model.data.ModelData;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

/**
 * A working mirror. Every frame, the room in front of the glass (blocks and entities) is drawn mirrored
 * behind the glass into an off-screen picture, from the real camera. That picture is then painted onto
 * the glass, each point sampling its own screen position, so the reflection lines up with the
 * perspective. You, other players and mobs show up in it, and so does the creature while it haunts
 * someone, although it only exists in the reflection.
 */
public class MirrorRenderer implements BlockEntityRenderer<MirrorBlockEntity> {
    private static final ResourceLocation CRACKS = new ResourceLocation(TvHorror.MODID, "textures/block/mirror_cracks_overlay.png");
    private static final double MAX_VIEW_DISTANCE = 28;
    private static final int MAX_BLOCKS = 400;
    private static MultiBufferSource.BufferSource reflectionBuffers;
    private static TextureTarget offscreen;
    private static ScreenEntity ghost;
    private static boolean rendering;

    public MirrorRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public boolean shouldRenderOffScreen(MirrorBlockEntity be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 48;
    }

    @Override
    public void render(MirrorBlockEntity mirror, float pt, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        if (rendering) return;                                 // never reflect a mirror inside a mirror
        Minecraft mc = Minecraft.getInstance();
        Level level = mirror.getLevel();
        if (level == null || mc.player == null) return;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 n = mirror.normal();
        Vec3 c = mirror.glassCenter();
        if (cam.subtract(c).dot(n) < 0.05 || cam.distanceTo(c) > MAX_VIEW_DISTANCE) return;   // behind it / too far

        BlockPos bp = mirror.getBlockPos();
        Direction facing = mirror.facing();
        RenderTarget main = mc.getMainRenderTarget();
        rendering = true;
        try {
            // 1. draw the mirrored room into an off-screen picture, from exactly where the camera is
            TextureTarget target = target(main.width, main.height);
            target.setClearColor(0.06f, 0.06f, 0.075f, 1f);
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
            if (reflectionBuffers == null) reflectionBuffers = MultiBufferSource.immediate(new BufferBuilder(1 << 16));
            renderBlocks(mirror, level, pose, bp, facing);
            renderEntities(mirror, level, pose, bp, pt, mc);
            reflectionBuffers.endBatch();
            main.bindWrite(true);

            // 2. paint that picture onto the glass, sampling it at each point's own screen position
            Vec3[] glass = glassCorners(mirror, 0.004);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            drawReflection(pose, bp, glass, target.getColorTextureId());

            // 3. a little silvering and age on top
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            Vec3[] film = glassCorners(mirror, 0.006);
            quad(pose, bp, film, 175, 185, 190, 34);
            if (mirror.cracked()) texturedQuad(pose, bp, glassCorners(mirror, 0.008), CRACKS);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        } catch (Throwable t) {
            main.bindWrite(true);
        } finally {
            rendering = false;
        }
    }

    private static TextureTarget target(int w, int h) {
        if (offscreen == null) {
            offscreen = new TextureTarget(w, h, true, Minecraft.ON_OSX);
        } else if (offscreen.width != w || offscreen.height != h) {
            offscreen.resize(w, h, Minecraft.ON_OSX);
        }
        return offscreen;
    }

    /** The glass as a fine grid; each vertex samples the off-screen picture at its own screen position. */
    private static void drawReflection(PoseStack pose, BlockPos bp, Vec3[] g, int texture) {
        Matrix4f model = pose.last().pose();
        Matrix4f mvp = new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix()).mul(model);
        int nx = 8, ny = 16;
        float[][] px = new float[(nx + 1) * (ny + 1)][];
        Vector4f v = new Vector4f();
        for (int j = 0; j <= ny; j++) {
            for (int i = 0; i <= nx; i++) {
                double a = i / (double) nx, b = j / (double) ny;
                Vec3 bottom = g[0].lerp(g[1], a), top = g[3].lerp(g[2], a);
                Vec3 p = bottom.lerp(top, b);
                float x = (float) (p.x - bp.getX()), y = (float) (p.y - bp.getY()), z = (float) (p.z - bp.getZ());
                v.set(x, y, z, 1f);
                mvp.transform(v);
                float u = 0, w = 0;
                boolean ok = v.w > 1e-4f;
                if (ok) { u = (v.x / v.w) * 0.5f + 0.5f; w = (v.y / v.w) * 0.5f + 0.5f; }
                px[j * (nx + 1) + i] = new float[]{x, y, z, u, w, ok ? 1 : 0};
            }
        }
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.disableCull();
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx; i++) {
                float[][] q = {px[j * (nx + 1) + i], px[j * (nx + 1) + i + 1], px[(j + 1) * (nx + 1) + i + 1], px[(j + 1) * (nx + 1) + i]};
                if (q[0][5] == 0 || q[1][5] == 0 || q[2][5] == 0 || q[3][5] == 0) continue;   // behind the camera
                for (float[] k : q) buf.vertex(model, k[0], k[1], k[2]).uv(k[3], k[4]).endVertex();
            }
        }
        BufferUploader.drawWithShader(buf.end());
        RenderSystem.enableCull();
    }

    // ------------------------------------------------------------------ reflection maths
    private static Vec3 reflect(Vec3 p, MirrorBlockEntity m) {
        Vec3 n = m.normal();
        Vec3 c = m.glassCenter();
        double d = p.subtract(c).dot(n);
        return p.subtract(n.scale(2 * d));
    }

    private static float reflectYaw(float yaw, Vec3 n) {
        double r = Math.toRadians(yaw);
        Vec3 d = new Vec3(-Math.sin(r), 0, Math.cos(r));
        Vec3 dr = d.subtract(n.scale(2 * d.dot(n)));
        return (float) Math.toDegrees(Math.atan2(-dr.x, dr.z));
    }

    private static Vec3[] glassCorners(MirrorBlockEntity m, double out) {
        double z = MirrorBlockEntity.GLASS_Z - out * 16;
        return new Vec3[]{
                m.modelPoint(MirrorBlockEntity.GLASS_X0, MirrorBlockEntity.GLASS_Y0, z),
                m.modelPoint(MirrorBlockEntity.GLASS_X1, MirrorBlockEntity.GLASS_Y0, z),
                m.modelPoint(MirrorBlockEntity.GLASS_X1, MirrorBlockEntity.GLASS_Y1, z),
                m.modelPoint(MirrorBlockEntity.GLASS_X0, MirrorBlockEntity.GLASS_Y1, z)};
    }

    // ------------------------------------------------------------------ the room, mirrored
    private static void renderBlocks(MirrorBlockEntity m, Level level, PoseStack pose, BlockPos bp, Direction facing) {
        BlockRenderDispatcher blocks = Minecraft.getInstance().getBlockRenderer();
        Direction side = facing.getClockWise();
        int count = 0;
        for (int d = 0; d <= 7 && count < MAX_BLOCKS; d++) {
            for (int s = -5; s <= 5; s++) {
                for (int y = -1; y <= 4; y++) {
                    BlockPos p = bp.relative(facing, d).relative(side, s).above(y);
                    if (p.equals(bp) || p.equals(bp.above())) continue;
                    BlockState state = level.getBlockState(p);
                    if (state.isAir() || state.getRenderShape() != RenderShape.MODEL || state.getBlock() instanceof MirrorBlock) continue;
                    Vec3 centre = Vec3.atCenterOf(p);
                    if (centre.subtract(m.glassCenter()).dot(m.normal()) < 0) continue;   // behind the glass
                    Vec3 rc = reflect(centre, m);
                    int light = LevelRenderer.getLightColor(level, state.canOcclude() ? p.relative(facing.getOpposite()) : p);
                    pose.pushPose();
                    pose.translate(rc.x - 0.5 - bp.getX(), rc.y - 0.5 - bp.getY(), rc.z - 0.5 - bp.getZ());
                    blocks.renderSingleBlock(state, pose, reflectionBuffers, light, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
                    pose.popPose();
                    if (++count >= MAX_BLOCKS) break;
                }
                if (count >= MAX_BLOCKS) break;
            }
        }
    }

    private static void renderEntities(MirrorBlockEntity m, Level level, PoseStack pose, BlockPos bp, float pt, Minecraft mc) {
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        Vec3 n = m.normal();
        Vec3 c = m.glassCenter();
        AABB area = new AABB(c, c).inflate(9, 4, 9).move(n.scale(8));
        boolean shadows = mc.options.entityShadows().get();
        dispatcher.setRenderShadow(false);
        try {
            for (Entity e : level.getEntities((Entity) null, area)) {
                Vec3 pos = e.getPosition(pt);
                if (pos.subtract(c).dot(n) < 0.05) continue;
                drawReflected(e, pos, m, pose, bp, pt, dispatcher, level);
            }
            if (m.ghostVisible()) {
                if (ghost == null || ghost.level() != level) ghost = ModRegistry.SCREEN_ENTITY.get().create(level);
                if (ghost != null) {
                    Vec3 g = m.ghost();
                    ghost.setPos(g.x, g.y, g.z);
                    ghost.xo = g.x; ghost.yo = g.y; ghost.zo = g.z;
                    ghost.setYRot(m.ghostYaw()); ghost.yRotO = m.ghostYaw();
                    ghost.yBodyRot = ghost.yBodyRotO = m.ghostYaw();
                    ghost.yHeadRot = ghost.yHeadRotO = m.ghostYaw();
                    ghost.tickCount = (int) level.getGameTime();
                    drawReflected(ghost, g, m, pose, bp, pt, dispatcher, level);
                }
            }
        } finally {
            dispatcher.setRenderShadow(shadows);
        }
    }

    private static void drawReflected(Entity e, Vec3 pos, MirrorBlockEntity m, PoseStack pose, BlockPos bp, float pt,
                                      EntityRenderDispatcher dispatcher, Level level) {
        Vec3 n = m.normal();
        Vec3 r = reflect(pos, m);
        // temporarily turn it to face the way its reflection would
        float yRot = e.getYRot(), yRotO = e.yRotO;
        float body = 0, bodyO = 0, head = 0, headO = 0;
        LivingEntity living = e instanceof LivingEntity l ? l : null;
        e.setYRot(reflectYaw(yRot, n));
        e.yRotO = reflectYaw(yRotO, n);
        if (living != null) {
            body = living.yBodyRot; bodyO = living.yBodyRotO; head = living.yHeadRot; headO = living.yHeadRotO;
            living.yBodyRot = reflectYaw(body, n); living.yBodyRotO = reflectYaw(bodyO, n);
            living.yHeadRot = reflectYaw(head, n); living.yHeadRotO = reflectYaw(headO, n);
        }
        try {
            int light = LevelRenderer.getLightColor(level, BlockPos.containing(pos.x, pos.y + 0.5, pos.z));
            dispatcher.render(e, r.x - bp.getX(), r.y - bp.getY(), r.z - bp.getZ(),
                    Mth.lerp(pt, e.yRotO, e.getYRot()), pt, pose, reflectionBuffers, light);
        } catch (Throwable ignored) {
            // a mod entity that doesn't like being drawn twice: just leave it out of the reflection
        } finally {
            e.setYRot(yRot);
            e.yRotO = yRotO;
            if (living != null) {
                living.yBodyRot = body; living.yBodyRotO = bodyO;
                living.yHeadRot = head; living.yHeadRotO = headO;
            }
        }
    }

    // ------------------------------------------------------------------ immediate-mode quads
    private static void quad(PoseStack pose, BlockPos bp, Vec3[] v, int r, int g, int b, int a) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.disableCull();
        Matrix4f m = pose.last().pose();
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (Vec3 p : v) {
            buf.vertex(m, (float) (p.x - bp.getX()), (float) (p.y - bp.getY()), (float) (p.z - bp.getZ())).color(r, g, b, a).endVertex();
        }
        BufferUploader.drawWithShader(buf.end());
        RenderSystem.enableCull();
    }

    private static void texturedQuad(PoseStack pose, BlockPos bp, Vec3[] v, ResourceLocation tex) {
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, tex);
        RenderSystem.disableCull();
        Matrix4f m = pose.last().pose();
        float[][] uv = {{1, 1}, {0, 1}, {0, 0}, {1, 0}};
        BufferBuilder buf = Tesselator.getInstance().getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        for (int i = 0; i < 4; i++) {
            Vec3 p = v[i];
            buf.vertex(m, (float) (p.x - bp.getX()), (float) (p.y - bp.getY()), (float) (p.z - bp.getZ())).uv(uv[i][0], uv[i][1]).endVertex();
        }
        BufferUploader.drawWithShader(buf.end());
        RenderSystem.enableCull();
    }
}
