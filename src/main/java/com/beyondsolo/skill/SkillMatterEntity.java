package com.beyondsolo.skill;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/**
 * What the rock, ice and earth skills tear out of the ground is drawn from ({@code client/skill/SkillMatter}): an
 * entity that only ever exists in a client's own level, so the pieces are drawn in the entity pass and are lit,
 * fogged and shadowed like the world around them, by the game and by shader packs alike. It is never spawned on a
 * server, never saved, has no body to touch and moves with the player it is drawn for.
 */
public class SkillMatterEntity extends Entity {
    private AABB reach;

    public SkillMatterEntity(EntityType<?> type, Level level) {
        super(type, level);
        noPhysics = true;
        noCulling = true;
    }

    /** Where its pieces are, so that it is drawn whenever any of them may be in view. */
    public void reach(AABB box) {
        reach = box;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return reach != null ? reach : super.getBoundingBoxForCulling();
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return true;
    }

    @Override
    public void tick() {
        // moved by the client that drew it there
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean displayFireAnimation() {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}
