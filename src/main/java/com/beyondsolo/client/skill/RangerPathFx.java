package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.RangerPath;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The ranger subclasses' things, made solid: a repeating crossbow on a tripod that turns to what it shoots, a python
 * risen out of the ground coiled round a foe, a spiked log swinging under a frame of two trestles, a kite flying high over
 * a foe on a copper wire that brings the lightning down, and a bow taller than a house drawn over the archer. Drawn for
 * {@link SkillWorldFx} like {@link GuardianFx}: positions are relative to the pose's origin, which sits at {@code at}.
 */
final class RangerPathFx {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Solids.Mat WOOD = new Solids.Mat(Solids.BARK, false, 0x7A5A3A);
    private static final Solids.Mat DARK_WOOD = new Solids.Mat(Solids.BARK, false, 0x4A3424);
    private static final Solids.Mat LOG = new Solids.Mat(Solids.BARK, false, 0x6A4A2A);
    private static final Solids.Mat ROPE = new Solids.Mat(Solids.CLOTH, false, 0xB89A6A);
    private static final Solids.Mat IRON = new Solids.Mat(Solids.METAL, false, 0x4A4E56);
    private static final Solids.Mat COPPER = new Solids.Mat(Solids.METAL, false, 0xC87A3A);
    /** A wire with the lightning running down it: white-hot. */
    private static final Solids.Mat LIVE = new Solids.Mat(Solids.HOT, false, 0xD8F0FF);
    private static final Solids.Mat VANE = new Solids.Mat(Solids.CLOTH, false, 0xF4F8F2);
    private static final Solids.Mat SCALES = new Solids.Mat(Solids.BARK, false, 0x7A8A3A);
    private static final Solids.Mat BLOTCH = new Solids.Mat(Solids.BARK, false, 0x3A3020);
    private static final Solids.Mat TONGUE = new Solids.Mat(Solids.CLOTH, false, 0xC02030);
    private static final Solids.Mat EYE = new Solids.Mat(Solids.HOT, false, 0xFFE040);
    /** The great bow's limbs: pale jade, its tips and grip silver, its arrow's shaft ivory. */
    private static final Solids.Mat LIMB = new Solids.Mat(Solids.CRYSTAL, false, 0xEAF6EE);
    private static final Solids.Mat SILVER = new Solids.Mat(Solids.METAL, false, 0xD0D8E0);
    private static final Solids.Mat IVORY = new Solids.Mat(Solids.BARK, false, 0xE8E0CC);

    /** Seconds a sentry crossbow takes to fold away; a python to uncoil and go back down. */
    private static final float FOLD = 0.4f, UNCOIL = 0.6f;
    /** How long a band of a python's pattern is. */
    private static final float BAND = 0.42f;
    /** A pendulum: how far its trestles stand from its middle and splay their legs, how thick its log is, where its ropes hold it. */
    private static final float TRESTLE = 2.9f, SPLAY = 1.3f, LOG_R = 0.42f, ROPE_AT = 1.7f;
    /** Ticks a pendulum's log takes to come down once its ropes snap; seconds it then lies before the trap is gone. */
    private static final int LANDS = 16;
    private static final float LIES = 0.5f, FALL = LANDS / 20f + LIES + 0.55f;
    /** Seconds a kite takes to go up from the hand, to glide on to a new foe, to fall. */
    private static final float KITE_RISE = 0.7f, KITE_GLIDE = 0.6f, KITE_DROP = 1f;
    /** The great bow: half its span, how big its arrow is (an arrow is about a block); seconds its gale lasts; how far its top leans in (radians). */
    private static final float SPAN = 3.4f, ARROW = 3f, GALE = 0.9f, CANT = 0.12f;

    /** For each sentry crossbow (by where its head is): the creature it last shot at, and when (game time). */
    private static final Map<Long, long[]> AIMS = new HashMap<>();
    /** Which way each sentry crossbow points now: it turns to what it shoots at. */
    private static final Map<SkillFxPayload, Vec3> TURNED = new WeakHashMap<>();
    /** For each creature a kite's wire is fast in (by id): when the lightning last ran down it (game time). */
    private static final Map<Integer, Long> STRUCK = new HashMap<>();

    static void clear() {
        AIMS.clear();
        TURNED.clear();
        STRUCK.clear();
    }

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case SENTRY -> p.size() > 0 ? lasting + FOLD : lasting + 0.05f;
            case COIL -> lasting + UNCOIL;
            case PENDULUM -> lasting + FALL;
            case KITE -> p.size() > 0.5f ? lasting + KITE_DROP : p.size() < -0.5f ? 0.4f : KITE_DROP;
            case GREATBOW -> p.size() > 0 ? lasting + 0.3f : lasting + GALE;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static float clamp01(float v) {
        return Mth.clamp(v, 0, 1);
    }

    private static float smooth(float k) {
        k = clamp01(k);
        return k * k * (3 - 2 * k);
    }

    /** The way along the ground from {@code from} to {@code to}. */
    private static Vec3 flat(Vec3 from, Vec3 to) {
        Vec3 d = new Vec3(to.x - from.x, 0, to.z - from.z);
        return d.lengthSqr() < 1.0e-6 ? new Vec3(0, 0, 1) : d.normalize();
    }

    private static float dying(@Nullable Entity e, float partial) {
        return e instanceof LivingEntity l && l.deathTime > 0 ? clamp01((l.deathTime + partial) / 12f) : 0;
    }

    /** A sentry crossbow, by where its head is. */
    private static long key(Vec3 head) {
        return (Math.round(head.x * 4) * 73856093L) ^ (Math.round(head.y * 4) * 19349663L) ^ (Math.round(head.z * 4) * 83492791L);
    }

    /** Where a kite flies over its foe, from the foe's feet: high over it, drifting. The same for every effect on that foe. */
    private static Vec3 station(Entity e, float time) {
        int id = e.getId();
        return new Vec3(0.8 * Mth.sin(time * 0.045f + id), e.getBbHeight() + RangerPath.KITE_HIGH + 0.3 * Mth.sin(time * 0.08f + id * 2),
                0.8 * Mth.cos(time * 0.038f + id * 3));
    }

    /** A kite's spine (its long stick, up) and its spar (across), leaning down the wind and rocking on it. */
    private static Vec3[] kiteFrame(int id, float time) {
        Vec3 wind = Vec3.directionFromRotation(0, (id * 47) % 360);
        Vec3 spine = UP.scale(Math.cos(0.45)).add(wind.scale(Math.sin(0.45)));
        Vec3 across = wind.cross(UP).normalize();
        float rock = 0.15f * Mth.sin(time * 0.1f + id);
        return new Vec3[]{spine.scale(Mth.cos(rock)).subtract(across.scale(Mth.sin(rock))), across.scale(Mth.cos(rock)).add(spine.scale(Mth.sin(rock))),
                wind};
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed) {
        int c = p.color();
        Vec3 t = target(p);
        switch (p.kind()) {
            case SENTRY -> {
                if (p.size() > 0) {
                    FxParticles.dust(level, t.x, t.y, t.z, 0.8f, 6, 0.3f);
                    break;
                }
                // a bolt off the crossbow whose head is there: it turns to what it shoots at
                AIMS.put(key(t), new long[]{p.entityId(), level.getGameTime()});
                FxParticles.smoke(t.x, t.y, t.z, 0.05, 2, 0xC8C0B0, 0.15f, 0.02f);
            }
            case COIL -> {
                if (e == null) break;
                // it breaks up out of the ground round the foe
                SkillMatter.crater(level, e.position(), 0.9f + e.getBbWidth() * 0.5f, 6, 4, seed);
                FxParticles.dust(level, e.getX(), e.getY(), e.getZ(), 1.4f, 10, 0.4f);
            }
            case PENDULUM -> {
                Vec3 dir = flat(origin, t);
                for (int s = -1; s <= 1; s += 2) {
                    Vec3 foot = t.add(dir.scale(s * TRESTLE));
                    FxParticles.dust(level, foot.x, foot.y, foot.z, 1.4f, 8, 0.35f);
                }
            }
            case KITE -> {
                if (p.size() < -0.5f) {
                    // the lightning finds it and runs down its wire into the foe
                    STRUCK.put(p.entityId(), level.getGameTime());
                    if (e == null) break;
                    Vec3 mid = e.position().add(0, e.getBbHeight() * 0.6, 0);
                    FxParticles.flash(mid.x, mid.y, mid.z, 1.6f, mix(c, 0xFFFFFF, 0.4f));
                    FxParticles.sparks(mid.x, mid.y, mid.z, 16, 0.35f, mix(c, 0xFFFFFF, 0.5f), 0.04f);
                    Vec3 kite = e.position().add(station(e, level.getGameTime()));
                    FxParticles.flash(kite.x, kite.y + 1.4, kite.z, 2.2f, mix(c, 0xFFFFFF, 0.5f));
                } else if (p.size() < 0.5f) {
                    FxParticles.sparks(t.x, t.y, t.z, 10, 0.2f, c, 0.04f);
                }
            }
            case GREATBOW -> {
                if (e == null) break;
                Vec3 eye = e.getEyePosition(), grip = grip(eye, e.getLookAngle(), GuardianFx.firstPerson(e));
                if (p.size() > 0) {
                    FxParticles.motesBurst(grip.x, grip.y, grip.z, 20, 0.3f, mix(c, 0xFFFFFF, 0.3f));
                } else {
                    // loosed: a gust off the bow
                    FxParticles.smokeRing(grip.x, grip.y, grip.z, 14, 0xE8F4EE, 0.5f, 0.25f);
                    SkillShake.hit(eye, 0.2f, 10, SkillShake.BLAST);
                }
            }
            default -> {}
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed, float age) {
        int c = p.color();
        Vec3 t = target(p);
        int ticks = Math.round(age * 20);
        switch (p.kind()) {
            case SENTRY -> {
                if (p.size() > 0 || e == null || ticks != p.duration()) break;
                Vec3 mid = e.position().add(0, e.getBbHeight() * 0.5, 0);
                FxParticles.sparks(mid.x, mid.y, mid.z, 5, 0.15f, 0xFFE8B0, 0.05f);
            }
            case COIL -> {
                if (e == null || dying(e, 0) > 0) break;
                for (int k = 0; k * RangerPath.COIL_GAP < RangerPath.COIL_TICKS; k++) {
                    if (ticks != RangerPath.COIL_RISE + k * RangerPath.COIL_GAP) continue;
                    // a squeeze
                    FxParticles.dust(level, e.getX(), e.getY(), e.getZ(), 1.0f, 5, 0.3f);
                    Vec3 mid = e.position().add(0, e.getBbHeight() * 0.5, 0);
                    FxParticles.shards(mid.x, mid.y, mid.z, 4, 0.12f, 0x8A9A4A, 0.06f);
                }
            }
            case PENDULUM -> {
                int setup = RangerPath.PENDULUM_SETUP, period = RangerPath.PENDULUM_PERIOD;
                for (int k = 0; period / 4 + k * period / 2 < RangerPath.PENDULUM_TICKS; k++) {
                    // through the middle of its swing: the air it drives along the ground
                    if (ticks == setup + period / 4 + k * period / 2) FxParticles.dust(level, t.x, t.y, t.z, 2f, 6, 0.4f);
                }
                if (ticks == p.duration() + LANDS) {
                    // its ropes snapped, it comes down
                    Vec3 right = new Vec3(-flat(origin, t).z, 0, flat(origin, t).x);
                    float th = RangerPath.pendulumAngle(p.duration());
                    Vec3 fell = t.add(right.scale(Mth.sin(th) * RangerPath.PENDULUM_ROPE));
                    SkillMatter.crater(level, fell, 1.8f, 8, 5, seed);
                    FxParticles.dust(level, fell.x, fell.y, fell.z, 2.6f, 14, 0.5f);
                    SkillShake.hit(fell, 0.3f, 14, SkillShake.SLAM);
                }
            }
            case KITE -> {
                if (p.size() < 0.5f || e == null || ticks % 4 != 0 || age > p.duration() / 20f) break;
                Vec3 rod = e.position().add(station(e, level.getGameTime())).add(0, 1.5, 0);
                FxParticles.sparks(rod.x, rod.y, rod.z, 1, 0.08f, mix(c, 0xFFFFFF, 0.5f), 0.02f);
            }
            case GREATBOW -> {
                if (p.size() > 0) {
                    if (e == null || ticks % 2 != 0 || ticks >= p.duration()) break;
                    // the wind gathers to the head of its arrow
                    Vec3 aim = e.getLookAngle();
                    Vec3 head = grip(e.getEyePosition(), aim, GuardianFx.firstPerson(e)).add(aim.scale(0.3));
                    FxParticles.motes(head.x, head.y, head.z, 1.2, 2, mix(c, 0xFFFFFF, 0.3f), -0.02f);
                    break;
                }
                if (ticks == p.duration()) {
                    // it bursts into a gale where it ends
                    FxParticles.flash(t.x, t.y, t.z, 3f, mix(c, 0xFFFFFF, 0.4f));
                    FxParticles.smokeRing(t.x, t.y + 0.3, t.z, 24, 0xE8F4EE, 0.7f, 0.45f);
                    FxParticles.shockwave(t.x, t.y, t.z, (float) RangerPath.GREATBOW_GALE, 12, mix(c, 0xFFFFFF, 0.5f), 0.8f);
                    FxParticles.dust(level, t.x, t.y, t.z, 4f, 20, 0.5f);
                    FxParticles.shards(t.x, t.y + 0.5, t.z, 16, 0.4f, 0xDFFFF0, 0.12f);
                    SkillShake.hit(t, 0.4f, 20, SkillShake.BLAST);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case SENTRY -> {
                if (p.size() > 0) sentry(pose, buffers, p, at, yaw, age, life, partial);
                else bolt(pose, buffers, camera, p, e, at, age);
            }
            case COIL -> coil(pose, buffers, camera, p, e, seed, age, time, partial);
            case PENDULUM -> pendulum(pose, buffers, camera, p, at, origin, age, time);
            case KITE -> kite(pose, buffers, camera, p, e, at, seed, age, life, time);
            case GREATBOW -> greatbow(pose, buffers, camera, p, e, at, origin, seed, age, life, time, partial, self);
            default -> {}
        }
    }

    // ================================================================ a sentry crossbow

    private static void sentry(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, float yaw, float age, float life, float partial) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        Vec3 spot = target(p), head = spot.add(0, RangerPath.SENTRY_HEAD, 0);
        Vec3 base = spot.subtract(at);
        float open = smooth(age / (RangerPath.SENTRY_SETUP / 20f));
        float whole = clamp01(age / 0.08f) * clamp01((life - age) / FOLD);
        if (whole <= 0.01f) return;
        // it points at what it last shot at, else the way its hunter faced, and turns to it
        Vec3 want = Vec3.directionFromRotation(0, yaw);
        long[] aim = AIMS.get(key(head));
        float since = 99;
        if (aim != null) {
            Entity mark = level.getEntity((int) aim[0]);
            if (mark != null) {
                Vec3 d = mark.getPosition(partial).add(0, mark.getBbHeight() * 0.5, 0).subtract(head);
                if (d.lengthSqr() > 1.0e-4) want = d.normalize();
            }
            since = (level.getGameTime() + partial - aim[1]) / 20f;
        }
        Vec3 d = TURNED.getOrDefault(p, want).lerp(want, 0.25);
        d = d.lengthSqr() < 1.0e-6 ? want : d.normalize();
        TURNED.put(p, d);
        Vec3 s = d.cross(UP);
        s = s.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : s.normalize();
        Vec3 u = s.cross(d);
        float[] al = {whole, whole};
        // three legs unfolding out of a bundle, a hub of iron and the post the bow turns on
        Vec3 hub = base.add(0, 0.3 + 0.42 * open, 0);
        double turn = Math.toRadians(yaw);
        for (int i = 0; i < 3; i++) {
            double a = turn + Mth.TWO_PI * i / 3 + 0.5;
            double spread = 0.08 + 0.55 * open;
            Solids.sweep(pose, buffers, WOOD, new Vec3[]{hub, base.add(Math.cos(a) * spread, 0, Math.sin(a) * spread)}, new float[]{0.05f, 0.04f}, 5,
                    0, 0, 1, 1, al, true);
        }
        Solids.lathe(pose, buffers, IRON, hub.add(0, -0.06, 0), UP, new float[]{0, 0, 0.12f, 0, 0.12f, 0.12f, 0, 0.12f}, 10, 0, 1, 2, whole);
        Vec3 pivot = base.add(0, (RangerPath.SENTRY_HEAD - 0.05) * (0.45 + 0.55 * open), 0);
        Solids.sweep(pose, buffers, IRON, new Vec3[]{hub, pivot}, new float[]{0.04f, 0.04f}, 5, 0, 0, 1, 2, al);
        // the crossbow: kicked back as it shoots, its lever working the next bolt into the groove
        float kick = since < 0.2f ? 1 - since / 0.2f : 0;
        Vec3 c0 = pivot.add(u.scale(0.05)).subtract(d.scale(0.08 * kick));
        Solids.box(pose, buffers, DARK_WOOD, c0.subtract(d.scale(0.12)), d.scale(0.42), u.scale(0.055), s.scale(0.05), whole);
        Solids.box(pose, buffers, DARK_WOOD, c0.add(u.scale(0.13)).add(d.scale(0.02)), d.scale(0.2), u.scale(0.075), s.scale(0.045), whole);
        Vec3 front = c0.add(d.scale(0.28));
        float drawn = since < 0.35f ? clamp01((since - 0.1f) / 0.25f) : 1;
        Vec3 nut = c0.add(d.scale(0.25 - 0.3 * drawn)).add(u.scale(0.06));
        for (int side = -1; side <= 1; side += 2) {
            Vec3 mid = front.add(s.scale(side * 0.25)).subtract(d.scale(0.03));
            Vec3 tip = front.add(s.scale(side * 0.48)).subtract(d.scale(0.12));
            Solids.sweep(pose, buffers, IRON, new Vec3[]{front, mid, tip}, new float[]{0.035f, 0.03f, 0.018f}, 5, 0, 0, 1, 2,
                    new float[]{whole, whole, whole});
            Solids.sweep(pose, buffers, DARK_WOOD, new Vec3[]{tip, nut}, new float[]{0.009f, 0.009f}, 3, 0, 0, 1, 4, al);
        }
        float lever = since < 0.35f ? Mth.sin(clamp01(since / 0.35f) * Mth.PI) : 0;
        Vec3 hinge = c0.add(s.scale(0.07)).add(d.scale(0.2));
        Vec3 grip = hinge.add(d.scale(-Math.cos(0.4 + lever) * 0.42)).add(u.scale(Math.sin(0.4 + lever) * 0.42));
        Solids.sweep(pose, buffers, IRON, new Vec3[]{hinge, grip}, new float[]{0.02f, 0.02f}, 4, 0, 0, 1, 2, al);
        Solids.ball(pose, buffers, DARK_WOOD, grip, 0.045f, 0, whole);
        if (since > 0.3f) Solids.arrow(pose, buffers, WOOD, IRON, VANE, c0.add(d.scale(0.34)).add(u.scale(0.07)), d, 0.5f, 0, whole);
    }

    private static void bolt(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age) {
        if (e == null) return;
        Vec3 from = target(p).subtract(at), to = new Vec3(0, e.getBbHeight() * 0.5, 0);
        float k = clamp01(age / Math.max(0.05f, p.duration() / 20f));
        Vec3 dir = to.subtract(from);
        if (k >= 1 || dir.lengthSqr() < 1.0e-6) return;
        Vec3 tip = from.lerp(to, k);
        Solids.arrow(pose, buffers, WOOD, IRON, VANE, tip, dir, 0.7f, 0, 1);
        Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.WIND), tip.subtract(dir.normalize().scale(1.4)), tip, 4, 0.12f, q -> 1f, 0.35f,
                q -> q, 0xE8F0D0, 0, 0);
    }

    // ================================================================ a python

    private static void coil(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, long seed, float age,
                             float time, float partial) {
        if (e == null) return;
        float rise = RangerPath.COIL_RISE / 20f, hold = p.duration() / 20f;
        // up out of the ground and round it; back down at the end, or as soon as what it holds dies
        float grow = SkinFx.easeOut(age / rise) * (1 - smooth((age - hold) / UNCOIL)) * (1 - dying(e, partial));
        if (grow <= 0.02f) return;
        float w = e.getBbWidth(), h = e.getBbHeight();
        float thick = 0.12f + w * 0.09f;
        float squeeze = 0;
        for (int k = 0; k * RangerPath.COIL_GAP < RangerPath.COIL_TICKS; k++) {
            float q = (age - (RangerPath.COIL_RISE + k * RangerPath.COIL_GAP) / 20f) / 0.12f;
            squeeze = Math.max(squeeze, (float) Math.exp(-q * q));
        }
        float radius = w / 2 + thick * 0.9f + 0.05f - 0.09f * squeeze;
        float top = h * 0.8f, turns = 2.5f;
        double phase = Math.toRadians(e instanceof LivingEntity l ? Mth.rotLerp(partial, l.yBodyRotO, l.yBodyRot) : e.getViewYRot(partial));
        int n = 64, m = Math.max(2, Math.round(n * grow));
        Vec3[] path = new Vec3[m + 1];
        float[] rad = new float[m + 1], len = new float[m + 1];
        for (int i = 0; i <= m; i++) {
            float u = grow * i / m;
            double a = phase + u * turns * Mth.TWO_PI;
            path[i] = new Vec3(Math.cos(a) * radius, -0.3 + (top + 0.3) * u, Math.sin(a) * radius);
            // narrowing to its neck, a slow breath running along it
            float neck = clamp01((grow - u) / 0.08f);
            rad[i] = thick * (0.72f + 0.28f * neck) * (1 + 0.07f * Mth.sin(u * 40 - time * 0.2f));
            if (i > 0) len[i] = len[i - 1] + (float) path[i].distanceTo(path[i - 1]);
        }
        // olive with dark blotches, band by band
        int from = 0, band = 0;
        for (int i = 1; i <= m; i++) {
            int b = (int) (len[i] / BAND);
            if (b == band && i < m) continue;
            Vec3[] seg = Arrays.copyOfRange(path, from, i + 1);
            float[] al = new float[seg.length];
            Arrays.fill(al, 1);
            Solids.sweep(pose, buffers, band % 2 == 0 ? SCALES : BLOTCH, seg, Arrays.copyOfRange(rad, from, i + 1), 7, 0, 0, 1, 2, al);
            from = i;
            band = b;
        }
        // its head, reared up off the coil: jaws opening as it squeezes, eyes burning, a forked tongue flicking
        Vec3 nape = path[m], along = path[m].subtract(path[m - 1]);
        Vec3 dirH = along.normalize().add(UP.scale(0.55)).normalize();
        Vec3 sideH = dirH.cross(UP);
        sideH = sideH.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : sideH.normalize();
        Vec3 upH = sideH.cross(dirH);
        float gape = 0.55f * squeeze + 0.08f * (1 + Mth.sin(time * 0.15f));
        Vec3 h0 = nape.add(dirH.scale(thick * 0.3)), h1 = nape.add(dirH.scale(thick * 1.6)), h2 = nape.add(dirH.scale(thick * 2.9));
        float[] a4 = {1, 1, 1, 1};
        Solids.sweep(pose, buffers, SCALES, new Vec3[]{nape, h0.add(upH.scale(thick * 0.05)), h1.add(upH.scale(thick * 0.15)), h2.add(upH.scale(thick * 0.05))},
                new float[]{thick * 0.8f, thick * 1.1f, thick * 0.95f, thick * 0.28f}, 7, 0, 0, 1, 2, a4);
        Vec3 jaw = dirH.scale(Math.cos(gape)).subtract(upH.scale(Math.sin(gape)));
        Vec3 hinge = h0.subtract(upH.scale(thick * 0.35));
        Solids.sweep(pose, buffers, BLOTCH, new Vec3[]{hinge, hinge.add(jaw.scale(thick * 1.3)), hinge.add(jaw.scale(thick * 2.5))},
                new float[]{thick * 0.55f, thick * 0.45f, thick * 0.15f}, 6, 0, 0, 1, 2, new float[]{1, 1, 1});
        for (int s = -1; s <= 1; s += 2) {
            Vec3 eye = h1.add(sideH.scale(s * thick * 0.82)).add(upH.scale(thick * 0.5)).subtract(dirH.scale(thick * 0.3));
            Solids.ball(pose, buffers, EYE, eye, thick * 0.17f, 0, 1);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), eye, thick * 1.1f, 0xFFD040, 0.7f, 0);
        }
        float flick = (time + Math.floorMod(seed, 30)) % 30;
        if (flick < 6) {
            float out = Mth.sin(flick / 6 * Mth.PI);
            Vec3 root = h2.subtract(upH.scale(thick * 0.1)), fork = root.add(dirH.scale(thick * 1.6 * out));
            Solids.sweep(pose, buffers, TONGUE, new Vec3[]{root, fork}, new float[]{0.014f, 0.012f}, 4, 0, 0, 1, 4, new float[]{1, 1});
            for (int s = -1; s <= 1; s += 2) {
                Solids.sweep(pose, buffers, TONGUE, new Vec3[]{fork, fork.add(dirH.scale(thick * 0.5 * out)).add(sideH.scale(s * thick * 0.35 * out))},
                        new float[]{0.011f, 0}, 4, 0, 0, 1, 4, new float[]{1, 1});
            }
        }
    }

    // ================================================================ a pendulum

    private static void pendulum(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float age, float time) {
        int c = p.color();
        Vec3 t = target(p), base = t.subtract(at);
        Vec3 dir = flat(origin, t), right = new Vec3(-dir.z, 0, dir.x);
        float beam = RangerPath.PENDULUM_BEAM, rope = RangerPath.PENDULUM_ROPE, logLen = RangerPath.PENDULUM_LOG;
        float end = p.duration() / 20f;
        float build = SkinFx.easeOut(age / 0.35f);
        float gone = clamp01((age - end - LANDS / 20f - LIES) / 0.55f);
        float whole = clamp01(age / 0.08f) * (1 - gone);
        if (whole <= 0.01f) return;
        float[] al = {whole, whole};
        Vec3 lift = new Vec3(0, -beam * (1 - build), 0);
        // two trestles, their legs splayed across the swing, a beam on them (the grain of all the timber runs along it)
        for (int s = -1; s <= 1; s += 2) {
            Vec3 apex = base.add(dir.scale(s * TRESTLE)).add(0, beam, 0).add(lift);
            Vec3[] feet = new Vec3[2];
            for (int l = 0; l < 2; l++) {
                int side = l * 2 - 1;
                feet[l] = base.add(dir.scale(s * (TRESTLE + 0.3))).add(right.scale(side * SPLAY)).add(lift);
                Solids.sweep(pose, buffers, WOOD, new Vec3[]{feet[l], apex.add(right.scale(side * 0.1))}, new float[]{0.12f, 0.1f}, 6, 0, 0, 1, 1, al, true);
            }
            Solids.sweep(pose, buffers, WOOD, new Vec3[]{feet[0].lerp(apex, 0.3), feet[1].lerp(apex, 0.3)}, new float[]{0.08f, 0.08f}, 6, 0, 0, 1, 1, al,
                    true);
        }
        Vec3 pivot = base.add(0, beam, 0).add(lift);
        Solids.sweep(pose, buffers, WOOD, new Vec3[]{pivot.subtract(dir.scale(TRESTLE + 0.45)), pivot.add(dir.scale(TRESTLE + 0.45))},
                new float[]{0.15f, 0.15f}, 6, 0, 0, 1, 1, al, true);
        // the log: drawn back while it is rigged, let go, and down once its ropes snap
        float ticks = age * 20;
        float theta = RangerPath.pendulumAngle(Math.min(ticks, p.duration()));
        Vec3 hang = right.scale(Mth.sin(theta)).subtract(UP.scale(Mth.cos(theta)));
        Vec3 log = pivot.add(hang.scale(rope));
        float fall = Math.max(0, age - end);
        if (fall > 0) log = new Vec3(log.x, Math.max(base.y + LOG_R, log.y - 4.9 * fall * fall), log.z);
        Vec3 swing = fall > 0 ? right : right.scale(Mth.cos(theta)).add(UP.scale(Mth.sin(theta)));
        Vec3 down = fall > 0 ? UP.scale(-1) : hang;
        Solids.sweep(pose, buffers, LOG, new Vec3[]{log.subtract(dir.scale(logLen / 2)), log.add(dir.scale(logLen / 2))}, new float[]{LOG_R, LOG_R}, 8, 0,
                0, 2, 0.7f, al, true);
        for (int i = -2; i <= 2; i++) {
            Vec3 on = log.add(dir.scale(i * 0.85));
            for (int s = -1; s <= 1; s += 2) {
                Vec3 foot = on.add(swing.scale(s * LOG_R * 0.85));
                Solids.spike(pose, buffers, IRON, foot, foot.add(swing.scale(s * 0.5)), 0.14f, 4, 0, whole);
            }
            if (i % 2 == 0) {
                Vec3 foot = on.add(down.scale(LOG_R * 0.85));
                Solids.spike(pose, buffers, IRON, foot, foot.add(down.scale(0.4)), 0.13f, 4, 0, whole);
            }
        }
        for (int s = -1; s <= 1; s += 2) GuardianFx.hoop(pose, buffers, IRON, log.add(dir.scale(s * ROPE_AT)), dir, LOG_R + 0.02f, 0.04f, whole);
        // its ropes, snapped at the end and left swinging off the beam
        for (int s = -1; s <= 1; s += 2) {
            Vec3 top = pivot.add(dir.scale(s * ROPE_AT)).subtract(0, 0.12, 0);
            Vec3 bottom;
            if (fall <= 0) {
                bottom = log.add(dir.scale(s * ROPE_AT)).subtract(hang.scale(LOG_R));
            } else {
                float k = clamp01(fall / 0.5f);
                bottom = top.add(right.scale(Mth.sin(theta) * (1 - k) * 1.2)).add(0, -(0.5 + 0.9 * k), 0);
            }
            Solids.sweep(pose, buffers, ROPE, new Vec3[]{top, bottom}, new float[]{0.04f, 0.035f}, 5, 0, 0, 1, 1, al);
        }
        // the air it drives as it swings through
        if (fall <= 0 && ticks > RangerPath.PENDULUM_SETUP + 2) {
            float before = RangerPath.pendulumAngle(ticks - 3);
            float speed = Math.min(1, Math.abs(theta - before) / 0.9f);
            if (speed > 0.05f) {
                for (int s = -1; s <= 1; s += 2) {
                    int n = 8;
                    Vec3[] pts = new Vec3[n + 1];
                    float[] wd = new float[n + 1], a = new float[n + 1];
                    for (int i = 0; i <= n; i++) {
                        float q = i / (float) n, th = Mth.lerp(q, before, theta);
                        pts[i] = pivot.add(dir.scale(s * 1.2)).add(right.scale(Mth.sin(th) * (rope + LOG_R))).subtract(UP.scale(Mth.cos(th) * (rope + LOG_R)));
                        wd[i] = 0.7f;
                        a[i] = 0.35f * q * speed * whole;
                    }
                    Skins.ribbon(pose, buffers, camera, at, ModRenderTypes.energy(Skins.WIND), pts, wd, a, mix(c, 0xFFFFFF, 0.6f), time * 0.05f, 0);
                }
            }
        }
    }

    // ================================================================ a storm kite

    private static void kite(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, long seed,
                             float age, float life, float time) {
        int c = p.color();
        if (p.size() < -0.5f) {
            // a strike: the lightning comes down out of the sky onto its rod and runs down its wire into the foe
            if (e == null) return;
            float a = 1 - clamp01(age / 0.35f);
            Vec3[] frame = kiteFrame(e.getId(), time);
            Vec3 kite = station(e, time), rod = kite.add(frame[0].scale(1.45));
            Vec3 sky = rod.add(3 * Mth.sin(seed % 100), 22, 3 * Mth.cos(seed % 100));
            long flick = seed + (long) (age * 20) / 2 * 977L;
            Skins.lightning(pose, buffers, camera, at, sky, rod, flick, 0.35f, c, a, 0.22f, 0.25f);
            Vec3 anchor = new Vec3(0, e.getBbHeight() * 0.6, 0);
            Skins.lightning(pose, buffers, camera, at, kite, anchor, flick + 1, 0.16f, c, a, 0.06f, 0.15f);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), rod, 1.4f, mix(c, 0xFFFFFF, 0.5f), a, time * 3);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), anchor, 1.1f, mix(c, 0xFFFFFF, 0.5f), a, -time * 3);
            return;
        }
        if (p.size() < 0.5f) {
            // its foe is down and there is none near: it falls out of the sky
            Vec3[] frame = kiteFrame(p.entityId(), time);
            fallen(pose, buffers, target(p).subtract(at), frame, c, age, null);
            return;
        }
        if (e == null) return;
        Vec3[] frame = kiteFrame(e.getId(), time);
        Vec3 station = station(e, time);
        Vec3 anchor = new Vec3(0, e.getBbHeight() * 0.6, 0);
        float stay = p.duration() / 20f;
        if (age > stay) {
            // its time is up: the wire goes slack and it comes down
            fallen(pose, buffers, station, frame, c, age - stay, anchor);
            return;
        }
        // up from the hunter's hand (or on from the foe that fell) to its place high over the foe
        boolean glide = p.size() > 1.5f;
        float k = smooth(age / (glide ? KITE_GLIDE : KITE_RISE));
        Vec3 kite = target(p).subtract(at).lerp(station, k).add(0, Math.sin(k * Math.PI) * (glide ? 1.5 : 0.8), 0);
        Long struck = STRUCK.get(e.getId());
        ClientLevel level = Minecraft.getInstance().level;
        boolean live = struck != null && level != null && level.getGameTime() - struck < 6;
        wire(pose, buffers, camera, at, anchor, kite.subtract(frame[0].scale(0.3)), frame[2], live, c, 1);
        kiteBody(pose, buffers, camera, kite, frame, c, time, 1);
        // the arrow its wire is made fast to, in the foe
        Vec3 out = kite.subtract(anchor).normalize();
        Solids.arrow(pose, buffers, DARK_WOOD, COPPER, VANE, anchor.subtract(out.scale(0.1)), out.scale(-1), 0.6f, 0, 1);
    }

    /** A kite falling out of the sky {@code k} seconds after it began to, from {@code from}: tumbling, then burnt away. */
    private static void fallen(PoseStack pose, MultiBufferSource buffers, Vec3 from, Vec3[] frame, int c, float k, @Nullable Vec3 anchor) {
        float whole = 1 - clamp01((k - KITE_DROP * 0.55f) / (KITE_DROP * 0.45f));
        if (whole <= 0.01f) return;
        Vec3 kite = from.add(frame[2].scale(1.2 * k)).add(0, -(1.5 * k + 4.9 * k * k), 0);
        float tumble = 4 * k;
        Vec3 spine = frame[0].scale(Mth.cos(tumble)).add(frame[2].scale(Mth.sin(tumble)));
        Vec3 across = frame[1];
        kiteBody(pose, buffers, null, kite, new Vec3[]{spine, across, frame[2]}, c, 0, whole);
        if (anchor != null) wire(pose, buffers, null, Vec3.ZERO, anchor, kite, frame[2], false, c, whole);
    }

    /** The copper wire from the foe up to the kite, sagging on the wind; white-hot with the lightning in it. */
    private static void wire(PoseStack pose, MultiBufferSource buffers, @Nullable Camera camera, Vec3 at, Vec3 from, Vec3 to, Vec3 wind, boolean live,
                             int c, float whole) {
        int n = 14;
        Vec3[] pts = new Vec3[n + 1];
        float[] rad = new float[n + 1], al = new float[n + 1];
        double sag = 0.35 + 0.05 * from.distanceTo(to);
        for (int i = 0; i <= n; i++) {
            pts[i] = GuardianFx.hang(from, to, i / (double) n, sag, wind.scale(sag * 0.8));
            rad[i] = 0.022f;
            al[i] = whole;
        }
        Solids.sweep(pose, buffers, live ? LIVE : COPPER, pts, rad, 4, 0, 0, 1, 3, al);
        if (live && camera != null) {
            float[] wd = new float[n + 1], a = new float[n + 1];
            Arrays.fill(wd, 0.3f);
            Arrays.fill(a, 0.8f * whole);
            Skins.ribbon(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BOLT), pts, wd, a, mix(c, 0xFFFFFF, 0.3f), 0, 0);
        }
    }

    /** A diamond kite round {@code k}: its sail, its sticks, the copper rod on its head, a tail of bows. */
    private static void kiteBody(PoseStack pose, MultiBufferSource buffers, @Nullable Camera camera, Vec3 k, Vec3[] frame, int c, float time,
                                 float whole) {
        Vec3 spine = frame[0], across = frame[1], wind = frame[2];
        Vec3 face = spine.cross(across).normalize();
        Vec3 top = k.add(spine.scale(0.9)), bottom = k.subtract(spine.scale(1.3));
        Vec3 left = k.subtract(across.scale(0.75)).add(spine.scale(0.25)), right = k.add(across.scale(0.75)).add(spine.scale(0.25));
        Solids.Mesh mesh = new Solids.Mesh(pose, buffers, new Solids.Mat(Solids.CLOTH, false, mix(c, 0xF0F4F8, 0.35f)), whole);
        float[] uv = {0.5f, 0, 1, 0.4f, 0.5f, 1, 0, 0.4f};
        mesh.quad(top, right, bottom, left, uv, face, null);
        mesh.quad(top, right, bottom, left, uv, face.scale(-1), null);
        float[] al = {whole, whole};
        Solids.sweep(pose, buffers, DARK_WOOD, new Vec3[]{top, bottom}, new float[]{0.025f, 0.025f}, 4, 0, 0, 1, 2, al);
        Solids.sweep(pose, buffers, DARK_WOOD, new Vec3[]{left, right}, new float[]{0.022f, 0.022f}, 4, 0, 0, 1, 2, al);
        Solids.spike(pose, buffers, COPPER, top.subtract(spine.scale(0.05)), top.add(spine.scale(0.55)), 0.06f, 4, 0, whole);
        int n = 7;
        Vec3[] path = new Vec3[n + 1], wide = new Vec3[n + 1];
        float[] w = new float[n + 1], a = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            path[i] = bottom.subtract(spine.scale(0.32 * i)).add(wind.scale(0.14 * i)).add(across.scale(0.18 * Mth.sin(time * 0.25f + i * 1.1f) * i / n));
            wide[i] = across;
            w[i] = 0.1f * (1 - 0.4f * i / n);
            a[i] = whole;
        }
        Solids.band(pose, buffers, new Solids.Mat(Solids.CLOTH, false, mix(c, 0x2A5A9A, 0.45f)), path, wide, w, 0.01f, 2, a);
        if (camera != null) {
            float spark = 0.25f + 0.2f * Mth.sin(time * 1.3f);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), top.add(spine.scale(0.55)), 0.4f, c, spark * whole, 0);
        }
    }

    // ================================================================ heaven's greatbow

    /**
     * Where the great bow's grip is, from the archer's eyes. It stands upright at their left, high enough that its lower
     * limb clears the ground; seen through their own eyes it stands further off, so its string drawn back stays before them.
     */
    private static Vec3 grip(Vec3 eye, Vec3 aim, boolean self) {
        Vec3 up = upright(aim), left = up.cross(aim).normalize();
        if (self) return eye.add(aim.scale(6)).add(left.scale(1.6)).add(up.scale(0.6));
        Vec3 level = new Vec3(aim.x, 0, aim.z);
        level = level.lengthSqr() < 1.0e-6 ? Vec3.ZERO : level.normalize();
        return eye.add(0, 2.3, 0).add(left.scale(1.3)).add(level.scale(0.4));
    }

    /** Up square to the aim, in the upright plane through it (or any square way when the aim is straight up or down). */
    private static Vec3 upright(Vec3 aim) {
        Vec3 up = UP.subtract(aim.scale(aim.dot(UP)));
        if (up.lengthSqr() < 1.0e-4) up = aim.cross(new Vec3(1, 0, 0));
        return up.normalize();
    }

    /** Up along the great bow's limbs: upright and square to its aim, its top leaning in a little over the archer. */
    private static Vec3 limbs(Vec3 aim) {
        Vec3 up = upright(aim), right = aim.cross(up).normalize();
        return up.scale(Mth.cos(CANT)).add(right.scale(Mth.sin(CANT)));
    }

    private static void greatbow(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                                 long seed, float age, float life, float time, float partial, boolean self) {
        int c = p.color();
        Solids.Mat head = Solids.crystal(Skins.Look.AIR, c);
        if (p.size() > 0) {
            // drawn over the archer
            if (e == null) return;
            float drawT = Math.max(0.3f, p.duration() / 20f);
            float appear = smooth(age / 0.3f), draw = smooth((age - 0.2f) / (drawT - 0.2f));
            float whole = appear * (1 - clamp01((age - drawT) / 0.3f));
            Vec3 aim = e.getViewVector(partial);
            Vec3 eye = e.getEyePosition(partial).subtract(at);
            bow(pose, buffers, camera, at, grip(eye, aim, self), aim, draw, whole, c, head, time, true);
            return;
        }
        // loosed: the bow springs back and is gone; the arrow flies to where it ends and bursts into a gale there
        Vec3 end = target(p);
        Vec3 eye0 = origin.add(0, e != null ? e.getEyeHeight() : 1.62f, 0);
        Vec3 aim = end.subtract(eye0);
        if (aim.lengthSqr() < 1.0e-6) return;
        aim = aim.normalize();
        Vec3 grip = grip(eye0, aim, self).subtract(at);
        bow(pose, buffers, camera, at, grip, aim, 1 - clamp01(age / 0.08f), 1 - clamp01(age / 0.5f), c, head, time, false);
        float flight = Math.max(0.05f, p.duration() / 20f);
        Vec3 from = grip.add(aim.scale(0.3)), to = end.subtract(at);
        if (age < flight) {
            Vec3 tip = from.lerp(to, age / flight);
            Solids.arrow(pose, buffers, IVORY, head, VANE, tip, to.subtract(from), ARROW, 0, 1);
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.WIND), from, tip, 16, 1.4f, q -> 0.3f + 0.7f * q, 0.55f, q -> q * q,
                    mix(c, 0xFFFFFF, 0.4f), -time * 0.1f, 0.25f);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), tip, 1.1f, mix(c, 0xFFFFFF, 0.3f), 0.6f, time * 3);
            return;
        }
        // it bursts into a gale: shards of its head thrown out over the ground, a flash of the wind
        float g = age - flight, span = Math.max(0.1f, life - flight);
        Solids.ringBurst(pose, buffers, head, to.add(0, 0.4, 0), seed, 14, (float) RangerPath.GREATBOW_GALE, g, span);
        Solids.burst(pose, buffers, head, to.add(0, 0.6, 0), UP, seed + 1, 8, 0.6f, g, span);
        float q = clamp01(g / span);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), to.add(0, 0.8, 0), 2f + 3f * q, mix(c, 0xFFFFFF, 0.4f), 0.9f * (1 - q),
                time * 2);
    }

    /**
     * The great bow, its grip at {@code grip}, shooting along {@code aim}: upright limbs of pale jade bending back to
     * silver tips, its glowing string drawn back {@code draw} of the way, with its arrow on it if {@code nocked}.
     */
    private static void bow(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 at, Vec3 grip, Vec3 aim, float draw, float whole, int c,
                            Solids.Mat head, float time, boolean nocked) {
        if (whole <= 0.01f) return;
        Vec3 along = limbs(aim);
        Vec3[] tips = new Vec3[2];
        for (int s = -1; s <= 1; s += 2) {
            int n = 10;
            Vec3[] pts = new Vec3[n + 1];
            float[] rad = new float[n + 1], al = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float q = i / (float) n;
                // bending back from the grip, more as it is drawn; its tips curling forward again
                double back = (0.55 + 0.6 * draw) * q * q - (q > 0.82f ? (q - 0.82f) * 1.6f : 0);
                pts[i] = grip.add(along.scale(s * SPAN * q)).subtract(aim.scale(back));
                rad[i] = 0.17f * (1 - q) + 0.05f * q;
                al[i] = whole;
            }
            Solids.sweep(pose, buffers, LIMB, pts, rad, 7, 0, 0, 1, 0.8f, al);
            tips[(s + 1) / 2] = pts[n];
            Vec3 out = pts[n].subtract(pts[n - 1]).normalize();
            Solids.spike(pose, buffers, SILVER, pts[n].subtract(out.scale(0.12)), pts[n].add(out.scale(0.32)), 0.13f, 5, 0, whole);
        }
        Solids.sweep(pose, buffers, SILVER, new Vec3[]{grip.subtract(along.scale(0.3)), grip.add(along.scale(0.3))}, new float[]{0.21f, 0.21f}, 8, 0, 0, 2,
                2, new float[]{whole, whole});
        Vec3 nock = grip.subtract(aim.scale(0.75 + 2.4 * draw));
        for (Vec3 tip : tips) {
            Solids.sweep(pose, buffers, SILVER, new Vec3[]{tip, nock}, new float[]{0.025f, 0.025f}, 4, 0, 0, 1, 2, new float[]{whole, whole});
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), tip, nock, 6, 0.16f, q -> 1f, 0.55f * whole, q -> 1f,
                    mix(c, 0xFFFFFF, 0.5f), time * 0.05f, 0.5f);
        }
        if (!nocked) return;
        Vec3 tip = nock.add(aim.scale(1.15f * ARROW));
        Solids.arrow(pose, buffers, IVORY, head, VANE, tip, aim, ARROW, 0, whole);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), tip, 0.5f + 1.1f * draw, mix(c, 0xFFFFFF, 0.3f),
                (0.35f + 0.45f * draw) * whole, time * 3);
    }

    private RangerPathFx() {}
}
