package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ArsenalHits;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.combat.ModAttributes;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.enemy.Affinity;
import com.beyondsolo.enemy.EnemyTraits;
import com.beyondsolo.enemy.Variant;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.skill.AssassinPath;
import com.beyondsolo.skill.AssassinSkills;
import com.beyondsolo.skill.GuardianPath;
import com.beyondsolo.skill.GuardianSkills;
import com.beyondsolo.skill.HealerPath;
import com.beyondsolo.skill.HealerSkills;
import com.beyondsolo.skill.MagePath;
import com.beyondsolo.skill.MageSkills;
import com.beyondsolo.skill.RangerPath;
import com.beyondsolo.skill.RangerSkills;
import com.beyondsolo.skill.SharedSkills;
import com.beyondsolo.skill.Skill;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.skill.SkillEvent;
import com.beyondsolo.skill.WarriorPath;
import com.beyondsolo.skill.WarriorSkills;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.mojang.authlib.GameProfile;
import dev.shadowsoffire.apothic_attributes.api.ALObjects;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Vindicator;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/**
 * The second set of skills: the ones every class shares (knives, a grappling hook, a parry, a breather and two
 * passives) and each class's own. Run with {@code ./gradlew runGameTestServer}.
 *
 * <p>Blows on the hunter are posted as damage events, since a stand-in player can't be hurt; blows on creatures are
 * real. Crits and dodges are off wherever damage is compared.</p>
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SkillSetGameTests {
    private static final String ARENA = "evaluation_zone";
    /** Their own batch: tests that count blows must not stand next to the area skills of the other skill tests. */
    private static final String BATCH = "skill_sets";

    /** A C-rank warrior who knows {@code skills} at level 5, in the arena's north-west corner, rested and full. */
    private static ServerPlayer hunter(GameTestHelper helper, Skill... skills) {
        return hunter(helper, PlayerClass.WARRIOR, skills);
    }

    /** The same, of another class. */
    private static ServerPlayer hunter(GameTestHelper helper, PlayerClass job, Skill... skills) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "hunter"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        SkillAPI.reset(p);
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        p.removeAllEffects();
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0f, 0f);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, PlayerRank.C, job);
        for (Skill s : skills) SkillAPI.learn(p, s, 5, SkillEvent.Source.COMMAND);
        steady(p);
        SystemAPI.restoreMana(p, 10000);
        SkillAPI.resetCooldowns(p);
        SystemAPI.addExhaustion(p, -100);
        p.setHealth(p.getMaxHealth());
        return p;
    }

    /** No lucky crits or dodges: the tests compare damage numbers. */
    private static void steady(LivingEntity e) {
        for (var a : List.of(ALObjects.Attributes.CRIT_CHANCE, ALObjects.Attributes.DODGE_CHANCE)) {
            var i = e.getAttribute(a);
            if (i != null) {
                i.removeModifiers();
                i.setBaseValue(-10);
            }
        }
    }

    /** A zombie standing still at {@code pos} with {@code health} health. */
    private static Zombie zombie(GameTestHelper helper, BlockPos pos, float health) {
        return creature(helper, EntityType.ZOMBIE, pos, health);
    }

    /** The same, of another kind. */
    private static <T extends Mob> T creature(GameTestHelper helper, EntityType<T> type, BlockPos pos, float health) {
        T e = helper.spawnWithNoFreeWill(type, pos);
        e.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        e.setHealth(health);
        steady(e);
        return e;
    }

    /** Turns the player to look at a point. */
    private static void face(ServerPlayer p, Vec3 at) {
        Vec3 d = at.subtract(p.getEyePosition());
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) (-(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG));
        p.setYRot(yaw);
        p.setXRot(pitch);
        p.setYHeadRot(yaw);
    }

    /** What is left of a blow after the damage event's listeners. */
    private static float incoming(LivingEntity victim, DamageSource source, float amount) {
        LivingIncomingDamageEvent event = new LivingIncomingDamageEvent(victim, new DamageContainer(source, amount));
        NeoForge.EVENT_BUS.post(event);
        return event.isCanceled() ? 0 : event.getAmount();
    }

    private static long cooldown(ServerPlayer p, Skill s) {
        return SkillAPI.get(p).cooldownLeft(s.path(), p.level().getGameTime());
    }

    /** Turns a creature to face along {@code yaw} (0 faces the arena's far side, away from the hunter's corner). */
    private static void turn(LivingEntity e, float yaw) {
        e.setYRot(yaw);
        e.setYHeadRot(yaw);
        e.setYBodyRot(yaw);
    }

    /**
     * Walls the arena in up to its roof on the west, east and far sides: long shots stop inside it, and nothing in the
     * arenas round it can be seen, picked out or struck.
     */
    private static void closeIn(GameTestHelper helper) {
        for (int y = 2; y <= 5; y++) {
            for (int i = 0; i <= 6; i++) {
                helper.setBlock(new BlockPos(0, y, i), Blocks.STONE);
                helper.setBlock(new BlockPos(6, y, i), Blocks.STONE);
                helper.setBlock(new BlockPos(i, y, 6), Blocks.STONE);
            }
        }
    }

    /** What one hunter does to one creature from now on, tick by tick. */
    private static final class Tally {
        int blows;
        float taken;
        /** Blows from anyone else: a neighbouring test's area skills reach across the gap between arenas. */
        int others;
    }

    private static Tally tally(GameTestHelper helper, LivingEntity target, ServerPlayer by) {
        Tally t = new Tally();
        float[] last = {target.getHealth()};
        helper.onEachTick(() -> {
            float now = target.getHealth();
            if (now < last[0] - 0.01f) {
                DamageSource s = target.getLastDamageSource();
                if (s != null && s.getEntity() == by) {
                    t.blows++;
                    t.taken += last[0] - now;
                } else {
                    t.others++;
                }
            }
            last[0] = now;
        });
        return t;
    }

    // ================================================================ shared

    @GameTest(template = ARENA, batch = BATCH)
    public static void parryTurnsTheFirstBlowAsideAndRipostes(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, SharedSkills.PARRY);
        Zombie z = zombie(helper, new BlockPos(3, 2, 1), 400);
        face(p, z.getEyePosition());
        float plain = incoming(p, p.damageSources().mobAttack(z), 20);
        helper.assertTrue(SkillAPI.cast(p, SharedSkills.PARRY), "the guard goes up");
        float turned = incoming(p, p.damageSources().mobAttack(z), 20);
        // a creature's blow is sized for the hunter it lands on before it gets here, so compare with the plain blow
        helper.assertTrue(Math.abs(turned - plain * Balance.GUARD_FLOOR) < 0.05f, "a parried blow keeps only the guard floor: " + turned + " of " + plain);
        helper.assertTrue(!SkillAPI.hasBuff(p, SharedSkills.BUFF_PARRY), "one blow spends the guard");
        float next = incoming(p, p.damageSources().mobAttack(z), 20);
        helper.assertTrue(Math.abs(next - plain) < 0.05f, "the next blow lands as before: " + next + " vs " + plain);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(z.getHealth() < 400, "the attacker took the riposte");
            MobEffectInstance stun = z.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            helper.assertTrue(stun != null && stun.getAmplifier() >= 9, "the attacker reels");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void knifeVolleyThrowsThreeAndPinsWithTheLast(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, SharedSkills.KNIFE_VOLLEY);
        Zombie z = zombie(helper, new BlockPos(4, 2, 1), 400);
        face(p, z.getEyePosition());
        Tally t = tally(helper, z, p);
        helper.assertTrue(SkillAPI.cast(p, SharedSkills.KNIFE_VOLLEY), "the knives fly");
        helper.runAfterDelay(16, () -> {
            helper.assertTrue(t.blows == 3, "three knives struck, one after another: " + t.blows + " (and " + t.others + " from elsewhere)");
            MobEffectInstance pin = z.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            // a stronger hold over it (a skill still working in the arena next door) hides the pin underneath
            helper.assertTrue(pin != null && pin.getAmplifier() >= 2, "the third pins it: " + z.getActiveEffects());
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void grapplingHookNeedsRoomAndStrikesWhatItHooks(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, SharedSkills.GRAPPLING_HOOK);
        // a wall right in the face is too close to haul to
        helper.setBlock(new BlockPos(1, 3, 2), Blocks.STONE);
        face(p, helper.absoluteVec(new Vec3(1.5, 3.62, 4)));
        helper.assertTrue(!SkillAPI.cast(p, SharedSkills.GRAPPLING_HOOK), "too close to throw at");
        helper.assertTrue(cooldown(p, SharedSkills.GRAPPLING_HOOK) == 0, "a refused throw costs nothing");
        helper.setBlock(new BlockPos(1, 3, 2), Blocks.AIR);
        // a monster across the arena: the hook bites it and the hunter strikes as they arrive
        Zombie z = zombie(helper, new BlockPos(1, 2, 5), 400);
        face(p, z.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, SharedSkills.GRAPPLING_HOOK), "the hook flies");
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(z.getHealth() < 400, "struck on arrival");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void grapplingHookClimbsOverALipInReach(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        // a wall two blocks high across the far side, clear of the lanterns
        for (int x = 2; x <= 4; x++) {
            for (int y = 2; y <= 3; y++) helper.setBlock(new BlockPos(x, y, 5), Blocks.STONE);
        }
        Vec3 bite = helper.absoluteVec(new Vec3(3.5, 3.4, 5.0)), into = new Vec3(0, 0, 1);
        Vec3 hanging = helper.absoluteVec(new Vec3(3.5, 2.5, 3.9));
        p.moveTo(hanging.x, hanging.y, hanging.z);
        double top = SharedSkills.climb(p, bite, into);
        helper.assertTrue(top == helper.absolutePos(new BlockPos(3, 4, 5)).getY(), "hanging at the bite, the top of the wall is in reach: " + top);
        // the spring it takes really gets the feet over the lip, under the game's gravity and drag
        double vy = SharedSkills.springFor(top + 0.3 - p.getY()), y = p.getY();
        while (vy > 0) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
        }
        helper.assertTrue(y >= top + 0.3 && y < top + 0.6, "the spring clears the lip without flinging: " + (y - top));
        // the same bite from where the chain got stuck on the way: no climb
        Vec3 stuck = helper.absoluteVec(new Vec3(3.5, 2, 1.5));
        p.moveTo(stuck.x, stuck.y, stuck.z);
        helper.assertTrue(Double.isNaN(SharedSkills.climb(p, bite, into)), "never from far below");
        // a wall too tall to get over
        p.moveTo(hanging.x, hanging.y, hanging.z);
        for (int x = 2; x <= 4; x++) {
            for (int y2 = 4; y2 <= 5; y2++) helper.setBlock(new BlockPos(x, y2, 5), Blocks.STONE);
        }
        helper.assertTrue(Double.isNaN(SharedSkills.climb(p, bite, into)), "no lip in reach, no climb");
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void respiteNeedsSomethingToMendAndMendsIt(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, SharedSkills.RESPITE);
        helper.assertTrue(!SkillAPI.cast(p, SharedSkills.RESPITE), "rested and whole: no breather is taken");
        SystemAPI.addExhaustion(p, 60);
        SystemAPI.consumeMana(p, SystemAPI.get(p).maxMana() * 0.5f);
        float tired = SystemAPI.get(p).exhaustion(), mana = SystemAPI.get(p).mana();
        helper.assertTrue(SkillAPI.cast(p, SharedSkills.RESPITE), "a breather in the fight");
        float now = SystemAPI.get(p).exhaustion();
        helper.assertTrue(now <= tired - SharedSkills.respiteRelief(5) + 1.5f, "fatigue fell away: " + tired + " -> " + now);
        helper.assertTrue(SystemAPI.get(p).mana() > mana, "mana came back");
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void passivesHardenTheBodyAndQuickenTheHands(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        double fire = p.getAttributeValue(ModAttributes.FIRE_RESISTANCE), haste = p.getAttributeValue(ModAttributes.SKILL_HASTE);
        SkillAPI.learn(p, SharedSkills.TEMPERED_BODY, 4, SkillEvent.Source.COMMAND);
        SkillAPI.learn(p, SharedSkills.PRACTICED_HANDS, 4, SkillEvent.Source.COMMAND);
        double hardened = p.getAttributeValue(ModAttributes.FIRE_RESISTANCE) - fire, quick = p.getAttributeValue(ModAttributes.SKILL_HASTE) - haste;
        helper.assertTrue(Math.abs(hardened - 0.1) < 1e-4, "burns build up 10% slower at level 4: " + hardened);
        helper.assertTrue(Math.abs(quick - 0.06) < 1e-4, "skills come back 6% sooner at level 4: " + quick);
        helper.succeed();
    }

    // ================================================================ warrior

    @GameTest(template = ARENA, batch = BATCH)
    public static void returningAxeCutsOnTheWayOutAndBack(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, WarriorSkills.RETURNING_AXE);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400);
        face(p, z.getEyePosition());
        Tally t = tally(helper, z, p);
        helper.assertTrue(SkillAPI.cast(p, WarriorSkills.RETURNING_AXE), "the axe flies");
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(t.blows == 2, "cut on the way out and on the way back: " + t.blows + " (and " + t.others + " from elsewhere)");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void sunderingCracksStackUpToThree(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, WarriorSkills.SUNDERING_BLOW);
        Zombie cracked = zombie(helper, new BlockPos(3, 2, 1), 2000);
        Zombie whole = zombie(helper, new BlockPos(5, 2, 4), 2000);
        face(p, cracked.getEyePosition());
        for (int i = 0; i < 4; i++) {
            SkillAPI.resetCooldowns(p);
            SystemAPI.addExhaustion(p, -100);
            helper.assertTrue(SkillAPI.cast(p, WarriorSkills.SUNDERING_BLOW), "blow " + (i + 1) + " lands");
        }
        float plain = incoming(whole, p.damageSources().playerAttack(p), 10);
        float hard = incoming(cracked, p.damageSources().playerAttack(p), 10);
        float expected = plain * (1 + WarriorSkills.MAX_SUNDER * WarriorSkills.sunderStack(5) / 100f);
        helper.assertTrue(Math.abs(hard - expected) < 0.05f, "three cracks at most: " + hard + " vs " + expected);
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void breakFreeThrowsOffHoldsAndKeepsThemOff(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, WarriorSkills.BREAK_FREE);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 9));
        p.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 200, 3));
        p.addEffect(new MobEffectInstance(ModEffects.FROZEN, 200, 0));
        p.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN, 200, 1));
        helper.assertTrue(SkillAPI.cast(p, WarriorSkills.BREAK_FREE), "the roar goes up");
        helper.assertTrue(!p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && !p.hasEffect(MobEffects.WEAKNESS) && !p.hasEffect(ModEffects.FROZEN),
                "the stun and the ice fell away");
        helper.assertTrue(p.hasEffect(MobEffects.DIG_SLOWDOWN), "what isn't a hold stays");
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 9));
        helper.assertTrue(!p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "no new stun takes hold while unbound");
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 0));
        helper.assertTrue(p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "a light slow (weather, a penalty) still does");
        p.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
        SkillAPI.clearBuff(p, WarriorSkills.BUFF_UNBOUND);
        p.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 9));
        helper.assertTrue(p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "once it wears off, holds take again");
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void overkillCarriesTheSpareIntoTheNearest(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, WarriorSkills.OVERKILL);
        Zombie weak = zombie(helper, new BlockPos(3, 2, 1), 20);
        weak.setHealth(4);
        Zombie next = zombie(helper, new BlockPos(4, 2, 1), 400);
        Zombie far = zombie(helper, new BlockPos(5, 2, 4), 400);
        Tally onNext = tally(helper, next, p), onFar = tally(helper, far, p);
        weak.hurt(p.damageSources().playerAttack(p), 60);
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(weak.isDeadOrDying(), "the first one fell");
            float carried = onNext.taken;
            // never more than the fallen one's own 20 health's share
            float most = 20 * WarriorSkills.overkillShare(5) / 100f;
            helper.assertTrue(carried > 0.3f * most && carried <= most + 0.05f, "a share of the spare carried on: " + carried + " (at most " + most + ")");
            helper.assertTrue(onFar.blows == 0, "only the nearest took it");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void guillotineFallsHarderOnTheWoundedAndReturnsSoonerAfterAKill(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, WarriorSkills.GUILLOTINE);
        Zombie fresh = zombie(helper, new BlockPos(3, 2, 1), 1000);
        face(p, fresh.getEyePosition());
        Tally first = tally(helper, fresh, p);
        helper.assertTrue(SkillAPI.cast(p, WarriorSkills.GUILLOTINE), "the first blade is called down");
        helper.runAfterDelay(WarriorSkills.BLADE_DROP + 2, () -> {
            float onFresh = first.taken;
            fresh.discard();
            Zombie wounded = zombie(helper, new BlockPos(3, 2, 1), 1000);
            wounded.setHealth(200);
            Tally second = tally(helper, wounded, p);
            face(p, wounded.getEyePosition());
            SkillAPI.resetCooldowns(p);
            SystemAPI.addExhaustion(p, -100);
            helper.assertTrue(SkillAPI.cast(p, WarriorSkills.GUILLOTINE), "the second blade is called down");
            helper.runAfterDelay(WarriorSkills.BLADE_DROP + 2, () -> {
                float onWounded = second.taken;
                helper.assertTrue(onFresh > 0 && onWounded > onFresh * 1.5f, "the wounded take more: " + onWounded + " vs " + onFresh);
                wounded.discard();
                // a head taken: the wait is halved
                Zombie doomed = zombie(helper, new BlockPos(3, 2, 1), 20);
                doomed.setHealth(1);
                face(p, doomed.getEyePosition());
                SkillAPI.resetCooldowns(p);
                SystemAPI.addExhaustion(p, -100);
                helper.assertTrue(SkillAPI.cast(p, WarriorSkills.GUILLOTINE), "the last blade is called down");
                long full = cooldown(p, WarriorSkills.GUILLOTINE);
                helper.runAfterDelay(WarriorSkills.BLADE_DROP + 2, () -> {
                    helper.assertTrue(doomed.isDeadOrDying() || !doomed.isAlive(), "the head came off");
                    long left = cooldown(p, WarriorSkills.GUILLOTINE);
                    helper.assertTrue(left > 0 && left <= full / 2 + 1, "half the wait after a kill: " + left + " of " + full);
                    helper.succeed();
                });
            });
        });
    }

    // ================================================================ assassin

    @GameTest(template = ARENA, batch = BATCH)
    public static void blindsideStrikesTwiceAsHardFromBehind(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.ASSASSIN, AssassinSkills.BLINDSIDE);
        Zombie z = zombie(helper, new BlockPos(1, 2, 3), 1000);
        face(p, z.getEyePosition());
        // facing the hunter: a plain blow (measured at once, so nothing from next door is counted)
        turn(z, 180);
        float full = z.getHealth();
        helper.assertTrue(SkillAPI.cast(p, AssassinSkills.BLINDSIDE), "the blade goes in from the front");
        float front = full - z.getHealth();
        // its back to the hunter
        turn(z, 0);
        SkillAPI.resetCooldowns(p);
        SystemAPI.addExhaustion(p, -100);
        float before = z.getHealth();
        helper.assertTrue(SkillAPI.cast(p, AssassinSkills.BLINDSIDE), "and from behind");
        float behind = before - z.getHealth();
        helper.assertTrue(front > 0 && Math.abs(behind / front - AssassinSkills.BEHIND_TIMES) < 0.1f,
                "twice as hard from behind: " + behind + " vs " + front);
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void caltropsCutWhatStandsOnThemEverySecond(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.ASSASSIN, AssassinSkills.CALTROPS);
        Zombie on = zombie(helper, new BlockPos(1, 2, 4), 400);
        Zombie clear = zombie(helper, new BlockPos(5, 2, 1), 400);
        face(p, on.getEyePosition());
        Tally t = tally(helper, on, p), none = tally(helper, clear, p);
        helper.assertTrue(SkillAPI.cast(p, AssassinSkills.CALTROPS), "the caltrops are strewn");
        helper.runAfterDelay(AssassinSkills.CALTROP_FLIGHT + 24, () -> {
            helper.assertTrue(t.blows == 2, "cut as they land and a second later: " + t.blows + " (and " + t.others + " from elsewhere)");
            MobEffectInstance slow = on.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            helper.assertTrue(slow != null && slow.getAmplifier() >= 1, "and slowed: " + on.getActiveEffects());
            helper.assertTrue(none.blows == 0, "what stands clear of them is untouched");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void lacerateCutsThreeTimesAndLeavesItBleeding(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.ASSASSIN, AssassinSkills.LACERATE);
        Zombie z = zombie(helper, new BlockPos(1, 2, 3), 400);
        face(p, z.getEyePosition());
        Tally t = tally(helper, z, p);
        helper.assertTrue(SkillAPI.cast(p, AssassinSkills.LACERATE), "the cuts begin");
        helper.runAfterDelay(AssassinSkills.CUT_GAP * 2 + 4, () -> {
            helper.assertTrue(t.blows == 3, "three cuts: " + t.blows + " (and " + t.others + " from elsewhere)");
            float bleed = Buildups.get(z, Buildups.BLOOD), each = AssassinSkills.cutBleed(5);
            // a second's wearing off may come between the cuts
            helper.assertTrue(bleed > 3 * each - 4.5f && bleed <= 3 * each + 0.01f, "each cut left bleed buildup: " + bleed);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void smokeBombLosesTheHunterInIt(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.ASSASSIN, AssassinSkills.SMOKE_BOMB);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400);
        z.setTarget(p);
        helper.assertTrue(z.getTarget() == p, "it has the hunter in its sights");
        helper.assertTrue(SkillAPI.cast(p, AssassinSkills.SMOKE_BOMB), "the bomb bursts");
        helper.assertTrue(AssassinSkills.hidden(p) && AssassinSkills.hidden(z), "both stand in the smoke");
        helper.runAfterDelay(7, () -> {
            helper.assertTrue(z.getTarget() == null, "it lost its prey");
            z.setTarget(p);
            helper.assertTrue(z.getTarget() == null, "and can't pick the hunter out again");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void coldBloodWinsTimeBackOnAKill(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.ASSASSIN, AssassinSkills.BLINDSIDE, AssassinSkills.SMOKE_BOMB);
        SkillAPI.learn(p, AssassinSkills.COLD_BLOOD, 5, SkillEvent.Source.COMMAND);
        Zombie sturdy = zombie(helper, new BlockPos(1, 2, 3), 1000);
        face(p, sturdy.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, AssassinSkills.BLINDSIDE) && SkillAPI.cast(p, AssassinSkills.SMOKE_BOMB), "two skills waiting");
        long shortWait = cooldown(p, AssassinSkills.BLINDSIDE), longWait = cooldown(p, AssassinSkills.SMOKE_BOMB);
        // small, so the kill's experience doesn't level the hunter up
        Zombie doomed = zombie(helper, new BlockPos(3, 2, 1), 20);
        doomed.hurt(p.damageSources().playerAttack(p), 1000);
        helper.assertTrue(doomed.isDeadOrDying(), "the kill");
        float share = AssassinSkills.coldShare(5) / 100f;
        long expectShort = shortWait - Math.min(60, Math.round(shortWait * share));
        long expectLong = longWait - Math.min(60, Math.round(longWait * share));
        helper.assertTrue(longWait * share > 60, "the long wait is past the cap: " + longWait);
        helper.assertTrue(cooldown(p, AssassinSkills.BLINDSIDE) == expectShort, "a share off the short wait: "
                + cooldown(p, AssassinSkills.BLINDSIDE) + " of " + shortWait + ", expected " + expectShort);
        helper.assertTrue(cooldown(p, AssassinSkills.SMOKE_BOMB) == expectLong, "three seconds at most off the long one: "
                + cooldown(p, AssassinSkills.SMOKE_BOMB) + " of " + longWait + ", expected " + expectLong);
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void razorWebCatchesTheNearestAndHoldsThem(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.ASSASSIN);
        // three wires at level 1
        SkillAPI.learn(p, AssassinSkills.RAZOR_WEB, 1, SkillEvent.Source.COMMAND);
        Zombie a = zombie(helper, new BlockPos(1, 2, 3), 400), b = zombie(helper, new BlockPos(3, 2, 1), 400);
        Zombie c = zombie(helper, new BlockPos(1, 2, 4), 400), far = zombie(helper, new BlockPos(5, 2, 1), 400);
        List<Zombie> caught = List.of(a, b, c);
        List<Tally> tallies = caught.stream().map(z -> tally(helper, z, p)).toList();
        Tally missed = tally(helper, far, p);
        helper.assertTrue(AssassinSkills.webTargets(1) == 3, "three wires at level 1");
        helper.assertTrue(SkillAPI.cast(p, AssassinSkills.RAZOR_WEB), "the wire is thrown");
        helper.runAfterDelay(AssassinSkills.WEB_SNAP + 3, () -> {
            for (int i = 0; i < caught.size(); i++) {
                Tally t = tallies.get(i);
                helper.assertTrue(t.blows == 1, "caught " + i + " was cut once: " + t.blows + " (and " + t.others + " from elsewhere)");
                MobEffectInstance held = caught.get(i).getEffect(MobEffects.MOVEMENT_SLOWDOWN);
                helper.assertTrue(held != null && held.getAmplifier() >= 5, "caught " + i + " is held: " + caught.get(i).getActiveEffects());
            }
            helper.assertTrue(missed.blows == 0, "the fourth, furthest away, got no wire");
            helper.succeed();
        });
    }

    // ================================================================ ranger

    @GameTest(template = ARENA, batch = BATCH)
    public static void forkedShotFindsAFoeWithEachPiece(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.RANGER, RangerSkills.FORKED_SHOT);
        List<Zombie> marks = List.of(zombie(helper, new BlockPos(1, 2, 4), 400), zombie(helper, new BlockPos(2, 2, 4), 400),
                zombie(helper, new BlockPos(4, 2, 1), 400));
        List<Tally> tallies = marks.stream().map(z -> tally(helper, z, p)).toList();
        face(p, marks.get(0).getEyePosition());
        helper.assertTrue(RangerSkills.splitArrows(5) >= marks.size(), "enough pieces at level 5");
        helper.assertTrue(SkillAPI.cast(p, RangerSkills.FORKED_SHOT), "the arrow flies");
        helper.runAfterDelay(12, () -> {
            for (int i = 0; i < tallies.size(); i++) {
                Tally t = tallies.get(i);
                helper.assertTrue(t.blows == 1, "mark " + i + " took one piece: " + t.blows + " (and " + t.others + " from elsewhere)");
            }
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void hammerheadArrowKnocksTheFirstSenseless(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.RANGER, RangerSkills.HAMMERHEAD_ARROW);
        Zombie first = zombie(helper, new BlockPos(1, 2, 3), 400), behind = zombie(helper, new BlockPos(1, 2, 5), 400);
        face(p, first.getEyePosition());
        Tally t = tally(helper, first, p), spared = tally(helper, behind, p);
        double from = p.distanceTo(first);
        helper.assertTrue(SkillAPI.cast(p, RangerSkills.HAMMERHEAD_ARROW), "the arrow flies");
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(t.blows == 1, "the first in line took the blow: " + t.blows + " (and " + t.others + " from elsewhere)");
            MobEffectInstance daze = first.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            helper.assertTrue(daze != null && daze.getAmplifier() >= 5, "and is senseless: " + first.getActiveEffects());
            helper.assertTrue(p.distanceTo(first) > from + 0.4, "knocked back: " + from + " -> " + p.distanceTo(first));
            helper.assertTrue(spared.blows == 0, "the one behind it was not struck");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void palisadeThrowsBackWhatStandsThereAndHoldsTheLine(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.RANGER, RangerSkills.PALISADE);
        face(p, helper.absoluteVec(new Vec3(1.5, 3, 5.5)));
        Zombie there = zombie(helper, new BlockPos(1, 2, 4), 400), late = zombie(helper, new BlockPos(3, 2, 2), 400);
        Tally struck = tally(helper, there, p), scratched = tally(helper, late, p);
        helper.assertTrue(SkillAPI.cast(p, RangerSkills.PALISADE), "the stakes come up");
        helper.runAfterDelay(4, () -> {
            helper.assertTrue(struck.blows >= 1, "what stood there was struck");
            helper.assertTrue(helper.relativeVec(there.position()).z > 4.7, "and thrown back: " + helper.relativeVec(there.position()));
            // one walking into the stakes from the hunter's side is turned back
            Vec3 into = helper.absoluteVec(new Vec3(2.5, 2, 3.7));
            late.moveTo(into.x, into.y, into.z);
            helper.runAfterDelay(10, () -> {
                double z = helper.relativeVec(late.position()).z;
                helper.assertTrue(z < 3.3, "turned back the way it came: z " + z);
                helper.assertTrue(scratched.blows >= 1, "with a scratch from the points");
                helper.succeed();
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void flareArrowLightsFoesForTheRangersShots(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.RANGER, RangerSkills.FLARE_ARROW);
        ServerPlayer stranger = hunter(helper, PlayerClass.RANGER);
        Zombie z = zombie(helper, new BlockPos(2, 2, 4), 400);
        face(p, helper.absoluteVec(new Vec3(1.5, 3.62, 6)));
        helper.assertTrue(SkillAPI.cast(p, RangerSkills.FLARE_ARROW), "the flare flies");
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(z.hasEffect(MobEffects.GLOWING), "what is near it glows");
            float bonus = RangerSkills.flareBonus(5);
            helper.assertTrue(RangerSkills.lit(z, p) == bonus, "lit for the ranger: " + RangerSkills.lit(z, p));
            helper.assertTrue(RangerSkills.lit(z, stranger) == 0, "but not for a hunter outside their party");
            // shots from out of the arena, eight blocks off
            Vec3 off = helper.absoluteVec(new Vec3(2.5, 2, -3.5));
            p.moveTo(off.x, off.y, off.z);
            stranger.moveTo(off.x, off.y, off.z);
            float shot = incoming(z, p.damageSources().playerAttack(p), 10);
            float plain = incoming(z, stranger.damageSources().playerAttack(stranger), 10);
            helper.assertTrue(Math.abs(shot - plain * (1 + bonus / 100f)) < 0.05f, "the ranger's shot lands harder: " + shot + " vs " + plain);
            // close in, a blow is just a blow
            Vec3 near = helper.absoluteVec(new Vec3(1.5, 2, 2.5));
            p.moveTo(near.x, near.y, near.z);
            float close = incoming(z, p.damageSources().playerAttack(p), 10);
            helper.assertTrue(Math.abs(close - plain) < 0.05f, "no more up close: " + close + " vs " + plain);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void barbedArrowsLeaveBleedBuildup(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.RANGER);
        SkillAPI.learn(p, RangerSkills.BARBED_ARROWS, 5, SkillEvent.Source.COMMAND);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400);
        z.hurt(p.damageSources().playerAttack(p), 4);
        helper.assertTrue(Buildups.get(z, Buildups.BLOOD) == 0, "a blade's blow leaves no barb in it");
        Arrow arrow = new Arrow(helper.getLevel(), p, new ItemStack(Items.ARROW), null);
        z.invulnerableTime = 0;
        z.hurt(p.damageSources().arrow(arrow, p), 4);
        float bleed = Buildups.get(z, Buildups.BLOOD);
        helper.assertTrue(Math.abs(bleed - RangerSkills.barbBleed(5)) < 0.01f, "an arrow's does: " + bleed);
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void ballistaBoltGoesThroughTheLineAndNailsTheFirst(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.RANGER, RangerSkills.BALLISTA_BOLT);
        Zombie first = zombie(helper, new BlockPos(1, 2, 3), 400), second = zombie(helper, new BlockPos(1, 2, 4), 400);
        face(p, helper.absoluteVec(new Vec3(1.5, 3, 5.5)));
        Tally a = tally(helper, first, p), b = tally(helper, second, p);
        helper.assertTrue(SkillAPI.cast(p, RangerSkills.BALLISTA_BOLT), "the bolt flies");
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(a.blows == 2, "the first took the bolt and was nailed to the wall: " + a.blows + " (and " + a.others + " from elsewhere)");
            helper.assertTrue(b.blows == 1, "the bolt went on through the second: " + b.blows + " (and " + b.others + " from elsewhere)");
            MobEffectInstance nailed = first.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            helper.assertTrue(nailed != null && nailed.getAmplifier() >= 5, "held on the wall: " + first.getActiveEffects());
            // the first takes the whole bolt and half again for the nail, the second a little less than the whole
            float expected = 0.85f / 1.5f;
            helper.assertTrue(a.taken > 0 && Math.abs(b.taken / a.taken - expected) < 0.03f, "a little weaker through each: " + b.taken + " vs " + a.taken);
            helper.succeed();
        });
    }

    // ================================================================ mage

    @GameTest(template = ARENA, batch = BATCH)
    public static void icicleSpearGoesThroughAndFreezesWhatWasSlowed(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.MAGE, MageSkills.ICICLE_SPEAR);
        Zombie first = zombie(helper, new BlockPos(1, 2, 3), 400), behind = zombie(helper, new BlockPos(1, 2, 5), 400);
        // slowed already: the spear freezes it solid
        first.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 0));
        face(p, first.getEyePosition());
        Tally a = tally(helper, first, p), b = tally(helper, behind, p);
        helper.assertTrue(SkillAPI.cast(p, MageSkills.ICICLE_SPEAR), "the spear flies");
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(a.blows == 1 && b.blows == 1, "it struck the first and went on through to the one behind: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.assertTrue(first.hasEffect(ModEffects.FROZEN), "what was slowed is frozen solid: " + first.getActiveEffects());
            helper.assertTrue(behind.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) && !behind.hasEffect(ModEffects.FROZEN),
                    "the other only chilled: " + behind.getActiveEffects());
            helper.assertTrue(a.taken > 0 && Math.abs(b.taken / a.taken - MageSkills.PIERCE_SHARE) < 0.03f, "weaker through: " + b.taken + " vs " + a.taken);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void runawayBoulderStrikesEachInItsWayOnceHarderTheFurtherItRolled(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.MAGE, MageSkills.RUNAWAY_BOULDER);
        // from the middle of the near side, facing down the arena: a wall right ahead leaves the boulder no room
        Vec3 mid = helper.absoluteVec(new Vec3(3.5, 2, 1.5));
        p.moveTo(mid.x, mid.y, mid.z, 0f, 0f);
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.STONE);
        helper.setBlock(new BlockPos(3, 3, 3), Blocks.STONE);
        helper.assertTrue(!SkillAPI.cast(p, MageSkills.RUNAWAY_BOULDER), "no room to roll");
        helper.assertTrue(cooldown(p, MageSkills.RUNAWAY_BOULDER) == 0, "a refused cast costs nothing");
        helper.setBlock(new BlockPos(3, 2, 3), Blocks.AIR);
        helper.setBlock(new BlockPos(3, 3, 3), Blocks.AIR);
        Zombie near = zombie(helper, new BlockPos(3, 2, 3), 400), far = zombie(helper, new BlockPos(3, 2, 5), 400);
        Zombie aside = zombie(helper, new BlockPos(1, 2, 4), 400);
        Tally a = tally(helper, near, p), b = tally(helper, far, p), c = tally(helper, aside, p);
        helper.assertTrue(SkillAPI.cast(p, MageSkills.RUNAWAY_BOULDER), "the boulder rolls");
        helper.runAfterDelay(12, () -> {
            helper.assertTrue(a.blows == 1 && b.blows == 1, "each in its way was struck once: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.assertTrue(b.taken > a.taken, "harder the further it had rolled: " + b.taken + " vs " + a.taken);
            helper.assertTrue(far.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "and slowed: " + far.getActiveEffects());
            helper.assertTrue(c.blows == 0, "what stood aside is untouched");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void iceCoffinHoldsItAndTheFirstBlowBreaksItForMore(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.MAGE, MageSkills.ICE_COFFIN);
        Zombie z = zombie(helper, new BlockPos(1, 2, 3), 400), plain = zombie(helper, new BlockPos(4, 2, 1), 400);
        face(p, z.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, MageSkills.ICE_COFFIN), "the ice closes over it");
        helper.assertTrue(MageSkills.encased(z), "sealed in");
        MobEffectInstance held = z.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(held != null && held.getAmplifier() >= 9, "it can't move: " + z.getActiveEffects());
        helper.assertTrue(incoming(p, p.damageSources().mobAttack(z), 10) == 0, "nor strike from inside");
        float base = incoming(plain, p.damageSources().playerAttack(p), 10);
        float breaking = incoming(z, p.damageSources().playerAttack(p), 10);
        float bonus = MageSkills.coffinShatter(5) / 100f;
        helper.assertTrue(Math.abs(breaking - base * (1 + bonus)) < 0.05f, "the blow that breaks it lands harder: " + breaking + " vs " + base);
        MobEffectInstance after = z.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(after == null || after.getAmplifier() < 9, "and frees it: " + z.getActiveEffects());
        float next = incoming(z, p.damageSources().playerAttack(p), 10);
        helper.assertTrue(Math.abs(next - base) < 0.05f, "the next blow is a plain one: " + next + " vs " + base);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(!MageSkills.encased(z), "the coffin is gone");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void arcanePylonShootsTheNearestOnceASecond(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.MAGE, MageSkills.ARCANE_PYLON);
        Zombie near = zombie(helper, new BlockPos(3, 2, 4), 400), far = zombie(helper, new BlockPos(5, 2, 1), 400);
        Tally a = tally(helper, near, p), b = tally(helper, far, p);
        face(p, helper.absoluteVec(new Vec3(3.5, 2, 3.5)));
        helper.assertTrue(SkillAPI.cast(p, MageSkills.ARCANE_PYLON), "the pylon rises");
        helper.runAfterDelay(MageSkills.PYLON_RISE + 3, () -> {
            helper.assertTrue(a.blows == 1 && b.blows == 0, "its first shot struck the nearest: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.runAfterDelay(MageSkills.PYLON_GAP, () -> {
                helper.assertTrue(a.blows == 2 && b.blows == 0, "and the next a second later, at the same one: " + a.blows + ", " + b.blows);
                helper.succeed();
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void shatterpointBreaksWhatIsFrozenHarderAndIntoShards(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.MAGE, MageSkills.ICICLE_SPEAR);
        Zombie a = zombie(helper, new BlockPos(1, 2, 3), 400), b = zombie(helper, new BlockPos(3, 2, 1), 400);
        ArsenalHits.freeze(a, p, 200);
        ArsenalHits.freeze(b, p, 200);
        Tally ta = tally(helper, a, p), tb = tally(helper, b, p);
        face(p, a.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, MageSkills.ICICLE_SPEAR), "a spear into one frozen solid, without the passive");
        helper.runAfterDelay(3, () -> {
            SkillAPI.learn(p, MageSkills.SHATTERPOINT, 5, SkillEvent.Source.COMMAND);
            SkillAPI.resetCooldowns(p);
            face(p, b.getEyePosition());
            helper.assertTrue(SkillAPI.cast(p, MageSkills.ICICLE_SPEAR), "and one into another, with it");
            helper.runAfterDelay(3, () -> {
                helper.assertTrue(ta.blows == 1 && tb.blows == 1, "a spear each: " + ta.blows + ", " + tb.blows
                        + " (and " + ta.others + ", " + tb.others + " from elsewhere)");
                float bonus = MageSkills.shatterBonus(5) / 100f;
                helper.assertTrue(ta.taken > 0 && Math.abs(tb.taken / ta.taken - (1 + bonus)) < 0.02f,
                        "what is frozen breaks harder: " + tb.taken + " vs " + ta.taken);
                // small, so the kill's experience doesn't level the hunter up
                Zombie doomed = zombie(helper, new BlockPos(4, 2, 4), 20), beside = zombie(helper, new BlockPos(5, 2, 4), 400);
                ArsenalHits.freeze(doomed, p, 200);
                Tally tn = tally(helper, beside, p);
                doomed.hurt(p.damageSources().playerAttack(p), 1000);
                helper.assertTrue(doomed.isDeadOrDying(), "the kill");
                helper.runAfterDelay(3, () -> {
                    helper.assertTrue(tn.blows == 1, "it burst into shards that struck the one beside it: " + tn.blows + " (and " + tn.others + " from elsewhere)");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void frostOrbPeltsWhatItPassesAndFreezesItInTheBurst(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.MAGE, MageSkills.FROST_ORB);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400);
        Tally t = tally(helper, z, p);
        // looking straight down the arena: the orb drifts to the far wall and waits there
        helper.assertTrue(SkillAPI.cast(p, MageSkills.FROST_ORB), "the orb sets out");
        helper.runAfterDelay(MageSkills.ORB_TICKS + 3, () -> {
            int volleys = MageSkills.ORB_TICKS / MageSkills.ORB_GAP;
            helper.assertTrue(t.blows == volleys + 1, "an icicle every volley, then the burst: " + t.blows + " (and " + t.others + " from elsewhere)");
            helper.assertTrue(z.hasEffect(ModEffects.FROZEN), "the chilled one froze in the burst: " + z.getActiveEffects());
            helper.succeed();
        });
    }

    // ================================================================ healer

    @GameTest(template = ARENA, batch = BATCH)
    public static void holyWaterHealsHuntersAndSearsTheUndeadWorst(GameTestHelper helper) {
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerSkills.HOLY_WATER);
        Zombie undead = zombie(helper, new BlockPos(1, 2, 3), 400);
        Vindicator living = creature(helper, EntityType.VINDICATOR, new BlockPos(3, 2, 3), 400);
        Tally a = tally(helper, undead, p), b = tally(helper, living, p);
        p.setHealth(p.getMaxHealth() * 0.5f);
        p.setRemainingFireTicks(100);
        float before = p.getHealth();
        face(p, undead.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, HealerSkills.HOLY_WATER), "the flask flies");
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(a.blows == 1 && b.blows == 1, "both monsters in the splash were seared: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.assertTrue(b.taken > 0 && Math.abs(a.taken / b.taken - 1.5f) < 0.03f, "the undead worst: " + a.taken + " vs " + b.taken);
            helper.assertTrue(p.getHealth() > before, "the healer standing in it was healed: " + before + " -> " + p.getHealth());
            helper.assertTrue(!p.isOnFire(), "and put out");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void bindWoundsStopsTheBleedingAndSoftensEveryBlow(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerSkills.BIND_WOUNDS);
        Zombie z = zombie(helper, new BlockPos(4, 2, 1), 400);
        float plain = incoming(p, p.damageSources().mobAttack(z), 20);
        Buildups.add(p, Buildups.BLOOD, 30, z);
        helper.assertTrue(Buildups.get(p, Buildups.BLOOD) > 0, "bleeding");
        p.setHealth(p.getMaxHealth() * 0.5f);
        float before = p.getHealth();
        // nobody else in their sights: their own wounds
        helper.assertTrue(SkillAPI.cast(p, HealerSkills.BIND_WOUNDS), "the linen goes on");
        helper.assertTrue(HealerSkills.bound(p) && p.getHealth() > before, "bound, and healed at once: " + before + " -> " + p.getHealth());
        helper.assertTrue(Buildups.get(p, Buildups.BLOOD) == 0, "the bleeding stopped");
        float softened = incoming(p, p.damageSources().mobAttack(z), 20);
        helper.assertTrue(Math.abs(softened - plain * HealerSkills.BIND_KEEP) < 0.05f, "every blow lands lighter: " + softened + " of " + plain);
        float now = p.getHealth();
        helper.runAfterDelay(22, () -> {
            helper.assertTrue(p.getHealth() > now, "the wounds close slowly: " + now + " -> " + p.getHealth());
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void tollingBellTrapsWhatItFallsOnAndTollsThrice(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerSkills.TOLLING_BELL);
        Zombie under = zombie(helper, new BlockPos(1, 2, 3), 400), beside = zombie(helper, new BlockPos(3, 2, 3), 400);
        Tally a = tally(helper, under, p), b = tally(helper, beside, p);
        face(p, under.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, HealerSkills.TOLLING_BELL), "the bell falls");
        // it steps aside as the bell comes down, not far enough to get out from under its lip
        Vec3 aside = helper.absoluteVec(new Vec3(2.3, 2, 3.5));
        under.teleportTo(aside.x, aside.y, aside.z);
        helper.runAfterDelay(HealerSkills.BELL_DROP + 1, () -> {
            MobEffectInstance held = under.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
            helper.assertTrue(held != null && held.getAmplifier() >= 9, "what it fell on is trapped: " + under.getActiveEffects());
            helper.runAfterDelay(2 * HealerSkills.TOLL_GAP + 2, () -> {
                helper.assertTrue(a.blows == 3 && b.blows == 3, "three tolls: " + a.blows + ", " + b.blows
                        + " (and " + a.others + ", " + b.others + " from elsewhere)");
                helper.assertTrue(b.taken > 0 && Math.abs(a.taken / b.taken - 1.5f) < 0.03f, "the one under it hardest: " + a.taken + " vs " + b.taken);
                helper.assertTrue(helper.relativeVec(under.position()).distanceTo(new Vec3(1.5, 2, 3.5)) < 0.3,
                        "caught under its middle, and still there: " + helper.relativeVec(under.position()));
                helper.succeed();
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void lifeseedBloomsWhenItsBearerFallsLow(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerSkills.LIFESEED);
        // nobody else in their sights: on themselves
        helper.assertTrue(SkillAPI.cast(p, HealerSkills.LIFESEED), "the seed is planted");
        helper.assertTrue(HealerSkills.seeded(p), "on the healer");
        float max = p.getMaxHealth();
        p.setHealth(max * 0.5f);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(HealerSkills.seeded(p) && Math.abs(p.getHealth() - max * 0.5f) < 0.01f, "half health is not low enough to bloom");
            p.setHealth(max * 0.3f);
            helper.runAfterDelay(2, () -> {
                float share = HealerSkills.bloomShare(5) / 100f;
                helper.assertTrue(!HealerSkills.seeded(p), "it bloomed");
                helper.assertTrue(Math.abs(p.getHealth() - max * (0.3f + share)) < 0.01f * max,
                        "and healed a share of max health: " + p.getHealth() + " of " + max);
                helper.succeed();
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void graceUnderFireHealsStrongerOnceStruck(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerSkills.BIND_WOUNDS, HealerSkills.GRACE_UNDER_FIRE);
        Zombie z = zombie(helper, new BlockPos(4, 2, 1), 400);
        p.setHealth(1);
        helper.assertTrue(SkillAPI.cast(p, HealerSkills.BIND_WOUNDS), "a heal while nothing has struck");
        float calm = p.getHealth() - 1;
        helper.assertTrue(!SkillAPI.hasBuff(p, HealerSkills.BUFF_GRACE), "unlit so far");
        incoming(p, p.damageSources().mobAttack(z), 2);
        helper.assertTrue(SkillAPI.hasBuff(p, HealerSkills.BUFF_GRACE), "a blow lights it");
        p.setHealth(1);
        SkillAPI.resetCooldowns(p);
        helper.assertTrue(SkillAPI.cast(p, HealerSkills.BIND_WOUNDS), "and the same heal under fire");
        float lit = p.getHealth() - 1;
        float bonus = HealerSkills.graceBonus(5) / 100f;
        helper.assertTrue(calm > 0 && Math.abs(lit / calm - (1 + bonus)) < 0.02f, "heals stronger: " + lit + " vs " + calm);
        helper.succeed();
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void censerSweepStrikesEachLapAndLeavesHealingIncense(GameTestHelper helper) {
        // the second lap flings them: walls keep them out of the arenas next door
        closeIn(helper);
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerSkills.CENSER_SWEEP);
        Zombie front = zombie(helper, new BlockPos(1, 2, 4), 400), side = zombie(helper, new BlockPos(4, 2, 1), 400);
        Zombie far = zombie(helper, new BlockPos(5, 2, 5), 400);
        Tally a = tally(helper, front, p), b = tally(helper, side, p), c = tally(helper, far, p);
        p.setHealth(p.getMaxHealth() * 0.5f);
        float before = p.getHealth();
        helper.assertTrue(SkillAPI.cast(p, HealerSkills.CENSER_SWEEP), "the censer swings");
        int swing = HealerSkills.LAP_TICKS * HealerSkills.LAPS;
        helper.runAfterDelay(swing + 2, () -> {
            helper.assertTrue(a.blows == 2 && b.blows == 2, "struck once a lap: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.assertTrue(c.blows == 0, "out of its reach, untouched");
            helper.assertTrue(helper.relativeVec(front.position()).distanceTo(new Vec3(1.5, 2, 4.5)) > 0.5, "the second lap flung them off: "
                    + helper.relativeVec(front.position()));
            helper.runAfterDelay(16, () -> {
                helper.assertTrue(p.getHealth() > before, "the incense heals the healer standing in it: " + before + " -> " + p.getHealth());
                helper.succeed();
            });
        });
    }

    // ================================================================ guardian

    @GameTest(template = ARENA, batch = BATCH)
    public static void thrownGauntletStrikesAndChallengesIt(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianSkills.THROWN_GAUNTLET);
        ServerPlayer other = hunter(helper);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400);
        float plain = incoming(other, other.damageSources().mobAttack(z), 20), own = incoming(p, p.damageSources().mobAttack(z), 20);
        Tally t = tally(helper, z, p);
        face(p, z.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, GuardianSkills.THROWN_GAUNTLET), "the gauntlet flies");
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(t.blows == 1, "it struck: " + t.blows + " (and " + t.others + " from elsewhere)");
            helper.assertTrue(GuardianSkills.challenger(z) == p, "and the monster is challenged by the guardian");
            float lighter = incoming(other, other.damageSources().mobAttack(z), 20);
            helper.assertTrue(Math.abs(lighter - plain * GuardianSkills.CHALLENGE_KEEP) < 0.05f, "its blows on anyone else land lighter: " + lighter + " of " + plain);
            float challenger = incoming(p, p.damageSources().mobAttack(z), 20);
            helper.assertTrue(Math.abs(challenger - own) < 0.05f, "on the guardian, as before: " + challenger + " vs " + own);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void ironVowTakesAShareOfTheBoundHuntersBlows(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianSkills.IRON_VOW);
        Zombie z = zombie(helper, new BlockPos(4, 2, 1), 400);
        // a stand-in hunter is in no level's lists, so nobody is ever in the guardian's sights here
        helper.assertTrue(!SkillAPI.cast(p, GuardianSkills.IRON_VOW), "nobody to bind");
        helper.assertTrue(cooldown(p, GuardianSkills.IRON_VOW) == 0, "a refused vow costs nothing");
        ServerPlayer ally = hunter(helper);
        float plain = incoming(ally, ally.damageSources().mobAttack(z), 20), fall = incoming(ally, ally.damageSources().fall(), 6);
        GuardianSkills.vow(p, ally, 5);
        helper.assertTrue(GuardianSkills.sworn(ally) == p, "bound");
        float share = GuardianSkills.vowShare(5) / 100f;
        float kept = incoming(ally, ally.damageSources().mobAttack(z), 20);
        helper.assertTrue(Math.abs(kept - plain * (1 - share)) < 0.05f, "the guardian takes their share: " + kept + " of " + plain);
        float fell = incoming(ally, ally.damageSources().fall(), 6);
        helper.assertTrue(Math.abs(fell - fall) < 0.05f, "a blow nobody struck is the hunter's own: " + fell + " vs " + fall);
        // more than its reach apart, the chain breaks
        ally.moveTo(ally.getX() + GuardianSkills.VOW_REACH + 2, ally.getY(), ally.getZ());
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(GuardianSkills.sworn(ally) == null, "the chain broke");
            float alone = incoming(ally, ally.damageSources().mobAttack(z), 20);
            helper.assertTrue(Math.abs(alone - plain) < 0.05f, "and their blows are their own again: " + alone + " vs " + plain);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void warStandardThrowsBackWhatIsCloseAndGuardsTheHuntersByIt(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianSkills.WAR_STANDARD);
        // turned so that it goes in straight ahead of them, at (1.5, 4.1) in the arena
        p.setYRot(-25);
        Zombie close = zombie(helper, new BlockPos(2, 2, 4), 400), far = zombie(helper, new BlockPos(5, 2, 5), 400);
        Tally a = tally(helper, close, p), b = tally(helper, far, p);
        float plain = incoming(p, p.damageSources().mobAttack(far), 20);
        SystemAPI.addExhaustion(p, 50);
        helper.assertTrue(SkillAPI.cast(p, GuardianSkills.WAR_STANDARD), "the standard comes down");
        float tired = SystemAPI.get(p).exhaustion();
        helper.runAfterDelay(GuardianSkills.STANDARD_DROP + 2, () -> {
            helper.assertTrue(a.blows == 1 && b.blows == 0, "it struck what was close, and only that: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.assertTrue(helper.relativeVec(close.position()).x > 2.9, "and threw it back: " + helper.relativeVec(close.position()));
            helper.assertTrue(GuardianSkills.rallied(p), "the guardian stands by it");
            float cut = incoming(p, p.damageSources().mobAttack(far), 20);
            float keep = 1 - GuardianSkills.standardCut(5) / 100f;
            helper.assertTrue(Math.abs(cut - plain * keep) < 0.05f, "every blow lands lighter by it: " + cut + " of " + plain);
            helper.runAfterDelay(20, () -> {
                float now = SystemAPI.get(p).exhaustion();
                helper.assertTrue(Math.abs(tired - now - GuardianSkills.STANDARD_RELIEF) < 1e-3, "a second by it eases fatigue: " + tired + " -> " + now);
                helper.succeed();
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void millstonesRollOverWhatIsCloseAndGrindWhatIsShot(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianSkills.MILLSTONES);
        Zombie close = zombie(helper, new BlockPos(1, 2, 3), 400), far = zombie(helper, new BlockPos(5, 2, 5), 400);
        Tally a = tally(helper, close, p), b = tally(helper, far, p);
        // an arrow in the air where the second stone passes a quarter of a lap in (it went round from behind the guardian)
        Arrow shot = new Arrow(EntityType.ARROW, helper.getLevel());
        Vec3 in = helper.absoluteVec(new Vec3(4, 2.9, 1.5));
        shot.moveTo(in.x, in.y, in.z);
        shot.setNoGravity(true);
        shot.setDeltaMovement(Vec3.ZERO);
        helper.getLevel().addFreshEntity(shot);
        double was = helper.relativeVec(close.position()).z;
        helper.assertTrue(SkillAPI.cast(p, GuardianSkills.MILLSTONES), "the stones roll");
        helper.runAfterDelay(GuardianSkills.MILL_LAP / 2, () -> {
            helper.assertTrue(a.blows >= 1 && b.blows == 0, "they rolled over what was close, and only that: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.assertTrue(helper.relativeVec(close.position()).z > was + 0.5, "and threw it back: " + helper.relativeVec(close.position()));
            helper.assertTrue(shot.isRemoved(), "the arrow was ground to nothing");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void stalwartSteadiesTheGuardianOnceASecond(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianSkills.STALWART);
        Zombie z = zombie(helper, new BlockPos(4, 2, 1), 400);
        SystemAPI.addExhaustion(p, 50);
        float tired = SystemAPI.get(p).exhaustion();
        float relief = GuardianSkills.stalwartRelief(5);
        incoming(p, p.damageSources().mobAttack(z), 2);
        float once = SystemAPI.get(p).exhaustion();
        helper.assertTrue(Math.abs(tired - once - relief) < 1e-3, "a blow steadies the guardian: " + tired + " -> " + once);
        incoming(p, p.damageSources().mobAttack(z), 2);
        helper.assertTrue(SystemAPI.get(p).exhaustion() == once, "at most once a second");
        helper.runAfterDelay(21, () -> {
            incoming(p, p.damageSources().mobAttack(z), 2);
            float again = SystemAPI.get(p).exhaustion();
            helper.assertTrue(Math.abs(once - again - relief) < 1e-3, "a second on, again: " + once + " -> " + again);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void ironAnchorComesDownAndMoorsTheMonsterToIt(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianSkills.IRON_ANCHOR);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400), beside = zombie(helper, new BlockPos(2, 2, 5), 400);
        Tally a = tally(helper, z, p), b = tally(helper, beside, p);
        face(p, z.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, GuardianSkills.IRON_ANCHOR), "the anchor is flung");
        helper.runAfterDelay(GuardianSkills.ANCHOR_FLIGHT + 1, () -> {
            helper.assertTrue(a.blows == 1 && b.blows == 1, "it came down on both: " + a.blows + ", " + b.blows
                    + " (and " + a.others + ", " + b.others + " from elsewhere)");
            helper.assertTrue(GuardianSkills.moored(z) && !GuardianSkills.moored(beside), "the one in the sights is moored to it");
            Vec3 at = GuardianSkills.mooredTo(z);
            helper.assertTrue(z.position().distanceTo(at) < 2.5, "it came down at its feet: " + z.position().distanceTo(at));
            // dragged off past its chain's reach, it is hauled back
            Vec3 off = helper.absoluteVec(new Vec3(5.5, 2, 4.5));
            z.teleportTo(off.x, off.y, off.z);
            helper.runAfterDelay(12, () -> {
                double flat = Math.sqrt((z.getX() - at.x) * (z.getX() - at.x) + (z.getZ() - at.z) * (z.getZ() - at.z));
                helper.assertTrue(flat <= GuardianSkills.MOOR_REACH + 0.3, "hauled back within reach of the anchor: " + flat);
                helper.succeed();
            });
        });
    }

    // ================================================================ one more for each subclass

    @GameTest(template = ARENA, batch = BATCH)
    public static void bloodMailBurstsIntoWhatIsCloseOnceItsPlatesBreak(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, WarriorPath.BLOOD_MAIL);
        Zombie close = zombie(helper, new BlockPos(3, 2, 1), 400), far = zombie(helper, new BlockPos(5, 2, 5), 400);
        Tally a = tally(helper, close, p), b = tally(helper, far, p);
        float health = p.getHealth();
        helper.assertTrue(SkillAPI.cast(p, WarriorPath.BLOOD_MAIL), "the mail hardens");
        helper.assertTrue(Math.abs(p.getHealth() - health * 0.9f) < 0.01f, "a tenth of their health went into it: " + health + " -> " + p.getHealth());
        helper.assertTrue(p.getAbsorptionAmount() > 0, "and it guards them");
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(a.blows == 0, "no burst while the plates hold: " + a.blows);
            // blows broke the plates
            p.setAbsorptionAmount(0);
            helper.runAfterDelay(2, () -> {
                helper.assertTrue(a.blows == 1 && b.blows == 0, "they burst into what was close, and only that: " + a.blows + ", " + b.blows
                        + " (and " + a.others + ", " + b.others + " from elsewhere)");
                helper.succeed();
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void circleOfSwordsThrowsItBackInAndFliesIntoItAtTheEnd(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, WarriorPath.CIRCLE_OF_SWORDS);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400);
        Tally t = tally(helper, z, p);
        face(p, z.getEyePosition());
        Vec3 centre = z.position();
        helper.assertTrue(SkillAPI.cast(p, WarriorPath.CIRCLE_OF_SWORDS), "the swords come down");
        int end = WarriorPath.CIRCLE_DROP + WarriorPath.circleTicks(5);
        helper.runAfterDelay(WarriorPath.CIRCLE_DROP + 2, () -> {
            helper.assertTrue(t.blows == 0, "standing inside the ring is no harm: " + t.blows);
            // it makes for the way out, past the swords
            z.teleportTo(centre.x + WarriorPath.CIRCLE_RADIUS, centre.y, centre.z);
            helper.runAfterDelay(8, () -> {
                double d = Math.hypot(z.getX() - centre.x, z.getZ() - centre.z);
                helper.assertTrue(t.blows == 1, "it was cut once at the ring: " + t.blows + " (and " + t.others + " from elsewhere)");
                helper.assertTrue(d < WarriorPath.CIRCLE_RADIUS - 0.5, "and thrown back in: " + d);
            });
        });
        helper.runAfterDelay(end + WarriorPath.CIRCLE_TEAR + WarriorPath.CIRCLE_SWORDS * WarriorPath.CIRCLE_GAP + 2, () -> {
            helper.assertTrue(t.blows == 1 + WarriorPath.CIRCLE_SWORDS, "then every sword flew into it: " + t.blows
                    + " (and " + t.others + " from elsewhere)");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH)
    public static void chainGangSharesEachBlowWithTheOtherInIrons(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.ASSASSIN, AssassinPath.CHAIN_GANG);
        Zombie a = zombie(helper, new BlockPos(1, 2, 4), 400), b = zombie(helper, new BlockPos(4, 2, 5), 400);
        face(p, a.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, AssassinPath.CHAIN_GANG), "the irons close");
        helper.assertTrue(AssassinPath.chainedTo(a) == b && AssassinPath.chainedTo(b) == a, "the one in the sights is chained to the one nearest it");
        helper.assertTrue(a.getHealth() < 400 && b.getHealth() < 400, "both were struck as the irons closed");
        // another hunter's blow on one: the other takes a share of it, from that hunter, and nothing comes back
        ServerPlayer other = hunter(helper);
        Zombie plain = zombie(helper, new BlockPos(5, 2, 1), 400);
        plain.hurt(other.damageSources().playerAttack(other), 20);
        float alone = 400 - plain.getHealth();
        float aWas = a.getHealth(), bWas = b.getHealth();
        a.invulnerableTime = 0;
        a.hurt(other.damageSources().playerAttack(other), 20);
        float dealt = aWas - a.getHealth(), shared = bWas - b.getHealth();
        helper.assertTrue(Math.abs(dealt - alone) < 0.05f, "the blow itself is as it was: " + dealt + " vs " + alone);
        float share = AssassinPath.gangShare(5) / 100f;
        helper.assertTrue(Math.abs(shared - dealt * share) < 0.05f * dealt, "the other took its share: " + shared + " of " + dealt);
        helper.assertTrue(b.getLastDamageSource() != null && b.getLastDamageSource().getEntity() == other, "from the same hand");
        // pulled too far apart, they are dragged back together, and the chain jerks at both
        Tally ta = tally(helper, a, p), tb = tally(helper, b, p);
        Vec3 off = helper.absoluteVec(new Vec3(5.5, 2, 1.5));
        b.teleportTo(off.x, off.y, off.z);
        float apart = a.distanceTo(b);
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(a.distanceTo(b) < apart - 0.5, "dragged back together: " + a.distanceTo(b) + " from " + apart);
            helper.assertTrue(ta.blows == 1 && tb.blows == 1, "the chain jerked at both once: " + ta.blows + ", " + tb.blows
                    + " (and " + ta.others + ", " + tb.others + " from elsewhere)");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void orreryFlingsEachPlanetAtAFoeTheLastTwoMissed(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.MAGE, MagePath.ORRERY);
        // nearest first: b, then a, then c; each in plain sight of the archon, clear of the crystal
        Zombie a = zombie(helper, new BlockPos(1, 2, 4), 1000), b = zombie(helper, new BlockPos(3, 2, 1), 1000), c = zombie(helper, new BlockPos(5, 2, 3), 1000);
        Tally ta = tally(helper, a, p), tb = tally(helper, b, p), tc = tally(helper, c, p);
        helper.assertTrue(SkillAPI.cast(p, MagePath.ORRERY), "the rings open");
        int third = MagePath.ORRERY_FIRST + 2 * MagePath.ORRERY_GAP + MagePath.ORRERY_FLIGHT;
        helper.runAfterDelay(third + 1, () -> {
            helper.assertTrue(ta.blows == 1 && tb.blows == 1 && tc.blows == 1, "three planets, one at each, not three at the nearest: "
                    + ta.blows + ", " + tb.blows + ", " + tc.blows + " (and " + ta.others + ", " + tb.others + ", " + tc.others + " from elsewhere)");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 300)
    public static void hourglassGivesBackAShareOfWhatWasTakenWhileItRan(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerPath.HOURGLASS);
        Zombie z = zombie(helper, new BlockPos(4, 2, 1), 400);
        // what a heal of 10 sized for today's health pools really gives this hunter
        p.setHealth(1);
        Balance.healRaw(p, 10);
        float received = (p.getHealth() - 1) / 10;
        // a stand-in hunter is in nobody's sights: the oracle turns it over themselves. First with no blows taken
        p.setHealth(1);
        helper.assertTrue(SkillAPI.cast(p, HealerPath.HOURGLASS), "the glass is turned");
        helper.runAfterDelay(HealerPath.HOURGLASS_TICKS - 1, () -> {
            helper.assertTrue(p.getHealth() == 1, "nothing comes back while the sand runs: " + p.getHealth());
            helper.runAfterDelay(2, () -> {
                float plain = p.getHealth() - 1;
                helper.assertTrue(plain > 0, "it heals when it runs out");
                // then again, with a blow taken while it runs
                p.setHealth(1);
                SkillAPI.resetCooldowns(p);
                helper.assertTrue(SkillAPI.cast(p, HealerPath.HOURGLASS), "turned again");
                NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p, new DamageContainer(p.damageSources().mobAttack(z), 6)));
                helper.runAfterDelay(HealerPath.HOURGLASS_TICKS + 1, () -> {
                    float back = p.getHealth() - 1 - plain, share = HealerPath.hourglassShare(5) / 100f;
                    helper.assertTrue(p.getHealth() < p.getMaxHealth(), "short of full health, so nothing was cut off");
                    helper.assertTrue(Math.abs(back - 6 * share * received) < 0.05f, "a share of the blow came back: " + back + " of 6, "
                            + received + " to a point healed");
                    helper.succeed();
                });
            });
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void bloodPuppetTurnsItOnItsKinAndItsBlowsOnHuntersNeverLand(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerPath.BLOOD_PUPPET);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 400), kin = zombie(helper, new BlockPos(4, 2, 5), 400);
        Tally t = tally(helper, z, p);
        face(p, z.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, HealerPath.BLOOD_PUPPET), "the threads seize it");
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(z.getTarget() == kin, "it turns on its own kind: " + z.getTarget());
            helper.assertTrue(incoming(p, p.damageSources().mobAttack(z), 20) == 0, "its blows on the hunter never land");
            helper.assertTrue(incoming(p, p.damageSources().mobAttack(kin), 20) > 0, "the other's do");
        });
        helper.runAfterDelay(22, () -> helper.assertTrue(z.getTarget() == kin, "bleeding does not turn it on the hunter: " + z.getTarget()));
        helper.runAfterDelay(HealerPath.PUPPET_TICKS + 2, () -> {
            // bitten in, bled each second, and snapped
            helper.assertTrue(t.blows == 2 + (HealerPath.PUPPET_TICKS - 1) / 20, "the threads bled it and snapped: " + t.blows
                    + " (and " + t.others + " from elsewhere)");
            // the fight it was put in may go on, but its blows on hunters land again
            helper.assertTrue(incoming(p, p.damageSources().mobAttack(z), 20) > 0, "its blows land again once the threads snap");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void refractionBurnsFoesAndMendsHuntersEachTimeABeamCrossesThem(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.HEALER, HealerPath.REFRACTION);
        Zombie z = zombie(helper, new BlockPos(5, 2, 4), 1000);
        Tally t = tally(helper, z, p);
        // the prism hangs over (2, 4), clear of the crystal: the healer and the zombie stand off it, away from where a
        // beam's sweep in one tick starts or stops
        face(p, helper.absoluteVec(new Vec3(2, 2, 4)));
        int[] mends = {0};
        p.setHealth(1);
        helper.onEachTick(() -> {
            if (p.getHealth() > 1.001f) mends[0]++;
            p.setHealth(1);
        });
        helper.assertTrue(SkillAPI.cast(p, HealerPath.REFRACTION), "the prism is hung");
        int turns = (int) Math.round(HealerPath.PRISM_TICKS * HealerPath.PRISM_TURN / (2 * Math.PI));
        helper.runAfterDelay(HealerPath.PRISM_TICKS + 3, () -> {
            int crossings = HealerPath.PRISM_BEAMS * turns;
            helper.assertTrue(t.blows == crossings, "each beam burned it once a turn: " + t.blows + " of " + crossings
                    + " (and " + t.others + " from elsewhere)");
            helper.assertTrue(mends[0] == crossings, "and mended the healer once a turn: " + mends[0] + " of " + crossings);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void pilloryHoldsItAndEveryBlowOnItLandsHarderTillTheStocksBurst(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianPath.PILLORY);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 1000), plain = zombie(helper, new BlockPos(5, 2, 1), 1000);
        Tally t = tally(helper, z, p);
        // another hunter's plain blow, to compare with
        ServerPlayer other = hunter(helper);
        plain.hurt(other.damageSources().playerAttack(other), 20);
        float alone = 1000 - plain.getHealth();
        face(p, z.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, GuardianPath.PILLORY), "the stocks come down");
        float bonus = GuardianPath.pilloryBonus(5) / 100f;
        helper.runAfterDelay(GuardianPath.PILLORY_DROP + 2, () -> {
            helper.assertTrue(t.blows == 1, "they struck it as they locked: " + t.blows + " (and " + t.others + " from elsewhere)");
            float was = z.getHealth();
            z.invulnerableTime = 0;
            z.hurt(other.damageSources().playerAttack(other), 20);
            float dealt = was - z.getHealth();
            helper.assertTrue(Math.abs(dealt - alone * (1 + bonus)) < 0.05f * alone, "every blow on it lands harder: " + dealt + " vs " + alone);
        });
        helper.runAfterDelay(GuardianPath.PILLORY_DROP + GuardianPath.PILLORY_HOLD + 2, () -> {
            helper.assertTrue(t.blows == 2, "and the stocks burst at the end: " + t.blows + " (and " + t.others + " from elsewhere)");
            float was = z.getHealth();
            z.invulnerableTime = 0;
            z.hurt(other.damageSources().playerAttack(other), 20);
            helper.assertTrue(Math.abs(was - z.getHealth() - alone) < 0.05f * alone, "out of them, blows land as before: " + (was - z.getHealth()));
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void portcullisStopsWhatIsShotAndTurnsBackWhatWalksTillABossBreaksIt(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianPath.PORTCULLIS);
        // the gate comes down on the one in the sentinel's sights, four blocks ahead, across the arena
        Zombie under = zombie(helper, new BlockPos(1, 2, 5), 1000);
        Tally t = tally(helper, under, p);
        face(p, under.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, GuardianPath.PORTCULLIS), "the gate comes down");
        Arrow[] shots = new Arrow[2];
        Zombie[] walker = new Zombie[1];
        int down = GuardianPath.GATE_DROP;
        helper.runAfterDelay(down + 2, () -> {
            helper.assertTrue(t.blows == 1, "it struck what it came down on: " + t.blows + " (and " + t.others + " from elsewhere)");
            shots[0] = arrowAt(helper, new Vec3(4.5, 3, 5.6));
        });
        helper.runAfterDelay(down + 4, () -> {
            helper.assertTrue(shots[0].isRemoved(), "nothing shot gets through it");
            walker[0] = zombie(helper, new BlockPos(4, 2, 5), 400);
        });
        helper.runAfterDelay(down + 8, () -> {
            helper.assertTrue(helper.relativeVec(walker[0].position()).z > 5.8, "what walks into it is turned back: " + helper.relativeVec(walker[0].position()));
            walker[0].discard();
            Zombie elite = zombie(helper, new BlockPos(3, 2, 5), 1000);
            new EnemyTraits(Affinity.NONE, Variant.ELITE, 0).save(elite);
        });
        helper.runAfterDelay(down + 12, () -> shots[1] = arrowAt(helper, new Vec3(4.5, 3, 5.6)));
        helper.runAfterDelay(down + 15, () -> {
            helper.assertTrue(!shots[1].isRemoved(), "an elite crashed through it, and it is down");
            helper.succeed();
        });
    }

    /** An arrow hanging still in the air at a spot in the arena, shot by no one. */
    private static Arrow arrowAt(GameTestHelper helper, Vec3 spot) {
        Arrow shot = new Arrow(EntityType.ARROW, helper.getLevel());
        Vec3 at = helper.absoluteVec(spot);
        shot.moveTo(at.x, at.y, at.z);
        shot.setNoGravity(true);
        shot.setDeltaMovement(Vec3.ZERO);
        helper.getLevel().addFreshEntity(shot);
        return shot;
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 250)
    public static void runeSealsSoftenTheSealedFoesBlowsTillTheyBurnAway(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianPath.RUNE_SEALS);
        Zombie z = zombie(helper, new BlockPos(1, 2, 4), 1000);
        Tally t = tally(helper, z, p);
        face(p, z.getEyePosition());
        float blow = incoming(p, p.damageSources().mobAttack(z), 20), spell = incoming(p, p.damageSources().indirectMagic(z, z), 20);
        helper.assertTrue(SkillAPI.cast(p, GuardianPath.RUNE_SEALS), "the seals fly");
        int burns = GuardianPath.SEAL_FLIGHT + GuardianPath.SEAL_TICKS;
        helper.runAfterDelay(GuardianPath.SEAL_FLIGHT + 2, () -> {
            helper.assertTrue(t.blows == 1 && GuardianPath.sealed(z, helper.getLevel().getGameTime()), "it was struck and sealed: " + t.blows);
            float sealedBlow = incoming(p, p.damageSources().mobAttack(z), 20);
            float sealedSpell = incoming(p, p.damageSources().indirectMagic(z, z), 20);
            helper.assertTrue(Math.abs(sealedBlow - blow * (1 - GuardianPath.SEAL_BLOW_CUT)) < 0.05f, "its blows hurt less: " + sealedBlow + " of " + blow);
            helper.assertTrue(Math.abs(sealedSpell - spell * (1 - GuardianPath.SEAL_SPELL_CUT)) < 0.05f, "its spells far less: " + sealedSpell + " of " + spell);
        });
        float[] mana = new float[1];
        helper.runAfterDelay(burns - 2, () -> {
            SystemAPI.consumeMana(p, SystemAPI.get(p).mana());
            mana[0] = SystemAPI.get(p).mana();
        });
        helper.runAfterDelay(burns + 2, () -> {
            helper.assertTrue(t.blows == 2, "it burned away in a burst: " + t.blows + " (and " + t.others + " from elsewhere)");
            helper.assertTrue(SystemAPI.get(p).mana() >= mana[0] + GuardianPath.SEAL_MANA - 0.01f, "and gave the warden mana back: "
                    + mana[0] + " to " + SystemAPI.get(p).mana());
            float after = incoming(p, p.damageSources().mobAttack(z), 20);
            helper.assertTrue(Math.abs(after - blow) < 0.05f, "its blows land as before: " + after + " vs " + blow);
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 300)
    public static void grievanceFallsOnWhoeverHurtHuntersMostAndTheHarderForIt(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.GUARDIAN, GuardianPath.GRIEVANCE);
        // the one in the knight's sights, and the one that has been hurting hunters, well apart
        Zombie sighted = zombie(helper, new BlockPos(1, 2, 4), 1000), offender = zombie(helper, new BlockPos(4, 2, 1), 1000);
        Tally ts = tally(helper, sighted, p), to = tally(helper, offender, p);
        float much = 30, little = 10;
        NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p, new DamageContainer(p.damageSources().mobAttack(offender), much)));
        face(p, sighted.getEyePosition());
        helper.assertTrue(SkillAPI.cast(p, GuardianPath.GRIEVANCE), "the sword is hung");
        int falls = GuardianPath.GRIEF_HANG + GuardianPath.GRIEF_FALL + 2;
        float[] first = new float[1];
        helper.runAfterDelay(falls, () -> {
            helper.assertTrue(to.blows == 1 && ts.blows == 0, "it fell on the one that hurt hunters, not the one in sight: " + to.blows + ", " + ts.blows
                    + " (and " + to.others + ", " + ts.others + " from elsewhere)");
            first[0] = to.taken;
            // its debt was paid: hurting hunters again, less, it has the sword hung over it again, and less comes down
            NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(p, new DamageContainer(p.damageSources().mobAttack(offender), little)));
            SkillAPI.resetCooldowns(p);
            SystemAPI.addExhaustion(p, -100);
            helper.assertTrue(SkillAPI.cast(p, GuardianPath.GRIEVANCE), "hung again");
        });
        helper.runAfterDelay(2 * falls, () -> {
            helper.assertTrue(to.blows == 2 && ts.blows == 0, "the second fell on it too: " + to.blows + ", " + ts.blows);
            float second = to.taken - first[0], more = first[0] - second;
            // the share of what it dealt lands as it was dealt, less what its armour keeps
            float share = (much - little) * GuardianPath.GRIEF_SHARE;
            helper.assertTrue(more > share * 0.75f && more < share * 1.05f, "what it owed came down with the sword: " + more + " more of "
                    + share + " (" + first[0] + " vs " + second + ")");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void sentryCrossbowShootsWhatItsHunterStruckLastElseTheNearest(GameTestHelper helper) {
        ServerPlayer p = hunter(helper, PlayerClass.RANGER, RangerPath.SENTRY_CROSSBOW);
        // facing the far side, the crossbow stands at the hunter's right (the west wall): this one is nearer to it
        Zombie near = zombie(helper, new BlockPos(2, 2, 3), 1000), marked = zombie(helper, new BlockPos(1, 2, 5), 1000);
        Tally tn = tally(helper, near, p), tm = tally(helper, marked, p);
        face(p, helper.absoluteVec(new Vec3(1.5, 3.2, 6)));
        p.setLastHurtMob(marked);
        helper.assertTrue(SkillAPI.cast(p, RangerPath.SENTRY_CROSSBOW), "the crossbow is set down");
        helper.runAfterDelay(RangerPath.SENTRY_SETUP + 4, () -> {
            helper.assertTrue(tm.blows == 1 && tn.blows == 0, "the first bolt went into the one the hunter struck last: " + tm.blows + ", " + tn.blows
                    + " (and " + tm.others + ", " + tn.others + " from elsewhere)");
            p.setLastHurtMob(null);
        });
        helper.runAfterDelay(RangerPath.SENTRY_SETUP + RangerPath.SENTRY_GAP + 4, () -> {
            helper.assertTrue(tm.blows == 1 && tn.blows == 1, "with nothing struck, the next went into the nearest: " + tm.blows + ", " + tn.blows);
            // its hunter leaves, and the crossbow stops: it would shoot into the arenas round this one
            p.discard();
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, batch = BATCH, timeoutTicks = 200)
    public static void pendulumStrikesAsItsLogSwingsThroughTheMiddle(GameTestHelper helper) {
        // the log the hunters see is through the middle each time the trap strikes, going the way it throws what it hits
        int period = RangerPath.PENDULUM_PERIOD;
        for (int k = 0; period / 4 + k * period / 2 < RangerPath.PENDULUM_TICKS; k++) {
            float at = RangerPath.PENDULUM_SETUP + period / 4f + k * period / 2f;
            float before = RangerPath.pendulumAngle(at - 1), after = RangerPath.pendulumAngle(at + 1);
            helper.assertTrue(Math.abs(RangerPath.pendulumAngle(at)) < 1.0e-3f, "sweep " + k + " is through the middle: " + RangerPath.pendulumAngle(at));
            helper.assertTrue(k % 2 == 0 ? after < before : after > before, "sweep " + k + " goes " + (k % 2 == 0 ? "left" : "right"));
        }
        ServerPlayer p = hunter(helper, PlayerClass.RANGER, RangerPath.PENDULUM);
        Zombie z = zombie(helper, new BlockPos(1, 2, 5), 1000);
        Tally t = tally(helper, z, p);
        face(p, z.getEyePosition());
        double x = z.getX();
        helper.assertTrue(SkillAPI.cast(p, RangerPath.PENDULUM), "the frame is rigged");
        int first = RangerPath.PENDULUM_SETUP + period / 4;
        helper.runAfterDelay(first - 2, () -> helper.assertTrue(t.blows == 0, "nothing before the log comes through: " + t.blows));
        helper.runAfterDelay(first + 5, () -> {
            helper.assertTrue(t.blows == 1, "struck as the log came through: " + t.blows + " (and " + t.others + " from elsewhere)");
            // facing the far side, the trapper's left is east: the log first swings that way, and throws it with it
            helper.assertTrue(z.getX() > x + 0.5, "thrown the way the log went: " + (z.getX() - x));
            // its trapper leaves, and the log stops: the next test here must not be swept
            p.discard();
            helper.succeed();
        });
    }
}
