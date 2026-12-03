package com.tvhorror.network;

import com.tvhorror.TvHorror;
import com.tvhorror.block.TvBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

public final class TvNetwork {
    private TvNetwork() {}

    private static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(TvHorror.MODID, "main"), () -> VERSION, VERSION::equals, VERSION::equals);

    public static void register() {
        CHANNEL.messageBuilder(SetUrl.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetUrl::encode)
                .decoder(SetUrl::decode)
                .consumerMainThread(SetUrl::handle)
                .add();
    }

    /** Client → server: "play this link on the TV at pos" (from the crouch-right-click box). */
    public record SetUrl(BlockPos pos, String url) {
        public static final int MAX_LENGTH = 2048;

        public static void encode(SetUrl msg, FriendlyByteBuf buf) {
            buf.writeBlockPos(msg.pos);
            buf.writeUtf(msg.url, MAX_LENGTH);
        }

        public static SetUrl decode(FriendlyByteBuf buf) {
            return new SetUrl(buf.readBlockPos(), buf.readUtf(MAX_LENGTH));
        }

        public static void handle(SetUrl msg, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            if (player == null) return;
            if (player.distanceToSqr(Vec3.atCenterOf(msg.pos)) > 12 * 12) return;
            if (!player.level().isLoaded(msg.pos)) return;
            if (player.level().getBlockEntity(msg.pos) instanceof TvBlockEntity tv) {
                if (tv.playUrl(msg.url)) {
                    player.displayClientMessage(Component.literal("Now playing: " + msg.url).withStyle(ChatFormatting.GRAY), true);
                } else {
                    player.displayClientMessage(Component.literal("The TV isn't listening to you any more.")
                            .withStyle(ChatFormatting.DARK_RED), true);
                }
            }
        }
    }
}
