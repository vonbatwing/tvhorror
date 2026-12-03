package com.tvhorror.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Client-only entry points called from common code through DistExecutor. */
public final class ClientHooks {
    private ClientHooks() {}

    public static void openTvScreen(BlockPos pos, String currentUrl) {
        Minecraft.getInstance().setScreen(new TvUrlScreen(pos, currentUrl));
    }

    /** Your camera is slowly turned round to look at something behind you. */
    public static void cutscene(Vec3 lookAt, int ticks) {
        HorrorEffects.startCutscene(lookAt, ticks);
    }

    /** It's got you: mash SPACE to break free. */
    public static void startQte(int ticks, int presses, Vec3 lookAt) {
        HorrorEffects.startGrabLook(lookAt, ticks + 20);
        Minecraft.getInstance().setScreen(new QteScreen(ticks, presses));
    }
}
