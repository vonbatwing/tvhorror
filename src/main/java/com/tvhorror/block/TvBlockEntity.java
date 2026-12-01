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
import org.jetbrains.annotations.Nullable;

public class TvBlockEntity extends BlockEntity {
    /** Marker the client turns into the bundled summon video (see TvVideoManager). */
    public static final String SUMMON_SOURCE = "tvhorror:summon";
    /** Length of the bundled summon video: 26.3 s. Change this if you swap in a different video. */
    public static final int SUMMON_VIDEO_TICKS = 526;
    /** The creature's breakthrough animation punches the glass 0.45 s (9 ticks) in. */
    public static final int SMASH_DELAY_TICKS = 9;

    private TvPhase phase = TvPhase.OFF;
    private String url = "";
    private int ticks;

    public TvBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.TV_BLOCK_ENTITY.get(), pos, state);
    }

    // ------------------------------------------------------------------ server logic
    public static void serverTick(Level level, BlockPos pos, BlockState state, TvBlockEntity tv) {
        tv.tickServer((ServerLevel) level);
    }

    private void tickServer(ServerLevel level) {
        switch (phase) {
            case PLAYING -> {
                if (++ticks >= TvHorrorSettings.get(level).delayTicks()) setPhase(TvPhase.SUMMONING);
            }
            case SUMMONING -> {
                if (++ticks >= SUMMON_VIDEO_TICKS) {
                    spawnCreature(level);
                    setPhase(TvPhase.BREAKING);
                }
            }
            case BREAKING -> {
                if (++ticks >= SMASH_DELAY_TICKS) {
                    shatter(level);
                    setPhase(TvPhase.BROKEN);
                }
            }
            default -> { }
        }
        if (phase == TvPhase.PLAYING && ticks % 20 == 0) setChanged();
    }

    /** Right-click. Before the summon video starts you can still turn it off. After that, you can't. */
    public void togglePower(@Nullable Player player) {
        switch (phase) {
            case OFF -> setPhase(TvPhase.PLAYING);
            case PLAYING -> setPhase(TvPhase.OFF);
            case SUMMONING, BREAKING -> {
                if (player != null) player.displayClientMessage(
                        Component.literal("The screen won't turn off.").withStyle(ChatFormatting.DARK_RED), true);
            }
            case BROKEN -> {
                if (player != null) player.displayClientMessage(
                        Component.literal("The glass is shattered. Something came out of it.").withStyle(ChatFormatting.GRAY), true);
            }
        }
    }

    /** /tvhorror play <url>: show any video. Turns the TV on and restarts the breakout timer. */
    public void playUrl(String newUrl) {
        if (phase == TvPhase.BROKEN || phase == TvPhase.SUMMONING || phase == TvPhase.BREAKING) return;
        url = newUrl == null ? "" : newUrl.trim();
        setPhase(TvPhase.PLAYING);
    }

    /** /tvhorror trigger: skip the wait and start the summon video now. */
    public void triggerNow() {
        if (phase != TvPhase.BROKEN && phase != TvPhase.BREAKING) setPhase(TvPhase.SUMMONING);
    }

    /** /tvhorror off */
    public void forceOff() {
        if (phase != TvPhase.BROKEN) setPhase(TvPhase.OFF);
    }

    /** /tvhorror repair */
    public void repair() {
        setPhase(TvPhase.OFF);
    }

    private void spawnCreature(ServerLevel level) {
        ScreenEntity creature = ModRegistry.SCREEN_ENTITY.get().create(level);
        if (creature == null) return;
        Direction front = getBlockState().getValue(TvBlock.FACING);
        // Stand it just in front of the glass, facing out into the room. Its breakthrough
        // animation starts with the body folded up *behind* that point, inside the TV.
        double x = worldPosition.getX() + 0.5 + front.getStepX() * 0.95;
        double z = worldPosition.getZ() + 0.5 + front.getStepZ() * 0.95;
        float yaw = front.toYRot();
        creature.moveTo(x, worldPosition.getY(), z, yaw, 0f);
        creature.setYHeadRot(yaw);
        creature.setYBodyRot(yaw);
        creature.finalizeSpawn(level, level.getCurrentDifficultyAt(worldPosition), MobSpawnType.EVENT, null, null);
        creature.beginBreakthrough();
        level.addFreshEntity(creature);
        level.playSound(null, worldPosition, SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR, SoundSource.HOSTILE, 1.2f, 0.5f);
    }

    private void shatter(ServerLevel level) {
        Direction front = getBlockState().getValue(TvBlock.FACING);
        double x = worldPosition.getX() + 0.5 + front.getStepX() * 0.45;
        double y = worldPosition.getY() + 0.4;
        double z = worldPosition.getZ() + 0.5 + front.getStepZ() * 0.45;
        level.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 2.0f, 0.6f);
        level.playSound(null, worldPosition, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.5f, 0.9f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.GLASS.defaultBlockState()),
                x, y, z, 80, 0.3, 0.2, 0.3, 0.2);
        level.sendParticles(ParticleTypes.SMOKE, x, y, z, 20, 0.2, 0.15, 0.2, 0.02);
    }

    private void setPhase(TvPhase next) {
        phase = next;
        ticks = 0;
        if (level != null && !level.isClientSide) {
            BlockState state = getBlockState()
                    .setValue(TvBlock.LIT, next.screenLit())
                    .setValue(TvBlock.BROKEN, next == TvPhase.BROKEN);
            level.setBlock(worldPosition, state, 3);
            setChanged();
            level.sendBlockUpdated(worldPosition, state, state, 3);
        }
    }

    // ------------------------------------------------------------------ client
    /** What the screen should show: a URL, the summon marker, "" for static, or null for a dark screen. */
    @Nullable
    public String clientSource() {
        return switch (phase) {
            case PLAYING -> url;
            case SUMMONING, BREAKING -> SUMMON_SOURCE;
            default -> null;
        };
    }

    public TvPhase phase() { return phase; }
    public String url() { return url; }
    public int ticks() { return ticks; }

    // ------------------------------------------------------------------ save / sync
    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("Phase", phase.name());
        tag.putString("Url", url);
        tag.putInt("Ticks", ticks);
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
