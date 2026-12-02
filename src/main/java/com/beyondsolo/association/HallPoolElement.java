package com.beyondsolo.association;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElementType;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The Hunter Association's hall ({@link AssociationHall}) as a village's centre piece ({@code
 * evaluation.VillageInjector} puts it in the town centre pools). Two things set it apart from a plain template piece:
 *
 * <ul>
 *   <li>Its jigsaws name the plains village's pools (streets, villagers); it swaps in the pools of the village it is
 *   built in ({@link #kind}), so a desert hall gets desert streets and desert villagers.</li>
 *   <li>It is forty blocks across, more than a village's beard of terrain evens out on a slope: once built it fills
 *   under its plaza with stone bricks down to the ground ({@link #foundation}), so it never stands on stilts or over a
 *   hole, on the steep ground of terrain mods too.</li>
 * </ul>
 */
public class HallPoolElement extends SinglePoolElement {
    public static final MapCodec<HallPoolElement> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                    templateCodec(), processorsCodec(), projectionCodec(), overrideLiquidSettingsCodec(),
                    Codec.STRING.optionalFieldOf("kind", "plains").forGetter(HallPoolElement::kind))
            .apply(i, HallPoolElement::new));

    /** The village kinds that have the hall: their pools under {@code minecraft:village/<kind>/}. */
    public static final List<String> KINDS = List.of("plains", "desert", "savanna", "snowy", "taiga");
    /** What the template's jigsaws name: the plains village's pools. */
    private static final String TEMPLATE_POOLS = "minecraft:village/plains/";
    /** How far under the plaza its foundation may reach before it stops (a cliff, a ravine). */
    public static final int DEPTH = 48;

    private final String kind;

    protected HallPoolElement(Either<ResourceLocation, StructureTemplate> template, Holder<StructureProcessorList> processors,
                              StructureTemplatePool.Projection projection, Optional<LiquidSettings> liquid, String kind) {
        super(template, processors, projection, liquid);
        this.kind = KINDS.contains(kind) ? kind : "plains";
    }

    /** The hall for a village of that kind ({@link #KINDS}). */
    public static HallPoolElement of(String kind) {
        return new HallPoolElement(Either.left(AssociationHall.TEMPLATE), Holder.direct(new StructureProcessorList(List.of())),
                StructureTemplatePool.Projection.RIGID, Optional.empty(), kind.toLowerCase(Locale.ROOT));
    }

    public String kind() {
        return kind;
    }

    /** That pool as this village's: {@code minecraft:village/plains/streets} for a desert hall is the desert's streets. */
    public String pool(String pool) {
        return pool.startsWith(TEMPLATE_POOLS) ? "minecraft:village/" + kind + "/" + pool.substring(TEMPLATE_POOLS.length()) : pool;
    }

    @Override
    public List<StructureTemplate.StructureBlockInfo> getShuffledJigsawBlocks(StructureTemplateManager templates, BlockPos pos,
                                                                             Rotation rotation, RandomSource random) {
        List<StructureTemplate.StructureBlockInfo> jigsaws = super.getShuffledJigsawBlocks(templates, pos, rotation, random);
        if (kind.equals("plains")) return jigsaws;
        List<StructureTemplate.StructureBlockInfo> out = new ArrayList<>(jigsaws.size());
        for (StructureTemplate.StructureBlockInfo info : jigsaws) {
            CompoundTag nbt = info.nbt();
            if (nbt == null || !nbt.getString("pool").startsWith(TEMPLATE_POOLS)) {
                out.add(info);
                continue;
            }
            CompoundTag ours = nbt.copy();
            ours.putString("pool", pool(nbt.getString("pool")));
            out.add(new StructureTemplate.StructureBlockInfo(info.pos(), info.state(), ours));
        }
        return out;
    }

    @Override
    public boolean place(StructureTemplateManager templates, WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
                         BlockPos origin, BlockPos pivot, Rotation rotation, BoundingBox box, RandomSource random,
                         LiquidSettings liquid, boolean keepJigsaws) {
        if (!super.place(templates, level, structures, generator, origin, pivot, rotation, box, random, liquid, keepJigsaws)) return false;
        foundation(level, getSize(templates, Rotation.NONE), origin, rotation, box);
        return true;
    }

    /**
     * Fills under the template's bottom layer (the plaza and the building's footing), within {@code box} (the chunk
     * being built), down to the first solid ground: stone bricks, at most {@link #DEPTH} deep.
     */
    public static int foundation(WorldGenLevel level, Vec3i size, BlockPos origin, Rotation rotation, BoundingBox box) {
        BlockState stone = Blocks.STONE_BRICKS.defaultBlockState();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int placed = 0;
        for (int x = 0; x < size.getX(); x++) {
            for (int z = 0; z < size.getZ(); z++) {
                BlockPos column = StructureTemplate.transform(new BlockPos(x, 0, z), Mirror.NONE, rotation, BlockPos.ZERO).offset(origin);
                if (column.getX() < box.minX() || column.getX() > box.maxX() || column.getZ() < box.minZ() || column.getZ() > box.maxZ()) continue;
                int bottom = Math.max(level.getMinBuildHeight(), column.getY() - DEPTH);
                for (int y = column.getY() - 1; y >= bottom; y--) {
                    at.set(column.getX(), y, column.getZ());
                    if (!open(level.getBlockState(at))) break;
                    level.setBlock(at, stone, Block.UPDATE_CLIENTS);
                    placed++;
                }
            }
        }
        return placed;
    }

    /** Not ground: air, water, plants, snow, leaves, a tree's trunk. */
    static boolean open(BlockState state) {
        return state.isAir() || state.canBeReplaced() || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)
                || !state.getFluidState().isEmpty();
    }

    @Override
    public StructurePoolElementType<?> getType() {
        return AssociationModule.HALL_ELEMENT.get();
    }

    @Override
    public String toString() {
        return "AssociationHall[" + template + ", " + kind + "]";
    }
}
