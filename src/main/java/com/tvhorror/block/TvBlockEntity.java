package com.tvhorror.block;

import com.tvhorror.ModRegistry;
import com.tvhorror.data.TvHorrorSettings;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public class TvBlockEntity extends BlockEntity {
    /** Marker the client turns into the bundled summon video (see TvVideoManager). */
    public static final String SUMMON_SOURCE = "tvhorror:summon";
    /** Length of the bundled summon video: 26.3 s. Change this if you swap in a different video. */
    public static final int SUMMON_VIDEO_TICKS = 526;
    /** The creature's hands punch through the glass 0.45 s (9 ticks) into its crawl. */
    public static final int SMASH_DELAY_TICKS = 9;

    // Screen geometry in block-model pixels (TV authored facing north). See models/block/tv.json.
    public static final double SCREEN_CENTER_X = 10.25, SCREEN_CENTER_Y = 12.3, GLASS_Z = 2.24;

    private TvPhase phase = TvPhase.OFF;
    private String url = "";
    private int ticks;
    private boolean glassBroken;

    public TvBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.TV_BLOCK_ENTITY.get(), pos, state);
    }

    // ------------------------------------------------------------------ server logic
    public static void serverTick(Level level, BlockPos pos, BlockState state, TvBlockEntity tv) {
        tv.tickServer((ServerLevel) level);
    }

    private void tickServer(ServerLevel level) {
        switch (phase) {
            case AMBUSH, RECLAIM -> ticks++;
            case PLAYING -> {
                if (++ticks >= TvHorrorSettings.get(level).delayTicks()) setPhase(TvPhase.SUMMONING);
                else if (ticks % 20 == 0) setChanged();
            }
            case SUMMONING -> {
                if (++ticks >= SUMMON_VIDEO_TICKS) {
                    spawnCreature(level);
                    setPhase(TvPhase.EMERGING);
                }
            }
            case EMERGING -> {
                ticks++;
                if (ticks == SMASH_DELAY_TICKS) shatter(level);
                if (ticks >= ScreenEntity.EMERGE_LEAP_TICKS + 10) setPhase(TvPhase.BROKEN);
            }
            default -> { }
        }
    }

    /** Right-click. Before the summon video starts you can still turn it off. After that, you can't. */
    public void togglePower(@Nullable Player player) {
        switch (phase) {
            case OFF -> setPhase(TvPhase.PLAYING);
            case PLAYING -> setPhase(TvPhase.OFF);
            case SUMMONING, EMERGING, AMBUSH, RECLAIM -> {
                if (player != null) player.displayClientMessage(
                        Component.literal("The screen won't turn off.").withStyle(ChatFormatting.DARK_RED), true);
            }
            case BROKEN -> {
                if (player != null) player.displayClientMessage(
                        Component.literal("The glass is shattered. Something came out of it.").withStyle(ChatFormatting.GRAY), true);
            }
        }
    }

    /** Play any video (command or the crouch-right-click box). Turns the TV on and restarts the timer. */
    public boolean playUrl(String newUrl) {
        if (phase != TvPhase.OFF && phase != TvPhase.PLAYING) return false;
        url = newUrl == null ? "" : newUrl.trim();
        setPhase(TvPhase.PLAYING);
        return true;
    }

    /** /tvhorror trigger: skip the wait and start the summon video now. */
    public void triggerNow() {
        if (phase == TvPhase.OFF || phase == TvPhase.PLAYING) setPhase(TvPhase.SUMMONING);
    }

    /** /tvhorror off */
    public void forceOff() {
        if (phase == TvPhase.PLAYING) setPhase(TvPhase.OFF);
    }

    /** /tvhorror repair */
    public void repair() {
        if (!phase.indestructible()) setPhase(TvPhase.OFF);
    }

    // ------------------------------------------------------------------ ambush / reclaim
    /** A TV that just appeared behind someone: static on screen, can't be broken. */
    public void startAmbush() {
        url = "";
        setPhase(TvPhase.AMBUSH);
    }

    /** The creature is crawling back in after a kill. */
    public void beginReclaim() {
        setPhase(TvPhase.RECLAIM);
        glassBroken = true;
        updateState();
    }

    /** It's gone back inside: the glass seals up and the TV goes dark, as if nothing happened. */
    public void finishReclaim() {
        if (level instanceof ServerLevel sl) {
            Vec3 p = modelPoint(SCREEN_CENTER_X, SCREEN_CENTER_Y, GLASS_Z - 1);
            sl.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.5f, 0.5f);
            sl.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0f, 0.6f);
            sl.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 25, 0.3, 0.2, 0.2, 0.01);
        }
        setPhase(TvPhase.OFF);
    }

    /** An ambush TV that has done its job simply isn't there any more. */
    public void vanish() {
        if (!(level instanceof ServerLevel sl)) return;
        Vec3 p = modelPoint(SCREEN_CENTER_X, SCREEN_CENTER_Y, GLASS_Z);
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 40, 0.5, 0.4, 0.4, 0.02);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.2f, 0.5f);
        phase = TvPhase.OFF;
        sl.removeBlock(worldPosition, false);
    }

    /** A point given in this TV's block-model pixels (as authored facing north), in world coordinates. */
    public Vec3 modelPoint(double x, double y, double z) {
        Direction facing = getBlockState().getValue(TvBlock.FACING);
        double[] r = TvBlock.rotate(x, z, facing);
        return new Vec3(worldPosition.getX() + r[0] / 16.0, worldPosition.getY() + y / 16.0, worldPosition.getZ() + r[1] / 16.0);
    }

    private void spawnCreature(ServerLevel level) {
        ScreenEntity creature = ModRegistry.SCREEN_ENTITY.get().create(level);
        if (creature == null) return;
        Direction front = getBlockState().getValue(TvBlock.FACING);
        // Stand it in front of the middle of the screen, facing out into the room. Its crawl animation
        // starts with the body inside the TV, behind that point.
        Vec3 spot = modelPoint(SCREEN_CENTER_X, 0, -7.2);
        float yaw = front.toYRot();
        creature.moveTo(spot.x, worldPosition.getY(), spot.z, yaw, 0f);
        creature.setYHeadRot(yaw);
        creature.setYBodyRot(yaw);
        creature.finalizeSpawn(level, level.getCurrentDifficultyAt(worldPosition), MobSpawnType.EVENT, null, null);
        creature.beginEmerge();
        creature.setHomeTv(worldPosition);
        level.addFreshEntity(creature);
        level.playSound(null, worldPosition, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, SoundSource.HOSTILE, 1.4f, 0.5f);
    }

    public void shatter(ServerLevel level) {
        Vec3 p = modelPoint(SCREEN_CENTER_X, SCREEN_CENTER_Y, GLASS_Z - 1);
        level.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 2.0f, 0.6f);
        level.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.5f, 0.9f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GLASS.defaultBlockState()),
                p.x, p.y, p.z, 120, 0.45, 0.3, 0.3, 0.25);
        level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 30, 0.3, 0.2, 0.3, 0.02);
        glassBroken = true;
        updateState();
    }

    private void setPhase(TvPhase next) {
        phase = next;
        ticks = 0;
        if (next == TvPhase.OFF || next == TvPhase.PLAYING) glassBroken = false;
        if (next == TvPhase.BROKEN) glassBroken = true;
        updateState();
    }

    private void updateState() {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState()
                .setValue(TvBlock.LIT, phase.screenLit())
                .setValue(TvBlock.BROKEN, glassBroken);
        level.setBlock(worldPosition, state, 3);
        setChanged();
        level.sendBlockUpdated(worldPosition, state, state, 3);
    }

    // ------------------------------------------------------------------ client
    /** What the screen should show: a URL, the summon marker, "" for static, or null for a dark screen. */
    @Nullable
    public String clientSource() {
        return switch (phase) {
            case PLAYING -> url;
            case AMBUSH -> "";
            case SUMMONING -> SUMMON_SOURCE;
            default -> null;
        };
    }

    public TvPhase phase() { return phase; }
    public String url() { return url; }
    public int ticks() { return ticks; }

    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(worldPosition).inflate(1.5);
    }

    // ------------------------------------------------------------------ save / sync
    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("Phase", phase.name());
        tag.putString("Url", url);
        tag.putInt("Ticks", ticks);
        tag.putBoolean("GlassBroken", glassBroken);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        try {
            phase = TvPhase.valueOf(tag.getString("Phase"));
        } catch (IllegalArgumentException e) {
            phase = TvPhase.OFF;
        }
        url = tag.getString("Url");
        ticks = tag.getInt("Ticks");
        glassBroken = tag.getBoolean("GlassBroken");
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
