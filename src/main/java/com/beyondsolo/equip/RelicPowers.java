package com.beyondsolo.equip;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ArsenalHits;
import com.beyondsolo.combat.CombatFx;
import com.beyondsolo.combat.DamageElement;
import com.beyondsolo.combat.ElementalHits;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.network.CombatFxPayload;
import com.beyondsolo.quest.situation.Foes;
import com.beyondsolo.shadow.ShadowEntity;
import com.beyondsolo.skill.SkillSounds;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.BalanceHooks;
import com.beyondsolo.system.Exhaustion;
import com.beyondsolo.system.SystemAPI;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;

import java.util.EnumMap;
import java.util.EnumSet;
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

    private RelicPowers() {}

    // ------------------------------------------------------------------ state

    private static final Map<LivingEntity, Map<Relic, Long>> READY = new WeakHashMap<>();
    private static final Map<LivingEntity, Integer> STORM_COUNT = new WeakHashMap<>();
    private static final Map<LivingEntity, Long> VANISHED = new WeakHashMap<>();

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

    /** What a skill's mana or fatigue cost is multiplied by for its caster (the Glutton's Bargain asks more). */
    public static float costFactor(Player p) {
        return Relic.wears(p, Relic.RAVENOUS_AMULET) ? 1f + BARGAIN_COST : 1f;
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

        // the wearer was struck
        if (target instanceof ServerPlayer wearer && wearer.isAlive() && source.getEntity() != null && source.getEntity() != wearer) {
            EnumSet<Relic> worn = Relic.worn(wearer);
            float share = wearer.getHealth() / wearer.getMaxHealth();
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
        if (event.getSource().getEntity() instanceof ServerPlayer p && Relic.regalia(Relic.worn(p)) >= 3) {
            SystemAPI.restoreMana(p, SystemAPI.get(p).maxMana() * REGALIA_MANA);
            SystemAPI.addExhaustion(p, -REGALIA_FATIGUE);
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
