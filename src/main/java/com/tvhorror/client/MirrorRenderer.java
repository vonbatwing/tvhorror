package com.tvhorror.client;

import com.mojang.blaze3d.platform.GlStateManager;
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
import org.lwjgl.opengl.GL11;

/**
 * A real(ish) mirror. The reflection is drawn into the glass using the stencil buffer:
 *  1. mark the visible part of the glass in the stencil buffer,
 *  2. reset depth there to "far away", so the wall behind the mirror doesn't hide the reflection,
 *  3. draw the room in front of the mirror (blocks + entities) mirrored behind the glass,
 *  4. put the depth back to the glass surface.
 * Entities include you, other players and mobs - and, while it's haunting someone, the creature
 * standing behind them, which exists only in the reflection.
 */
public class MirrorRenderer implements BlockEntityRenderer<MirrorBlockEntity> {
    private static final ResourceLocation CRACKS = new ResourceLocation(TvHorror.MODID, "textures/block/mirror_cracks_overlay.png");
    private static final double MAX_VIEW_DISTANCE = 28;
    private static final int MAX_BLOCKS = 400;
    private static MultiBufferSource.BufferSource reflectionBuffers;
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
        if (level == null || mc.player == null || !MirrorStencil.available()) return;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Vec3 n = mirror.normal();
        Vec3 c = mirror.glassCenter();
        if (cam.subtract(c).dot(n) < 0.05 || cam.distanceTo(c) > MAX_VIEW_DISTANCE) return;   // behind it / too far

        BlockPos bp = mirror.getBlockPos();
        Direction facing = mirror.facing();
        Vec3[] glass = glassCorners(mirror, -0.005);
        rendering = true;
        try {
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            RenderSystem.stencilMask(0xFF);
            RenderSystem.clearStencil(0);
            RenderSystem.clear(GL11.GL_STENCIL_BUFFER_BIT, Minecraft.ON_OSX);

            // 1. mark the visible glass
            RenderSystem.stencilFunc(GL11.GL_ALWAYS, 1, 0xFF);
            RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
            RenderSystem.colorMask(false, false, false, false);
            RenderSystem.depthMask(false);
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            quad(pose, bp, glass, 0, 0, 0, 0);

            // 2. push the depth there out to the far plane
            RenderSystem.stencilFunc(GL11.GL_EQUAL, 1, 0xFF);
            RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
            RenderSystem.depthMask(true);
            RenderSystem.depthFunc(GL11.GL_ALWAYS);
            GL11.glDepthRange(1.0, 1.0);
            quad(pose, bp, glass, 0, 0, 0, 0);
            GL11.glDepthRange(0.0, 1.0);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.colorMask(true, true, true, true);

            // a dark, dim backdrop for whatever isn't reflected
            Vec3[] far = new Vec3[4];
            for (int i = 0; i < 4; i++) far[i] = reflect(glass[i].add(n.scale(-0.0)), mirror).add(n.scale(-10)).add((glass[i].subtract(c)).scale(6));
            quad(pose, bp, far, 22, 22, 26, 255);

            // 3. the mirrored room
            if (reflectionBuffers == null) reflectionBuffers = MultiBufferSource.immediate(new BufferBuilder(1 << 16));
            renderBlocks(mirror, level, pose, bp, facing);
            renderEntities(mirror, level, pose, bp, pt, mc);
            reflectionBuffers.endBatch();

            // silvering and age on top
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthFunc(GL11.GL_ALWAYS);
            RenderSystem.depthMask(false);
            quad(pose, bp, glass, 170, 180, 185, 38);
            if (mirror.cracked()) texturedQuad(pose, bp, glass, CRACKS);
            RenderSystem.depthMask(true);

            // 4. depth back to the glass surface
            RenderSystem.colorMask(false, false, false, false);
            quad(pose, bp, glass, 0, 0, 0, 0);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableBlend();
        } finally {
            RenderSystem.stencilFunc(GL11.GL_ALWAYS, 0, 0xFF);
            RenderSystem.stencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            GL11.glDepthRange(0.0, 1.0);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(true, true, true, true);
            rendering = false;
        }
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
