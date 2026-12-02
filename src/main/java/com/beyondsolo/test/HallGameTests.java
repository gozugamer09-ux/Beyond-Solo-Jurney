package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.association.Association;
import com.beyondsolo.association.AssociationHall;
import com.beyondsolo.association.AssociationModule;
import com.beyondsolo.association.AssociationNpc;
import com.beyondsolo.association.AssociationPosts;
import com.beyondsolo.association.Desk;
import com.beyondsolo.association.HallPoolElement;
import com.beyondsolo.economy.Economy;
import com.beyondsolo.evaluation.EvaluationCrystalBlock;
import com.beyondsolo.evaluation.VillageInjector;
import com.beyondsolo.gate.GateBlockEntity;
import com.beyondsolo.gate.GateData;
import com.beyondsolo.gate.GateInstance;
import com.beyondsolo.gate.GateService;
import com.beyondsolo.network.AssociationActionPayload;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.registry.ModBlocks;
import com.beyondsolo.spawn.VillageGuide;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.util.OnlinePlayers;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.DataResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The Hunter Association's hall ({@code association.AssociationHall}): built any of the four ways it keeps a desk for
 * each of the association's people, who stand behind it and go back to it; each desk does only its own business; the
 * villages are built round it with their own streets and villagers; it stands on a foundation over a drop; the village
 * mark finds its crystal. The halls are built far from every other test.
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class HallGameTests {
    private static final String ARENA = "evaluation_zone";
    private static final BlockPos CRYSTAL = new BlockPos(3, 2, 3);
    private static final Direction[] WAYS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    /** The desks a hall keeps. */
    private static final Set<Desk> HALL_DESKS = EnumSet.of(Desk.RECEPTION, Desk.EXCHANGE, Desk.DISPATCH, Desk.REGISTRY, Desk.GUILDS, Desk.BROKER);
    /** Halls side by side this far apart (one is 41 blocks across). */
    private static final int STEP = 64;

    // ================================================================ the desks

    /**
     * A hall built any of the four ways: its crystal faces its front and knows its desks; each desk has room to stand
     * behind it under the roof and something in front to serve across; the one who comes stands there facing across
     * it, and is the one the post finds.
     */
    @GameTest(template = ARENA, timeoutTicks = 400)
    public static void eachDeskIsKeptWhicheverWayTheHallTurns(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = far(helper, -30000, 30000);
        List<ChunkPos> chunks = claim(level, origin.offset(-STEP, 0, -STEP), origin.offset(WAYS.length * STEP, 0, STEP));
        List<AssociationNpc> people = new ArrayList<>();
        try {
            helper.assertTrue(TestChunks.ticking(level, chunks), "the halls' chunks tick");
            int ground = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, origin).getY() - 1;
            for (int i = 0; i < WAYS.length; i++) {
                Direction way = WAYS[i];
                BlockPos crystal = AssociationHall.build(level, new BlockPos(origin.getX() + i * STEP, ground, origin.getZ()), way);
                helper.assertTrue(crystal != null, "the hall facing " + way + " is built round its crystal");
                BlockState cs = level.getBlockState(crystal);
                helper.assertTrue(cs.is(ModBlocks.EVALUATION_CRYSTAL.get()) && cs.getValue(EvaluationCrystalBlock.FACING) == way,
                        "facing " + way + ": the crystal turned with the hall: " + cs);
                List<AssociationHall.Station> stations = AssociationHall.stations(level, crystal);
                Set<Desk> desks = EnumSet.noneOf(Desk.class);
                for (AssociationHall.Station s : stations) desks.add(s.desk());
                helper.assertTrue(stations.size() == HALL_DESKS.size() && desks.equals(HALL_DESKS), "facing " + way + ": a desk for each: " + desks);
                helper.assertTrue(Set.copyOf(AssociationPosts.desks(level, crystal)).equals(HALL_DESKS), "the post keeps the hall's desks");
                for (AssociationHall.Station s : stations) {
                    String where = "facing " + way + ", " + s.desk().id() + " at " + s.pos().toShortString();
                    helper.assertTrue(free(level, s.pos()) && free(level, s.pos().above()), where + ": room to stand");
                    helper.assertTrue(level.getBlockState(s.pos().below()).isFaceSturdy(level, s.pos().below(), Direction.UP), where + ": a floor");
                    helper.assertFalse(free(level, s.pos().relative(s.facing())), where + ": a desk in front, " + s.facing());
                    helper.assertTrue(level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, s.pos()).getY() > s.pos().getY() + 2, where + ": under the roof");
                    AssociationNpc npc = AssociationPosts.spawn(level, crystal, s.desk());
                    helper.assertTrue(npc != null, where + ": someone comes");
                    people.add(npc);
                    helper.assertTrue(npc.desk() == s.desk() && crystal.equals(npc.post()), where + ": at their desk of this hall");
                    helper.assertTrue(npc.role() == s.desk().role(), where + ": the right kind of person");
                    helper.assertTrue(npc.blockPosition().equals(s.pos()), where + ": stands behind it, not at " + npc.blockPosition().toShortString());
                    helper.assertTrue(Mth.degreesDifferenceAbs(npc.getYRot(), s.yaw()) < 1f, where + ": faces across it");
                    helper.assertTrue(AssociationPosts.at(level, crystal, s.desk()) == npc, where + ": the post finds them");
                }
            }
        } finally {
            people.forEach(AssociationNpc::discard);
            release(level, chunks);
        }
        helper.succeed();
    }

    /** Moved off their desk, someone at the hall goes back behind it, facing across it again. */
    @GameTest(template = ARENA, timeoutTicks = 400)
    public static void theHallsPeopleGoBackToTheirDesks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = far(helper, -30000, 31000);
        List<ChunkPos> chunks = claim(level, origin.offset(-STEP, 0, -STEP), origin.offset(STEP, 0, STEP));
        helper.assertTrue(TestChunks.ticking(level, chunks), "the hall's chunks tick");
        int ground = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, origin).getY() - 1;
        BlockPos crystal = AssociationHall.build(level, origin.atY(ground), Direction.EAST);
        helper.assertTrue(crystal != null, "the hall is built");
        AssociationHall.Station desk = AssociationHall.station(level, crystal, Desk.RECEPTION);
        helper.assertTrue(desk != null, "the hall has a reception");
        AssociationNpc npc = AssociationPosts.spawn(level, crystal, Desk.RECEPTION);
        helper.assertTrue(npc != null, "the receptionist comes");
        // pushed out into the lobby, turned away
        BlockPos lobby = desk.pos().relative(desk.facing(), 3);
        npc.moveTo(lobby.getX() + 0.5, lobby.getY(), lobby.getZ() + 0.5, desk.yaw() + 180f, 0);
        helper.succeedWhen(() -> {
            helper.assertTrue(npc.position().distanceTo(desk.spot()) < 0.75, "back behind the desk, not at " + npc.blockPosition().toShortString());
            helper.assertTrue(Mth.degreesDifferenceAbs(npc.getYRot(), desk.yaw()) < 1f, "facing across it again");
            npc.discard();
            release(level, chunks);
        });
    }

    /**
     * The whole office's work is shared out among the hall's officers, each desk kept by the right kind of person; the
     * registrar takes no contract while reception does; the exchange opens no office window; nobody serves a hunter
     * with no license.
     */
    @GameTest(template = ARENA)
    public static void eachDeskDoesOnlyItsOwnBusiness(GameTestHelper helper) {
        int shared = 0;
        for (Desk d : Desk.values()) {
            helper.assertTrue(Desk.byId(d.id()) == d, "a desk is saved by its id: " + d);
            if (d.inHall() && d.role() == AssociationNpc.Role.OFFICER) shared |= d.tabMask();
            helper.assertTrue(d.tabMask() == 0 || d.serves(d.firstTab()), d + " serves its first tab");
        }
        helper.assertTrue(shared == Desk.OFFICE.tabMask(), "every tab of the office is served at some desk of the hall");
        helper.assertTrue(Desk.BROKER.role() == AssociationNpc.Role.BROKER && Desk.OFFICE.role() == AssociationNpc.Role.OFFICER, "who keeps which");

        ServerLevel level = helper.getLevel();
        BlockPos crystal = helper.absolutePos(CRYSTAL);
        ServerPlayer p = hunter(helper, "HallVisitor", PlayerRank.C);
        Economy.add(p, 1_000_000, Economy.Reason.COMMAND);
        GateBlockEntity block = GateService.spawnGate(level, helper.absolutePos(new BlockPos(5, 2, 5)), PlayerRank.C, Direction.NORTH, false);
        GateInstance g = GateData.get(level.getServer()).get(block.gateId());
        helper.assertTrue(g != null, "a gate near the office");
        AssociationNpc registrar = officer(helper, crystal, Desk.REGISTRY, new BlockPos(1, 2, 4));
        AssociationNpc receptionist = officer(helper, crystal, Desk.RECEPTION, new BlockPos(5, 2, 1));
        AssociationNpc clerk = officer(helper, crystal, Desk.EXCHANGE, new BlockPos(5, 2, 4));
        try {
            helper.assertTrue(registrar.getCustomName() != null && registrar.getCustomName().getContents() instanceof TranslatableContents t
                    && t.getKey().equals("npc.beyondsolo.association.desk.registry_name"), "the registrar is called by their desk");
            CompoundTag take = new CompoundTag();
            take.putUUID("gate", g.id());

            Association.talk(p, registrar);
            Association.Session s = Association.session(p);
            helper.assertTrue(s != null && s.entity() == registrar.getId() && Association.deskOf(p, s) == Desk.REGISTRY, "talking opens the registry's desk");
            Association.handle(p, new AssociationActionPayload(AssociationActionPayload.ACCEPT, take));
            helper.assertTrue(Association.questOn(p, g.id(), Association.CONTRACT) == null, "the registrar takes no contract");
            Association.handle(p, new AssociationActionPayload(AssociationActionPayload.CLOSE, new CompoundTag()));

            Association.talk(p, receptionist);
            s = Association.session(p);
            helper.assertTrue(s != null && Association.deskOf(p, s) == Desk.RECEPTION, "talking opens reception");
            Association.handle(p, new AssociationActionPayload(AssociationActionPayload.ACCEPT, take));
            helper.assertTrue(Association.questOn(p, g.id(), Association.CONTRACT) != null, "reception takes the contract");
            Association.handle(p, new AssociationActionPayload(AssociationActionPayload.CLOSE, new CompoundTag()));

            Association.talk(p, clerk);
            helper.assertTrue(Association.session(p) == null, "the exchange opens the shop, not an office window");

            ServerPlayer newcomer = hunter(helper, "HallNewcomer", null);
            Association.talk(newcomer, receptionist);
            helper.assertTrue(Association.session(newcomer) == null, "no license, no desk");
        } finally {
            registrar.discard();
            receptionist.discard();
            clerk.discard();
        }
        helper.succeed();
    }

    // ================================================================ the village

    /**
     * Every vanilla village kind is built round the hall; the hall swaps in its village's own streets and villagers,
     * pools that are there; it is saved with the village's pieces and read back.
     */
    @GameTest(template = ARENA)
    public static void villagesAreBuiltRoundTheHall(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Registry<StructureTemplatePool> pools = level.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        for (String kind : HallPoolElement.KINDS) {
            StructureTemplatePool centres = pools.get(VillageInjector.townCentres(kind));
            helper.assertTrue(centres != null, kind + " villages have town centres");
            for (int i = 0; i < 8; i++) {
                StructurePoolElement e = centres.getRandomTemplate(level.getRandom());
                helper.assertTrue(e instanceof HallPoolElement h && h.kind().equals(kind), kind + " villages are built round their own hall, not " + e);
            }
            HallPoolElement hall = HallPoolElement.of(kind);
            int streets = 0;
            for (StructureTemplate.StructureBlockInfo j : hall.getShuffledJigsawBlocks(level.getStructureManager(), BlockPos.ZERO, Rotation.NONE, level.getRandom())) {
                String pool = j.nbt() == null ? "" : j.nbt().getString("pool");
                helper.assertTrue(kind.equals("plains") || !pool.startsWith("minecraft:village/plains/"), kind + ": no plains pool left: " + pool);
                helper.assertTrue(pools.containsKey(ResourceLocation.parse(pool)), kind + ": the pool " + pool + " is there");
                if (pool.endsWith("/streets")) streets++;
            }
            helper.assertTrue(streets == 4, kind + ": streets go out four ways, not " + streets);
            DataResult<Tag> saved = StructurePoolElement.CODEC.encodeStart(ops, hall);
            helper.assertTrue(saved.result().isPresent(), kind + ": the hall is saved with the village");
            StructurePoolElement read = StructurePoolElement.CODEC.parse(ops, saved.result().get()).result().orElse(null);
            helper.assertTrue(read instanceof HallPoolElement h && h.kind().equals(kind) && VillageGuide.isZone(h), kind + ": and read back: " + read);
        }
        helper.succeed();
    }

    /** Built over a drop, the hall stands on a foundation of stone bricks down to the ground, under its every corner. */
    @GameTest(template = ARENA, timeoutTicks = 400)
    public static void theHallStandsOnItsFoundation(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = far(helper, -31000, 30000);
        List<ChunkPos> chunks = claim(level, origin.offset(-STEP, 0, -STEP), origin.offset(STEP, 0, STEP));
        try {
            helper.assertTrue(TestChunks.ticking(level, chunks), "the hall's chunks are there");
            StructureTemplate template = level.getStructureManager().getOrCreate(AssociationHall.TEMPLATE);
            Vec3i size = template.getSize();
            Rotation turn = AssociationHall.rotation(Direction.SOUTH);
            BlockPos corner = origin.subtract(new BlockPos(size.getX() / 2, 0, 0).rotate(turn));
            // the corners and the middle, and the ground under each before the hall
            List<BlockPos> columns = new ArrayList<>();
            for (BlockPos t : List.of(BlockPos.ZERO, new BlockPos(size.getX() - 1, 0, 0), new BlockPos(0, 0, size.getZ() - 1),
                    new BlockPos(size.getX() - 1, 0, size.getZ() - 1), new BlockPos(size.getX() / 2, 0, size.getZ() / 2))) {
                BlockPos c = corner.offset(t.rotate(turn));
                columns.add(c.atY(level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, c).getY() - 1));
            }
            List<BlockState> soil = columns.stream().map(level::getBlockState).toList();
            int top = columns.stream().mapToInt(BlockPos::getY).max().orElseThrow() + 6;
            BlockPos crystal = AssociationHall.build(level, origin.atY(top), Direction.SOUTH);
            helper.assertTrue(crystal != null, "the hall is built");
            for (int i = 0; i < columns.size(); i++) {
                BlockPos ground = columns.get(i);
                helper.assertFalse(level.getBlockState(ground.atY(top)).isAir(), "the plaza is laid over " + ground.toShortString());
                for (int y = top - 1; y > ground.getY(); y--) {
                    BlockState under = level.getBlockState(ground.atY(y));
                    helper.assertTrue(under.is(Blocks.STONE_BRICKS), "a foundation over " + ground.toShortString() + " at y " + y + ", not " + under);
                }
                helper.assertTrue(level.getBlockState(ground).equals(soil.get(i)), "down to the ground at " + ground.toShortString() + ", left as it was");
            }
        } finally {
            release(level, chunks);
        }
        helper.succeed();
    }

    /** The village mark finds the crystal of a village's hall, whichever way the hall was turned. */
    @GameTest(template = ARENA, timeoutTicks = 400)
    public static void theMarkFindsTheHallsCrystal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = far(helper, -31000, 31000);
        List<ChunkPos> chunks = claim(level, origin.offset(-STEP, 0, -STEP), origin.offset(WAYS.length * STEP, 0, STEP));
        try {
            helper.assertTrue(TestChunks.ticking(level, chunks), "the halls' chunks are there");
            int ground = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, origin).getY() - 1;
            StructureTemplate template = level.getStructureManager().getOrCreate(AssociationHall.TEMPLATE);
            Vec3i size = template.getSize();
            var village = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.VILLAGE_DESERT);
            for (int i = 0; i < WAYS.length; i++) {
                Direction way = WAYS[i];
                Rotation turn = AssociationHall.rotation(way);
                BlockPos front = new BlockPos(origin.getX() + i * STEP, ground, origin.getZ());
                BlockPos at = front.subtract(new BlockPos(size.getX() / 2, 0, 0).rotate(turn));
                BlockPos crystal = AssociationHall.build(level, front, way);
                BoundingBox box = template.getBoundingBox(new StructurePlaceSettings().setRotation(turn), at);
                List<StructurePiece> pieces = List.of(new PoolElementStructurePiece(level.getStructureManager(), HallPoolElement.of("desert"),
                        at, 0, turn, box, LiquidSettings.IGNORE_WATERLOGGING));
                StructureStart start = new StructureStart(village, new ChunkPos(at), 0, new PiecesContainer(pieces));
                BlockPos marked = VillageGuide.crystalIn(level, start);
                helper.assertTrue(crystal != null && crystal.equals(marked), "facing " + way + ": the mark " + marked + " is on the crystal at " + crystal);
            }
        } finally {
            release(level, chunks);
        }
        helper.succeed();
    }

    // ================================================================ helpers

    /** An officer of that desk at the plot's crystal, standing at {@code at} in the plot. */
    private static AssociationNpc officer(GameTestHelper helper, BlockPos crystal, Desk desk, BlockPos at) {
        ServerLevel level = helper.getLevel();
        AssociationNpc npc = AssociationModule.OFFICER.get().create(level);
        if (npc == null) throw new IllegalStateException("no officer");
        npc.setup(crystal, desk, level.getRandom());
        BlockPos pos = helper.absolutePos(at);
        npc.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(npc);
        return npc;
    }

    /** A hunter in the plot at that rank (null: not evaluated), with no gold and a clean association record. */
    private static ServerPlayer hunter(GameTestHelper helper, String name, @Nullable PlayerRank rank) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        Economy.reset(p);
        p.removeData(AssociationModule.RECORD);
        p.setGameMode(GameType.SURVIVAL);
        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 2));
        p.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        if (rank != null) SystemAPI.awaken(p, rank, PlayerClass.WARRIOR);
        QuestTestAccess.markStarted(p);
        OnlinePlayers.addTestPlayer(helper, p);
        return p;
    }

    private static boolean free(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).getCollisionShape(level, p).isEmpty();
    }

    /** A spot far from every other test. */
    private static BlockPos far(GameTestHelper helper, int dx, int dz) {
        return helper.absolutePos(BlockPos.ZERO).offset(dx, 0, dz);
    }

    /** Loads and holds the chunks between two corners. */
    private static List<ChunkPos> claim(ServerLevel level, BlockPos from, BlockPos to) {
        List<ChunkPos> chunks = new ArrayList<>();
        for (int x = Math.min(from.getX(), to.getX()) >> 4; x <= Math.max(from.getX(), to.getX()) >> 4; x++) {
            for (int z = Math.min(from.getZ(), to.getZ()) >> 4; z <= Math.max(from.getZ(), to.getZ()) >> 4; z++) chunks.add(new ChunkPos(x, z));
        }
        for (ChunkPos c : chunks) level.setChunkForced(c.x, c.z, true);
        for (ChunkPos c : chunks) level.getChunk(c.x, c.z);
        return chunks;
    }

    private static void release(ServerLevel level, List<ChunkPos> chunks) {
        for (ChunkPos c : chunks) level.setChunkForced(c.x, c.z, false);
    }

    private HallGameTests() {}
}
