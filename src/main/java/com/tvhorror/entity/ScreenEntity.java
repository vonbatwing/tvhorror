package com.tvhorror.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

public class ScreenEntity extends Monster implements GeoEntity {

    private static final String A = "animation.screen_entity.";
    public static final RawAnimation IDLE = RawAnimation.begin().thenLoop(A + "idle");
    public static final RawAnimation WALK = RawAnimation.begin().thenLoop(A + "walk");
    public static final RawAnimation CHASE = RawAnimation.begin().thenLoop(A + "chase");
    public static final RawAnimation LURE = RawAnimation.begin().thenLoop(A + "lure");
    public static final RawAnimation THUMP = RawAnimation.begin().thenLoop(A + "screen_thump");
    public static final RawAnimation BREAKTHROUGH = RawAnimation.begin().thenPlay(A + "breakthrough").thenLoop(A + "idle");
    public static final RawAnimation FEED = RawAnimation.begin().thenLoop(A + "feed");
    public static final RawAnimation ATTACK = RawAnimation.begin().thenPlay(A + "attack");
    public static final RawAnimation TO_FINGERS = RawAnimation.begin().thenPlay(A + "hands_to_fingers");
    public static final RawAnimation TO_SPIKES = RawAnimation.begin().thenPlay(A + "fingers_to_spikes");

    /** Length of the breakthrough animation (4.4 s). */
    public static final int BREAKTHROUGH_TICKS = 88;

    public enum Phase { LURE, THUMP, BREAKTHROUGH, HUNT, FEED }

    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(ScreenEntity.class, EntityDataSerializers.INT);

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int phaseTicks;

    public ScreenEntity(EntityType<? extends Monster> type, Level level) {
        super(type, level);
        this.setMaxUpStep(1.5f);
        this.xpReward = 30;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 300.0)
                .add(Attributes.MOVEMENT_SPEED, 0.42)
                .add(Attributes.ATTACK_DAMAGE, 18.0)
                .add(Attributes.FOLLOW_RANGE, 96.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.6, true) {
            @Override
            public boolean canUse() { return getPhase() == Phase.HUNT && super.canUse(); }

            @Override
            public boolean canContinueToUse() { return getPhase() == Phase.HUNT && super.canContinueToUse(); }
        });
        // Hiding doesn't work: it doesn't need line of sight to keep tracking you.
        this.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(this, Player.class, false));
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(PHASE, Phase.HUNT.ordinal());
    }

    public Phase getPhase() { return Phase.values()[this.entityData.get(PHASE)]; }

    public void setPhase(Phase phase) {
        this.entityData.set(PHASE, phase.ordinal());
        this.phaseTicks = 0;
    }

    /** Called by the TV right before the entity is added to the world. */
    public void beginBreakthrough() {
        setPhase(Phase.BREAKTHROUGH);
        setPersistenceRequired();
        setInvulnerable(true);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        phaseTicks++;
        if (getPhase() == Phase.BREAKTHROUGH) {
            getNavigation().stop();
            setDeltaMovement(0, getDeltaMovement().y, 0);
            if (phaseTicks >= BREAKTHROUGH_TICKS) {
                setInvulnerable(false);
                setPhase(Phase.HUNT);
            }
        }
    }

    @Override
    public boolean isPushable() {
        return getPhase() != Phase.BREAKTHROUGH && super.isPushable();
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        triggerAnim("main", "attack");
        return super.doHurtTarget(target);
    }

    @Override
    protected SoundEvent getAmbientSound() { return SoundEvents.WARDEN_AMBIENT; }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.WARDEN_HURT; }

    @Override
    protected SoundEvent getDeathSound() { return SoundEvents.WARDEN_DEATH; }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Phase", getPhase().ordinal());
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
        controllers.add(new AnimationController<>(this, "main", 4, state -> switch (getPhase()) {
                    case LURE -> state.setAndContinue(LURE);
                    case THUMP -> state.setAndContinue(THUMP);
                    case BREAKTHROUGH -> state.setAndContinue(BREAKTHROUGH);
                    case FEED -> state.setAndContinue(FEED);
                    case HUNT -> state.setAndContinue(state.isMoving()
                            ? (isAggressive() ? CHASE : WALK) : IDLE);
                })
                .triggerableAnim("attack", ATTACK)
                .triggerableAnim("to_fingers", TO_FINGERS)
                .triggerableAnim("to_spikes", TO_SPIKES)
                // Sound keyframes baked into the animations (vanilla placeholders; swap in your own sounds).
                .setSoundKeyframeHandler(event -> {
                    SoundEvent sound = switch (event.getKeyframeData().getSound()) {
                        case "screen_smash", "glass_crunch" -> SoundEvents.GLASS_BREAK;
                        case "screen_thump" -> SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR;
                        case "scream" -> SoundEvents.WARDEN_ROAR;
                        default -> null;
                    };
                    if (sound != null) {
                        level().playLocalSound(getX(), getY(), getZ(), sound, SoundSource.HOSTILE, 1.0f, 0.8f, false);
                    }
                }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() { return cache; }
}
