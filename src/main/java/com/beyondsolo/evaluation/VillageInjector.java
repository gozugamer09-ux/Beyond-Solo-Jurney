package com.beyondsolo.evaluation;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.Config;
import com.beyondsolo.association.HallPoolElement;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Makes the Hunter Association's hall ({@code association.HallPoolElement}) the town centre of every vanilla village
 * type, so every village is built round it, and puts the small open-air Evaluation Zone of older worlds in their
 * building pools if {@code world.pavilionWeight} asks for it. Structure mods that reuse vanilla village pools pick them
 * up too.
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class VillageInjector {
    public static final String EVALUATION_ZONE = BeyondSolo.MOD_ID + ":evaluation_zone";

    private static final List<ResourceLocation> HOUSE_POOLS = List.of(
            ResourceLocation.withDefaultNamespace("village/plains/houses"),
            ResourceLocation.withDefaultNamespace("village/desert/houses"),
            ResourceLocation.withDefaultNamespace("village/savanna/houses"),
            ResourceLocation.withDefaultNamespace("village/snowy/houses"),
            ResourceLocation.withDefaultNamespace("village/taiga/houses"));

    @SubscribeEvent
    static void onServerAboutToStart(ServerAboutToStartEvent event) {
        Registry<StructureTemplatePool> pools = event.getServer().registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        for (String kind : HallPoolElement.KINDS) {
            ResourceLocation id = townCentres(kind);
            StructureTemplatePool pool = pools.get(id);
            if (pool == null) {
                BeyondSolo.LOGGER.warn("Village pool {} not found, no Hunter Association hall there", id);
                continue;
            }
            setHall(pool, kind);
            BeyondSolo.LOGGER.info("Hunter Association hall is the town centre of {}", id);
        }
        int weight = Config.EVALUATION_ZONE_WEIGHT.get();
        if (weight <= 0) return;
        for (ResourceLocation id : HOUSE_POOLS) {
            StructureTemplatePool pool = pools.get(id);
            if (pool == null) {
                BeyondSolo.LOGGER.warn("Village pool {} not found, skipping Evaluation Zone", id);
                continue;
            }
            addToPool(pool, EVALUATION_ZONE, weight);
            BeyondSolo.LOGGER.info("Added Evaluation Zone to {} (weight {}, pool size now {})", id, weight, pool.templates.size());
        }
        BeyondSolo.LOGGER.info("Evaluation Zone added to {} village building pools", HOUSE_POOLS.size());
    }

    /** The town centre pool of a village of that kind. */
    public static ResourceLocation townCentres(String kind) {
        return ResourceLocation.withDefaultNamespace("village/" + kind + "/town_centers");
    }

    /** Makes the hall that town centre pool's only piece, in place of its fountains and meeting places. */
    public static void setHall(StructureTemplatePool pool, String kind) {
        HallPoolElement hall = HallPoolElement.of(kind);
        pool.templates.clear();
        pool.templates.add(hall);
        pool.rawTemplates = List.of(Pair.of(hall, 1));
    }

    public static void addToPool(StructureTemplatePool pool, String structure, int weight) {
        StructurePoolElement element = StructurePoolElement.single(structure).apply(StructureTemplatePool.Projection.RIGID);
        for (int i = 0; i < weight; i++) pool.templates.add(element);
        List<Pair<StructurePoolElement, Integer>> raw = new ArrayList<>(pool.rawTemplates);
        raw.add(Pair.of(element, weight));
        pool.rawTemplates = raw;
    }

    private VillageInjector() {}
}
