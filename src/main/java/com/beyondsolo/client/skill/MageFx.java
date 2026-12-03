package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.MageSkills;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The mage's things, made solid: a spear of ice that goes through to the one behind, a boulder wrenched out of the
 * ground and sent rolling, a coffin of ice round a creature, a crystal pylon that shoots what comes near, and an orb of
 * frost that pelts what it drifts past with icicles. Drawn for {@link SkillWorldFx} like {@link RangerFx}: positions
 * are relative to the pose's origin, which sits at {@code at}.
 */
final class MageFx {
    /** Where each boulder's foot is, tick by tick, by effect: the same roll the server strikes with. */
    private static final Map<SkillFxPayload, List<Vec3>> ROLLS = new WeakHashMap<>();
    /** Where each orb set out from, by effect: before the caster's hand, as it was cast. */
    private static final Map<SkillFxPayload, Vec3> SET_OUT = new WeakHashMap<>();
    /** The boulder as it is drawn: its radius, and its middle's height over its foot. */
    private static final float ROCK = 0.72f, ROCK_HIGH = 0.68f;

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case ICICLE -> lasting + (p.size() > 0 ? leg(p.size()) + 0.6f : p.size() < 0 ? 0.35f : 0.6f);
            case BOULDER -> lasting + 0.9f;
            case COFFIN -> p.size() < 0.05f ? 0.9f : lasting + 0.35f;
            case PYLON -> lasting + (p.size() < 0.05f ? 0.35f : 0.6f);
            case FROST -> lasting + (p.size() < 0.5f ? 0.35f : 0.7f);
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static boolean moment(float age, float at) {
        return age >= at && age < at + 0.051f;
    }

    /** Seconds the spear takes from the first creature on into the second, as the server has it. */
    private static float leg(float through) {
        return Math.max(1, (int) Math.ceil(through / MageSkills.SPEAR_SPEED)) / 20f;
    }

    /** The casting hand, thrown forward: a little to the right of the body and below the eyes. */
    private static Vec3 hand(Vec3 origin, float yaw) {
        Vec3 f = Vec3.directionFromRotation(0, yaw);
        return origin.add(f.x * 0.5 - f.z * 0.3, 1.35, f.z * 0.5 + f.x * 0.3);
    }

    /** Ice: clouded glass, pale, its veins catching the light. */
    static Solids.Mat ice(int c) {
        return new Solids.Mat(Solids.CRYSTAL, true, mix(c, 0xD8F4FF, 0.55f));
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin) {
        Vec3 t = target(p);
        int c = p.color();
        int pale = mix(c, 0xFFFFFF, 0.6f);
        switch (p.kind()) {
            case BOULDER -> {
                // wrenched out of the ground: the ground heaves where it came up
                SkillMatter.crater(level, t, 1.3f, 5, 4, level.random.nextLong());
                FxParticles.dust(level, t.x, t.y, t.z, 1.6f, 8, 0.4f);
                SkillShake.hit(t, 0.25f, 12, SkillShake.SLAM);
            }
            case COFFIN -> {
                if (e == null) break;
                double mid = e.getY() + e.getBbHeight() * 0.5;
                if (p.size() < 0.05f) {
                    // the ice bursts off it
                    FxParticles.shards(e.getX(), mid, e.getZ(), 18, 0.35f, pale, 0.14f);
                    FxParticles.smoke(e.getX(), mid, e.getZ(), 0.5, 6, 0xE8F6FF, 0.5f, 0.01f);
                    FxParticles.flash(e.getX(), mid, e.getZ(), 1.6f, pale);
                    SkillShake.hit(e.position(), 0.2f, 10, SkillShake.BLAST);
                } else {
                    // the cold breathes out of it as it closes
                    FxParticles.smoke(e.getX(), e.getY() + 0.3, e.getZ(), 0.6, 5, 0xE8F6FF, 0.45f, 0.005f);
                    FxParticles.motesBurst(e.getX(), mid, e.getZ(), 10, 0.15f, pale);
                }
            }
            case PYLON -> {
                if (p.size() < 0.05f) break;
                // the ground breaks where the crystal comes up through it
                SkillMatter.crater(level, t, 1.1f, 5, 3, level.random.nextLong());
                FxParticles.dust(level, t.x, t.y, t.z, 1.3f, 6, 0.35f);
                SkillShake.hit(t, 0.15f, 10, SkillShake.SLAM);
            }
            case FROST -> {
                if (p.size() < 0.5f) break;
                Vec3 from = setOut(p, e, origin);
                SET_OUT.put(p, from);
                FxParticles.smoke(from.x, from.y, from.z, 0.2, 3, 0xE8F6FF, 0.35f, 0.005f);
            }
            default -> {}
        }
    }

    /** Where an orb sets out from: before the eyes the caster had, towards where it goes, as the server reckons it. */
    private static Vec3 setOut(SkillFxPayload p, @Nullable Entity e, Vec3 origin) {
        Vec3 eye = origin.add(0, e != null ? e.getEyeHeight() : 1.62, 0);
        Vec3 d = target(p).subtract(eye);
        if (d.lengthSqr() < 1.0e-4) return target(p);
        return eye.add(d.normalize().scale(0.8)).add(0, -0.25, 0);
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, float yaw, float age) {
        Vec3 t = target(p);
        int c = p.color();
        int pale = mix(c, 0xFFFFFF, 0.6f);
        float lands = p.duration() / 20f;
        switch (p.kind()) {
            case ICICLE -> {
                Vec3 from = hand(origin, yaw);
                Vec3 dir = t.subtract(from).normalize();
                if (age < lands) {
                    // glittering frost shed along its flight
                    Vec3 at = from.lerp(t, age / Math.max(0.05f, lands));
                    FxParticles.add(FxParticles.Tex.HOT, at.x, at.y, at.z, FxParticles.rnd(0.02), -0.01, FxParticles.rnd(0.02))
                            .life(FxParticles.rf(10, 18)).size(0.05f, 0.01f).color(0xFFFFFF, pale).alpha(0.9f).fade(0, 0.4f).gravity(0.004f);
                }
                if (p.size() >= 0 && moment(age, lands)) burst(level, t, dir, pale, p.size() > 0 ? 0.6f : 1);
                if (p.size() > 0 && moment(age, lands + leg(p.size()))) burst(level, t.add(dir.scale(p.size())), dir, pale, 1);
            }
            case BOULDER -> {
                List<Vec3> path = ROLLS.get(p);
                if (path == null || path.size() < 2) break;
                int tick = Math.round(age * 20);
                int last = path.size() - 1;
                if (tick < last && tick % 2 == 0) {
                    Vec3 f = path.get(tick);
                    FxParticles.dust(level, f.x, f.y, f.z, 0.9f, 2, 0.3f);
                    if (tick % 6 == 0) {
                        SkillMatter.debris(level, f, 1, 0.2f, new Vec3(0, 1, 0), 0.1f, level.random.nextLong(), 0, null);
                        SkillShake.hit(f, 0.08f, 8, SkillShake.SLAM);
                    }
                }
                if (moment(age, last / 20f)) {
                    // it comes apart where it stops
                    Vec3 f = path.get(last);
                    SkillMatter.debris(level, f.add(0, 0.4, 0), 7, 0.3f, null, 0.2f, level.random.nextLong(), 0, Skins.Look.EARTH);
                    FxParticles.dust(level, f.x, f.y, f.z, 2f, 10, 0.45f);
                    SkillShake.hit(f, 0.3f, 12, SkillShake.SLAM);
                }
            }
            case COFFIN -> {
                if (e == null || p.size() < 0.05f) break;
                // cold falling off the ice
                if (Math.floorMod((int) (age * 20), 4) == 0) {
                    double r = e.getBbWidth() * 0.65 + 0.2;
                    double a = FxParticles.RANDOM.nextDouble() * Mth.TWO_PI;
                    FxParticles.add(FxParticles.Tex.SMOKE, e.getX() + Math.cos(a) * r, e.getY() + e.getBbHeight() * p.size() * 0.8, e.getZ() + Math.sin(a) * r,
                                    0, -0.012, 0)
                            .frame(FxParticles.RANDOM.nextInt(16)).blend().life(FxParticles.rf(20, 34)).size(0.2f, 0.5f).color(0xE8F6FF)
                            .alpha(0.3f).fade(0.15f, 0.5f).drag(0.94f);
                }
                if (moment(age, lands)) FxParticles.shards(e.getX(), e.getY() + e.getBbHeight() * 0.4, e.getZ(), 10, 0.2f, pale, 0.11f);
            }
            case PYLON -> {
                if (p.size() < 0.05f) {
                    if (moment(age, lands) && e != null) {
                        FxParticles.shards(e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 6, 0.25f, pale, 0.1f);
                    }
                    break;
                }
                if (age < lands && Math.floorMod((int) (age * 20), 3) == 0) {
                    // power rising off it
                    FxParticles.motes(t.x, t.y + p.size() * 0.6, t.z, 0.5, 1, c, 0.03f);
                }
                if (moment(age, lands)) {
                    // it cracks and falls to pieces of crystal
                    SkillMatter.debris(level, t, 6, 0.3f, new Vec3(0, 1, 0), 0.14f, level.random.nextLong(), 0, Skins.Look.ARCANE);
                    FxParticles.shards(t.x, t.y + p.size() * 0.5, t.z, 14, 0.3f, pale, 0.12f);
                }
            }
            case FROST -> {
                if (p.size() < 0.5f) {
                    if (moment(age, lands) && e != null) {
                        FxParticles.shards(e.getX(), e.getY() + e.getBbHeight() * 0.5, e.getZ(), 5, 0.2f, pale, 0.09f);
                    }
                    break;
                }
                Vec3 from = SET_OUT.getOrDefault(p, t);
                Vec3 at = from.lerp(t, Math.min(1, age * 20 / p.size()));
                if (age < lands) {
                    // snow shaken off it, and the cold it breathes
                    FxParticles.add(FxParticles.Tex.HOT, at.x + FxParticles.rnd(0.6), at.y + FxParticles.rnd(0.6), at.z + FxParticles.rnd(0.6),
                                    0, -0.02, 0)
                            .life(FxParticles.rf(16, 28)).size(0.05f, 0.02f).color(0xFFFFFF, pale).alpha(0.9f).fade(0.1f, 0.5f).gravity(0.002f)
                            .swirl(0.01f);
                    if (Math.floorMod((int) (age * 20), 3) == 0) {
                        FxParticles.add(FxParticles.Tex.SMOKE, at.x, at.y, at.z, FxParticles.rnd(0.02), -0.005, FxParticles.rnd(0.02))
                                .frame(FxParticles.RANDOM.nextInt(16)).blend().life(FxParticles.rf(16, 26)).size(0.3f, 0.7f).color(0xE0F2FF)
                                .alpha(0.25f).fade(0.1f, 0.4f).drag(0.93f);
                    }
                }
                if (moment(age, lands)) {
                    FxParticles.shards(at.x, at.y, at.z, 24, 0.45f, pale, 0.14f);
                    FxParticles.smokeRing(at.x, at.y - 0.6, at.z, 10, 0xE8F6FF, 0.6f, 0.18f);
                    FxParticles.flash(at.x, at.y, at.z, 2.4f, pale);
                    SkillShake.hit(at, 0.3f, 12, SkillShake.BLAST);
                }
            }
            default -> {}
        }
    }

    /** Ice breaking on what it struck: shards, a breath of cold, a glint. */
    private static void burst(ClientLevel level, Vec3 at, Vec3 dir, int pale, float power) {
        FxParticles.sparksAlong(at.x, at.y, at.z, dir.scale(-1), 0.9, Math.round(8 * power), 0.3f, pale, 0.04f);
        FxParticles.shards(at.x, at.y, at.z, Math.round(10 * power), 0.3f, pale, 0.12f);
        FxParticles.smoke(at.x, at.y, at.z, 0.3, Math.round(3 * power), 0xE8F6FF, 0.35f, 0.005f);
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case ICICLE -> icicle(pose, buffers, camera, p, at, origin, yaw, look, age, life, time, seed);
            case BOULDER -> boulder(pose, buffers, p, at, age, seed);
            case COFFIN -> coffin(pose, buffers, camera, p, e, age, life, seed, self);
            case PYLON -> pylon(pose, buffers, camera, p, e, at, look, age, life, time, seed);
            case FROST -> frost(pose, buffers, camera, p, e, at, look, age, life, time, seed);
            default -> {}
        }
    }

    // ================================================================ a spear of ice

    /** A spear of ice, point at {@code tip}: a long six-sided crystal with spurs of frost round its tail. */
    private static void spear(PoseStack pose, MultiBufferSource buffers, Solids.Mat ice, Vec3 tip, Vec3 dir, float scale, float spin, float presence) {
        float len = 1.9f * scale;
        Solids.shard(pose, buffers, ice, tip.subtract(dir.scale(len * 0.6f)), dir, len, 0.26f * scale, spin, 6, presence);
        Vec3 s = dir.cross(Math.abs(dir.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize(), t = dir.cross(s);
        for (int i = 0; i < 3; i++) {
            double th = spin + Mth.TWO_PI * i / 3;
            Vec3 out = s.scale(Math.cos(th)).add(t.scale(Math.sin(th)));
            Vec3 foot = tip.subtract(dir.scale(len * (0.62f + 0.1f * i))).add(out.scale(0.07 * scale));
            Solids.shard(pose, buffers, ice, foot, dir.scale(-0.9).add(out.scale(0.5)), 0.5f * scale, 0.1f * scale, (float) th, 4, presence);
        }
    }

    /** The cold air a thrown thing tears through, behind its point. */
    private static void streak(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 at, Skins.Look look, int c, Vec3 from, Vec3 pos,
                               float width, float alpha, float time) {
        if (pos.distanceToSqr(from) < 1.0e-4) return;
        Vec3 tail = pos.subtract(pos.subtract(from).normalize().scale(Math.min(pos.distanceTo(from), 3)));
        Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.WIND), tail, pos, 5, width, kk -> kk, alpha, kk -> kk * kk, look.light(c),
                -time * 0.2f, 0.5f);
    }

    private static void icicle(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw,
                               Skins.Look look, float age, float life, float time, long seed) {
        int c = p.color();
        Solids.Mat ice = ice(c);
        float fly = Math.max(0.05f, p.duration() / 20f);
        Vec3 from = hand(origin, yaw).subtract(at);
        Vec3 to = target(p).subtract(at);
        Vec3 d = to.subtract(from);
        if (d.lengthSqr() < 1.0e-4) return;
        Vec3 dir = d.normalize();
        // it leaves the hand whole: from the eyes the hand is a little way out, and its tail must not pass the eye
        Vec3 out = from.add(dir.scale(Math.min(1.6, d.length())));
        float spin = age * 9;
        if (age < fly) {
            Vec3 tip = out.lerp(to, age / fly);
            spear(pose, buffers, ice, tip, dir, 1, spin, 1);
            streak(pose, buffers, camera, at, look, c, out, tip, 0.32f, 0.4f, time);
            return;
        }
        float since = age - fly;
        float through = p.size();
        if (through > 0) {
            // through the first and on into the one behind it, ice bursting out of the first's far side
            float on = leg(through);
            Vec3 far = to.add(dir.scale(through));
            Solids.burst(pose, buffers, ice, to, dir, seed, 5, 0.4f, since, 0.4f);
            flash(pose, buffers, camera, to, since, 0.5f, seed);
            if (since < on) {
                Vec3 tip = to.lerp(far, since / on);
                spear(pose, buffers, ice, tip, dir, 1, spin, 1);
                streak(pose, buffers, camera, at, look, c, to, tip, 0.32f, 0.4f, time);
                return;
            }
            shatter(pose, buffers, camera, ice, far, dir, since - on, seed + 1);
            return;
        }
        if (through < 0) {
            // it found nothing and flies on out of sight
            float a = Mth.clamp(1 - since / 0.3f, 0, 1);
            Vec3 tip = to.add(dir.scale(since * MageSkills.SPEAR_SPEED * 20));
            spear(pose, buffers, ice, tip, dir, 1, spin, a);
            streak(pose, buffers, camera, at, look, c, to, tip, 0.32f, 0.4f * a, time);
            return;
        }
        shatter(pose, buffers, camera, ice, to, dir, since, seed);
    }

    /** The spear breaking on what it struck: its pieces thrown back off it, a glint. */
    private static void shatter(PoseStack pose, MultiBufferSource buffers, Camera camera, Solids.Mat ice, Vec3 at, Vec3 dir, float since, long seed) {
        Solids.burst(pose, buffers, ice, at, dir.scale(-0.7), seed, 10, 0.65f, since, 0.6f);
        flash(pose, buffers, camera, at, since, 0.8f, seed);
    }

    private static void flash(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 at, float since, float size, long seed) {
        if (since >= 0.12f) return;
        float k = 1 - since / 0.12f;
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), at, size * (0.5f + k), 0xFFFFFF, k, seed % 90);
    }

    // ================================================================ a boulder

    private static List<Vec3> roll(SkillFxPayload p) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return List.of();
        return MageSkills.roll(mc.level, target(p), Vec3.directionFromRotation(0, p.size()), p.duration());
    }

    private static void boulder(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, float age, long seed) {
        List<Vec3> path = ROLLS.computeIfAbsent(p, MageFx::roll);
        if (path.size() < 2) return;
        Solids.Mat rock = Solids.crystal(Skins.Look.EARTH, p.color());
        int last = path.size() - 1;
        float rolled = Math.min(age * 20, last);
        int i = Math.min((int) rolled, last - 1);
        Vec3 foot = path.get(i).lerp(path.get(i + 1), rolled - i);
        // it comes up out of the ground as it sets off
        float rise = SkinFx.easeOut(Mth.clamp(age / 0.12f, 0, 1));
        Vec3 centre = foot.add(0, ROCK_HIGH - (1 - rise) * ROCK * 2, 0).subtract(at);
        float since = age - last / 20f;
        if (since < 0.12f) {
            float presence = since < 0 ? 1 : 1 - since / 0.12f;
            pose.pushPose();
            pose.translate(centre.x, centre.y, centre.z);
            // its x the way it rolls: turned about z it rolls over the ground, its top going on ahead
            pose.mulPose(Axis.YP.rotationDegrees(-90 - p.size()));
            Solids.boulder(pose, buffers, rock, Vec3.ZERO, ROCK, seed, -rolled * (float) MageSkills.ROLL_SPEED / ROCK, presence);
            pose.popPose();
        }
        if (since >= 0) Solids.burst(pose, buffers, rock, centre, new Vec3(0, 0.5, 0), seed, 12, 0.9f, since, 0.85f);
    }

    // ================================================================ a coffin of ice

    private static void coffin(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, float age, float life,
                               long seed, boolean self) {
        Solids.Mat ice = ice(p.color());
        float h = e != null ? e.getBbHeight() : 1.8f;
        float w = e != null ? e.getBbWidth() : 0.6f;
        Vec3 mid = new Vec3(0, h * 0.5, 0);
        if (p.size() < 0.05f) {
            // broken: blocks of it thrown off every way, and a glint
            Solids.burst(pose, buffers, ice, mid, null, seed, 14, 1.1f, age, 0.85f);
            Solids.ringBurst(pose, buffers, ice, new Vec3(0, 0.3, 0), seed, 8, 1.6f, age, 0.7f);
            flash(pose, buffers, camera, mid, age, 1.1f, seed);
            return;
        }
        if (e == null) return;
        boolean legs = p.size() < 0.99f;
        float r = w * 0.65f + 0.18f;
        float top = h * p.size() + (legs ? 0.15f : 0.3f);
        // it climbs from the feet, and at the end cracks and burns away
        float grow = SkinFx.easeOut(Mth.clamp(age / 0.3f, 0, 1));
        float presence = Mth.clamp((life - age) / 0.35f, 0, 1);
        RandomSource rs = RandomSource.create(seed);
        float roll = rs.nextFloat() * Mth.TWO_PI;
        float up = top * grow;
        if (!self && up > 0.05f) {
            // a block of clouded ice, built of two crystals grown into each other so it is never a clean shape
            float[] al = {presence, presence, presence, presence};
            Solids.sweep(pose, buffers, ice, new Vec3[]{new Vec3(0, -0.05, 0), new Vec3(0, up * 0.55, 0), new Vec3(0, up * 0.88, 0), new Vec3(0, up, 0)},
                    new float[]{r, r * 1.05f, r * 0.98f, r * 0.62f}, 7, 0.04f, roll, 1, 0.8f, al);
            Vec3 off = new Vec3(Mth.cos(roll) * r * 0.3f, 0, Mth.sin(roll) * r * 0.3f);
            Solids.sweep(pose, buffers, ice, new Vec3[]{off.add(0, -0.05, 0), off.add(0, up * 0.6, 0), off.add(0, up * 0.84, 0)},
                    new float[]{r * 0.82f, r * 0.86f, r * 0.4f}, 6, -0.06f, roll + 1, 1, 0.8f, new float[]{presence, presence, presence});
        }
        // jagged spurs of ice jutting out of it, each as the cold climbs past it
        int spurs = legs ? 4 : 7;
        for (int i = 0; i < spurs; i++) {
            double ang = roll + Mth.TWO_PI * i / spurs + rs.nextFloat() * 0.5;
            float y = top * (0.2f + 0.7f * rs.nextFloat());
            float len = (legs ? 0.35f : 0.45f) + 0.4f * rs.nextFloat();
            float k = Mth.clamp((up - y) / 0.25f, 0, 1);
            if (k <= 0 || self) continue;
            Vec3 out = new Vec3(Math.cos(ang), 0.35 + 0.6 * rs.nextFloat(), Math.sin(ang)).normalize();
            Vec3 foot = new Vec3(Math.cos(ang) * r * 0.8, y, Math.sin(ang) * r * 0.8);
            Solids.spike(pose, buffers, ice, foot, foot.add(out.scale(len * k)), 0.22f, 5, (float) ang, presence);
        }
        // the ground frozen round its feet: crystals leaning out and plates of ice
        for (int i = 0; i < 6; i++) {
            double ang = roll + Mth.TWO_PI * (i + 0.5) / 6 + rs.nextFloat() * 0.4;
            float dist = r + 0.1f + 0.35f * rs.nextFloat();
            float len = 0.3f + 0.35f * rs.nextFloat();
            float k = Mth.clamp(age / 0.15f, 0, 1);
            Vec3 foot = new Vec3(Math.cos(ang) * dist, -0.05, Math.sin(ang) * dist);
            Vec3 lean = new Vec3(Math.cos(ang) * 0.6, 1, Math.sin(ang) * 0.6).normalize();
            Solids.spike(pose, buffers, ice, foot, foot.add(lean.scale(len * k)), 0.2f, 5, (float) ang, presence);
            Vec3 plate = new Vec3(Math.cos(ang + 0.5) * (dist + 0.15), 0.02, Math.sin(ang + 0.5) * (dist + 0.15));
            Solids.plate(pose, buffers, ice, plate, new Vec3(0, 1, 0), (0.22f + 0.18f * rs.nextFloat()) * k, 0.05f, (float) ang, presence);
        }
    }

    // ================================================================ a crystal pylon

    private static void pylon(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at,
                              Skins.Look look, float age, float life, float time, long seed) {
        int c = p.color();
        Solids.Mat crystal = Solids.crystal(look, c);
        float lands = p.duration() / 20f;
        if (p.size() < 0.05f) {
            // a shard it shoots, from its point into the creature
            if (e == null) return;
            Vec3 from = target(p).subtract(at);
            Vec3 into = new Vec3(0, e.getBbHeight() * 0.5, 0);
            Vec3 d = into.subtract(from);
            if (d.lengthSqr() < 1.0e-4) return;
            Vec3 dir = d.normalize();
            float fly = Math.max(0.05f, lands);
            if (age < 0.15f) {
                float k = 1 - age / 0.15f;
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), from, 0.6f * (0.4f + k), look.light(c), k, time * 4);
            }
            if (age < fly) {
                Vec3 tip = from.lerp(into.subtract(dir.scale(e.getBbWidth() * 0.3)), age / fly);
                Solids.shard(pose, buffers, crystal, tip.subtract(dir.scale(0.3)), dir, 0.55f, 0.15f, age * 12, 6, 1);
                Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), from, tip, 4, 0.1f, Skins.FLAT, 0.6f, kk -> kk * kk,
                        look.light(c), 0, 0);
                return;
            }
            float since = age - fly;
            Solids.burst(pose, buffers, crystal, into, dir.scale(-0.6), seed, 5, 0.4f, since, 0.35f);
            flash(pose, buffers, camera, into, since, 0.5f, seed);
            return;
        }
        Vec3 g = target(p).subtract(at);
        float tall = p.size();
        float rise = SkinFx.easeOut(Mth.clamp(age / (MageSkills.PYLON_RISE / 20f), 0, 1));
        float since = age - lands;
        float presence = since < 0 ? 1 : Mth.clamp(1 - since / 0.2f, 0, 1);
        RandomSource rs = RandomSource.create(seed);
        float roll = rs.nextFloat() * Mth.TWO_PI;
        if (presence > 0.01f) {
            // pushed up out of the ground: the column, its point, and smaller crystals crowding its foot
            Vec3 base = g.add(0, -tall * (1 - rise), 0);
            float[] al = {presence, presence, presence, presence};
            Solids.sweep(pose, buffers, crystal, new Vec3[]{base.add(0, -0.4, 0), base.add(0, tall * 0.45, 0), base.add(0, tall * 0.76, 0),
                    base.add(0, tall, 0)}, new float[]{0.36f, 0.34f, 0.3f, 0}, 6, 0.02f, roll, 1, 0.7f, al);
            for (int i = 0; i < 5; i++) {
                double ang = roll + Mth.TWO_PI * i / 5 + rs.nextFloat() * 0.6;
                float len = (0.5f + 0.6f * rs.nextFloat()) * rise;
                Vec3 foot = g.add(Math.cos(ang) * 0.32, -0.1, Math.sin(ang) * 0.32);
                Vec3 lean = new Vec3(Math.cos(ang) * (0.35 + 0.3 * rs.nextFloat()), 1, Math.sin(ang) * (0.35 + 0.3 * rs.nextFloat())).normalize();
                Solids.spike(pose, buffers, crystal, foot, foot.add(lean.scale(len)), 0.24f, 6, (float) ang, presence);
            }
            // its focus: a crystal hanging over the point, turning, alight
            float lit = Mth.clamp((age - 0.25f) / 0.2f, 0, 1);
            if (lit > 0) {
                Vec3 focus = g.add(0, tall + 0.55 + 0.07 * Mth.sin(time * 0.1f), 0);
                Solids.shard(pose, buffers, crystal, focus.add(0, -0.15, 0), new Vec3(0, 1, 0), 0.72f * lit, 0.32f * lit, time * 0.06f, 6, presence);
                float pulse = 0.75f + 0.25f * Mth.sin(time * 0.3f);
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), focus, 0.7f * pulse * lit, look.light(c), 0.5f * presence * lit,
                        time * 2);
                // three shards circling its upper half
                for (int i = 0; i < 3; i++) {
                    double ang = time * 0.08 + Mth.TWO_PI * i / 3;
                    Vec3 at3 = g.add(Math.cos(ang) * 0.78, tall * 0.62 + 0.12 * Mth.sin(time * 0.05f + i * 2), Math.sin(ang) * 0.78);
                    Vec3 axis = new Vec3(-Math.sin(ang) * 0.4, 1, Math.cos(ang) * 0.4);
                    Solids.shard(pose, buffers, crystal, at3, axis, 0.42f * lit, 0.13f * lit, (float) ang, 4, presence);
                }
            }
        }
        if (since >= 0) Solids.burst(pose, buffers, crystal, g.add(0, tall * 0.5, 0), new Vec3(0, 0.3, 0), seed, 12, 1f, since, 0.6f);
    }

    // ================================================================ an orb of frost

    private static void frost(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at,
                              Skins.Look look, float age, float life, float time, long seed) {
        int c = p.color();
        Solids.Mat ice = ice(c);
        float lands = p.duration() / 20f;
        if (p.size() < 0.5f) {
            // an icicle it throws, from where it was into the creature
            if (e == null) return;
            Vec3 from = target(p).subtract(at);
            Vec3 into = new Vec3(0, e.getBbHeight() * 0.5, 0);
            Vec3 d = into.subtract(from);
            if (d.lengthSqr() < 1.0e-4) return;
            Vec3 dir = d.normalize();
            float fly = Math.max(0.05f, lands);
            if (age < fly) {
                Vec3 tip = from.lerp(into.subtract(dir.scale(e.getBbWidth() * 0.3)), age / fly);
                Solids.shard(pose, buffers, ice, tip.subtract(dir.scale(0.36)), dir, 0.6f, 0.12f, age * 10, 5, 1);
                streak(pose, buffers, camera, at, look, c, from, tip, 0.14f, 0.35f, time);
                return;
            }
            float since = age - fly;
            Solids.burst(pose, buffers, ice, into, dir.scale(-0.6), seed, 4, 0.35f, since, 0.35f);
            return;
        }
        Vec3 from = SET_OUT.getOrDefault(p, target(p)).subtract(at);
        Vec3 to = target(p).subtract(at);
        Vec3 orb = from.lerp(to, Math.min(1, age * 20 / p.size()));
        float since = age - lands;
        if (since >= 0) {
            // it bursts: ice thrown out every way, and a ring of it low over the ground
            Solids.burst(pose, buffers, ice, orb, null, seed, 16, 1.4f, since, 0.7f);
            Solids.ringBurst(pose, buffers, ice, orb.add(0, -0.4, 0), seed + 3, 10, 2.6f, since, 0.65f);
            flash(pose, buffers, camera, orb, since, 1.6f, seed);
            return;
        }
        float grow = 0.3f + 0.7f * SkinFx.easeOut(Mth.clamp(age / 0.15f, 0, 1));
        // a heart of clear ice, and spines of it standing out all round, turning
        Solids.ball(pose, buffers, ice, orb, 0.3f * grow, time * 0.05f, 1);
        RandomSource rs = RandomSource.create(seed);
        float turn = time * 0.035f;
        for (int i = 0; i < 9; i++) {
            // spread over the ball (a golden spiral), then turned with it
            double yk = 1 - 2 * (i + 0.5) / 9.0, rad = Math.sqrt(1 - yk * yk), th = i * 2.39996 + turn;
            Vec3 dir = new Vec3(Math.cos(th) * rad, yk, Math.sin(th) * rad);
            float len = (0.5f + 0.25f * rs.nextFloat()) * grow;
            Solids.shard(pose, buffers, ice, orb.add(dir.scale(0.22 * grow + len * 0.4)), dir, len, 0.13f * grow, (float) th, 5, 1);
        }
        // the light caught at its heart
        float pulse = 0.8f + 0.2f * Mth.sin(time * 0.4f);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), orb, 0.65f * pulse * grow, look.light(c), 0.55f, time * 3);
        // a breath of freezing mist about it; thinner right at the eyes
        Vec3 eye = camera.getPosition().subtract(at);
        for (int i = 0; i < 4; i++) {
            double ang = time * 0.05 + i * Mth.HALF_PI;
            Vec3 puff = orb.add(Math.cos(ang) * 0.55, 0.15 * Mth.sin(time * 0.07f + i), Math.sin(ang) * 0.55);
            float a = 0.28f * (float) Mth.clamp((puff.distanceTo(eye) - 0.5) / 1.4, 0.1, 1);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.softTexture(Skins.SMOKE), puff, 0.55f * grow, 0xE4F4FF, a, time * 0.8f + i * 90);
        }
    }

    private MageFx() {}
}
