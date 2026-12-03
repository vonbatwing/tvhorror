package com.tvhorror.client;

import com.tvhorror.ModRegistry;
import com.tvhorror.TvHorror;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client-only registration. Never loaded on a dedicated server, so WaterMedia isn't needed there. */
public final class ClientSetup {
    private ClientSetup() {}

    @Mod.EventBusSubscriber(modid = TvHorror.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModBus {
        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(ModRegistry.TV_BLOCK_ENTITY.get(), TvRenderer::new);
            event.registerBlockEntityRenderer(ModRegistry.MIRROR_BLOCK_ENTITY.get(), MirrorRenderer::new);
            event.registerEntityRenderer(ModRegistry.SCREEN_ENTITY.get(), ScreenEntityRenderer::new);
        }

        @SubscribeEvent
        public static void clientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(MirrorStencil::enable);
        }

        @SubscribeEvent
        public static void registerOverlays(RegisterGuiOverlaysEvent event) {
            event.registerAboveAll("horror", (gui, graphics, partialTick, width, height) ->
                    HorrorEffects.renderOverlay(graphics, partialTick, width, height));
        }
    }

    @Mod.EventBusSubscriber(modid = TvHorror.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ForgeBus {
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase == TickEvent.Phase.END) {
                TvVideoManager.tick();
                HorrorEffects.tick();
            }
        }

        @SubscribeEvent
        public static void onLevelUnload(LevelEvent.Unload event) {
            if (event.getLevel().isClientSide()) TvVideoManager.releaseAll();
        }
    }
}
