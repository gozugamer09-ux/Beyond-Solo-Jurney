package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.Config;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.combat.ModAttributes;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.job.Subclass;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.rune.Engraving;
import com.beyondsolo.rune.Runes;
import com.beyondsolo.skill.RuneArts;
import com.beyondsolo.skill.Skill;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.skill.SkillActions;
import com.beyondsolo.skill.SkillCombat;
import com.beyondsolo.skill.SkillElement;
import com.beyondsolo.skill.SkillReaction;
import com.beyondsolo.skill.SkillData;
import com.beyondsolo.skill.SkillEvent;
import com.beyondsolo.skill.SkillTomeItem;
import com.beyondsolo.skill.Skills;
import com.beyondsolo.skill.SubclassSkills;
import com.beyondsolo.system.Exhaustion;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemData;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/** Skill system tests. Run with {@code ./gradlew runGameTestServer}. */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SkillGameTests {
    private static final String ARENA = "evaluation_zone";
    private static final BlockPos SPOT = new BlockPos(3, 2, 1);

    private static ServerPlayer player(GameTestHelper helper, PlayerRank rank, PlayerClass playerClass) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "caster"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        SkillAPI.reset(p);
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        p.removeAllEffects();
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        if (rank != null) {
            QuestTestAccess.markStarted(p);
            SystemAPI.awaken(p, rank, playerClass);
        }
        // no lucky critical hits: the tests compare damage numbers
        var crit = p.getAttribute(dev.shadowsoffire.apothic_attributes.api.ALObjects.Attributes.CRIT_CHANCE);
        if (crit != null) {
            crit.removeModifiers();
            crit.setBaseValue(-10);
        }
        return p;
    }

    /** A zombie two blocks from the player, with the player turned to face it. */
    private static Zombie zombieInFront(GameTestHelper helper, ServerPlayer p) {
        Zombie z = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, SPOT);
        Vec3 d = z.getEyePosition().subtract(p.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) (-(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG));
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.setYHeadRot(yaw);
        return z;
    }

    private static void refill(ServerPlayer p) {
        SystemAPI.restoreMana(p, 10000);
        SkillAPI.resetCooldowns(p);
        SystemAPI.addExhaustion(p, -100);
    }

    @GameTest(template = ARENA)
    public static void awakeningTeachesStarterSkills(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        helper.assertTrue(SkillAPI.knows(p, Skills.SURGE_STEP), "everyone starts with Surge Step");
        helper.assertTrue(SkillAPI.knows(p, Skills.RENDING_ARC), "warriors start with Rending Arc");
        helper.assertTrue(!SkillAPI.knows(p, Skills.WAR_CRY), "War Cry comes later");
        helper.assertTrue(!SkillAPI.knows(p, Skills.ARC_BOLT), "no mage skills for a warrior");
        SkillData data = SkillAPI.get(p);
        helper.assertTrue(data.slotOf(Skills.RENDING_ARC.path()) >= 0 && data.slotOf(Skills.SURGE_STEP.path()) >= 0, "new actives go on the bar");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void higherRanksUnlockEarlier(GameTestHelper helper) {
        ServerPlayer e = player(helper, PlayerRank.E, PlayerClass.MAGE);
        ServerPlayer s = player(helper, PlayerRank.S, PlayerClass.MAGE);
        helper.assertTrue(!SkillAPI.knows(e, Skills.EMBER_BURST), "E rank waits for level 6");
        helper.assertTrue(SkillAPI.knows(s, Skills.EMBER_BURST), "S rank has Ember Burst from the start");
        helper.assertTrue(Skills.EMBER_BURST.unlockLevel(PlayerRank.C) == 4, "C rank unlocks 2 levels earlier");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void levelUpsUnlockSkillsAndGrowPassives(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.GUARDIAN);
        helper.assertTrue(!SkillAPI.knows(p, Skills.PROVOKE), "not yet");
        for (int i = 0; i < 60 && SystemAPI.get(p).level() < 12; i++) SystemAPI.grantXp(p, 2000, SystemAPI.XP_SOURCE_COMMAND);
        helper.assertTrue(SystemAPI.get(p).level() >= 12, "should be level 12 by now");
        helper.assertTrue(SkillAPI.knows(p, Skills.PROVOKE), "Provoke at 6");
        helper.assertTrue(SkillAPI.knows(p, Skills.STONESKIN), "Stoneskin at 10");
        helper.assertTrue(SkillAPI.knows(p, Skills.UNBROKEN_WILL), "Unbroken Will at 5");
        helper.assertTrue(SkillAPI.knows(p, Skills.PHANTOM_SHROUD), "Phantom Shroud at 12");
        helper.assertTrue(!SkillAPI.knows(p, Skills.AEGIS_DOME), "advanced skills never come from levels");
        helper.assertTrue(SkillAPI.level(p, Skills.UNBROKEN_WILL) > 1, "passives grow with the player's level");
        helper.assertTrue(p.getAttributeValue(Attributes.ARMOR) >= 0.5, "Stoneskin adds armor");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void castingSpendsManaAndStartsCooldown(GameTestHelper helper) {
        // a spell: the mage's Arc Bolt runs on mana
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.MAGE);
        Skill bolt = Skills.ARC_BOLT;
        SystemData d = SystemAPI.get(p);
        float before = d.mana();
        helper.assertTrue(SkillAPI.cast(p, bolt), "cast should work");
        helper.assertTrue(d.mana() == before - bolt.manaCost(1), "mana is spent");
        helper.assertTrue(Math.abs(d.exhaustion() - Exhaustion.felt(p, d, SkillAPI.CAST_EXHAUSTION)) < 1e-4, "a spell tires a little: " + d.exhaustion());
        long left = SkillAPI.get(p).cooldownLeft(bolt.path(), p.level().getGameTime());
        helper.assertTrue(left == bolt.cooldown(1), "cooldown started: " + left);
        helper.assertTrue(!SkillAPI.cast(p, bolt), "no cast while recharging");
        helper.assertTrue(!SkillAPI.cast(p, Skills.EMBER_BURST), "can't cast what you don't know");
        SkillAPI.resetCooldowns(p);
        SystemAPI.consumeMana(p, d.mana());
        helper.assertTrue(!SkillAPI.cast(p, bolt), "no cast without mana");
        helper.assertTrue(SkillAPI.get(p).cooldownLeft(bolt.path(), p.level().getGameTime()) == 0, "a refused cast starts no cooldown");
        helper.succeed();
    }

    /** A fighter's skill tires the body instead of costing mana, and is refused rather than letting its user collapse. */
    @GameTest(template = ARENA)
    public static void martialSkillsTireInsteadOfCostingMana(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        Skill arc = Skills.RENDING_ARC;
        SystemData d = SystemAPI.get(p);
        helper.assertTrue(arc.martial() && arc.manaCost(1) == 0 && arc.fatigueCost() > 0, "a warrior's cut costs fatigue, not mana");
        float tired = Exhaustion.felt(p, d, arc.fatigueCost());
        helper.assertTrue(tired > 0 && tired <= arc.fatigueCost() * Exhaustion.FIGHTER_TIRING + 1e-4, "a fighter feels half of it at most: " + tired);
        SystemAPI.consumeMana(p, d.mana());
        helper.assertTrue(SkillAPI.cast(p, arc), "no mana needed");
        helper.assertTrue(d.mana() == 0, "and none spent");
        helper.assertTrue(Math.abs(d.exhaustion() - tired) < 1e-4, "the cut tired the warrior: " + d.exhaustion() + " vs " + tired);
        helper.assertTrue(SkillAPI.get(p).cooldownLeft(arc.path(), p.level().getGameTime()) == arc.cooldown(1), "the cooldown started");
        // out of breath: a cut that would leave the warrior at 100% is refused, spends nothing and starts nothing
        SkillAPI.resetCooldowns(p);
        Exhaustion.recover(p, 100 - tired / 2);
        float before = d.exhaustion();
        helper.assertTrue(!SkillAPI.cast(p, arc), "refused when it would make the warrior collapse");
        helper.assertTrue(!d.isCollapsed() && d.exhaustion() == before, "no collapse and nothing spent");
        helper.assertTrue(SkillAPI.get(p).cooldownLeft(arc.path(), p.level().getGameTime()) == 0, "and no cooldown");
        Exhaustion.recover(p, 100 - tired * 2);
        helper.assertTrue(SkillAPI.cast(p, arc) && !d.isCollapsed(), "with breath for it the cut goes, and the warrior still stands");
        // the Thrift engraving spares breath as it spares mana
        Skill fall = RuneArts.TITANS_FALL;
        SkillAPI.learn(p, fall, 1, SkillEvent.Source.RUNE);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Engraving.THRIFT.item()));
        helper.assertTrue(Runes.engrave(p, 0, fall.path()), "Thrift goes on a martial rune art");
        helper.assertTrue(Math.abs(Runes.fatigueCost(p, fall) - fall.fatigueCost() * Engraving.THRIFT.mana) < 1e-4, "and makes it less tiring");
        helper.succeed();
    }

    /** Which skills tire and which cost mana: the fighters' own skills tire, spells (the Spellward Warden's too) cost mana. */
    @GameTest(template = ARENA)
    public static void fightersSkillsAreMartialAndSpellsAreNot(GameTestHelper helper) {
        for (Skill s : Skills.all()) {
            PlayerClass owner = s.owner();
            if (owner != null && !owner.fighter()) helper.assertTrue(!s.martial(), s.path() + ": a mage's or healer's skill is a spell");
            if (s.subclass() == Subclass.SPELLWARD_WARDEN) helper.assertTrue(!s.martial(), s.path() + ": the Spellward Warden casts spells");
            if (!s.isActive()) helper.assertTrue(!s.martial(), s.path() + ": a passive costs nothing");
        }
        helper.assertTrue(Skills.RENDING_ARC.martial() && Skills.SURGE_STEP.martial() && RuneArts.TITANS_FALL.martial(), "cuts and dashes tire");
        helper.assertTrue(!Skills.ARC_BOLT.martial() && !Skills.MENDING_LIGHT.martial() && !Skills.SOVEREIGN_HAND.martial()
                && !RuneArts.HOLLOW_LANCE.martial() && !SubclassSkills.MANA_BARRIER.martial(), "spells cost mana");
        helper.assertTrue(PlayerClass.WARRIOR.fighter() && PlayerClass.ASSASSIN.fighter() && PlayerClass.GUARDIAN.fighter()
                && PlayerClass.RANGER.fighter() && !PlayerClass.MAGE.fighter() && !PlayerClass.HEALER.fighter(), "who fights with body and weapon");
        helper.succeed();
    }

    /**
     * Fighters have the endurance their skills run on: effort tires them half as much, they rest twice as fast and get
     * their breath back mid-fight. A penalty that is not effort weighs the same on everyone, and mages are as they were.
     */
    @GameTest(template = ARENA)
    public static void fightersTireSlowerAndGetTheirBreathBack(GameTestHelper helper) {
        ServerPlayer w = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        ServerPlayer m = player(helper, PlayerRank.E, PlayerClass.MAGE);
        for (ServerPlayer p : new ServerPlayer[]{w, m}) {
            var resistance = p.getAttribute(ModAttributes.EXHAUSTION_RESISTANCE);
            resistance.removeModifiers();
            resistance.setBaseValue(0);
        }
        SystemData dw = SystemAPI.get(w), dm = SystemAPI.get(m);
        SystemAPI.exert(w, 10);
        SystemAPI.exert(m, 10);
        helper.assertTrue(Math.abs(dw.exhaustion() - 10 * Exhaustion.FIGHTER_TIRING) < 1e-4 && Math.abs(dm.exhaustion() - 10) < 1e-4,
                "effort tires a fighter half as much: " + dw.exhaustion() + " vs " + dm.exhaustion());
        SystemAPI.addExhaustion(w, 10);
        SystemAPI.addExhaustion(m, 10);
        helper.assertTrue(Math.abs(dw.exhaustion() - 15) < 1e-4 && Math.abs(dm.exhaustion() - 20) < 1e-4, "a penalty weighs the same on both");
        // at rest
        float w0 = dw.exhaustion(), m0 = dm.exhaustion();
        Exhaustion.tickSecond(w, false, false);
        Exhaustion.tickSecond(m, false, false);
        helper.assertTrue(Math.abs(w0 - dw.exhaustion() - restRate(dw) * Exhaustion.FIGHTER_RECOVERY) < 1e-4, "a fighter rests twice as fast");
        helper.assertTrue(Math.abs(m0 - dm.exhaustion() - restRate(dm)) < 1e-4, "a mage rests as before");
        // in the middle of a fight
        w0 = dw.exhaustion();
        m0 = dm.exhaustion();
        Exhaustion.tickSecond(w, false, true);
        Exhaustion.tickSecond(m, false, true);
        helper.assertTrue(Math.abs(w0 - dw.exhaustion() - restRate(dw)) < 1e-4, "a fighter gets their breath back mid-fight");
        helper.assertTrue(dm.exhaustion() == m0, "a mage does not");
        // sprinting
        w0 = dw.exhaustion();
        Exhaustion.tickSecond(w, true, false);
        float sprint = Config.EXHAUSTION_PER_SPRINT_SECOND.get().floatValue();
        helper.assertTrue(Math.abs(dw.exhaustion() - w0 - sprint * Exhaustion.FIGHTER_TIRING) < 1e-4, "a sprint tires a fighter half as much, and no rest");
        helper.succeed();
    }

    /** What a second at rest takes off, before a fighter's endurance. */
    private static float restRate(SystemData d) {
        return Config.EXHAUSTION_RECOVERY_PER_SECOND.get().floatValue() * (1f + (d.total(Stat.VIT) - Stat.BASE) * 0.02f);
    }

    @GameTest(template = ARENA)
    public static void collapsedPlayersCannotCast(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        SystemAPI.addExhaustion(p, 100);
        helper.assertTrue(SystemAPI.get(p).isCollapsed(), "collapsed");
        helper.assertTrue(!SkillAPI.cast(p, Skills.RENDING_ARC), "no skills while collapsed");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void rendingArcHitsWhatIsInFront(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        Zombie front = zombieInFront(helper, p);
        Zombie behind = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, new BlockPos(1, 2, 3));
        // turn so that "behind" really is behind
        Vec3 toBehind = behind.position().subtract(p.position()).normalize();
        helper.assertTrue(toBehind.dot(p.getLookAngle()) < 0.3, "second zombie should be out of the arc");
        SkillAPI.cast(p, Skills.RENDING_ARC);
        helper.assertTrue(front.getHealth() < front.getMaxHealth(), "the zombie in front is hit");
        helper.assertTrue(behind.getHealth() == behind.getMaxHealth(), "the zombie behind is not");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void skillPowerGrowsWithLevelRankAndStats(GameTestHelper helper) {
        ServerPlayer weak = player(helper, PlayerRank.E, PlayerClass.MAGE);
        Zombie a = zombieInFront(helper, weak);
        SkillAPI.cast(weak, Skills.ARC_BOLT);
        float lostWeak = a.getMaxHealth() - a.getHealth();
        a.discard();

        ServerPlayer strong = player(helper, PlayerRank.A, PlayerClass.MAGE);
        SkillAPI.addLevels(strong, Skills.ARC_BOLT, 4);
        Zombie b = zombieInFront(helper, strong);
        b.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        b.setHealth(200);
        SkillAPI.cast(strong, Skills.ARC_BOLT);
        float lostStrong = 200 - b.getHealth();
        helper.assertTrue(lostWeak > 0, "bolt should hit: " + lostWeak);
        helper.assertTrue(lostStrong > lostWeak * 1.8f, "level 5 at A rank hits much harder: " + lostWeak + " vs " + lostStrong);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void usingASkillLevelsItUp(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        int need = Skill.proficiencyToNext(1);
        for (int i = 0; i < need; i++) {
            refill(p);
            helper.assertTrue(SkillAPI.cast(p, Skills.RENDING_ARC), "cast " + i);
        }
        helper.assertTrue(SkillAPI.level(p, Skills.RENDING_ARC) == 2, "level 2 after " + need + " casts");
        helper.assertTrue(Skills.RENDING_ARC.cooldown(2) < Skills.RENDING_ARC.cooldown(1), "cooldown shrinks with level");
        SkillAPI.addLevels(p, Skills.RENDING_ARC, 50);
        helper.assertTrue(SkillAPI.level(p, Skills.RENDING_ARC) == Skill.MAX_LEVEL, "capped at max level");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void passivesChangeAttributesAndMana(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.MAGE);
        double armor = p.getAttributeValue(Attributes.ARMOR);
        float maxMana = SystemAPI.get(p).maxMana();
        SkillAPI.learn(p, Skills.STONESKIN, 4, SkillEvent.Source.COMMAND);
        SkillAPI.learn(p, Skills.ARCANE_FONT, 5, SkillEvent.Source.COMMAND);
        helper.assertTrue(Math.abs(p.getAttributeValue(Attributes.ARMOR) - armor - 2.0) < 0.001, "Stoneskin 4 = +2 armor");
        helper.assertTrue(SystemAPI.get(p).maxMana() == maxMana + 40, "Arcane Font 5 = +40 max mana");
        SkillAPI.forget(p, Skills.STONESKIN);
        SkillAPI.forget(p, Skills.ARCANE_FONT);
        helper.assertTrue(Math.abs(p.getAttributeValue(Attributes.ARMOR) - armor) < 0.001, "armor back to normal");
        helper.assertTrue(SystemAPI.get(p).maxMana() == maxMana, "max mana back to normal");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void tomesTeachFittingSkills(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.HEALER);
        int known = SkillAPI.get(p).known().size();
        helper.assertTrue(SkillTomeItem.read(p, SkillTomeItem.unread()), "an unread tome teaches something");
        helper.assertTrue(SkillAPI.get(p).known().size() == known + 1, "one new skill");
        for (Skill s : Skills.known(SkillAPI.get(p))) {
            helper.assertTrue(s.fits(PlayerClass.HEALER) && !s.advanced(), s.path() + " should fit a healer and not be advanced");
        }
        helper.assertTrue(!SkillTomeItem.read(p, SkillTomeItem.of(Skills.RENDING_ARC)), "a warrior tome is no use to a healer");
        helper.assertTrue(!SkillTomeItem.read(p, SkillTomeItem.of(Skills.SANCTUARY)), "advanced skills never come from tomes");
        ItemStack named = SkillTomeItem.of(Skills.MENDING_LIGHT);
        helper.assertTrue(SkillTomeItem.skillOf(named) == Skills.MENDING_LIGHT, "the tome remembers its skill");
        helper.assertTrue(SkillTomeItem.read(p, named), "a tome for a known skill raises it");
        helper.assertTrue(SkillAPI.level(p, Skills.MENDING_LIGHT) == 2, "Mending Light is level 2 now");
        // unread tomes run dry only when everything is mastered
        for (int i = 0; i < 2000 && SkillTomeItem.read(p, SkillTomeItem.unread()); i++) {}
        for (Skill s : Skills.forClass(PlayerClass.HEALER)) {
            if (!s.advanced()) helper.assertTrue(SkillAPI.level(p, s) == Skill.MAX_LEVEL, s.path() + " mastered before the tomes ran dry");
        }
        helper.assertTrue(!SkillTomeItem.read(p, SkillTomeItem.unread()), "nothing left to learn");
        ServerPlayer asleep = player(helper, null, null);
        helper.assertTrue(!SkillTomeItem.read(asleep, SkillTomeItem.unread()), "no tomes before the evaluation");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void emberBurstBurnsAndMarkAmplifies(GameTestHelper helper) {
        ServerPlayer mage = player(helper, PlayerRank.E, PlayerClass.MAGE);
        SkillAPI.learn(mage, Skills.EMBER_BURST, 1, SkillEvent.Source.COMMAND);
        Zombie z = zombieInFront(helper, mage);
        SkillAPI.cast(mage, Skills.EMBER_BURST);
        helper.assertTrue(z.getHealth() < z.getMaxHealth(), "burst damage");
        helper.assertTrue(Buildups.get(z, Statuses.BURN) > 0, "burn buildup");
        z.discard();

        ServerPlayer ranger = player(helper, PlayerRank.E, PlayerClass.RANGER);
        SkillAPI.learn(ranger, Skills.HUNTERS_MARK, 5, SkillEvent.Source.COMMAND);
        Zombie plain = zombieInFront(helper, ranger);
        plain.hurt(ranger.damageSources().magic(), 4);
        float normal = plain.getMaxHealth() - plain.getHealth();
        plain.setHealth(plain.getMaxHealth());
        plain.invulnerableTime = 0;
        helper.assertTrue(SkillAPI.cast(ranger, Skills.HUNTERS_MARK), "mark the zombie in sight");
        plain.hurt(ranger.damageSources().magic(), 4);
        float marked = plain.getMaxHealth() - plain.getHealth();
        helper.assertTrue(marked > normal * 1.2f, "marked creatures take more: " + normal + " vs " + marked);
        plain.discard();
        refill(ranger);
        ranger.setXRot(-89);
        helper.assertTrue(!SkillAPI.cast(ranger, Skills.HUNTERS_MARK), "no target, no cast");
        helper.assertTrue(SkillAPI.get(ranger).cooldownLeft(Skills.HUNTERS_MARK.path(), ranger.level().getGameTime()) == 0, "and no cooldown");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void phantomShroudHidesFromMonsters(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.ASSASSIN);
        SkillAPI.learn(p, Skills.PHANTOM_SHROUD, 1, SkillEvent.Source.COMMAND);
        Zombie z = zombieInFront(helper, p);
        z.setTarget(p);
        helper.assertTrue(z.getTarget() == p, "zombie is after the player");
        helper.assertTrue(SkillAPI.cast(p, Skills.PHANTOM_SHROUD), "cast");
        helper.assertTrue(z.getTarget() == null, "the zombie lost its target");
        z.setTarget(p);
        helper.assertTrue(z.getTarget() == null, "and can't pick the player up again");
        // attacking breaks the shroud
        z.hurt(p.damageSources().playerAttack(p), 1);
        z.setTarget(p);
        helper.assertTrue(z.getTarget() == p, "after attacking, the player is seen again");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void shadowstepEmpowersTheNextStrike(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.ASSASSIN);
        Zombie z = zombieInFront(helper, p);
        z.getAttribute(Attributes.ARMOR).setBaseValue(0);
        // A new creature faces a few random degrees off south. Here that put the spot behind it flush against the
        // arena's edge, and when the angle came out as next to nothing the step was refused there and went to the
        // near side instead, less than a block away. Facing the player, "behind" is open floor on the far side.
        Vec3 toPlayer = p.position().subtract(z.position()).normalize();
        float facing = (float) (Mth.atan2(toPlayer.z, toPlayer.x) * Mth.RAD_TO_DEG) - 90f;
        z.setYRot(facing);
        z.setYHeadRot(facing);
        z.setYBodyRot(facing);
        Vec3 before = p.position();
        Vec3 behind = z.position().subtract(toPlayer.scale(z.getBbWidth() / 2 + 0.9));
        helper.assertTrue(SkillAPI.cast(p, Skills.SHADOWSTEP), "cast");
        StringBuilder seen = new StringBuilder("player at " + p.position() + " from " + before + ", zombie at " + z.position() + " facing " + z.getYRot() + ", creatures near:");
        for (LivingEntity e : helper.getLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().inflate(14))) {
            seen.append(' ').append(e.getType().toShortString()).append('@').append(e.blockPosition().toShortString());
        }
        helper.assertTrue(p.position().distanceTo(behind) < 0.1, "the player stands behind the zombie: " + seen);
        helper.assertTrue(p.position().distanceTo(before) > 3, "and has crossed to its far side: " + seen);
        z.hurt(p.damageSources().playerAttack(p), 4);
        float first = z.getMaxHealth() - z.getHealth();
        z.setHealth(z.getMaxHealth());
        z.invulnerableTime = 0;
        z.hurt(p.damageSources().playerAttack(p), 4);
        float second = z.getMaxHealth() - z.getHealth();
        helper.assertTrue(first > second * 1.2f, "only the first strike is empowered: " + first + " vs " + second);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void healerSkillsHealAndCleanse(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.HEALER);
        SkillAPI.learn(p, Skills.PURIFY, 1, SkillEvent.Source.COMMAND);
        p.setHealth(6);
        SkillAPI.cast(p, Skills.MENDING_LIGHT);
        helper.assertTrue(p.getHealth() >= 11, "healed by 5: " + p.getHealth());
        Buildups.add(p, Statuses.VENOM, 20, null);
        Buildups.add(p, Buildups.BLOOD, 50, null);
        Statuses.applyHeavyVenom(p, null);
        SkillAPI.cast(p, Skills.PURIFY);
        helper.assertTrue(Buildups.get(p, Statuses.VENOM) == 0 && Buildups.get(p, Buildups.BLOOD) == 0, "buildups are washed away");
        helper.assertTrue(p.hasEffect(com.beyondsolo.combat.ModEffects.HEAVY_VENOM), "heavy venom still needs its remedy");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void jobChangeHooksWork(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        helper.assertTrue(SkillAPI.grantAdvanced(p).contains(Skills.EARTHSPLITTER), "the job change grant teaches the advanced skill");
        helper.assertTrue(SkillAPI.grantAdvanced(p).isEmpty(), "only once");
        // a new class: old class skills go, shared ones stay, the new class's starters arrive
        SystemAPI.awaken(p, PlayerRank.E, PlayerClass.MAGE);
        helper.assertTrue(!SkillAPI.knows(p, Skills.RENDING_ARC) && !SkillAPI.knows(p, Skills.EARTHSPLITTER), "warrior skills are gone");
        helper.assertTrue(SkillAPI.knows(p, Skills.SURGE_STEP), "shared skills stay");
        helper.assertTrue(SkillAPI.knows(p, Skills.ARC_BOLT), "mage starter arrives");
        helper.assertTrue(SkillAPI.get(p).slotOf(Skills.RENDING_ARC.path()) < 0, "and the bar no longer holds the old skill");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void skillBarAndSaving(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        helper.assertTrue(SkillAPI.assign(p, 3, Skills.RENDING_ARC.path()), "move to slot 4");
        helper.assertTrue(SkillAPI.get(p).slotOf(Skills.RENDING_ARC.path()) == 3, "a skill sits in one slot only");
        helper.assertTrue(!SkillAPI.assign(p, 0, Skills.WAR_CRY.path()), "unknown skills can't be equipped");
        SkillAPI.learn(p, Skills.BATTLE_HARDENED, 1, SkillEvent.Source.COMMAND);
        helper.assertTrue(!SkillAPI.assign(p, 0, Skills.BATTLE_HARDENED.path()), "passives don't go on the bar");
        helper.assertTrue(SkillAPI.castSlot(p, 3), "cast from the slot");
        SkillAPI.addLevels(p, Skills.SURGE_STEP, 2);

        CompoundTag tag = SkillAPI.get(p).serializeNBT(p.registryAccess());
        SkillData copy = new SkillData();
        copy.deserializeNBT(p.registryAccess(), tag);
        helper.assertTrue(copy.level(Skills.SURGE_STEP.path()) == 3, "levels are saved");
        helper.assertTrue(copy.slot(3).equals(Skills.RENDING_ARC.path()), "the bar is saved");
        helper.assertTrue(copy.cooldownLeft(Skills.RENDING_ARC.path(), p.level().getGameTime()) > 0, "cooldowns are saved");
        helper.assertTrue(SystemAPI.get(p).stat(Stat.STR) >= Stat.BASE, "sanity");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void everySkillHasTextAndAnElement(GameTestHelper helper) {
        var lang = net.minecraft.locale.Language.getInstance();
        for (Skill s : Skills.all()) {
            helper.assertTrue(s.element() != null, s.path() + " has an element");
            helper.assertTrue(s.isActive() == (s.martial() ? s.fatigueCost() > 0 : s.manaCost(1) > 0), s.path() + ": actives cost mana or fatigue, passives don't");
            helper.assertTrue(s.manaCost(1) == 0 || s.fatigueCost() == 0, s.path() + ": never both");
            // descriptions must format with the numbers they are given
            String text = s.description(Skill.MAX_LEVEL, 5).getString();
            helper.assertTrue(!text.isEmpty(), s.path() + " description");
            if (lang.has("skill.beyondsolo.surge_step")) {
                helper.assertTrue(lang.has(s.translationKey()) && lang.has(s.translationKey() + ".desc") && lang.has(s.translationKey() + ".flavour"),
                        s.path() + " is missing text");
            }
        }
        for (PlayerClass c : PlayerClass.values()) {
            helper.assertTrue(Skills.advancedFor(c).size() == 1, c + " has one advanced skill");
            helper.assertTrue(Skills.forClass(c).size() >= 10, c + " has at least 10 skills");
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ second batch: combos, reactions, new skills

    private static Zombie tough(Zombie z) {
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
        z.setHealth(400);
        return z;
    }

    @GameTest(template = ARENA)
    public static void everyClassHasItsOwnSkills(GameTestHelper helper) {
        for (PlayerClass c : PlayerClass.values()) {
            long own = Skills.all().stream().filter(s -> s.owner() == c && s.subclass() == null).count();
            long actives = Skills.all().stream().filter(s -> s.owner() == c && s.subclass() == null && s.isActive()).count();
            // the first set (8, 6 of them active), and the second set's six (five active) for the classes that have it
            boolean second = c != PlayerClass.GUARDIAN;
            helper.assertTrue(own == (second ? 14 : 8), c + " has its own skills, found " + own);
            helper.assertTrue(actives == (second ? 11 : 6), c + " has its actives, found " + actives);
        }
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void chainingDifferentSkillsBuildsACombo(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        SkillAPI.learn(p, Skills.WAR_CRY, 1, SkillEvent.Source.COMMAND);
        SkillAPI.learn(p, Skills.SHIELD_BASH, 1, SkillEvent.Source.COMMAND);
        Zombie z = tough(zombieInFront(helper, p));
        helper.assertTrue(SkillCombat.combo(p) == 0, "no chain before the first cast");
        SkillAPI.cast(p, Skills.RENDING_ARC);
        float first = 400 - z.getHealth();
        helper.assertTrue(SkillCombat.combo(p) == 1 && SkillCombat.comboMultiplier(p) == 1f, "one skill is not a combo yet");
        SkillAPI.cast(p, Skills.WAR_CRY);
        helper.assertTrue(SkillCombat.combo(p) == 2, "a different skill chains");
        refill(p);
        SkillAPI.cast(p, Skills.WAR_CRY);
        helper.assertTrue(SkillCombat.combo(p) == 2, "the same skill again keeps the chain where it is");
        // a cast that finds no target leaves the chain alone
        float yaw = p.getYRot();
        p.setYRot(yaw + 180);
        p.setXRot(-80);
        helper.assertTrue(!SkillAPI.cast(p, Skills.SHIELD_BASH), "nothing to bash");
        helper.assertTrue(SkillCombat.combo(p) == 2, "a refused cast does not chain");
        p.setYRot(yaw);
        p.setXRot(0);
        z.setHealth(400);
        refill(p);
        SkillAPI.cast(p, Skills.RENDING_ARC);
        helper.assertTrue(SkillCombat.combo(p) == 3, "third link");
        float third = 400 - z.getHealth();
        helper.assertTrue(third > first * 1.1f, "a chained skill hits harder: " + first + " vs " + third);
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void reactionTable(GameTestHelper helper) {
        helper.assertTrue(SkillReaction.of(SkillElement.WATER, SkillElement.LIGHTNING) == SkillReaction.SURGE, "water + lightning");
        helper.assertTrue(SkillReaction.of(SkillElement.LIGHTNING, SkillElement.WATER) == SkillReaction.SURGE, "either way round");
        helper.assertTrue(SkillReaction.of(SkillElement.FIRE, SkillElement.AIR) == SkillReaction.FIRESTORM, "air feeds fire");
        helper.assertTrue(SkillReaction.of(SkillElement.FIRE, SkillElement.FIRE) == null, "an element does not react with itself");
        helper.assertTrue(SkillReaction.of(SkillElement.PHYSICAL, SkillElement.FIRE) == null, "physical never reacts");
        helper.assertTrue(SkillReaction.of(SkillElement.ARCANE, SkillElement.EARTH) == SkillReaction.RESONANCE, "arcane resonates with anything");
        helper.assertTrue(SkillReaction.of(SkillElement.EARTH, SkillElement.WATER) == null, "not every pair reacts");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void waterThenLightningSurges(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.MAGE);
        SkillAPI.learn(p, Skills.TIDAL_ORB, 1, SkillEvent.Source.COMMAND);
        Zombie z = tough(zombieInFront(helper, p));
        Zombie near = tough(helper.spawnWithNoFreeWill(EntityType.ZOMBIE, SPOT.offset(0, 0, 2)));

        // the bolt on a dry zombie, for comparison (drop the chain so it does not count)
        SkillAPI.cast(p, Skills.ARC_BOLT);
        float plain = 400 - z.getHealth();
        helper.assertTrue(SkillCombat.aura(z) == SkillElement.LIGHTNING, "a skill hit leaves its element");
        z.discard();
        SkillCombat.clear(p);
        refill(p);

        Zombie wet = tough(zombieInFront(helper, p));
        helper.assertTrue(SkillAPI.cast(p, Skills.TIDAL_ORB), "orb");
        helper.assertTrue(SkillCombat.aura(wet) == SkillElement.WATER, "soaked");
        float afterOrb = wet.getHealth();
        float nearBefore = near.getHealth();
        SkillCombat.clear(p);
        SkillAPI.cast(p, Skills.ARC_BOLT);
        float surged = afterOrb - wet.getHealth();
        helper.assertTrue(SkillCombat.aura(wet) == null, "the reaction uses the element up");
        helper.assertTrue(surged > plain * 1.4f, "the surge hits harder: " + plain + " vs " + surged);
        helper.assertTrue(near.getHealth() < nearBefore, "and bursts onto the zombie beside it");
        helper.assertTrue(wet.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN), "stunned");
        helper.succeed();
    }

    @GameTest(template = ARENA)
    public static void airFeedsFireAndPhysicalLeavesNothing(GameTestHelper helper) {
        ServerPlayer p = player(helper, PlayerRank.E, PlayerClass.MAGE);
        SkillAPI.learn(p, Skills.EMBER_BURST, 1, SkillEvent.Source.COMMAND);
        SkillAPI.learn(p, Skills.RENDING_ARC, 1, SkillEvent.Source.COMMAND);
        Zombie z = tough(zombieInFront(helper, p));
        SkillAPI.cast(p, Skills.RENDING_ARC);
        helper.assertTrue(z.getHealth() < 400 && SkillCombat.aura(z) == null, "physical hits leave no element");

        SkillAPI.cast(p, Skills.EMBER_BURST);
        float burnAlone = Buildups.get(z, Statuses.BURN);
        z.discard();
        refill(p);
        Zombie windy = tough(zombieInFront(helper, p));
        SkillCombat.setAura(windy, SkillElement.AIR);
        SkillAPI.cast(p, Skills.EMBER_BURST);
        helper.assertTrue(SkillCombat.aura(windy) == null, "firestorm went off");
        helper.assertTrue(Buildups.get(windy, Statuses.BURN) > burnAlone || windy.hasEffect(com.beyondsolo.combat.ModEffects.DEEP_BURN) || windy.getRemainingFireTicks() > 0,
                "and burns hotter");
        helper.succeed();
    }

    @GameTest(template = ARENA, timeoutTicks = 200)
    public static void everyNewSkillCasts(GameTestHelper helper) {
        Skill[] fresh = {Skills.BULL_RUSH, Skills.FLAME_WAVE, Skills.WHIRLWIND, Skills.FAN_OF_BLADES, Skills.SHADOW_BIND,
                Skills.DEATH_BLOSSOM, Skills.TIDAL_ORB, Skills.CHAIN_LIGHTNING, Skills.CYCLONE, Skills.SHIELD_BASH, Skills.STONE_SPIKES,
                Skills.SUNLANCE, Skills.RADIANT_LANCE, Skills.TIDEWELL, Skills.THORNBIND, Skills.EMBER_ARROW, Skills.VAULT_SHOT, Skills.THUNDER_VOLLEY};
        ServerPlayer p = player(helper, PlayerRank.C, PlayerClass.WARRIOR);
        Zombie z = tough(zombieInFront(helper, p));
        z.setNoAi(true);
        for (Skill s : fresh) {
            SkillAPI.learn(p, s, 3, SkillEvent.Source.COMMAND);
            refill(p);
            z.setHealth(400);
            helper.assertTrue(SkillAPI.cast(p, s), s.path() + " should go off");
        }
        // everything delayed (spikes, lances, zones, volleys) gets time to land without blowing up
        helper.runAfterDelay(120, () -> {
            helper.assertTrue(z.getHealth() < 400, "the zombie took something");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA)
    public static void newPassivesWork(GameTestHelper helper) {
        ServerPlayer w = player(helper, PlayerRank.E, PlayerClass.WARRIOR);
        SkillAPI.learn(w, Skills.BLOODLUST, 4, SkillEvent.Source.COMMAND);
        w.setHealth(6);
        Exhaustion.recover(w, 20);
        Zombie z = zombieInFront(helper, w);
        z.hurt(w.damageSources().playerAttack(w), 1000);
        helper.assertTrue(w.getHealth() > 6, "bloodlust heals on a kill: " + w.getHealth());
        float rested = SystemAPI.get(w).exhaustion();
        helper.assertTrue(Math.abs(rested - (20 - SkillActions.bloodlustRelief(4))) < 1e-3, "and takes fatigue off: " + rested);

        ServerPlayer h = player(helper, PlayerRank.E, PlayerClass.HEALER);
        h.setHealth(4);
        SkillAPI.cast(h, Skills.MENDING_LIGHT);
        float plain = h.getHealth() - 4;
        SkillAPI.learn(h, Skills.BENEDICTION, 10, SkillEvent.Source.COMMAND);
        refill(h);
        h.setHealth(4);
        SkillAPI.cast(h, Skills.MENDING_LIGHT);
        helper.assertTrue(h.getHealth() - 4 > plain * 1.3f, "benediction heals more: " + plain + " vs " + (h.getHealth() - 4));

        ServerPlayer a = player(helper, PlayerRank.E, PlayerClass.ASSASSIN);
        Zombie back = tough(zombieInFront(helper, a));
        back.setYRot(a.getYRot());
        back.setYHeadRot(a.getYRot());
        back.hurt(a.damageSources().playerAttack(a), 10);
        float normal = 400 - back.getHealth();
        back.setHealth(400);
        back.invulnerableTime = 0;
        SkillAPI.learn(a, Skills.CRUEL_PRECISION, 10, SkillEvent.Source.COMMAND);
        back.hurt(a.damageSources().playerAttack(a), 10);
        helper.assertTrue(400 - back.getHealth() > normal * 1.3f, "cruel precision from behind: " + normal + " vs " + (400 - back.getHealth()));
        helper.succeed();
    }
}
