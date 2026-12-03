package com.tvhorror.client;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.tvhorror.TvHorror;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side horror effects:
 *  - a black fog that closes in while the creature is crawling out, leaping, eating someone or hunting,
 *  - a VHS filter (scanlines, noise, tracking bands, "PLAY" text) with the same trigger,
 *  - a full-screen jumpscare when it catches *you*, and your camera locked onto its face while it eats you.
 */
@Mod.EventBusSubscriber(modid = TvHorror.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HorrorEffects {
    private HorrorEffects() {}

    private static final ResourceLocation CREATURE_TEX = new ResourceLocation(TvHorror.MODID, "textures/entity/screen_entity.png");
    private static final ResourceLocation CREATURE_GLOW = new ResourceLocation(TvHorror.MODID, "textures/entity/screen_entity_glowmask.png");
    // The face on the creature's texture (front of its head)
    private static final int FACE_U = 256, FACE_V = 0, FACE_W = 96, FACE_H = 92, TEX = 512;
    private static final int JUMPSCARE_TICKS = 32;

    private static float intensity, prevIntensity;
    private static int jumpscare;
    private static int grabberId = -1;

    // ------------------------------------------------------------------ state (ClientSetup calls this every tick)
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        prevIntensity = intensity;
        if (player == null || mc.level == null) {
            intensity = prevIntensity = 0;
            jumpscare = 0;
            grabberId = -1;
            return;
        }
        boolean menace = false;
        int grabber = -1;
        for (ScreenEntity e : mc.level.getEntitiesOfClass(ScreenEntity.class, player.getBoundingBox().inflate(48))) {
            if (e.isMenacing()) menace = true;
            if (e.grabTargetId() == player.getId()) grabber = e.getId();
        }
        float target = grabber != -1 ? 1f : menace ? 0.75f : 0f;
        intensity += (target - intensity) * (target > intensity ? 0.06f : 0.02f);
        if (intensity < 0.005f) intensity = 0;

        if (grabber != -1 && grabberId == -1) startJumpscare(mc);
        grabberId = grabber;
        if (jumpscare > 0) jumpscare--;
    }

    private static void startJumpscare(Minecraft mc) {
        jumpscare = JUMPSCARE_TICKS;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WARDEN_ROAR, 1.25f, 1.0f));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.GHAST_HURT, 0.55f, 1.0f));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.GLASS_BREAK, 0.5f, 1.0f));
    }

    private static float level(double partialTick) {
        return Mth.lerp((float) partialTick, prevIntensity, intensity);
    }

    // ------------------------------------------------------------------ black fog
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
        float k = Math.min(1f, level(event.getPartialTick()) * 1.2f);
        if (k <= 0.01f) return;
        event.setRed(Mth.lerp(k, event.getRed(), 0.01f));
        event.setGreen(Mth.lerp(k, event.getGreen(), 0.01f));
        event.setBlue(Mth.lerp(k, event.getBlue(), 0.015f));
    }

    // ------------------------------------------------------------------ while it eats you, you look at it
    @SubscribeEvent
    public static void onCamera(ViewportEvent.ComputeCameraAngles event) {
        if (grabberId == -1) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Entity e = mc.level.getEntity(grabberId);
        if (!(e instanceof ScreenEntity creature)) return;
        float pt = (float) event.getPartialTick();
        Vec3 eye = event.getCamera().getPosition();
        Vec3 face = creature.getPosition(pt).add(0, 3.45, 0)
                .add(Vec3.directionFromRotation(0, creature.yBodyRot).scale(0.35));
        Vec3 d = face.subtract(eye);
        float yaw = (float) (Mth.atan2(d.z, d.x) * (180.0 / Math.PI)) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * (180.0 / Math.PI));
        float t = (mc.player != null ? mc.player.tickCount : 0) + pt;
        event.setYaw(yaw + Mth.sin(t * 1.7f) * 1.5f);
        event.setPitch(pitch + Mth.cos(t * 2.3f) * 1.5f);
        event.setRoll(Mth.sin(t * 0.9f) * 6f);
    }

    // ------------------------------------------------------------------ HUD overlay (registered in ClientSetup)
    public static void renderOverlay(GuiGraphics g, float partialTick, int w, int h) {
        float k = level(partialTick);
        if (k > 0.02f) drawVhs(g, w, h, k);
        if (jumpscare > 0) drawJumpscare(g, w, h, partialTick);
    }

    private static int argb(int a, int r, int gr, int b) {
        return (Mth.clamp(a, 0, 255) << 24) | (r << 16) | (gr << 8) | b;
    }

    private static void drawVhs(GuiGraphics g, int w, int h, float k) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.currentTimeMillis();
        RandomSource r = RandomSource.create(now / 45);          // new noise ~22 times a second

        // vignette
        g.fillGradient(0, 0, w, h / 3, argb((int) (170 * k), 0, 0, 0), 0);
        g.fillGradient(0, h - h / 3, w, h, 0, argb((int) (190 * k), 0, 0, 0));
        int strips = 14;
        for (int i = 0; i < strips; i++) {
            int a = (int) (k * 130 * (1f - i / (float) strips));
            int x = i * (w / 50 + 1);
            g.fill(x, 0, x + w / 50 + 1, h, argb(a / 3, 0, 0, 0));
            g.fill(w - x - (w / 50 + 1), 0, w - x, h, argb(a / 3, 0, 0, 0));
        }
        // washed-out tint + colour bleed at the edges
        g.fill(0, 0, w, h, argb((int) (22 * k), 30, 10, 45));
        g.fill(0, 0, 3, h, argb((int) (70 * k), 255, 0, 40));
        g.fill(w - 3, 0, w, h, argb((int) (70 * k), 0, 220, 255));

        // scanlines
        int lineA = (int) (55 * k);
        for (int y = 0; y < h; y += 3) g.fill(0, y, w, y + 1, argb(lineA, 0, 0, 0));

        // snow
        int specks = (int) (420 * k);
        for (int i = 0; i < specks; i++) {
            int x = r.nextInt(w), y = r.nextInt(h), len = 1 + r.nextInt(4), c = 140 + r.nextInt(115);
            g.fill(x, y, x + len, y + 1, argb((int) (150 * k), c, c, c));
        }

        // rolling tracking band
        int by = (int) ((now / 14) % (h + 80)) - 40;
        int bh = 4 + r.nextInt(6);
        g.fill(0, by, w, by + bh, argb((int) (70 * k), 230, 230, 230));
        for (int i = 0; i < 10; i++) {
            int y = by - 12 + r.nextInt(30), x = r.nextInt(w), len = 20 + r.nextInt(w / 3);
            g.fill(x, y, Math.min(w, x + len), y + 1, argb((int) (140 * k), 255, 255, 255));
        }
        // occasional torn frame
        if (r.nextFloat() < 0.12f * k) {
            int y = r.nextInt(h);
            g.fill(0, y, w, y + 2 + r.nextInt(10), argb((int) (230 * k), 0, 0, 0));
        }

        // on-screen display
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

        int size = (int) (Math.min(w, h) * (1.15f + 0.45f * p));   // the face rushes at you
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

        // red flash and heavy static over it
        g.fill(0, 0, w, h, argb((int) (110 * (1f - p)), 170, 0, 0));
        for (int i = 0; i < 900; i++) {
            int sx = r.nextInt(w), sy = r.nextInt(h), c = r.nextInt(255);
            g.fill(sx, sy, sx + 2, sy + 1, argb(120, c, c, c));
        }
        for (int yy = 0; yy < h; yy += 2) g.fill(0, yy, w, yy + 1, argb(70, 0, 0, 0));
    }
}
