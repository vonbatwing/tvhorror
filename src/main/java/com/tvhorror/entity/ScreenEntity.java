package com.tvhorror.entity;

import com.tvhorror.ModRegistry;
import com.tvhorror.block.MirrorBlockEntity;
import com.tvhorror.block.TvBlock;
import com.tvhorror.block.TvBlockEntity;
import com.tvhorror.block.TvPhase;
import com.tvhorror.network.TvNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.Comparator;
import java.util.List;

public class ScreenEntity extends Monster implements GeoEntity {

    private static final String A = "animation.screen_entity.";
    public static final RawAnimation IDLE = RawAnimation.begin().thenLoop(A + "idle");
    public static final RawAnimation WALK = RawAnimation.begin().thenLoop(A + "walk");
    public static final RawAnimation STALK = RawAnimation.begin().thenLoop(A + "chase");
    public static final RawAnimation LURE = RawAnimation.begin().thenLoop(A + "lure");
    public static final RawAnimation THUMP = RawAnimation.begin().thenLoop(A + "screen_thump");
    public static final RawAnimation FEED = RawAnimation.begin().thenLoop(A + "feed");
    public static final RawAnimation EMERGE = RawAnimation.begin().thenPlayAndHold(A + "emerge");
    public static final RawAnimation LEAP = RawAnimation.begin().thenPlayAndHold(A + "leap");
    public static final RawAnimation DEVOUR = RawAnimation.begin().thenPlay(A + "devour").thenLoop(A + "idle");
    public static final RawAnimation REACH_TV = RawAnimation.begin().thenPlayAndHold(A + "reach_tv");
    public static final RawAnimation REACH_MIRROR = RawAnimation.begin().thenPlayAndHold(A + "reach_mirror");
    public static final RawAnimation REACH_RELEASE = RawAnimation.begin().thenPlayAndHold(A + "reach_release");
    public static final RawAnimation RETREAT = RawAnimation.begin().thenPlayAndHold(A + "retreat");
    public static final RawAnimation ATTACK = RawAnimation.begin().thenPlay(A + "attack");

    /** Crawl-out: after this many ticks it is half-way out of the screen and leaps (6 s). */
    public static final int EMERGE_LEAP_TICKS = 120;
    public static final int DEVOUR_KILL_TICKS = 68;
    public static final int DEVOUR_TICKS = 80;
    /** Reach-grab timings: glass breaks, it grabs, then you have QTE_TICKS to struggle free. */
    public static final int REACH_BREAK_TICKS = 9, REACH_GRAB_TICKS = 18, QTE_TICKS = 90, QTE_PRESSES = 15;
    public static final int RETREAT_TICKS = 106;
    private static final double LEAP_RANGE = 14.0;
    private static final double SLOW_RADIUS = 64.0;

    /** Order matters (saved as ordinals): new phases go at the end. */
    public enum Phase { LURE, THUMP, BREAKTHROUGH, HUNT, FEED, EMERGE, LEAP, DEVOUR,
                        REACH, REACH_RELEASE, PULL_IN, RETURN, RETREAT }

    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> GRAB_TARGET =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> CHASING =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.BOOLEAN);
    /** Reach-grab: true = through a mirror, false = through a TV. */
    private static final EntityDataAccessor<Boolean> MIRROR_REACH =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.BOOLEAN);
    /** Reach-grab: where the victim stood when grabbed, and the point on the glass they're dragged to. */
    private static final EntityDataAccessor<Vector3f> DRAG_FROM =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3f> DRAG_TO =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.VECTOR3);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int phaseTicks;
    @Nullable private Player leapTarget;
    @Nullable private ServerPlayer reachVictim;
    private boolean allowDismount;
    /** The TV it came out of (it goes back into it after a kill). */
    @Nullable private BlockPos homeTv;
    /** Reach-grab: the TV or mirror it's reaching through. */
    @Nullable private BlockPos portal;
    private boolean killedSomeone;

    public ScreenEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.setMaxUpStep(1.0f);
        this.xpReward = 0;
        this.setInvulnerable(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 1000.0)
                .add(Attributes.MOVEMENT_SPEED, 0.2)
                .add(Attributes.ATTACK_DAMAGE, 18.0)
                .add(Attributes.FOLLOW_RANGE, 96.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    // ------------------------------------------------------------------ immortal
    @Override
    public boolean hurt(DamageSource source, float amount) {
        // Nothing hurts it. Only /kill, the void and /tvhorror banish can remove it.
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(source, amount);
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    @Override
    public boolean canBeAffected(MobEffectInstance effect) {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    // ------------------------------------------------------------------ AI
    private boolean hunting() { return getPhase() == Phase.HUNT; }

    @Override
    protected void registerGoals() {
        // 0.2 x 1.38 is a little faster than a player sprinting under Slowness III.
        this.goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.38, true) {
            @Override public boolean canUse() { return hunting() && super.canUse(); }
            @Override public boolean canContinueToUse() { return hunting() && super.canContinueToUse(); }
        });
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7) {
            @Override public boolean canUse() { return hunting() && super.canUse(); }
        });
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 24f) {
            @Override public boolean canUse() { return hunting() && super.canUse(); }
        });
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, false) {
            @Override public boolean canUse() { return hunting() && super.canUse(); }
        });
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(PHASE, Phase.HUNT.ordinal());
        this.entityData.define(GRAB_TARGET, -1);
        this.entityData.define(CHASING, false);
        this.entityData.define(MIRROR_REACH, false);
        this.entityData.define(DRAG_FROM, new Vector3f());
        this.entityData.define(DRAG_TO, new Vector3f());
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (PHASE.equals(key)) phaseTicks = 0;
    }

    public Phase getPhase() {
        int p = this.entityData.get(PHASE);
        return p >= 0 && p < Phase.values().length ? Phase.values()[p] : Phase.HUNT;
    }

    public void setPhase(Phase phase) {
        this.entityData.set(PHASE, phase.ordinal());
        this.phaseTicks = 0;
    }

    public int phaseTicks() { return phaseTicks; }
    public int grabTargetId() { return this.entityData.get(GRAB_TARGET); }
    public boolean isChasing() { return this.entityData.get(CHASING); }
    public boolean isMirrorReach() { return this.entityData.get(MIRROR_REACH); }
    public Vec3 dragTo() { Vector3f v = this.entityData.get(DRAG_TO); return new Vec3(v.x, v.y, v.z); }
    public void setHomeTv(@Nullable BlockPos pos) { this.homeTv = pos; }

    public boolean isMenacing() {
        Phase p = getPhase();
        return p == Phase.EMERGE || p == Phase.BREAKTHROUGH || p == Phase.LEAP || p == Phase.DEVOUR
                || p == Phase.REACH || p == Phase.PULL_IN || isChasing();
    }

    /** Called by the TV right before the entity is added to the world. */
    public void beginEmerge() {
        setPhase(Phase.EMERGE);
        setPersistenceRequired();
    }

    // ------------------------------------------------------------------ tick
    @Override
    public void tick() {
        super.tick();
        phaseTicks++;
        if (level().isClientSide) return;

        Phase phase = getPhase();
        switch (phase) {
            case EMERGE, BREAKTHROUGH -> {
                freeze();
                if (phaseTicks >= EMERGE_LEAP_TICKS) startLeap();
            }
            case LEAP -> tickLeap();
            case DEVOUR -> tickDevour();
            case REACH -> tickReach();
            case REACH_RELEASE -> { freeze(); if (phaseTicks >= 16) closePortalAndVanish(); }
            case PULL_IN -> tickPullIn();
            case RETURN -> tickReturn();
            case RETREAT -> tickRetreat();
            default -> { }
        }

        boolean chasing = getPhase() == Phase.HUNT && getTarget() != null;
        if (chasing != isChasing()) this.entityData.set(CHASING, chasing);

        // Everyone nearby is dragged down to a crawl while it's in the world.
        if (tickCount % 10 == 0 && phase != Phase.REACH_RELEASE && phase != Phase.RETREAT) {
            for (Player p : level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(SLOW_RADIUS))) {
                if (p.isCreative() || p.isSpectator()) continue;
                p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 2, true, false, false));
            }
        }
    }

    private void freeze() {
        getNavigation().stop();
        setDeltaMovement(0, Math.min(0, getDeltaMovement().y), 0);
    }

    private void faceTowards(Vec3 p) {
        Vec3 d = p.subtract(position());
        float yaw = (float) (Mth.atan2(d.z, d.x) * (180f / Math.PI)) - 90f;
        setYRot(yaw); setYBodyRot(yaw); setYHeadRot(yaw);
    }

    // ------------------------------------------------------------------ leap
    private void startLeap() {
        setPhase(Phase.LEAP);
        leapTarget = nearestVictim(LEAP_RANGE);
        Vec3 dir;
        double dist;
        if (leapTarget != null) {
            Vec3 d = leapTarget.position().subtract(position());
            dist = Math.sqrt(d.x * d.x + d.z * d.z);
            dir = new Vec3(d.x, 0, d.z).normalize();
            faceTowards(leapTarget.position());
        } else {
            dist = 4;
            dir = Vec3.directionFromRotation(0, getYRot());
        }
        double speed = Mth.clamp(dist * 0.11, 0.5, 1.5);
        setDeltaMovement(dir.x * speed, 0.42 + Math.min(0.25, dist * 0.02), dir.z * speed);
        hasImpulse = true;
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_SONIC_CHARGE, SoundSource.HOSTILE, 2.0f, 0.6f);
    }

    private void tickLeap() {
        getNavigation().stop();
        if (leapTarget != null && leapTarget.isAlive() && !leapTarget.isCreative() && !leapTarget.isSpectator()
                && distanceTo(leapTarget) < 2.4) {
            startDevour(leapTarget);
            return;
        }
        if ((onGround() && phaseTicks > 5) || phaseTicks > 40) {
            leapTarget = null;
            setPhase(Phase.HUNT);
        }
    }

    @Nullable
    private Player nearestVictim(double range) {
        List<Player> players = level().getEntitiesOfClass(Player.class, getBoundingBox().inflate(range),
                p -> p.isAlive() && !p.isCreative() && !p.isSpectator());
        return players.stream().min(Comparator.comparingDouble(this::distanceToSqr)).orElse(null);
    }

    // ------------------------------------------------------------------ devour (every catch is a kill)
    private void startDevour(Player victim) {
        if (getPhase() == Phase.DEVOUR || victim.isPassenger()) return;
        leapTarget = null;
        setPhase(Phase.DEVOUR);
        setDeltaMovement(Vec3.ZERO);
        faceTowards(victim.position());
        allowDismount = false;
        victim.startRiding(this, true);
        this.entityData.set(GRAB_TARGET, victim.getId());
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 2.0f, 0.7f);
    }

    private void tickDevour() {
        freeze();
        Entity victim = getFirstPassenger();
        if ((victim == null || !victim.isAlive()) && phaseTicks < DEVOUR_KILL_TICKS) {
            endDevour();
            return;
        }
        if (phaseTicks == 38 || phaseTicks == 50 || phaseTicks == 62) {
            level().playSound(null, getX(), getY() + 3, getZ(), SoundEvents.GENERIC_EAT, SoundSource.HOSTILE, 2.0f, 0.45f);
            level().playSound(null, getX(), getY() + 3, getZ(), SoundEvents.PLAYER_HURT, SoundSource.HOSTILE, 1.2f, 0.6f);
        }
        if (phaseTicks == DEVOUR_KILL_TICKS && victim instanceof Player p) {
            allowDismount = true;
            p.stopRiding();
            p.hurt(damageSources().mobAttack(this), 10_000f);
            killedSomeone = true;
            level().playSound(null, getX(), getY() + 3, getZ(), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.HOSTILE, 1.5f, 0.5f);
        }
        if (phaseTicks >= DEVOUR_TICKS) endDevour();
    }

    private void endDevour() {
        allowDismount = true;
        ejectPassengers();
        this.entityData.set(GRAB_TARGET, -1);
        setTarget(null);
        if (killedSomeone) startReturn();
        else setPhase(Phase.HUNT);
    }

    // ------------------------------------------------------------------ back into the TV after a kill
    /** After a kill (and /tvhorror retreat): walk back to its TV and crawl in. */
    public void startReturn() {
        killedSomeone = false;
        setTarget(null);
        Phase p = getPhase();
        if (p == Phase.DEVOUR || p == Phase.REACH || p == Phase.REACH_RELEASE || p == Phase.PULL_IN
                || p == Phase.RETREAT) return;
        setPhase(Phase.RETURN);
    }

    @Nullable
    private TvBlockEntity homeTvEntity() {
        if (homeTv == null) return null;
        return level().getBlockEntity(homeTv) instanceof TvBlockEntity tv ? tv : null;
    }

    private void tickReturn() {
        TvBlockEntity tv = homeTvEntity();
        if (tv == null) {                     // no TV to go back to: it sinks away where it stands
            setPhase(Phase.RETREAT);
            return;
        }
        Vec3 spot = tv.modelPoint(TvBlockEntity.SCREEN_CENTER_X, 0, -7.2);
        double d2 = distanceToSqr(spot);
        if (d2 < 1.0 || phaseTicks > 1200) {  // arrived (or took over a minute: just go)
            // turn its back to the room and face the screen
            float yaw = tv.getBlockState().getValue(TvBlock.FACING).getOpposite().toYRot();
            moveTo(spot.x, tv.getBlockPos().getY(), spot.z, yaw, 0f);
            setYHeadRot(yaw);
            setYBodyRot(yaw);
            freeze();
            tv.beginReclaim();
            setPhase(Phase.RETREAT);
            return;
        }
        if (phaseTicks % 20 == 1 || getNavigation().isDone()) {
            getNavigation().moveTo(spot.x, spot.y, spot.z, 1.0);
        }
    }

    private void tickRetreat() {
        freeze();
        if (phaseTicks >= RETREAT_TICKS) {
            TvBlockEntity tv = homeTvEntity();
            if (tv != null && tv.phase() == TvPhase.RECLAIM) tv.finishReclaim();
            else if (level() instanceof ServerLevel sl)
                sl.sendParticles(ParticleTypes.LARGE_SMOKE, getX(), getY() + 0.5, getZ(), 30, 0.3, 0.4, 0.3, 0.02);
            discard();
        }
    }

    // ------------------------------------------------------------------ reach-grab through a TV or mirror
    /**
     * Spawns the creature behind a TV screen or mirror, facing out. An arm smashes through the glass,
     * grabs the victim and drags them in unless they win the struggle (QTE).
     */
    public static void spawnReach(ServerLevel level, Vec3 spot, float yaw, Vec3 glassPoint, BlockPos portal,
                                  boolean mirror, ServerPlayer victim) {
        ScreenEntity c = ModRegistry.SCREEN_ENTITY.get().create(level);
        if (c == null) return;
        c.moveTo(spot.x, spot.y, spot.z, yaw, 0f);
        c.setYHeadRot(yaw);
        c.setYBodyRot(yaw);
        c.setPersistenceRequired();
        c.portal = portal;
        c.reachVictim = victim;
        c.entityData.set(MIRROR_REACH, mirror);
        c.entityData.set(DRAG_TO, new Vector3f((float) glassPoint.x, (float) glassPoint.y, (float) glassPoint.z));
        c.setPhase(Phase.REACH);
        level.addFreshEntity(c);
    }

    private void tickReach() {
        freeze();
        ServerPlayer victim = reachVictim;
        if (victim == null || !victim.isAlive() || victim.hasDisconnected()) {
            releaseVictim(false);
            return;
        }
        if (phaseTicks == REACH_BREAK_TICKS) breakPortalGlass();
        if (phaseTicks == REACH_GRAB_TICKS) {
            Vec3 from = victim.position();
            this.entityData.set(DRAG_FROM, new Vector3f((float) from.x, (float) from.y, (float) from.z));
            allowDismount = false;
            victim.stopRiding();
            victim.startRiding(this, true);
            this.entityData.set(GRAB_TARGET, victim.getId());
            level().playSound(null, victim.getX(), victim.getY(), victim.getZ(), SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 1.6f, 0.8f);
            TvNetwork.startQte(victim, QTE_TICKS, QTE_PRESSES, dragTo());
        }
        if (phaseTicks > REACH_GRAB_TICKS + QTE_TICKS + 15) qteResult(victim, false);   // ran out of time
    }

    /** The victim's struggle result (from the QTE packet, or a timeout). */
    public void qteResult(ServerPlayer player, boolean success) {
        if (getPhase() != Phase.REACH || reachVictim == null || !reachVictim.getUUID().equals(player.getUUID())) return;
        if (phaseTicks < REACH_GRAB_TICKS) return;
        if (success) {
            releaseVictim(true);
        } else {
            setPhase(Phase.PULL_IN);
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 1.2f, 0.6f);
        }
    }

    private void releaseVictim(boolean freed) {
        allowDismount = true;
        ejectPassengers();
        this.entityData.set(GRAB_TARGET, -1);
        if (reachVictim != null && reachVictim.isAlive()) {
            Vector3f f = this.entityData.get(DRAG_FROM);       // put them back on the floor where they stood
            reachVictim.teleportTo(f.x, f.y, f.z);
            reachVictim.setDeltaMovement(Vec3.ZERO);
            reachVictim.fallDistance = 0;
        }
        if (freed && reachVictim != null) {
            reachVictim.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 100, 0, false, false, false));
            level().playSound(null, reachVictim.getX(), reachVictim.getY(), reachVictim.getZ(),
                    SoundEvents.WARDEN_HURT, SoundSource.HOSTILE, 1.5f, 0.6f);
        }
        reachVictim = null;
        setPhase(Phase.REACH_RELEASE);
    }

    private void tickPullIn() {
        freeze();
        if (phaseTicks == 12) {
            Entity victim = getFirstPassenger();
            allowDismount = true;
            ejectPassengers();
            this.entityData.set(GRAB_TARGET, -1);
            if (victim instanceof Player p) {
                p.hurt(damageSources().mobAttack(this), 10_000f);
                level().playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EAT, SoundSource.HOSTILE, 2.0f, 0.4f);
                level().playSound(null, getX(), getY(), getZ(), SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 1.5f, 0.5f);
            }
            reachVictim = null;
        }
        if (phaseTicks >= 20) closePortalAndVanish();
    }

    private void breakPortalGlass() {
        if (portal == null || !(level() instanceof ServerLevel sl)) return;
        if (sl.getBlockEntity(portal) instanceof TvBlockEntity tv) tv.shatter(sl);
        else if (sl.getBlockEntity(portal) instanceof MirrorBlockEntity mirror) mirror.crack();
    }

    private void closePortalAndVanish() {
        if (portal != null && level() instanceof ServerLevel sl) {
            if (sl.getBlockEntity(portal) instanceof TvBlockEntity tv && tv.phase() == TvPhase.AMBUSH) tv.vanish();
            else if (sl.getBlockEntity(portal) instanceof MirrorBlockEntity mirror) mirror.endHaunt();
        }
        discard();
    }

    // ------------------------------------------------------------------ holding a victim
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        Phase phase = getPhase();
        if (phase == Phase.DEVOUR) {
            boolean lifted = phaseTicks >= 30;
            double forward = lifted ? 0.85 : 1.0;
            double up = lifted ? 2.2 : 1.15;
            if (lifted && phaseTicks < DEVOUR_KILL_TICKS) up += Math.sin(phaseTicks * 0.9) * 0.05;
            Vec3 look = Vec3.directionFromRotation(0, yBodyRot);
            move.accept(passenger, getX() + look.x * forward, getY() + up, getZ() + look.z * forward);
            return;
        }
        if (phase == Phase.REACH || phase == Phase.PULL_IN) {
            Vector3f f = this.entityData.get(DRAG_FROM);
            Vec3 from = new Vec3(f.x, f.y, f.z);
            Vec3 glass = dragTo();
            Vec3 out = new Vec3(getX() - glass.x, 0, getZ() - glass.z);    // from the glass out into the room
            Vec3 normal = out.lengthSqr() > 1e-4 ? out.normalize() : Vec3.directionFromRotation(0, yBodyRot);
            // drag them until their face is against the glass
            Vec3 to = new Vec3(glass.x, from.y, glass.z).add(normal.scale(0.45));   // stay on the floor
            double p;
            if (phase == Phase.REACH) {
                p = Mth.clamp((phaseTicks - REACH_GRAB_TICKS) / (double) QTE_TICKS, 0, 1) * 0.85;
                p += Math.sin(phaseTicks * 1.3) * 0.01;                     // jerky tugging
                move.accept(passenger, Mth.lerp(p, from.x, to.x), Mth.lerp(p, from.y, to.y), Mth.lerp(p, from.z, to.z));
            } else {
                double q = Mth.clamp(phaseTicks / 12.0, 0, 1);                // and then through it
                Vec3 start = from.lerp(to, 0.85);
                Vec3 end = new Vec3(glass.x, glass.y - 0.9, glass.z).subtract(normal.scale(0.6));
                Vec3 pos = start.lerp(end, q);
                move.accept(passenger, pos.x, pos.y, pos.z);
            }
            return;
        }
        super.positionRider(passenger, move);
    }

    /** Where a held player ends up when it lets go. */
    @Override
    public Vec3 getDismountLocationForPassenger(net.minecraft.world.entity.LivingEntity passenger) {
        Phase p = getPhase();
        if (p == Phase.REACH || p == Phase.REACH_RELEASE || p == Phase.PULL_IN) {
            Vector3f f = this.entityData.get(DRAG_FROM);
            return new Vec3(f.x, f.y, f.z);                      // back where they were standing
        }
        if (p == Phase.DEVOUR) {
            Vec3 look = Vec3.directionFromRotation(0, yBodyRot);
            return new Vec3(getX() + look.x * 1.2, getY(), getZ() + look.z * 1.2);
        }
        return super.getDismountLocationForPassenger(passenger);
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        Phase p = getPhase();
        return (p == Phase.DEVOUR || p == Phase.REACH) && getPassengers().isEmpty();
    }

    @Override
    public boolean shouldRiderSit() {
        return false;
    }

    /** Checked by CommonEvents: a grabbed player can't crouch out of its arms. */
    public boolean holdsPassenger() {
        Phase p = getPhase();
        return (p == Phase.DEVOUR || p == Phase.REACH || p == Phase.PULL_IN) && !allowDismount;
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (target instanceof Player p && !p.isCreative() && !p.isSpectator() && hunting()) {
            startDevour(p);
            return true;
        }
        triggerAnim("main", "attack");
        return super.doHurtTarget(target);
    }

    @Override
    public boolean isPushable() {
        return hunting() && super.isPushable();
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    protected SoundEvent getAmbientSound() { return SoundEvents.WARDEN_AMBIENT; }

    @Override
    public int getAmbientSoundInterval() { return 160; }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.WARDEN_HURT; }

    @Override
    protected SoundEvent getDeathSound() { return SoundEvents.WARDEN_DEATH; }

    @Override
    protected float getSoundVolume() { return 1.5f; }

    @Override
    public float getVoicePitch() { return 0.6f; }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        Phase p = getPhase();
        if (p == Phase.LEAP || p == Phase.DEVOUR) p = Phase.HUNT;
        tag.putInt("Phase", p.ordinal());
        tag.putInt("PhaseTicks", phaseTicks);
        if (homeTv != null) tag.put("HomeTv", NbtUtils.writeBlockPos(homeTv));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Phase")) {
            int p = tag.getInt("Phase");
            Phase ph = (p >= 0 && p < Phase.values().length) ? Phase.values()[p] : Phase.HUNT;
            // a reach-grab can't resume after a reload: it just goes away
            if (ph == Phase.REACH || ph == Phase.REACH_RELEASE || ph == Phase.PULL_IN) ph = Phase.RETREAT;
            this.entityData.set(PHASE, ph.ordinal());
        }
        phaseTicks = tag.getInt("PhaseTicks");
        if (tag.contains("HomeTv")) homeTv = NbtUtils.readBlockPos(tag.getCompound("HomeTv"));
        setInvulnerable(true);
    }

    // ------------------------------------------------------------------ GeckoLib
    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 6, state -> switch (getPhase()) {
                    case LURE -> state.setAndContinue(LURE);
                    case THUMP -> state.setAndContinue(THUMP);
                    case FEED -> state.setAndContinue(FEED);
                    case EMERGE, BREAKTHROUGH -> state.setAndContinue(EMERGE);
                    case LEAP -> state.setAndContinue(LEAP);
                    case DEVOUR -> state.setAndContinue(DEVOUR);
                    case REACH, PULL_IN -> state.setAndContinue(isMirrorReach() ? REACH_MIRROR : REACH_TV);
                    case REACH_RELEASE -> state.setAndContinue(REACH_RELEASE);
                    case RETREAT -> state.setAndContinue(RETREAT);
                    case RETURN -> state.setAndContinue(state.isMoving() ? WALK : IDLE);
                    case HUNT -> state.setAndContinue(state.isMoving() ? (isChasing() ? STALK : WALK) : IDLE);
                })
                .triggerableAnim("attack", ATTACK)
                .setSoundKeyframeHandler(event -> {
                    String name = event.getKeyframeData().getSound();
                    SoundEvent sound;
                    float pitch = 0.8f;
                    switch (name) {
                        case "screen_smash", "glass_crunch" -> sound = SoundEvents.GLASS_BREAK;
                        case "screen_thump" -> sound = SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR;
                        case "scream" -> { sound = SoundEvents.WARDEN_ROAR; pitch = 1.1f; }
                        default -> sound = null;
                    }
                    if (sound != null) {
                        level().playLocalSound(getX(), getY(), getZ(), sound, SoundSource.HOSTILE, 1.5f, pitch, false);
                    }
                }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
}
