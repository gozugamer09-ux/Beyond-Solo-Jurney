package com.beyondsolo.shadow;

import com.beyondsolo.combat.DamageElement;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.quest.situation.Foes;
import com.beyondsolo.skill.SkillElement;
import com.beyondsolo.util.ServerScheduler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * How each boss shadow's signature move ({@link ShadowArt}) plays out, tick by tick, from the tick it starts (its body
 * starts the boss's own animation of it then) to its {@link ShadowArt#length}. Each lands on the tick the living
 * boss's move did, so the blow comes as the body acts it out.
 *
 * <p>Its blows go through {@link ShadowEntity#artStrike} (its damage, the war-cry and domain bonuses, the boss's
 * element through its master's skills) and only ever land on its foes ({@link ShadowEntity#isFoe}): monsters, what it
 * fights, what goes for its master or the army. What it shows is ink with a bright edge in its rank's colour
 * ({@link ShadowEntity#artFx}): dark power, as the series draws it, never a circle of light under it.</p>
 */
final class ShadowArts {
    /** How long a war cry drives the army on, and how much harder they hit meanwhile. */
    static final int RALLY_TICKS = 120;
    static final float RALLY = 1.25f;

    /** What a move remembers between its ticks. */
    static final class State {
        int tick;
        Vec3 dir = Vec3.ZERO;
        Vec3 from = Vec3.ZERO;
        Vec3 spot = Vec3.ZERO;
        final List<Vec3> spots = new ArrayList<>();
        final List<LivingEntity> foes = new ArrayList<>();
        final Set<Integer> hit = new HashSet<>();
        /** The top of a rise (under any ceiling). */
        Vec3 peak = Vec3.ZERO;
        /** Flying through the air on a path of its own (a leap, a rise and fall): no gravity until it ends. */
        boolean flying;

        void reset() {
            tick = 0;
            dir = Vec3.ZERO;
            from = Vec3.ZERO;
            spot = Vec3.ZERO;
            peak = Vec3.ZERO;
            spots.clear();
            foes.clear();
            hit.clear();
            flying = false;
        }
    }

    /** Its first tick: where it starts from, which way it faces, what it means to hit. */
    static void start(ShadowEntity s, ShadowArt art, @Nullable LivingEntity target, State st) {
        st.reset();
        st.from = s.position();
        st.dir = s.face(target);
        st.spot = target != null ? ground(s, target.position()) : s.position().add(st.dir.scale(6));
    }

    /** One tick of the move ({@code st.tick} counts from 0). */
    static void tick(ShadowEntity s, ShadowArt art, @Nullable LivingEntity target, State st) {
        if (!(s.level() instanceof ServerLevel level)) return;
        int t = st.tick;
        switch (art) {
            case DREAD_SLAM -> {
                if (t == 0) {
                    s.artFx(Kind.PULSE, s.position(), 2f, 1);
                    sound(s, SoundEvents.WARDEN_SONIC_CHARGE, 0.8f, 1.2f);
                }
                if (t == 13) ring(s, s.position(), 4f, 1.5f, art.element, 0.6, 0.2, Kind.SLAM, SoundEvents.GENERIC_EXPLODE.value());
            }
            case QUAKE_SLAM -> {
                if (t == 0) sound(s, SoundEvents.WARDEN_ATTACK_IMPACT, 1f, 0.6f);
                if (t == 14) {
                    float r = 4.5f;
                    ring(s, s.position(), r, 1.6f, art.element, 0.7, 0.35, Kind.SLAM, SoundEvents.GENERIC_EXPLODE.value());
                    s.artFx(Kind.CRACK, s.position(), r, 0);
                    sound(s, SoundEvents.WARDEN_ATTACK_IMPACT, 1.2f, 0.5f);
                }
            }
            case SILK_SNARE -> {
                if (t == 0) sound(s, SoundEvents.SPIDER_AMBIENT, 1.2f, 0.5f);
                if (t == 8) {
                    s.artFx(Kind.FAN, st.spot.add(0, 0.6, 0), 2.5f, 0);
                    for (LivingEntity e : inCone(s, st.dir, 7.5f, 40)) {
                        if (s.artStrike(e, 0.8f, art.element, st.dir.scale(0.2), 0)) Statuses.apply(e, DamageElement.POISON, 20, s);
                        // bound: a boss only slowed
                        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, Foes.isBoss(e) ? 0 : 3));
                        s.artFx(Kind.BIND, e.position(), Math.max(1f, e.getBbWidth()), 60);
                    }
                    sound(s, SoundEvents.SLIME_SQUISH, 1.2f, 0.5f);
                    sound(s, SoundEvents.SPIDER_STEP, 1.2f, 0.4f);
                }
            }
            case RIME_POUNCE -> {
                if (t == 0) sound(s, SoundEvents.WOLF_GROWL, 1.2f, 0.5f);
                if (t == 6) takeOff(s, st, st.spot);
                if (t >= 6 && t < 17) fly(s, st, (t - 5) / 11f, 2.2);
                if (t == 17) {
                    land(s, st);
                    ring(s, s.position(), 3f, 1.7f, art.element, 0.5, 0.25, Kind.SLAM, SoundEvents.PLAYER_ATTACK_STRONG);
                    for (LivingEntity e : around(s, s.position(), 3f)) e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1));
                    burst(level, ParticleTypes.SNOWFLAKE, s.position().add(0, 0.4, 0), 40, 1.6, 0.3, 0.08);
                    sound(s, SoundEvents.GLASS_BREAK, 1f, 0.6f);
                }
            }
            case SHADE_CHARGE -> {
                if (t == 0) {
                    double run = Mth.clamp(horizontal(s, target) + 4, 6, 11);
                    st.spot = s.position().add(st.dir.scale(run));
                    sound(s, SoundEvents.WITHER_SKELETON_AMBIENT, 1.2f, 0.5f);
                }
                if (t >= 7 && t <= 20) {
                    s.faceDir(st.dir);
                    s.move(MoverType.SELF, st.dir.scale(st.from.distanceTo(st.spot) / 14));
                    for (LivingEntity e : touching(s, 0.8)) {
                        if (st.hit.add(e.getId()) && s.artStrike(e, 1.8f, art.element, st.dir.scale(1.0), 0.3)) {
                            s.artFx(Kind.SLASH, e.position(), 2.2f, 0);
                            sound(s, SoundEvents.PLAYER_ATTACK_SWEEP, 1.2f, 0.6f);
                        }
                    }
                    if (t % 3 == 0) sound(s, SoundEvents.RAVAGER_STEP, 0.8f, 0.8f);
                }
                if (t == 21) s.artFx(Kind.DASH, st.from, 1f, 0);
            }
            case STORM_SIGIL -> {
                if (t == 0) {
                    for (LivingEntity e : pick(s, target, 16, 3)) st.spots.add(ground(s, e.position()));
                    if (st.spots.isEmpty()) st.spots.add(st.spot);
                    for (Vec3 p : st.spots) s.artFx(Kind.CAST, p, 2.5f, 0);
                    sound(s, SoundEvents.EVOKER_PREPARE_SUMMON, 1.2f, 1.3f);
                }
                if (t == 24) {
                    for (Vec3 p : st.spots) {
                        s.artFx(Kind.THUNDER, p, 2.5f, 0);
                        for (LivingEntity e : around(s, p, 2.5f)) if (st.hit.add(e.getId())) s.artStrike(e, 1.3f, art.element, Vec3.ZERO, 0.3);
                    }
                    sound(s, SoundEvents.LIGHTNING_BOLT_IMPACT, 1f, 1.4f);
                }
            }
            case BLACKFLAME_BREATH -> {
                if (t == 0) sound(s, SoundEvents.ENDER_DRAGON_GROWL, 0.9f, 1.4f);
                if (t >= 16 && t <= 44) {
                    if (target != null && target.isAlive()) {
                        // the breath follows its foe, slowly
                        Vec3 want = flat(target.position().subtract(s.position()), st.dir);
                        st.dir = st.dir.add(want.subtract(st.dir).scale(0.05)).normalize();
                    }
                    s.faceDir(st.dir);
                    Vec3 mouth = s.position().add(st.dir.scale(s.getBbWidth() * 0.9)).add(0, s.getBbHeight() * 0.42, 0);
                    for (int k = 0; k < 6; k++) {
                        double ang = (s.getRandom().nextDouble() * 2 - 1) * 30 * Mth.DEG_TO_RAD;
                        Vec3 v = st.dir.yRot((float) ang).add(0, -0.1, 0).normalize();
                        double speed = 0.3 + s.getRandom().nextDouble() * 0.4;
                        // black fire: smoke and ink, its rank's colour only at the edge (embers, the rolling flames)
                        level.sendParticles(ParticleTypes.LARGE_SMOKE, mouth.x, mouth.y, mouth.z, 0, v.x, v.y, v.z, speed);
                        if (k % 2 == 0) level.sendParticles(ParticleTypes.SQUID_INK, mouth.x, mouth.y, mouth.z, 0, v.x, v.y + 0.05, v.z, speed * 0.7);
                        else level.sendParticles(s.dust(1.2f), mouth.x + v.x * 2, mouth.y + v.y * 2, mouth.z + v.z * 2, 1, 0.3, 0.2, 0.3, 0);
                    }
                    if ((t - 16) % 8 == 0) s.artFx(Kind.WAVE, s.position().add(st.dir.scale(7.5)), 3f, 0);
                    if (t % 4 == 0) {
                        for (LivingEntity e : inCone(s, st.dir, 7.5f, 30)) {
                            e.invulnerableTime = 0;
                            if (s.artStrike(e, 0.22f, art.element, Vec3.ZERO, 0)) e.igniteForSeconds(2);
                        }
                        sound(s, SoundEvents.BLAZE_SHOOT, 0.8f, 0.6f);
                    }
                }
            }
            case VENOM_LUNGE -> {
                if (t == 0) sound(s, SoundEvents.CAT_HISS, 1.2f, 0.5f);
                if (t >= 10 && t <= 15) {
                    s.faceDir(st.dir);
                    s.move(MoverType.SELF, st.dir.scale(1.2));
                    // its head is out in front of its coils
                    AABB jaws = s.getBoundingBox().move(st.dir.scale(s.getBbWidth() * 0.6)).inflate(0.8, 0, 0.8);
                    for (LivingEntity e : s.level().getEntitiesOfClass(LivingEntity.class, jaws, s::isFoe)) {
                        if (st.hit.add(e.getId()) && s.artStrike(e, 1.7f, art.element, st.dir.scale(0.8), 0.25)) {
                            Statuses.apply(e, DamageElement.POISON, 25, s);
                            s.artFx(Kind.SPLASH, e.position().add(0, e.getBbHeight() * 0.5, 0), 1.6f, 1);
                        }
                    }
                    if (t == 11) sound(s, SoundEvents.PLAYER_ATTACK_STRONG, 1.2f, 0.6f);
                }
                if (t == 16) s.artFx(Kind.DASH, st.from, 1f, 0);
            }
            case WAR_CRY -> {
                if (t == 3 || t == 7) sound(s, SoundEvents.WARDEN_HEARTBEAT, 1.5f, 0.6f);
                if (t == 12) {
                    sound(s, SoundEvents.RAVAGER_ROAR, 2f, 0.7f);
                    s.artFx(Kind.ROAR, s.position(), 8f, 0);
                    for (LivingEntity e : around(s, s.position(), 8f)) {
                        e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
                        // the monsters near turn on it and stay on it while they are slowed, though the army it
                        // drives on strikes them; a boss pays it no heed
                        if (e instanceof Mob m && !Foes.isBoss(e)) com.beyondsolo.combat.Taunts.hold(m, s, 60);
                        if (e.distanceTo(s) <= 4 + s.getBbWidth() / 2) s.artStrike(e, 0.5f, art.element, away(s, e, 0.6), 0.2);
                    }
                    rally(s);
                }
            }
            case MOLTEN_STOMP -> {
                if (t == 0) sound(s, SoundEvents.RAVAGER_STEP, 2f, 0.5f);
                if (t == 22) {
                    float r = 5f;
                    for (LivingEntity e : ring(s, s.position(), r, 1.6f, art.element, 0.6, 0.3, Kind.SLAM, SoundEvents.GENERIC_EXPLODE.value())) {
                        e.igniteForSeconds(3);
                    }
                    s.artFx(Kind.CRACK, s.position(), r, 0);
                    for (int k = 0; k < 18; k++) {
                        double a = k * Math.PI * 2 / 18, d = 1.5 + s.getRandom().nextDouble() * (r - 1.5);
                        double x = s.getX() + Math.cos(a) * d, z = s.getZ() + Math.sin(a) * d;
                        level.sendParticles(s.dust(1.5f), x, s.getY() + 0.3, z, 2, 0.15, 0.2, 0.15, 0);
                        level.sendParticles(ParticleTypes.LARGE_SMOKE, x, s.getY() + 0.2, z, 1, 0.1, 0.1, 0.1, 0.03);
                    }
                }
            }
            case GORE_CHARGE -> {
                if (t == 0) {
                    double run = Mth.clamp(horizontal(s, target) + 5, 8, 14);
                    st.spot = s.position().add(st.dir.scale(run));
                    sound(s, SoundEvents.RAVAGER_ROAR, 1.5f, 0.8f);
                }
                if (t < 14 && t % 4 == 0) dust(s, s.position(), 1.2f, 6);
                if (t == 14) s.artFx(Kind.WAVE, st.spot, 2.5f, 2);
                if (t >= 14 && t <= 31) {
                    s.faceDir(st.dir);
                    s.move(MoverType.SELF, st.dir.scale(st.from.distanceTo(st.spot) / 18));
                    Vec3 side = new Vec3(-st.dir.z, 0, st.dir.x);
                    for (LivingEntity e : touching(s, 1.0)) {
                        if (!st.hit.add(e.getId())) continue;
                        // thrown aside off its horns
                        double sign = e.position().subtract(s.position()).dot(side) >= 0 ? 1 : -1;
                        s.artStrike(e, 2.0f, art.element, side.scale(1.2 * sign).add(st.dir.scale(0.6)), 0.5);
                    }
                    if (t % 3 == 0) {
                        dust(s, s.position(), 1.4f, 8);
                        sound(s, SoundEvents.RAVAGER_STEP, 1f, 0.7f);
                    }
                }
            }
            case ICE_SPEARS -> {
                if (t == 0) {
                    for (LivingEntity e : pick(s, target, 16, 3)) st.foes.add(e);
                    sound(s, SoundEvents.GLASS_BREAK, 1f, 0.7f);
                }
                if (t == 10 || t == 18 || t == 26) {
                    int k = (t - 10) / 8;
                    Vec3 aim = st.foes.isEmpty() ? st.spot : st.foes.get(k % st.foes.size()).position();
                    // a foe thrown at again: where it may step
                    if (k >= st.foes.size()) aim = aim.add(s.getRandom().nextGaussian() * 2.2, 0, s.getRandom().nextGaussian() * 2.2);
                    Vec3 p = ground(s, aim);
                    st.spots.add(p);
                    s.artFx(Kind.ARROW, p.add(0, 0.2, 0), 1.6f, 24);
                    sound(s, SoundEvents.TRIDENT_THROW.value(), 1.2f, 1.2f);
                }
                if (t == 20 || t == 28 || t == 36) {
                    Vec3 p = st.spots.get((t - 20) / 8);
                    for (LivingEntity e : around(s, p, 2f)) {
                        if (s.artStrike(e, 1.2f, art.element, Vec3.ZERO, 0.2)) e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 1));
                    }
                    s.artFx(Kind.SPLASH, p.add(0, 0.3, 0), 2f, 1);
                    burst(level, ParticleTypes.SNOWFLAKE, p.add(0, 0.4, 0), 18, 0.8, 0.3, 0.06);
                    sound(s, SoundEvents.GLASS_BREAK, 1f, 1.2f);
                }
            }
            case BLOOD_FRENZY -> {
                if (t == 0) {
                    for (LivingEntity e : pick(s, target, 14, 4)) st.foes.add(e);
                    sound(s, SoundEvents.WOLF_GROWL, 1.5f, 0.4f);
                }
                if (t >= 6 && (t - 6) % 16 == 0 && (t - 6) / 16 < 4) {
                    LivingEntity prey = alive(st.foes, (t - 6) / 16);
                    if (prey != null) rushThrough(s, st, prey, 2.5, 0.55f, art.element, Kind.CLAW);
                }
            }
            case SKYFALL -> {
                if (t == 0) sound(s, SoundEvents.ENDER_DRAGON_FLAP, 1.5f, 0.6f);
                if (t == 2) {
                    // up six blocks, or as far as a ceiling lets it
                    st.peak = st.from.add(0, room(s, 6), 0);
                    takeOff(s, st, st.peak);
                }
                if (t >= 2 && t <= 14) hold(s, st.from.lerp(st.peak, (t - 2) / 12.0));
                if (t > 14 && t < 30) hold(s, st.peak);
                if (t == 22) {
                    st.spot = ground(s, target != null && target.isAlive() ? target.position() : st.spot);
                    s.artFx(Kind.PULSE, st.spot, 4f, 1);
                }
                if (t >= 30 && t < 40) {
                    double k = (t - 29) / 10.0;
                    hold(s, st.peak.lerp(st.spot, k * k));
                    if (t > 30) s.faceDir(flat(st.spot.subtract(s.position()), st.dir));
                }
                if (t == 40) {
                    land(s, st);
                    s.artFx(Kind.THUNDER, s.position(), 4f, 0);
                    ring(s, s.position(), 4f, 1.9f, art.element, 0.6, 0.35, Kind.SLAM, SoundEvents.LIGHTNING_BOLT_THUNDER);
                }
            }
            case PILLARS -> {
                if (t == 0) {
                    for (LivingEntity e : pick(s, target, 16, 3)) st.spots.add(ground(s, e.position()));
                    if (st.spots.isEmpty()) st.spots.add(st.spot);
                    for (Vec3 p : st.spots) s.artFx(Kind.PILLAR, p, 2.4f, 22);
                    sound(s, SoundEvents.BEACON_POWER_SELECT, 1.2f, 0.5f);
                }
                if (t == 22) {
                    for (Vec3 p : st.spots) {
                        for (LivingEntity e : around(s, p, 2.4f)) if (st.hit.add(e.getId())) s.artStrike(e, 1.3f, art.element, Vec3.ZERO, 0.4);
                    }
                    sound(s, SoundEvents.GENERIC_EXPLODE.value(), 0.6f, 1.4f);
                }
            }
            case FEATHER_STORM -> {
                if (t == 0) {
                    for (LivingEntity e : pick(s, target, 14, 3)) st.spots.add(e.position());
                    if (st.spots.isEmpty()) st.spots.add(st.spot);
                    sound(s, SoundEvents.ENDER_DRAGON_FLAP, 1.2f, 1.3f);
                }
                if (t == 8 || t == 16 || t == 24) {
                    int row = (t - 8) / 8;
                    st.foes.clear();
                    for (Vec3 at : st.spots) {
                        Vec3 d = flat(at.subtract(s.position()), st.dir);
                        Vec3 p = ground(s, at.add(d.scale((row - 1) * 1.6)));
                        s.artFx(Kind.FAN, p.add(0, 0.3, 0), 1.6f, 0);
                    }
                    sound(s, SoundEvents.ARROW_SHOOT, 1.2f, 1.4f);
                }
                if (t == 12 || t == 20 || t == 28) {
                    int row = (t - 12) / 8;
                    Set<Integer> once = new HashSet<>();
                    for (Vec3 at : st.spots) {
                        Vec3 d = flat(at.subtract(s.position()), st.dir);
                        Vec3 p = ground(s, at.add(d.scale((row - 1) * 1.6)));
                        for (LivingEntity e : around(s, p, 2f)) if (once.add(e.getId())) s.artStrike(e, 0.55f, art.element, d.scale(0.3), 0.1);
                    }
                }
            }
            case UNSEEN_GRASP -> {
                if (t == 0) sound(s, SoundEvents.EVOKER_PREPARE_WOLOLO, 1.5f, 0.5f);
                if (t == 6) {
                    for (LivingEntity e : around(s, s.position(), 10f)) {
                        if (heavy(e)) continue;
                        st.foes.add(e);
                        s.artFxOn(e, Kind.GRASP, holder(s), Math.max(0.45f, e.getBbWidth() * 0.75f), 26);
                    }
                    sound(s, SoundEvents.RESPAWN_ANCHOR_CHARGE, 1f, 0.8f);
                }
                if (t > 6 && t <= 26) {
                    for (LivingEntity e : st.foes) {
                        if (!e.isAlive()) continue;
                        Vec3 in = s.position().subtract(e.position()).multiply(1, 0, 1);
                        double gap = in.length() - (s.getBbWidth() + e.getBbWidth()) / 2 - 0.6;
                        if (gap <= 0) {
                            e.setDeltaMovement(0, e.getDeltaMovement().y, 0);
                        } else {
                            Vec3 v = in.normalize().scale(Math.min(0.5, gap * 0.5));
                            e.setDeltaMovement(v.x, Math.max(e.getDeltaMovement().y, 0.02), v.z);
                        }
                        e.hurtMarked = true;
                    }
                }
                if (t == 30) {
                    for (LivingEntity e : st.foes) if (e.isAlive()) s.artFxOn(e, Kind.GRASP, holder(s), 0, 0);
                    ring(s, s.position(), 3.5f, 1.6f, art.element, 0.2, -0.3, Kind.SLAM, SoundEvents.WARDEN_ATTACK_IMPACT);
                }
            }
            case ACID_SPIT -> {
                if (t == 0) {
                    for (LivingEntity e : pick(s, target, 14, 3)) {
                        // a little ahead of where it runs
                        st.spots.add(ground(s, e.position().add(e.getDeltaMovement().multiply(6, 0, 6))));
                    }
                    if (st.spots.isEmpty()) st.spots.add(st.spot);
                    sound(s, SoundEvents.LLAMA_SPIT, 1.2f, 0.4f);
                }
                if (t >= 8 && t < 26) {
                    float u = (t - 7) / 18f;
                    Vec3 mouth = s.position().add(st.dir.scale(s.getBbWidth() * 0.5)).add(0, s.getBbHeight() * 0.8, 0);
                    for (Vec3 p : st.spots) {
                        Vec3 at = mouth.lerp(p, u).add(0, 6 * u * (1 - u), 0);
                        level.sendParticles(ParticleTypes.SQUID_INK, at.x, at.y, at.z, 2, 0.08, 0.08, 0.08, 0);
                        level.sendParticles(s.dust(1.3f), at.x, at.y, at.z, 1, 0.06, 0.06, 0.06, 0);
                    }
                }
                if (t == 26) {
                    for (Vec3 p : st.spots) {
                        for (LivingEntity e : around(s, p, 2.4f)) {
                            if (s.artStrike(e, 1.1f, art.element, Vec3.ZERO, 0.1)) Statuses.apply(e, DamageElement.POISON, 20, s);
                        }
                        s.artFx(Kind.SPLASH, p.add(0, 0.3, 0), 2.4f, 1);
                        burst(level, ParticleTypes.SQUID_INK, p.add(0, 0.3, 0), 14, 0.9, 0.2, 0.1);
                    }
                    sound(s, SoundEvents.SLIME_SQUISH, 1.2f, 0.5f);
                }
            }
            case KINGS_RUSH -> {
                if (t == 0) {
                    for (LivingEntity e : pick(s, target, 12, 3)) st.foes.add(e);
                    sound(s, SoundEvents.PHANTOM_FLAP, 1.2f, 0.5f);
                }
                if (t == 10 || t == 16 || t == 22) {
                    LivingEntity prey = alive(st.foes, (t - 10) / 6);
                    if (prey != null) {
                        for (LivingEntity e : rushThrough(s, st, prey, 3, 0.65f, art.element, Kind.CLAW)) Statuses.apply(e, DamageElement.POISON, 10, s);
                    }
                }
            }
            case SPEAR_LANCE -> {
                if (t == 0) sound(s, SoundEvents.TRIDENT_RETURN, 1.2f, 0.5f);
                if (t == 20) {
                    Vec3 end = s.position().add(st.dir.scale(12));
                    s.artFx(Kind.WAVE, end, 2f, 1);
                    for (LivingEntity e : onLine(s, s.position(), st.dir, 12, 1.3)) s.artStrike(e, 1.6f, art.element, Vec3.ZERO, 0.6);
                    sound(s, SoundEvents.TRIDENT_THROW.value(), 1.5f, 0.5f);
                    sound(s, SoundEvents.EVOKER_FANGS_ATTACK, 1.2f, 0.6f);
                }
            }
            case SENTENCE -> {
                if (t == 0) {
                    s.artFx(Kind.CLEAVE, st.spot, 5f, 22);
                    sound(s, SoundEvents.BEACON_ACTIVATE, 1f, 0.4f);
                }
                if (t == 22) {
                    ring(s, st.spot, 3f, 2.0f, art.element, 0.4, 0.3, Kind.SLAM, SoundEvents.WARDEN_ATTACK_IMPACT);
                    s.artFx(Kind.CRACK, st.spot, 3f, 0);
                }
            }
            case WITHER_VOLLEY -> {
                if (t == 0) for (LivingEntity e : pick(s, target, 14, 3)) st.foes.add(e);
                if (t == 6 || t == 12 || t == 18) {
                    LivingEntity prey = alive(st.foes, (t - 6) / 6);
                    if (prey != null) {
                        Vec3 at = prey.position().add(0, prey.getBbHeight() * 0.5, 0);
                        s.artFx(Kind.BOLT, at, 0.5f, 0);
                        burst(level, ParticleTypes.SMOKE, at, 10, 0.3, 0.3, 0.02);
                        if (s.artStrike(prey, 0.6f, art.element, Vec3.ZERO, 0.1)) prey.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 1));
                    }
                    sound(s, SoundEvents.WITHER_SHOOT, 0.8f, 0.8f);
                }
            }
            case SONIC_BOOM -> {
                if (t == 0) sound(s, SoundEvents.WARDEN_SONIC_CHARGE, 1.5f, 1f);
                if (t < 34 && target != null && target.isAlive()) st.dir = s.face(target);
                if (t == 34) {
                    Vec3 eye = s.position().add(0, s.getBbHeight() * 0.6, 0);
                    Vec3 aim = target != null && target.isAlive() ? target.position().add(0, target.getBbHeight() * 0.5, 0).subtract(eye).normalize() : st.dir;
                    // the warden's rings, drawn in its rank's colour (one hue a moment)
                    for (int k = 1; k <= 15; k++) ringAcross(level, s, eye.add(aim.scale(k)), aim, 0.5 + 0.05 * k, 14);
                    s.artFx(Kind.ROAR, eye, 1.2f, 0);
                    s.artFx(Kind.WAVE, eye.add(aim.scale(15)).subtract(0, s.getBbHeight() * 0.6, 0), 1.6f, 3);
                    for (LivingEntity e : onLine(s, eye.subtract(0, 0.6, 0), aim, 15, 1.1)) s.artStrike(e, 2.0f, art.element, flat(aim, st.dir).scale(1.5), 0.3);
                    sound(s, SoundEvents.WARDEN_SONIC_BOOM, 2f, 1f);
                }
            }
            case ABYSSAL_GAZE -> {
                if (t == 0) sound(s, SoundEvents.GUARDIAN_ATTACK, 1f, 0.8f);
                if (target != null && target.isAlive() && t % 10 == 0 && t < 30) {
                    s.artFx(Kind.BEAM, target.position().add(0, target.getBbHeight() * 0.5, 0), 0.3f, 10);
                }
                if (t == 30 && target != null && target.isAlive() && s.isFoe(target) && s.distanceTo(target) < 20 && s.getSensing().hasLineOfSight(target)) {
                    s.artStrike(target, 1.8f, art.element, Vec3.ZERO, 0.1);
                    s.artFx(Kind.SPLASH, target.position().add(0, target.getBbHeight() * 0.5, 0), 1.6f, 1);
                    sound(s, SoundEvents.GUARDIAN_HURT, 1f, 0.6f);
                }
            }
            case DRAGON_BREATH -> {
                if (t == 0) sound(s, SoundEvents.ENDER_DRAGON_SHOOT, 1f, 0.8f);
                if (t == 4) {
                    Vec3 at = st.spot;
                    s.artFx(Kind.SHOT, at.add(0, 0.4, 0), 0.6f, 0);
                    s.artFx(Kind.MIST, at, 3f, 60);
                    // a cloud that lingers where it fell, after the dragon has turned away
                    for (int k = 0; k < 6; k++) {
                        int pulse = k;
                        ServerScheduler.schedule(6 + 10 * k, () -> {
                            if (!s.isAlive() || s.isRemoved()) return;
                            burst(level, s.dust(1.8f), at.add(0, 0.5, 0), 16, 1.6, 0.4, 0);
                            burst(level, ParticleTypes.SQUID_INK, at.add(0, 0.3, 0), 6, 1.4, 0.2, 0.01);
                            for (LivingEntity e : around(s, at, 3f)) {
                                e.invulnerableTime = 0;
                                s.artStrike(e, 0.3f, ShadowArt.DRAGON_BREATH.element, Vec3.ZERO, 0);
                            }
                            if (pulse == 0) sound(s, SoundEvents.DRAGON_FIREBALL_EXPLODE, 0.8f, 0.8f);
                        });
                    }
                }
            }
        }
        st.tick++;
    }

    /** It ends (or is cut off): back on its feet, or in the air for a flier. */
    static void end(ShadowEntity s, State st) {
        if (st.flying) land(s, st);
    }

    // ================================================================ shapes

    /** Everything round {@code at} within {@code r} (and its own half width): struck, pushed away and lifted; the effect shown there. */
    private static List<LivingEntity> ring(ShadowEntity s, Vec3 at, float r, float factor, SkillElement element, double push, double lift,
                                           Kind fx, SoundEvent sound) {
        List<LivingEntity> struck = new ArrayList<>();
        for (LivingEntity e : around(s, at, r)) {
            Vec3 out = flat(e.position().subtract(at), Vec3.ZERO).scale(push);
            if (s.artStrike(e, factor, element, out, lift)) struck.add(e);
        }
        s.artFx(fx, at, r, 0);
        s.level().playSound(null, at.x, at.y, at.z, sound, SoundSource.NEUTRAL, 0.9f, 0.6f);
        return struck;
    }

    /** Its foes within {@code r} of {@code at} (by their edge, across the ground; of its own edge, round itself). */
    static List<LivingEntity> around(ShadowEntity s, Vec3 at, float r) {
        float reach = at.distanceToSqr(s.position()) < 0.01 ? r + s.getBbWidth() / 2 : r;
        return s.level().getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(reach + 2, 3, reach + 2),
                e -> s.isFoe(e) && e.position().subtract(at).horizontalDistance() <= reach + e.getBbWidth() / 2 && Math.abs(e.getY() - at.y) < 3);
    }

    /** Its foes in a cone in front of it. */
    private static List<LivingEntity> inCone(ShadowEntity s, Vec3 dir, float length, float halfDeg) {
        double cos = Math.cos(halfDeg * Mth.DEG_TO_RAD);
        float range = length + s.getBbWidth() / 2;
        Vec3 from = s.position();
        return s.level().getEntitiesOfClass(LivingEntity.class, new AABB(from, from).inflate(range + 1, 3, range + 1), e -> {
            if (!s.isFoe(e)) return false;
            Vec3 to = e.position().subtract(from).multiply(1, 0, 1);
            double d = to.length();
            if (d > range + e.getBbWidth() / 2) return false;
            return d < s.getBbWidth() / 2 + 0.5 || to.normalize().dot(dir) >= cos;
        });
    }

    /** Its foes along a line from {@code from}, {@code length} long and {@code width} to each side. */
    private static List<LivingEntity> onLine(ShadowEntity s, Vec3 from, Vec3 dir, double length, double width) {
        Vec3 to = from.add(dir.scale(length));
        return s.level().getEntitiesOfClass(LivingEntity.class, new AABB(from, to).inflate(width + 1, 2.5, width + 1), e -> {
            if (!s.isFoe(e)) return false;
            Vec3 mid = e.position().add(0, e.getBbHeight() * 0.5, 0);
            double along = Mth.clamp(mid.subtract(from).dot(dir), 0, length);
            Vec3 near = from.add(dir.scale(along));
            Vec3 off = mid.subtract(near);
            return off.horizontalDistance() <= width + e.getBbWidth() / 2 && Math.abs(off.y) <= 2 + e.getBbHeight() / 2;
        });
    }

    /** Its foes its body touches now. */
    private static List<LivingEntity> touching(ShadowEntity s, double grow) {
        return s.level().getEntitiesOfClass(LivingEntity.class, s.getBoundingBox().inflate(grow, 0.2, grow), s::isFoe);
    }

    /**
     * Up to {@code max} foes within {@code reach} (and in sight): the one it fights first, then the nearest. Fewer foes
     * than that: the same ones come round again.
     */
    private static List<LivingEntity> pick(ShadowEntity s, @Nullable LivingEntity first, float reach, int max) {
        List<LivingEntity> out = new ArrayList<>();
        if (first != null && first.isAlive() && s.isFoe(first)) out.add(first);
        List<LivingEntity> near = s.level().getEntitiesOfClass(LivingEntity.class, s.getBoundingBox().inflate(reach, 6, reach),
                e -> e != first && s.isFoe(e) && s.getSensing().hasLineOfSight(e));
        near.sort(Comparator.comparingDouble(s::distanceToSqr));
        for (LivingEntity e : near) {
            if (out.size() >= max) break;
            out.add(e);
        }
        return out;
    }

    /** The {@code k}th of {@code foes} (round again when fewer) still alive, or any one of them that is. */
    private static @Nullable LivingEntity alive(List<LivingEntity> foes, int k) {
        if (foes.isEmpty()) return null;
        LivingEntity e = foes.get(k % foes.size());
        if (e.isAlive()) return e;
        for (LivingEntity o : foes) if (o.isAlive()) return o;
        return null;
    }

    /**
     * Through {@code prey} in a blink, on past it by {@code beyond} blocks (short of any wall): everything on the way
     * struck once, a mark of {@code mark} on each. Returns who was struck.
     */
    private static List<LivingEntity> rushThrough(ShadowEntity s, State st, LivingEntity prey, double beyond, float factor, SkillElement element,
                                                  Kind mark) {
        Vec3 start = s.position();
        Vec3 dir = flat(prey.position().subtract(start), st.dir);
        double length = Mth.clamp(prey.position().subtract(start).horizontalDistance() + beyond, 3, 16);
        // as far as the way is clear
        Vec3 end = start;
        for (double d = 0.5; d <= length; d += 0.5) {
            Vec3 at = start.add(dir.scale(d));
            if (!s.level().noCollision(s, s.getBoundingBox().move(at.subtract(s.position())))) break;
            end = at;
        }
        List<LivingEntity> struck = new ArrayList<>();
        for (LivingEntity e : onLine(s, start, dir, start.distanceTo(end) + 1, 1.2)) {
            if (s.artStrike(e, factor, element, dir.scale(0.5), 0.2)) {
                struck.add(e);
                s.artFx(mark, e.position().add(0, e.getBbHeight() * 0.55, 0), 2.2f, 0);
            }
        }
        s.faceDir(dir);
        s.teleportTo(end.x, end.y, end.z);
        s.getNavigation().stop();
        s.artFx(Kind.DASH, start, 1f, 0);
        st.dir = dir;
        sound(s, SoundEvents.PLAYER_ATTACK_STRONG, 1.2f, 0.6f);
        sound(s, SoundEvents.PHANTOM_BITE, 0.8f, 0.7f);
        return struck;
    }

    // ================================================================ moving on a path of its own

    private static void takeOff(ShadowEntity s, State st, Vec3 to) {
        st.from = s.position();
        st.spot = to;
        st.flying = true;
        s.setNoGravity(true);
        s.getNavigation().stop();
        sound(s, SoundEvents.RAVAGER_STEP, 1.2f, 0.6f);
    }

    /** Along its leap, {@code u} of the way (0 to 1), arcing {@code height} over the line. */
    private static void fly(ShadowEntity s, State st, float u, double height) {
        u = Mth.clamp(u, 0, 1);
        Vec3 at = st.from.lerp(st.spot, u).add(0, 4 * height * u * (1 - u), 0);
        s.faceDir(flat(st.spot.subtract(st.from), st.dir));
        hold(s, at);
    }

    /** Toward {@code at} along its path, as far as the blocks let it (never into a wall or a ceiling). */
    private static void hold(ShadowEntity s, Vec3 at) {
        s.setDeltaMovement(Vec3.ZERO);
        s.move(MoverType.SELF, at.subtract(s.position()));
        s.setDeltaMovement(Vec3.ZERO);
        s.fallDistance = 0;
    }

    /** How high it can rise from where it stands, up to {@code max} blocks, before its head meets a ceiling. */
    private static double room(ShadowEntity s, double max) {
        double h = 0;
        for (double d = 0.5; d <= max; d += 0.5) {
            if (!s.level().noCollision(s, s.getBoundingBox().move(0, d, 0))) break;
            h = d;
        }
        return h;
    }

    private static void land(ShadowEntity s, State st) {
        st.flying = false;
        s.setNoGravity(s.airborne());
        s.setDeltaMovement(Vec3.ZERO);
        s.fallDistance = 0;
    }

    // ================================================================ small things

    /** The top of the floor under {@code p} (looking up to 6 blocks down), or {@code p} itself over a drop. */
    static Vec3 ground(ShadowEntity s, Vec3 p) {
        BlockPos at = BlockPos.containing(p).above();
        for (int dy = 0; dy < 7; dy++, at = at.below()) {
            BlockPos floor = at.below();
            if (!s.level().getBlockState(floor).getCollisionShape(s.level(), floor).isEmpty() && s.level().getBlockState(at).isAir()) {
                return new Vec3(p.x, at.getY(), p.z);
            }
        }
        return p;
    }

    /** {@code v} across the ground, made one long ({@code fallback} if it has no length). */
    static Vec3 flat(Vec3 v, Vec3 fallback) {
        Vec3 f = v.multiply(1, 0, 1);
        return f.lengthSqr() < 1e-6 ? fallback : f.normalize();
    }

    private static double horizontal(ShadowEntity s, @Nullable LivingEntity target) {
        return target == null ? 6 : target.position().subtract(s.position()).horizontalDistance();
    }

    private static Vec3 away(ShadowEntity s, LivingEntity e, double strength) {
        return flat(e.position().subtract(s.position()), Vec3.ZERO).scale(strength);
    }

    /** A boss, or anything too big for a hand to drag. */
    private static boolean heavy(LivingEntity e) {
        return Foes.isBoss(e) || e.getBbWidth() > 2.0f || e.getBbHeight() > 3.2f;
    }

    /** A {@link Kind#GRASP}'s point: the holder's entity id, split so a float carries it exactly. */
    private static Vec3 holder(ShadowEntity s) {
        return new Vec3(s.getId() >>> 12, s.getId() & 0xFFF, 0);
    }

    /** The war cry: every shadow of its master's near it (itself too) hits harder for a while. */
    private static void rally(ShadowEntity s) {
        long until = s.level().getGameTime() + RALLY_TICKS;
        java.util.UUID owner = s.getOwnerUUID();
        if (owner == null) return;
        for (ShadowEntity o : s.level().getEntitiesOfClass(ShadowEntity.class, s.getBoundingBox().inflate(12),
                o -> owner.equals(o.getOwnerUUID()) && o.isAlive())) {
            o.rallyUntil = until;
            if (o != s) o.artFxOn(o, Kind.PULSE, o.position(), 1.2f, 1);
        }
    }

    private static void dust(ShadowEntity s, Vec3 at, float r, int count) {
        if (!(s.level() instanceof ServerLevel level)) return;
        var floor = level.getBlockState(BlockPos.containing(at).below());
        if (floor.isAir()) return;
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, floor), at.x, at.y + 0.1, at.z, count, r * 0.5, 0.1, r * 0.5, 0.1);
    }

    /** A ring of specks of its rank's colour standing across {@code axis} round {@code at}: a sound wave seen going by. */
    private static void ringAcross(ServerLevel level, ShadowEntity s, Vec3 at, Vec3 axis, double r, int n) {
        Vec3 u = axis.cross(new Vec3(0, 1, 0));
        u = u.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : u.normalize();
        Vec3 v = axis.cross(u).normalize();
        var dust = s.dust(1.7f);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            Vec3 p = at.add(u.scale(Math.cos(a) * r)).add(v.scale(Math.sin(a) * r));
            level.sendParticles(dust, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    private static void burst(ServerLevel level, ParticleOptions type, Vec3 at, int count, double spread, double up, double speed) {
        level.sendParticles(type, at.x, at.y, at.z, count, spread, up, spread, speed);
    }

    private static void sound(ShadowEntity s, SoundEvent sound, float volume, float pitch) {
        s.level().playSound(null, s.getX(), s.getY(), s.getZ(), sound, SoundSource.NEUTRAL, volume * 0.8f, pitch);
    }

    private static void sound(ShadowEntity s, net.minecraft.core.Holder<SoundEvent> sound, float volume, float pitch) {
        sound(s, sound.value(), volume, pitch);
    }

    private ShadowArts() {}
}
