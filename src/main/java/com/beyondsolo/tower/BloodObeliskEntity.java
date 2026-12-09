package com.beyondsolo.tower;

import com.beyondsolo.isle.IsleRaids;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * A blood obelisk of the Crimson Citadel: a black spire with a crimson heart turning over it. While it stands it raises
 * the floor's creatures and pulses out at whoever comes close ({@link TowerRun}). It breaks after a number of blows (any
 * blow counts as one, a hunter's, a shadow's or a summon's: it is reaching it that matters); nothing else harms it.
 * Never saved with the world: a run's obelisks last only as long as its floor.
 */
public class BloodObeliskEntity extends Mob implements Enemy {
    private static final EntityDataAccessor<Integer> BLOWS = SynchedEntityData.defineId(BloodObeliskEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> NEEDED = SynchedEntityData.defineId(BloodObeliskEntity.class, EntityDataSerializers.INT);
    /** A sweep or a volley in the same moment is one blow. */
    static final int BLOW_GAP = 4;
    private static final DustParticleOptions BLOOD = new DustParticleOptions(new Vector3f(1f, 0.18f, 0.25f), 1.3f);

    private long lastBlow = -100;

    public BloodObeliskEntity(EntityType<? extends Mob> type, Level level) {
        super(type, level);
        setNoAi(true);
        setNoGravity(true);
        setPersistenceRequired();
        xpReward = 0;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 100)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.MOVEMENT_SPEED, 0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(BLOWS, 0);
        b.define(NEEDED, 1);
    }

    /** It breaks after {@code needed} blows. */
    public void configure(int needed) {
        entityData.set(NEEDED, Math.max(1, needed));
        entityData.set(BLOWS, 0);
        setCustomName(Component.translatable("entity.beyondsolo.blood_obelisk"));
        setCustomNameVisible(false);
    }

    public int blows() { return entityData.get(BLOWS); }
    public int needed() { return entityData.get(NEEDED); }

    /** How much of it is left, 1..0. */
    public float left() {
        return 1f - blows() / (float) Math.max(1, needed());
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isRemoved()) return false;
        // a command's kill: it breaks as if struck down
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            shatter();
            return true;
        }
        Entity by = source.getEntity();
        if (!IsleRaids.hunterSide(by)) return false;
        long now = level().getGameTime();
        if (now - lastBlow < BLOW_GAP) return false;
        lastBlow = now;
        int blows = Math.min(needed(), blows() + 1);
        entityData.set(BLOWS, blows);
        ServerLevel server = (ServerLevel) level();
        server.broadcastDamageEvent(this, source);
        server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.CRYING_OBSIDIAN.defaultBlockState()), getX(), getY() + 1.4, getZ(), 12,
                0.35, 0.6, 0.35, 0.15);
        server.sendParticles(BLOOD, getX(), getY() + 2.9, getZ(), 8, 0.25, 0.25, 0.25, 0);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.HOSTILE, 1.6f, 0.5f + 0.4f * blows / needed());
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.DEEPSLATE_BRICKS_HIT, SoundSource.HOSTILE, 1.4f, 0.6f);
        if (blows >= needed()) shatter();
        return true;
    }

    /** It breaks: stone and blood thrown out, its light gone. */
    void shatter() {
        if (!(level() instanceof ServerLevel server) || isRemoved()) return;
        Vec3 at = position().add(0, 1.6, 0);
        server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.CRYING_OBSIDIAN.defaultBlockState()), at.x, at.y, at.z, 60, 0.5, 1.0, 0.5, 0.3);
        server.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.POLISHED_BLACKSTONE.defaultBlockState()), at.x, at.y - 1, at.z, 30, 0.6, 0.4, 0.6, 0.2);
        server.sendParticles(BLOOD, at.x, at.y + 1.2, at.z, 40, 0.6, 0.8, 0.6, 0);
        server.sendParticles(ParticleTypes.EXPLOSION, at.x, at.y, at.z, 2, 0.3, 0.6, 0.3, 0);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.HOSTILE, 2.4f, 0.5f);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.2f, 0.8f);
        server.playSound(null, getX(), getY(), getZ(), SoundEvents.WITHER_BREAK_BLOCK, SoundSource.HOSTILE, 0.6f, 1.4f);
        discard();
    }

    @Override
    public void tick() {
        super.tick();
        setDeltaMovement(Vec3.ZERO);
        if (level() instanceof ServerLevel server && tickCount % 5 == 0) {
            // blood rising off it, faster as it cracks
            if (random.nextFloat() < 0.4f + 0.6f * (1 - left())) {
                server.sendParticles(BLOOD, getX() + (random.nextDouble() - 0.5) * 0.9, getY() + 0.4 + random.nextDouble() * 2.4,
                        getZ() + (random.nextDouble() - 0.5) * 0.9, 1, 0, 0.05, 0, 0);
            }
        }
    }

    @Override
    public void die(DamageSource source) {
        // never dies the plain way
        shatter();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(Entity entity) {}

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) && !IsleRaids.hunterSide(source.getEntity());
    }
}
