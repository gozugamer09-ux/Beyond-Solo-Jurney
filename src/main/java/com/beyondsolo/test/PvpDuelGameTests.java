package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ArsenalHits;
import com.beyondsolo.duel.Duel;
import com.beyondsolo.duel.DuelConfig;
import com.beyondsolo.duel.DuelModule;
import com.beyondsolo.duel.Duels;
import com.beyondsolo.duel.PlayerDuel;
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.duel.PvpRecord;
import com.beyondsolo.news.Headline;
import com.beyondsolo.news.NewsData;
import com.beyondsolo.party.Parties;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.skill.HealerSkills;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.skill.SkillActions;
import com.beyondsolo.skill.SkillEvent;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.util.OnlinePlayers;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageSources;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Duels between hunters ({@link PlayerDuels}): challenging and answering, the ring's rules, the rival as every skill's
 * foe, blows drawn out by the duel's depth, every way a duel ends and what goes on the record. Run with
 * {@code ./gradlew runGameTestServer}.
 *
 * <p>A batch of their own: a ring runs well past the arena. Blows on the stand-in hunters (fake players, which take
 * none) are posted as the game's damage events; the flask test's rival and friend are bench hunters
 * ({@link BalanceLab.Hunter}) put in the level, so a real skill finds and hurts them.</p>
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PvpDuelGameTests {
    private static final String ARENA = "evaluation_zone";
    private static final String BATCH = "pvp_duels";

    /** A C-rank hunter of the class at {@code at} in the arena, findable by id, full and with a clean duel record. */
    private static ServerPlayer hunter(GameTestHelper helper, String name, BlockPos at, PlayerClass job) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        SkillAPI.reset(p);
        p.setGameMode(GameType.SURVIVAL);
        p.removeAllEffects();
        BlockPos pos = helper.absolutePos(at);
        p.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, PlayerRank.C, job);
        p.removeData(DuelModule.PVP_RECORD);
        p.setHealth(p.getMaxHealth());
        OnlinePlayers.addTestPlayer(helper, p);
        return p;
    }

    private static ServerPlayer hunter(GameTestHelper helper, String name, BlockPos at) {
        return hunter(helper, name, at, PlayerClass.WARRIOR);
    }

    /** A bench hunter (takes real blows) put in the level at {@code at}, so skills find it. Released with {@link BalanceLab#release}. */
    private static BalanceLab.Hunter standIn(GameTestHelper helper, BlockPos at) {
        BalanceLab.Hunter p = BalanceLab.hunter(helper, PlayerClass.WARRIOR, 20, false);
        BalanceLab.steady(p);
        BlockPos pos = helper.absolutePos(at);
        p.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180f, 0f);
        p.removeData(DuelModule.PVP_RECORD);
        helper.getLevel().addNewPlayer(p);
        OnlinePlayers.addTestPlayer(helper, p);
        return p;
    }

    /** A tamed wolf of {@code owner}'s (not in the level: what it does counts as its master's doing). */
    private static Wolf wolfOf(GameTestHelper helper, ServerPlayer owner) {
        Wolf w = EntityType.WOLF.create(helper.getLevel());
        helper.assertTrue(w != null, "a wolf");
        w.setTame(true, false);
        w.setOwnerUUID(owner.getUUID());
        return w;
    }

    private static void done(ServerPlayer... ps) {
        for (ServerPlayer p : ps) PlayerDuels.wipe(p);
    }

    /** True if a blow from this source never reaches the hunter (as the game asks before dealing one). */
    private static boolean blocked(ServerPlayer p, DamageSource source) {
        return NeoForge.EVENT_BUS.post(new LivingIncomingDamageEvent(p, new DamageContainer(source, 4f))).isCanceled();
    }

    /** A blow on the hunter as the game deals it: what is left of it once everything had its say. */
    private static float blow(ServerPlayer p, DamageSource source, float amount) {
        DamageContainer c = new DamageContainer(source, amount);
        LivingDamageEvent.Pre pre = NeoForge.EVENT_BUS.post(new LivingDamageEvent.Pre(p, c));
        NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p, c));
        return pre.getNewDamage();
    }

    /** A heal on the hunter as the game gives it: what is left of it once everything had its say. */
    private static float healed(ServerPlayer p, float amount) {
        LivingHealEvent e = NeoForge.EVENT_BUS.post(new LivingHealEvent(p, amount));
        return e.isCanceled() ? 0 : e.getAmount();
    }

    /**
     * {@code ServerPlayer#canHarmPlayer} itself, the server's PvP setting and the duel mixin in it, past the stand-ins'
     * own answer (fake players never may).
     */
    private static boolean mayHarm(ServerPlayer p, Player other) {
        try {
            var h = MethodHandles.privateLookupIn(ServerPlayer.class, MethodHandles.lookup())
                    .findSpecial(ServerPlayer.class, "canHarmPlayer", MethodType.methodType(boolean.class, Player.class), ServerPlayer.class);
            return (boolean) h.invoke(p, other);
        } catch (Throwable t) {
            throw new IllegalStateException("can't ask ServerPlayer#canHarmPlayer", t);
        }
    }

    /** The translation key of a line ("" if it isn't one). */
    private static String key(Component c) {
        return c.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    /** The outcome went (or didn't) and says this ({@code outcome.<key>}). */
    private static boolean is(PlayerDuels.Outcome o, boolean ok, String outcome) {
        return o.ok() == ok && key(o.message()).equals(PlayerDuels.KEY + "outcome." + outcome);
    }

    private static boolean inTheNews(MinecraftServer server, String line, String name) {
        for (Headline h : NewsData.get(server).headlines()) if (h.text().contains(line) && h.text().contains(name)) return true;
        return false;
    }

    private static int run(ServerPlayer p, String command) throws CommandSyntaxException {
        return p.server.getCommands().getDispatcher().execute(command, p.createCommandSourceStack().withPermission(4).withSuppressedOutput());
    }

    private static boolean fails(ServerPlayer p, String command) {
        try {
            run(p, command);
            return false;
        } catch (CommandSyntaxException e) {
            return true;
        }
    }

    private static void face(ServerPlayer p, Vec3 at) {
        Vec3 d = at.subtract(p.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) (-(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG));
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.setYHeadRot(yaw);
    }

    // ================================================================ the challenge

    /** A challenge goes out, stands, is turned down or answered (a challenge back is a yes), and the count begins. */
    @GameTest(template = ARENA, batch = BATCH)
    public static void aChallengeIsAnsweredAndTheCountBegins(GameTestHelper helper) {
        ServerPlayer a = hunter(helper, "PvpAsker", new BlockPos(1, 2, 1));
        ServerPlayer b = hunter(helper, "PvpAnswerer", new BlockPos(5, 2, 5));
        ServerPlayer c = hunter(helper, "PvpThird", new BlockPos(1, 2, 5));
        helper.assertTrue(is(PlayerDuels.challenge(a, a), false, "self"), "nobody duels themselves");
        Vec3 home = c.position();
        c.moveTo(home.x + PlayerDuels.REACH + 8, home.y, home.z);
        helper.assertTrue(is(PlayerDuels.challenge(a, c), false, "far"), "too far off to mark out a ring between them");
        c.moveTo(home.x, home.y, home.z);

        helper.assertTrue(is(PlayerDuels.challenge(a, b), true, "sent"), "the challenge goes out");
        helper.assertTrue("PvpAnswerer".equals(PlayerDuels.outName(a)) && PlayerDuels.challengerNames(b).equals(List.of("PvpAsker"))
                && a.getUUID().equals(PlayerDuels.challengerNamed(b, "pvpasker")), "it stands: out from the one, waiting for the other");
        helper.assertTrue(is(PlayerDuels.challenge(a, c), true, "sent"), "a second challenge");
        helper.assertTrue(PlayerDuels.challengerNames(b).isEmpty() && PlayerDuels.challengerNames(c).equals(List.of("PvpAsker"))
                && "PvpThird".equals(PlayerDuels.outName(a)), "one out at a time: the new one takes the last back");
        helper.assertTrue(is(PlayerDuels.decline(c, null), true, "declined") && PlayerDuels.challengerNames(c).isEmpty()
                && PlayerDuels.outName(a) == null, "turned down");
        helper.assertTrue(is(PlayerDuels.accept(c, null), false, "accept.none"), "nothing left to accept");
        helper.assertTrue(is(PlayerDuels.cancel(a), false, "cancel.none"), "nothing left to take back");

        helper.assertTrue(is(PlayerDuels.challenge(a, b), true, "sent"), "challenged again");
        helper.assertTrue(is(PlayerDuels.challenge(b, a), true, "accepted"), "a challenge back is an answer");
        PlayerDuel d = PlayerDuels.running(a.getUUID());
        helper.assertTrue(d != null && PlayerDuels.running(b.getUUID()) == d && d.phase == Duel.Phase.COUNTDOWN && d.a.equals(a.getUUID()),
                "the count begins");
        helper.assertTrue(d.radius == DuelConfig.ringRadius() && d.inside(a.position(), 0) && d.inside(b.position(), 0), "both in the ring");
        helper.assertTrue(d.fightAt - d.startedAt == Duels.COUNTDOWN && d.endsAt - d.fightAt == DuelConfig.timeLimitTicks(),
                "a count of three, then the clock");
        helper.assertTrue(PlayerDuels.challengerNames(a).isEmpty() && PlayerDuels.challengerNames(b).isEmpty() && PlayerDuels.outName(a) == null,
                "no challenge left standing");
        helper.assertTrue(is(PlayerDuels.challenge(c, a), false, "busy.other.dueling"), "nobody challenges a hunter in a duel");
        helper.assertTrue(is(PlayerDuels.challenge(a, c), false, "busy.self.dueling"), "nor do they challenge anyone");
        done(a, b, c);
        helper.succeed();
    }

    // ================================================================ the ring's rules

    /**
     * Before the bell nothing lands; after it the rival's blows (and their wolf's) do, party or not and whatever the
     * server's PvP setting, every skill and weapon art counts the rival a foe, and nobody else comes between them.
     */
    @GameTest(template = ARENA, batch = BATCH)
    public static void onlyTheRivalLandsAndOnlyAfterTheBell(GameTestHelper helper) {
        ServerPlayer a = hunter(helper, "PvpLeft", new BlockPos(1, 2, 1));
        ServerPlayer b = hunter(helper, "PvpRight", new BlockPos(5, 2, 5));
        ServerPlayer c = hunter(helper, "PvpBystander", new BlockPos(1, 2, 5));
        MinecraftServer server = a.server;
        DamageSources sources = helper.getLevel().damageSources();
        Wolf wolf = wolfOf(helper, b);
        Zombie z = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(z != null, "a zombie");
        Parties.invite(a, b);
        Parties.accept(b, a.getUUID());
        helper.assertTrue(Parties.of(a) != null && Parties.of(a) == Parties.of(b), "one party");
        helper.assertTrue(blocked(a, sources.mobAttack(wolf)), "a partner's wolf doesn't bite outside a duel");
        boolean pvp = server.isPvpAllowed();
        server.setPvpAllowed(false);
        try {
            helper.assertFalse(mayHarm(a, b), "the server's PvP is off");
            PlayerDuel d = PlayerDuels.startNow(a, b);
            helper.assertTrue(d != null && d.phase == Duel.Phase.COUNTDOWN, "the count");
            helper.assertTrue(blocked(a, sources.playerAttack(b)) && blocked(a, sources.mobAttack(wolf)), "nothing of the rival's lands before the bell");
            helper.assertTrue(PlayerDuels.rivals(a, b) && !PlayerDuels.foes(a, b) && !SkillActions.canHit(a, b) && !mayHarm(a, b), "rivals, not foes yet");

            PlayerDuels.bell(server, d);
            helper.assertTrue(d.phase == Duel.Phase.FIGHT, "the bell");
            helper.assertTrue(mayHarm(a, b) && mayHarm(b, a), "the two may hurt each other with the server's PvP off");
            helper.assertFalse(mayHarm(a, c) || mayHarm(c, a), "nobody else may");
            helper.assertTrue(!blocked(a, sources.playerAttack(b)) && !blocked(a, sources.mobAttack(wolf)), "the rival's blows and their wolf's land, party or not");
            helper.assertTrue(blocked(a, sources.playerAttack(c)) && blocked(a, sources.mobAttack(z)), "a third party's never: another hunter's, a monster's");
            helper.assertFalse(blocked(a, sources.generic()), "their own troubles stay theirs");
            helper.assertTrue(PlayerDuels.foes(a, b) && PlayerDuels.foes(wolf, a) && !PlayerDuels.foes(a, c), "foes: the rival and what is theirs");
            helper.assertTrue(SkillActions.canHit(a, b) && SkillActions.canHit(b, a) && SkillActions.canHit(a, wolf)
                    && !SkillActions.canHit(a, c) && !SkillActions.canHit(c, a), "every skill may strike the rival and their beasts, and nobody else");
            helper.assertTrue(ArsenalHits.isFoe(a, b) && !ArsenalHits.isFoe(c, b), "so may a weapon's arts");

            PlayerDuels.giveUp(b);
            helper.assertTrue(d.phase == Duel.Phase.OVER && blocked(a, sources.playerAttack(b)) && !mayHarm(a, b) && !SkillActions.canHit(a, b),
                    "over: nothing more lands");
        } finally {
            server.setPvpAllowed(pvp);
        }
        Parties.disband(a);
        done(a, b, c);
        helper.succeed();
    }

    // ================================================================ blows and heals

    /**
     * The rival's blows land {@link PlayerDuel#depth} times smaller, past a shield (which takes the blow whole first),
     * and heals shrink with it {@link Balance#DUEL_HEALING} times less; before the bell and once it is over, as ever.
     */
    @GameTest(template = ARENA, batch = BATCH)
    public static void blowsBetweenThemLandDeepAndHealsShrink(GameTestHelper helper) {
        ServerPlayer a = hunter(helper, "PvpDeepA", new BlockPos(1, 2, 1));
        ServerPlayer b = hunter(helper, "PvpDeepB", new BlockPos(5, 2, 5));
        DamageSource bite = helper.getLevel().damageSources().mobAttack(wolfOf(helper, b));
        float plain = blow(a, bite, 4f), heal = healed(a, 10f);
        helper.assertTrue(plain > 1 && heal > 0, "a bite and a heal: " + plain + ", " + heal);
        PlayerDuel d = PlayerDuels.startNow(a, b);
        helper.assertTrue(d != null && blow(a, bite, 4f) == plain && healed(a, 10f) == heal, "the count draws nothing out");

        PlayerDuels.bell(a.server, d);
        double depth = d.depth;
        helper.assertTrue(depth >= 10, "deep: " + depth);
        float deep = blow(a, bite, 4f);
        helper.assertTrue(Math.abs(deep - plain / depth) < 1e-4, "the rival's blow lands " + depth + " times smaller: " + deep + " of " + plain);
        var shieldCap = a.getAttribute(Attributes.MAX_ABSORPTION);
        helper.assertTrue(shieldCap != null, "room for a shield");
        shieldCap.setBaseValue(20);
        a.setAbsorptionAmount(1f);
        float through = blow(a, bite, 4f);
        helper.assertTrue(Math.abs(through - (1f + (plain - 1f) / depth)) < 1e-4, "a shield takes the blow whole first: " + through);
        a.setAbsorptionAmount(plain + 2);
        helper.assertTrue(blow(a, bite, 4f) == plain, "a shield that holds takes all of it");
        a.setAbsorptionAmount(0);
        shieldCap.setBaseValue(0);
        float healing = healed(a, 10f);
        double share = Math.min(1, Balance.DUEL_HEALING / depth);
        helper.assertTrue(Math.abs(healing - heal * share) < 1e-4, "heals shrink less than blows: " + healing + " of " + heal);

        PlayerDuels.giveUp(a);
        helper.assertTrue(blow(a, bite, 4f) == plain && healed(a, 10f) == heal, "over: as ever");
        done(a, b);
        helper.succeed();
    }

    // ================================================================ every way a duel ends

    /**
     * A blow that would fell one of them leaves them on their last point and ends it: beaten, the other the winner, both
     * helped up and cleansed, the records and the news; a death that gets past it doesn't happen either.
     */
    @GameTest(template = ARENA, batch = BATCH)
    public static void aBlowThatWouldFellOneEndsItAndNobodyDies(GameTestHelper helper) {
        ServerPlayer a = hunter(helper, "PvpFallen", new BlockPos(1, 2, 1));
        ServerPlayer b = hunter(helper, "PvpVictor", new BlockPos(5, 2, 5));
        DamageSources sources = helper.getLevel().damageSources();
        DamageSource bite = sources.mobAttack(wolfOf(helper, b));
        PlayerDuel d = PlayerDuels.startNow(a, b);
        PlayerDuels.bell(a.server, d);
        float left = a.getHealth();
        helper.assertTrue(blow(a, bite, 1.0e9f) == left - 1f, "the blow that would fell them leaves them on their last point");
        helper.assertTrue(d.phase == Duel.Phase.OVER && d.end == PlayerDuel.End.BEATEN && b.getUUID().equals(d.winner), "beaten: over at once");
        helper.assertTrue(blocked(a, bite) && blocked(b, sources.playerAttack(a)), "nothing more lands either way");
        a.setHealth(1f);
        a.addEffect(new MobEffectInstance(MobEffects.POISON, 200));
        PlayerDuel[] again = new PlayerDuel[1];
        helper.startSequence().thenExecuteAfter(2, () -> {
            PvpRecord ra = PlayerDuels.record(a), rb = PlayerDuels.record(b);
            helper.assertTrue(d.settled, "settled");
            helper.assertTrue(a.getHealth() >= a.getMaxHealth() * PlayerDuels.HELPED_UP - 0.01f && !a.hasEffect(MobEffects.POISON),
                    "helped back up and rid of the poison: " + a.getHealth());
            helper.assertTrue(ra.losses == 1 && ra.fought() == 1 && rb.wins == 1 && rb.streak == 1 && rb.best == 1, "on both records");
            helper.assertTrue(inTheNews(a.server, "news.beyondsolo.duel.pvp.beaten", "PvpVictor"), "the news has it");
            // a rematch at once, while the result still shows
            again[0] = PlayerDuels.startNow(a, b);
            helper.assertTrue(again[0] != null, "a rematch");
            PlayerDuels.bell(a.server, again[0]);
            LivingDeathEvent death = NeoForge.EVENT_BUS.post(new LivingDeathEvent(a, bite));
            helper.assertTrue(death.isCanceled() && again[0].end == PlayerDuel.End.BEATEN && b.getUUID().equals(again[0].winner),
                    "a death that gets past it doesn't happen: beaten");
            helper.assertTrue(a.getHealth() >= a.getMaxHealth() * PlayerDuels.HELPED_UP - 0.01f, "and they stand");
        }).thenExecuteAfter(2, () -> {
            PvpRecord rb = PlayerDuels.record(b);
            helper.assertTrue(again[0].settled && rb.wins == 2 && rb.streak == 2 && rb.best == 2, "two in a row");
            done(a, b);
        }).thenSucceed();
    }

    /** Given up in the count it is called off (nothing on the record); in the fight a loss; the clock running out a draw. */
    @GameTest(template = ARENA, batch = BATCH)
    public static void yieldingRunningOutTheClockAndCallingItOff(GameTestHelper helper) {
        ServerPlayer a = hunter(helper, "PvpQuitter", new BlockPos(1, 2, 1));
        ServerPlayer b = hunter(helper, "PvpStayer", new BlockPos(5, 2, 5));
        MinecraftServer server = a.server;
        PlayerDuel d = PlayerDuels.startNow(a, b);
        helper.assertTrue(is(PlayerDuels.giveUp(a), true, "called_off") && d.end == PlayerDuel.End.CALLED_OFF && d.settled, "given up in the count: called off");
        helper.assertTrue(PlayerDuels.record(a).fought() == 0 && PlayerDuels.record(b).fought() == 0, "nothing on the record");
        helper.assertTrue(is(PlayerDuels.giveUp(a), false, "yield.none"), "nothing left to give up");

        PlayerDuel e = PlayerDuels.startNow(a, b);
        helper.assertTrue(e != null, "again");
        PlayerDuels.bell(server, e);
        helper.assertTrue(is(PlayerDuels.giveUp(a), true, "yielded") && e.end == PlayerDuel.End.YIELDED && b.getUUID().equals(e.winner),
                "given up in the fight: the other wins");
        helper.assertTrue(PlayerDuels.record(a).losses == 1 && PlayerDuels.record(b).wins == 1, "a loss and a win");

        PlayerDuel f = PlayerDuels.startNow(a, b);
        helper.assertTrue(f != null, "and again");
        PlayerDuels.bell(server, f);
        f.endsAt = server.overworld().getGameTime();
        helper.startSequence().thenExecuteAfter(2, () -> {
            PvpRecord ra = PlayerDuels.record(a), rb = PlayerDuels.record(b);
            helper.assertTrue(f.end == PlayerDuel.End.DRAWN && f.winner == null, "the clock ran out: a draw (" + f.end + ")");
            helper.assertTrue(ra.draws == 1 && rb.draws == 1 && rb.wins == 1 && rb.streak == 1, "a draw on both records, the run of wins unbroken");
            helper.assertTrue(inTheNews(server, "news.beyondsolo.duel.pvp.yielded", "PvpQuitter")
                    && inTheNews(server, "news.beyondsolo.duel.pvp.drawn", "PvpStayer"), "the news has both");
            done(a, b);
        }).thenSucceed();
    }

    /** Standing outside the ring for too long forfeits: a loss. */
    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 300)
    public static void standingOutsideTheRingForfeits(GameTestHelper helper) {
        ServerPlayer a = hunter(helper, "PvpRunner", new BlockPos(1, 2, 1));
        ServerPlayer b = hunter(helper, "PvpHolder", new BlockPos(5, 2, 5));
        PlayerDuel d = PlayerDuels.startNow(a, b);
        PlayerDuels.bell(a.server, d);
        Vec3 away = d.center.add(d.radius + 4, 0, 0);
        a.moveTo(away.x, away.y, away.z, 0f, 0f);
        int half = DuelConfig.outsideTicks() / 2;
        helper.startSequence()
                .thenExecuteAfter(half, () -> helper.assertTrue(d.end == null && d.outsideA > 0 && d.outsideB == 0, "the count outside runs: " + d.outsideA))
                .thenExecuteAfter(half + 10, () -> {
                    helper.assertTrue(d.end == PlayerDuel.End.FORFEIT && b.getUUID().equals(d.winner), "out of the ring too long: forfeited (" + d.end + ")");
                    helper.assertTrue(PlayerDuels.record(a).losses == 1 && PlayerDuels.record(b).wins == 1, "a forfeit is a loss");
                    done(a, b);
                })
                .thenSucceed();
    }

    // ================================================================ a real skill in a duel

    /**
     * A healer's flask thrown at the rival with a friend beside them: in the count it neither sears nor heals the
     * rival, after the bell it sears them, and the friend is healed both times.
     */
    @GameTest(template = ARENA, batch = BATCH)
    public static void aHealersFlaskSearsTheRivalAndStillHealsAFriend(GameTestHelper helper) {
        ServerPlayer healer = hunter(helper, "PvpHealer", new BlockPos(1, 2, 1), PlayerClass.HEALER);
        SkillAPI.learn(healer, HealerSkills.HOLY_WATER, 5, SkillEvent.Source.COMMAND);
        SystemAPI.restoreMana(healer, 10000);
        BalanceLab.Hunter rival = standIn(helper, new BlockPos(1, 2, 4)), friend = standIn(helper, new BlockPos(2, 2, 4));
        rival.setHealth(rival.getMaxHealth() * 0.8f);
        friend.setHealth(friend.getMaxHealth() * 0.5f);
        float rivalAt = rival.getHealth(), friendAt = friend.getHealth();
        PlayerDuel d = PlayerDuels.startNow(healer, rival);
        helper.assertTrue(d != null, "the duel");
        face(healer, rival.getEyePosition());
        helper.assertTrue(SkillAPI.cast(healer, HealerSkills.HOLY_WATER), "a flask in the count");
        float[] friendMid = new float[1];
        helper.startSequence().thenExecuteAfter(10, () -> {
            helper.assertTrue(rival.getHealth() == rivalAt, "in the count the rival is neither seared nor healed: " + rivalAt + " -> " + rival.getHealth());
            helper.assertTrue(friend.getHealth() > friendAt, "the friend beside them is healed: " + friendAt + " -> " + friend.getHealth());
            friendMid[0] = friend.getHealth();
            PlayerDuels.bell(healer.server, d);
            SkillAPI.resetCooldowns(healer);
            SystemAPI.restoreMana(healer, 10000);
            face(healer, rival.getEyePosition());
            helper.assertTrue(SkillAPI.cast(healer, HealerSkills.HOLY_WATER), "a flask after the bell");
        }).thenExecuteAfter(10, () -> {
            DamageSource last = rival.getLastDamageSource();
            helper.assertTrue(rival.getHealth() < rivalAt && last != null && last.getEntity() == healer,
                    "after the bell it sears the rival: " + rivalAt + " -> " + rival.getHealth());
            helper.assertTrue(friend.getHealth() > friendMid[0], "and the friend is healed again: " + friendMid[0] + " -> " + friend.getHealth());
            done(healer);
            BalanceLab.release(rival);
            BalanceLab.release(friend);
        }).thenSucceed();
    }

    // ================================================================ operators and lines

    @GameTest(template = ARENA, batch = BATCH)
    public static void soloPvpCommands(GameTestHelper helper) throws CommandSyntaxException {
        ServerPlayer a = hunter(helper, "PvpOperator", new BlockPos(1, 2, 1));
        ServerPlayer b = hunter(helper, "PvpOperated", new BlockPos(5, 2, 5));
        PlayerDuel d = PlayerDuels.startNow(a, b);
        helper.assertTrue(d != null, "a duel");
        run(a, "solo duel pvp bell");
        helper.assertTrue(d.phase == Duel.Phase.FIGHT, "/solo duel pvp bell");
        run(a, "solo duel pvp info");
        run(a, "solo duel pvp win");
        helper.assertTrue(d.end == PlayerDuel.End.BEATEN && a.getUUID().equals(d.winner) && PlayerDuels.record(a).wins == 1, "/solo duel pvp win");
        helper.assertTrue(fails(a, "solo duel pvp bell"), "no duel to ring the bell for");
        run(a, "solo duel pvp reset");
        helper.assertTrue(PlayerDuels.record(a).fought() == 0 && PlayerDuels.running(a.getUUID()) == null, "/solo duel pvp reset");
        run(a, "solo help duels");
        done(a, b);
        helper.succeed();
    }

    /** Every line a duel between hunters puts together from its parts has its English (the Spanish: TranslationGameTests). */
    @GameTest(template = ARENA, batch = BATCH)
    public static void everyPvpLineIsWritten(GameTestHelper helper) {
        JsonObject en = TranslationGameTests.read("beyondsolo_duels", "en_us");
        helper.assertTrue(en != null, "the duels' English");
        String k = PlayerDuels.KEY;
        List<String> keys = new ArrayList<>();
        for (String side : List.of("self", "other")) for (String why : List.of("unfit", "dueling", "away")) keys.add(k + "outcome.busy." + side + "." + why);
        for (PlayerDuel.End end : PlayerDuel.End.values()) {
            String e = end.name().toLowerCase(Locale.ROOT);
            if (end == PlayerDuel.End.CALLED_OFF) continue;
            keys.add("news.beyondsolo.duel.pvp." + e);
            if (end == PlayerDuel.End.DRAWN) {
                keys.add(k + "notify.result.drawn.drawn");
                continue;
            }
            for (String side : List.of("won", "lost")) {
                keys.add(k + "notify.result." + side + "." + e);
                keys.add("ui.beyondsolo.duel.pvp.line." + side + "." + e);
            }
            keys.add("ui.beyondsolo.duel.pvp.watch." + e);
        }
        for (String side : List.of("won", "lost", "drawn")) keys.add(k + "notify.result." + side);
        for (int i = 0; i < 5; i++) keys.add("ui.beyondsolo.duel.pvp.page.rule." + i);
        List<String> missing = keys.stream().filter(x -> !en.has(x)).toList();
        helper.assertTrue(missing.isEmpty(), "lines missing: " + missing);
        helper.succeed();
    }

    private PvpDuelGameTests() {}
}
