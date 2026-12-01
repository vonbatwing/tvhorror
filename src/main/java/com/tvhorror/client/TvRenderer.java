package com.tvhorror.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.tvhorror.block.TvBlock;
import com.tvhorror.block.TvBlockEntity;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import org.joml.Matrix4f;

/** Draws the video (or static) over the TV's glass. */
public class TvRenderer implements BlockEntityRenderer<TvBlockEntity> {
    // Screen rectangle in block-model pixels (see models/block/tv.json, element "screen_glass").
    private static final float X0 = 4.25f / 16f, X1 = 14f / 16f;
    private static final float Y0 = 2.5f / 16f, Y1 = 9.8f / 16f;
    private static final float Z = 1.56f / 16f;   // just in front of the glass

    public TvRenderer(BlockEntityRendererProvider.Context ctx) {}

    @Override
    public void render(TvBlockEntity tv, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        String source = tv.clientSource();
        if (source == null) return;                       // off or smashed: the model's own glass shows

        int texture = TvVideoManager.textureFor(tv.getBlockPos(), source);
        if (texture <= 0) texture = TvStatic.texture();   // no video / still loading

        pose.pushPose();
        // The block model is authored facing north; match the blockstate's y-rotation.
        Direction facing = tv.getBlockState().getValue(TvBlock.FACING);
        pose.translate(0.5, 0, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-(facing.toYRot() + 180f)));
        pose.translate(-0.5, 0, -0.5);
        Matrix4f m = pose.last().pose();

        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture);
        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        // Seen from the front, the screen's left edge is the high-X side.
        b.vertex(m, X1, Y1, Z).uv(0, 0).color(255, 255, 255, 255).endVertex();
        b.vertex(m, X1, Y0, Z).uv(0, 1).color(255, 255, 255, 255).endVertex();
        b.vertex(m, X0, Y0, Z).uv(1, 1).color(255, 255, 255, 255).endVertex();
        b.vertex(m, X0, Y1, Z).uv(1, 0).color(255, 255, 255, 255).endVertex();
        BufferUploader.drawWithShader(b.end());
        RenderSystem.enableCull();
        pose.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen(TvBlockEntity tv) {
        return true;
    }
}
