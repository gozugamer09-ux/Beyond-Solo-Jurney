package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.HealerPath;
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

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The healer subclasses' things, made solid: a crystal prism hung in a shaft of sunlight that splits it into three
 * sweeping beams, a mandrake pulled screaming out of the ground, an hourglass turned over a hunter's head, the
 * hemomancer's crossbar of hardened blood working a creature on crimson threads, and a golden wheel of the sun rolling
 * out over the ground. Drawn for {@link SkillWorldFx} like {@link GuardianFx}: positions are relative to the pose's
 * origin, which sits at {@code at}.
 */
final class HealerPathFx {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Solids.Mat GOLD = new Solids.Mat(Solids.METAL, false, 0xE6BC52);
    private static final Solids.Mat SUNGOLD = new Solids.Mat(Solids.HOT, false, 0xFFD060);
    private static final Solids.Mat PANE = new Solids.Mat(Solids.CRYSTAL, false, 0xE8F2FF);
    private static final Solids.Mat DARK = new Solids.Mat(Solids.STONE, false, 0x140C06);
    /** The three colours a prism splits the sun into. */
    private static final int[] SPLIT = {0xFFD860, 0xFF8AB0, 0x8AD0FF};

    /** Seconds a mandrake takes to wither and go back down once it has screamed. */
    private static final float WITHER = 0.7f;
    /** How much bigger than a turnip a mandrake is. */
    private static final float ROOT = 1.25f;

    /** Seconds an hourglass takes to appear and be turned over before its sand runs. */
    private static final float TURN = 0.3f;

    /** Seconds a puppet's threads take to fall away once they snap; seconds before they bite into what is too strong to hold. */
    static final float SNAP = 0.35f, BITE = 0.3f;

    /** How far a sunwheel's centre stands off the ground: its rim and the rays it rolls on. */
    private static final float WHEEL_HIGH = 1.45f;

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case PRISM -> lasting + 0.45f;
            case MANDRAKE -> (HealerPath.MANDRAKE_UP + p.duration()) / 20f + WITHER + 0.05f;
            case HOURGLASS -> p.size() < 0 ? 0.9f : lasting + 0.3f;
            case PUPPET -> p.size() > 0.5f ? lasting + SNAP + 0.05f : p.size() < -0.5f ? BITE + SNAP : 0.6f;
            case SUNWHEEL -> (p.duration() + HealerPath.WHEEL_TOPPLE) / 20f + 0.6f;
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

    private static Vec3 flat(Vec3 from, Vec3 to) {
        Vec3 d = new Vec3(to.x - from.x, 0, to.z - from.z);
        return d.lengthSqr() < 1.0e-6 ? new Vec3(0, 0, 1) : d.normalize();
    }

    /** Where an hourglass is turned over a hunter, from their feet. */
    private static Vec3 overHead(Entity e) {
        return new Vec3(0, e.getBbHeight() + 0.62, 0);
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed) {
        int c = p.color();
        Vec3 t = target(p);
        switch (p.kind()) {
            case PRISM -> FxParticles.motesBurst(t.x, t.y + HealerPath.PRISM_HIGH, t.z, 14, 0.2f, 0xFFF6DC);
            case MANDRAKE -> FxParticles.dust(level, t.x, t.y, t.z, 0.8f, 5, 0.25f);
            case HOURGLASS -> {
                if (e == null) break;
                Vec3 glass = e.position().add(overHead(e));
                if (p.size() > 0) {
                    FxParticles.motesBurst(glass.x, glass.y, glass.z, 10, 0.12f, mix(c, 0xFFFFFF, 0.4f));
                    break;
                }
                // run out: the glass bursts, its sand pouring down over them as light
                FxParticles.flash(glass.x, glass.y, glass.z, 1.4f, c);
                FxParticles.shards(glass.x, glass.y, glass.z, 14, 0.25f, 0xE8FAFF, 0.1f);
                FxParticles.motes(e.getX(), glass.y, e.getZ(), 0.5, 22, mix(c, 0xFFE6A0, 0.5f), -0.04f);
            }
            case PUPPET -> {
                if (e == null || p.size() > 0.5f) break;
                if (Math.abs(p.size()) < 0.5f) {
                    // the bar bursts and the threads snap
                    Vec3 bar = e.position().add(0, e.getBbHeight() + 1.5, 0);
                    FxParticles.flash(bar.x, bar.y, bar.z, 1.1f, c);
                    FxParticles.drops(e.getX(), e.getY() + e.getBbHeight() * 0.6, e.getZ(), 16, 0.25f, 0x7A0614);
                }
            }
            case SUNWHEEL -> {
                Vec3 from = HealerPath.wheelFrom(origin, t);
                FxParticles.flash(from.x, from.y + WHEEL_HIGH, from.z, 2.2f, c);
                FxParticles.motesBurst(from.x, from.y + WHEEL_HIGH, from.z, 16, 0.25f, 0xFFE8A0);
            }
            default -> {}
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed, float age) {
        int c = p.color();
        Vec3 t = target(p);
        int ticks = Math.round(age * 20);
        RandomSource r = RandomSource.create(seed + ticks * 31L);
        switch (p.kind()) {
            case PRISM -> {
                if (ticks >= p.duration() || ticks % 2 != 0) break;
                // motes of light along its beams
                int b = r.nextInt(HealerPath.PRISM_BEAMS);
                double a = HealerPath.prismAngle(b, ticks), d = 0.8 + r.nextDouble() * (HealerPath.PRISM_REACH - 1);
                FxParticles.motes(t.x + Math.cos(a) * d, t.y + HealerPath.PRISM_HIGH, t.z + Math.sin(a) * d, 0.1, 1, SPLIT[b], 0.01f);
            }
            case MANDRAKE -> {
                int up = HealerPath.MANDRAKE_UP;
                if (ticks == up) {
                    // pulled up out of the ground, and screaming
                    FxParticles.dust(level, t.x, t.y, t.z, 1.6f, 10, 0.35f);
                    SkillMatter.debris(level, t, 5, 0.18f, UP, 0.1f, seed, 0, null);
                    SkillShake.hit(t, 0.3f, HealerPath.MANDRAKE_REACH + 4, SkillShake.BLAST);
                } else if (ticks > up && ticks < up + p.duration() && (ticks - up) % 4 == 0) {
                    FxParticles.shockwave(t.x, t.y, t.z, p.size(), 10, mix(c, 0xF4FFE0, 0.5f), 0.55f);
                    SkillShake.hit(t, 0.08f, HealerPath.MANDRAKE_REACH + 3, SkillShake.BLAST);
                } else if (ticks == up + p.duration() + 6) {
                    FxParticles.dust(level, t.x, t.y, t.z, 0.9f, 5, 0.25f);
                }
            }
            case PUPPET -> {
                if (e == null || p.size() < 0.5f || ticks % 20 != 0 || ticks == 0 || ticks >= p.duration()) break;
                // the threads bleed it
                FxParticles.drops(e.getX(), e.getY() + e.getBbHeight() * 0.6, e.getZ(), 6, 0.12f, 0x7A0614);
            }
            case SUNWHEEL -> {
                Vec3 from = HealerPath.wheelFrom(origin, t);
                int roll = p.duration(), burst = roll + HealerPath.WHEEL_TOPPLE;
                if (ticks <= roll) {
                    // burning where it rolls
                    Vec3 on = from.lerp(t, ticks / (double) Math.max(1, roll));
                    FxParticles.embers(on.x, on.y + 0.1, on.z, 0.3, 2, 0xFFB040);
                    if (ticks % 2 == 0) FxParticles.groundGlow(on.x, on.y, on.z, 0.9f, 24, 0xFFC860, 0.45f);
                    FxParticles.motes(on.x, on.y + WHEEL_HIGH, on.z, 0.8, 1, 0xFFE8A0, 0.02f);
                } else if (ticks == burst) {
                    FxParticles.flash(t.x, t.y + 0.6, t.z, 3.5f, c);
                    FxParticles.rays(t.x, t.y + 0.8, t.z, 3f, 0xFFE8A0, 14);
                    FxParticles.shockwave(t.x, t.y, t.z, (float) 4, 12, 0xFFE0A0, 0.8f);
                    FxParticles.motesBurst(t.x, t.y + 0.6, t.z, 24, 0.35f, 0xFFE8A0);
                    SkillShake.hit(t, 0.3f, 14, SkillShake.BLAST);
                } else if (ticks == roll + 2) {
                    FxParticles.sparks(t.x, t.y + 0.2, t.z, 10, 0.3f, 0xFFD870, 0.05f);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case PRISM -> prism(pose, buffers, camera, p, at, age, life, time);
            case MANDRAKE -> mandrake(pose, buffers, camera, p, at, origin, seed, age, time);
            case HOURGLASS -> hourglass(pose, buffers, camera, p, e, at, seed, age, life, time, self);
            case PUPPET -> puppet(pose, buffers, camera, p, e, at, seed, age, life, time, partial);
            case SUNWHEEL -> sunwheel(pose, buffers, camera, p, at, origin, seed, age, time);
            default -> {}
        }
    }

    // ================================================================ a prism

    /** A three-sided prism of clear crystal standing on end round {@code heart}, each of its faces square to one of the beams. */
    private static void prismBody(PoseStack pose, MultiBufferSource buffers, Vec3 heart, double turn, float whole) {
        float r = 0.5f, half = 0.66f;
        Vec3[] top = new Vec3[3], bot = new Vec3[3];
        for (int j = 0; j < 3; j++) {
            double a = turn + Math.PI / 3 + j * Mth.TWO_PI / 3;
            Vec3 o = new Vec3(Math.cos(a) * r, 0, Math.sin(a) * r);
            top[j] = heart.add(o).add(0, half, 0);
            bot[j] = heart.add(o).add(0, -half, 0);
        }
        Solids.Mesh glass = new Solids.Mesh(pose, buffers, PANE, whole);
        for (int j = 0; j < 3; j++) {
            int k = (j + 1) % 3;
            Vec3 out = top[j].add(top[k]).scale(0.5).subtract(heart.add(0, half, 0));
            glass.quad(bot[j], bot[k], top[k], top[j], new float[]{0, 1, 1, 1, 1, 0, 0, 0}, out, null);
        }
        glass.quad(top[0], top[1], top[2], top[2], new float[]{0.5f, 0, 1, 1, 0, 1, 0, 1}, UP, null);
        glass.quad(bot[0], bot[1], bot[2], bot[2], new float[]{0.5f, 0, 1, 1, 0, 1, 0, 1}, UP.scale(-1), null);
        // gold collars round its ends (the sweep's corners run the other way round from the beams'), a finial over and under it
        float roll = (float) (-turn - Math.PI * 5 / 6);
        for (int s = -1; s <= 1; s += 2) {
            Vec3 collar = heart.add(0, s * (half - 0.05), 0);
            Solids.sweep(pose, buffers, GOLD, new Vec3[]{collar.add(0, -0.06, 0), collar.add(0, 0.06, 0)}, new float[]{r * 1.12f, r * 1.12f}, 3, 0, roll,
                    1, 4, new float[]{whole, whole});
            Vec3 end = heart.add(0, s * (half + 0.01), 0);
            Solids.spike(pose, buffers, GOLD, end, end.add(0, s * 0.32, 0), 0.22f, 3, s > 0 ? roll : (float) (turn - Math.PI / 6), whole);
        }
    }

    private static void prism(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, float age, float life, float time) {
        float ticks = age * 20;
        Vec3 spot = target(p).subtract(at);
        // lowered into its place out of the sky, and gone again at the end
        float set = SkinFx.easeOut(age / 0.2f);
        float end = clamp01((age - (life - 0.45f)) / 0.45f);
        float whole = clamp01(age / 0.15f) * (1 - end);
        Vec3 heart = spot.add(0, HealerPath.PRISM_HIGH + 0.06 * Mth.sin(time * 0.15f) + 2.5 * (1 - set), 0);
        double turn = HealerPath.prismAngle(0, Math.min(ticks, p.duration()));
        if (whole > 0.01f) prismBody(pose, buffers, heart, turn, whole);
        // the sunlight falling into it
        float shine = clamp01(age / 0.25f) * (1 - end);
        Skins.tube(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), heart.add(0, 14, 0), heart.add(0, 0.5, 0), 10, 6, q -> 0.34f - 0.12f * q,
                q -> Mth.clamp(q * 1.4f, 0, 1), 0.35f * shine, 0xFFF6DC, time * 0.02f, 1, 0, 0, 0.1f, 0.4f);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), heart, 0.9f, 0xFFF6DC, 0.6f * shine, time * 2);
        // its three beams, level and turning; each runs out to its reach and fades there
        float beam = clamp01((age - 0.05f) / 0.15f) * (1 - clamp01((age - p.duration() / 20f) / 0.2f));
        if (beam <= 0.01f) return;
        for (int b = 0; b < HealerPath.PRISM_BEAMS; b++) {
            double a = HealerPath.prismAngle(b, ticks);
            Vec3 dir = new Vec3(Math.cos(a), 0, Math.sin(a));
            Vec3 from = heart.add(dir.scale(0.3)), to = heart.add(dir.scale(HealerPath.PRISM_REACH));
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), from, to, 12, 0.34f, q -> 1 - 0.35f * q, 0.85f * beam,
                    q -> q < 0.85f ? 1 : (1 - q) / 0.15f, SPLIT[b], -time * 0.05f, 0.5f);
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), from, to, 12, 0.1f, Skins.FLAT, 0.9f * beam,
                    q -> q < 0.85f ? 1 : (1 - q) / 0.15f, 0xFFFFFF, 0, 0);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), from, 0.32f, SPLIT[b], 0.8f * beam, time * 3 + b * 40);
        }
    }

    // ================================================================ a mandrake

    private static void mandrake(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, long seed,
                                 float age, float time) {
        int c = p.color();
        float ticks = age * 20;
        int up = HealerPath.MANDRAKE_UP, end = up + p.duration();
        float s = ROOT;
        Vec3 spot = target(p).subtract(at);
        Vec3 face = flat(target(p), origin), side = new Vec3(-face.z, 0, face.x);
        // its tuft pokes up, then it is out (with a jolt); it screams, then withers and goes back down
        float wither = clamp01((ticks - end) / (WITHER * 20));
        double sunk;
        if (ticks < up) sunk = -s * (1.02 - 0.22 * smooth(ticks / up));
        else if (ticks < up + 3) sunk = 0.18 * Mth.sin((ticks - up) / 3f * Mth.PI);
        else sunk = -s * 1.1 * smooth((wither - 0.3f) / 0.7f);
        boolean screaming = ticks >= up && ticks < end;
        RandomSource jitter = RandomSource.create(seed + (long) ticks * 13);
        Vec3 shake = screaming ? new Vec3(jitter.nextGaussian() * 0.025, 0, jitter.nextGaussian() * 0.025) : Vec3.ZERO;
        Vec3 foot = spot.add(0, sunk, 0).add(shake);
        float arms = screaming ? smooth((ticks - up) / 2f) : 0;
        float droop = wither;
        float whole = 1 - clamp01((wither - 0.6f) / 0.4f);
        Solids.Mat root = new Solids.Mat(Solids.BARK, false, mix(c, 0xB08A5A, 0.75f));
        Solids.Mat leafy = new Solids.Mat(Solids.BARK, false, mix(c, mix(0x3A7A22, 0x5A4A2A, droop), 0.5f));
        // its body: a forked root, a fat trunk, thin arms
        Solids.lathe(pose, buffers, root, foot.add(0, 0.12 * s, 0), UP.add(face.scale(0.25 * droop)).normalize(),
                new float[]{0, 0, 0.1f * s, 0.02f * s, 0.16f * s, 0.15f * s, 0.17f * s, 0.28f * s, 0.13f * s, 0.42f * s, 0.08f * s, 0.5f * s, 0, 0.53f * s},
                9, 0.4f, 1, 2, whole);
        for (int k = -1; k <= 1; k += 2) {
            Vec3 sd = side.scale(k);
            Vec3[] leg = {foot.add(sd.scale(0.07 * s)).add(0, 0.2 * s, 0), foot.add(sd.scale(0.14 * s)).add(0, 0.06 * s, 0),
                    foot.add(sd.scale(0.2 * s)).add(face.scale(0.04)).add(0, 0.0, 0), foot.add(sd.scale(0.3 * s)).add(face.scale(0.08)).add(0, 0.03 * s, 0)};
            Solids.sweep(pose, buffers, root, leg, new float[]{0.06f * s, 0.045f * s, 0.025f * s, 0.004f}, 6, 0.1f, k, 1, 2, null);
            Vec3 shoulder = foot.add(sd.scale(0.13 * s)).add(0, 0.55 * s, 0).add(face.scale(0.1 * droop));
            Vec3 elbow = shoulder.add(sd.scale(Mth.lerp(arms, 0.1f, 0.17f) * s)).add(0, Mth.lerp(arms, -0.15f, 0.15f) * s - 0.1 * droop, 0);
            Vec3 hand = elbow.add(sd.scale(Mth.lerp(arms, 0.04f, 0.1f) * s)).add(0, Mth.lerp(arms, -0.18f, 0.22f) * s - 0.15 * droop, 0);
            Solids.sweep(pose, buffers, root, new Vec3[]{shoulder, elbow, hand}, new float[]{0.045f * s, 0.032f * s, 0.016f * s}, 5, 0.1f, k, 1, 2,
                    new float[]{whole, whole, whole});
            for (int f = -1; f <= 1; f++) {
                Vec3 out = hand.subtract(elbow).normalize().add(sd.scale(0.3 * f)).normalize();
                Solids.spike(pose, buffers, root, hand, hand.add(out.scale(0.07 * s)), 0.02f * s, 3, f, whole);
            }
        }
        // its head: a lumpy bulb, dark eyes, a mouth that gapes as it screams; its tuft of leaves
        Vec3 head = foot.add(0, 0.82 * s, 0).add(face.scale(0.12 * droop)).add(0, -0.08 * droop, 0);
        Solids.boulder(pose, buffers, root, head, 0.2f * s, seed, 0, whole);
        Vec3 front = face.scale(0.8).add(0, -0.25 * droop, 0).normalize();
        for (int k = -1; k <= 1; k += 2) {
            Solids.ball(pose, buffers, DARK, head.add(front.scale(0.165 * s)).add(side.scale(0.075 * k * s)).add(0, 0.05 * s, 0), 0.032f * s, 0, whole);
        }
        float gape = screaming ? 0.06f + 0.1f * arms + 0.02f * Mth.sin(time * 1.7f) : 0.02f + 0.03f * (1 - droop);
        Vec3 mouth = head.add(front.scale(0.17 * s)).add(0, -0.07 * s, 0);
        Solids.sweep(pose, buffers, DARK, new Vec3[]{mouth.add(0, -gape * s * 0.5, 0), mouth, mouth.add(0, gape * s * 0.5, 0)},
                new float[]{0.03f * s, 0.05f * s, 0.03f * s}, 6, 0, 0, 1, 2, new float[]{whole, whole, whole});
        Vec3 crown = head.add(0, 0.17 * s, 0);
        for (int i = 0; i < 5; i++) {
            double a = Mth.TWO_PI * i / 5 + 0.3;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            float lean = Mth.lerp(droop, 0.6f, 1.9f) + (screaming ? 0.12f * Mth.sin(time * 1.3f + i) : 0);
            Vec3 along = out.scale(Mth.sin(lean)).add(0, Mth.cos(lean), 0);
            Solids.leaf(pose, buffers, leafy, crown, along, out.cross(UP), 0.42f * s, 0.16f * s, 0.08f * s, whole);
        }
        // the scream: rings of it running out over the ground, and round its head in the air
        if (screaming) {
            float since = (ticks - up) / 20f;
            for (int i = 0; i < 4; i++) {
                float k = (since - i * 0.2f) % 0.8f / 0.8f;
                if (since - i * 0.2f < 0 || k < 0) continue;
                pose.pushPose();
                pose.translate(spot.x, spot.y, spot.z);
                SkillWorldFx.disc(pose, buffers, SkillWorldFx.SHOCK, 0.08f, 0.4f + p.size() * k, i * 40, mix(c, 0xF4FFE0, 0.5f), (1 - k) * 0.8f);
                pose.popPose();
                Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.SHOCK), mouth.add(front.scale(0.1)), 0.15f + 1.1f * k,
                        mix(c, 0xF4FFE0, 0.6f), (1 - k) * 0.7f, i * 50);
            }
        }
    }

    // ================================================================ an hourglass

    /** How wide the glass is inside at {@code h} from its waist (either way), as a share of its scale. */
    private static float bulb(float h) {
        h = Math.abs(h);
        if (h < 0.07f) return Mth.lerp(h / 0.07f, 0.03f, 0.11f);
        if (h < 0.2f) return Mth.lerp((h - 0.07f) / 0.13f, 0.11f, 0.2f);
        return Mth.lerp(Math.min(1, (h - 0.2f) / 0.12f), 0.2f, 0.17f);
    }

    private static void hourglass(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, long seed,
                                  float age, float life, float time, boolean self) {
        if (e == null) return;
        int c = p.color();
        Vec3 centre;
        float s;
        if (self) {
            // in their own sight: small, up at the edge of it
            centre = GuardianFx.view(camera, at, 0.8, 0.34, -0.28);
            s = 0.26f;
        } else {
            centre = overHead(e).add(0, 0.05 * Mth.sin(time * 0.12f), 0);
            s = 1;
        }
        Solids.Mat glassMat = new Solids.Mat(Solids.CRYSTAL, true, mix(c, 0xE8FAFF, 0.7f));
        if (p.size() < 0) {
            // run out: the glass bursts
            Solids.burst(pose, buffers, glassMat, centre, UP, seed, 9, 0.3f * s, age, 0.7f);
            Solids.burst(pose, buffers, GOLD, centre, null, seed + 1, 4, 0.25f * s, age, 0.6f);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), centre, 0.9f * s, c, 1 - clamp01(age / 0.4f), time * 3);
            return;
        }
        float run = p.duration() / 20f;
        float whole = clamp01(age / 0.12f) * clamp01((life - age) / 0.25f);
        if (whole <= 0.01f) return;
        float fill = 1 - clamp01((age - TURN) / Math.max(0.1f, run - TURN));
        // it comes upside down and is turned over before its sand runs; then it turns slowly
        double spin = time * 0.03;
        Vec3 hinge = new Vec3(Math.cos(spin), 0, Math.sin(spin)), fwd = new Vec3(-Math.sin(spin), 0, Math.cos(spin));
        double over = Math.PI * (1 - smooth(age / TURN));
        Vec3 axis = UP.scale(Math.cos(over)).add(fwd.scale(Math.sin(over)));
        Vec3 across = axis.cross(hinge).normalize();
        // the frame: a gold plate over and under it, and three posts between
        for (int k = -1; k <= 1; k += 2) {
            Vec3 plate = centre.add(axis.scale(k * 0.38 * s));
            Solids.lathe(pose, buffers, GOLD, plate.subtract(axis.scale(0.025 * s)), axis,
                    new float[]{0, 0, 0.27f * s, 0, 0.27f * s, 0.05f * s, 0, 0.05f * s}, 16, 0, 1, 2, whole);
        }
        for (int j = 0; j < 3; j++) {
            double a = Mth.TWO_PI * j / 3;
            Vec3 o = hinge.scale(Math.cos(a) * 0.23 * s).add(across.scale(Math.sin(a) * 0.23 * s));
            Solids.sweep(pose, buffers, GOLD, new Vec3[]{centre.add(o).subtract(axis.scale(0.37 * s)), centre.add(o).add(axis.scale(0.37 * s))},
                    new float[]{0.018f * s, 0.018f * s}, 6, 0, 0, 1, 2, new float[]{whole, whole});
        }
        // the sand: what is left in the top, the heap growing in the bottom, the thread of it running between
        Solids.Mat sand = new Solids.Mat(Solids.HOT, false, mix(c, 0xFFE6A0, 0.55f));
        if (fill > 0.01f) {
            float level = 0.02f + 0.29f * (float) Math.cbrt(fill);
            Solids.lathe(pose, buffers, sand, centre, axis, new float[]{0, 0.015f * s, 0.025f * s, 0.015f * s, bulb(level) * 0.86f * s, level * s,
                    0, (level - 0.02f) * s}, 12, 0, 1, 2, whole);
        }
        float heap = 0.2f * (float) Math.cbrt(1 - fill);
        if (heap > 0.005f) {
            Solids.lathe(pose, buffers, sand, centre.subtract(axis.scale(0.33 * s)), axis,
                    new float[]{0, 0, bulb(0.33f) * 0.9f * s, 0, bulb(0.33f - heap * 0.5f) * 0.5f * s, heap * 0.6f * s, 0, heap * s}, 12, 0, 1, 2, whole);
        }
        if (fill > 0.01f && age > TURN) {
            Solids.sweep(pose, buffers, sand, new Vec3[]{centre.add(axis.scale(0.01 * s)), centre.subtract(axis.scale((0.33f - heap) * s))},
                    new float[]{0.011f * s, 0.011f * s}, 5, 0, 0, 1, 4, new float[]{whole, whole});
        }
        // the glass round it
        Solids.lathe(pose, buffers, glassMat, centre.subtract(axis.scale(0.36 * s)), axis,
                new float[]{0, 0, 0.2f * s, 0.03f * s, 0.22f * s, 0.16f * s, 0.12f * s, 0.29f * s, 0.035f * s, 0.36f * s, 0.12f * s, 0.43f * s,
                        0.22f * s, 0.56f * s, 0.2f * s, 0.69f * s, 0, 0.72f * s}, 16, 0, 1, 2, whole);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), centre, 0.5f * s, c, 0.35f * whole, time);
    }

    // ================================================================ a blood puppet

    /** Where on a creature its threads are fast: its head, its two hands, its two knees (from its feet, turned the way its body faces). */
    private static Vec3[] holds(Entity e, float partial) {
        float h = e.getBbHeight(), w = e.getBbWidth();
        float byaw = e instanceof LivingEntity l ? Mth.rotLerp(partial, l.yBodyRotO, l.yBodyRot) : e.getViewYRot(partial);
        Vec3 f = Vec3.directionFromRotation(0, byaw), r = new Vec3(-f.z, 0, f.x);
        return new Vec3[]{new Vec3(0, h * 0.95, 0).add(f.scale(w * 0.15)), new Vec3(0, h * 0.6, 0).add(r.scale(w * 0.55)).add(f.scale(w * 0.1)),
                new Vec3(0, h * 0.6, 0).add(r.scale(-w * 0.55)).add(f.scale(w * 0.1)), new Vec3(0, h * 0.28, 0).add(r.scale(w * 0.25)).add(f.scale(w * 0.2)),
                new Vec3(0, h * 0.28, 0).add(r.scale(-w * 0.25)).add(f.scale(w * 0.2))};
    }

    private static void thread(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 at, Solids.Mat mat, Vec3[] pts, int c, float whole) {
        float[] rad = new float[pts.length], al = new float[pts.length];
        for (int i = 0; i < pts.length; i++) {
            rad[i] = 0.016f;
            al[i] = whole;
        }
        Solids.sweep(pose, buffers, mat, pts, rad, 4, 0, 0, 1, 4, al);
        float[] w = new float[pts.length], a = new float[pts.length];
        for (int i = 0; i < pts.length; i++) {
            w[i] = 0.07f;
            a[i] = 0.45f * whole;
        }
        Skins.ribbon(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), pts, w, a, c, 0, 0);
    }

    private static void puppet(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, long seed,
                               float age, float life, float time, float partial) {
        if (e == null || !e.isAlive()) return;
        int c = p.color();
        Solids.Mat blood = new Solids.Mat(Solids.CRYSTAL, false, mix(c, 0x5A0610, 0.6f));
        float h = e.getBbHeight();
        // the bar the threads hang from, over its head, rocking as it works the creature and leaning the way it is dragged
        Vec3 moved = e.position().subtract(e.xo, e.yo, e.zo);
        float byaw = e instanceof LivingEntity l ? Mth.rotLerp(partial, l.yBodyRotO, l.yBodyRot) : e.getViewYRot(partial);
        Vec3 f = Vec3.directionFromRotation(0, byaw), r = new Vec3(-f.z, 0, f.x);
        float rock = 0.25f * Mth.sin(time * 0.3f) + (float) Mth.clamp(moved.dot(r) * 3, -0.4, 0.4);
        float pitch = 0.15f * Mth.cos(time * 0.23f) + (float) Mth.clamp(moved.dot(f) * 3, -0.4, 0.4);
        Vec3 rA = r.scale(Mth.cos(rock)).add(UP.scale(Mth.sin(rock))), fA = f.scale(Mth.cos(pitch)).add(UP.scale(Mth.sin(pitch)));
        Vec3 bar = new Vec3(0, h + 1.5 + 0.08 * Mth.sin(time * 0.2f), 0);
        if (Math.abs(p.size()) < 0.5f) {
            // the bar bursts as the threads snap
            Solids.burst(pose, buffers, blood, bar, UP, seed, 10, 0.35f, age, 0.55f);
            return;
        }
        boolean tough = p.size() < -0.5f;
        float snapAt = life - SNAP;
        float snap = clamp01((age - snapAt) / SNAP);
        float reach = SkinFx.easeOut(age / (tough ? 0.1f : 0.15f));
        if (snap <= 0) {
            float whole = clamp01(age / 0.08f);
            Solids.box(pose, buffers, blood, bar, rA.scale(0.45), UP.scale(0.045), fA.scale(0.045), whole);
            Solids.box(pose, buffers, blood, bar, fA.scale(0.32), UP.scale(0.045), rA.scale(0.045), whole);
        } else if (tough) {
            Solids.burst(pose, buffers, blood, bar, UP, seed, 8, 0.3f, age - snapAt, 0.5f);
        }
        Vec3[] holds = holds(e, partial);
        Vec3[] from = {bar.add(fA.scale(0.3)), bar.add(rA.scale(0.43)), bar.subtract(rA.scale(0.43)), bar.subtract(fA.scale(0.3)), bar.subtract(fA.scale(0.3))};
        Solids.Mat string = new Solids.Mat(Solids.MAGMA, false, mix(c, 0xC0102A, 0.5f));
        for (int i = 0; i < holds.length; i++) {
            Vec3 body = holds[i], top = from[i];
            if (snap <= 0) {
                // drawn taut from the bar down to it, shooting down as they seize it
                thread(pose, buffers, camera, at, string, new Vec3[]{top, top.lerp(body, reach)}, c, 1);
            } else {
                // snapped: the loose end whips and falls, and burns away
                Vec3 loose = body.add(top.subtract(body).scale(0.55 * (1 - snap))).add(0, -1.1 * snap * snap, 0);
                Vec3 sideways = top.subtract(body).cross(UP);
                sideways = sideways.lengthSqr() < 1.0e-6 ? r : sideways.normalize();
                Vec3 mid = body.lerp(loose, 0.5).add(sideways.scale(Mth.sin(snap * Mth.PI * 3 + i) * 0.18 * (1 - snap)));
                thread(pose, buffers, camera, at, string, new Vec3[]{body, mid, loose}, c, 1 - snap);
            }
        }
        // the thread back to the hemomancer's hand, sagging
        Entity holder = GuardianFx.other(p);
        if (holder == null || snap > 0.5f) return;
        Vec3 hand;
        if (GuardianFx.firstPerson(holder)) {
            hand = GuardianFx.view(camera, at, 0.55, 0.28, 0.22);
        } else {
            float hy = holder instanceof LivingEntity l ? Mth.rotLerp(partial, l.yBodyRotO, l.yBodyRot) : holder.getViewYRot(partial);
            Vec3 hf = Vec3.directionFromRotation(0, hy), hr = new Vec3(-hf.z, 0, hf.x);
            hand = holder.getPosition(partial).subtract(at).add(0, 1.35, 0).add(hf.scale(0.35)).add(hr.scale(0.3));
        }
        Vec3 end = bar.lerp(hand, 1 - reach);
        double sag = 0.08 + 0.03 * hand.distanceTo(bar);
        int n = 10;
        Vec3[] pts = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) pts[i] = GuardianFx.hang(hand, end, i / (double) n, sag, Vec3.ZERO);
        thread(pose, buffers, camera, at, string, pts, c, 1 - snap * 2);
    }

    // ================================================================ a sunwheel

    private static void sunwheel(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, long seed,
                                 float age, float time) {
        int c = p.color();
        Vec3 to = target(p), from = HealerPath.wheelFrom(origin, to);
        Vec3 fwd = flat(from, to), side = new Vec3(-fwd.z, 0, fwd.x);
        float roll = Math.max(0.05f, p.duration() / 20f), topple = HealerPath.WHEEL_TOPPLE / 20f;
        float k = clamp01(age / roll);
        Vec3 ground = from.lerp(to, k).subtract(at);
        float turned = (float) (from.distanceTo(to) * k / WHEEL_HIGH);
        // once it stops, it topples over sideways; then it bursts and is gone
        float fall = smooth((age - roll) / topple);
        float burst = roll + topple;
        float gone = clamp01((age - burst) / 0.3f);
        float whole = clamp01(age / 0.12f) * (1 - gone);
        if (age >= burst) {
            Solids.ringBurst(pose, buffers, SUNGOLD, to.subtract(at).add(0, 0.3, 0), seed, 16, 4, age - burst, 0.6f);
            Solids.burst(pose, buffers, GOLD, to.subtract(at).add(0, 0.4, 0), UP, seed + 1, 8, 0.5f, age - burst, 0.6f);
            // the flash of it, and its light thrown over the ground as far as the burst reaches
            float flash = 1 - clamp01((age - burst) / 0.4f);
            if (flash > 0) {
                float grow = 1 - flash;
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), to.subtract(at).add(0, 0.9, 0), 2.2f + 2.5f * grow,
                        mix(c, 0xFFF4D0, 0.5f), 0.95f * flash, time * 2);
                Skins.decal(pose, buffers, ModRenderTypes.energy(Skins.FLARE), to.subtract(at).add(0, 0.05, 0), HealerPath.WHEEL_BURST * (0.5f + 0.5f * grow),
                        c, 0.7f * flash, seed % 360);
            }
        }
        if (whole <= 0.01f) return;
        double tip = fall * Math.PI / 2 * 0.94;
        Vec3 axle = side.scale(Math.cos(tip)).add(UP.scale(Math.sin(tip)));
        Vec3 up = UP.scale(Math.cos(tip)).subtract(side.scale(Math.sin(tip)));
        Vec3 centre = ground.add(up.scale(WHEEL_HIGH)).add(0, 0.12 * Math.sin(tip), 0);
        float rim = HealerPath.WHEEL_RADIUS;
        int n = 48;
        Vec3[] outer = new Vec3[n + 1], inner = new Vec3[n + 1];
        float[] ro = new float[n + 1], ri = new float[n + 1], al = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            // a little past a whole turn: a sweep whose ends meet draws nothing
            double th = Mth.TWO_PI * i / n * 1.02 - turned;
            Vec3 d = fwd.scale(Math.cos(th)).add(up.scale(Math.sin(th)));
            outer[i] = centre.add(d.scale(rim));
            inner[i] = centre.add(d.scale(rim * 0.68));
            ro[i] = 0.075f;
            ri[i] = 0.04f;
            al[i] = whole;
        }
        Solids.sweep(pose, buffers, GOLD, outer, ro, 6, 0, 0, 12, 2, al);
        Solids.sweep(pose, buffers, GOLD, inner, ri, 6, 0, 0, 8, 2, al);
        for (int i = 0; i < 12; i++) {
            double th = Mth.TWO_PI * i / 12 - turned;
            Vec3 d = fwd.scale(Math.cos(th)).add(up.scale(Math.sin(th)));
            Solids.sweep(pose, buffers, GOLD, new Vec3[]{centre.add(d.scale(0.16)), centre.add(d.scale(rim * 0.98))}, new float[]{0.035f, 0.03f}, 5, 0,
                    0, 1, 2, new float[]{whole, whole});
        }
        for (int i = 0; i < 16; i++) {
            double th = Mth.TWO_PI * (i + 0.5) / 16 - turned;
            Vec3 d = fwd.scale(Math.cos(th)).add(up.scale(Math.sin(th)));
            float len = (i & 1) == 0 ? WHEEL_HIGH - rim : (WHEEL_HIGH - rim) * 0.6f;
            Solids.spike(pose, buffers, SUNGOLD, centre.add(d.scale(rim + 0.03)), centre.add(d.scale(rim + len)), 0.13f, 4, i, whole);
        }
        Solids.lathe(pose, buffers, GOLD, centre.subtract(axle.scale(0.16)), axle,
                new float[]{0, 0, 0.2f, 0, 0.22f, 0.06f, 0.22f, 0.26f, 0.2f, 0.32f, 0, 0.32f}, 10, turned, 1, 2, whole);
        // the light of it
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), centre, 1.3f, mix(c, 0xFFF0C0, 0.4f), 0.5f * whole, time * 2);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), centre, 2.2f, c, 0.35f * whole, 0);
    }

    private HealerPathFx() {}
}
