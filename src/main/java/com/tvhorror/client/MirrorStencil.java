package com.tvhorror.client;

import net.minecraft.client.Minecraft;

/** Mirrors need a stencil buffer on the main framebuffer (Forge can switch one on). */
public final class MirrorStencil {
    private MirrorStencil() {}

    public static void enable() {
        Minecraft.getInstance().getMainRenderTarget().enableStencil();
    }

    public static boolean available() {
        return Minecraft.getInstance().getMainRenderTarget().isStencilEnabled();
    }
}
