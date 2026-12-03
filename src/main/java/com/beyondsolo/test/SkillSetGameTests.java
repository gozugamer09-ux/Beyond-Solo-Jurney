package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.combat.ModAttributes;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.skill.AssassinSkills;
import com.beyondsolo.skill.RangerSkills;
import com.beyondsolo.skill.SharedSkills;
import com.beyondsolo.skill.Skill;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.skill.SkillEvent;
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
import net.minecraft.world.entity.ai.attributes.Attributes;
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
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

/**
 * The second set of skills: the ones every class shares (knives, a grappling hook, a parry, a breather and two
 * passives) and each class's own (the warrior's, the assassin's and the ranger's so far). Run with
 * {@code ./gradlew runGameTestServer}.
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
        Zombie z = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, pos);
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        z.setHealth(health);
        steady(z);
        return z;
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
}
