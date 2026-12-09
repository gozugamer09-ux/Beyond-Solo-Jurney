package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.economy.Economy;
import com.beyondsolo.economy.SellPrices;
import com.beyondsolo.gate.DungeonLayout;
import com.beyondsolo.gate.GateBlockEntity;
import com.beyondsolo.gate.GateBossEntity;
import com.beyondsolo.gate.GateData;
import com.beyondsolo.gate.GateInstance;
import com.beyondsolo.gate.GateLoot;
import com.beyondsolo.gate.GateService;
import com.beyondsolo.gate.GateTheme;
import com.beyondsolo.gate.RewardCacheBlockEntity;
import com.beyondsolo.network.CacheActionPayload;
import com.beyondsolo.quest.ObjectiveType;
import com.beyondsolo.quest.Quest;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestObjective;
import com.beyondsolo.quest.QuestTemplate;
import com.beyondsolo.quest.QuestTemplates;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.registry.ModBlocks;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/** Gate and dungeon tests. Run with {@code ./gradlew runGameTestServer}. */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GateGameTests {
    private static final String ARENA = "evaluation_zone";

    private static ServerPlayer player(GameTestHelper helper, PlayerRank rank) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "gate_hunter"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        p.setGameMode(GameType.SURVIVAL);
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        SystemAPI.awaken(p, rank, PlayerClass.WARRIOR);
        QuestTestAccess.markStarted(p);
        return p;
    }

    private static GateInstance instance(GameTestHelper helper, PlayerRank rank) {
        GateBlockEntity gate = GateService.spawnGate(helper.getLevel(), helper.absolutePos(new BlockPos(3, 2, 3)), rank, Direction.NORTH, false);
        GateInstance g = GateData.get(helper.getLevel().getServer()).get(gate.gateId());
        if (g == null) throw new IllegalStateException("gate was not registered");
        return g;
    }

    private static ServerLevel dungeon(GameTestHelper helper) {
        ServerLevel d = GateService.dungeon(helper.getLevel().getServer());
        helper.assertTrue(d != null, "the gate dimension exists");
        return d;
    }

    /**
     * A cache keeps its loot for its window (Yordan, 2026-12-03: thrown out in a ring, it fell in lava): nothing lands
     * on the ground; a pick is taken or sold, a pick made on an older list is refused, what does not fit stays inside.
     * Each hunter it is for has a share of their own and nobody else can open it (Yordan, 2026-12-09: no stealing
     * everyone's loot); there is no taking it all at once; it goes once every share is empty.
     */
    @GameTest(template = ARENA, timeoutTicks = 200)
    public static void cacheKeepsItsLootForItsWindow(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.C);
        ServerPlayer q = player(helper, PlayerRank.C);
        ServerPlayer stranger = player(helper, PlayerRank.C);
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(at, ModBlocks.REWARD_CACHE.get().defaultBlockState(), 3);
        RewardCacheBlockEntity cache = (RewardCacheBlockEntity) level.getBlockEntity(at);
        cache.setup(PlayerRank.C, -1);
        cache.entitle(List.of(p, q));
        cache.open(stranger);
        helper.assertTrue(!cache.isOpen() && !cache.isFor(stranger) && cache.version(stranger) < 0, "a hunter who was not inside can't open it");
        cache.open(p);
        helper.runAfterDelay(RewardCacheBlockEntity.BURST_DELAY + 4, () -> {
            List<ItemStack> loot = cache.loot(p);
            helper.assertTrue(loot.size() >= 4, "the cache holds its loot: " + loot.size());
            helper.assertTrue(cache.version(q) < 0 && cache.loot(q).isEmpty(), "the other hunter's share waits for them");
            helper.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(at).inflate(4)).isEmpty(), "nothing is thrown out");
            int v = cache.version(p);
            helper.assertTrue(!cache.act(p, v - 1, CacheActionPayload.TAKE, List.of(0)) && cache.loot(p).size() == loot.size(), "a stale pick is refused");
            helper.assertTrue(!cache.act(q, v, CacheActionPayload.TAKE, List.of(0)) && cache.loot(p).size() == loot.size(),
                    "nobody takes from another's share");
            ItemStack first = loot.get(0);
            int had = p.getInventory().countItem(first.getItem());
            helper.assertTrue(cache.act(p, v, CacheActionPayload.TAKE, List.of(0, 0)), "taken");
            helper.assertTrue(p.getInventory().countItem(first.getItem()) == had + first.getCount() && cache.loot(p).size() == loot.size() - 1,
                    "into the inventory, once");
            List<ItemStack> left = cache.loot(p);
            int sell = -1;
            for (int i = 0; i < left.size() && sell < 0; i++) if (SellPrices.of(left.get(i)) > 0) sell = i;
            helper.assertTrue(sell >= 0, "something in it sells");
            long gold = Economy.gold(p), worth = SellPrices.of(left.get(sell));
            helper.assertTrue(cache.act(p, cache.version(p), CacheActionPayload.SELL, List.of(sell)) && Economy.gold(p) == gold + worth,
                    "sold for " + worth + ": " + (Economy.gold(p) - gold));
            for (int i = 0; i < p.getInventory().items.size(); i++) p.getInventory().items.set(i, new ItemStack(Items.BEDROCK, 64));
            int stays = cache.loot(p).size();
            helper.assertTrue(!cache.act(p, cache.version(p), CacheActionPayload.TAKE, every(stays)) && cache.loot(p).size() == stays,
                    "nothing fits, so it all stays");
            p.getInventory().clearContent();
            helper.assertTrue(cache.act(p, cache.version(p), CacheActionPayload.TAKE, every(stays)) && cache.loot(p).isEmpty(), "every pick taken");
            // the other hunter's share is still in it: it stays, and their first opening rolls it
            cache.open(q);
            helper.assertTrue(cache.loot(q).size() >= 4 && cache.version(q) == 0, "their own share: " + cache.loot(q).size());
        });
        helper.runAfterDelay(RewardCacheBlockEntity.BURST_DELAY + 8, () -> {
            helper.assertTrue(level.getBlockEntity(at) instanceof RewardCacheBlockEntity, "it waits while a share is left");
            int n = cache.loot(q).size();
            helper.assertTrue(cache.act(q, cache.version(q), CacheActionPayload.TAKE, every(n)) && cache.loot(q).isEmpty(), "theirs taken");
        });
        helper.succeedWhen(() -> helper.assertTrue(!(level.getBlockEntity(at) instanceof RewardCacheBlockEntity), "an empty cache goes"));
    }

    private static List<Integer> every(int n) {
        List<Integer> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) out.add(i);
        return out;
    }

    /** The original caves (every realm and shape is checked in {@link DungeonGameTests}). */
    @GameTest(template = ARENA)
    public static void layoutIsDeterministicAndSpaced(GameTestHelper helper) {
        for (GateTheme theme : GateTheme.values()) {
            com.beyondsolo.gate.GateRealm realm = theme == GateTheme.TRIAL ? com.beyondsolo.gate.GateRealm.THRESHOLD : com.beyondsolo.gate.GateRealm.classic(theme.rank);
            DungeonLayout a = DungeonLayout.plan(1234L + theme.ordinal(), theme, realm, com.beyondsolo.gate.DungeonShape.CAVERNS);
            DungeonLayout b = DungeonLayout.plan(1234L + theme.ordinal(), theme, realm, com.beyondsolo.gate.DungeonShape.CAVERNS);
            helper.assertTrue(a.rooms().equals(b.rooms()), "same seed, same cave");
            helper.assertTrue(a.rooms().get(0).kind() == DungeonLayout.Kind.ENTRANCE, "starts at the entrance");
            helper.assertTrue(a.boss().rx() > a.entrance().rx(), "the boss arena is the biggest room");
            helper.assertTrue(a.tunnels().size() == a.rooms().size() - 1, "every room but the first is joined by one tunnel");
            long main = a.rooms().stream().filter(r -> r.kind() != DungeonLayout.Kind.SIDE).count();
            helper.assertTrue(main == theme.rooms + 1, "rooms for rank " + theme.rank + ": " + main);
            for (DungeonLayout.Room r1 : a.rooms()) {
                helper.assertTrue(r1.center().getY() - r1.ry() >= DungeonLayout.MIN_Y - 2 && r1.center().getY() + r1.ry() <= DungeonLayout.MAX_Y + 2, "inside the rock");
                for (DungeonLayout.Room r2 : a.rooms()) {
                    if (r1 == r2) continue;
                    double min = r1.reach() + r2.reach();
                    helper.assertTrue(r1.center().distSqr(r2.center()) >= min * min, "rooms don't overlap");
                }
            }
            int[] bounds = a.bounds();
            helper.assertTrue(bounds[2] - bounds[0] < GateInstance.SLOT_SPACING / 2 && bounds[3] - bounds[1] < GateInstance.SLOT_SPACING, "fits in its slot");
        }
        helper.succeed();
    }

    /** A new gate's rank is a roll of the configured weights alone: not the player's rank, level or where it opens. */
    @GameTest(template = ARENA)
    public static void gateRanksAreFullyRandom(GameTestHelper helper) {
        RandomSource r = RandomSource.create(5);
        int[] seen = new int[PlayerRank.values().length];
        for (int i = 0; i < 6000; i++) seen[GateService.randomRank(r, List.of(30, 25, 20, 13, 8, 4)).ordinal()]++;
        for (PlayerRank rank : PlayerRank.values()) helper.assertTrue(seen[rank.ordinal()] > 0, rank + " gates open too");
        helper.assertTrue(seen[PlayerRank.E.ordinal()] > seen[PlayerRank.S.ordinal()] * 3, "S gates are the rarest");
        for (int i = 0; i < 50; i++) helper.assertTrue(GateService.randomRank(r, List.of(0, 0, 0, 0, 0, 1)) == PlayerRank.S, "the weights decide");
        int[] even = new int[PlayerRank.values().length];
        for (int i = 0; i < 6000; i++) even[GateService.randomRank(r, List.of(0, 0, 0, 0, 0, 0)).ordinal()]++;
        for (int n : even) helper.assertTrue(n > 800 && n < 1200, "no weights: every rank alike (" + n + ")");
        // gates open around everyone alike: the same roll for an E-rank as for an S-rank hunter, near spawn or far out
        int[] config = new int[PlayerRank.values().length];
        for (int i = 0; i < 3000; i++) config[GateService.randomRank(r).ordinal()]++;
        for (PlayerRank rank : PlayerRank.values()) helper.assertTrue(config[rank.ordinal()] > 0, "the configured roll reaches " + rank);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void placedGateRegistersOnTick(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, 2, 3);
        helper.setBlock(pos, ModBlocks.GATE.get());
        GateBlockEntity gate = (GateBlockEntity) helper.getBlockEntity(pos);
        gate.setRank(PlayerRank.B);
        helper.succeedWhen(() -> {
            helper.assertTrue(gate.gateId() != null, "the gate got an id");
            GateInstance g = GateData.get(helper.getLevel().getServer()).get(gate.gateId());
            helper.assertTrue(g != null && g.rank() == PlayerRank.B, "and an instance of its rank");
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 200)
    public static void caveIsCarvedWithBoss(GameTestHelper helper) {
        GateInstance g = instance(helper, PlayerRank.C);
        // the original cave (every realm in every shape is carved and walked in DungeonGameTests)
        g.setDungeon(com.beyondsolo.gate.GateRealm.classic(PlayerRank.C), com.beyondsolo.gate.DungeonShape.CAVERNS);
        ServerLevel d = dungeon(helper);
        GateService.buildNow(helper.getLevel().getServer(), g);
        helper.assertTrue(g.built(), "built");
        BlockPos e = g.entrance();
        helper.assertTrue(d.getBlockState(e).isAir() && d.getBlockState(e.above()).isAir(), "room to stand at the entrance");
        helper.assertTrue(!d.getBlockState(e.below()).isAir(), "ground at the entrance");
        helper.assertTrue(d.getBlockState(g.bossRoomCenter().above(2)).isAir(), "the arena is hollow");
        // the tunnel to the next room is open halfway along
        DungeonLayout.Tunnel t = g.layout().tunnels().get(0);
        double[] mid = DungeonLayout.along(t, 0.5);
        BlockPos m = g.world(BlockPos.containing(mid[0], mid[1], mid[2]));
        helper.assertTrue(d.getBlockState(m).isAir(), "tunnels are dug");
        helper.assertTrue(g.bossSpawned() && g.boss() != null, "the boss is waiting");
        TestChunks.settle(d, () -> d.getEntity(g.boss()) instanceof GateBossEntity);
        helper.assertTrue(d.getEntity(g.boss()) instanceof GateBossEntity boss && !boss.isAwake()
                && boss.kind() == g.bossKind()
                && Math.abs(boss.getMaxHealth() - GateTheme.C.bossHealth() * g.bossKind().healthScale * (g.bossAscended() ? 1.4f : 1f)
                        * (1 + (com.beyondsolo.enemy.Enemies.sizeOf(boss) - 1) * 0.8f)) < 0.05f,
                "dormant, its gate's kind, with its rank's health");
        helper.succeed();
    }

    @GameTest(template = ARENA, timeoutTicks = 600)
    public static void bossDefeatOpensExitAndCache(GameTestHelper helper) {
        GateInstance g = instance(helper, PlayerRank.E);
        ServerLevel d = dungeon(helper);
        GateService.buildNow(helper.getLevel().getServer(), g);
        ChunkPos chunk = new ChunkPos(g.bossRoomCenter());
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) d.setChunkForced(chunk.x + x, chunk.z + z, true);
        TestChunks.settle(d, () -> g.boss() != null && d.getEntity(g.boss()) instanceof GateBossEntity);
        helper.assertTrue(g.boss() != null && d.getEntity(g.boss()) instanceof GateBossEntity, "the boss is waiting in " + g.realm().id() + "/" + g.shape().id());
        GateBossEntity boss = (GateBossEntity) d.getEntity(g.boss());
        helper.assertTrue(boss.isInvulnerableTo(d.damageSources().generic()), "can't be hurt while dormant");
        GateService.wakeBossNow(d, g);
        helper.assertTrue(g.bossAwake() && boss.isAwake(), "woken");
        // the far-off chunks can take a while to start ticking under load, so wait on the boss rather than a clock
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(boss.introTicks() <= 0, "the intro is over: " + boss.introTicks()))
                .thenExecute(() -> {
                    // it falls off to one side, by a wall: the way out still opens in the middle of its room
                    BlockPos c = g.bossRoomCenter();
                    boss.teleportTo(c.getX() + 6.5, c.getY(), c.getZ() + 0.5);
                    boss.hurt(d.damageSources().generic(), 10_000f);
                    helper.assertTrue(g.bossDefeated() && g.state() == GateInstance.State.CLEARED, "the gate is cleared: hp " + boss.getHealth());
                })
                .thenWaitUntil(() -> helper.assertTrue(g.exitPos() != null && d.getBlockEntity(g.exitPos()) instanceof GateBlockEntity exit && exit.isExit(), "the way out opened"))
                .thenExecute(() -> {
                    BlockPos c = g.bossRoomCenter();
                    net.minecraft.world.phys.Vec3 in = GateService.doorward(g, net.minecraft.world.phys.Vec3.atBottomCenterOf(c));
                    BlockPos want = c.relative(net.minecraft.core.Direction.getNearest(in.x, 0, in.z).getOpposite(), 4);
                    helper.assertTrue(g.exitPos().getX() == want.getX() && g.exitPos().getZ() == want.getZ(),
                            "the way out is by the middle of the room, where the boss first stood: " + g.exitPos() + " want " + want);
                })
                .thenWaitUntil(() -> {
                    boolean cache = false;
                    BlockPos c = g.bossRoomCenter();
                    for (BlockPos p : BlockPos.betweenClosed(c.offset(-8, -3, -8), c.offset(8, 4, 8))) {
                        if (d.getBlockEntity(p) instanceof RewardCacheBlockEntity) cache = true;
                    }
                    helper.assertTrue(cache, "the reward cache came down");
                })
                .thenExecute(() -> {
                    for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) d.setChunkForced(chunk.x + x, chunk.z + z, false);
                })
                .thenSucceed();
    }

    @GameTest(template = ARENA, timeoutTicks = 200)
    public static void enteringStartsGateQuest(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.D);
        GateInstance g = instance(helper, PlayerRank.D);
        helper.assertTrue(GateService.arrive(p, g), "went through");
        helper.assertTrue(GateService.isDungeon(p.level()), "in the gate dimension");
        helper.assertTrue(p.blockPosition().closerThan(g.entrance(), 3), "at the entrance");
        Quest q = QuestEngine.data(p).active().stream().filter(x -> GateService.QUEST_TEMPLATE.equals(x.template())).findFirst().orElse(null);
        helper.assertTrue(q != null, "the gate quest started");
        QuestEngine.progress(p, GateService.BOSS_KEY, 1);
        QuestObjective boss = q.objectives().stream().filter(o -> o.target().equals(GateService.BOSS_KEY)).findFirst().orElseThrow();
        helper.assertTrue(boss.done(), "boss objective counts");
        // a second trip does not hand out a second quest
        GateService.arrive(p, g);
        helper.assertTrue(QuestEngine.data(p).active().stream().filter(x -> GateService.QUEST_TEMPLATE.equals(x.template())).count() == 1, "one quest per gate");
        GateService.leave(p, g);
        helper.assertTrue(p.level() == helper.getLevel(), "back in the world");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void trialOfDepthsNeedsAGate(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E);
        Quest q = QuestTemplates.create(QuestTemplates.TRIAL_OF_DEPTHS, p, QuestTemplate.Context.NONE);
        helper.assertTrue(q != null, "made");
        QuestObjective gate = q.objectives().stream().filter(o -> o.type() == ObjectiveType.CUSTOM && o.target().equals(GateService.CLEAR_KEY)).findFirst().orElse(null);
        helper.assertTrue(gate != null, "clear a gate is part of the trial");
        QuestEngine.start(p, q);
        QuestEngine.progress(p, GateService.CLEAR_KEY, 1);
        helper.assertTrue(gate.done(), "a clear counts");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void gateMonstersAreScaledAndElemental(GameTestHelper helper) {
        GateInstance g = instance(helper, PlayerRank.A);
        // an A-rank gate into the forge halls, whose element is fire
        g.setDungeon(com.beyondsolo.gate.GateRealm.EMBERFORGE, null);
        Mob mob = GateService.spawnMonster(helper.getLevel(), g, EntityType.ZOMBIE, helper.absolutePos(new BlockPos(1, 2, 1)));
        helper.assertTrue(mob != null && mob.getPersistentData().contains(GateService.MOB_TAG), "tagged as a gate monster");
        // the size roll moves health too (a small one has less), so the rank's health is measured at the size it rolled
        float size = com.beyondsolo.enemy.Enemies.sizeOf(mob);
        helper.assertTrue(mob.getMaxHealth() > 20 * (1 + GateTheme.A.mobHealthBonus()) * (1 + (size - 1) * 0.8f) - 0.5,
                "tougher by rank: " + mob.getMaxHealth() + " at size " + size);
        Zombie target = helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 2, 1));
        // big enough to live through an A-rank blow (a dead target takes no buildup)
        target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);
        target.setHealth(1000);
        mob.doHurtTarget(target);
        helper.assertTrue(Buildups.get(target, com.beyondsolo.combat.Statuses.BURN) > 0, "the forge's monsters burn");
        mob.discard();
        target.discard();
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void lootScalesWithRank(GameTestHelper helper) {
        RandomSource r = RandomSource.create(9);
        int low = 0, high = 0;
        for (int i = 0; i < 20; i++) {
            low += GateLoot.roll(PlayerRank.E, r).stream().mapToInt(ItemStack::getCount).sum();
            high += GateLoot.roll(PlayerRank.S, r).stream().mapToInt(ItemStack::getCount).sum();
        }
        helper.assertTrue(high > low * 2, "S caches hold much more than E caches");
        List<ItemStack> s = GateLoot.roll(PlayerRank.S, r);
        helper.assertTrue(s.stream().anyMatch(st -> st.is(net.minecraft.world.item.Items.NETHERITE_SCRAP)), "S caches have netherite");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void gateTimesSurviveTheDayStartingOver(GameTestHelper helper) {
        // opened late one day (tick 20000), looked at the next morning (tick 32248): 12248 ticks ago, not "just now",
        // which is what the time of day said, and the gate's tear flash stayed lit all morning
        helper.assertTrue(GateBlockEntity.ticksSince(32248, 20000, 0) == 12248f, "counted on the whole clock");
        helper.assertTrue(GateBlockEntity.ticksSince(32248, 32238, 0.5f) == 10.5f, "a moment ago, with the partial tick");
        helper.assertTrue(GateBlockEntity.ticksSince(32248, 32250, 0) == -2f, "a client a tick or two behind the server");
        helper.assertTrue(GateBlockEntity.ticksSince(32248, 90000, 0) > 1000, "a moment from the future counts as long ago");
        helper.succeed();
    }

    @GameTest(template = ARENA, timeoutTicks = 120)
    public static void clearedGateClosesInWorld(GameTestHelper helper) {
        GateInstance g = instance(helper, PlayerRank.E);
        g.setState(GateInstance.State.CLOSED);
        BlockPos pos = new BlockPos(3, 2, 3);
        helper.succeedWhen(() -> helper.assertBlockPresent(Blocks.AIR, pos));
    }
}
