package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.HealerSkills;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The healer's things, made solid: a glass flask of holy water that bursts where it lands, strips of linen wound round
 * a hunter, a bronze bell brought down over a monster and tolling, a seed of life budding on a hunter's shoulder that
 * opens into a flower, and a censer swung round on its chain that is then set down smoking. Drawn for
 * {@link SkillWorldFx} like {@link RangerFx}: positions are relative to the pose's origin, which sits at {@code at}.
 */
final class HealerFx {
    /** Bronze for the bell and the censer: the lines cut into it shine in its own warm hue. */
    private static final Solids.Mat BRONZE = new Solids.Mat(Solids.METAL, false, 0xB0803E);
    private static final Solids.Mat GLASS = new Solids.Mat(Solids.WATER, true, 0xE4F2FF);
    private static final Solids.Mat CORK = new Solids.Mat(Solids.BARK, false, 0x8A6A44);
    private static final Solids.Mat PETAL = new Solids.Mat(Solids.CRYSTAL, false, 0xFFE6EE);
    private static final Solids.Mat POLLEN = new Solids.Mat(Solids.HOT, false, 0xFFD860);

    /** Outlines turned on the lathe, (radius, height) pairs: up the outside, and down the inside of what is hollow. */
    private static final float[] FLASK = {0, 0, 0.13f, 0.012f, 0.21f, 0.08f, 0.235f, 0.18f, 0.21f, 0.28f, 0.13f, 0.345f, 0.075f, 0.385f,
            0.068f, 0.5f, 0.085f, 0.515f, 0.085f, 0.54f, 0, 0.54f};
    private static final float[] FLASK_WATER = {0, 0.02f, 0.12f, 0.03f, 0.19f, 0.09f, 0.21f, 0.18f, 0.18f, 0.26f, 0, 0.26f};
    private static final float[] FLASK_CORK = {0, 0.5f, 0.07f, 0.5f, 0.075f, 0.6f, 0.06f, 0.63f, 0, 0.63f};
    /** A bell a block across its mouth and a block high: hollow, its lip thick where it is struck. */
    private static final float[] BELL = {0, 0.9f, 0.5f, 0.88f, 0.56f, 0.75f, 0.58f, 0.55f, 0.65f, 0.35f, 0.79f, 0.2f, 0.88f, 0.07f, 0.9f, 0,
            1, 0, 0.98f, 0.08f, 0.86f, 0.2f, 0.72f, 0.35f, 0.64f, 0.55f, 0.62f, 0.75f, 0.58f, 0.88f, 0.45f, 0.96f, 0.25f, 1, 0, 1};
    /** A censer: a round bowl, a lip, a pierced dome and a knob its chain hangs from. */
    private static final float[] CENSER = {0, 0, 0.08f, 0.006f, 0.16f, 0.04f, 0.23f, 0.1f, 0.27f, 0.18f, 0.28f, 0.24f, 0.3f, 0.245f, 0.3f, 0.27f,
            0.27f, 0.28f, 0.24f, 0.36f, 0.18f, 0.44f, 0.11f, 0.5f, 0.07f, 0.53f, 0.07f, 0.57f, 0.1f, 0.6f, 0.07f, 0.64f, 0, 0.65f};
    private static final float CENSER_TALL = 0.65f;
    /** A bud: a drop shape closed on itself. */
    private static final float[] BUD = {0, 0, 0.045f, 0.02f, 0.075f, 0.075f, 0.08f, 0.13f, 0.06f, 0.19f, 0.03f, 0.235f, 0, 0.255f};

    /** Ticks the censer swings round, then how long it takes to set it down. */
    private static final int SWING = HealerSkills.LAP_TICKS * HealerSkills.LAPS;
    private static final float SET_DOWN = 0.3f;

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case FLASK -> lasting + 1;
            case BANDAGE -> lasting + 0.4f;
            case BELL -> lasting + 0.6f;
            case SEED -> p.size() < 0.05f ? 1.4f : lasting + 0.3f;
            case CENSER -> lasting + 0.5f;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static boolean moment(float age, float at) {
        return age >= at && age < at + 0.051f;
    }

    /** The throwing hand, raised: a little to the right of the body. */
    private static Vec3 hand(Vec3 origin, float yaw) {
        Vec3 f = Vec3.directionFromRotation(0, yaw);
        return origin.add(f.x * 0.4 - f.z * 0.3, 1.5, f.z * 0.4 + f.x * 0.3);
    }

    /** The way a body faces: its torso's turn for a creature, else where it looks. */
    private static float bodyYaw(Entity e, float partial) {
        return e instanceof LivingEntity le ? Mth.rotLerp(partial, le.yBodyRotO, le.yBodyRot) : e.getViewYRot(partial);
    }

    /** Where a seed of life sits on its bearer, from their feet: just over their right shoulder. */
    private static Vec3 perch(@Nullable Entity e, float partial) {
        if (e == null) return new Vec3(0.38, 1.8, 0);
        Vec3 f = Vec3.directionFromRotation(0, bodyYaw(e, partial));
        return new Vec3(-f.z * 0.38, e.getBbHeight() * 0.83 + 0.32, f.x * 0.38);
    }

    /** The middle of a swung censer, from the swinger's feet, {@code ticks} into its swing begun facing {@code yaw}. */
    private static Vec3 swung(float yaw, float ticks, float reach) {
        Vec3 dir = Vec3.directionFromRotation(0, HealerSkills.censerYaw(yaw, ticks));
        float out = Mth.lerp(SkinFx.easeOut(Mth.clamp(ticks / 2.5f, 0, 1)), 1.2f, reach - 0.1f);
        return dir.scale(out).add(0, 1.15, 0);
    }

    /** Where the censer is set down once swung: on the ground a step before where the healer stood. */
    private static Vec3 rest(Vec3 origin, float yaw) {
        return origin.add(Vec3.directionFromRotation(0, yaw).scale(0.8));
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin) {
        int c = p.color();
        int pale = mix(c, 0xFFFFFF, 0.55f);
        switch (p.kind()) {
            case BANDAGE -> {
                if (e == null) break;
                FxParticles.motes(e.getX(), e.getY() + e.getBbHeight() * 0.6, e.getZ(), 0.45, 10, pale, 0.03f);
            }
            case SEED -> {
                // on your own shoulder you can't see it: what it sheds is shed before your eyes instead
                boolean own = e != null && ArtDivine.firstPerson(e);
                Vec3 at = own ? e.getEyePosition().add(e.getLookAngle().scale(1.2)).add(0, -0.5, 0)
                        : (e != null ? e.position() : origin).add(perch(e, 1));
                if (p.size() < 0.05f) {
                    // it opens: petals thrown off it, light rising all round its bearer
                    FxParticles.flutter(FxParticles.Tex.PETAL, at.x, at.y, at.z, 0.25, 18, 0.12f, 0xFFE0EA, 0.11f);
                    if (!own) FxParticles.flash(at.x, at.y, at.z, 1.3f, pale);
                    if (e != null) FxParticles.motes(e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 0.55, 20, c, 0.05f);
                } else {
                    FxParticles.flutter(FxParticles.Tex.LEAF, at.x, at.y, at.z, 0.1, 4, 0.05f, mix(c, 0x3A7A22, 0.4f), 0.11f);
                    FxParticles.motes(at.x, at.y, at.z, 0.15, 6, c, 0.02f);
                }
            }
            case CENSER -> {
                Vec3 h = hand(origin, e != null ? e.getYRot() : 0);
                FxParticles.embers(h.x, h.y, h.z, 0.2, 5, mix(c, 0xFF8030, 0.5f));
            }
            default -> {}
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, float yaw, float age) {
        Vec3 t = target(p);
        int c = p.color();
        int pale = mix(c, 0xFFFFFF, 0.55f);
        float lands = p.duration() / 20f;
        switch (p.kind()) {
            case FLASK -> {
                if (!moment(age, lands)) break;
                // glass, holy water flung up, and light rising out of where it soaked in
                float r = p.size();
                FxParticles.shards(t.x, t.y + 0.25, t.z, 8, 0.25f, 0xF4FAFF, 0.08f);
                FxParticles.drops(t.x, t.y + 0.2, t.z, 26, 0.38f, mix(c, 0x80C8FF, 0.3f));
                FxParticles.groundGlow(t.x, t.y, t.z, r, 26, pale, 0.45f);
                for (int i = 0; i < 16; i++) {
                    double a = FxParticles.RANDOM.nextDouble() * Mth.TWO_PI, d = Math.sqrt(FxParticles.RANDOM.nextDouble()) * r;
                    FxParticles.motes(t.x + Math.cos(a) * d, t.y + 0.15, t.z + Math.sin(a) * d, 0.1, 1, pale, 0.05f);
                }
            }
            case BELL -> {
                float drop = HealerSkills.BELL_DROP / 20f;
                int gold = mix(c, 0xFFE8A0, 0.3f);
                if (moment(age, drop)) {
                    // it lands: the ground gives under its weight
                    float r = mouth(p);
                    SkillMatter.crater(level, t, r + 0.8f, 7, 4, level.random.nextLong());
                    FxParticles.dust(level, t.x, t.y, t.z, r * 2 + 1.5f, 12, 0.45f);
                    FxParticles.sparks(t.x, t.y + 0.1, t.z, 14, 0.4f, gold, 0.05f);
                    SkillShake.hit(t, 0.45f, 14, SkillShake.SLAM);
                }
                for (int i = 0; i < 3; i++) {
                    if (!moment(age, drop + i * HealerSkills.TOLL_GAP / 20f)) continue;
                    FxParticles.shockwave(t.x, t.y, t.z, (float) HealerSkills.TOLL_RADIUS + 0.5f, 14, gold, 0.55f);
                    if (i > 0) SkillShake.hit(t, 0.12f, 10, SkillShake.BLAST);
                }
            }
            case SEED -> {
                if (p.size() < 0.05f || e == null || Math.floorMod((int) (age * 20), 10) != 0 || ArtDivine.firstPerson(e)) break;
                Vec3 at = e.position().add(perch(e, 1));
                FxParticles.motes(at.x, at.y, at.z, 0.1, 1, c, 0.02f);
            }
            case CENSER -> {
                float ticks = age * 20;
                if (ticks < SWING) {
                    // smoke and embers streaming off it as it goes round
                    Vec3 at = (e != null ? e.position() : origin).add(swung(yaw, ticks, p.size()));
                    FxParticles.add(FxParticles.Tex.SMOKE, at.x, at.y + 0.2, at.z, 0, 0.02, 0)
                            .frame(FxParticles.RANDOM.nextInt(16)).blend().life(FxParticles.rf(18, 30)).size(0.25f, 0.8f).color(0xD8D2C8)
                            .alpha(0.45f).fade(0.05f, 0.4f).drag(0.9f);
                    if (Math.floorMod((int) ticks, 2) == 0) FxParticles.embers(at.x, at.y + 0.3, at.z, 0.1, 1, mix(c, 0xFF8030, 0.5f));
                    break;
                }
                if (age > lands) break;
                // set down, it smokes; its incense hangs low round where the healer stood
                Vec3 pot = rest(origin, yaw);
                int incense = mix(c, 0xFFF4E0, 0.6f);
                if (Math.floorMod((int) ticks, 3) == 0) {
                    FxParticles.add(FxParticles.Tex.SMOKE, pot.x, pot.y + 0.65, pot.z, FxParticles.rnd(0.01), 0.04, FxParticles.rnd(0.01))
                            .frame(FxParticles.RANDOM.nextInt(16)).blend().life(FxParticles.rf(30, 46)).size(0.2f, 0.9f).color(incense)
                            .alpha(0.4f).fade(0.1f, 0.4f).drag(0.95f).swirl(0.008f);
                }
                double a = FxParticles.RANDOM.nextDouble() * Mth.TWO_PI;
                double d = Math.sqrt(FxParticles.RANDOM.nextDouble()) * HealerSkills.INCENSE_RADIUS;
                if (Math.floorMod((int) ticks, 2) == 0) {
                    FxParticles.motes(origin.x + Math.cos(a) * d, origin.y + 0.2, origin.z + Math.sin(a) * d, 0.1, 1, pale, 0.03f);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case FLASK -> flask(pose, buffers, camera, p, at, origin, yaw, look, age, life, seed);
            case BANDAGE -> bandage(pose, buffers, p, e, age, life, time, partial, self);
            case BELL -> bell(pose, buffers, camera, p, at, look, age, life, time, seed);
            case SEED -> {
                // on its bearer's shoulder, out of their own sight (it would sit on their eye)
                if (!self) seed(pose, buffers, camera, p, e, look, age, life, time, partial);
            }
            case CENSER -> censer(pose, buffers, camera, p, e, at, origin, yaw, look, age, life, time, seed, partial);
            default -> {}
        }
    }

    // ================================================================ a flask of holy water

    /** The holy water: clear and bright. */
    private static Solids.Mat holy(int c) {
        return new Solids.Mat(Solids.WATER, true, mix(c, 0x5AB0FF, 0.35f));
    }

    private static void flask(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw,
                              Skins.Look look, float age, float life, long seed) {
        int c = p.color();
        float fly = Math.max(0.05f, p.duration() / 20f);
        Vec3 from = hand(origin, yaw).subtract(at);
        Vec3 to = target(p).subtract(at);
        Vec3 d = to.subtract(from);
        if (age < fly) {
            // lobbed, turning end over end
            float k = age / fly;
            double arc = 0.6 + 0.1 * d.horizontalDistance();
            Vec3 pos = from.lerp(to, k).add(0, arc * 4 * k * (1 - k), 0);
            Vec3 flat = new Vec3(d.x, 0, d.z);
            Vec3 side = flat.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : flat.normalize().cross(new Vec3(0, 1, 0));
            Vec3 up = new Vec3(0, 1, 0);
            float turn = -age * 15;
            Vec3 axis = up.scale(Mth.cos(turn)).add(side.cross(up).scale(Mth.sin(turn)));
            Vec3 foot = pos.subtract(axis.scale(0.24));
            Solids.lathe(pose, buffers, GLASS, foot, axis, FLASK, 12, 0, 1, 1.5f, 1);
            Solids.lathe(pose, buffers, holy(c), foot, axis, FLASK_WATER, 10, 0, 1, 1.5f, 1);
            Solids.lathe(pose, buffers, CORK, foot, axis, FLASK_CORK, 8, 0, 1, 2, 1);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), pos.subtract(axis.scale(0.06)), 0.4f, look.light(c), 0.45f, age * 200);
            return;
        }
        float since = age - fly;
        float r = p.size();
        Solids.Mat water = holy(c);
        // the glass flies apart
        Solids.burst(pose, buffers, GLASS, to.add(0, 0.25, 0), new Vec3(0, 0.6, 0), seed, 9, 0.45f, since, 0.5f);
        // the water leaps up in a crown, and falls back
        float leap = Mth.clamp(since / 0.1f, 0, 1) * Mth.clamp(1 - (since - 0.1f) / 0.35f, 0, 1);
        if (leap > 0.01f) {
            RandomSource rs = RandomSource.create(seed);
            for (int i = 0; i < 14; i++) {
                double ang = Mth.TWO_PI * i / 14 + rs.nextFloat() * 0.3;
                double dist = 0.3 + 0.25 * rs.nextFloat() + since * 1.2;
                Vec3 foot = to.add(Math.cos(ang) * dist, 0, Math.sin(ang) * dist);
                Vec3 lean = new Vec3(Math.cos(ang) * 0.6, 1, Math.sin(ang) * 0.6).normalize();
                Solids.spike(pose, buffers, water, foot, foot.add(lean.scale((0.45 + 0.4 * rs.nextFloat()) * leap)), 0.13f, 5, (float) ang, leap);
            }
            Solids.spike(pose, buffers, water, to, to.add(0, 1.1 * leap, 0), 0.2f, 6, 0, leap);
        }
        // and soaks out over the ground as far as it reaches, shining, then is gone
        float spread = SkinFx.easeOut(Mth.clamp(since / 0.25f, 0, 1));
        float dry = Mth.clamp((life - age) / 0.5f, 0, 1);
        float rr = r * spread;
        Solids.lathe(pose, buffers, water, to.add(0, 0.01, 0), new Vec3(0, 1, 0), new float[]{0, 0, rr, 0.012f, rr * 0.9f, 0.035f, 0, 0.04f},
                32, 0, 2, 0.4f, dry);
        if (since < 0.15f) {
            float k = 1 - since / 0.15f;
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), to.add(0, 0.4, 0), 1.2f * (0.5f + k), 0xFFFFFF, k, seed % 90);
        }
    }

    // ================================================================ linen bound round a hunter

    private static void bandage(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, @Nullable Entity e, float age, float life, float time,
                                float partial, boolean self) {
        // round the hunter's own body their eyes would sit inside the linen: it is seen by the others
        if (e == null || self) return;
        Solids.Mat linen = new Solids.Mat(Solids.CLOTH, false, mix(p.color(), 0xF6F0E2, 0.6f));
        float h = e.getBbHeight();
        float w = Math.max(0.3f, p.size());
        Vec3 f = Vec3.directionFromRotation(0, bodyYaw(e, partial));
        Vec3 right = new Vec3(-f.z, 0, f.x);
        float across = w * 0.45f, deep = w * 0.25f + 0.02f;
        float presence = Mth.clamp((life - age) / 0.4f, 0, 1);
        // three strips wound on one after another: round the chest, round the waist, and one across from shoulder to hip
        float[][] strips = {{0.64f, 0.78f, 1.5f, 1, 0}, {0.45f, 0.57f, 1.4f, -1, 0.1f}, {0.8f, 0.46f, 1f, 1, 0.2f}};
        for (int s = 0; s < strips.length; s++) {
            float[] st = strips[s];
            float wound = SkinFx.easeOut(Mth.clamp((age - st[4]) / 0.35f, 0, 1));
            if (wound <= 0.02f) continue;
            int n = Math.max(3, Math.round(36 * st[2] * wound));
            Vec3[] path = new Vec3[n + 1], side = new Vec3[n + 1];
            float[] wide = new float[n + 1], al = new float[n + 1];
            for (int i = 0; i <= n; i++) {
                float k = wound * i / n;
                double ang = st[3] * k * st[2] * Mth.TWO_PI + s * 1.3;
                double y = h * Mth.lerp(k, st[0], st[1]);
                path[i] = right.scale(Math.sin(ang) * across).add(f.scale(Math.cos(ang) * deep)).add(0, y, 0);
                wide[i] = 0.11f;
                al[i] = presence;
            }
            for (int i = 0; i <= n; i++) {
                // its width square to the way it runs, near enough upright
                Vec3 tan = path[Math.min(n, i + 1)].subtract(path[Math.max(0, i - 1)]).normalize();
                side[i] = new Vec3(0, 1, 0).subtract(tan.scale(tan.y));
            }
            Solids.band(pose, buffers, linen, path, side, wide, 0.018f, 4, al);
            if (s == 0 && wound >= 1) {
                // its loose end, hanging and stirring
                Vec3 end = path[n];
                Vec3 out = end.subtract(0, end.y, 0).normalize();
                Vec3[] tail = new Vec3[4];
                Vec3[] tside = new Vec3[4];
                float[] tw = new float[4], ta = new float[4];
                for (int i = 0; i < 4; i++) {
                    float k = i / 3f;
                    float stir = 0.04f * Mth.sin(time * 0.15f + k * 2);
                    tail[i] = end.add(out.scale(0.03 + 0.05 * k + stir)).add(0, -0.2 * k, 0);
                    tside[i] = out.cross(new Vec3(0, 1, 0));
                    tw[i] = 0.1f * (1 - 0.3f * k);
                    ta[i] = presence;
                }
                Solids.band(pose, buffers, linen, tail, tside, tw, 0.016f, 4, ta);
            }
        }
    }

    // ================================================================ a bronze bell

    /** The bell's mouth as it is drawn: wide enough to go over a body standing under it. */
    private static float mouth(SkillFxPayload p) {
        return Math.max(p.size(), 1.1f);
    }

    /**
     * Whether {@code e} stands under this bell while it is down over it: it is out of sight in there (else a body
     * broader than the bell's waist shows through the bronze). Not while it falls, nor once it is lifting off.
     */
    static boolean under(SkillFxPayload p, float age, float life, LivingEntity e, float partial) {
        if (age < HealerSkills.BELL_DROP / 20f || age > life - 0.45f) return false;
        float r = mouth(p);
        if (e.getBbHeight() > r * 2.1f) return false;
        Vec3 at = e.getPosition(partial);
        double dx = at.x - p.x(), dy = at.y - p.y(), dz = at.z - p.z();
        return dx * dx + dz * dz < r * r * 0.81 && dy > -0.5 && dy < r;
    }

    private static void bell(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Skins.Look look, float age, float life,
                             float time, long seed) {
        int c = p.color();
        float r = mouth(p);
        float tall = r * 2.1f;
        Vec3 g = target(p).subtract(at);
        float drop = HealerSkills.BELL_DROP / 20f;
        float gap = HealerSkills.TOLL_GAP / 20f;
        // brought down out of the sky, and at the end drawn back up into it
        float fall = Mth.clamp(age / drop, 0, 1);
        float lift = Mth.clamp((age - (life - 0.6f)) / 0.6f, 0, 1);
        double y = 7 * (1 - fall * fall) + 3 * lift * lift;
        float presence = 1 - lift;
        // struck: it shudders, rocking a little on its lip and ringing through
        float since = -1;
        for (int i = 2; i >= 0; i--) {
            float s = age - (drop + i * gap);
            if (s >= 0) {
                since = s;
                break;
            }
        }
        float rock = since < 0 ? 0 : 4 * Mth.DEG_TO_RAD * (float) Math.exp(-since * 5) * Mth.sin(since * 35);
        float ring = since < 0 ? 0 : 0.035f * (float) Math.exp(-since * 8) * Mth.sin(since * 70);
        Solids.Mat bronze = BRONZE.tint(mix(c, 0xB0803E, 0.55f));
        pose.pushPose();
        pose.translate(g.x, g.y + y, g.z);
        float spin = (seed & 0xFFFF) / 65535f * Mth.TWO_PI;
        pose.mulPose(new Quaternionf().rotationAxis(rock, Mth.cos(spin), 0, Mth.sin(spin)));
        pose.scale(1 + ring, 1, 1 + ring);
        Vec3 up = new Vec3(0, 1, 0);
        float[] outline = new float[BELL.length];
        for (int i = 0; i < BELL.length; i += 2) {
            outline[i] = BELL[i] * r;
            outline[i + 1] = BELL[i + 1] * tall;
        }
        Solids.lathe(pose, buffers, bronze, Vec3.ZERO, up, outline, 24, spin, 2, 0.35f, presence);
        // a raised band round its lip and one round its shoulder, the loop it hung from, and the clapper inside
        band(pose, buffers, bronze, 0.06f * tall, 0.995f * r, 0.05f * r, presence);
        band(pose, buffers, bronze, 0.87f * tall, 0.585f * r, 0.04f * r, presence);
        Solids.link(pose, buffers, bronze, new Vec3(0, tall + 0.14 * r, 0), up, 0.34f * r, 0.26f * r, 0.07f * r, spin, presence);
        float swing = since < 0 ? 0 : -6 * (float) Math.exp(-since * 4) * Mth.sin(since * 22);
        Vec3 bob = new Vec3(Mth.cos(spin) * swing * 0.02 * r, 0.2 * tall, Mth.sin(spin) * swing * 0.02 * r);
        Solids.sweep(pose, buffers, bronze, new Vec3[]{new Vec3(0, 0.88 * tall, 0), bob.add(0, 0.08 * tall, 0)}, new float[]{0.03f * r, 0.03f * r}, 5, 0, 0, 1,
                1, new float[]{presence, presence});
        Solids.ball(pose, buffers, bronze, bob, 0.15f * r, 0, presence);
        pose.popPose();
        if (since >= 0 && since < 0.5f) {
            // the toll made visible: a ring of its light running out to where it reaches
            float k = since / 0.5f;
            float reach = Mth.lerp(SkinFx.easeOut(k), r * 1.05f, (float) HealerSkills.TOLL_RADIUS);
            Skins.ring(pose, buffers, ModRenderTypes.energy(Skins.BEAM), g.add(0, tall * 0.4 + y, 0), reach, 0.22f, look.light(c), (1 - k) * 0.8f * presence,
                    time * 0.02f, 3);
            Skins.ring(pose, buffers, ModRenderTypes.energy(Skins.BEAM), g.add(0, 0.12 + y, 0), reach * 0.92f, 0.14f, look.light(c), (1 - k) * 0.5f * presence,
                    -time * 0.02f, 3);
            if (since < 0.12f) {
                float kk = 1 - since / 0.12f;
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), g.add(0, tall + y, 0), 1.1f * (0.5f + kk), look.light(c), kk,
                        seed % 90);
            }
        }
        if (fall < 1) {
            // the air it tears through, coming down
            Vec3 top = g.add(0, y + tall, 0);
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.WIND), top, top.add(0, 3, 0), 4, r * 1.2f, kk -> 1 - kk * 0.6f, 0.35f,
                    kk -> 1 - kk, look.light(c), -time * 0.2f, 0.4f);
        }
    }

    /** A raised band of bronze round the bell at {@code height}, {@code radius} out, {@code thick} through. */
    private static void band(PoseStack pose, MultiBufferSource buffers, Solids.Mat mat, float height, float radius, float thick, float presence) {
        int n = 32;
        Vec3[] path = new Vec3[n + 1];
        float[] rad = new float[n + 1], al = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            double th = Mth.TWO_PI * i / n;
            path[i] = new Vec3(Math.cos(th) * radius, height, Math.sin(th) * radius);
            rad[i] = thick;
            al[i] = presence;
        }
        Solids.sweep(pose, buffers, mat, path, rad, 5, 0, 0, 1, 2, al);
    }

    // ================================================================ a seed of life

    private static void seed(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Skins.Look look, float age,
                             float life, float time, float partial) {
        int c = p.color();
        Vec3 perch = perch(e, partial).add(0, 0.04 * Mth.sin(time * 0.12f), 0);
        Solids.Mat green = new Solids.Mat(Solids.BARK, false, mix(c, 0x2E6A1A, 0.5f));
        float turn = time * 0.02f;
        Vec3 up = new Vec3(0, 1, 0);
        if (p.size() < 0.05f) {
            // it opens: petals unfolding round a heart of light, the flower swelling, then gone
            float open = SkinFx.easeOut(Mth.clamp(age / 0.25f, 0, 1));
            float grow = 1 + 1.2f * SkinFx.easeOut(Mth.clamp(age / 1f, 0, 1));
            float presence = Mth.clamp((life - age) / 0.4f, 0, 1);
            float tilt = Mth.lerp(open, 0.15f, 1.3f);
            for (int i = 0; i < 6; i++) {
                double th = turn + Mth.TWO_PI * i / 6;
                Vec3 radial = new Vec3(Math.cos(th), 0, Math.sin(th));
                Vec3 along = up.scale(Mth.cos(tilt)).add(radial.scale(Mth.sin(tilt)));
                Solids.leaf(pose, buffers, PETAL, perch.add(radial.scale(0.02 * grow)), along, radial.cross(up), 0.24f * grow, 0.14f * grow,
                        -0.04f * open * grow, presence);
            }
            for (int i = 0; i < 4; i++) {
                double th = turn + Mth.TWO_PI * (i + 0.5) / 4;
                Vec3 radial = new Vec3(Math.cos(th), 0, Math.sin(th));
                Solids.leaf(pose, buffers, green, perch.add(0, -0.02, 0), radial.add(0, -0.25, 0), radial.cross(up), 0.2f * grow, 0.09f * grow, 0.02f * grow,
                        presence);
            }
            Solids.ball(pose, buffers, POLLEN, perch.add(0, 0.03 * grow, 0), 0.05f * grow, time * 0.05f, presence);
            if (age < 0.3f) {
                float k = 1 - age / 0.3f;
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), perch, 0.9f * (0.4f + k), look.light(c), k, time * 3);
            }
            return;
        }
        if (e == null) return;
        // a bud on a short stem, sepals cupped round it, two leaves; it buds in as it is planted
        float grow = SkinFx.easeOut(Mth.clamp(age / 0.35f, 0, 1)) * 1.25f;
        float presence = Mth.clamp((life - age) / 0.3f, 0, 1);
        Solids.Mat bud = new Solids.Mat(Solids.CRYSTAL, false, mix(c, 0xF6FFE8, 0.55f));
        Solids.lathe(pose, buffers, bud, perch, up, scaled(BUD, grow), 8, turn, 1, 3, presence);
        for (int i = 0; i < 4; i++) {
            double th = turn + Mth.TWO_PI * i / 4;
            Vec3 radial = new Vec3(Math.cos(th), 0, Math.sin(th));
            Solids.leaf(pose, buffers, green, perch.add(radial.scale(0.02 * grow)).add(0, 0.015 * grow, 0), radial.scale(0.55).add(up), radial.cross(up),
                    0.14f * grow, 0.075f * grow, 0.035f * grow, presence);
        }
        Vec3 stemEnd = perch.add(0.01 * grow, -0.17 * grow, 0.03 * grow);
        Solids.sweep(pose, buffers, green, new Vec3[]{perch.add(0, 0.02 * grow, 0), perch.add(0.02 * grow, -0.08 * grow, 0.01 * grow), stemEnd},
                new float[]{0.014f * grow, 0.012f * grow, 0.008f * grow}, 5, 0, 0, 1, 2, new float[]{presence, presence, presence});
        for (int i = 0; i < 2; i++) {
            double th = turn + 0.6 + Math.PI * i;
            Vec3 radial = new Vec3(Math.cos(th), 0, Math.sin(th));
            Solids.leaf(pose, buffers, green, perch.add(0.015 * grow, -0.1 * grow, 0.015 * grow), radial.add(0, -0.3, 0), radial.cross(up), 0.16f * grow,
                    0.07f * grow, 0.03f * grow, presence);
        }
        // the life in it, breathing
        float pulse = 0.6f + 0.4f * Mth.sin(time * 0.15f);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), perch.add(0, 0.13 * grow, 0), 0.35f * grow, look.light(c),
                0.35f * pulse * presence, time);
    }

    private static float[] scaled(float[] outline, float k) {
        float[] out = new float[outline.length];
        for (int i = 0; i < outline.length; i++) out[i] = outline[i] * k;
        return out;
    }

    // ================================================================ a censer on its chain

    private static void censer(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                               float yaw, Skins.Look look, float age, float life, float time, long seed, float partial) {
        int c = p.color();
        Solids.Mat bronze = BRONZE.tint(mix(c, 0xB0803E, 0.5f));
        float ticks = age * 20;
        float reach = p.size();
        float scale = 1.25f;
        float presence = Mth.clamp((life - age) / 0.5f, 0, 1);
        int fire = mix(c, 0xFF8A30, 0.45f);
        Vec3 pot;
        Vec3 axis;
        float chain;
        Vec3 hand;
        float swingEnd = SWING / 20f;
        if (age < swingEnd + SET_DOWN) {
            float t = Math.min(ticks, SWING);
            Vec3 dir = Vec3.directionFromRotation(0, HealerSkills.censerYaw(yaw, t));
            hand = dir.scale(0.42).add(0, 1.25, 0);
            Vec3 mid = swung(yaw, t, reach);
            pot = mid.subtract(dir.scale(-CENSER_TALL * scale * 0.5));
            axis = dir.scale(-1);
            chain = 1;
            if (age > swingEnd) {
                // set down before where the healer stood
                float k = SkinFx.easeOut((age - swingEnd) / SET_DOWN);
                pot = pot.lerp(rest(origin, yaw).subtract(at), k);
                axis = axis.lerp(new Vec3(0, 1, 0), k).normalize();
                chain = 1 - k;
            }
            if (age < swingEnd) {
                // the smoke it trails, and the glow of the coals going round behind it
                trail(pose, buffers, camera, at, yaw, t, reach, look, c);
            }
        } else {
            pot = rest(origin, yaw).subtract(at);
            axis = new Vec3(0, 1, 0);
            chain = 0;
            hand = null;
        }
        Solids.lathe(pose, buffers, bronze, pot, axis, scaled(CENSER, scale), 14, age * 3, 2, 1.2f, presence);
        // the coals' light through its piercings
        float flick = 0.85f + 0.15f * Mth.sin(time * 1.3f) * Mth.sin(time * 0.71f + 1);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), pot.add(axis.scale(0.3 * scale)), 0.75f * flick, fire, 0.55f * presence,
                time * 2);
        if (chain > 0.01f && hand != null) {
            // the chain from the hand to its knob, bowed back a little against the swing
            Vec3 knob = pot.add(axis.scale(CENSER_TALL * scale));
            Vec3 d = knob.subtract(hand);
            double len = d.length();
            if (len > 0.2) {
                Vec3 lag = new Vec3(d.z, 0, -d.x).normalize().scale(0.25 * Math.min(1, len / 3));
                Solids.Mat iron = Solids.metal(mix(c, 0x8A7040, 0.5f));
                int n = (int) Math.ceil(len / 0.13);
                Vec3 prev = hand;
                for (int i = 1; i <= n; i++) {
                    float k = i / (float) n;
                    Vec3 pt = hand.lerp(knob, k).add(lag.scale(4 * k * (1 - k)));
                    Solids.link(pose, buffers, iron, prev.lerp(pt, 0.5), pt.subtract(prev), 0.2f, 0.085f, 0.024f, (i % 2) * Mth.HALF_PI, chain * presence);
                    prev = pt;
                }
            }
        }
        if (age > swingEnd) incense(pose, buffers, camera, origin.subtract(at), at, c, age - swingEnd, life - swingEnd, time, seed);
    }

    /** The smoke a swung censer trails round behind it, and the glow of its coals along the way. */
    private static void trail(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 at, float yaw, float t, float reach, Skins.Look look, int c) {
        int n = 10;
        Vec3[] pts = new Vec3[n + 1];
        float[] wide = new float[n + 1], al = new float[n + 1], glowW = new float[n + 1], glowA = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n;
            float back = Math.min(t, 4.5f) * k;
            pts[i] = swung(yaw, t - back, reach).add(0, 0.15, 0);
            wide[i] = 0.6f - 0.4f * k;
            al[i] = 0.45f * (1 - k);
            glowW[i] = 0.22f * (1 - k);
            glowA[i] = 0.4f * (1 - k);
        }
        Skins.ribbon(pose, buffers, camera, at, ModRenderTypes.softTexture(Skins.SMOKE), pts, wide, al, 0xD8D2C8, t * 0.1f, 0.6f);
        Skins.ribbon(pose, buffers, camera, at, ModRenderTypes.energy(Skins.FIRE), pts, glowW, glowA, look.light(c), -t * 0.2f, 0.8f);
    }

    /** The incense hanging low over where the healer stood, warm and thin; thinner right at the eyes. */
    private static void incense(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 centre, Vec3 at, int c, float age, float life,
                                float time, long seed) {
        float a = Mth.clamp(age / 0.6f, 0, 1) * Mth.clamp((life - age) / 0.8f, 0, 1);
        if (a <= 0.01f) return;
        int tint = mix(c, 0xFFF4E0, 0.6f);
        Vec3 eye = camera.getPosition().subtract(at);
        RandomSource rs = RandomSource.create(seed);
        float reach = (float) HealerSkills.INCENSE_RADIUS;
        for (int i = 0; i < 12; i++) {
            double ang = rs.nextDouble() * Mth.TWO_PI + time * 0.002 * (i % 2 == 0 ? 1 : -1);
            double dist = (0.15 + 0.8 * Math.sqrt(rs.nextDouble())) * reach * Mth.clamp(age / 0.8f, 0.3f, 1);
            Vec3 puff = centre.add(Math.cos(ang) * dist, 0.3 + 0.6 * rs.nextDouble() + 0.08 * Mth.sin(time * 0.05f + i), Math.sin(ang) * dist);
            float near = (float) Mth.clamp((puff.distanceTo(eye) - 0.6) / 1.6, 0.1, 1);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.softTexture(Skins.SMOKE), puff, 0.9f + 0.6f * rs.nextFloat(), tint, 0.2f * a * near,
                    time * 0.3f + i * 30);
        }
    }

    private HealerFx() {}
}
