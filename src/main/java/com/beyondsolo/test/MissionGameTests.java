package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.chronicle.ChronicleModule;
import com.beyondsolo.chronicle.title.Feat;
import com.beyondsolo.chronicle.title.TitleService;
import com.beyondsolo.economy.Economy;
import com.beyondsolo.economy.ShopService;
import com.beyondsolo.quest.Quest;
import com.beyondsolo.quest.QuestCategory;
import com.beyondsolo.quest.QuestData;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTemplate;
import com.beyondsolo.quest.QuestTemplates;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.quest.mission.Mission;
import com.beyondsolo.quest.mission.Missions;
import com.beyondsolo.registry.ModItems;
import com.beyondsolo.reward.BoxKind;
import com.beyondsolo.reward.RewardBoxItem;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.tower.TowerAPI;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The System's missions board ({@code quest.mission.Missions}). Run with {@code ./gradlew runGameTestServer}. */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MissionGameTests {
    private static final String ARENA = "evaluation_zone";
    /** The pages the System window has that a mission may point at. */
    private static final Set<String> PAGES = Set.of("status", "shop", "quests", "skills", "forge", "craft", "gates", "guild", "home", "citadel");

    /** A fresh hunter of the rank whose quest log has begun (null: not evaluated). */
    private static ServerPlayer hunter(GameTestHelper helper, PlayerRank rank) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "missioner"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        if (rank != null) {
            SystemAPI.awaken(p, rank, PlayerClass.WARRIOR);
            QuestTestAccess.markStarted(p);
        }
        return p;
    }

    private static Mission mission(String id) {
        Mission m = Missions.byId(id);
        if (m == null) throw new IllegalStateException("no mission " + id);
        return m;
    }

    private static int count(ServerPlayer p, ItemStack like) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (ItemStack.isSameItemSameComponents(s, like)) n += s.getCount();
        return n;
    }

    @GameTest(template = ARENA)
    public static void everySystemHasItsMission(GameTestHelper helper) {
        List<Mission> all = Missions.all();
        helper.assertTrue(all.size() == 35, "35 missions on the board, got " + all.size());
        Set<String> ids = new HashSet<>();
        for (Mission m : all) helper.assertTrue(ids.add(m.id()), "one mission per id: " + m.id());
        for (PlayerRank r : PlayerRank.values()) {
            int n = Missions.of(r).size();
            helper.assertTrue(n >= 5 && n <= 7, r + "-rank board holds 5 to 7 missions, got " + n);
        }
        JsonObject en = TranslationGameTests.read("beyondsolo_missions", "en_us");
        helper.assertTrue(en != null, "the missions' English is there");
        ServerPlayer p = hunter(helper, PlayerRank.S);
        for (Mission m : all) {
            String key = "mission.beyondsolo." + m.id();
            for (String k : List.of(key, key + ".desc", key + ".goal")) helper.assertTrue(en.has(k), "no English for " + k);
            if (m.page().isEmpty()) helper.assertTrue(en.has("missions.beyondsolo.place." + m.place()), m.id() + " says where it is done");
            else helper.assertTrue(PAGES.contains(m.page()), m.id() + " points at a page the window has: " + m.page());
            helper.assertTrue(m.xp() > 0 && m.goal().count() > 0, m.id() + " asks something and pays");
            // every record reads on a hunter who has done nothing yet
            if (m.goal().read() != null) {
                try {
                    long v = m.goal().read().applyAsLong(p);
                    helper.assertTrue(v == 0, m.id() + " reads 0 on a new hunter, got " + v);
                } catch (RuntimeException e) {
                    helper.fail(m.id() + "'s record can't be read: " + e);
                }
            } else {
                helper.assertTrue(m.goal().deed() != null, m.id() + " counts a deed or a record");
            }
            Quest q = QuestTemplates.create(m.template(), p, QuestTemplate.Context.NONE);
            helper.assertTrue(q != null && q.category() == QuestCategory.MISSION, m.id() + " is a mission quest");
            helper.assertTrue(q.rankTier() == m.rank().tier(), m.id() + " carries its board's rank");
            helper.assertTrue(q.objectives().size() == 1 && q.objectives().get(0).required() == m.goal().count(), m.id() + " has its one goal");
            helper.assertTrue(q.penalty().isNone(), m.id() + " has no penalty");
        }
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void aRankOpensItsBoard(GameTestHelper helper) {
        ServerPlayer fresh = hunter(helper, null);
        helper.assertTrue(Missions.take(fresh, "shop") == Missions.Answer.NOT_YET, "nothing before the evaluation");

        ServerPlayer p = hunter(helper, PlayerRank.E);
        helper.assertTrue(Missions.take(p, "nonsense") == Missions.Answer.UNKNOWN, "no such mission");
        helper.assertTrue(Missions.take(p, "refine") == Missions.Answer.LOCKED, "a D-rank mission is shut to an E-rank");
        helper.assertTrue(Missions.take(p, "shop") == Missions.Answer.TAKEN, "an E-rank mission is open");
        helper.assertTrue(Missions.take(p, "shop") == Missions.Answer.ALREADY, "taken once");
        Quest q = Missions.quest(QuestEngine.data(p), mission("shop"));
        helper.assertTrue(q != null && q.status() == Quest.Status.ACTIVE, "the mission is a quest in the log");

        SystemAPI.setRank(p, PlayerRank.D);
        helper.assertTrue(Missions.take(p, "refine") == Missions.Answer.TAKEN, "a D-rank opens the D board");
        helper.assertTrue(Missions.take(p, "guild") == Missions.Answer.LOCKED, "but not the C board");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void threeAtOnceAndGivingUpCostsNothing(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        for (String id : List.of("stat_points", "shop", "skill")) {
            helper.assertTrue(Missions.take(p, id) == Missions.Answer.TAKEN, id + " taken");
        }
        helper.assertTrue(Missions.take(p, "weakness") == Missions.Answer.FULL, "three at once");
        QuestData data = QuestEngine.data(p);
        Quest shop = Missions.quest(data, mission("shop"));
        float exhaustion = SystemAPI.get(p).exhaustion();
        helper.assertTrue(QuestEngine.abandon(p, shop.id()), "a mission can be given up");
        helper.assertTrue(Missions.quest(data, mission("shop")) == null && !data.hasFinished(mission("shop").template()), "back on the board");
        helper.assertTrue(data.failedCount() == 0, "giving up isn't failing");
        helper.assertTrue(SystemAPI.get(p).exhaustion() == exhaustion, "and costs nothing");
        helper.assertTrue(Missions.taken(data) == 2, "two left taken");
        helper.assertTrue(Missions.take(p, "shop") == Missions.Answer.TAKEN, "taken again");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void deedsCountFromTheirSystems(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        // high enough that a mission's XP doesn't bring a level (and its points) with it
        SystemAPI.setLevel(p, 30);
        QuestData data = QuestEngine.data(p);
        Mission stats = mission("stat_points");
        // points spent before taking it don't count
        SystemAPI.addStatPoints(p, 10);
        SystemAPI.allocateStat(p, Stat.STR);
        helper.assertTrue(Missions.take(p, "stat_points") == Missions.Answer.TAKEN, "taken");
        helper.assertTrue(Missions.quest(data, stats).objectives().get(0).progress() == 0, "counted from when it was taken");
        SystemAPI.allocateStat(p, Stat.VIT);
        SystemAPI.allocateStat(p, Stat.AGI);
        helper.assertTrue(Missions.quest(data, stats).objectives().get(0).progress() == 2, "two points spent");
        int points = SystemAPI.get(p).statPoints();
        SystemAPI.allocateStat(p, Stat.INT);
        helper.assertTrue(data.hasFinished(stats.template()), "three points spent: done");
        helper.assertTrue(SystemAPI.get(p).statPoints() == points - 1 + stats.points(), "it paid its stat point");

        // the shop reports a purchase, and the mission pays its tonics
        helper.assertTrue(Missions.take(p, "shop") == Missions.Answer.TAKEN, "shop taken");
        Economy.set(p, 1000);
        helper.assertTrue(ShopService.buy(p, "cooked_beef", 1) == ShopService.Result.OK, "bought");
        helper.assertTrue(data.hasFinished(mission("shop").template()), "a purchase finishes it");
        helper.assertTrue(count(p, new ItemStack(ModItems.CLOTTING_TONIC.get())) == 2, "two tonics paid");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void recordsCountFromWhenTaken(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        QuestData data = QuestEngine.data(p);
        Mission daily = mission("daily");
        TitleService.data(p).add(Feat.DAILIES.id(), 4);
        helper.assertTrue(Missions.take(p, "daily") == Missions.Answer.TAKEN, "taken");
        Missions.tick(p);
        helper.assertTrue(Missions.quest(data, daily).objectives().get(0).progress() == 0, "dailies done before don't count");
        TitleService.data(p).add(Feat.DAILIES.id(), 1);
        Missions.tick(p);
        helper.assertTrue(data.hasFinished(daily.template()), "one more daily: done");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void aRecordAlreadyMetIsDoneOnTheSpot(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.B);
        QuestData data = QuestEngine.data(p);
        TowerAPI.data(p).highest = 12;
        helper.assertTrue(Missions.take(p, "citadel") == Missions.Answer.TAKEN, "taken");
        helper.assertTrue(data.hasFinished(mission("citadel").template()), "floor 12 already: done on the spot");

        helper.assertTrue(Missions.take(p, "citadel_deep") == Missions.Answer.TAKEN, "the deeper one taken");
        Quest deep = Missions.quest(data, mission("citadel_deep"));
        helper.assertTrue(deep != null && deep.objectives().get(0).progress() == 12, "it shows where they stand: 12 of 40");
        TowerAPI.data(p).highest = 40;
        Missions.tick(p);
        helper.assertTrue(data.hasFinished(mission("citadel_deep").template()), "floor 40: done");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void aWholeBoardPaysABoxAndEveryBoardTheTitle(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.S);
        QuestData data = QuestEngine.data(p);
        List<Mission> e = Missions.of(PlayerRank.E);
        for (int i = 0; i < e.size() - 1; i++) QuestTestAccess.markFinished(p, e.get(i).template());
        Mission last = e.get(e.size() - 1);
        Quest q = QuestEngine.start(p, last.template(), QuestTemplate.Context.NONE);
        ItemStack box = RewardBoxItem.of(BoxKind.BLESSED, PlayerRank.E, 1);
        helper.assertTrue(count(p, box) == 0, "no box yet");
        QuestTestAccess.addProgress(p, q, 100);
        helper.assertTrue(Missions.rankDone(data, PlayerRank.E), "the E board is done");
        helper.assertTrue(count(p, box) == 1, "a blessed E-rank box for it");
        helper.assertTrue(!ChronicleModule.data(p).hasTitle(Missions.TITLE), "no title for one board");

        Mission end = null;
        for (Mission m : Missions.all()) {
            if (data.hasFinished(m.template())) continue;
            if (end != null) QuestTestAccess.markFinished(p, end.template());
            end = m;
        }
        Quest finale = QuestEngine.start(p, end.template(), QuestTemplate.Context.NONE);
        QuestTestAccess.addProgress(p, finale, 100);
        helper.assertTrue(Missions.done(data) == Missions.all().size(), "every mission done");
        helper.assertTrue(ChronicleModule.data(p).hasTitle(Missions.TITLE), "Through Every Door");
        helper.assertTrue(count(p, RewardBoxItem.of(BoxKind.BLESSED, end.rank(), 1)) == 1, "and the last board's box");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void theSystemTellsOfEachRankOnce(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        QuestData data = QuestEngine.data(p);
        p.tickCount = 400;
        Missions.tick(p);
        helper.assertTrue(data.mark(Missions.TOLD) == 0, "not before the first System quest is done");
        QuestTestAccess.markFinished(p, QuestTemplates.SET_LINE.get(0));
        Missions.tick(p);
        helper.assertTrue(data.mark(Missions.TOLD) == 1, "the E board told");
        SystemAPI.setRank(p, PlayerRank.C);
        Missions.tick(p);
        helper.assertTrue(data.mark(Missions.TOLD) == 3, "the C board told");
        Missions.seen(p, PlayerRank.S.tier());
        helper.assertTrue(data.mark(Missions.SEEN) == 3, "looked at up to the hunter's own rank, not beyond");
        QuestEngine.reset(p);
        helper.assertTrue(data.mark(Missions.TOLD) == 0 && data.mark(Missions.SEEN) == 0, "a wiped quest log forgets the board");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void operatorCommandsRunTheBoard(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerRank.E);
        QuestData data = QuestEngine.data(p);
        try {
            run(p, "solo mission take shop");
            helper.assertTrue(data.has(mission("shop").template()), "taken by command");
            run(p, "solo mission done refine");
            helper.assertTrue(data.hasFinished(mission("refine").template()), "done by command, whatever the rank");
            run(p, "solo mission list");
            run(p, "solo mission reset");
            helper.assertTrue(Missions.done(data) == 0 && Missions.taken(data) == 0, "the board as new");
            run(p, "solo mission done all");
            helper.assertTrue(Missions.done(data) == Missions.all().size(), "every mission done");
            helper.assertTrue(ChronicleModule.data(p).hasTitle(Missions.TITLE), "and the title with it");
        } catch (CommandSyntaxException e) {
            helper.fail("command failed: " + e.getMessage());
        }
        helper.succeed();
    }

    private static int run(ServerPlayer p, String command) throws CommandSyntaxException {
        return p.server.getCommands().getDispatcher().execute(command, p.createCommandSourceStack().withPermission(4).withSuppressedOutput());
    }

    private MissionGameTests() {}
}
