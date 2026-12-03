package com.tvhorror.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.tvhorror.TvHorror;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Client-side horror effects:
 *  - the sky turns flat grey while the creature is in the world,
 *  - a black fog and a VHS filter close in while it's crawling out, leaping, grabbing or hunting,
 *  - a jumpscare when it catches you, and your camera locked onto it,
 *  - the slow forced turn-round when a TV appears behind you.
 */
@Mod.EventBusSubscriber(modid = TvHorror.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HorrorEffects {
    private HorrorEffects() {}

    private static final ResourceLocation CREATURE_TEX = new ResourceLocation(TvHorror.MODID, "textures/entity/screen_entity.png");
    private static final ResourceLocation CREATURE_GLOW = new ResourceLocation(TvHorror.MODID, "textures/entity/screen_entity_glowmask.png");
    private static final int FACE_U = 256, FACE_V = 0, FACE_W = 96, FACE_H = 92, TEX = 512;
    private static final int JUMPSCARE_TICKS = 32, FLASH_TICKS = 10;

    private static float intensity, prevIntensity;   // fog + VHS
    private static float sky, prevSky;               // grey sky
    private static int jumpscare, flash;
    private static int grabberId = -1;
    private static int clientTicks;

    // forced camera: turning round to face something, then held on it
    @Nullable private static Vec3 cutsceneTarget;
    private static int cutsceneStart, cutsceneTurn;
    private static float cutsceneYaw0, cutscenePitch0;
    @Nullable private static Vec3 grabLook;
    private static int grabLookUntil;

    // ------------------------------------------------------------------ state
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        clientTicks++;
        prevIntensity = intensity;
        prevSky = sky;
        if (player == null || mc.level == null) {
            intensity = prevIntensity = sky = prevSky = 0;
            jumpscare = flash = 0;
            grabberId = -1;
            cutsceneTarget = grabLook = null;
            return;
        }
        boolean menace = false, present = false;
        int grabber = -1;
        ScreenEntity grabbing = null;
        for (ScreenEntity e : mc.level.getEntitiesOfClass(ScreenEntity.class, player.getBoundingBox().inflate(160))) {
            present = true;
            if (e.distanceToSqr(player) < 48 * 48 && e.isMenacing()) menace = true;
            if (e.grabTargetId() == player.getId()) { grabber = e.getId(); grabbing = e; }
        }
        boolean cutscene = cutsceneTarget != null;
        float target = grabber != -1 ? 1f : (menace || cutscene) ? 0.75f : 0f;
        intensity += (target - intensity) * (target > intensity ? 0.06f : 0.02f);
        if (intensity < 0.005f) intensity = 0;
        float skyTarget = present || cutscene ? 1f : 0f;
        sky += (skyTarget - sky) * 0.03f;
        if (sky < 0.005f) sky = 0;

        if (grabber != -1 && grabberId == -1 && grabbing != null) {
            if (grabbing.getPhase() == ScreenEntity.Phase.DEVOUR) startJumpscare(mc);
            else startFlash(mc);
        }
        grabberId = grabber;
        if (jumpscare > 0) jumpscare--;
        if (flash > 0) flash--;

        if (cutsceneTarget != null && clientTicks - cutsceneStart > cutsceneTurn + 60) cutsceneTarget = null;
        if (grabLook != null && clientTicks > grabLookUntil) grabLook = null;
    }

    private static void startJumpscare(Minecraft mc) {
        jumpscare = JUMPSCARE_TICKS;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WARDEN_ROAR, 1.25f, 1.0f));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.GHAST_HURT, 0.55f, 1.0f));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.GLASS_BREAK, 0.5f, 1.0f));
    }

    private static void startFlash(Minecraft mc) {
        flash = FLASH_TICKS;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.GHAST_HURT, 0.5f, 1.0f));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.GLASS_BREAK, 0.6f, 1.0f));
    }

    public static void startCutscene(Vec3 lookAt, int ticks) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        cutsceneTarget = lookAt;
        cutsceneTurn = Math.max(1, ticks);
        cutsceneStart = clientTicks;
        cutsceneYaw0 = p.getYRot();
        cutscenePitch0 = p.getXRot();
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.5f, 0.8f));
    }

    public static void startGrabLook(Vec3 lookAt, int ticks) {
        grabLook = lookAt;
        grabLookUntil = clientTicks + ticks;
        cutsceneTarget = null;
    }

    public static void endGrabLook() {
        grabLook = null;
    }

    private static float level(double partialTick) {
        return Mth.lerp((float) partialTick, prevIntensity, intensity);
    }

    private static float skyLevel(double partialTick) {
        return Mth.lerp((float) partialTick, prevSky, sky);
    }

    // ------------------------------------------------------------------ grey sky
    @SubscribeEvent
    public static void onRenderStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        float k = skyLevel(event.getPartialTick());
        if (k <= 0.01f) return;
        // paint a flat grey over the sky; terrain is drawn afterwards so it stays in front
        Matrix4f oldProj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting oldSort = RenderSystem.getVertexSorting();
        RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorting.ORTHOGRAPHIC_Z);
        PoseStack mv = RenderSystem.getModelViewStack();
        mv.pushPose();
        mv.setIdentity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        int a = (int) (235 * k), c = 118;
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        b.vertex(-1, -1, 0).color(c, c, c + 4, a).endVertex();
        b.vertex(1, -1, 0).color(c, c, c + 4, a).endVertex();
        b.vertex(1, 1, 0).color(c + 14, c + 14, c + 18, a).endVertex();
        b.vertex(-1, 1, 0).color(c + 14, c + 14, c + 18, a).endVertex();
        BufferUploader.drawWithShader(b.end());
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        mv.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(oldProj, oldSort);
    }

    // ------------------------------------------------------------------ fog
    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog event) {
        float k = level(event.getPartialTick());
        if (k <= 0.01f) return;
        float kk = (float) Math.sqrt(k);
        float far = Mth.lerp(kk, event.getFarPlaneDistance(), 12f);
        event.setNearPlaneDistance(Mth.lerp(kk, event.getNearPlaneDistance(), 0f));
        event.setFarPlaneDistance(Math.min(event.getFarPlaneDistance(), far));
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        float s = skyLevel(event.getPartialTick()) * 0.85f;
        float k = Math.min(1f, level(event.getPartialTick()) * 1.2f);
        if (s <= 0.01f && k <= 0.01f) return;
        float r = Mth.lerp(s, event.getRed(), 0.46f), g = Mth.lerp(s, event.getGreen(), 0.46f), b = Mth.lerp(s, event.getBlue(), 0.48f);
        event.setRed(Mth.lerp(k, r, 0.01f));
        event.setGreen(Mth.lerp(k, g, 0.01f));
        event.setBlue(Mth.lerp(k, b, 0.015f));
    }

    // ------------------------------------------------------------------ forced camera
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        float pt = (float) event.getPartialTick();
        float t = clientTicks + pt;
        Vec3 eye = event.getCamera().getPosition();

        // 1) being eaten: you stare into its face
        if (grabberId != -1 && mc.level.getEntity(grabberId) instanceof ScreenEntity creature
                && creature.getPhase() == ScreenEntity.Phase.DEVOUR) {
            Vec3 face = creature.getPosition(pt).add(0, 3.45, 0)
                    .add(Vec3.directionFromRotation(0, creature.yBodyRot).scale(0.35));
            lookAt(event, eye, face, Mth.sin(t * 1.7f) * 1.5f, Mth.cos(t * 2.3f) * 1.5f, Mth.sin(t * 0.9f) * 6f);
            return;
        }
        // 2) being dragged through glass: you're held looking at it
        if (grabLook != null) {
            lookAt(event, eye, grabLook, Mth.sin(t * 2.1f) * 2.5f, Mth.cos(t * 2.7f) * 2.5f, Mth.sin(t * 1.3f) * 8f);
            return;
        }
        // 3) something behind you: you slowly turn round to face it
        if (cutsceneTarget != null) {
            Vec3 d = cutsceneTarget.subtract(eye);
            float yaw = (float) (Mth.atan2(d.z, d.x) * (180.0 / Math.PI)) - 90f;
            float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * (180.0 / Math.PI));
            float p = Mth.clamp((t - cutsceneStart) / cutsceneTurn, 0f, 1f);
            float e = p * p * (3 - 2 * p);   // ease in/out
            float y = cutsceneYaw0 + Mth.wrapDegrees(yaw - cutsceneYaw0) * e;
            float x = Mth.lerp(e, cutscenePitch0, pitch);
            event.setYaw(y);
            event.setPitch(x);
            event.setRoll(Mth.sin(t * 0.6f) * 2f * e);
            if (p >= 1f && mc.player != null) {        // leave the player actually facing it
                mc.player.setYRot(yaw);
                mc.player.setXRot(pitch);
            }
        }
    }

    private static void lookAt(ViewportEvent.ComputeCameraAngles event, Vec3 eye, Vec3 target, float jy, float jp, float roll) {
        Vec3 d = target.subtract(eye);
        float yaw = (float) (Mth.atan2(d.z, d.x) * (180.0 / Math.PI)) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * (180.0 / Math.PI));
        event.setYaw(yaw + jy);
        event.setPitch(pitch + jp);
        event.setRoll(roll);
    }

    // ------------------------------------------------------------------ HUD overlay (registered in ClientSetup)
    public static void renderOverlay(GuiGraphics g, float partialTick, int w, int h) {
        float k = level(partialTick);
        if (k > 0.02f) drawVhs(g, w, h, k);
        if (flash > 0) {
            float f = (flash - partialTick) / FLASH_TICKS;
            g.fill(0, 0, w, h, argb((int) (200 * Mth.clamp(f, 0, 1)), 150, 0, 0));
        }
        if (jumpscare > 0) drawJumpscare(g, w, h, partialTick);
    }

    private static int argb(int a, int r, int gr, int b) {
        return (Mth.clamp(a, 0, 255) << 24) | (r << 16) | (gr << 8) | b;
    }

    private static void drawVhs(GuiGraphics g, int w, int h, float k) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        RandomSource r = RandomSource.create(now / 45);

        g.fillGradient(0, 0, w, h / 3, argb((int) (170 * k), 0, 0, 0), 0);
        g.fillGradient(0, h - h / 3, w, h, 0, argb((int) (190 * k), 0, 0, 0));
        int strips = 14;
        for (int i = 0; i < strips; i++) {
            int a = (int) (k * 130 * (1f - i / (float) strips));
            int x = i * (w / 50 + 1);
            g.fill(x, 0, x + w / 50 + 1, h, argb(a / 3, 0, 0, 0));
            g.fill(w - x - (w / 50 + 1), 0, w - x, h, argb(a / 3, 0, 0, 0));
        }
        g.fill(0, 0, w, h, argb((int) (22 * k), 30, 10, 45));
        g.fill(0, 0, 3, h, argb((int) (70 * k), 255, 0, 40));
        g.fill(w - 3, 0, w, h, argb((int) (70 * k), 0, 220, 255));

        int lineA = (int) (55 * k);
        for (int y = 0; y < h; y += 3) g.fill(0, y, w, y + 1, argb(lineA, 0, 0, 0));

        int specks = (int) (420 * k);
        for (int i = 0; i < specks; i++) {
            int x = r.nextInt(w), y = r.nextInt(h), len = 1 + r.nextInt(4), c = 140 + r.nextInt(115);
            g.fill(x, y, x + len, y + 1, argb((int) (150 * k), c, c, c));
        }

        int by = (int) ((now / 14) % (h + 80)) - 40;
        int bh = 4 + r.nextInt(6);
        g.fill(0, by, w, by + bh, argb((int) (70 * k), 230, 230, 230));
        for (int i = 0; i < 10; i++) {
            int y = by - 12 + r.nextInt(30), x = r.nextInt(w), len = 20 + r.nextInt(w / 3);
            g.fill(x, y, Math.min(w, x + len), y + 1, argb((int) (140 * k), 255, 255, 255));
        }
        if (r.nextFloat() < 0.12f * k) {
            int y = r.nextInt(h);
            g.fill(0, y, w, y + 2 + r.nextInt(10), argb((int) (230 * k), 0, 0, 0));
        }

        if (k > 0.3f) {
            Font font = mc.font;
            int a = (int) (255 * Math.min(1f, (k - 0.3f) * 2f));
            int white = argb(a, 240, 240, 240);
            boolean blink = (now / 600) % 2 == 0;
            g.drawString(font, "PLAY  >", 16, 14, white, true);
            g.drawString(font, "SP", w - 30, 14, white, true);
            if (blink) g.drawString(font, "TRACKING", w / 2 - font.width("TRACKING") / 2, h - 40, white, true);
            g.drawString(font, "AM 3:33", 16, h - 34, white, true);
            g.drawString(font, "DEC. 03 1996", 16, h - 22, white, true);
        }
    }

    private static void drawJumpscare(GuiGraphics g, int w, int h, float partialTick) {
        float p = Mth.clamp((JUMPSCARE_TICKS - jumpscare + partialTick) / JUMPSCARE_TICKS, 0f, 1f);
        RandomSource r = RandomSource.create(System.currentTimeMillis() / 30);
        g.fill(0, 0, w, h, 0xFF000000);
        int size = (int) (Math.min(w, h) * (1.15f + 0.45f * p));
        int fw = size * FACE_W / FACE_H;
        int x = (w - fw) / 2 + r.nextInt(25) - 12;
        int y = (h - size) / 2 + r.nextInt(25) - 12 + (int) (size * 0.08f);
        boolean flicker = r.nextFloat() < 0.35f;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, flicker ? 0.45f : 0.9f, flicker ? 0.45f : 0.9f, 1f);
        g.blit(CREATURE_TEX, x, y, fw, size, FACE_U, FACE_V, FACE_W, FACE_H, TEX, TEX);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        g.blit(CREATURE_GLOW, x, y, fw, size, FACE_U, FACE_V, FACE_W, FACE_H, TEX, TEX);
        RenderSystem.disableBlend();
        g.fill(0, 0, w, h, argb((int) (110 * (1f - p)), 170, 0, 0));
        for (int i = 0; i < 900; i++) {
            int sx = r.nextInt(w), sy = r.nextInt(h), c = r.nextInt(255);
            g.fill(sx, sy, sx + 2, sy + 1, argb(120, c, c, c));
        }
        for (int yy = 0; yy < h; yy += 2) g.fill(0, yy, w, yy + 1, argb(70, 0, 0, 0));
    }
}
