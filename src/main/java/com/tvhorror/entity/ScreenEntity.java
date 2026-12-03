package com.tvhorror.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
    public static final RawAnimation ATTACK = RawAnimation.begin().thenPlay(A + "attack");

    /** Crawl-out: after this many ticks it is half-way out of the screen and leaps (6 s). */
    public static final int EMERGE_LEAP_TICKS = 120;
    /** Devour sequence: embrace, lift, three bites. The victim dies at 3.4 s. */
    public static final int DEVOUR_KILL_TICKS = 68;
    public static final int DEVOUR_TICKS = 80;
    private static final double LEAP_RANGE = 14.0;
    private static final double SLOW_RADIUS = 64.0;

    /** Order matters (saved as ordinals): new phases go at the end. */
    public enum Phase { LURE, THUMP, BREAKTHROUGH, HUNT, FEED, EMERGE, LEAP, DEVOUR }

    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.INT);
    /** Entity id of the player being devoured (-1 = none). Clients use it for the jumpscare + camera. */
    private static final EntityDataAccessor<Integer> GRAB_TARGET =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.INT);
    /** True while it is hunting someone. Clients use it for the fog / VHS effect. */
    private static final EntityDataAccessor<Boolean> CHASING =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.BOOLEAN);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    /** Ticks in the current phase. Counted on both sides (clients reset it when the phase changes). */
    private int phaseTicks;
    @Nullable private Player leapTarget;
    private boolean allowDismount;

    public ScreenEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.setMaxUpStep(1.0f);
        this.xpReward = 30;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 300.0)
                .add(Attributes.MOVEMENT_SPEED, 0.2)       // slow, deliberate (about half a player's walk)
                .add(Attributes.ATTACK_DAMAGE, 18.0)
                .add(Attributes.FOLLOW_RANGE, 96.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    // ------------------------------------------------------------------ AI
    private boolean hunting() { return getPhase() == Phase.HUNT; }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.15, true) {
            @Override public boolean canUse() { return hunting() && super.canUse(); }
            @Override public boolean canContinueToUse() { return hunting() && super.canContinueToUse(); }
        });
        this.goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 0.7) {
            @Override public boolean canUse() { return hunting() && super.canUse(); }
        });
        this.goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 24f) {
            @Override public boolean canUse() { return hunting() && super.canUse(); }
        });
        // It doesn't need line of sight. Hiding doesn't work.
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, false));
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(PHASE, Phase.HUNT.ordinal());
        this.entityData.define(GRAB_TARGET, -1);
        this.entityData.define(CHASING, false);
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

    /** True while it's crawling out, leaping, eating someone or hunting: drives the client fog/VHS effect. */
    public boolean isMenacing() {
        Phase p = getPhase();
        return p == Phase.EMERGE || p == Phase.BREAKTHROUGH || p == Phase.LEAP || p == Phase.DEVOUR || isChasing();
    }

    /** Called by the TV right before the entity is added to the world. */
    public void beginEmerge() {
        setPhase(Phase.EMERGE);
        setPersistenceRequired();
        setInvulnerable(true);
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
            default -> { }
        }

        boolean chasing = phase == Phase.HUNT && getTarget() != null;
        if (chasing != isChasing()) this.entityData.set(CHASING, chasing);

        // Everyone nearby is dragged down to a crawl while it's in the world.
        if (tickCount % 10 == 0) {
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

    // ------------------------------------------------------------------ leap
    private void startLeap() {
        setInvulnerable(false);
        setPhase(Phase.LEAP);
        leapTarget = nearestVictim(LEAP_RANGE);
        Vec3 dir;
        double dist;
        if (leapTarget != null) {
            Vec3 d = leapTarget.position().subtract(position());
            dist = Math.sqrt(d.x * d.x + d.z * d.z);
            dir = new Vec3(d.x, 0, d.z).normalize();
            float yaw = (float) (Mth.atan2(d.z, d.x) * (180f / Math.PI)) - 90f;
            setYRot(yaw); setYBodyRot(yaw); setYHeadRot(yaw);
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
        setInvulnerable(true);
        setDeltaMovement(Vec3.ZERO);
        // face the victim
        Vec3 d = victim.position().subtract(position());
        float yaw = (float) (Mth.atan2(d.z, d.x) * (180f / Math.PI)) - 90f;
        setYRot(yaw); setYBodyRot(yaw); setYHeadRot(yaw);
        allowDismount = false;
        victim.startRiding(this, true);
        this.entityData.set(GRAB_TARGET, victim.getId());
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.WARDEN_ROAR, SoundSource.HOSTILE, 2.0f, 0.7f);
    }

    private void tickDevour() {
        freeze();
        Entity victim = getFirstPassenger();
        if (victim == null || !victim.isAlive()) {
            if (phaseTicks < DEVOUR_KILL_TICKS) { endDevour(); return; }
        }
        if (phaseTicks == 38 || phaseTicks == 50 || phaseTicks == 62) {
            level().playSound(null, getX(), getY() + 3, getZ(), SoundEvents.GENERIC_EAT, SoundSource.HOSTILE, 2.0f, 0.45f);
            level().playSound(null, getX(), getY() + 3, getZ(), SoundEvents.PLAYER_HURT, SoundSource.HOSTILE, 1.2f, 0.6f);
        }
        if (phaseTicks == DEVOUR_KILL_TICKS && victim instanceof Player p) {
            allowDismount = true;
            p.stopRiding();
            p.hurt(damageSources().mobAttack(this), 10_000f);
            level().playSound(null, getX(), getY() + 3, getZ(), SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.HOSTILE, 1.5f, 0.5f);
        }
        if (phaseTicks >= DEVOUR_TICKS) endDevour();
    }

    private void endDevour() {
        allowDismount = true;
        ejectPassengers();
        this.entityData.set(GRAB_TARGET, -1);
        setInvulnerable(false);
        setTarget(null);
        setPhase(Phase.HUNT);
    }

    /** Hold the victim in its arms: at chest height for the embrace, then up at its face. */
    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        if (getPhase() != Phase.DEVOUR) {
            super.positionRider(passenger, move);
            return;
        }
        boolean lifted = phaseTicks >= 30;
        double forward = lifted ? 0.85 : 1.0;
        double up = lifted ? 2.2 : 1.15;
        if (lifted && phaseTicks < DEVOUR_KILL_TICKS) up += Math.sin(phaseTicks * 0.9) * 0.05; // struggling
        Vec3 look = Vec3.directionFromRotation(0, yBodyRot);
        move.accept(passenger, getX() + look.x * forward, getY() + up, getZ() + look.z * forward);
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPhase() == Phase.DEVOUR && getPassengers().isEmpty();
    }

    @Override
    public boolean shouldRiderSit() {
        return false;
    }

    /** Checked by CommonEvents: a devoured player can't crouch out of its arms. */
    public boolean holdsPassenger() {
        return getPhase() == Phase.DEVOUR && !allowDismount;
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
        // a world saved mid-sequence resumes as a normal hunt
        if (p == Phase.LEAP || p == Phase.DEVOUR) p = Phase.HUNT;
        tag.putInt("Phase", p.ordinal());
        tag.putInt("PhaseTicks", phaseTicks);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Phase")) {
            int p = tag.getInt("Phase");
            this.entityData.set(PHASE, (p >= 0 && p < Phase.values().length) ? p : Phase.HUNT.ordinal());
        }
        phaseTicks = tag.getInt("PhaseTicks");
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
                    case HUNT -> state.setAndContinue(state.isMoving() ? (isChasing() ? STALK : WALK) : IDLE);
                })
                .triggerableAnim("attack", ATTACK)
                // Sound keyframes baked into the animations (vanilla placeholders; swap in your own sounds).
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
