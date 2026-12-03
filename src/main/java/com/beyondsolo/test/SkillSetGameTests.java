package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ModAttributes;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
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
        SystemAPI.awaken(p, PlayerRank.C, PlayerClass.WARRIOR);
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
}
