package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.MagePath;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The mage subclasses' things, made solid: an iron crucible tipping molten iron into a pool that crusts over, an anvil
 * falling out of the sky, jaws of dark water closing on what stands between them, a serpent of bone breaking out of the
 * ground and diving back into it, and brass rings turning round the archon with planets on them that are flung at foes.
 * Drawn for {@link SkillWorldFx} like {@link GuardianFx}: positions are relative to the pose's origin, which sits at
 * {@code at}.
 */
final class MagePathFx {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Solids.Mat BRASS = new Solids.Mat(Solids.METAL, false, 0xC8A050);
    private static final Solids.Mat MOLTEN = new Solids.Mat(Solids.MAGMA, false, 0xFF7A1E);
    private static final Solids.Mat FANG = new Solids.Mat(Solids.CRYSTAL, false, 0xF2F4F6);

    /** The crucible's outline (radius, height): up its outside to a flared lip, then down its inside. */
    private static final float[] CRUCIBLE = {0, 0, 0.4f, 0, 0.56f, 0.14f, 0.63f, 0.5f, 0.62f, 0.86f, 0.72f, 1.0f, 0.74f, 1.1f,
            0.6f, 1.08f, 0.54f, 0.9f, 0.5f, 0.35f, 0.36f, 0.2f, 0, 0.18f};
    /** How high the crucible's pivot hangs over the spot, how far back towards the caster, and how far over it tips (radians). */
    private static final float HANG = 4.1f, HANG_BACK = 0.95f, TIP = 2.0f;

    /** Blocks an anvil falls, seconds it takes to sink away, how much bigger than a smith's it is. */
    private static final float DROP = 16, ANVIL_SINK = 0.5f, ANVIL = 1.5f;

    /** Seconds the jaws take to sink back into their pool. */
    static final float JAWS_SINK = 0.5f;

    /** How long a bone wyrm is, as a share of the way it arcs, and the room between two of its bones. */
    private static final float WYRM_BODY = 0.8f, BONE_GAP = 0.4f;

    /** An orrery's rings: how wide, how far over, where each starts turned, how fast each turns over and its planet runs round. */
    private static final float[] RING = {1.7f, 2.4f, 3.1f}, RING_TILT = {0.35f, 0.96f, 1.4f}, RING_PHASE = {0, 2.1f, 4.2f};
    private static final float[] RING_TURN = {0.012f, -0.009f, 0.007f}, PLANET_RUN = {0.06f, -0.045f, 0.035f};
    private static final float[] PLANET = {0.3f, 0.26f, 0.34f};
    /** How high over the archon's feet the rings turn; seen through the archon's own eyes, lower and nearly flat. */
    private static final float ORRERY_HEART = 1.1f, ORRERY_HEART_LOW = 0.7f, LOW_TILT = 0.1f;
    /** For each archon (by id): until when (game time) each of their planets is away from its ring, flung at a foe. */
    private static final Map<Integer, float[]> OUT = new HashMap<>();

    static void clear() {
        OUT.clear();
    }

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case CRUCIBLE -> lasting + 0.3f;
            case ANVIL -> (p.duration() + p.size()) / 20f + ANVIL_SINK + 0.05f;
            case JAWS -> (MagePath.JAWS_RISE + p.duration()) / 20f + JAWS_SINK + 0.05f;
            case WYRM -> lasting * (1 + WYRM_BODY) + 0.35f;
            case ORRERY -> p.size() > 0 ? lasting + 0.35f : (p.duration() + MagePath.ORRERY_BACK) / 20f + 0.05f;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    /** Whether this is the effect's tick {@code tick}: true once, whatever the tick's length. */
    private static boolean on(float age, int tick) {
        return Math.round(age * 20) == tick;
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

    /** A point {@code t} along a cubic curve. */
    private static Vec3 bezier(Vec3 a, Vec3 b, Vec3 c, Vec3 d, double t) {
        double u = 1 - t;
        return a.scale(u * u * u).add(b.scale(3 * u * u * t)).add(c.scale(3 * u * t * t)).add(d.scale(t * t * t));
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed) {
        int c = p.color();
        Vec3 t = target(p);
        switch (p.kind()) {
            case JAWS -> {
                // the ground goes to dark water, and it heaves
                FxParticles.drops(t.x, t.y + 0.1, t.z, 16, 0.25f, mix(c, 0xBFE4FF, 0.5f));
                FxParticles.smokeRing(t.x, t.y + 0.1, t.z, 12, 0xD8ECF8, 0.4f, 0.12f);
                SkillShake.hit(t, 0.12f, 12, SkillShake.SLAM);
            }
            case WYRM -> {
                // it breaks up out of the ground before the necromancer
                Vec3 from = MagePath.wyrmFrom(origin, t);
                SkillMatter.crater(level, from, 1.3f, 6, 5, seed);
                FxParticles.dust(level, from.x, from.y, from.z, 1.8f, 10, 0.4f);
                FxParticles.wisps(from.x, from.y + 0.3, from.z, 0.6, 8, mix(c, 0x6A3AB0, 0.5f), 0.3f);
                SkillShake.hit(from, 0.25f, 12, SkillShake.SLAM);
            }
            case ORRERY -> {
                if (p.size() > 0) {
                    if (e != null) FxParticles.motesBurst(e.getX(), e.getY() + ORRERY_HEART, e.getZ(), 18, 0.25f, mix(c, 0xFFFFFF, 0.4f));
                    break;
                }
                // a planet is flung: it is away from its ring till it has swung back
                int planet = planet(p);
                float until = level.getGameTime() + p.duration() + MagePath.ORRERY_BACK;
                OUT.computeIfAbsent(p.entityId(), id -> new float[3])[planet] = until;
            }
            default -> {}
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed, float age) {
        int c = p.color();
        Vec3 t = target(p);
        RandomSource r = RandomSource.create(seed + Math.round(age * 20) * 31L);
        switch (p.kind()) {
            case CRUCIBLE -> {
                int ticks = Math.round(age * 20), spread = MagePath.crucibleSpread(), crust = spread + MagePath.CRUCIBLE_MOLTEN;
                for (int i = 0; i < MagePath.CRUCIBLE_POURS; i++) {
                    if (ticks != MagePath.CRUCIBLE_POUR + i * MagePath.CRUCIBLE_GAP) continue;
                    // a gush of it lands
                    FxParticles.sparks(t.x, t.y + 0.2, t.z, 18, 0.4f, 0xFFB040, 0.06f);
                    FxParticles.drops(t.x, t.y + 0.2, t.z, 12, 0.32f, 0xFF7A1E);
                    FxParticles.fire(t.x, t.y + 0.15, t.z, 0.5, 6, 0.32f, 0.04f, 0xFFD080, 0xFF4A10);
                    FxParticles.smoke(t.x, t.y + 0.5, t.z, 0.5, 3, 0x2A2420, 0.5f, 0.04f);
                    SkillMatter.debris(level, t, 4, 0.22f, UP, 0.13f, seed + i, 0, Skins.Look.FIRE);
                    SkillShake.hit(t, 0.1f, 10, SkillShake.SLAM);
                }
                if (ticks >= 7 && ticks < spread) {
                    // the stream throws sparks off as it falls
                    Vec3 fwd = flat(origin, t);
                    Vec3 lip = t.subtract(fwd.scale(HANG_BACK - 0.05)).add(0, HANG - 0.8, 0);
                    Vec3 on = lip.lerp(t, r.nextDouble());
                    FxParticles.embers(on.x, on.y, on.z, 0.15, 1, 0xFF8A2A);
                }
                if (ticks >= MagePath.CRUCIBLE_POUR && ticks < crust && ticks % 2 == 0) {
                    // the pool seethes
                    double a = r.nextDouble() * Mth.TWO_PI, d = Math.sqrt(r.nextDouble()) * MagePath.CRUCIBLE_POOL * 0.8;
                    FxParticles.embers(t.x + Math.cos(a) * d, t.y + 0.1, t.z + Math.sin(a) * d, 0.1, 1, 0xFF7020);
                    if (ticks % 6 == 0) FxParticles.smoke(t.x + Math.cos(a) * d, t.y + 0.3, t.z + Math.sin(a) * d, 0.3, 1, 0x3A302A, 0.45f, 0.035f);
                }
                if (ticks == crust) {
                    // it crusts over: a breath of steam off it
                    FxParticles.smoke(t.x, t.y + 0.3, t.z, MagePath.CRUCIBLE_POOL * 0.6, 10, 0x8A8480, 0.6f, 0.04f);
                } else if (ticks > crust && ticks % 8 == 0) {
                    FxParticles.smoke(t.x + (r.nextDouble() - 0.5) * 3, t.y + 0.2, t.z + (r.nextDouble() - 0.5) * 3, 0.2, 1, 0x6A6460, 0.35f, 0.03f);
                }
            }
            case ANVIL -> {
                int ticks = Math.round(age * 20);
                if (ticks == p.duration()) {
                    // it lands
                    SkillMatter.crater(level, t, 1.7f, 8, 6, seed);
                    FxParticles.dust(level, t.x, t.y, t.z, 3f, 16, 0.5f);
                    FxParticles.sparks(t.x, t.y + 0.3, t.z, 24, 0.5f, 0xFFD8A0, 0.06f);
                    FxParticles.shockwave(t.x, t.y, t.z, 3.2f, 12, mix(c, 0xFFFFFF, 0.5f), 0.8f);
                    SkillShake.hit(t, 0.4f, 18, SkillShake.SLAM);
                } else if (ticks < p.duration()) {
                    // crackling as it falls
                    float k = ticks / (float) p.duration();
                    double y = t.y + DROP * (1 - k * k) + 0.8;
                    FxParticles.sparks(t.x + r.nextGaussian() * 0.5, y, t.z + r.nextGaussian() * 0.5, 2, 0.15f, c, 0.02f);
                } else if (ticks < p.duration() + MagePath.ANVIL_STRIKE + 16 && ticks % 3 == 0) {
                    // the lightning crawls over it
                    FxParticles.sparks(t.x + r.nextGaussian() * 0.6, t.y + 1.2, t.z + r.nextGaussian() * 0.6, 3, 0.2f, c, 0.04f);
                }
            }
            case JAWS -> {
                int ticks = Math.round(age * 20), rise = MagePath.JAWS_RISE, end = rise + p.duration();
                if (ticks == rise + 2) {
                    // they snap shut
                    FxParticles.drops(t.x, t.y + 2.3, t.z, 30, 0.45f, 0xCFEAFF);
                    FxParticles.smokeRing(t.x, t.y + 0.3, t.z, 16, 0xE8F4FF, 0.5f, 0.22f);
                    SkillShake.hit(t, 0.3f, 14, SkillShake.SLAM);
                } else if (ticks == end) {
                    // a last crush as they go down
                    FxParticles.drops(t.x, t.y + 1.5, t.z, 24, 0.4f, 0xCFEAFF);
                    SkillShake.hit(t, 0.2f, 12, SkillShake.SLAM);
                } else if (ticks == end + 6) {
                    FxParticles.drops(t.x, t.y + 0.2, t.z, 26, 0.35f, 0xCFEAFF);
                    FxParticles.smokeRing(t.x, t.y + 0.1, t.z, 14, 0xE8F4FF, 0.45f, 0.18f);
                } else if (ticks > rise && ticks < end && ticks % 2 == 0) {
                    // water running off them
                    Vec3 side = new Vec3(-flat(origin, t).z, 0, flat(origin, t).x);
                    Vec3 drip = t.add(side.scale((r.nextBoolean() ? 1 : -1) * (0.6 + r.nextDouble() * 1.4))).add(0, 1.2 + r.nextDouble() * 1.2, 0);
                    FxParticles.drops(drip.x, drip.y, drip.z, 2, 0.05f, 0xCFEAFF);
                }
            }
            case WYRM -> {
                int ticks = Math.round(age * 20), dive = p.duration(), gone = Math.round(dive * (1 + WYRM_BODY));
                Vec3 from = MagePath.wyrmFrom(origin, t);
                if (ticks == dive) {
                    // the skull goes down through what stands there
                    SkillMatter.crater(level, t, 1.8f, 8, 6, seed + 1);
                    FxParticles.dust(level, t.x, t.y, t.z, 2.6f, 14, 0.5f);
                    FxParticles.shards(t.x, t.y + 0.4, t.z, 12, 0.35f, 0xE6DED0, 0.12f);
                    SkillShake.hit(t, 0.35f, 16, SkillShake.SLAM);
                }
                if (ticks % 2 == 0 && ticks < gone) {
                    // the ground breaking where it comes out of it and goes back in
                    if (ticks < Math.round(dive * WYRM_BODY)) FxParticles.dust(level, from.x, from.y, from.z, 1.2f, 2, 0.3f);
                    if (ticks >= dive) FxParticles.dust(level, t.x, t.y, t.z, 1.2f, 2, 0.3f);
                }
                if (ticks < gone && ticks % 2 == 1) {
                    double k = r.nextDouble();
                    Vec3 on = MagePath.wyrmAt(from, t, k);
                    FxParticles.wisps(on.x, on.y + 0.2, on.z, 0.3, 1, mix(c, 0x6A3AB0, 0.5f), 0.25f);
                }
            }
            case ORRERY -> {
                if (p.size() > 0 || !on(age, p.duration())) break;
                // a planet strikes
                int planet = planet(p);
                int[] glow = {0xFF7A2A, 0xBFE8FF, 0xFFD870};
                FxParticles.flash(t.x, t.y, t.z, 1.8f, glow[planet]);
                FxParticles.shockwave(t.x, t.y - 0.6, t.z, 2.2f, 10, glow[planet], 0.7f);
                switch (planet) {
                    case 0 -> FxParticles.fire(t.x, t.y, t.z, 0.4, 8, 0.3f, 0.05f, 0xFFD080, 0xFF4A10);
                    case 1 -> FxParticles.shards(t.x, t.y, t.z, 14, 0.35f, 0xCFF0FF, 0.12f);
                    default -> FxParticles.sparks(t.x, t.y, t.z, 20, 0.45f, 0xFFE0A0, 0.05f);
                }
                SkillShake.hit(t, 0.18f, 12, SkillShake.BLAST);
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case CRUCIBLE -> crucible(pose, buffers, camera, p, at, origin, seed, age, life, time);
            case ANVIL -> anvil(pose, buffers, camera, p, at, seed, age, life, time);
            case JAWS -> jaws(pose, buffers, p, at, origin, seed, age, life);
            case WYRM -> wyrm(pose, buffers, camera, p, at, origin, age, time);
            case ORRERY -> {
                if (p.size() > 0) orrery(pose, buffers, camera, p, e, at, origin, age, life, time, self);
                else thrown(pose, buffers, camera, p, e, at, seed, age, life, time, self);
            }
            default -> {}
        }
    }

    // ================================================================ pools

    /**
     * A pool lying on the ground round {@code centre}: a flat body with a ragged rim (seeded), {@code radius} across at
     * most, {@code thick} deep, its rim sloping down to the ground.
     */
    private static void puddle(PoseStack pose, MultiBufferSource buffers, Solids.Mat mat, Vec3 centre, float radius, float thick, long seed,
                               float presence) {
        if (presence <= 0.01f || radius <= 0.02f) return;
        int n = 28;
        RandomSource r = RandomSource.create(seed);
        float p1 = r.nextFloat() * Mth.TWO_PI, p2 = r.nextFloat() * Mth.TWO_PI;
        float[] reach = new float[n];
        for (int i = 0; i < n; i++) {
            double a = Mth.TWO_PI * i / n;
            reach[i] = radius * (float) (0.86 + 0.09 * Math.sin(3 * a + p1) + 0.06 * Math.sin(5 * a + p2) + 0.04 * r.nextFloat());
        }
        Solids.Mesh mesh = new Solids.Mesh(pose, buffers, mat, presence);
        Vec3 top = centre.add(0, thick, 0);
        float s = 0.35f;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double a0 = Mth.TWO_PI * i / n, a1 = Mth.TWO_PI * (i + 1) / n;
            Vec3 o0 = new Vec3(Math.cos(a0) * reach[i], 0, Math.sin(a0) * reach[i]), o1 = new Vec3(Math.cos(a1) * reach[j], 0, Math.sin(a1) * reach[j]);
            Vec3 t0 = top.add(o0), t1 = top.add(o1);
            float u0 = 0.5f + (float) o0.x * s, v0 = 0.5f + (float) o0.z * s, u1 = 0.5f + (float) o1.x * s, v1 = 0.5f + (float) o1.z * s;
            mesh.quad(top, t0, t1, t1, new float[]{0.5f, 0.5f, u0, v0, u1, v1, u1, v1}, UP, null);
            Vec3 b0 = centre.add(o0.scale(1.05)), b1 = centre.add(o1.scale(1.05));
            mesh.quad(t0, t1, b1, b0, new float[]{i / (float) n, 0, (i + 1) / (float) n, 0, (i + 1) / (float) n, 0.08f, i / (float) n, 0.08f},
                    o0.add(o1).add(0, 0.5, 0), null);
        }
    }

    // ================================================================ a crucible

    /** How far over the crucible is tipped, {@code ticks} in: over as the pour starts, held, and back once it is done. */
    private static float tilt(float ticks) {
        int spread = MagePath.crucibleSpread(), pour = MagePath.CRUCIBLE_POUR;
        if (ticks < 4) return 0;
        if (ticks < pour - 3) return TIP * smooth((ticks - 4) / (pour - 7f));
        if (ticks < spread) return TIP;
        return TIP * (1 - smooth((ticks - spread) / 8f));
    }

    private static void crucible(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, long seed,
                                 float age, float life, float time) {
        int c = p.color();
        float ticks = age * 20;
        int spread = MagePath.crucibleSpread(), crust = spread + MagePath.CRUCIBLE_MOLTEN;
        Vec3 land = target(p).subtract(at);
        Vec3 fwd = flat(origin, target(p));
        Vec3 side = new Vec3(-fwd.z, 0, fwd.x);
        // swung in from above at first, lifted away into the air once it has poured
        float in = SkinFx.easeOut(age / 0.25f);
        float away = clamp01((ticks - spread - 8) / 12f);
        float whole = in * (1 - away);
        Vec3 pivot = land.subtract(fwd.scale(HANG_BACK)).add(0, HANG + 1.2 * (1 - in) + 2.5 * away * away, 0);
        float tilt = tilt(ticks);
        Vec3 axis = UP.scale(Mth.cos(tilt)).add(fwd.scale(Mth.sin(tilt)));
        Vec3 ahead = fwd.scale(Mth.cos(tilt)).subtract(UP.scale(Mth.sin(tilt)));
        float full = 1 - clamp01((ticks - 7) / (spread - 7f));
        if (whole > 0.01f) {
            Solids.Mat iron = new Solids.Mat(Solids.METAL, false, mix(c, 0x3A3A40, 0.85f));
            Vec3 base = pivot.subtract(axis.scale(0.72));
            Solids.lathe(pose, buffers, iron, base, axis, CRUCIBLE, 14, 0, 2, 2, whole);
            // the iron still in it, glowing at its mouth
            if (full > 0.02f) {
                float h = 0.3f + 0.62f * full;
                Solids.lathe(pose, buffers, MOLTEN, base, axis, new float[]{0.53f, h, 0, h}, 14, 0, 1, 1, whole);
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), base.add(axis.scale(1.15)), 0.7f, 0xFF8A2A, 0.45f * whole * full,
                        time * 2);
            }
            // the pins it turns on, and the chains it hangs by, lost in the air above
            for (int s = -1; s <= 1; s += 2) {
                Vec3 pin = pivot.add(side.scale(0.6 * s));
                Solids.sweep(pose, buffers, iron, new Vec3[]{pin, pin.add(side.scale(0.24 * s))}, new float[]{0.075f, 0.075f}, 8, 0, 0, 1, 2,
                        new float[]{whole, whole});
                Vec3 hang = pin.add(side.scale(0.18 * s));
                for (int k = 0; k < 3; k++) {
                    SkillWorldFx.chain(pose, buffers, iron, new Vec3[]{hang.add(0, 0.1 + 2.0 * k, 0), hang.add(0, 0.1 + 2.0 * (k + 1), 0)}, 0.17f,
                            whole * (1 - 0.32f * k));
                }
            }
        }
        // the stream: from its lip down to the spot, gushing with each blow, its tail falling away once it is poured
        float head = clamp01((ticks - 7) / 3f), tail = clamp01((ticks - (spread - 1)) / 3f);
        if (head > tail + 0.01f) {
            Vec3 lip = pivot.add(axis.scale(0.38)).add(ahead.scale(0.74));
            Vec3 c1 = lip.add(fwd.scale(0.45)), c2 = land.add(0, 1.3, 0);
            int n = 14;
            Vec3[] path = new Vec3[n + 1];
            float[] rad = new float[n + 1], al = new float[n + 1];
            float from = tail * tail, to = head * head;
            for (int i = 0; i <= n; i++) {
                float k = Mth.lerp(i / (float) n, from, to);
                path[i] = bezier(lip, c1, c2, land.add(0, 0.05, 0), k);
                float gush = 0;
                for (int g = 0; g < MagePath.CRUCIBLE_POURS; g++) {
                    float lands = MagePath.CRUCIBLE_POUR + g * MagePath.CRUCIBLE_GAP;
                    float kg = 1 - (lands - ticks) / 3f;
                    if (kg < -0.3f || kg > 1.3f) continue;
                    gush = Math.max(gush, (float) Math.exp(-((k - kg) * (k - kg)) / 0.03f));
                }
                rad[i] = (0.08f + 0.09f * gush) * (i == n && to >= 0.999f ? 1.4f : 1);
                al[i] = 1;
            }
            Solids.sweep(pose, buffers, MOLTEN, path, rad, 7, 0.6f, 0, 1, 2, al);
        }
        // the pool: spreading under the pour, molten, then a crust forming over it, then gone
        float grow = smooth((ticks - MagePath.CRUCIBLE_POUR + 1) / (float) (spread - MagePath.CRUCIBLE_POUR + 1));
        float crusted = clamp01((ticks - (crust - 10)) / 20f);
        float gone = clamp01((life - age) / 0.6f);
        float radius = p.size() * grow;
        if (radius > 0.05f) {
            if (crusted < 0.99f) puddle(pose, buffers, MOLTEN, land.add(0, 0.01, 0), radius, 0.04f, seed, gone);
            Solids.Mat cooled = new Solids.Mat(Solids.MAGMA, false, mix(c, 0x2A140A, 0.82f));
            puddle(pose, buffers, cooled, land.add(0, 0.012, 0), radius * 1.01f, 0.05f, seed, crusted * gone);
        }
    }

    // ================================================================ an anvil

    /** The anvil, its foot on {@code base}, its horn along {@code ex}: dark iron, a bright face, the horn a tapering cone. */
    private static void anvilBody(PoseStack pose, MultiBufferSource buffers, Solids.Mat iron, Solids.Mat face, Vec3 base, Vec3 ex, Vec3 ez,
                                  float presence) {
        float s = ANVIL;
        Vec3 y = UP;
        // foot, plinth, waist, body, heel
        Solids.box(pose, buffers, iron, base.add(y.scale(0.11 * s)), ex.scale(0.46 * s), y.scale(0.11 * s), ez.scale(0.3 * s), presence);
        Solids.box(pose, buffers, iron, base.add(y.scale(0.27 * s)), ex.scale(0.36 * s), y.scale(0.05 * s), ez.scale(0.24 * s), presence);
        Solids.box(pose, buffers, iron, base.add(y.scale(0.48 * s)), ex.scale(0.2 * s), y.scale(0.16 * s), ez.scale(0.15 * s), presence);
        Solids.box(pose, buffers, iron, base.add(ex.scale(0.02 * s)).add(y.scale(0.8 * s)), ex.scale(0.5 * s), y.scale(0.16 * s), ez.scale(0.22 * s),
                presence);
        Solids.box(pose, buffers, iron, base.add(ex.scale(-0.58 * s)).add(y.scale(0.86 * s)), ex.scale(0.1 * s), y.scale(0.1 * s), ez.scale(0.17 * s),
                presence);
        // the face it is worked on
        Solids.box(pose, buffers, face, base.add(ex.scale(0.02 * s)).add(y.scale(0.97 * s)), ex.scale(0.48 * s), y.scale(0.014 * s),
                ez.scale(0.2 * s), presence);
        // the horn
        Vec3 h0 = base.add(ex.scale(0.5 * s)).add(y.scale(0.84 * s));
        Solids.sweep(pose, buffers, iron, new Vec3[]{h0, h0.add(ex.scale(0.25 * s)).add(y.scale(-0.02 * s)), h0.add(ex.scale(0.47 * s)).add(y.scale(-0.08 * s)),
                        h0.add(ex.scale(0.62 * s)).add(y.scale(-0.17 * s))}, new float[]{0.16f * s, 0.12f * s, 0.06f * s, 0}, 8, 0, 0, 1, 1,
                new float[]{presence, presence, presence, presence});
    }

    private static void anvil(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, long seed, float age, float life,
                              float time) {
        int c = p.color();
        float fall = p.duration() / 20f, stood = (p.duration() + p.size()) / 20f;
        Vec3 spot = target(p).subtract(at);
        float k = clamp01(age / Math.max(0.05f, fall));
        float sink = clamp01((age - stood) / ANVIL_SINK);
        float presence = Mth.clamp(age / 0.1f, 0, 1) * (1 - sink);
        Vec3 base = spot.add(0, DROP * (1 - k * k) - 1.6 * smooth(sink), 0);
        float a = (seed & 0xFFFF) / 65536f * Mth.TWO_PI;
        Vec3 ex = new Vec3(Mth.cos(a), 0, Mth.sin(a)), ez = new Vec3(-Mth.sin(a), 0, Mth.cos(a));
        // cast iron is matte (the metal skin's bright streaks read as stripes on its broad flat sides); only the face is polished
        Solids.Mat iron = new Solids.Mat(Solids.STONE, false, mix(c, 0x34363C, 0.88f));
        Solids.Mat face = new Solids.Mat(Solids.METAL, false, mix(c, 0xB8C2CE, 0.7f));
        anvilBody(pose, buffers, iron, face, base, ex, ez, presence);
        if (k < 1) {
            // its shadow on the ground, sharpening as it comes; a streak of light above it as it falls
            Skins.decal(pose, buffers, ModRenderTypes.softTexture(SkillWorldFx.GLOW), spot.add(0, 0.04, 0), 1.7f - 0.7f * k, 0x000000,
                    0.15f + 0.5f * k, 0);
            Vec3 top = base.add(0, ANVIL * 1.0, 0);
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), top, top.add(0, 2.5 + 4 * k, 0), 6, 0.5f, q -> 1 - 0.7f * q,
                    0.55f * k, q -> 1 - q, mix(c, 0xFFFFFF, 0.3f), 0, 0);
        } else {
            // once the lightning has struck it, it crawls over the iron for a while
            float since = age - (p.duration() + MagePath.ANVIL_STRIKE) / 20f;
            if (since > 0 && since < 0.9f) {
                float fade = 1 - since / 0.9f;
                long beat = seed + (long) (time / 2);
                RandomSource r = RandomSource.create(beat);
                for (int i = 0; i < 3; i++) {
                    Vec3 from = base.add(ex.scale((r.nextFloat() - 0.5f) * 1.6f)).add(0, 0.5 + r.nextFloat() * 1.0, 0).add(ez.scale((r.nextFloat() - 0.5f) * 0.5f));
                    Vec3 to = i == 2 ? base.add(r.nextGaussian() * 1.2, 0.05, r.nextGaussian() * 1.2)
                            : base.add(ex.scale((r.nextFloat() - 0.5f) * 1.6f)).add(0, 0.3 + r.nextFloat() * 1.1, 0);
                    Skins.lightning(pose, buffers, camera, at, from, to, beat * 7 + i, 0.07f, c, fade, 0.3f, 0.2f);
                }
            }
        }
    }

    // ================================================================ jaws of water

    /** How far shut the jaws are, {@code ticks} in: open as they rise, snapped shut (a little past), held, a last crush, then opening as they sink. */
    private static float shut(float ticks, int hold) {
        int rise = MagePath.JAWS_RISE, end = rise + hold;
        if (ticks < rise) return 0;
        if (ticks < rise + 2) {
            float k = (ticks - rise) / 2f;
            return 1.12f * k * k;
        }
        if (ticks < rise + 5) return 1.12f - 0.12f * smooth((ticks - rise - 2) / 3f);
        if (ticks < end - 2) return 1;
        if (ticks < end) return 1 + 0.08f * smooth((ticks - end + 2) / 2f);
        return 1.08f - 0.5f * smooth((ticks - end) / (JAWS_SINK * 20));
    }

    private static void jaws(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, Vec3 origin, long seed, float age, float life) {
        int c = p.color();
        float ticks = age * 20;
        int rise = MagePath.JAWS_RISE, end = rise + p.duration();
        Vec3 spot = target(p).subtract(at);
        Vec3 fwd = flat(origin, target(p));
        Vec3 side = new Vec3(-fwd.z, 0, fwd.x);
        float reach = p.size();
        // the dark water they come up out of
        float pool = clamp01(age / 0.3f) * clamp01((life - age) / 0.3f);
        puddle(pose, buffers, new Solids.Mat(Solids.WATER, true, mix(c, 0x0A2440, 0.7f)), spot.add(0, 0.01, 0), reach + 0.8f, 0.04f, seed, pool);
        // up out of it, and back down into it at the end
        float up = SkinFx.easeOut(ticks / rise);
        float down = smooth((ticks - end) / (JAWS_SINK * 20));
        double drop = -3.9 * (1 - up) - 3.9 * down;
        float whole = clamp01(age / 0.1f) * (1 - down * 0.6f);
        float shut = shut(ticks, p.duration());
        Solids.Mat water = new Solids.Mat(Solids.WATER, true, mix(c, 0x1A5A9A, 0.55f));
        Vec3 mouth = spot.add(0, 1.2, 0);
        for (int s = -1; s <= 1; s += 2) {
            Vec3 foot = spot.add(side.scale(s * reach)).add(0, drop, 0);
            Vec3 top = spot.add(0, drop, 0);
            // open: standing up on its own side, its tip leaning out; shut: arched over to meet the other at the top
            Vec3 o1 = foot.add(0, 1.4, 0).add(side.scale(0.3 * s)), o2 = foot.add(0, 2.8, 0).add(side.scale(0.25 * s)), o3 = foot.add(0, 3.6, 0).add(side.scale(0.55 * s));
            Vec3 q1 = foot.add(0, 1.5, 0).add(side.scale(0.05 * s)), q2 = top.add(0, 2.9, 0).add(side.scale(reach * 0.6 * s)), q3 = top.add(0, 2.55, 0).add(side.scale(0.06 * s));
            Vec3 a0 = foot.add(0, -0.4, 0);
            Vec3 a1 = o1.lerp(q1, shut), a2 = o2.lerp(q2, shut), a3 = o3.lerp(q3, shut);
            int n = 12;
            Vec3[] path = new Vec3[n + 1], across = new Vec3[n + 1];
            float[] width = new float[n + 1], al = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float k = i / (float) n;
                path[i] = bezier(a0, a1, a2, a3, k);
                across[i] = fwd;
                width[i] = 2.3f * (1 - 0.45f * k);
                al[i] = whole;
            }
            Solids.band(pose, buffers, water, path, across, width, 0.3f, 0.5f, al);
            // fangs along the inside of its upper end and its tip, pointing in at what it holds
            for (int i = 7; i <= n; i++) {
                Vec3 along = path[Math.min(n, i + 1)].subtract(path[i - 1]).normalize();
                Vec3 face = along.cross(fwd).normalize();
                if (face.dot(mouth.subtract(path[i])) < 0) face = face.scale(-1);
                float w = width[i];
                int teeth = i == n ? 5 : 2;
                for (int j = 0; j < teeth; j++) {
                    float across0 = teeth == 1 ? 0 : (j / (teeth - 1f) - 0.5f) * w * 0.8f;
                    Vec3 foot2 = path[i].add(fwd.scale(across0)).add(face.scale(0.12));
                    Vec3 dir = i == n ? along.add(face.scale(0.6)).normalize() : face;
                    float len = (i == n ? 0.42f : 0.3f) * (0.85f + 0.15f * ((i + j) % 3));
                    Solids.spike(pose, buffers, FANG, foot2, foot2.add(dir.scale(len)), 0.15f, 4, i + j, whole);
                }
            }
        }
    }

    // ================================================================ a bone wyrm

    /** A bone wyrm's way: points along its arc, how far along it each is, and where it carries on under the ground at each end. */
    private record Arc(Vec3[] pts, float[] run, float length, Vec3 out, Vec3 in) {
        static Arc of(Vec3 from, Vec3 to) {
            int n = 48;
            Vec3[] pts = new Vec3[n + 1];
            float[] run = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                pts[i] = MagePath.wyrmAt(from, to, i / (double) n);
                if (i > 0) run[i] = run[i - 1] + (float) pts[i].distanceTo(pts[i - 1]);
            }
            return new Arc(pts, run, run[n], pts[1].subtract(pts[0]).normalize(), pts[n].subtract(pts[n - 1]).normalize());
        }

        /** The point {@code s} along it: below the ground (on the way it came up, or went down) past its ends. */
        Vec3 at(float s) {
            int n = pts.length - 1;
            if (s <= 0) return pts[0].add(out.scale(s));
            if (s >= length) return pts[n].add(in.scale(s - length));
            int lo = 0, hi = n;
            while (hi - lo > 1) {
                int mid = (lo + hi) >>> 1;
                if (run[mid] <= s) lo = mid;
                else hi = mid;
            }
            float span = run[hi] - run[lo];
            return pts[lo].lerp(pts[hi], span < 1.0e-5f ? 0 : (s - run[lo]) / span);
        }
    }

    private static void wyrm(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float age, float time) {
        int c = p.color();
        Vec3 to = target(p), from = MagePath.wyrmFrom(origin, to);
        Arc arc = Arc.of(from.subtract(at), to.subtract(at));
        float dive = p.duration() / 20f;
        float body = arc.length() * WYRM_BODY;
        float headAt = arc.length() * age / dive;
        int n = Mth.clamp(Math.round(body / BONE_GAP), 8, 26);
        float gap = body / n;
        Solids.Mat bone = new Solids.Mat(Solids.STONE, false, mix(c, 0xDCD2BC, 0.8f));
        Solids.Mat pale = new Solids.Mat(Solids.STONE, false, mix(c, 0xF0EADC, 0.85f));
        Solids.Mat eye = new Solids.Mat(Solids.HOT, false, mix(c, 0xA050FF, 0.6f));
        for (int i = n; i >= 0; i--) {
            float s = headAt - i * gap;
            // only what is out of the ground (or nearly) is drawn
            if (s < -0.8f || s > arc.length() + 0.8f) continue;
            Vec3 here = arc.at(s);
            Vec3 along = arc.at(s + 0.05f).subtract(arc.at(s - 0.05f)).normalize();
            Vec3 up = UP.subtract(along.scale(along.y));
            up = up.lengthSqr() < 1.0e-4 ? flat(from, to) : up.normalize();
            Vec3 across = along.cross(up).normalize();
            float k = i / (float) n;
            if (i == 0) {
                skull(pose, buffers, camera, at, bone, pale, eye, here, along, up, across, c, time);
                continue;
            }
            float r = 0.3f * (1 - 0.62f * k) + 0.05f;
            // a vertebra: a spool of bone along the way it runs
            Solids.lathe(pose, buffers, bone, here.subtract(along.scale(gap * 0.42)), along,
                    new float[]{0, 0, r * 0.75f, 0, r, gap * 0.2f, r * 0.62f, gap * 0.42f, r, gap * 0.64f, r * 0.75f, gap * 0.84f, 0, gap * 0.84f}, 8,
                    i * 0.5f, 1, 2, 1);
            // a spine standing off its back, raked back
            Solids.spike(pose, buffers, pale, here.add(up.scale(r * 0.8)), here.add(up.scale(r + 0.32f * (1 - 0.5f * k))).subtract(along.scale(0.18)),
                    0.12f * (1 - 0.4f * k), 4, i, 1);
            // ribs round the front of it
            if (i >= 2 && i <= Math.min(10, n - 3)) {
                float rib = 0.62f * (1 - 0.45f * (i - 2) / 8f);
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 sd = across.scale(side);
                    Vec3[] pts = {here.add(sd.scale(r * 0.8)), here.add(sd.scale(rib * 0.9)).subtract(up.scale(rib * 0.25)),
                            here.add(sd.scale(rib)).subtract(up.scale(rib * 0.75)), here.add(sd.scale(rib * 0.45)).subtract(up.scale(rib * 1.2))};
                    Solids.sweep(pose, buffers, pale, pts, new float[]{0.045f, 0.04f, 0.03f, 0.012f}, 5, 0, 0, 1, 2, null);
                }
            }
        }
    }

    /** A wyrm's skull at {@code at2}, facing {@code along}: a cranium, a long snout, its jaw working, horns raked back, eyes burning. */
    private static void skull(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 origin, Solids.Mat bone, Solids.Mat pale, Solids.Mat eye,
                              Vec3 at2, Vec3 along, Vec3 up, Vec3 across, int c, float time) {
        Solids.ball(pose, buffers, bone, at2.add(up.scale(0.05)), 0.32f, 0, 1);
        Vec3 snout = at2.add(along.scale(0.2));
        Solids.sweep(pose, buffers, bone, new Vec3[]{snout, snout.add(along.scale(0.35)).subtract(up.scale(0.05)), snout.add(along.scale(0.62)).subtract(up.scale(0.09))},
                new float[]{0.24f, 0.17f, 0.07f}, 7, 0, 0, 1, 2, null);
        // the jaw, snapping
        float gape = 0.12f + 0.1f * Math.abs(Mth.sin(time * 0.35f));
        Vec3 hinge = at2.subtract(up.scale(0.14)).add(along.scale(0.05));
        Vec3 jawDir = along.subtract(up.scale(gape * 1.6)).normalize();
        Solids.sweep(pose, buffers, bone, new Vec3[]{hinge, hinge.add(jawDir.scale(0.4)), hinge.add(jawDir.scale(0.68))}, new float[]{0.13f, 0.08f, 0.035f}, 6,
                0, 0, 1, 2, null);
        for (int i = 0; i < 4; i++) {
            Vec3 top = snout.add(along.scale(0.12 + 0.13 * i)).subtract(up.scale(0.12 - 0.01 * i));
            for (int s = -1; s <= 1; s += 2) {
                Vec3 tooth = top.add(across.scale(s * (0.12 - 0.02 * i)));
                Solids.spike(pose, buffers, pale, tooth, tooth.subtract(up.scale(0.13)).add(along.scale(0.02)), 0.05f, 4, i, 1);
            }
        }
        // eyes and horns
        for (int s = -1; s <= 1; s += 2) {
            Vec3 socket = at2.add(along.scale(0.16)).add(up.scale(0.12)).add(across.scale(0.17 * s));
            Solids.ball(pose, buffers, eye, socket, 0.06f, 0, 1);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), socket, 0.16f, mix(c, 0xB070FF, 0.6f), 0.7f, time * 4 + s * 40);
            Vec3 root = at2.subtract(along.scale(0.08)).add(up.scale(0.2)).add(across.scale(0.17 * s));
            Solids.sweep(pose, buffers, pale, new Vec3[]{root, root.subtract(along.scale(0.28)).add(up.scale(0.2)).add(across.scale(0.08 * s)),
                            root.subtract(along.scale(0.6)).add(up.scale(0.32)).add(across.scale(0.16 * s))}, new float[]{0.08f, 0.05f, 0},
                    6, 0.1f, 0, 1, 2, null);
        }
    }

    // ================================================================ an orrery

    /** Which planet a throw flings: 0 the ember world, 1 the ice world, 2 the gold world. */
    private static int planet(SkillFxPayload p) {
        return Mth.clamp(Math.round(-p.size()) - 1, 0, 2);
    }

    /**
     * Ring {@code i}'s axis at game time {@code time}: tipped over by its tilt, turning slowly about the upright. Seen
     * through the archon's own eyes ({@code low}) the rings lie nearly flat about their waist, so they never cross the view.
     */
    private static Vec3[] ringFrame(int i, float time, boolean low) {
        float phi = RING_PHASE[i] + RING_TURN[i] * time, tilt = RING_TILT[i] * (low ? LOW_TILT : 1);
        Vec3 n = new Vec3(Mth.sin(tilt) * Mth.cos(phi), Mth.cos(tilt), Mth.sin(tilt) * Mth.sin(phi));
        Vec3 e1 = new Vec3(-Mth.sin(phi), 0, Mth.cos(phi));
        Vec3 e2 = n.cross(e1).normalize();
        return new Vec3[]{n, e1, e2};
    }

    /** Where planet {@code i} is on its ring at game time {@code time}, from the rings' heart, the rings opened {@code open} of the way. */
    private static Vec3 ringPoint(int i, float time, float open, boolean low) {
        Vec3[] f = ringFrame(i, time, low);
        float th = i * 2.2f + PLANET_RUN[i] * time;
        return f[1].scale(Mth.cos(th) * RING[i] * open).add(f[2].scale(Mth.sin(th) * RING[i] * open));
    }

    private static void planetBody(PoseStack pose, MultiBufferSource buffers, Camera camera, int i, Vec3 centre, float time, float presence) {
        if (presence <= 0.01f) return;
        float r = PLANET[i];
        switch (i) {
            case 0 -> {
                Solids.ball(pose, buffers, new Solids.Mat(Solids.MAGMA, false, 0x5A1C08), centre, r, time * 0.05f, presence);
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), centre, r * 2.2f, 0xFF7A2A, 0.35f * presence, time);
            }
            case 1 -> {
                Solids.ball(pose, buffers, new Solids.Mat(Solids.CRYSTAL, true, 0x9AD8FF), centre, r, time * 0.04f, presence);
                Vec3 tilt = new Vec3(0.35, 1, 0.2).normalize();
                Solids.lathe(pose, buffers, new Solids.Mat(Solids.CRYSTAL, false, 0xCFEFFF), centre.subtract(tilt.scale(0.012)), tilt,
                        new float[]{r * 1.35f, 0, r * 1.9f, 0, r * 1.9f, 0.024f, r * 1.35f, 0.024f, r * 1.35f, 0}, 20, 0, 1, 1, presence);
            }
            default -> {
                Solids.ball(pose, buffers, new Solids.Mat(Solids.METAL, false, 0xE0B84A), centre, r, time * 0.03f, presence);
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), centre, r * 1.8f, 0xFFD870, 0.25f * presence, -time);
            }
        }
    }

    private static void orrery(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                               float age, float life, float time, boolean self) {
        int c = p.color();
        float open = SkinFx.easeOut(age / 0.4f) * (1 - smooth((age - (life - 0.35f)) / 0.35f));
        float whole = clamp01(age / 0.15f) * clamp01((life - age) / 0.3f);
        if (whole <= 0.01f) return;
        Vec3 heart = (e != null ? Vec3.ZERO : origin.subtract(at)).add(0, self ? ORRERY_HEART_LOW : ORRERY_HEART, 0);
        float[] out = e != null ? OUT.get(e.getId()) : null;
        for (int i = 0; i < 3; i++) {
            Vec3[] f = ringFrame(i, time, self);
            float rad = RING[i] * open;
            if (rad < 0.05f) continue;
            int n = 40;
            Vec3[] path = new Vec3[n + 1];
            float[] w = new float[n + 1], al = new float[n + 1];
            for (int j = 0; j <= n; j++) {
                // a little past a whole turn: a sweep whose ends meet draws nothing
                double th = Mth.TWO_PI * j / n * 1.02;
                path[j] = heart.add(f[1].scale(Math.cos(th) * rad)).add(f[2].scale(Math.sin(th) * rad));
                w[j] = 0.045f;
                al[j] = whole;
            }
            Solids.sweep(pose, buffers, BRASS, path, w, 6, 0, 0, 8, 2, al);
            // studs marking its turn
            for (int j = 0; j < 6; j++) {
                double th = Mth.TWO_PI * j / 6 + 0.4 * i;
                Solids.ball(pose, buffers, BRASS, heart.add(f[1].scale(Math.cos(th) * rad)).add(f[2].scale(Math.sin(th) * rad)), 0.07f, 0, whole);
            }
            // its planet, unless it is flung
            if (out != null && out[i] > time) continue;
            planetBody(pose, buffers, camera, i, heart.add(ringPoint(i, time, open, self)), time, whole);
        }
        // a small sun over the archon's head
        if (!self) {
            float h = e != null ? e.getBbHeight() : 1.8f;
            Vec3 sun = heart.add(0, h - ORRERY_HEART + 0.55, 0);
            Solids.ball(pose, buffers, new Solids.Mat(Solids.HOT, false, mix(c, 0xFFF0C8, 0.7f)), sun, 0.16f * open, time * 0.1f, whole);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), sun, 0.55f * open, mix(c, 0xFFF0C8, 0.5f), 0.6f * whole, time * 2);
        }
    }

    private static void thrown(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, long seed,
                               float age, float life, float time, boolean self) {
        int planet = planet(p);
        Vec3 heart = new Vec3(0, self ? ORRERY_HEART_LOW : ORRERY_HEART, 0);
        Vec3 aim = target(p).subtract(at);
        float flight = Math.max(0.05f, p.duration() / 20f), back = MagePath.ORRERY_BACK / 20f;
        if (age < flight) {
            // out to what it is flung at, gathering speed, a streak of its light behind it
            int trail = 6;
            Vec3[] pts = new Vec3[trail];
            float[] w = new float[trail], al = new float[trail];
            for (int j = 0; j < trail; j++) {
                float k = clamp01((age - j * 0.03f) / flight);
                Vec3 home = heart.add(ringPoint(planet, time - j * 0.6f, 1, self));
                pts[j] = home.lerp(aim, k * k).add(0, Mth.sin(k * k * Mth.PI) * 0.6, 0);
                w[j] = PLANET[planet] * 1.6f * (1 - j / (float) trail);
                al[j] = 0.7f * (1 - j / (float) trail);
            }
            int[] glow = {0xFF7A2A, 0xBFE8FF, 0xFFD870};
            Skins.ribbon(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), pts, w, al, glow[planet], 0, 0);
            planetBody(pose, buffers, camera, planet, pts[0], time, 1);
            return;
        }
        // it strikes, and swings back to its ring
        float since = age - flight;
        Solids.Mat[] shards = {new Solids.Mat(Solids.MAGMA, false, 0x5A1C08), new Solids.Mat(Solids.CRYSTAL, true, 0x9AD8FF),
                new Solids.Mat(Solids.METAL, false, 0xE0B84A)};
        Solids.burst(pose, buffers, shards[planet], aim, null, seed, 7, 0.4f, since, 0.45f);
        float k = clamp01(since / back);
        k = 1 - (1 - k) * (1 - k);
        Vec3 home = heart.add(ringPoint(planet, time, 1, self));
        Vec3 pos = aim.lerp(home, k).add(0, Mth.sin(k * Mth.PI) * 0.8, 0);
        planetBody(pose, buffers, camera, planet, pos, time, clamp01((life - age) / 0.05f + 0.5f));
    }

    private MagePathFx() {}
}
