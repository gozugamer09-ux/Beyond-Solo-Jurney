package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Safeguards;
import com.beyondsolo.economy.Economy;
import com.beyondsolo.economy.GraveRecovery;
import com.beyondsolo.economy.Graves;
import com.beyondsolo.quest.Quest;
import com.beyondsolo.quest.QuestCategory;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.quest.situation.Run;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The gravestone link: a hunter who fell out in the world is offered their grave back for gold when they get up. The
 * pack's grave mod is not in the test run, so these tests lay graves of their own ({@link TestGraves}), read by the
 * System exactly as it reads the grave mod's. Also: a /kill (the largest blow there is) still kills a hunter whose
 * health is scaled up, instead of leaving their health NaN.
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class GraveRecoveryGameTests {
    private static final String ARENA = "evaluation_zone";

    /** A hunter who has just got up after falling at {@code fell}. */
    private static ServerPlayer hunter(GameTestHelper helper, String name, BlockPos fell) {
        Graves.register(TestGraves.INSTANCE);
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        Economy.reset(p);
        p.getInventory().clearContent();
        p.setGameMode(GameType.SURVIVAL);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, PlayerRank.E, PlayerClass.WARRIOR);
        p.setLastDeathLocation(Optional.of(GlobalPos.of(helper.getLevel().dimension(), helper.absolutePos(fell))));
        return p;
    }

    @Nullable
    private static Quest offer(ServerPlayer p) {
        return GraveRecovery.openOffer(p);
    }

    /**
     * Getting up: the System offers to bring the grave back, and marks it. Short of gold, the offer stays and nothing
     * is taken. With the fee, everything comes back where it was (what was picked up since moves over), the fee is
     * paid and the grave is gone.
     */
    @GameTest(template = ARENA)
    public static void aGraveComesBackForGold(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, "fell_in_the_field", new BlockPos(2, 2, 2));
        TestGrave grave = TestGraves.INSTANCE.lay(helper.getLevel(), helper.absolutePos(new BlockPos(3, 2, 4)), p.getUUID(), 1000);
        grave.main.set(0, new ItemStack(Items.DIAMOND_SWORD));
        grave.main.set(5, new ItemStack(Items.BREAD, 12));
        grave.armor.set(EquipmentSlot.CHEST.getIndex(), new ItemStack(Items.IRON_CHESTPLATE));
        grave.offhand.set(0, new ItemStack(Items.SHIELD));
        grave.other.add(new ItemStack(Items.APPLE, 3));
        try {
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerRespawnEvent(p, false));
            Quest q = offer(p);
            helper.assertTrue(q != null, "the System offers the grave back");
            helper.assertTrue(q.category() == QuestCategory.SERVICE && q.status() == Quest.Status.OFFERED, "as a System service, only offered");
            helper.assertTrue(grave.pos.equals(Run.waypoint(q, helper.getLevel().dimension())) && q.extra().getBoolean(Run.WAYPOINT_OFFERED),
                    "the grave is marked while the offer is open");

            Economy.set(p, 40);
            QuestEngine.acceptLatest(p);
            helper.assertTrue(offer(p) != null, "short of gold: the offer stays");
            helper.assertTrue(Economy.gold(p) == 40 && TestGraves.INSTANCE.has(grave), "nothing taken, the grave untouched");

            Economy.set(p, 250);
            p.getInventory().setItem(0, new ItemStack(Items.WOODEN_PICKAXE));
            QuestEngine.acceptLatest(p);
            helper.assertTrue(offer(p) == null, "the offer is used up");
            helper.assertTrue(Economy.gold(p) == 250 - GraveRecovery.FEE, "a 100 gold fee: " + Economy.gold(p));
            helper.assertTrue(!TestGraves.INSTANCE.has(grave), "the grave is gone");
            helper.assertTrue(p.getInventory().getItem(0).is(Items.DIAMOND_SWORD), "the sword is back in its slot");
            helper.assertTrue(p.getInventory().getItem(5).is(Items.BREAD) && p.getInventory().getItem(5).getCount() == 12, "so is the bread");
            helper.assertTrue(p.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "the chestplate is worn again");
            helper.assertTrue(p.getOffhandItem().is(Items.SHIELD), "the shield is in the off hand");
            helper.assertTrue(count(p, Items.APPLE) == 3, "the rest is in the bag");
            helper.assertTrue(count(p, Items.WOODEN_PICKAXE) == 1, "what was picked up since moved over, not lost");
        } finally {
            TestGraves.INSTANCE.clear(p.getUUID());
        }
        helper.succeed();
    }

    /** No grave where the hunter fell (none laid, or an empty one): nothing is offered. */
    @GameTest(template = ARENA)
    public static void noGraveNoOffer(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, "fell_with_nothing", new BlockPos(2, 2, 2));
        UUID someone = UUID.randomUUID();
        try {
            helper.assertTrue(GraveRecovery.offerNewest(p) == null && offer(p) == null, "no grave, no offer");
            TestGraves.INSTANCE.lay(helper.getLevel(), helper.absolutePos(new BlockPos(2, 2, 3)), p.getUUID(), 1000);
            helper.assertTrue(GraveRecovery.offerNewest(p) == null && offer(p) == null, "an empty grave, no offer");
            TestGrave theirs = TestGraves.INSTANCE.lay(helper.getLevel(), helper.absolutePos(new BlockPos(3, 2, 3)), someone, 2000);
            theirs.other.add(new ItemStack(Items.DIAMOND));
            helper.assertTrue(GraveRecovery.offerNewest(p) == null, "someone else's grave is not theirs to buy back");
        } finally {
            TestGraves.INSTANCE.clear(p.getUUID());
            TestGraves.INSTANCE.clear(someone);
        }
        helper.succeed();
    }

    /**
     * Walking back works too: once the grave is emptied some other way the offer is taken away, and accepting one whose
     * grave is gone costs nothing.
     */
    @GameTest(template = ARENA)
    public static void aGraveEmptiedOnFootEndsTheOffer(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, "walked_back", new BlockPos(2, 2, 2));
        try {
            TestGrave grave = TestGraves.INSTANCE.lay(helper.getLevel(), helper.absolutePos(new BlockPos(2, 2, 4)), p.getUUID(), 1000);
            grave.other.add(new ItemStack(Items.IRON_INGOT, 7));
            helper.assertTrue(GraveRecovery.offerNewest(p) != null && offer(p) != null, "offered");
            Economy.set(p, 500);
            grave.other.clear();
            QuestEngine.acceptLatest(p);
            helper.assertTrue(offer(p) == null, "a grave already empty uses the offer up");
            helper.assertTrue(Economy.gold(p) == 500, "and costs nothing");

            grave.other.add(new ItemStack(Items.IRON_INGOT, 7));
            helper.assertTrue(GraveRecovery.offerNewest(p) != null, "offered again");
            TestGraves.INSTANCE.clear(p.getUUID());
            p.tickCount = 11;
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
            helper.assertTrue(offer(p) == null, "the grave emptied on foot: the offer is taken away");
        } finally {
            TestGraves.INSTANCE.clear(p.getUUID());
        }
        helper.succeed();
    }

    /** Falling again before taking the offer: the newest grave is the one offered, and only one offer is open. */
    @GameTest(template = ARENA)
    public static void theNewestGraveIsOffered(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, "fell_twice", new BlockPos(2, 2, 2));
        try {
            TestGrave first = TestGraves.INSTANCE.lay(helper.getLevel(), helper.absolutePos(new BlockPos(1, 2, 1)), p.getUUID(), 1000);
            first.other.add(new ItemStack(Items.COAL, 5));
            GraveRecovery.offerNewest(p);
            TestGrave second = TestGraves.INSTANCE.lay(helper.getLevel(), helper.absolutePos(new BlockPos(4, 2, 4)), p.getUUID(), 2000);
            second.other.add(new ItemStack(Items.EMERALD, 2));
            GraveRecovery.offerNewest(p);
            long open = QuestEngine.data(p).offers().stream().filter(q -> GraveRecovery.TEMPLATE.equals(q.template())).count();
            helper.assertTrue(open == 1, "one grave offer open: " + open);
            helper.assertTrue(second.pos.equals(Run.waypoint(offer(p), helper.getLevel().dimension())), "the newer grave is the one offered");
        } finally {
            TestGraves.INSTANCE.clear(p.getUUID());
        }
        helper.succeed();
    }

    /**
     * A /kill is the largest blow a float holds; grown for a hunter's bigger health it used to turn infinite, and the
     * damage pipeline took infinity from infinity: health and absorption NaN for good, no dying, no health shown. Every
     * blow comes out of the hooks finite now, and a hunter already caught that way is mended.
     */
    @GameTest(template = ARENA)
    public static void aKillStaysANumber(GameTestHelper helper) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "killed_by_command"));
        SystemAPI.reset(p);
        p.setGameMode(GameType.SURVIVAL);
        SystemAPI.awaken(p, PlayerRank.S, PlayerClass.MAGE);
        SystemAPI.setLevel(p, 60);
        helper.assertTrue(Balance.legacyScale(SystemAPI.get(p)) > 1.01, "a hunter whose health is scaled up");
        LivingIncomingDamageEvent kill = NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(p, new DamageContainer(p.damageSources().genericKill(), Float.MAX_VALUE)));
        helper.assertTrue(Float.isFinite(kill.getAmount()) && kill.getAmount() > 1e30f, "the kill stays a finite, huge blow: " + kill.getAmount());
        LivingIncomingDamageEvent nan = NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(p, new DamageContainer(p.damageSources().generic(), Float.NaN)));
        helper.assertTrue(nan.getAmount() == 0, "a blow that is not a number lands as nothing: " + nan.getAmount());

        p.setAbsorptionAmount(Float.NaN);
        p.setHealth(Float.NaN);
        helper.assertTrue(Float.isNaN(p.getHealth()), "caught the old way");
        helper.assertTrue(Safeguards.mend(p), "mended");
        helper.assertTrue(p.getHealth() == p.getMaxHealth() && p.getAbsorptionAmount() == 0, "full health, no NaN shield");
        helper.assertTrue(!Safeguards.mend(p), "nothing left to mend");
        SystemAPI.reset(p);
        helper.succeed();
    }

    private static int count(ServerPlayer p, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(item)) n += s.getCount();
        }
        return n;
    }

    // ------------------------------------------------------------------ graves of the tests' own

    /** A grave laid by a test. */
    static final class TestGrave implements Graves.Grave {
        final ResourceKey<Level> dimension;
        final BlockPos pos;
        final UUID owner;
        final long time;
        final NonNullList<ItemStack> main = NonNullList.withSize(36, ItemStack.EMPTY);
        final NonNullList<ItemStack> armor = NonNullList.withSize(4, ItemStack.EMPTY);
        final NonNullList<ItemStack> offhand = NonNullList.withSize(1, ItemStack.EMPTY);
        final List<ItemStack> other = new ArrayList<>();

        TestGrave(ResourceKey<Level> dimension, BlockPos pos, UUID owner, long time) {
            this.dimension = dimension;
            this.pos = pos;
            this.owner = owner;
            this.time = time;
        }

        @Override public BlockPos pos() { return pos; }
        @Override public UUID owner() { return owner; }
        @Override public long timestamp() { return time; }

        @Override
        public int items() {
            int n = 0;
            for (List<ItemStack> list : List.of(main, armor, offhand, other)) for (ItemStack s : list) n += s.getCount();
            return n;
        }

        @Override
        public Graves.Contents take() {
            Graves.Contents c = new Graves.Contents(copy(main), copy(armor), copy(offhand), copy(other), null);
            TestGraves.INSTANCE.graves.remove(dimension.location() + "@" + pos.asLong());
            return c;
        }

        private static List<ItemStack> copy(List<ItemStack> list) {
            List<ItemStack> out = new ArrayList<>();
            for (ItemStack s : list) out.add(s.copy());
            return out;
        }
    }

    /** The graves the tests lay, found the way a grave mod's are. */
    static final class TestGraves implements Graves.Source {
        static final TestGraves INSTANCE = new TestGraves();
        final Map<String, TestGrave> graves = new ConcurrentHashMap<>();

        TestGrave lay(ServerLevel level, BlockPos pos, UUID owner, long time) {
            TestGrave g = new TestGrave(level.dimension(), pos, owner, time);
            graves.put(level.dimension().location() + "@" + pos.asLong(), g);
            return g;
        }

        boolean has(TestGrave g) {
            return graves.containsValue(g);
        }

        void clear(UUID owner) {
            graves.values().removeIf(g -> g.owner.equals(owner));
        }

        @Override
        @Nullable
        public Graves.Grave newest(ServerLevel level, BlockPos near, UUID owner) {
            ChunkPos c = new ChunkPos(near);
            TestGrave best = null;
            for (TestGrave g : graves.values()) {
                if (g.dimension != level.dimension() || !g.owner.equals(owner)) continue;
                ChunkPos gc = new ChunkPos(g.pos);
                if (Math.abs(gc.x - c.x) > Graves.SEARCH_CHUNKS || Math.abs(gc.z - c.z) > Graves.SEARCH_CHUNKS) continue;
                if (best == null || g.time > best.time) best = g;
            }
            return best;
        }

        @Override
        @Nullable
        public Graves.Grave at(ServerLevel level, BlockPos pos) {
            return graves.get(level.dimension().location() + "@" + pos.asLong());
        }
    }
}
