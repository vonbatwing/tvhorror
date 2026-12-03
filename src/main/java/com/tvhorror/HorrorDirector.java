package com.tvhorror;

import com.tvhorror.block.MirrorBlockEntity;
import com.tvhorror.block.TvBlock;
import com.tvhorror.block.TvBlockEntity;
import com.tvhorror.data.TvHorrorSettings;
import com.tvhorror.entity.ScreenEntity;
import com.tvhorror.network.TvNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Runs the random events from day 6 on (and the commands that trigger them directly):
 *  - TV ambush: a TV flickers on behind you, you're made to turn round, an arm comes through.
 *  - Mirror: it appears behind you in a mirror; turn round and it's gone; look back and it grabs you.
 */
@Mod.EventBusSubscriber(modid = TvHorror.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HorrorDirector {
    private HorrorDirector() {}

    /** Roughly one TV ambush every 10 minutes per player, once the events have started. */
    private static final float AMBUSH_CHANCE_PER_30S = 0.05f;
    /** While you look at a mirror, a small chance every 2 seconds that it's standing behind you. */
    private static final float MIRROR_CHANCE_PER_2S = 0.06f;
    private static final int TURN_TICKS = 30;

    private static final class Ambush {
        final BlockPos tv;
        final Vec3 hold;
        int ticks;
        Ambush(BlockPos tv, Vec3 hold) { this.tv = tv; this.hold = hold; }
    }

    private static final Map<UUID, Ambush> AMBUSHES = new HashMap<>();

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Ambush a = AMBUSHES.get(player.getUUID());
        if (a != null) {
            tickAmbush(player, a);
            return;
        }
        if (!eligible(player)) return;
        ServerLevel level = player.serverLevel();
        TvHorrorSettings settings = TvHorrorSettings.get(level);
        if (!settings.randomEvents() || TvHorrorSettings.currentDay(level) < settings.eventDay()) return;
        if (player.tickCount % 600 == 300 && level.random.nextFloat() < AMBUSH_CHANCE_PER_30S) {
            startAmbush(player);
        } else if (player.tickCount % 40 == 0 && level.random.nextFloat() < MIRROR_CHANCE_PER_2S) {
            MirrorBlockEntity m = mirrorInView(player, 10, 0.9);
            if (m != null) m.haunt(player);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        AMBUSHES.remove(event.getEntity().getUUID());
    }

    private static boolean eligible(ServerPlayer p) {
        return p.isAlive() && !p.isCreative() && !p.isSpectator() && !p.isPassenger() && p.onGround();
    }

    // ------------------------------------------------------------------ TV ambush
    /** Puts a TV behind the player and starts the ambush. Returns false if there's no room for it. */
    public static boolean startAmbush(ServerPlayer player) {
        if (AMBUSHES.containsKey(player.getUUID()) || player.isPassenger()) return false;
        ServerLevel level = player.serverLevel();
        Vec3 look = player.getLookAngle();
        Vec3 back = new Vec3(-look.x, 0, -look.z);
        if (back.lengthSqr() < 1e-4) back = Vec3.directionFromRotation(0, player.getYRot() + 180f);
        back = back.normalize();

        BlockPos spot = null;
        search:
        for (double dist : new double[]{3.0, 2.6, 3.5, 2.2}) {
            BlockPos base = BlockPos.containing(player.position().add(back.scale(dist)));
            for (int dy : new int[]{0, 1, -1}) {
                BlockPos pos = base.above(dy);
                if (level.getBlockState(pos).canBeReplaced() && level.getBlockState(pos.above()).canBeReplaced()
                        && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) {
                    spot = pos;
                    break search;
                }
            }
        }
        if (spot == null) return false;

        Direction facing = Direction.getNearest(player.getX() - (spot.getX() + 0.5), 0, player.getZ() - (spot.getZ() + 0.5));
        if (facing.getAxis().isVertical()) facing = Direction.NORTH;
        BlockState state = ModRegistry.TV.get().defaultBlockState().setValue(TvBlock.FACING, facing);
        level.setBlock(spot, state, 3);
        if (!(level.getBlockEntity(spot) instanceof TvBlockEntity tv)) return false;
        tv.startAmbush();

        Vec3 screen = tv.modelPoint(TvBlockEntity.SCREEN_CENTER_X, TvBlockEntity.SCREEN_CENTER_Y, TvBlockEntity.GLASS_Z);
        level.playSound(null, spot, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.2f, 0.6f);
        level.playSound(null, spot, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, 0.5f);
        AMBUSHES.put(player.getUUID(), new Ambush(spot, player.position()));
        TvNetwork.cutscene(player, screen, TURN_TICKS);
        return true;
    }

    private static void tickAmbush(ServerPlayer player, Ambush a) {
        a.ticks++;
        ServerLevel level = player.serverLevel();
        if (!(level.getBlockEntity(a.tv) instanceof TvBlockEntity tv) || !player.isAlive()) {
            AMBUSHES.remove(player.getUUID());
            return;
        }
        // frozen in place while they slowly turn round
        if (player.position().distanceToSqr(a.hold) > 0.09) {
            player.connection.teleport(a.hold.x, a.hold.y, a.hold.z, 0f, 0f,
                    EnumSet.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT));
        }
        if (a.ticks == TURN_TICKS + 4) {
            AMBUSHES.remove(player.getUUID());
            Vec3 spot = tv.modelPoint(TvBlockEntity.SCREEN_CENTER_X, 0, -7.2);
            Vec3 glass = tv.modelPoint(TvBlockEntity.SCREEN_CENTER_X, TvBlockEntity.SCREEN_CENTER_Y, TvBlockEntity.GLASS_Z);
            Vec3 d = player.position().subtract(spot);
            float yaw = (float) (Math.atan2(d.z, d.x) * (180.0 / Math.PI)) - 90f;
            ScreenEntity.spawnReach(level, new Vec3(spot.x, a.tv.getY(), spot.z), yaw, glass, a.tv, false, player);
        }
    }

    // ------------------------------------------------------------------ mirrors
    /** A mirror within range that the player is looking at (and that faces them), or null. */
    @Nullable
    public static MirrorBlockEntity mirrorInView(ServerPlayer player, double range, double minDot) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1f);
        MirrorBlockEntity best = null;
        double bestDot = minDot;
        for (BlockPos pos : MirrorBlockEntity.loaded(level).toArray(new BlockPos[0])) {
            if (!(level.getBlockEntity(pos) instanceof MirrorBlockEntity m)) continue;
            Vec3 c = m.glassCenter();
            Vec3 to = c.subtract(eye);
            if (to.length() > range || to.dot(m.normal()) > 0) continue;   // must be in front of the glass
            double dot = look.dot(to.normalize());
            if (dot > bestDot) { bestDot = dot; best = m; }
        }
        return best;
    }

    /** For /tvhorror mirror: the nearest mirror whose glass faces the player. */
    @Nullable
    public static MirrorBlockEntity nearestMirror(ServerPlayer player, double range) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        MirrorBlockEntity best = null;
        double bestD = range * range;
        for (BlockPos pos : MirrorBlockEntity.loaded(level).toArray(new BlockPos[0])) {
            if (!(level.getBlockEntity(pos) instanceof MirrorBlockEntity m)) continue;
            Vec3 to = m.glassCenter().subtract(eye);
            if (to.dot(m.normal()) > 0) continue;
            double d = to.lengthSqr();
            if (d < bestD) { bestD = d; best = m; }
        }
        return best;
    }

    /** QTE result from a client. */
    public static void onQteResult(ServerPlayer player, boolean success) {
        for (ScreenEntity c : player.serverLevel().getEntitiesOfClass(ScreenEntity.class, player.getBoundingBox().inflate(16))) {
            if (c.grabTargetId() == player.getId()) c.qteResult(player, success);
        }
    }
}
