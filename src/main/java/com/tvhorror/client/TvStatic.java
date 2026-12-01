package com.tvhorror.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;

import java.util.concurrent.ThreadLocalRandom;

/** Animated analogue-TV static, shown when no video is set and while a video is loading. */
public final class TvStatic {
    private static final int W = 80, H = 60;
    private static DynamicTexture texture;
    private static long lastUpdate;

    private TvStatic() {}

    public static int texture() {
        if (texture == null) texture = new DynamicTexture(W, H, false);
        long now = System.currentTimeMillis();
        if (now - lastUpdate > 45) {
            lastUpdate = now;
            NativeImage img = texture.getPixels();
            if (img != null) {
                ThreadLocalRandom r = ThreadLocalRandom.current();
                int band = (int) ((now / 30) % (H + 20)) - 10;          // slow rolling bright band
                for (int y = 0; y < H; y++) {
                    int boost = Math.abs(y - band) < 4 ? 50 : 0;
                    for (int x = 0; x < W; x++) {
                        int v = Math.min(255, r.nextInt(190) + boost);
                        img.setPixelRGBA(x, y, 0xFF000000 | (v << 16) | (v << 8) | v);
                    }
                }
                texture.upload();
            }
        }
        return texture.getId();
    }
}
