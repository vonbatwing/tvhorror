package com.tvhorror.block;

import com.tvhorror.ModRegistry;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The mirror's haunting:
 *  HAUNTED  - the creature stands behind the victim, but only in the reflection.
 *  EMPTY    - the victim turned round and saw nothing. The reflection is normal again...
 *  GRABBING - ...until they look back into the mirror. Then it reaches out through the glass.
 */
public class MirrorBlockEntity extends BlockEntity {
    public enum Haunt { NONE, HAUNTED, EMPTY, GRABBING }

    // Glass in block-model pixels (authored facing north): x 2.2..13.8, y 2.4..29.6, front at z 14.2
    public static final double GLASS_X0 = 2.2, GLASS_X1 = 13.8, GLASS_Y0 = 2.4, GLASS_Y1 = 29.6, GLASS_Z = 14.2;

    /** Loaded mirrors per dimension, so random events can find them cheaply (server side). */
    private static final Map<ResourceKey<Level>, Set<BlockPos>> LOADED = new HashMap<>();

    private Haunt haunt = Haunt.NONE;
    @Nullable private UUID victim;
    private Vec3 ghost = Vec3.ZERO;
    private float ghostYaw;
    private int ticks;
    /** Ticks until a cracked mirror mends itself (0 = not scheduled). */
    private int repairIn;

    public MirrorBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.MIRROR_BLOCK_ENTITY.get(), pos, state);
    }

    public static Set<BlockPos> loaded(Level level) {
        return LOADED.getOrDefault(level.dimension(), Set.of());
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide && cracked() && haunt == Haunt.NONE) repairIn = 60;
        if (level != null && !level.isClientSide) LOADED.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) {
            Set<BlockPos> s = LOADED.get(level.dimension());
            if (s != null) s.remove(worldPosition);
        }
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level != null && !level.isClientSide) {
            Set<BlockPos> s = LOADED.get(level.dimension());
            if (s != null) s.remove(worldPosition);
        }
    }

    // ------------------------------------------------------------------ geometry
    public Direction facing() { return getBlockState().getValue(MirrorBlock.FACING); }

    public Vec3 modelPoint(double x, double y, double z) {
        double[] r = TvBlock.rotate(x, z, facing());
        return new Vec3(worldPosition.getX() + r[0] / 16.0, worldPosition.getY() + y / 16.0, worldPosition.getZ() + r[1] / 16.0);
    }

    /** Unit vector pointing out of the glass into the room. */
    public Vec3 normal() {
        Direction f = facing();
        return new Vec3(f.getStepX(), 0, f.getStepZ());
    }

    public Vec3 glassCenter() { return modelPoint(8, (GLASS_Y0 + GLASS_Y1) / 2, GLASS_Z); }

    // ------------------------------------------------------------------ haunting (server)
    /** Start the haunting for this player. Returns false if the mirror is already busy. */
    public boolean haunt(ServerPlayer player) {
        if (haunt != Haunt.NONE || level == null) return false;
        victim = player.getUUID();
        // it stands right behind them - on the side away from the mirror
        Vec3 n = normal();
        ghost = new Vec3(player.getX() + n.x * 1.4, player.getY(), player.getZ() + n.z * 1.4);
        ghostYaw = facing().getOpposite().toYRot();
        setHaunt(Haunt.HAUNTED);
        return true;
    }

    public void endHaunt() {
        victim = null;
        if (cracked()) repairIn = 70;          // the glass mends itself a few seconds later
        setHaunt(Haunt.NONE);
    }

    private void repair(ServerLevel level) {
        level.setBlock(worldPosition, getBlockState().setValue(MirrorBlock.CRACKED, false), 3);
        Vec3 c = glassCenter();
        level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.2f, 0.5f);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 0.8f, 0.6f);
    }

    public void crack() {
        if (level == null || level.isClientSide) return;
        level.setBlock(worldPosition, getBlockState().setValue(MirrorBlock.CRACKED, true), 3);
        Vec3 c = glassCenter();
        level.playSound(null, c.x, c.y, c.z, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.6f, 0.7f);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, MirrorBlockEntity m) {
        m.tickServer((ServerLevel) level);
    }

    private void tickServer(ServerLevel level) {
        if (repairIn > 0 && --repairIn == 0 && haunt == Haunt.NONE && cracked()) repair(level);
        if (haunt == Haunt.NONE) return;
        ticks++;
        Player p = victim == null ? null : level.getPlayerByUUID(victim);
        if (!(p instanceof ServerPlayer sp) || !sp.isAlive() || sp.distanceToSqr(glassCenter()) > 32 * 32) {
            if (haunt != Haunt.GRABBING || ticks > 300) endHaunt();
            return;
        }
        Vec3 look = sp.getViewVector(1f);
        Vec3 eye = sp.getEyePosition();
        switch (haunt) {
            case HAUNTED -> {
                // they turn round to look... and nothing is there
                Vec3 toGhost = ghost.add(0, 2.2, 0).subtract(eye).normalize();
                if (look.dot(toGhost) > 0.7) {
                    setHaunt(Haunt.EMPTY);
                    level.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.AMBIENT_CAVE.value(), SoundSource.AMBIENT, 1.0f, 0.6f);
                } else if (ticks > 20 * 40) endHaunt();
            }
            case EMPTY -> {
                // ...and then they look back into the mirror
                Vec3 c = glassCenter();
                Vec3 toMirror = c.subtract(eye);
                if (toMirror.length() < 12 && look.dot(toMirror.normalize()) > 0.9) {
                    setHaunt(Haunt.GRABBING);
                    Vec3 spot = modelPoint(8, 0, GLASS_Z - 7.2);
                    Vec3 d = sp.position().subtract(spot);
                    float yaw = (float) (Math.atan2(d.z, d.x) * (180.0 / Math.PI)) - 90f;
                    ScreenEntity.spawnReach(level, spot, yaw, c, worldPosition, true, sp);
                } else if (ticks > 20 * 90) endHaunt();
            }
            case GRABBING -> {
                if (ticks > 300) endHaunt();
            }
            default -> { }
        }
    }

    private void setHaunt(Haunt h) {
        haunt = h;
        ticks = 0;
        if (level != null && !level.isClientSide) {
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    // ------------------------------------------------------------------ client
    /** The creature shows up in the reflection only while HAUNTED. */
    public boolean ghostVisible() { return haunt == Haunt.HAUNTED; }
    public Vec3 ghost() { return ghost; }
    public float ghostYaw() { return ghostYaw; }
    public Haunt haunt() { return haunt; }
    public boolean cracked() { return getBlockState().getValue(MirrorBlock.CRACKED); }

    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(worldPosition).inflate(1.0, 2.0, 1.0);
    }

    // ------------------------------------------------------------------ save / sync
    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("Haunt", haunt.name());
        if (victim != null) tag.putUUID("Victim", victim);
        tag.putDouble("GX", ghost.x); tag.putDouble("GY", ghost.y); tag.putDouble("GZ", ghost.z);
        tag.putFloat("GYaw", ghostYaw);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        try { haunt = Haunt.valueOf(tag.getString("Haunt")); } catch (IllegalArgumentException e) { haunt = Haunt.NONE; }
        if (haunt == Haunt.GRABBING) haunt = Haunt.NONE;
        victim = tag.hasUUID("Victim") ? tag.getUUID("Victim") : null;
        ghost = new Vec3(tag.getDouble("GX"), tag.getDouble("GY"), tag.getDouble("GZ"));
        ghostYaw = tag.getFloat("GYaw");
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
