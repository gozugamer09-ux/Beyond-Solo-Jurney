package com.beyondsolo.test;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.combat.CombatDamage;
import com.beyondsolo.combat.DamageElement;
import com.beyondsolo.combat.ModAttributes;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.equip.AccessoryItem;
import com.beyondsolo.equip.AccessoryRolls;
import com.beyondsolo.equip.AccessoryStats;
import com.beyondsolo.equip.GearMenu;
import com.beyondsolo.equip.Relic;
import com.beyondsolo.equip.RelicItem;
import com.beyondsolo.equip.RelicPowers;
import com.beyondsolo.equip.Worn;
import com.beyondsolo.gate.GateLoot;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.registry.ModComponents;
import com.beyondsolo.registry.ModEntities;
import com.beyondsolo.rune.Runes;
import com.beyondsolo.shadow.ShadowEntity;
import com.beyondsolo.shadow.ShadowRecord;
import com.beyondsolo.shadow.ShadowService;
import com.beyondsolo.skill.Skill;
import com.beyondsolo.skill.SkillAPI;
import com.beyondsolo.skill.Skills;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.Exhaustion;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemData;
import com.beyondsolo.tower.TowerData;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.shadowsoffire.apothic_attributes.api.ALObjects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import top.theillusivec4.curios.api.SlotContext;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The relics ({@link Relic}): each is its design in its grade with a name and a main stat of its own, worn in its
 * design's place; the powers do what their words say, inside the ceilings every guard, slip and heal shares; great
 * threats and the Citadel's lord drop them; /solo gear relic hands them out. Run with {@code ./gradlew runGameTestServer}.
 */
@GameTestHolder(BeyondSolo.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RelicGameTests {
    private static final String ARENA = "evaluation_zone";

    /** An S-rank hunter at this level, with no skills, nothing carried or worn, and no lucky crits or dodges. */
    private static ServerPlayer hunter(GameTestHelper helper, int level) {
        ServerPlayer p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "relic"));
        SystemAPI.reset(p);
        QuestEngine.reset(p);
        p.getInventory().clearContent();
        Worn.takeAll(p);
        p.removeAllEffects();
        p.setGameMode(GameType.SURVIVAL);
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.moveTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0, 0);
        QuestTestAccess.markStarted(p);
        SystemAPI.awaken(p, PlayerRank.S, PlayerClass.WARRIOR);
        if (level > 1) SystemAPI.setLevel(p, level);
        // no skill's passive in the numbers below
        SkillAPI.reset(p);
        never(p, ALObjects.Attributes.CRIT_CHANCE);
        never(p, ALObjects.Attributes.DODGE_CHANCE);
        RelicPowers.reset(p);
        p.setHealth(p.getMaxHealth());
        return p;
    }

    private static ServerPlayer hunter(GameTestHelper helper) {
        return hunter(helper, 80);
    }

    private static Zombie zombie(GameTestHelper helper, BlockPos at) {
        Zombie z = helper.spawnWithNoFreeWill(EntityType.ZOMBIE, at);
        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
        z.setHealth(400);
        never(z, ALObjects.Attributes.CRIT_CHANCE);
        never(z, ALObjects.Attributes.DODGE_CHANCE);
        return z;
    }

    private static void never(LivingEntity e, Holder<Attribute> attribute) {
        AttributeInstance inst = e.getAttribute(attribute);
        if (inst != null) {
            inst.removeModifiers();
            inst.setBaseValue(-10);
        }
    }

    /** Puts a fresh one of the relic on (it must fit). */
    private static ItemStack wear(ServerPlayer p, Relic relic) {
        ItemStack stack = relic.create(p.getRandom());
        if (!Worn.putOn(p, stack)) throw new IllegalStateException(relic + " found no free place");
        return stack;
    }

    /** What a hit of 10 comes to once every listener has had its say (0 if it never lands). */
    private static float incoming(LivingEntity target, DamageSource source) {
        LivingIncomingDamageEvent event = new LivingIncomingDamageEvent(target, new DamageContainer(source, 10f));
        NeoForge.EVENT_BUS.post(event);
        return event.isCanceled() ? 0 : event.getAmount();
    }

    /** A blow that landed, as the game reports it once dealt. */
    private static void landed(LivingEntity target, DamageSource source, float amount) {
        NeoForge.EVENT_BUS.post(new LivingDamageEvent.Post(target, new DamageContainer(source, amount)));
    }

    /** How much the same blow grows (or shrinks) with the relic on, next to it without. Takes everything off after. */
    private static float ratio(ServerPlayer p, Relic relic, Supplier<Float> blow) {
        Worn.takeAll(p);
        float bare = blow.get();
        wear(p, relic);
        float with = blow.get();
        Worn.takeAll(p);
        return bare <= 0 ? -1 : with / bare;
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.02f * Math.max(1f, Math.abs(b));
    }

    private static String key(Component c) {
        return c != null && c.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    private static void drain(ServerPlayer p) {
        SystemAPI.consumeMana(p, SystemAPI.get(p).mana());
    }

    /** One second of the hunter's life, as the game ticks it. */
    private static void second(ServerPlayer p) {
        p.tickCount = (p.tickCount / 20 + 1) * 20;
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(p));
    }

    private static boolean burning(LivingEntity e) {
        return Buildups.get(e, Statuses.BURN) > 0 || e.hasEffect(ModEffects.DEEP_BURN);
    }

    private static boolean envenomed(LivingEntity e) {
        return Buildups.get(e, Statuses.VENOM) > 0 || e.hasEffect(ModEffects.VENOM) || e.hasEffect(ModEffects.HEAVY_VENOM);
    }

    private static int run(ServerPlayer p, String command) throws CommandSyntaxException {
        return p.server.getCommands().getDispatcher().execute(command, p.createCommandSourceStack().withPermission(4).withSuppressedOutput());
    }

    /** The GEAR page's place for a design's slot: a necklace, two earrings, two rings, a bracelet, the back, the hands. */
    private static int place(String slot) {
        return switch (slot) {
            case "necklace" -> 0;
            case "earring" -> 1;
            case "ring" -> 3;
            case "bracelet" -> 5;
            case "back" -> 6;
            default -> 7;
        };
    }

    // ------------------------------------------------------------------ what they are

    @GameTest(template = ARENA)
    public static void relicsAreTheirDesignWithANameOfTheirOwn(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        RandomSource r = RandomSource.create(11);
        var lang = net.minecraft.locale.Language.getInstance();
        boolean text = lang.has("skill.beyondsolo.surge_step");
        GearMenu menu = new GearMenu(1, p.getInventory());
        for (Relic relic : Relic.values()) {
            ItemStack s = relic.create(r);
            helper.assertTrue(s.getItem() instanceof RelicItem && Relic.of(s) == relic && Relic.byId(relic.id()) == relic, relic + " is an item of its own");
            AccessoryItem item = (AccessoryItem) s.getItem();
            helper.assertTrue(item.kind() == relic.kind && s.get(ModComponents.GRADE.get()) == relic.grade, relic + " is a " + relic.grade + " " + relic.kind);
            AccessoryStats stats = AccessoryItem.stats(s);
            if (relic.kind.isArmor()) {
                helper.assertTrue(relic.main == null && stats.isEmpty() && relic.kind.armor(relic.grade) > 0, relic + " is armor, with no stat points");
            } else {
                helper.assertTrue(stats.main() == relic.main && stats.total() <= AccessoryRolls.maxPoints(relic.grade),
                        relic + " rolls its own main stat on its grade's curve: " + stats.main() + " " + stats.total());
            }
            helper.assertTrue(key(s.getHoverName()).equals(item.getDescriptionId()), relic + " goes by its own name, with no stat's affix");
            if (text) {
                helper.assertTrue(lang.has(item.getDescriptionId()) && lang.has(relic.langKey() + ".power") && lang.has(relic.langKey() + ".lore")
                        && (relic.regalia() || lang.has(relic.langKey() + ".desc")), relic + " has its name, its power and its words");
            }
            // the GEAR page takes it in its design's place and nowhere else
            int at = place(relic.kind.slot);
            helper.assertTrue(menu.getSlot(GearMenu.ACCESSORY_START + at).mayPlace(s), relic + " fits its " + relic.kind.slot + " place");
            helper.assertFalse(menu.getSlot(GearMenu.ACCESSORY_START + (at == 0 ? 6 : 0)).mayPlace(s), relic + " fits no other");
        }
        // a full set of places worn at once, each counted
        Relic[] set = {Relic.UNDAUNTED_TORC, Relic.WELLSPRING_HOOP, Relic.SERPENT_SAINT_CUFF, Relic.HEADSMAN_BAND, Relic.STORMBORN_RING,
                Relic.QUICKSILVER_BANGLE, Relic.DUSKWALKER_CLOAK, Relic.CUTTHROAT_GAUNTLETS};
        for (Relic relic : set) wear(p, relic);
        helper.assertTrue(Relic.worn(p).equals(EnumSet.copyOf(java.util.List.of(set))), "all eight count as worn: " + Relic.worn(p));
        helper.assertFalse(Worn.putOn(p, Relic.SHADOW_COURT_SIGNET.create(r)), "no third ring");
        // too low a level: worn, but its power sleeps
        ServerPlayer novice = hunter(helper, 1);
        Worn.putOn(novice, Relic.RAVENOUS_AMULET.create(r));
        helper.assertTrue(Relic.worn(novice).isEmpty() && RelicPowers.skillDamage(novice) == 1f && RelicPowers.costFactor(novice) == 1f,
                "a level 1 hunter gets nothing from a divine relic");
        helper.succeed();
    }

    // ------------------------------------------------------------------ guarding the wearer

    @GameTest(template = ARENA)
    public static void relicsGuardTheirWearer(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        Zombie z = zombie(helper, new BlockPos(1, 2, 3));
        DamageSource bite = z.damageSources().mobAttack(z);

        // Steadfast: under 30% health the torc keeps 65% of a blow, and nothing above it
        helper.assertTrue(near(ratio(p, Relic.UNDAUNTED_TORC, () -> incoming(p, bite)), 1f), "the torc takes nothing off at full health");
        p.setHealth(p.getMaxHealth() * 0.2f);
        float steadfast = ratio(p, Relic.UNDAUNTED_TORC, () -> incoming(p, bite));
        helper.assertTrue(near(steadfast, RelicPowers.STEADFAST_KEEP), "under 30% health it keeps 65%: " + steadfast);
        p.setHealth(p.getMaxHealth());

        // Quicksilver: a sprinting wearer lets about a fifth of the blows by, a still one none
        wear(p, Relic.QUICKSILVER_BANGLE);
        p.setSprinting(true);
        int slipped = 0;
        for (int i = 0; i < 400; i++) if (incoming(p, bite) == 0) slipped++;
        helper.assertTrue(slipped >= 45 && slipped <= 120, "about 80 of 400 blows slip by a sprinting wearer, got " + slipped);
        p.setSprinting(false);
        int still = 0;
        for (int i = 0; i < 100; i++) if (incoming(p, bite) == 0) still++;
        helper.assertTrue(still == 0, "none while not sprinting, got " + still);
        Worn.takeAll(p);

        // Purity: poison and wither never take hold, other effects do, and the resistances are as high as they go
        helper.assertTrue(p.addEffect(new MobEffectInstance(MobEffects.POISON, 100)), "poison takes hold of a hunter without the cuff");
        p.removeAllEffects();
        ItemStack cuff = wear(p, Relic.SERPENT_SAINT_CUFF);
        helper.assertFalse(p.addEffect(new MobEffectInstance(MobEffects.POISON, 100)), "no poison");
        helper.assertFalse(p.addEffect(new MobEffectInstance(MobEffects.WITHER, 100)), "no wither");
        helper.assertFalse(p.addEffect(new MobEffectInstance(ModEffects.VENOM, 100)), "no venom");
        helper.assertTrue(p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100)), "other effects still take hold");
        var mods = ((AccessoryItem) cuff.getItem()).getAttributeModifiers(new SlotContext("earring", p, 0, false, true), BeyondSolo.id("test"), cuff);
        helper.assertTrue(mods.get(ModAttributes.POISON_RESISTANCE).stream().anyMatch(m -> m.amount() == RelicPowers.PURITY)
                && mods.get(ModAttributes.BLOOD_RESISTANCE).stream().anyMatch(m -> m.amount() == RelicPowers.PURITY), "poison and blood resistance at the cap");
        p.removeAllEffects();
        Worn.takeAll(p);

        // Vanish: hurt under 40%, the wearer fades and what hunted them loses them until they strike
        wear(p, Relic.DUSKWALKER_CLOAK);
        z.setTarget(p);
        helper.assertTrue(z.getTarget() == p, "the zombie hunts the hunter");
        p.setHealth(p.getMaxHealth() * 0.6f);
        landed(p, bite, 2);
        helper.assertTrue(!RelicPowers.vanished(p), "above 40% nothing happens");
        p.setHealth(p.getMaxHealth() * 0.3f);
        landed(p, bite, 2);
        helper.assertTrue(RelicPowers.vanished(p) && p.hasEffect(MobEffects.INVISIBILITY), "under 40% the wearer vanishes");
        helper.assertTrue(z.getTarget() == null, "the zombie lost them");
        z.setTarget(p);
        helper.assertTrue(z.getTarget() == null, "and can't find them again");
        incoming(z, p.damageSources().playerAttack(p));
        helper.assertTrue(!RelicPowers.vanished(p) && !p.hasEffect(MobEffects.INVISIBILITY), "striking ends the vanishing");
        landed(p, bite, 2);
        helper.assertTrue(!RelicPowers.vanished(p), "once a minute only");
        Worn.takeAll(p);

        // Dread Roar: hurt under half, the creatures around freeze in fear; a great threat only for a moment
        Zombie near = zombie(helper, new BlockPos(3, 2, 1));
        Mob boss = helper.spawnWithNoFreeWill(ModEntities.GATE_BOSS.get(), new BlockPos(1, 2, 5));
        wear(p, Relic.DREAD_MANTLE);
        p.setHealth(p.getMaxHealth() * 0.4f);
        landed(p, bite, 2);
        MobEffectInstance fear = near.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(fear != null && fear.getAmplifier() == 3 && fear.getDuration() == RelicPowers.DREAD_TICKS
                && near.hasEffect(MobEffects.WEAKNESS), "the zombie beside them is frozen in fear");
        MobEffectInstance bossFear = boss.getEffect(MobEffects.MOVEMENT_SLOWDOWN);
        helper.assertTrue(bossFear == null || bossFear.getDuration() <= RelicPowers.DREAD_BOSS_TICKS, "a great threat shakes it off: " + bossFear);
        near.removeAllEffects();
        landed(p, bite, 2);
        helper.assertTrue(!near.hasEffect(MobEffects.MOVEMENT_SLOWDOWN), "the roar waits out its cooldown");
        boss.discard();
        helper.succeed();
    }

    // ------------------------------------------------------------------ sharpening the wearer's blows

    @GameTest(template = ARENA)
    public static void relicsSharpenTheirWearersBlows(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        // two blocks south of the hunter
        Zombie z = zombie(helper, new BlockPos(1, 2, 3));
        DamageSource swing = p.damageSources().playerAttack(p);

        // Mercy's End: 30% harder on a creature under a quarter of its health
        helper.assertTrue(near(ratio(p, Relic.HEADSMAN_BAND, () -> incoming(z, swing)), 1f), "nothing added at full health");
        z.setHealth(80);
        float mercy = ratio(p, Relic.HEADSMAN_BAND, () -> incoming(z, swing));
        helper.assertTrue(near(mercy, 1 + RelicPowers.MERCY), "under a quarter: 30% harder, got " + mercy);
        z.setHealth(400);

        // Vital Strike: 25% harder from behind (the zombie looks south, away from the hunter), and a bleed
        z.setYRot(0);
        z.setYHeadRot(0);
        z.yBodyRot = 0;
        float behind = ratio(p, Relic.CUTTHROAT_GAUNTLETS, () -> incoming(z, swing));
        helper.assertTrue(near(behind, 1 + RelicPowers.VITAL), "from behind: 25% harder, got " + behind);
        wear(p, Relic.CUTTHROAT_GAUNTLETS);
        landed(z, swing, 20);
        helper.assertTrue(Buildups.get(z, Buildups.BLOOD) > 0, "and it bleeds");
        Buildups.clear(z, Buildups.BLOOD);
        z.setYRot(180);
        z.setYHeadRot(180);
        z.yBodyRot = 180;
        landed(z, swing, 20);
        helper.assertTrue(Buildups.get(z, Buildups.BLOOD) == 0, "no bleed from the front");
        helper.assertTrue(near(ratio(p, Relic.CUTTHROAT_GAUNTLETS, () -> incoming(z, swing)), 1f), "nor anything added");

        // Far Shot: an arrow from 16 blocks or more hits 25% harder
        Arrow arrow = EntityType.ARROW.create(helper.getLevel());
        arrow.setOwner(p);
        DamageSource shot = p.damageSources().arrow(arrow, p);
        helper.assertTrue(near(ratio(p, Relic.HAWKEYE_GRIPS, () -> incoming(z, shot)), 1f), "close by, nothing added");
        Vec3 home = p.position();
        p.moveTo(home.x, home.y, home.z - 20);
        float far = ratio(p, Relic.HAWKEYE_GRIPS, () -> incoming(z, shot));
        helper.assertTrue(near(far, 1 + RelicPowers.FAR_SHOT), "from 22 blocks: 25% harder, got " + far);
        p.moveTo(home.x, home.y, home.z);

        // Blood Pact: a melee blow heals 5% of what it dealt (regen, inside the ceiling)
        p.setHealth(p.getMaxHealth() * 0.5f);
        float before = p.getHealth();
        landed(z, swing, 40);
        helper.assertTrue(p.getHealth() == before, "no healing without the chain");
        wear(p, Relic.BLOOD_PACT_CHAIN);
        landed(z, swing, 40);
        // (grown, like any heal, by the healing the hunter receives)
        float pact = 40 * RelicPowers.BLOOD_PACT * (float) p.getAttributeValue(ALObjects.Attributes.HEALING_RECEIVED);
        helper.assertTrue(near(p.getHealth() - before, pact), "the chain heals 5% of a 40 blow: " + (p.getHealth() - before) + " vs " + pact);
        Worn.takeAll(p);

        // Storm Echo: every fourth blow of the hunter's own throws lightning onto the creatures near
        Zombie by = zombie(helper, new BlockPos(3, 2, 3));
        wear(p, Relic.STORMBORN_RING);
        for (int i = 0; i < RelicPowers.STORM_EVERY - 1; i++) landed(z, swing, 40);
        helper.assertTrue(by.getHealth() == 400, "three blows: no lightning yet");
        landed(z, swing, 40);
        helper.assertTrue(by.getHealth() < 400, "the fourth arcs onto the zombie beside it");
        helper.succeed();
    }

    // ------------------------------------------------------------------ skills, shadows and kills

    @GameTest(template = ARENA)
    public static void relicsShapeSkillsShadowsAndKills(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        SystemData d = SystemAPI.get(p);
        Skill spell = Skills.EMBER_BURST;
        Skill martial = Skills.all().stream().filter(Skill::martial).findFirst().orElseThrow();
        float mana = Runes.manaCost(p, spell, 3), fatigue = Runes.fatigueCost(p, martial);
        helper.assertTrue(RelicPowers.skillDamage(p) == 1f && RelicPowers.costFactor(p) == 1f, "no relic, no change");

        // the Glutton's Bargain: skills hit 20% harder and cost 25% more mana and breath
        wear(p, Relic.RAVENOUS_AMULET);
        helper.assertTrue(near(RelicPowers.skillDamage(p), 1 + RelicPowers.BARGAIN_DAMAGE), "20% harder");
        helper.assertTrue(near(Runes.manaCost(p, spell, 3), mana * (1 + RelicPowers.BARGAIN_COST))
                && near(Runes.fatigueCost(p, martial), fatigue * (1 + RelicPowers.BARGAIN_COST)), "25% dearer");
        Worn.takeAll(p);

        // the regalia: two pieces 10% harder, three 20%; the pendant and the amulet share the one necklace place
        wear(p, Relic.CRIMSON_KING_PENDANT);
        wear(p, Relic.CRIMSON_KING_EARRING);
        helper.assertTrue(near(RelicPowers.skillDamage(p), 1 + RelicPowers.REGALIA_TWO), "two pieces: 10%");
        helper.assertFalse(Worn.putOn(p, Relic.RAVENOUS_AMULET.create(p.getRandom())), "no amulet over the pendant");
        // two pieces: a kill gives nothing back
        Zombie prey = zombie(helper, new BlockPos(1, 2, 3));
        // a kill is worth the victim's health in experience: a small one, so no level up refills the mana
        prey.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
        prey.setHealth(20);
        DamageSource swing = p.damageSources().playerAttack(p);
        drain(p);
        NeoForge.EVENT_BUS.post(new LivingDeathEvent(prey, swing));
        helper.assertTrue(d.mana() == 0, "two pieces: no mana from a kill, got " + d.mana());
        wear(p, Relic.CRIMSON_KING_RING);
        helper.assertTrue(near(RelicPowers.skillDamage(p), 1 + RelicPowers.REGALIA_THREE) && Relic.regalia(Relic.worn(p)) == 3, "three pieces: 20%");
        // three: a kill gives back 4% of the mana and 3 points of fatigue
        SystemAPI.addExhaustion(p, 20);
        float tired = d.exhaustion();
        NeoForge.EVENT_BUS.post(new LivingDeathEvent(prey, swing));
        helper.assertTrue(near(d.mana(), d.maxMana() * RelicPowers.REGALIA_MANA), "4% of the mana back: " + d.mana() + " of " + d.maxMana());
        helper.assertTrue(near(tired - d.exhaustion(), RelicPowers.REGALIA_FATIGUE), "and 3 fatigue off: " + tired + " -> " + d.exhaustion());
        Worn.takeAll(p);

        // the Wellspring: about one cast in five is given back
        wear(p, Relic.WELLSPRING_HOOP);
        int refunds = 0;
        for (int i = 0; i < 300; i++) {
            drain(p);
            RelicPowers.paid(p, 10, 0);
            if (d.mana() > 0) {
                refunds++;
                helper.assertTrue(near(d.mana(), 10), "the whole cost back, got " + d.mana());
            }
        }
        helper.assertTrue(refunds >= 30 && refunds <= 95, "about 60 of 300 casts given back, got " + refunds);
        float felt = Exhaustion.felt(p, d, 4);
        boolean breath = false;
        for (int i = 0; i < 200 && !breath; i++) {
            SystemAPI.addExhaustion(p, 30 - d.exhaustion());
            float was = d.exhaustion();
            RelicPowers.paid(p, 0, 4);
            if (d.exhaustion() < was) {
                breath = true;
                helper.assertTrue(near(was - d.exhaustion(), felt), "a martial skill's breath back: " + (was - d.exhaustion()) + " vs " + felt);
            }
        }
        helper.assertTrue(breath, "and a martial skill's breath");
        Worn.takeAll(p);

        // the Court of Shadows: a shadow hits 20% harder for a master wearing the signet, and its kills feed the master's mana
        ShadowRecord rec = ShadowService.give(p, EntityType.ZOMBIE, null, false);
        ShadowEntity shadow = ShadowService.summonAt(p, rec, Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 2, 1))), false);
        helper.assertTrue(shadow != null && shadow.master() == p, "a shadow of the hunter's");
        never(shadow, ALObjects.Attributes.CRIT_CHANCE);
        DamageSource claw = shadow.damageSources().mobAttack(shadow);
        float court = ratio(p, Relic.SHADOW_COURT_SIGNET, () -> incoming(prey, claw));
        helper.assertTrue(near(court, 1 + RelicPowers.COURT), "the shadow hits 20% harder, got " + court);
        wear(p, Relic.SHADOW_COURT_SIGNET);
        drain(p);
        NeoForge.EVENT_BUS.post(new LivingDeathEvent(prey, claw));
        helper.assertTrue(near(d.mana(), d.maxMana() * RelicPowers.COURT_MANA), "3% of the mana back from its kill: " + d.mana());
        ShadowService.reset(p);
        shadow.discard();
        helper.succeed();
    }

    // ------------------------------------------------------------------ the second sixteen

    @GameTest(template = ARENA, timeoutTicks = 120)
    public static void relicsOfTheSecondRoundSharpenTheirWearersBlows(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        // a roof over the hunter, for the Night Eyes at the end
        helper.setBlock(new BlockPos(1, 4, 1), Blocks.STONE);
        Zombie z = zombie(helper, new BlockPos(1, 2, 3));
        DamageSource swing = p.damageSources().playerAttack(p);
        DamageSource bite = z.damageSources().mobAttack(z);
        Arrow arrow = EntityType.ARROW.create(helper.getLevel());
        arrow.setOwner(p);
        DamageSource shot = p.damageSources().arrow(arrow, p);

        // Kindling and Viper's Kiss: melee blows and arrows build up burning and poison
        wear(p, Relic.HEARTHFIRE_SHARD);
        landed(z, swing, 10);
        helper.assertTrue(burning(z), "the shard's blow builds up burning");
        Buildups.clear(z, Statuses.BURN);
        z.removeAllEffects();
        landed(z, shot, 10);
        helper.assertTrue(burning(z), "and its arrow");
        Buildups.clear(z, Statuses.BURN);
        z.removeAllEffects();
        z.clearFire();
        Worn.takeAll(p);
        wear(p, Relic.VIPERS_COIL);
        landed(z, swing, 10);
        helper.assertTrue(envenomed(z), "the coil's blow builds up poison");
        Buildups.clear(z, Statuses.VENOM);
        z.removeAllEffects();
        Worn.takeAll(p);
        helper.assertTrue(near(ratio(p, Relic.VIPERS_COIL, () -> incoming(z, swing)), 1f), "nothing added on a clean creature");
        z.addEffect(new MobEffectInstance(ModEffects.VENOM, 400));
        helper.assertTrue(z.hasEffect(ModEffects.VENOM), "the zombie is envenomed");
        float viper = ratio(p, Relic.VIPERS_COIL, () -> incoming(z, swing));
        helper.assertTrue(near(viper, 1 + RelicPowers.VIPER), "15% harder on a poisoned creature, got " + viper);
        z.removeAllEffects();

        // Shatterguard: each melee blow cracks the guard for 4% more, up to five cracks
        wear(p, Relic.IRONBREAKER_CUFF);
        landed(z, swing, 10);
        landed(z, swing, 10);
        helper.assertTrue(RelicPowers.shattered(z, p) == 2, "two blows, two cracks");
        float cracked = ratio(p, Relic.IRONBREAKER_CUFF, () -> incoming(z, swing));
        helper.assertTrue(near(cracked, 1 + 2 * RelicPowers.SHATTER), "8% harder after two, got " + cracked);
        wear(p, Relic.IRONBREAKER_CUFF);
        for (int i = 0; i < 6; i++) landed(z, swing, 10);
        helper.assertTrue(RelicPowers.shattered(z, p) == RelicPowers.SHATTER_MAX, "never more than five");
        Worn.takeAll(p);

        // Trophy Hunt: a trophy for each kill, 3% each, up to five
        wear(p, Relic.HUNTMASTER_FANGS);
        Zombie prey = zombie(helper, new BlockPos(3, 2, 1));
        prey.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
        prey.setHealth(20);
        for (int i = 0; i < 2; i++) NeoForge.EVENT_BUS.post(new LivingDeathEvent(prey, swing));
        helper.assertTrue(RelicPowers.trophies(p) == 2, "two kills, two trophies");
        float trophy = ratio(p, Relic.HUNTMASTER_FANGS, () -> incoming(z, swing));
        helper.assertTrue(near(trophy, 1 + 2 * RelicPowers.TROPHY), "6% harder with two, got " + trophy);
        wear(p, Relic.HUNTMASTER_FANGS);
        for (int i = 0; i < 6; i++) NeoForge.EVENT_BUS.post(new LivingDeathEvent(prey, swing));
        helper.assertTrue(RelicPowers.trophies(p) == RelicPowers.TROPHY_MAX, "never more than five");
        Worn.takeAll(p);
        prey.discard();

        // Windborne: no fall damage, and a drop of 4 blocks or more readies one blow 30% harder
        wear(p, Relic.WINDRIDER_FEATHER);
        LivingFallEvent hop = new LivingFallEvent(p, 2, 1);
        NeoForge.EVENT_BUS.post(hop);
        helper.assertTrue(hop.getDamageMultiplier() == 0 && !RelicPowers.primed(p, Relic.WINDRIDER_FEATHER), "a hop: no fall damage, no blow readied");
        NeoForge.EVENT_BUS.post(new LivingFallEvent(p, 8, 1));
        helper.assertTrue(RelicPowers.primed(p, Relic.WINDRIDER_FEATHER), "a drop of 8 readies it");
        float wind = ratio(p, Relic.WINDRIDER_FEATHER, () -> incoming(z, swing));
        helper.assertTrue(near(wind, 1 + RelicPowers.WINDBORNE), "the next blow is 30% harder, got " + wind);
        helper.assertTrue(near(ratio(p, Relic.WINDRIDER_FEATHER, () -> incoming(z, swing)), 1f), "only the one");

        // Counterstroke: struck in melee, the next blow is 30% harder
        wear(p, Relic.FENCER_BRACERS);
        landed(p, bite, 2);
        float counter = ratio(p, Relic.FENCER_BRACERS, () -> incoming(z, swing));
        helper.assertTrue(near(counter, 1 + RelicPowers.COUNTER), "the answer is 30% harder, got " + counter);
        helper.assertTrue(near(ratio(p, Relic.FENCER_BRACERS, () -> incoming(z, swing)), 1f), "only the one");

        // Gale Step: a quicker stride while worn, and two seconds of sprinting ready a blow 25% harder
        AttributeInstance stride = p.getAttribute(Attributes.MOVEMENT_SPEED);
        wear(p, Relic.GALEWIND_SCARF);
        second(p);
        helper.assertTrue(stride.hasModifier(RelicPowers.GALE_ID), "the scarf quickens the stride");
        p.setSprinting(true);
        second(p);
        second(p);
        p.setSprinting(false);
        helper.assertTrue(RelicPowers.primed(p, Relic.GALEWIND_SCARF), "two seconds of sprinting ready the blow");
        float gale = ratio(p, Relic.GALEWIND_SCARF, () -> incoming(z, swing));
        helper.assertTrue(near(gale, 1 + RelicPowers.GALE), "25% harder, got " + gale);
        second(p);
        helper.assertFalse(stride.hasModifier(RelicPowers.GALE_ID), "the stride goes with the scarf");

        // Feral Rhythm: each melee blow 4% quicker, up to 20%, gone with the ring
        AttributeInstance pace = p.getAttribute(Attributes.ATTACK_SPEED);
        wear(p, Relic.BEASTCLAW_RING);
        for (int i = 0; i < 3; i++) landed(z, swing, 10);
        var rhythm = pace.getModifier(RelicPowers.RHYTHM_ID);
        helper.assertTrue(rhythm != null && near((float) rhythm.amount(), 3 * RelicPowers.RHYTHM), "three blows, 12% quicker: " + rhythm);
        for (int i = 0; i < 5; i++) landed(z, swing, 10);
        rhythm = pace.getModifier(RelicPowers.RHYTHM_ID);
        helper.assertTrue(rhythm != null && near((float) rhythm.amount(), RelicPowers.RHYTHM_MAX * RelicPowers.RHYTHM), "never past 20%: " + rhythm);
        Worn.takeAll(p);
        second(p);
        helper.assertTrue(pace.getModifier(RelicPowers.RHYTHM_ID) == null, "the rhythm goes with the ring");

        // Twin Fists: every third blow of the hunter's own lands again at half strength
        wear(p, Relic.IRONFIST_WRAPS);
        z.setHealth(400);
        landed(z, swing, 20);
        landed(z, swing, 20);
        helper.assertTrue(z.getHealth() == 400, "two blows: no second fist yet");
        landed(z, swing, 20);
        helper.assertTrue(z.getHealth() < 400, "the third lands twice: " + z.getHealth());
        Worn.takeAll(p);

        // Night Eyes: in the dark (under the roof) the wearer sees, and strikes 10% harder
        helper.runAfterDelay(20, () -> {
            helper.assertFalse(helper.getLevel().canSeeSky(p.blockPosition()), "no sky over the hunter");
            float night = ratio(p, Relic.NIGHTWATCH_TASSEL, () -> incoming(z, swing));
            helper.assertTrue(near(night, 1 + RelicPowers.NIGHT_EYES), "10% harder in the dark, got " + night);
            wear(p, Relic.NIGHTWATCH_TASSEL);
            second(p);
            helper.assertTrue(p.hasEffect(MobEffects.NIGHT_VISION), "and sees in it");
            helper.succeed();
        });
    }

    @GameTest(template = ARENA, timeoutTicks = 200)
    public static void relicsOfTheSecondRoundGuardAndMend(GameTestHelper helper) {
        ServerPlayer p = hunter(helper);
        SystemData d = SystemAPI.get(p);
        Zombie z = zombie(helper, new BlockPos(1, 2, 3));
        DamageSource bite = z.damageSources().mobAttack(z);
        float grow = (float) p.getAttributeValue(ALObjects.Attributes.HEALING_RECEIVED);

        // Nine Seals: magic and the elements 20% lighter, a bite as it was
        helper.assertTrue(near(ratio(p, Relic.SEALKEEPER_TALISMAN, () -> incoming(p, bite)), 1f), "a bite as it was");
        float sealed = ratio(p, Relic.SEALKEEPER_TALISMAN, () -> incoming(p, z.damageSources().indirectMagic(z, z)));
        helper.assertTrue(near(sealed, RelicPowers.SEALS_KEEP), "magic 20% lighter, got " + sealed);
        float scorched = ratio(p, Relic.SEALKEEPER_TALISMAN, () -> incoming(p, CombatDamage.source(p, DamageElement.FIRE, z)));
        helper.assertTrue(near(scorched, RelicPowers.SEALS_KEEP), "fire too, got " + scorched);

        // Quiet Prayer: unhurt for five seconds, 1% of health a second (regen, inside the ceiling)
        wear(p, Relic.PILGRIM_BEADS);
        p.setHealth(p.getMaxHealth() * 0.5f);
        float before = p.getHealth();
        second(p);
        float prayer = Math.min(RelicPowers.PRAYER * grow, Balance.REGEN_CAP) * p.getMaxHealth();
        helper.assertTrue(near(p.getHealth() - before, prayer), "1% mended: " + (p.getHealth() - before) + " vs " + prayer);
        landed(p, bite, 2);
        before = p.getHealth();
        second(p);
        helper.assertTrue(p.getHealth() == before, "not while freshly hurt");
        Worn.takeAll(p);
        p.setHealth(p.getMaxHealth());

        // Barbed Hide: a melee blow comes back a quarter as hard
        wear(p, Relic.THORNWOVEN_RING);
        landed(p, bite, 8);
        helper.assertTrue(z.getHealth() < 400, "the biter is pricked: " + z.getHealth());
        Worn.takeAll(p);

        // Clarity: mana back half again as fast, and skills a tenth cheaper
        Skill spell = Skills.EMBER_BURST;
        Skill martial = Skills.all().stream().filter(Skill::martial).findFirst().orElseThrow();
        float mana = Runes.manaCost(p, spell, 3), fatigue = Runes.fatigueCost(p, martial);
        drain(p);
        second(p);
        float plain = d.mana();
        wear(p, Relic.STARGAZER_STUD);
        drain(p);
        second(p);
        helper.assertTrue(plain > 0 && near(d.mana(), plain * RelicPowers.CLARITY_REGEN), "mana back 50% faster: " + d.mana() + " vs " + plain);
        helper.assertTrue(near(Runes.manaCost(p, spell, 3), mana * RelicPowers.CLARITY_COST)
                && near(Runes.fatigueCost(p, martial), fatigue * RelicPowers.CLARITY_COST), "a tenth cheaper");
        Worn.takeAll(p);

        // Fortune: the hunter's own kills give 40% more gold
        helper.assertTrue(RelicPowers.goldFactor(p) == 1f, "no charms, no change");
        wear(p, Relic.WANDERER_CHARMS);
        helper.assertTrue(RelicPowers.goldFactor(p) == RelicPowers.FORTUNE, "the charms find 40% more");
        Worn.takeAll(p);

        // Stand Together: a blow that leaves the wearer under half rallies them and their shadows near, once a minute
        // (a second on, so the heals above have not used up this second's share of regen)
        helper.runAfterDelay(20, () -> {
            ShadowRecord rec = ShadowService.give(p, EntityType.ZOMBIE, null, false);
            ShadowEntity shadow = ShadowService.summonAt(p, rec, Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 2, 1))), false);
            helper.assertTrue(shadow != null && shadow.master() == p, "a shadow of the hunter's");
            shadow.setHealth(shadow.getMaxHealth() * 0.5f);
            float hurtShadow = shadow.getHealth();
            wear(p, Relic.BANNERBEARER_CAPELET);
            // above half nothing happens (a rally here would leave none for the blow below, still cooling down)
            p.setHealth(p.getMaxHealth() * 0.6f);
            landed(p, bite, 2);
            p.setHealth(p.getMaxHealth() * 0.4f);
            float low = p.getHealth();
            landed(p, bite, 2);
            helper.runAfterDelay(RelicPowers.RALLY_SECONDS * 20 + 5, () -> {
                float rally = RelicPowers.RALLY_SECONDS * Math.min(RelicPowers.RALLY_SHARE / RelicPowers.RALLY_SECONDS * grow, Balance.REGEN_CAP) * p.getMaxHealth();
                helper.assertTrue(near(p.getHealth() - low, rally), "a tenth mended over five seconds: " + (p.getHealth() - low) + " vs " + rally);
                helper.assertTrue(shadow.getHealth() > hurtShadow, "and the shadow beside them");
                float now = p.getHealth();
                p.setHealth(p.getMaxHealth() * 0.3f);
                float lower = p.getHealth();
                landed(p, bite, 2);
                helper.runAfterDelay(30, () -> {
                    helper.assertTrue(p.getHealth() == lower, "once a minute: " + p.getHealth() + " vs " + lower + " (was " + now + ")");
                    ShadowService.reset(p);
                    shadow.discard();
                    helper.succeed();
                });
            });
        });
    }

    // ------------------------------------------------------------------ where they come from

    @GameTest(template = ARENA)
    public static void relicsDropFromGreatThreatsAndTheLord(GameTestHelper helper) throws CommandSyntaxException {
        RandomSource r = RandomSource.create(3);
        // a great threat's relic: any of the twenty-nine, never the regalia, legendary ones the most often
        Map<Relic, Integer> seen = new EnumMap<>(Relic.class);
        for (int i = 0; i < 3000; i++) seen.merge(Relic.of(Relic.randomSingle(r)), 1, Integer::sum);
        helper.assertTrue(seen.keySet().stream().noneMatch(Relic::regalia) && seen.size() == 29, "the twenty-nine and never the regalia: " + seen.keySet());
        helper.assertTrue(seen.get(Relic.HEADSMAN_BAND) > 2 * seen.get(Relic.RAVENOUS_AMULET), "legendary ones three times as often as divine ones: " + seen);
        // about one great-threat accessory in ten is a relic
        int relics = 0;
        for (int i = 0; i < 2000; i++) if (GateLoot.greatThreatAccessory(r).getItem() instanceof RelicItem) relics++;
        helper.assertTrue(relics >= 130 && relics <= 280, "about 200 of 2000 are relics, got " + relics);
        // the bosses of A and S gates sometimes leave one instead of an accessory, the lower gates' never
        helper.assertTrue(Relic.gateBossChance(PlayerRank.S.tier()) == 0.06f && Relic.gateBossChance(PlayerRank.A.tier()) == 0.03f
                && Relic.gateBossChance(PlayerRank.B.tier()) == 0f && Relic.gateBossChance(PlayerRank.E.tier()) == 0f, "S 6%, A 3%, none below");
        // the lord: a piece in 40% of kills, the missing one first, any once all three are had
        int pieces = 0;
        for (int i = 0; i < 1000; i++) {
            Relic piece = Relic.regaliaDrop(0b011, r);
            if (piece == null) continue;
            pieces++;
            helper.assertTrue(piece == Relic.CRIMSON_KING_RING, "the missing ring comes first, got " + piece);
        }
        helper.assertTrue(pieces >= 340 && pieces <= 460, "about 400 of 1000 kills leave a piece, got " + pieces);
        Set<Relic> again = EnumSet.noneOf(Relic.class);
        for (int i = 0; i < 300; i++) {
            Relic piece = Relic.regaliaDrop(0b111, r);
            if (piece != null) again.add(piece);
        }
        helper.assertTrue(again.size() == 3, "with all three had, any again: " + again);
        // the pieces had are kept with the hunter's Citadel
        TowerData t = new TowerData();
        t.regalia = 0b101;
        TowerData copy = new TowerData();
        copy.deserializeNBT(helper.getLevel().registryAccess(), t.serializeNBT(helper.getLevel().registryAccess()));
        helper.assertTrue(copy.regalia == 0b101, "saved and loaded");
        copy.reset();
        helper.assertTrue(copy.regalia == 0, "and wiped");

        // /solo gear relic
        ServerPlayer p = hunter(helper);
        run(p, "solo gear relic all");
        Set<Relic> given = EnumSet.noneOf(Relic.class);
        int count = 0;
        for (ItemStack s : p.getInventory().items) {
            if (Relic.of(s) != null) {
                given.add(Relic.of(s));
                count++;
            }
        }
        helper.assertTrue(count == 32 && given.size() == 32, "one of each of the thirty-two, got " + count);
        p.getInventory().clearContent();
        run(p, "solo gear relic stormborn_ring");
        ItemStack ring = ItemStack.EMPTY;
        for (ItemStack s : p.getInventory().items) if (!s.isEmpty()) ring = s;
        helper.assertTrue(Relic.of(ring) == Relic.STORMBORN_RING && AccessoryItem.rolled(ring), "one rolled Stormborn Ring");
        try {
            run(p, "solo gear relic no_such_relic");
            helper.fail("an unknown relic was given");
        } catch (CommandSyntaxException expected) {
            // the System names the thirty-two instead
        }
        helper.succeed();
    }
}
