package com.beyondsolo.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ArsenalHits;
import com.beyondsolo.combat.CombatDamage;
import com.beyondsolo.combat.CombatFx;
import com.beyondsolo.combat.DamageElement;
import com.beyondsolo.combat.ElementalHits;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.network.CombatFxPayload;
import com.beyondsolo.party.Parties;
import com.beyondsolo.quest.situation.Foes;
import com.beyondsolo.shadow.ShadowEntity;
import com.beyondsolo.skill.SkillSounds;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.BalanceHooks;
import com.beyondsolo.system.Exhaustion;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.util.ServerScheduler;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingFallEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * What the relics ({@link Relic}) do. Guards go through {@link BalanceHooks#keep} and slips through
 * {@link BalanceHooks#avoids}, inside the ceilings every guard and dodge shares; healing from blows is regen
 * ({@link Balance#regen}); great threats shrug fear off sooner. Effects stay light: a spark, a ring, a sound.
 * The skills ask {@link #skillDamage}, {@link #costFactor} and {@link #paid}.
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class RelicPowers {
    public static final float STEADFAST_BELOW = 0.30f;
    public static final float STEADFAST_KEEP = 0.65f;
    public static final float BARGAIN_DAMAGE = 0.20f;
    public static final float BARGAIN_COST = 0.25f;
    public static final float WELLSPRING_CHANCE = 0.20f;
    /** The Serpent Saint's poison and blood resistance: as high as any resistance goes. */
    public static final float PURITY = 0.9f;
    public static final float MERCY_BELOW = 0.25f;
    public static final float MERCY = 0.30f;
    public static final int STORM_EVERY = 4;
    public static final float STORM = 0.40f;
    public static final float COURT = 0.20f;
    public static final float COURT_MANA = 0.03f;
    public static final float QUICKSILVER = 0.20f;
    public static final float BLOOD_PACT = 0.05f;
    public static final float VANISH_BELOW = 0.40f;
    public static final int VANISH_TICKS = 4 * 20;
    public static final int VANISH_COOLDOWN = 60 * 20;
    public static final float DREAD_BELOW = 0.50f;
    public static final int DREAD_RADIUS = 8;
    public static final int DREAD_TICKS = 3 * 20;
    public static final int DREAD_BOSS_TICKS = 20;
    public static final int DREAD_COOLDOWN = 45 * 20;
    public static final float VITAL = 0.25f;
    public static final float VITAL_BLEED = 10f;
    public static final float FAR_SHOT_RANGE = 16f;
    public static final float FAR_SHOT = 0.25f;
    public static final float REGALIA_TWO = 0.10f;
    public static final float REGALIA_THREE = 0.20f;
    public static final float REGALIA_MANA = 0.04f;
    public static final float REGALIA_FATIGUE = 3f;
    public static final float KINDLING = 15f;
    public static final float TROPHY = 0.03f;
    public static final int TROPHY_MAX = 5;
    public static final int TROPHY_TICKS = 15 * 20;
    public static final float SEALS_KEEP = 0.80f;
    public static final float WINDBORNE_FALL = 4f;
    public static final float WINDBORNE = 0.30f;
    public static final int WINDBORNE_TICKS = 3 * 20;
    public static final float NIGHT_EYES = 0.10f;
    public static final float CLARITY_REGEN = 1.5f;
    public static final float CLARITY_COST = 0.90f;
    public static final float VIPER_BUILDUP = 10f;
    public static final float VIPER = 0.15f;
    public static final float RHYTHM = 0.04f;
    public static final int RHYTHM_MAX = 5;
    public static final int RHYTHM_TICKS = 2 * 20;
    public static final float BARBED = 0.25f;
    public static final int PRAYER_AFTER = 5 * 20;
    public static final float PRAYER = 0.01f;
    public static final float SHATTER = 0.04f;
    public static final int SHATTER_MAX = 5;
    public static final int SHATTER_TICKS = 6 * 20;
    public static final float FORTUNE = 1.40f;
    public static final float GALE_SPEED = 0.10f;
    public static final int GALE_SPRINT_SECONDS = 2;
    public static final float GALE = 0.25f;
    public static final int GALE_TICKS = 3 * 20;
    public static final float COUNTER = 0.30f;
    public static final int COUNTER_TICKS = 3 * 20;
    public static final int TWIN_EVERY = 3;
    public static final float TWIN = 0.5f;
    public static final float RALLY_BELOW = 0.50f;
    public static final int RALLY_RADIUS = 12;
    public static final float RALLY_SHARE = 0.10f;
    public static final int RALLY_SECONDS = 5;
    public static final int RALLY_COOLDOWN = 60 * 20;
    /** The Feral Rhythm's attack speed and the Gale Step's stride. */
    public static final ResourceLocation RHYTHM_ID = BeyondSolo.id("relic_feral_rhythm");
    public static final ResourceLocation GALE_ID = BeyondSolo.id("relic_gale_step");

    private RelicPowers() {}

    // ------------------------------------------------------------------ state

    private static final Map<LivingEntity, Map<Relic, Long>> READY = new WeakHashMap<>();
    private static final Map<LivingEntity, Integer> STORM_COUNT = new WeakHashMap<>();
    private static final Map<LivingEntity, Long> VANISHED = new WeakHashMap<>();
    /** Game time until which a primed blow waits (Windborne, Gale Step, Counterstroke). */
    private static final Map<LivingEntity, Map<Relic, Long>> PRIMED = new WeakHashMap<>();
    /** {stacks, until} of a hunter's trophies and rhythm. */
    private static final Map<LivingEntity, long[]> TROPHIES = new WeakHashMap<>();
    private static final Map<LivingEntity, long[]> RHYTHM_STATE = new WeakHashMap<>();
    /** A creature's cracked guard: who cracked it, {stacks, until}. */
    private static final Map<LivingEntity, Map<LivingEntity, long[]>> SHATTERED = new WeakHashMap<>();
    private static final Map<LivingEntity, Integer> TWIN_COUNT = new WeakHashMap<>();
    private static final Map<LivingEntity, Integer> SPRINTED = new WeakHashMap<>();
    private static final Map<LivingEntity, Long> HURT = new WeakHashMap<>();

    /** True when the relic's power has cooled down, and starts its cooldown again. */
    static boolean ready(LivingEntity e, Relic relic, int cooldown) {
        Map<Relic, Long> m = READY.computeIfAbsent(e, k -> new EnumMap<>(Relic.class));
        long now = e.level().getGameTime();
        Long next = m.get(relic);
        if (next != null && now < next && next - now <= cooldown) return false;
        m.put(relic, now + cooldown);
        return true;
    }

    /** Forgets every cooldown, count and vanishing (tests). */
    public static void reset(LivingEntity e) {
        READY.remove(e);
        STORM_COUNT.remove(e);
        VANISHED.remove(e);
        PRIMED.remove(e);
        TROPHIES.remove(e);
        RHYTHM_STATE.remove(e);
        SHATTERED.remove(e);
        SHATTERED.values().forEach(m -> m.remove(e));
        TWIN_COUNT.remove(e);
        SPRINTED.remove(e);
        HURT.remove(e);
        rhythm(e, 0);
        speed(e, false);
    }

    /** Primes a relic's next blow until a moment from now. */
    static void prime(LivingEntity e, Relic relic, int ticks) {
        PRIMED.computeIfAbsent(e, k -> new EnumMap<>(Relic.class)).put(relic, e.level().getGameTime() + ticks);
    }

    /** True (once) if a relic's next blow is primed. */
    static boolean spend(LivingEntity e, Relic relic) {
        Map<Relic, Long> m = PRIMED.get(e);
        Long until = m == null ? null : m.remove(relic);
        return until != null && e.level().getGameTime() <= until;
    }

    public static boolean primed(LivingEntity e, Relic relic) {
        Map<Relic, Long> m = PRIMED.get(e);
        Long until = m == null ? null : m.get(relic);
        return until != null && e.level().getGameTime() <= until;
    }

    /** {stacks, until} still running, or 0 stacks. */
    private static int stacks(long[] state, LivingEntity e) {
        return state != null && e.level().getGameTime() <= state[1] ? (int) state[0] : 0;
    }

    /** The Huntmaster's trophies a hunter carries now. */
    public static int trophies(LivingEntity e) {
        return stacks(TROPHIES.get(e), e);
    }

    /** How many times the Ironbreaker has cracked this creature's guard for this hunter (still cracked). */
    public static int shattered(LivingEntity target, LivingEntity by) {
        Map<LivingEntity, long[]> m = SHATTERED.get(target);
        return m == null ? 0 : stacks(m.get(by), target);
    }

    /** Is the Duskwalker's wearer still unseen? */
    public static boolean vanished(LivingEntity e) {
        Long until = VANISHED.get(e);
        return until != null && e.level().getGameTime() < until;
    }

    // ------------------------------------------------------------------ the skills ask

    /** What a skill's hit is multiplied by for its caster: the Glutton's Bargain, and the Crimson King's regalia. */
    public static float skillDamage(Player p) {
        EnumSet<Relic> worn = Relic.worn(p);
        if (worn.isEmpty()) return 1f;
        float m = 1f;
        if (worn.contains(Relic.RAVENOUS_AMULET)) m += BARGAIN_DAMAGE;
        int regalia = Relic.regalia(worn);
        if (regalia >= 3) m += REGALIA_THREE;
        else if (regalia == 2) m += REGALIA_TWO;
        return m;
    }

    /** What a skill's mana or fatigue cost is multiplied by for its caster (the Glutton's Bargain asks more, the Stargazer's Clarity less). */
    public static float costFactor(Player p) {
        EnumSet<Relic> worn = Relic.worn(p);
        if (worn.isEmpty()) return 1f;
        float f = worn.contains(Relic.RAVENOUS_AMULET) ? 1f + BARGAIN_COST : 1f;
        return worn.contains(Relic.STARGAZER_STUD) ? f * CLARITY_COST : f;
    }

    /** What a hunter's mana regen each second is multiplied by (the Stargazer's Clarity). */
    public static float manaRegen(Player p) {
        return Relic.wears(p, Relic.STARGAZER_STUD) ? CLARITY_REGEN : 1f;
    }

    /** What the gold a hunter's kill gives is multiplied by (the Wanderer's Fortune). */
    public static float goldFactor(Player p) {
        return Relic.wears(p, Relic.WANDERER_CHARMS) ? FORTUNE : 1f;
    }

    /** A cast has been paid for: the Wellspring may give it back. */
    public static void paid(ServerPlayer p, float mana, float fatigue) {
        if (mana <= 0 && fatigue <= 0) return;
        if (!Relic.wears(p, Relic.WELLSPRING_HOOP) || p.getRandom().nextFloat() >= WELLSPRING_CHANCE) return;
        refund(p, mana, fatigue);
    }

    static void refund(ServerPlayer p, float mana, float fatigue) {
        if (mana > 0) SystemAPI.restoreMana(p, mana);
        if (fatigue > 0) SystemAPI.addExhaustion(p, -Exhaustion.felt(p, SystemAPI.get(p), fatigue));
        burst(p, ParticleTypes.BUBBLE_POP, 10, 0.5);
        sound(p, SoundEvents.AMETHYST_BLOCK_CHIME, 0.9f, 1.5f);
    }

    // ------------------------------------------------------------------ what kind of blow

    static boolean melee(DamageSource s, LivingEntity attacker) {
        return s.getDirectEntity() == attacker && !s.is(DamageTypeTags.IS_PROJECTILE)
                && !s.is(DamageTypes.INDIRECT_MAGIC) && !s.is(DamageTypes.MAGIC);
    }

    static boolean arrow(DamageSource s) {
        return s.getDirectEntity() instanceof AbstractArrow;
    }

    /** Magic or an element: spells, fire, poison, crimson, blood, wither. */
    static boolean arcane(DamageSource s) {
        return s.is(Tags.DamageTypes.IS_MAGIC) || s.is(DamageTypes.MAGIC) || s.is(DamageTypes.INDIRECT_MAGIC) || s.is(DamageTypes.WITHER)
                || s.is(DamageTypeTags.IS_FIRE) || s.is(CombatDamage.FIRE) || s.is(CombatDamage.POISON) || s.is(CombatDamage.CRIMSON)
                || s.is(CombatDamage.BLOOD);
    }

    static boolean poisoned(LivingEntity e) {
        return e.hasEffect(MobEffects.POISON) || e.hasEffect(ModEffects.VENOM) || e.hasEffect(ModEffects.HEAVY_VENOM);
    }

    /** Night above, or no sky over the head (caves, gates, the depths). */
    static boolean dark(LivingEntity e) {
        return !e.level().canSeeSky(e.blockPosition()) || e.level().isNight();
    }

    /** Is the attacker behind the target (outside a wide cone in front of it)? */
    static boolean behind(LivingEntity attacker, LivingEntity target) {
        Vec3 facing = Vec3.directionFromRotation(0, target.getYRot());
        Vec3 to = attacker.position().subtract(target.position()).multiply(1, 0, 1);
        return to.lengthSqr() > 1e-4 && facing.dot(to.normalize()) < -0.3;
    }

    // ------------------------------------------------------------------ the blow comes in

    @SubscribeEvent(priority = EventPriority.LOW)
    static void incoming(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide) return;
        DamageSource source = event.getSource();
        float mult = 1f;
        float keep = 1f;

        // the wearer is struck
        if (target instanceof Player && source.getEntity() != null && source.getEntity() != target) {
            EnumSet<Relic> worn = Relic.worn(target);
            if (worn.contains(Relic.QUICKSILVER_BANGLE) && target.isSprinting() && BalanceHooks.avoids(target, source, QUICKSILVER)) {
                event.setCanceled(true);
                burst(target, ParticleTypes.END_ROD, 8, 0.4);
                sound(target, SoundEvents.PHANTOM_FLAP, 0.7f, 1.7f);
                return;
            }
            if (worn.contains(Relic.UNDAUNTED_TORC) && target.getHealth() < target.getMaxHealth() * STEADFAST_BELOW) keep = STEADFAST_KEEP;
            if (worn.contains(Relic.SEALKEEPER_TALISMAN) && arcane(source)) keep *= SEALS_KEEP;
        }

        // a shadow of the Court strikes
        if (source.getEntity() instanceof ShadowEntity shadow && shadow != target && shadow.master() instanceof ServerPlayer master
                && Relic.wears(master, Relic.SHADOW_COURT_SIGNET)) {
            mult += COURT;
        }

        // the wearer strikes
        if (source.getEntity() instanceof Player attacker && attacker != target && !ArsenalHits.inProc() && !ElementalHits.isProc(source)) {
            EnumSet<Relic> worn = Relic.worn(attacker);
            if (!worn.isEmpty()) {
                // striking ends the Duskwalker's vanishing
                if (VANISHED.remove(attacker) != null) attacker.removeEffect(MobEffects.INVISIBILITY);
                boolean melee = melee(source, attacker);
                if (worn.contains(Relic.HEADSMAN_BAND) && target.getHealth() < target.getMaxHealth() * MERCY_BELOW) {
                    mult += MERCY;
                    burst(target, ParticleTypes.CRIT, 6, 0.3);
                }
                if (worn.contains(Relic.CUTTHROAT_GAUNTLETS) && melee && behind(attacker, target)) mult += VITAL;
                if (worn.contains(Relic.HAWKEYE_GRIPS) && source.getDirectEntity() instanceof AbstractArrow
                        && attacker.distanceTo(target) >= FAR_SHOT_RANGE) {
                    mult += FAR_SHOT;
                    burst(target, ParticleTypes.CRIT, 6, 0.3);
                }
                if (worn.contains(Relic.HUNTMASTER_FANGS)) mult += TROPHY * trophies(attacker);
                if (worn.contains(Relic.NIGHTWATCH_TASSEL) && dark(attacker)) mult += NIGHT_EYES;
                if (worn.contains(Relic.VIPERS_COIL) && poisoned(target)) mult += VIPER;
                if (worn.contains(Relic.IRONBREAKER_CUFF)) mult += SHATTER * shattered(target, attacker);
                if (melee && worn.contains(Relic.WINDRIDER_FEATHER) && spend(attacker, Relic.WINDRIDER_FEATHER)) {
                    mult += WINDBORNE;
                    burst(target, ParticleTypes.CLOUD, 8, 0.4);
                }
                if (melee && worn.contains(Relic.GALEWIND_SCARF) && spend(attacker, Relic.GALEWIND_SCARF)) {
                    mult += GALE;
                    burst(target, ParticleTypes.SWEEP_ATTACK, 1, 0.1);
                }
                if (melee && worn.contains(Relic.FENCER_BRACERS) && spend(attacker, Relic.FENCER_BRACERS)) {
                    mult += COUNTER;
                    burst(target, ParticleTypes.CRIT, 8, 0.3);
                    sound(attacker, SoundEvents.PLAYER_ATTACK_STRONG, 0.8f, 1.4f);
                }
            }
        }
        if (keep < 1f) mult *= BalanceHooks.keep(target, keep);
        if (mult != 1f) event.setAmount(event.getAmount() * mult);
    }

    // ------------------------------------------------------------------ after the blow

    @SubscribeEvent
    static void afterDamage(LivingDamageEvent.Post event) {
        LivingEntity target = event.getEntity();
        if (target.level().isClientSide) return;
        float dealt = event.getNewDamage();
        if (dealt <= 0) return;
        DamageSource source = event.getSource();
        if (target instanceof ServerPlayer) HURT.put(target, target.level().getGameTime());

        // the wearer was struck
        if (target instanceof ServerPlayer wearer && wearer.isAlive() && source.getEntity() != null && source.getEntity() != wearer) {
            EnumSet<Relic> worn = Relic.worn(wearer);
            float share = wearer.getHealth() / wearer.getMaxHealth();
            boolean struck = source.getEntity() instanceof LivingEntity by && melee(source, by) && !source.is(DamageTypes.THORNS);
            if (worn.contains(Relic.THORNWOVEN_RING) && struck && !ArsenalHits.inProc() && source.getEntity() instanceof LivingEntity by && by.isAlive()) {
                ArsenalHits.proc(() -> by.hurt(wearer.damageSources().thorns(wearer), dealt * BARBED));
            }
            if (worn.contains(Relic.FENCER_BRACERS) && struck) prime(wearer, Relic.FENCER_BRACERS, COUNTER_TICKS);
            if (worn.contains(Relic.BANNERBEARER_CAPELET) && share < RALLY_BELOW && ready(wearer, Relic.BANNERBEARER_CAPELET, RALLY_COOLDOWN)) {
                standTogether(wearer);
            }
            if (worn.contains(Relic.DUSKWALKER_CLOAK) && share < VANISH_BELOW && ready(wearer, Relic.DUSKWALKER_CLOAK, VANISH_COOLDOWN)) {
                vanish(wearer);
            }
            if (worn.contains(Relic.DREAD_MANTLE) && share < DREAD_BELOW && ready(wearer, Relic.DREAD_MANTLE, DREAD_COOLDOWN)) {
                dread(wearer);
            }
        }

        // the wearer struck
        if (ArsenalHits.inProc() || ElementalHits.isProc(source) || !(source.getEntity() instanceof ServerPlayer attacker) || attacker == target) return;
        EnumSet<Relic> worn = Relic.worn(attacker);
        if (worn.isEmpty()) return;
        boolean melee = melee(source, attacker);
        if (worn.contains(Relic.BLOOD_PACT_CHAIN) && melee) Balance.regen(attacker, dealt * BLOOD_PACT);
        if (worn.contains(Relic.CUTTHROAT_GAUNTLETS) && melee && target.isAlive() && behind(attacker, target)) {
            Statuses.apply(target, DamageElement.BLOOD, VITAL_BLEED * ElementalHits.power(attacker), attacker);
        }
        // every fourth blow of the hunter's own (a skill's hits don't count)
        if (worn.contains(Relic.STORMBORN_RING) && melee && !SkillSounds.inSkill()) {
            int n = STORM_COUNT.merge(attacker, 1, Integer::sum);
            if (n >= STORM_EVERY) {
                STORM_COUNT.put(attacker, 0);
                ArsenalHits.chainLightning(attacker, target, dealt * STORM);
            }
        }
        if (target.isAlive() && (melee || arrow(source))) {
            if (worn.contains(Relic.HEARTHFIRE_SHARD)) Statuses.apply(target, DamageElement.FIRE, KINDLING * ElementalHits.power(attacker), attacker);
            if (worn.contains(Relic.VIPERS_COIL)) Statuses.apply(target, DamageElement.POISON, VIPER_BUILDUP * ElementalHits.power(attacker), attacker);
        }
        if (!melee) return;
        long now = attacker.level().getGameTime();
        if (worn.contains(Relic.BEASTCLAW_RING)) {
            long[] st = RHYTHM_STATE.computeIfAbsent(attacker, k -> new long[]{0, 0});
            st[0] = now <= st[1] ? Math.min(RHYTHM_MAX, st[0] + 1) : 1;
            st[1] = now + RHYTHM_TICKS;
            rhythm(attacker, (int) st[0]);
        }
        if (worn.contains(Relic.IRONBREAKER_CUFF) && target.isAlive()) {
            long[] st = SHATTERED.computeIfAbsent(target, k -> new WeakHashMap<>()).computeIfAbsent(attacker, k -> new long[]{0, 0});
            st[0] = now <= st[1] ? Math.min(SHATTER_MAX, st[0] + 1) : 1;
            st[1] = now + SHATTER_TICKS;
        }
        // every third blow of the hunter's own lands twice (a skill's hits don't count)
        if (worn.contains(Relic.IRONFIST_WRAPS) && !SkillSounds.inSkill() && target.isAlive()) {
            int n = TWIN_COUNT.merge(attacker, 1, Integer::sum);
            if (n >= TWIN_EVERY) {
                TWIN_COUNT.put(attacker, 0);
                ArsenalHits.proc(() -> {
                    int inv = target.invulnerableTime;
                    target.invulnerableTime = 0;
                    target.hurt(attacker.damageSources().playerAttack(attacker), dealt * TWIN);
                    if (target.isAlive()) target.invulnerableTime = Math.max(inv, 0);
                });
                burst(target, ParticleTypes.CRIT, 6, 0.3);
            }
        }
    }

    /** The Feral Rhythm's quickened attacks: a modifier of 4% per stack (none at 0). */
    static void rhythm(LivingEntity e, int stacks) {
        AttributeInstance speed = e.getAttribute(Attributes.ATTACK_SPEED);
        if (speed == null) return;
        speed.removeModifier(RHYTHM_ID);
        if (stacks > 0) {
            speed.addTransientModifier(new AttributeModifier(RHYTHM_ID, RHYTHM * stacks, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** The Galewind's stride, on or off. */
    static void speed(LivingEntity e, boolean on) {
        AttributeInstance move = e.getAttribute(Attributes.MOVEMENT_SPEED);
        if (move == null || move.hasModifier(GALE_ID) == on) return;
        if (on) move.addTransientModifier(new AttributeModifier(GALE_ID, GALE_SPEED, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        else move.removeModifier(GALE_ID);
    }

    /** The Bannerbearer's rally: the wearer, their party and every shadow of theirs near mend a tenth over five seconds. */
    static void standTogether(ServerPlayer p) {
        List<LivingEntity> allies = new ArrayList<>();
        allies.add(p);
        for (ServerPlayer mate : Parties.mates(p)) {
            if (mate.level() == p.level() && mate.distanceTo(p) <= RALLY_RADIUS && !PlayerDuels.rivals(p, mate)) allies.add(mate);
        }
        List<LivingEntity> masters = new ArrayList<>(allies);
        allies.addAll(p.level().getEntitiesOfClass(ShadowEntity.class, p.getBoundingBox().inflate(RALLY_RADIUS),
                s -> s.isAlive() && masters.contains(s.master())));
        for (int i = 0; i < RALLY_SECONDS; i++) {
            ServerScheduler.schedule(1 + 20 * i, () -> {
                for (LivingEntity e : allies) if (e.isAlive()) Balance.regen(e, e.getMaxHealth() * RALLY_SHARE / RALLY_SECONDS);
            });
        }
        CombatFx.play(p, CombatFxPayload.Kind.NOVA, ArsenalHits.packNova(Relic.BANNERBEARER_CAPELET.color, RALLY_RADIUS));
        sound(p, SoundEvents.RAID_HORN.value(), 0.6f, 1.3f);
        sound(p, SoundEvents.BEACON_POWER_SELECT, 0.8f, 1.2f);
    }

    /** The Duskwalker's cloak: the wearer fades, and whatever hunted them loses them until they strike or it wears off. */
    static void vanish(ServerPlayer p) {
        p.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, VANISH_TICKS, 0, false, false, true));
        VANISHED.put(p, p.level().getGameTime() + VANISH_TICKS);
        for (Mob m : p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(24), m -> m.getTarget() == p && !Foes.isBoss(m))) {
            m.setTarget(null);
        }
        burst(p, ParticleTypes.LARGE_SMOKE, 16, 0.5);
        sound(p, SoundEvents.ILLUSIONER_MIRROR_MOVE, 1f, 0.9f);
    }

    /** The Mantle of Dread: a roar that freezes the creatures around in fear (great threats only for a moment). */
    static void dread(ServerPlayer p) {
        for (LivingEntity e : ArsenalHits.foesAround(p, p.position(), DREAD_RADIUS)) {
            int ticks = Foes.isBoss(e) ? DREAD_BOSS_TICKS : DREAD_TICKS;
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, ticks, 3), p);
            e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, ticks, 1), p);
        }
        CombatFx.play(p, CombatFxPayload.Kind.NOVA, ArsenalHits.packNova(Relic.DREAD_MANTLE.color, DREAD_RADIUS));
        sound(p, SoundEvents.RAVAGER_ROAR, 1.2f, 0.7f);
        sound(p, SoundEvents.ENDER_DRAGON_GROWL, 0.5f, 1.4f);
    }

    // ------------------------------------------------------------------ hunting a vanished hunter

    @SubscribeEvent
    static void retarget(LivingChangeTargetEvent event) {
        LivingEntity to = event.getNewAboutToBeSetTarget();
        if (to != null && vanished(to) && !Foes.isBoss(event.getEntity())) event.setCanceled(true);
    }

    // ------------------------------------------------------------------ kills

    @SubscribeEvent
    static void killed(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide || dead instanceof Player) return;
        if (event.getSource().getEntity() instanceof ShadowEntity shadow && shadow.master() instanceof ServerPlayer master
                && Relic.wears(master, Relic.SHADOW_COURT_SIGNET)) {
            SystemAPI.restoreMana(master, SystemAPI.get(master).maxMana() * COURT_MANA);
        }
        if (event.getSource().getEntity() instanceof ServerPlayer p) {
            EnumSet<Relic> worn = Relic.worn(p);
            if (Relic.regalia(worn) >= 3) {
                SystemAPI.restoreMana(p, SystemAPI.get(p).maxMana() * REGALIA_MANA);
                SystemAPI.addExhaustion(p, -REGALIA_FATIGUE);
            }
            if (worn.contains(Relic.HUNTMASTER_FANGS)) {
                long[] st = TROPHIES.computeIfAbsent(p, k -> new long[]{0, 0});
                long now = p.level().getGameTime();
                st[0] = now <= st[1] ? Math.min(TROPHY_MAX, st[0] + 1) : 1;
                st[1] = now + TROPHY_TICKS;
            }
        }
    }

    // ------------------------------------------------------------------ falling

    @SubscribeEvent
    static void fall(LivingFallEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide || !(e instanceof Player) || !Relic.wears(e, Relic.WINDRIDER_FEATHER)) return;
        if (event.getDistance() >= WINDBORNE_FALL) {
            prime(e, Relic.WINDRIDER_FEATHER, WINDBORNE_TICKS);
            burst(e, ParticleTypes.CLOUD, 12, 0.6);
            sound(e, SoundEvents.PHANTOM_FLAP, 0.8f, 1.2f);
        }
        event.setDamageMultiplier(0f);
    }

    // ------------------------------------------------------------------ each second

    @SubscribeEvent
    static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.tickCount % 20 != 0) return;
        EnumSet<Relic> worn = Relic.worn(p);
        long now = p.level().getGameTime();
        // the rhythm fades when the blows stop, and goes with the ring (or with a player object it was not counted on)
        long[] rhythm = RHYTHM_STATE.get(p);
        if (rhythm == null || now > rhythm[1] || !worn.contains(Relic.BEASTCLAW_RING)) {
            RHYTHM_STATE.remove(p);
            rhythm(p, 0);
        }
        speed(p, worn.contains(Relic.GALEWIND_SCARF));
        if (worn.isEmpty()) return;
        if (worn.contains(Relic.GALEWIND_SCARF)) {
            int seconds = p.isSprinting() ? SPRINTED.merge(p, 1, Integer::sum) : 0;
            if (!p.isSprinting()) SPRINTED.remove(p);
            if (seconds >= GALE_SPRINT_SECONDS) prime(p, Relic.GALEWIND_SCARF, GALE_TICKS);
        }
        if (worn.contains(Relic.NIGHTWATCH_TASSEL) && dark(p)) {
            MobEffectInstance sight = p.getEffect(MobEffects.NIGHT_VISION);
            if (sight == null || sight.getDuration() < 240) p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 280, 0, true, false, true));
        }
        if (worn.contains(Relic.PILGRIM_BEADS) && now - HURT.getOrDefault(p, Long.MIN_VALUE / 2) >= PRAYER_AFTER) {
            Balance.regen(p, p.getMaxHealth() * PRAYER);
        }
    }

    // ------------------------------------------------------------------ poison and wither can't take hold

    @SubscribeEvent
    static void effect(MobEffectEvent.Applicable event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide || !(e instanceof Player)) return;
        Holder<MobEffect> effect = event.getEffectInstance().getEffect();
        if ((effect.is(MobEffects.POISON) || effect.is(MobEffects.WITHER) || effect.is(ModEffects.VENOM) || effect.is(ModEffects.HEAVY_VENOM))
                && Relic.wears(e, Relic.SERPENT_SAINT_CUFF)) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    // ------------------------------------------------------------------ light effects

    private static void burst(LivingEntity e, ParticleOptions particle, int count, double spread) {
        if (e.level() instanceof ServerLevel level) {
            level.sendParticles(particle, e.getX(), e.getY() + e.getBbHeight() * 0.6, e.getZ(), count, spread, spread, spread, 0.02);
        }
    }

    private static void sound(LivingEntity e, SoundEvent sound, float volume, float pitch) {
        e.level().playSound(null, e.getX(), e.getY(), e.getZ(), sound, SoundSource.PLAYERS, volume, pitch);
    }
}
