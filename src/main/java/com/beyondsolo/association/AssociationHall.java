package com.beyondsolo.association;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.evaluation.EvaluationCrystalBlockEntity;
import com.beyondsolo.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.JigsawReplacementProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The Hunter Association's hall: the centre piece of a village ({@link HallPoolElement}), the Evaluation
 * Crystal on a dais under its glass dome, and a room or a counter for each desk round it: reception in the lobby, the
 * exchange and dispatch either side of it, the registry and guild relations in the wings, the gate broker's dark back
 * room. Its people stand at their desks ({@link AssociationPosts}) and serve only their desk's business ({@link Desk}).
 *
 * <p>Where each one stands is written into the crystal's block entity by the template ({@code
 * tools/gen_association_hall.py}): the desk, its offset from the crystal and the way it faces, in the template's own
 * frame, where the hall's front is north. The crystal's {@code FACING} turns with the hall when a village builds it
 * turned, which tells how to turn them. A hall is never built mirrored.</p>
 */
public final class AssociationHall {
    /** The hall's structure template. */
    public static final ResourceLocation TEMPLATE = BeyondSolo.id("association_hall");

    /** Where someone keeps a desk: the block they stand in and the way they face across it. */
    public record Station(Desk desk, BlockPos pos, Direction facing) {
        /** The yaw of someone standing there. */
        public float yaw() {
            return facing.toYRot();
        }

        /** The middle of the floor they stand on. */
        public Vec3 spot() {
            return Vec3.atBottomCenterOf(pos);
        }
    }

    /** The desks round that crystal, where they are in the world; empty for a crystal that is not in a hall. */
    public static List<Station> stations(Level level, BlockPos crystal) {
        return level.getBlockEntity(crystal) instanceof EvaluationCrystalBlockEntity be ? be.stations() : List.of();
    }

    /** That desk's station round that crystal, or null (no hall, or a hall without that desk). */
    @Nullable
    public static Station station(Level level, BlockPos crystal, Desk desk) {
        for (Station s : stations(level, crystal)) {
            if (s.desk() == desk) return s;
        }
        return null;
    }

    /** True for a crystal in a hall. */
    public static boolean inHall(Level level, BlockPos crystal) {
        return !stations(level, crystal).isEmpty();
    }

    /**
     * The stations a template wrote ({@code Desk}, {@code X}/{@code Y}/{@code Z} from the crystal, {@code Facing}, in the
     * template's frame), for a crystal at {@code crystal} that faces {@code facing} now. Unknown desks are skipped.
     */
    public static List<Station> read(ListTag list, BlockPos crystal, Direction facing) {
        Rotation turn = rotation(facing);
        List<Station> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Desk desk = Desk.byId(t.getString("Desk"));
            if (desk == null || desk == Desk.OFFICE) continue;
            Direction f = t.contains("Facing", Tag.TAG_STRING) ? Direction.byName(t.getString("Facing")) : null;
            if (f == null || !f.getAxis().isHorizontal()) f = Direction.NORTH;
            BlockPos off = new BlockPos(t.getInt("X"), t.getInt("Y"), t.getInt("Z")).rotate(turn);
            out.add(new Station(desk, crystal.offset(off), turn.rotate(f)));
        }
        return List.copyOf(out);
    }

    /**
     * Builds a hall with its front to {@code facing} and the middle of its plaza's front edge at {@code front} (the
     * plaza is laid at that height, the ground's), with its foundation, as a village would ({@code /solo association
     * hall}, the tests). Its people are not put at their desks. Returns where its crystal stands, or null without the
     * template.
     */
    @Nullable
    public static BlockPos build(ServerLevel level, BlockPos front, Direction facing) {
        StructureTemplate template = level.getStructureManager().get(TEMPLATE).orElse(null);
        if (template == null) return null;
        Rotation turn = rotation(facing);
        Vec3i size = template.getSize();
        BlockPos origin = front.subtract(new BlockPos(size.getX() / 2, 0, 0).rotate(turn));
        StructurePlaceSettings settings = new StructurePlaceSettings().setRotation(turn).setKnownShape(true)
                .addProcessor(BlockIgnoreProcessor.STRUCTURE_BLOCK).addProcessor(JigsawReplacementProcessor.INSTANCE);
        template.placeInWorld(level, origin, origin, settings, level.random, Block.UPDATE_CLIENTS);
        HallPoolElement.foundation(level, size, origin, turn, BoundingBox.infinite());
        List<StructureTemplate.StructureBlockInfo> crystals = template.filterBlocks(origin, settings, ModBlocks.EVALUATION_CRYSTAL.get());
        return crystals.isEmpty() ? null : crystals.get(0).pos();
    }

    /** The turn that takes the template's frame (its front north) to a hall whose crystal faces {@code facing}. */
    public static Rotation rotation(Direction facing) {
        return switch (facing) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }

    private AssociationHall() {}
}
