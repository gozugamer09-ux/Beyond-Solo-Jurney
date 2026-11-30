package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.gate.BossKind;
import com.beyondsolo.gate.GateBossEntity;
import com.beyondsolo.job.JobAPI;
import com.beyondsolo.job.Subclass;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.registry.ModEntities;
import com.beyondsolo.shadow.ShadowArt;
import com.beyondsolo.shadow.ShadowData;
import com.beyondsolo.shadow.ShadowEntity;
import com.beyondsolo.shadow.ShadowForm;
import com.beyondsolo.shadow.ShadowRank;
import com.beyondsolo.shadow.ShadowRecord;
import com.beyondsolo.shadow.ShadowService;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import software.bernie.geckolib.animatable.GeoEntity;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Boss shadows' signature moves ({@link ShadowArt}): every boss keeps one of its own, its body has the animation for
 * it, each lands on the foe it fights and never on a bystander, the record keeps it, and the warchief's war cry drives
 * the army on. Run with {@code ./gradlew runGameTestServer}.
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ShadowArtGameTests {
    private static final String ARENA = "evaluation_zone";

    /** Our bosses that aren't gate bosses (by entity id), and the move each keeps. */
    private static final Map<String, ShadowArt> OURS = Map.ofEntries(
            Map.entry("titan", ShadowArt.MOLTEN_STOMP), Map.entry("behemoth", ShadowArt.GORE_CHARGE),
            Map.entry("monarch_stillness", ShadowArt.ICE_SPEARS), Map.entry("monarch_hunger", ShadowArt.BLOOD_FRENZY),
            Map.entry("monarch_storms", ShadowArt.SKYFALL), Map.entry("ruler_verdict", ShadowArt.PILLARS),
            Map.entry("ruler_wings", ShadowArt.FEATHER_STORM), Map.entry("ruler_hand", ShadowArt.UNSEEN_GRASP),
            Map.entry("hive_queen", ShadowArt.ACID_SPIT), Map.entry("hive_king", ShadowArt.KINGS_RUSH),
            Map.entry("citadel_lord", ShadowArt.SPEAR_LANCE), Map.entry("arbiter", ShadowArt.SENTENCE));

    /** A C-rank necromancer in creative (shadows come free), army emptied. */
    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "art_raiser"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        SkillAPI.reset(p);
        JobAPI.reset(p);
        p.setGameMode(GameType.CREATIVE);
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, PlayerRank.C, Subclass.NECROMANCER.base());
        JobAPI.changeJob(p, Subclass.NECROMANCER);
        ShadowService.reset(p);
        return p;
    }

    /** Plays {@code anim} on the creature's "attack" controller, as a shadow's body would: false if it has none. */
    private static boolean plays(Entity creature, String anim) {
        if (!(creature instanceof GeoEntity geo)) return false;
        var attack = geo.getAnimatableInstanceCache().getManagerForId(creature.getId()).getAnimationControllers().get("attack");
        return attack != null && attack.tryTriggerAnimation(anim);
    }

    private static void claim(GameTestHelper helper, Map<ShadowArt, String> whose, ShadowArt art, String boss) {
        helper.assertTrue(art != ShadowArt.DREAD_SLAM, boss + " keeps a move of its own, not the Dread Slam");
        String other = whose.put(art, boss);
        helper.assertTrue(other == null, boss + " and " + other + " both keep " + art.id);
    }

    /**
     * Each boss of ours, the world's threats and the vanilla bosses keeps its own move (two bosses never share one), the
     * move is the one its body has an animation for, and every move but the Dread Slam belongs to some boss. Another
     * mod's boss brings its weight down round it.
     */
    @GameTest(template = ARENA)
    public static void everyBossKeepsAMoveOfItsOwn(GameTestHelper helper) {
        Map<ShadowArt, String> whose = new EnumMap<>(ShadowArt.class);
        for (BossKind kind : BossKind.values()) {
            GateBossEntity boss = ModEntities.GATE_BOSS.get().create(helper.getLevel());
            helper.assertTrue(boss != null, "a gate boss can be made");
            try {
                boss.configure(PlayerRank.C, kind, false);
                ShadowArt art = ShadowArt.of(EntityType.getKey(boss.getType()), ShadowForm.of(boss));
                helper.assertTrue(art == ShadowArt.ofGateBoss(kind), "a " + kind.id + "'s shadow keeps its kind's move, from the look it kept: " + art.id);
                claim(helper, whose, art, kind.id);
                helper.assertTrue(art.anim != null && plays(boss, kind.id + ":" + art.anim), "the " + kind.id + " has an animation for " + art.id + ": " + art.anim);
            } finally {
                boss.discard();
            }
        }
        for (Map.Entry<String, ShadowArt> e : OURS.entrySet()) {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(BeyondSolo.MOD_ID, e.getKey());
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
            helper.assertTrue(type != null, id + " is a creature");
            ShadowArt art = ShadowArt.of(id, null);
            helper.assertTrue(art == e.getValue(), id + " keeps " + e.getValue().id + ", not " + art.id);
            claim(helper, whose, art, e.getKey());
            Entity creature = type.create(helper.getLevel());
            try {
                helper.assertTrue(art.anim != null && plays(creature, art.anim), id + " has an animation for " + art.id + ": " + art.anim);
            } finally {
                if (creature != null) creature.discard();
            }
        }
        // the Arbiter the throne raises is the same Arbiter
        helper.assertTrue(ShadowArt.of(ResourceLocation.fromNamespaceAndPath(BeyondSolo.MOD_ID, "throne_arbiter"), null) == ShadowArt.SENTENCE,
                "the throne's Arbiter keeps the Sentence");
        claim(helper, whose, ShadowArt.of(EntityType.getKey(EntityType.WITHER), null), "the wither");
        claim(helper, whose, ShadowArt.of(EntityType.getKey(EntityType.WARDEN), null), "the warden");
        claim(helper, whose, ShadowArt.of(EntityType.getKey(EntityType.ELDER_GUARDIAN), null), "the elder guardian");
        claim(helper, whose, ShadowArt.of(EntityType.getKey(EntityType.ENDER_DRAGON), null), "the dragon");
        for (ShadowArt a : ShadowArt.values()) {
            helper.assertTrue(a == ShadowArt.DREAD_SLAM || whose.containsKey(a), a.id + " belongs to a boss");
        }
        helper.assertTrue(ShadowArt.of(ResourceLocation.fromNamespaceAndPath("another_mod", "great_beast"), null) == ShadowArt.DREAD_SLAM,
                "another mod's boss brings its weight down round it");
        helper.succeed();
    }

    /**
     * The record keeps its move: saved by id with the army and sent to its master without the look, given by hand and
     * taken back; an old record works it out once from its kind and look (a gate boss without a look is the brute).
     */
    @GameTest(template = ARENA)
    public static void aBossShadowKeepsItsMove(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ShadowRecord serpent = ShadowService.giveGateBoss(p, BossKind.SERPENT, PlayerRank.D, null);
        ShadowRecord warden = ShadowService.give(p, EntityType.WARDEN, ShadowRank.CAPTAIN, true);
        ShadowRecord zombie = ShadowService.give(p, EntityType.ZOMBIE, null, false);
        helper.assertTrue(serpent.boss() && serpent.art() == ShadowArt.VENOM_LUNGE, "a serpent's shadow lunges: " + serpent.art().id);
        helper.assertTrue(warden.art() == ShadowArt.SONIC_BOOM, "a warden's shadow keeps its sonic boom: " + warden.art().id);
        helper.assertFalse(zombie.save(false).contains("art"), "a shadow that was no boss keeps no move");

        ShadowService.setArt(p, warden, ShadowArt.SKYFALL);
        helper.assertTrue(warden.art() == ShadowArt.SKYFALL, "a move given by hand");
        ShadowData copy = new ShadowData();
        copy.deserializeNBT(helper.getLevel().registryAccess(), ShadowService.army(p).serializeNBT(helper.getLevel().registryAccess()));
        helper.assertTrue(copy.get(serpent.id()).art() == ShadowArt.VENOM_LUNGE && copy.get(warden.id()).art() == ShadowArt.SKYFALL,
                "the moves survive a save");
        // what its master's client is sent: no look, the move all the same
        ShadowRecord sent = ShadowRecord.load(serpent.save(false));
        helper.assertTrue(sent.art() == ShadowArt.VENOM_LUNGE, "the client knows the move without the look: " + sent.art().id);
        ShadowService.setArt(p, warden, null);
        helper.assertTrue(warden.art() == ShadowArt.SONIC_BOOM, "own takes back its boss's move");

        // raised before moves were kept: worked out from the look, or the brute's without one
        CompoundTag old = serpent.save(true);
        old.remove("art");
        helper.assertTrue(ShadowRecord.load(old).art() == ShadowArt.VENOM_LUNGE, "an old serpent's shadow lunges, from its look");
        old.remove("form");
        helper.assertTrue(ShadowRecord.load(old).art() == ShadowArt.QUAKE_SLAM, "an old gate boss's shadow with no look is the brute's");
        CompoundTag army = ShadowService.army(p).serializeNBT(helper.getLevel().registryAccess());
        ListTag list = army.getList("shadows", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) list.getCompound(i).remove("art");
        ShadowData older = new ShadowData();
        older.deserializeNBT(helper.getLevel().registryAccess(), army);
        helper.assertTrue(older.get(warden.id()).art() == ShadowArt.SONIC_BOOM, "an old warden's shadow keeps its sonic boom");
        ShadowService.reset(p);
        helper.succeed();
    }

    /**
     * One test per move, each in a batch of its own: the moves reach up to 15 blocks and a grasp drags every foe within
     * 10, so side by side they would cross into a neighbour's arena (and pull its zombie out from under its move).
     */
    @GameTestGenerator
    public static List<TestFunction> everyMoveLandsOnItsFoe() {
        List<TestFunction> out = new ArrayList<>();
        for (ShadowArt art : ShadowArt.values()) {
            out.add(new TestFunction("beyondsolo_shadow_art_" + art.id, "shadowartgametests.move_" + art.id, BeyondSolo.MOD_ID + ":" + ARENA,
                    ShadowEntity.RISE_TICKS + art.length + 80, 0, true, helper -> moveLands(helper, art)));
        }
        return out;
    }

    /** A zombie that stands still and can't dodge, out of the sun, with health to spare. */
    private static Zombie foe(GameTestHelper helper, BlockPos at) {
        Zombie z = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, at);
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(2000);
        z.setHealth(2000);
        z.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        BalanceLab.steady(z);
        // a full run is shorter than the test world's first day: bare-headed it would burn in the sun
        z.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));
        return z;
    }

    private static ShadowEntity standOut(GameTestHelper helper, ServerPlayer p, ShadowRecord r, BlockPos at) {
        UUID eid = ShadowService.army(p).entityOf(r.id());
        Entity e = eid == null ? null : helper.getLevel().getEntity(eid);
        helper.assertTrue(e instanceof ShadowEntity, r.displayName().getString() + " stands in the world");
        ShadowEntity s = (ShadowEntity) e;
        BlockPos abs = helper.absolutePos(at);
        s.moveTo(abs.getX() + 0.5, abs.getY(), abs.getZ() + 0.5, 0, 0);
        s.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        return s;
    }

    /** What touched a creature, for a failure: its health and the last blow that landed, and from whom. */
    private static String touched(LivingEntity e) {
        StringBuilder b = new StringBuilder(" (health ").append(e.getHealth());
        var last = e.getLastDamageSource();
        if (last != null) {
            b.append(", last hit: ").append(last.getMsgId());
            if (last.getEntity() != null) b.append(" by ").append(last.getEntity().getName().getString());
        }
        return b.append(")").toString();
    }

    /**
     * The move, started on a zombie three blocks ahead of the boss shadow with a pig standing one block beside it: it
     * lands on the zombie (one of its own blows), the pig is never touched, and then it cools. Along the arena's east
     * side, clear of the crystal's column in the middle (structure 3,1,3).
     */
    static void moveLands(GameTestHelper helper, ShadowArt art) {
        ServerPlayer p = player(helper);
        ShadowRecord r = ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.KNIGHT, true);
        ShadowService.setArt(p, r, art);
        Zombie z = foe(helper, new BlockPos(5, 2, 4));
        Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(4, 2, 4));
        BalanceLab.steady(pig);
        float pigHealth = pig.getHealth();
        helper.assertTrue(ShadowService.summon(p, r.id()), "the boss shadow answers");
        helper.runAfterDelay(ShadowEntity.RISE_TICKS + 4, () -> {
            ShadowEntity s = standOut(helper, p, r, new BlockPos(5, 2, 1));
            helper.assertTrue(s.art() == art, "the shadow out in the world keeps " + art.id + ": " + s.art());
            helper.assertTrue(s.artBlows() == 0, art.id + " has not gone off yet");
            s.setTarget(z);
            helper.assertTrue(s.readyArt(), art.id + " is ready");
            helper.runAfterDelay(art.length + 24, () -> {
                helper.assertTrue(s.artBlows() > 0 && z.getHealth() < 2000, art.id + " lands on the zombie it fights" + touched(z));
                helper.assertTrue(pig.isAlive() && pig.getHealth() == pigHealth && pig.getRemainingFireTicks() <= 0,
                        art.id + " spares the pig beside it" + touched(pig));
                helper.assertTrue(s.artCooldown() > 0 && s.artCooldown() <= art.cooldown, art.id + " cools once it is done: " + s.artCooldown());
                ShadowService.reset(p);
                helper.succeed();
            });
        });
    }

    /**
     * The warchief's war cry: the monsters near turn on its shadow and are slowed, and every shadow of its master's
     * near it hits harder for a while. In a batch of its own: its cry would turn and slow the monsters of other tests.
     */
    @GameTest(template = ARENA, batch = "beyondsolo_shadow_war_cry", timeoutTicks = 200)
    public static void theWarCryDrivesTheArmyOn(GameTestHelper helper) {
        ServerPlayer p = player(helper);
        ShadowRecord chief = ShadowService.giveGateBoss(p, BossKind.CHIEFTAIN, PlayerRank.D, null);
        ShadowRecord soldier = ShadowService.give(p, EntityType.ZOMBIE, ShadowRank.SOLDIER, false);
        helper.assertTrue(chief.art() == ShadowArt.WAR_CRY, "a warchief's shadow keeps its war cry");
        Zombie z = foe(helper, new BlockPos(5, 2, 4));
        helper.assertTrue(ShadowService.summon(p, chief.id()) && ShadowService.summon(p, soldier.id()), "both answer");
        helper.runAfterDelay(ShadowEntity.RISE_TICKS + 4, () -> {
            // not under one of the arena's hanging lanterns: the warchief's eyes come up level with them, and from inside
            // one it can't see the zombie (the move never starts)
            ShadowEntity c = standOut(helper, p, chief, new BlockPos(3, 2, 1));
            ShadowEntity s = standOut(helper, p, soldier, new BlockPos(1, 2, 2));
            float before = ShadowService.auraBonus(s);
            helper.assertFalse(s.rallied(), "nothing drives it on yet");
            c.setTarget(z);
            helper.assertTrue(c.readyArt(), "the war cry is ready");
            helper.runAfterDelay(ShadowArt.WAR_CRY.length + 4, () -> {
                LivingEntity after = z.getTarget();
                helper.assertTrue(after == c, "the zombie turns on the warchief's shadow (it is after "
                        + (after == null ? "nothing" : after == s ? "the soldier" : after == p ? "the hunter" : after.getType().toShortString())
                        + "; slowed " + z.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) + ", held " + com.beyondsolo.combat.Taunts.held(z, c)
                        + ", art blows " + c.artBlows() + ", art cooldown " + c.artCooldown() + ", the warchief sees it "
                        + c.hasLineOfSight(z) + ")");
                helper.assertTrue(z.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "and is slowed");
                helper.assertTrue(s.rallied() && ShadowService.auraBonus(s) >= 1.25f && ShadowService.auraBonus(s) > before,
                        "the soldier hits harder: " + before + " -> " + ShadowService.auraBonus(s));
                helper.assertTrue(c.rallied(), "the warchief's shadow too");
                ShadowService.reset(p);
                helper.succeed();
            });
        });
    }
}
