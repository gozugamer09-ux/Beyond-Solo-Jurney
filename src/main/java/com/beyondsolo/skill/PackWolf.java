package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.registry.ModEntities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A wolf of a wildcaller's pack ({@link SubclassActions#callOfThePack}): the System's own beast, not a tamed vanilla
 * wolf. It runs at its master's side for the skill's time and goes for whatever its master strikes (a blade, an
 * arrow, a skill) or whatever strikes its master; without either, for the monsters near. It bites hard, and its health
 * and bite keep pace with the creatures of its master's level ({@code system.Balance#summonHealth}). It is a tamed
 * animal like any other summoned beast, so the wildcaller's passives (Pack Tactics, Alpha, Wild Heart, Rallying
 * Howl) reach it. The hound's model and moves (tools/gen_enemy_assets.py), in its own coat (tools/gen_pack_wolf.py).
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public class PackWolf extends TamableAnimal implements GeoEntity {
    /** How long a foe stays the pack's prey after its master's blow (or its blow on its master). */
    public static final int MARK_TICKS = 100;
    /** How far from its wolf the prey can be. */
    private static final double PREY_REACH = 32;
    /** How near a monster must come for the pack to go for it unbidden (a vanilla wolf's reach for skeletons). */
    private static final double NEAR = 16;

    /** Per master: what they last struck, or were struck by, and when. */
    private static final Map<UUID, Mark> MARKS = new HashMap<>();

    private record Mark(UUID target, long at) {}

    private static final String BASE = "animation.beyondsolo.gloomfang.";
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop(BASE + "idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop(BASE + "walk");
    private static final RawAnimation DEATH = RawAnimation.begin().thenPlayAndHold(BASE + "death");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public PackWolf(EntityType<? extends PackWolf> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40)
                .add(Attributes.MOVEMENT_SPEED, 0.36)
                .add(Attributes.ATTACK_DAMAGE, 8)
                .add(Attributes.FOLLOW_RANGE, PREY_REACH)
                .add(Attributes.ARMOR, 4)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.3)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    /** A wolf of this hunter's pack, at full health, gone home at {@code expires} (game time). Not yet in the world. */
    public static @Nullable PackWolf create(ServerPlayer master, double health, double bite, long expires) {
        PackWolf wolf = ModEntities.PACK_WOLF.get().create(master.serverLevel());
        if (wolf == null) return null;
        wolf.setTame(true, false);
        wolf.setOwnerUUID(master.getUUID());
        wolf.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        wolf.getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(bite);
        wolf.setHealth(wolf.getMaxHealth());
        wolf.addTag(SubclassActions.SUMMON_TAG);
        wolf.getPersistentData().putLong(SubclassActions.SUMMON_EXPIRES, expires);
        return wolf;
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new FloatGoal(this));
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.35, true));
        goalSelector.addGoal(6, new FollowOwnerGoal(this, 1.25, 8f, 3f));
        goalSelector.addGoal(8, new WaterAvoidingRandomStrollGoal(this, 1.0));
        goalSelector.addGoal(9, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(10, new RandomLookAroundGoal(this));
        targetSelector.addGoal(1, new PreyGoal());
        targetSelector.addGoal(2, new HurtByTargetGoal(this).setAlertOthers());
        targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(this, Mob.class, 10, true, false,
                e -> e instanceof Enemy && !friendOf(e)) {
            @Override
            protected net.minecraft.world.phys.AABB getTargetSearchArea(double range) {
                return super.getTargetSearchArea(Math.min(range, NEAR)); // the long reach is for its master's prey only
            }
        });
    }

    // ------------------------------------------------------------------ whom it hunts

    /**
     * What its master struck last, or was struck by, in the last few seconds and near enough; in a duel, else the rival;
     * null for nothing.
     */
    public @Nullable LivingEntity prey() {
        UUID owner = getOwnerUUID();
        Mark mark = owner == null ? null : MARKS.get(owner);
        if (mark == null || level().getGameTime() - mark.at() > MARK_TICKS || !(level() instanceof ServerLevel level)) {
            LivingEntity rival = getOwner() instanceof ServerPlayer master ? PlayerDuels.rivalOf(master) : null;
            return rival != null && distanceToSqr(rival) < PREY_REACH * PREY_REACH ? rival : null;
        }
        Entity e = level.getEntity(mark.target());
        if (!(e instanceof LivingEntity prey) || prey == this || !prey.isAlive() || friendOf(prey)) return null;
        return distanceToSqr(prey) < PREY_REACH * PREY_REACH ? prey : null;
    }

    /**
     * Its master, the master's other beasts and shadows: never bitten. Nor any other hunter (like a shadow, it hunts
     * creatures), but its master's rival in a duel ({@code duel.PlayerDuels}).
     */
    public boolean friendOf(LivingEntity e) {
        UUID owner = getOwnerUUID();
        if (owner == null) return false;
        if (owner.equals(e.getUUID()) || e instanceof OwnableEntity o && owner.equals(o.getOwnerUUID())) return true;
        return e instanceof Player && !PlayerDuels.foes(this, e);
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return !friendOf(target) && super.canAttack(target);
    }

    @Override
    public boolean wantsToAttack(LivingEntity target, LivingEntity owner) {
        return !friendOf(target);
    }

    /**
     * Remembers, per hunter, what they hit (a blow, an arrow or a skill: whatever damage is theirs) and what hit them,
     * for their pack to go for.
     */
    @SubscribeEvent
    static void onDamage(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || event.getNewDamage() <= 0) return;
        Entity by = event.getSource().getEntity();
        long now = victim.level().getGameTime();
        if (by instanceof ServerPlayer master && victim != master) {
            MARKS.put(master.getUUID(), new Mark(victim.getUUID(), now));
        } else if (victim instanceof ServerPlayer master && by instanceof LivingEntity && by != master) {
            MARKS.put(master.getUUID(), new Mark(by.getUUID(), now));
        }
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        MARKS.remove(event.getEntity().getUUID());
    }

    /** Goes for its master's prey, and turns to the new one when the master strikes another. */
    private final class PreyGoal extends TargetGoal {
        PreyGoal() {
            super(PackWolf.this, false);
            setFlags(EnumSet.of(Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            LivingEntity prey = prey();
            if (prey == null || prey == getTarget()) return false;
            targetMob = prey;
            return true;
        }

        @Override
        public void start() {
            mob.setTarget(targetMob);
            super.start();
        }

        @Override
        public void tick() {
            LivingEntity prey = prey();
            if (prey != null && prey != mob.getTarget()) mob.setTarget(prey);
        }
    }

    // ------------------------------------------------------------------ its bite

    @Override
    public boolean doHurtTarget(Entity target) {
        boolean hit = super.doHurtTarget(target);
        if (hit) {
            triggerAnim("attack", random.nextInt(3) == 0 ? "pounce" : "bite");
            playSound(SoundEvents.WOLF_GROWL, 0.6f, 1.1f + random.nextFloat() * 0.2f);
        }
        return hit;
    }

    /** Its howl when it answers the call. */
    public void howl() {
        triggerAnim("attack", "howl");
    }

    // ------------------------------------------------------------------ a summoned beast, not a pet

    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    @Override
    public @Nullable AgeableMob getBreedOffspring(ServerLevel level, AgeableMob other) {
        return null;
    }

    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return getTarget() != null ? SoundEvents.WOLF_GROWL : random.nextInt(3) == 0 ? SoundEvents.WOLF_PANT : SoundEvents.WOLF_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.WOLF_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.WOLF_DEATH;
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.WOLF_STEP, 0.15f, 1f);
    }

    // ------------------------------------------------------------------ GeckoLib

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 4, state -> {
            if (isDeadOrDying()) return state.setAndContinue(DEATH);
            return state.setAndContinue(state.isMoving() ? WALK : IDLE);
        }));
        controllers.add(new AnimationController<>(this, "attack", 2, state -> PlayState.STOP)
                .triggerableAnim("bite", RawAnimation.begin().thenPlay(BASE + "bite"))
                .triggerableAnim("pounce", RawAnimation.begin().thenPlay(BASE + "pounce"))
                .triggerableAnim("howl", RawAnimation.begin().thenPlay(BASE + "howl")));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
