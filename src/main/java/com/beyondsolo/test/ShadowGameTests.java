package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.job.JobAPI;
import com.beyondsolo.job.Subclass;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.shadow.ShadowData;
import com.beyondsolo.shadow.ShadowEntity;
import com.beyondsolo.shadow.ShadowRank;
import com.beyondsolo.shadow.ShadowRecord;
import com.beyondsolo.shadow.ShadowService;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/** Shadow army tests. Run with {@code ./gradlew runGameTestServer}. */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShadowGameTests {
    private static final String ARENA = "evaluation_zone";

    /** A C-rank mage with a subclass (a necromancer unless another is given), army emptied. */
    private static ServerPlayer player(GameTestHelper helper, Subclass subclass) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "raiser"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        SkillAPI.reset(p);
        JobAPI.reset(p);
        p.setGameMode(GameType.CREATIVE);
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, PlayerRank.C, subclass.base());
        JobAPI.changeJob(p, subclass);
        ShadowService.reset(p);
        return p;
    }

    private static List<ShadowService.Soul> souls(ServerPlayer p) {
        return ShadowService.souls().stream().filter(s -> s.owner().equals(p.getUUID())).toList();
    }

    private static void kill(GameTestHelper helper, ServerPlayer p, Zombie z) {
        NeoForge.EVENT_BUS.post(new LivingDeathEvent(z, p.damageSources().playerAttack(p)));
        z.discard();
    }

    private static List<ShadowEntity> shadowsOf(GameTestHelper helper, ServerPlayer p) {
        return helper.getLevel().getEntitiesOfClass(ShadowEntity.class, p.getBoundingBox().inflate(16),
                e -> p.getUUID().equals(e.getOwnerUUID()) && e.isAlive());
    }

    @GameTest(template = ARENA)
    public static void onlyNecromancersLeaveSouls(GameTestHelper helper) {
        ServerPlayer pyro = player(helper, Subclass.PYROMANCER);
        kill(helper, pyro, helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 2, 2)));
        helper.assertTrue(souls(pyro).isEmpty(), "a pyromancer's kill leaves no soul");
        helper.assertFalse(ShadowService.canRaise(pyro), "only necromancers raise shadows");

        ServerPlayer necro = player(helper, Subclass.NECROMANCER);
        helper.assertTrue(ShadowService.canRaise(necro), "necromancers raise shadows");
        kill(helper, necro, helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 2, 2)));
        helper.assertTrue(souls(necro).size() == 1, "a necromancer's kill leaves a soul");
        helper.assertTrue(souls(necro).get(0).tries() == ShadowService.TRIES, "three tries");
        ShadowService.reset(necro);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void becomingANecromancerGivesASteed(GameTestHelper helper) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "steed"));
        SystemAPI.reset(p);
        JobAPI.reset(p);
        ShadowService.reset(p);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, PlayerRank.C, PlayerClass.MAGE);
        JobAPI.changeJob(p, Subclass.NECROMANCER);
        ShadowData army = ShadowService.army(p);
        helper.assertTrue(army.size() == 1 && army.byIndex(0).isMount() && army.byIndex(0).named(), "a named shadow steed");
        ShadowService.reset(p);
        helper.succeed();
    }

    @GameTest(template = ARENA, timeoutTicks = 200)
    public static void extractionRaisesAShadow(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        kill(helper, p, helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 2, 1)));
        ShadowService.forceNext(p, true);
        helper.assertTrue(ShadowService.startExtraction(p), "a soul is in reach");
        helper.assertTrue(souls(p).get(0).inRitual(), "the ritual runs");
        helper.runAfterDelay(ShadowService.RITUAL_TICKS + 6, () -> {
            ShadowData army = ShadowService.army(p);
            helper.assertTrue(army.size() == 1, "one shadow in the army, got " + army.size());
            ShadowRecord r = army.byIndex(0);
            helper.assertTrue(r.type().getPath().equals("zombie") && r.role() == ShadowRecord.Role.WARRIOR, "a zombie warrior");
            helper.assertTrue(r.rank() == ShadowRank.HUSK, "weak creatures start as husks");
            helper.assertTrue(souls(p).isEmpty(), "the soul was used");
            helper.assertTrue(army.activeCount() == 1 && shadowsOf(helper, p).size() == 1, "it rose where it fell");
            ShadowEntity e = shadowsOf(helper, p).get(0);
            helper.assertTrue(e.isAlliedTo(p) && !e.canFight(p), "it never fights its master");
            ShadowService.reset(p);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA)
    public static void theRaiseKeyHeldThroughARitualCallsNoOne(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.SOLDIER, false);
        kill(helper, p, helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 2, 1)));
        ShadowService.rise(p);
        helper.assertTrue(souls(p).size() == 1 && souls(p).get(0).inRitual(), "the first press starts the ritual");
        int said = ShadowService.saidCount(p);
        // the key held down through the ritual: its repeats come in as more presses
        for (int i = 0; i < 10; i++) ShadowService.rise(p);
        helper.assertTrue(ShadowService.army(p).activeCount() == 0, "no shadow was called out over the ritual");
        helper.assertTrue(ShadowService.saidCount(p) == said, "and no pop-up was sent: " + ShadowService.lastSaid(p));
        ShadowService.reset(p);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void theSoulLookedAtIsTheOneThatRises(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        net.minecraft.world.phys.Vec3 at = p.position();
        // a wolf fell at the necromancer's side, a skeleton a few steps off: a pack's souls side by side
        ShadowService.addSoul(p, helper.getLevel(), at.add(1.5, 0, 0), EntityType.WOLF, 8, 2, 0.3f, false, -1);
        ShadowService.addSoul(p, helper.getLevel(), at.add(0, 0, 5), EntityType.SKELETON, 20, 2, 0.25f, false, -1);
        // looking south (+z), a little down, at the skeleton's soul
        p.setYRot(0);
        p.setXRot(10);
        ShadowService.Soul aimed = ShadowService.aim(p).soul();
        helper.assertTrue(aimed != null && aimed.type().getPath().equals("skeleton"), "the soul looked at, though another lies nearer");
        // looking down at the wolf's (east, +x)
        p.setYRot(-90);
        p.setXRot(40);
        aimed = ShadowService.aim(p).soul();
        helper.assertTrue(aimed != null && aimed.type().getPath().equals("wolf"), "the wolf's when looked at");
        // looking up at the sky: the nearest
        p.setYRot(180);
        p.setXRot(-40);
        aimed = ShadowService.aim(p).soul();
        helper.assertTrue(aimed != null && aimed.type().getPath().equals("wolf"), "none looked at: the nearest");
        ShadowService.forceNext(p, true);
        p.setYRot(0);
        p.setXRot(10);
        helper.assertTrue(ShadowService.startExtraction(p), "the ritual starts");
        ShadowService.Soul skeleton = souls(p).stream().filter(s -> s.type().getPath().equals("skeleton")).findFirst().orElse(null);
        helper.assertTrue(skeleton != null && skeleton.inRitual(), "on the skeleton's soul");
        ShadowService.reset(p);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void aSoulOutOfReachSaysComeCloser(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.SOLDIER, false);
        ShadowService.addSoul(p, helper.getLevel(), p.position().add(0, 0, 12), EntityType.WOLF, 8, 2, 0.3f, false, -1);
        p.setYRot(0);
        p.setXRot(5);
        ShadowService.rise(p);
        helper.assertTrue(souls(p).size() == 1 && !souls(p).get(0).inRitual(), "too far to extract");
        helper.assertTrue(ShadowService.army(p).activeCount() == 0, "and the army is not called instead");
        helper.assertTrue("shadow.beyondsolo.too_far".equals(ShadowService.lastSaid(p)), "it says to come closer: " + ShadowService.lastSaid(p));
        ShadowService.reset(p);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void whyNoShadowAnswersIsSaidPlainly(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        ShadowRecord steed = ShadowService.give(p, EntityType.SKELETON_HORSE, ShadowRank.SOLDIER, false);
        helper.assertTrue(steed.isMount(), "a steed");
        ShadowService.rise(p);
        helper.assertTrue("shadow.beyondsolo.none_ready.mount_only".equals(ShadowService.lastSaid(p)),
                "an army of only its steed says so: " + ShadowService.lastSaid(p));
        helper.assertTrue(ShadowService.army(p).activeCount() == 0, "the raise key never calls the steed");
        ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.SOLDIER, false);
        helper.assertTrue(ShadowService.summonAll(p) == 1, "the zombie answers");
        ShadowService.rise(p);
        helper.assertTrue("shadow.beyondsolo.none_ready.all_out".equals(ShadowService.lastSaid(p)),
                "every shadow already out says so: " + ShadowService.lastSaid(p));
        int said = ShadowService.saidCount(p);
        ShadowService.rise(p);
        helper.assertTrue(ShadowService.saidCount(p) == said, "and is not said again a moment later");
        ShadowService.reset(p);
        helper.succeed();
    }

    /**
     * For a failure: what became of each shadow (out with its body standing, out with no body found, back resting, or
     * fallen and recovering), to tell a slot freed by a fall from one freed by a body taken out of the world.
     */
    private static String field(GameTestHelper helper, ServerPlayer p) {
        ShadowData army = ShadowService.army(p);
        long now = helper.getLevel().getGameTime();
        StringBuilder b = new StringBuilder();
        for (ShadowRecord s : army.shadows()) {
            UUID eid = army.entityOf(s.id());
            net.minecraft.world.entity.Entity e = eid == null ? null : helper.getLevel().getEntity(eid);
            if (b.length() > 0) b.append(", ");
            b.append(s.type().getPath()).append(' ');
            if (eid == null) b.append(s.recovering(now) ? "fallen" : "resting");
            else if (e == null) b.append("out, no body found");
            else b.append(e.isAlive() ? "out" : "out, body " + e.getRemovalReason());
        }
        return b.toString();
    }

    /** A creature's last blow, whose it was (a creative hunter's passes invulnerability), and where it stood. */
    private static String cause(net.minecraft.world.entity.LivingEntity e) {
        net.minecraft.world.damagesource.DamageSource d = e.getLastDamageSource();
        String at = " at y " + Math.round(e.getY());
        if (d == null) return "nothing known," + at;
        net.minecraft.world.entity.Entity by = d.getEntity();
        String whose = by == null ? "" : " from " + by.getType().getDescriptionId()
                + (by instanceof net.minecraft.world.entity.player.Player pl && pl.getAbilities().instabuild ? " (creative)" : "");
        return d.getMsgId() + whose + "," + at;
    }

    @GameTest(template = ARENA, timeoutTicks = 200)
    public static void aShadowRisesEvenIntoAFullField(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        int limit = ShadowService.activeLimit(p);
        for (int i = 0; i < limit; i++) ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.SOLDIER, false);
        helper.assertTrue(ShadowService.summonAll(p) == limit, "the field is full");
        // in the full run a neighbouring test can fell one of them mid-wait (three times, 2026-12-03); a fall frees a
        // place and the wolf then rightly stays out, so nothing may hurt them here. They come out a few ticks apart
        // (summonAll staggers them), so each is made invulnerable as it arrives; if one falls all the same, the
        // failure says what felled it.
        List<UUID> fieldIds = List.copyOf(ShadowService.army(p).active().keySet());
        java.util.Set<ShadowEntity> standing = new java.util.HashSet<>();
        String[] felled = {""};
        helper.onEachTick(() -> {
            for (UUID id : fieldIds) {
                UUID body = ShadowService.army(p).entityOf(id);
                if (body != null && helper.getLevel().getEntity(body) instanceof ShadowEntity s && standing.add(s)) s.setInvulnerable(true);
            }
            for (ShadowEntity s : standing) if (felled[0].isEmpty() && !s.isAlive()) felled[0] = "; felled by " + cause(s);
        });
        ShadowService.Soul soul = ShadowService.addSoul(p, helper.getLevel(), p.position().add(2, 0, 0), EntityType.WOLF, 8, 2, 0.3f, false, -1);
        ShadowRecord r = ShadowService.extractNow(p, soul);
        helper.assertTrue(r != null && r.type().getPath().equals("wolf"), "the wolf's shadow joins");
        helper.assertTrue(ShadowService.army(p).isActive(r.id()), "and rises where it fell all the same");
        helper.runAfterDelay(ShadowService.RISE_THEN_REST_TICKS + 4, () -> {
            ShadowData army = ShadowService.army(p);
            helper.assertTrue(standing.size() == limit, "the whole field stood up, kept from harm: " + standing.size() + " of " + limit);
            helper.assertFalse(army.isActive(r.id()), "then sinks into its master's shadow to wait (field " + army.used() + " of "
                    + ShadowService.activeLimit(p) + ": " + field(helper, p) + felled[0] + ")");
            helper.assertTrue(army.get(r.id()) != null && army.used() <= limit, "kept in the army, the field back to its limit");
            ShadowService.reset(p);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 260)
    public static void aSoulRefusesThreeTimesThenCrumbles(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        kill(helper, p, helper.spawn(EntityType.ZOMBIE, new BlockPos(2, 2, 1)));
        float health = souls(p).get(0).health();
        int step = ShadowService.RITUAL_TICKS + 4;
        ShadowService.forceNext(p, false);
        ShadowService.startExtraction(p);
        helper.runAfterDelay(step, () -> {
            helper.assertTrue(souls(p).size() == 1 && souls(p).get(0).tries() == 2, "two tries left");
            ShadowService.forceNext(p, false);
            ShadowService.startExtraction(p);
            helper.runAfterDelay(step, () -> {
                ShadowService.forceNext(p, false);
                ShadowService.startExtraction(p);
                helper.runAfterDelay(step, () -> {
                    helper.assertTrue(souls(p).isEmpty(), "the soul crumbled");
                    helper.assertTrue(ShadowService.army(p).size() == 0, "nothing was raised");
                    helper.assertTrue(ShadowService.army(p).essence() == com.beyondsolo.shadow.ShadowPromotions.soulEssence(health, false),
                            "what was left of it drifted into its master's shadow: " + ShadowService.army(p).essence());
                    ShadowService.reset(p);
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 120)
    public static void bossSoulsBecomeNamedElites(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        ShadowService.addSoul(p, helper.getLevel(), p.position(), EntityType.WARDEN, 500, 30, 0.3f, true, 4);
        ShadowService.forceNext(p, true);
        ShadowService.startExtraction(p);
        helper.runAfterDelay(ShadowService.RITUAL_TICKS + 6, () -> {
            ShadowRecord r = ShadowService.army(p).byIndex(0);
            helper.assertTrue(r != null && r.boss() && r.named(), "a named boss shadow");
            helper.assertTrue(r.rank() == ShadowRank.COMMANDER, "an A-rank boss starts as a commander: " + (r == null ? null : r.rank()));
            ShadowService.reset(p);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA)
    public static void shadowsLevelAndRankUp(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        ShadowRecord r = ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.HUSK, false);
        float hp = ShadowService.maxHealth(r, 20);
        ShadowService.addXp(p, r, r.xpToNext());
        helper.assertTrue(r.level() == 2 && r.rank() == ShadowRank.HUSK, "one level");
        ShadowService.addXp(p, r, 5000);
        helper.assertTrue(r.rank().ordinal() > ShadowRank.HUSK.ordinal(), "climbed a rank");
        helper.assertTrue(ShadowService.maxHealth(r, 20) > hp, "stronger after ranking up");
        ShadowService.addXp(p, r, 10_000_000);
        helper.assertTrue(r.rank() == ShadowRank.KNIGHT && r.level() == ShadowRank.LEVEL_CAP && r.ready(ShadowService.top(p))
                && !ShadowService.maxed(p, r), "it climbs by itself only to a knight, then waits for its master: " + r.rank() + " " + r.level());
        ShadowService.reset(p);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void rolesComeFromTheCreature(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        helper.assertTrue(ShadowService.give(p, EntityType.HORSE, null, false).isMount(), "horses become mounts");
        helper.assertTrue(ShadowService.give(p, EntityType.SKELETON, null, false).role() == ShadowRecord.Role.CASTER, "skeletons cast");
        helper.assertTrue(ShadowService.give(p, EntityType.ZOMBIE, null, false).role() == ShadowRecord.Role.WARRIOR, "zombies fight up close");
        ShadowService.reset(p);
        helper.succeed();
    }

    @GameTest(template = ARENA, timeoutTicks = 160)
    public static void summonRecallAndFall(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.SOLDIER, false);
        ShadowService.give(p, EntityType.SKELETON, ShadowRank.SOLDIER, false);
        helper.assertTrue(ShadowService.summonAll(p) == 2, "both answer");
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(shadowsOf(helper, p).size() == 2, "two shadows stand in the world");
            ShadowService.recallAll(p);
            helper.assertTrue(ShadowService.army(p).activeCount() == 0, "none out");
            helper.runAfterDelay(ShadowEntity.SINK_TICKS + 4, () -> {
                helper.assertTrue(shadowsOf(helper, p).isEmpty(), "they sank");
                ShadowService.summonAll(p);
                helper.runAfterDelay(ShadowEntity.RISE_TICKS + 6, () -> {
                    ShadowEntity e = shadowsOf(helper, p).get(0);
                    UUID rid = e.recordId();
                    e.hurt(p.damageSources().genericKill(), Float.MAX_VALUE);
                    ShadowRecord r = ShadowService.army(p).get(rid);
                    helper.assertTrue(r.recovering(helper.getLevel().getGameTime()), "a fallen shadow recovers");
                    helper.assertFalse(ShadowService.army(p).isActive(rid), "and is no longer out");
                    helper.assertTrue(ShadowService.army(p).size() == 2, "but stays in the army");
                    ShadowService.reset(p);
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = ARENA)
    public static void theArmyIsSaved(GameTestHelper helper) {
        ServerPlayer p = player(helper, Subclass.NECROMANCER);
        ShadowRecord r = ShadowService.give(p, EntityType.WARDEN, ShadowRank.CAPTAIN, true);
        ShadowService.addXp(p, r, 25);
        var tag = ShadowService.army(p).serializeNBT(helper.getLevel().registryAccess());
        ShadowData copy = new ShadowData();
        copy.deserializeNBT(helper.getLevel().registryAccess(), tag);
        ShadowRecord c = copy.byIndex(0);
        helper.assertTrue(c.id().equals(r.id()) && c.rank() == r.rank() && c.level() == r.level() && c.xp() == r.xp()
                && c.boss() && c.name().equals(r.name()), "the record survives a save");
        ShadowService.reset(p);
        helper.succeed();
    }
}
