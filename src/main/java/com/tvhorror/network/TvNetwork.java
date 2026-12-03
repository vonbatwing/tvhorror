package com.tvhorror.network;

import com.tvhorror.HorrorDirector;
import com.tvhorror.TvHorror;
import com.tvhorror.block.TvBlockEntity;
import com.tvhorror.client.ClientHooks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.function.Supplier;

public final class TvNetwork {
    private TvNetwork() {}

    private static final String VERSION = "2";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(TvHorror.MODID, "main"), () -> VERSION, VERSION::equals, VERSION::equals);

    public static void register() {
        CHANNEL.messageBuilder(SetUrl.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SetUrl::encode).decoder(SetUrl::decode).consumerMainThread(SetUrl::handle).add();
        CHANNEL.messageBuilder(Cutscene.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Cutscene::encode).decoder(Cutscene::decode).consumerMainThread(Cutscene::handle).add();
        CHANNEL.messageBuilder(StartQte.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StartQte::encode).decoder(StartQte::decode).consumerMainThread(StartQte::handle).add();
        CHANNEL.messageBuilder(QteResult.class, 3, NetworkDirection.PLAY_TO_SERVER)
                .encoder(QteResult::encode).decoder(QteResult::decode).consumerMainThread(QteResult::handle).add();
    }

    public static void cutscene(ServerPlayer player, Vec3 lookAt, int ticks) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Cutscene(lookAt.x, lookAt.y, lookAt.z, ticks));
    }

    public static void startQte(ServerPlayer player, int ticks, int presses, Vec3 lookAt) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new StartQte(ticks, presses, lookAt.x, lookAt.y, lookAt.z));
    }

    // ------------------------------------------------------------------ client -> server: play this link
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

    // ------------------------------------------------------------------ server -> client: turn round and look
    public record Cutscene(double x, double y, double z, int ticks) {
        public static void encode(Cutscene m, FriendlyByteBuf b) {
            b.writeDouble(m.x); b.writeDouble(m.y); b.writeDouble(m.z); b.writeVarInt(m.ticks);
        }

        public static Cutscene decode(FriendlyByteBuf b) {
            return new Cutscene(b.readDouble(), b.readDouble(), b.readDouble(), b.readVarInt());
        }

        public static void handle(Cutscene m, Supplier<NetworkEvent.Context> ctx) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.cutscene(new Vec3(m.x, m.y, m.z), m.ticks));
        }
    }

    // ------------------------------------------------------------------ server -> client: struggle!
    public record StartQte(int ticks, int presses, double x, double y, double z) {
        public static void encode(StartQte m, FriendlyByteBuf b) {
            b.writeVarInt(m.ticks); b.writeVarInt(m.presses); b.writeDouble(m.x); b.writeDouble(m.y); b.writeDouble(m.z);
        }

        public static StartQte decode(FriendlyByteBuf b) {
            return new StartQte(b.readVarInt(), b.readVarInt(), b.readDouble(), b.readDouble(), b.readDouble());
        }

        public static void handle(StartQte m, Supplier<NetworkEvent.Context> ctx) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.startQte(m.ticks, m.presses, new Vec3(m.x, m.y, m.z)));
        }
    }

    // ------------------------------------------------------------------ client -> server: did they break free?
    public record QteResult(boolean success) {
        public static void encode(QteResult m, FriendlyByteBuf b) { b.writeBoolean(m.success); }

        public static QteResult decode(FriendlyByteBuf b) { return new QteResult(b.readBoolean()); }

        public static void handle(QteResult m, Supplier<NetworkEvent.Context> ctx) {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) HorrorDirector.onQteResult(player, m.success);
        }
    }
}
