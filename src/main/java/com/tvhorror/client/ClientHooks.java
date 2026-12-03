package com.tvhorror.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/** Client-only entry points called from common code through DistExecutor. */
public final class ClientHooks {
    private ClientHooks() {}

    public static void openTvScreen(BlockPos pos, String currentUrl) {
        Minecraft.getInstance().setScreen(new TvUrlScreen(pos, currentUrl));
    }
}
