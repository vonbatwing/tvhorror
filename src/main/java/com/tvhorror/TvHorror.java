package com.tvhorror;

import com.tvhorror.command.TvCommands;
import com.tvhorror.entity.ScreenEntity;
import com.tvhorror.network.TvNetwork;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(TvHorror.MODID)
public class TvHorror {
    public static final String MODID = "tvhorror";

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(MODID);

    public TvHorror() {
        LOG.info("TV Horror loaded. Don't leave the TV on.");
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModRegistry.register(modBus);
        TvNetwork.register();
        modBus.addListener(this::onAttributes);
        modBus.addListener(this::onCreativeTabs);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
    }

    private void onAttributes(EntityAttributeCreationEvent event) {
        event.put(ModRegistry.SCREEN_ENTITY.get(), ScreenEntity.createAttributes().build());
    }

    private void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(ModRegistry.TV_ITEM);
            event.accept(ModRegistry.MIRROR_ITEM);
        }
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(ModRegistry.SCREEN_ENTITY_SPAWN_EGG);
        }
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        TvCommands.register(event.getDispatcher());
    }
}
