package com.tvhorror;

import com.tvhorror.block.TvBlockEntity;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server-side rules that span several classes. */
@Mod.EventBusSubscriber(modid = TvHorror.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CommonEvents {
    private CommonEvents() {}

    /** The TV can't be broken (even in creative) while the summon video plays or the creature comes through. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel().getBlockEntity(event.getPos()) instanceof TvBlockEntity tv && tv.phase().indestructible()) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(
                    Component.literal("It won't break.").withStyle(ChatFormatting.DARK_RED), true);
        }
    }

    /** Once it has you, crouching won't get you out of its arms. */
    @SubscribeEvent
    public static void onMount(EntityMountEvent event) {
        if (event.isDismounting() && event.getEntityBeingMounted() instanceof ScreenEntity creature
                && creature.holdsPassenger()) {
            event.setCanceled(true);
        }
    }
}
