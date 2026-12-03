package com.beyondsolo.registry;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.npc.TravelerEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, BeyondSolo.MOD_ID);

    /** The traveller of an escort request. */
    public static final DeferredHolder<EntityType<?>, EntityType<TravelerEntity>> TRAVELER = ENTITY_TYPES.register("traveler",
            () -> EntityType.Builder.<TravelerEntity>of(TravelerEntity::new, MobCategory.MISC)
                    .sized(0.6f, 1.95f).eyeHeight(1.62f).clientTrackingRange(10).build("traveler"));

    /** The boss at the end of a gate's cave. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.beyondsolo.gate.GateBossEntity>> GATE_BOSS = ENTITY_TYPES.register("gate_boss",
            () -> EntityType.Builder.<com.beyondsolo.gate.GateBossEntity>of(com.beyondsolo.gate.GateBossEntity::new, MobCategory.MONSTER)
                    .sized(1.7f, 3.3f).eyeHeight(2.9f).fireImmune().clientTrackingRange(12).build("gate_boss"));

    /** The Hollow Arbiter, the giant at the end of the awakening trial. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.beyondsolo.awakening.ArbiterEntity>> ARBITER = ENTITY_TYPES.register("arbiter",
            () -> EntityType.Builder.<com.beyondsolo.awakening.ArbiterEntity>of(com.beyondsolo.awakening.ArbiterEntity::new, MobCategory.MONSTER)
                    .sized(3.4f, 10.5f).eyeHeight(9.2f).fireImmune().clientTrackingRange(16).build("arbiter"));

    /** A wolf of a wildcaller's pack (Call of the Pack). */
    public static final DeferredHolder<EntityType<?>, EntityType<com.beyondsolo.skill.PackWolf>> PACK_WOLF = ENTITY_TYPES.register("pack_wolf",
            () -> EntityType.Builder.<com.beyondsolo.skill.PackWolf>of(com.beyondsolo.skill.PackWolf::new, MobCategory.CREATURE)
                    .sized(0.8f, 0.95f).eyeHeight(0.8f).clientTrackingRange(10).build("pack_wolf"));

    /** What skills tear out of the ground is drawn from: only ever in a client's own level, never spawned or saved. */
    public static final DeferredHolder<EntityType<?>, EntityType<com.beyondsolo.skill.SkillMatterEntity>> SKILL_MATTER = ENTITY_TYPES.register("skill_matter",
            () -> EntityType.Builder.<com.beyondsolo.skill.SkillMatterEntity>of(com.beyondsolo.skill.SkillMatterEntity::new, MobCategory.MISC)
                    .sized(0.25f, 0.25f).noSave().noSummon().fireImmune().clientTrackingRange(1).build("skill_matter"));

    @SubscribeEvent
    static void attributes(EntityAttributeCreationEvent event) {
        event.put(PACK_WOLF.get(), com.beyondsolo.skill.PackWolf.attributes().build());
        event.put(TRAVELER.get(), TravelerEntity.attributes().build());
        event.put(GATE_BOSS.get(), com.beyondsolo.gate.GateBossEntity.attributes().build());
        event.put(ARBITER.get(), com.beyondsolo.awakening.ArbiterEntity.attributes().build());
    }

    private ModEntities() {}
}
