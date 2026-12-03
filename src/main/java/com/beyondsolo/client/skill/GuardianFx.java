package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.GuardianSkills;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The guardian's things, made solid: a steel gauntlet thrown spinning that strikes and falls at a monster's feet, an
 * iron chain between the guardian and a hunter, a war standard driven into the ground with its cloth unrolling, two
 * millstones rolling round the guardian on their edges, and a ship's anchor flung down onto a monster and its chain.
 * Drawn for {@link SkillWorldFx} like {@link HealerFx}: positions are relative to the pose's origin, which sits at
 * {@code at}.
 */
final class GuardianFx {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Solids.Mat BRASS = new Solids.Mat(Solids.METAL, false, 0xC8A050);
    private static final Solids.Mat GOLD = new Solids.Mat(Solids.METAL, false, 0xE6BC52);
    /** The standard's staff and crossbar: dark ash wood, not metal (its lines of light would ring it like a barber's pole). */
    private static final Solids.Mat POLE = new Solids.Mat(Solids.BARK, false, 0x4A3426);

    /** A gauntlet's cuff, turned on the lathe back from the wrist: flaring, hollow, a lip round its mouth. */
    private static final float[] CUFF = {0.07f, 0, 0.075f, 0.02f, 0.1f, 0.12f, 0.125f, 0.2f, 0.13f, 0.215f, 0.118f, 0.215f, 0.11f, 0.2f, 0.088f, 0.12f,
            0.065f, 0.02f, 0.06f, 0};
    /** A millstone on its axle: a thick disc, its rim rounded off, a hole through its middle. */
    private static final float STONE_R = (float) GuardianSkills.MILL_STONE, STONE_THICK = 0.34f;
    private static final float[] MILLSTONE = {0.13f, 0, 0.62f, 0, 0.69f, 0.04f, 0.7f, 0.17f, 0.69f, 0.3f, 0.62f, 0.34f, 0.13f, 0.34f, 0.13f, 0};

    /** Seconds a snapped chain takes to fall. */
    static final float SNAP = 0.35f;
    /** Seconds a fallen gauntlet takes to come down, the millstones to topple, the anchor to sink. */
    private static final float DROP = 0.45f, TOPPLE = 0.6f, SINK = 0.7f;
    /** The anchor: how far up its shank its weight sits, how deep its crown goes in, and how high its ring is on the shank. */
    private static final float ANCHOR_MID = 1.2f, BURY = 0.45f, RING_UP = 2.42f;

    /** Where each thrown gauntlet came down: where it struck, where it lies, and which way it lies (x, degrees). */
    private static final Map<SkillFxPayload, Vec3[]> FELL = new WeakHashMap<>();

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case GAUNTLET -> lasting + DROP + p.z() / 20f + 0.5f;
            case VOW -> p.size() > 0.5f ? lasting + SNAP : 0.35f;
            case STANDARD -> lasting + 0.6f;
            case MILLSTONE -> lasting + TOPPLE;
            case ANCHOR -> p.size() < -0.5f ? lasting + 0.4f : lasting + p.size() / 20f + SINK;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static boolean moment(float age, float at) {
        return age >= at && age < at + 0.051f;
    }

    /** The second body an effect names by its id: the creature a gauntlet flies at, the hunter at a chain's end. */
    private static @Nullable Entity other(SkillFxPayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? null : level.getEntity(SkillWorldFx.holderId(p));
    }

    private static boolean firstPerson(@Nullable Entity e) {
        Minecraft mc = Minecraft.getInstance();
        return e != null && e == mc.player && mc.options.getCameraType().isFirstPerson();
    }

    /** A point before the eyes of whoever looks through the camera, from {@code at}: ahead, to the right and down. */
    private static Vec3 view(Camera camera, Vec3 at, double ahead, double right, double down) {
        Vector3f look = camera.getLookVector(), left = camera.getLeftVector(), up = camera.getUpVector();
        return camera.getPosition().subtract(at).add(look.x() * ahead - left.x() * right - up.x() * down,
                look.y() * ahead - left.y() * right - up.y() * down, look.z() * ahead - left.z() * right - up.z() * down);
    }

    /** The throwing hand, raised a little to the right of the body, from its feet. */
    private static Vec3 hand(float yaw) {
        Vec3 f = Vec3.directionFromRotation(0, yaw);
        return new Vec3(f.x * 0.4 - f.z * 0.3, 1.45, f.z * 0.4 + f.x * 0.3);
    }

    private static Solids.Mat steel(int c) {
        return new Solids.Mat(Solids.METAL, false, mix(c, 0x7E8590, 0.65f));
    }

    private static Solids.Mat iron(int c) {
        return new Solids.Mat(Solids.METAL, false, mix(c, 0x5C5F68, 0.6f));
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin) {
        int c = p.color();
        switch (p.kind()) {
            case VOW -> {
                // a blow comes down the chain: it jars the guardian
                if (p.size() > 0.05f || e == null) break;
                FxParticles.sparks(e.getX(), e.getY() + e.getBbHeight() * 0.55, e.getZ(), 6, 0.25f, 0xFFE0A0, 0.05f);
                if (firstPerson(e)) SkillShake.hit(e.position(), 0.08f, 4, SkillShake.BLAST);
            }
            case MILLSTONE -> {
                // they break up out of the ground either side
                for (int i = 0; i < 2; i++) {
                    Vec3 at = origin.add(GuardianSkills.millstone(e != null ? e.getYRot() : 0, 0, i)).add(0, -GuardianSkills.MILL_STONE, 0);
                    SkillMatter.debris(level, at, 4, 0.3f, null, 0.15f, level.random.nextLong(), 0, null);
                    FxParticles.dust(level, at.x, at.y, at.z, 0.8f, 6, 0.35f);
                }
                SkillShake.hit(origin, 0.25f, 10, SkillShake.SLAM);
            }
            default -> {}
        }
    }

    /** A vow broken: sparks where its chain snaps, halfway between the two. */
    static void snapped(SkillFxPayload p) {
        ClientLevel level = Minecraft.getInstance().level;
        Entity guardian = level == null ? null : level.getEntity(p.entityId());
        Entity ally = other(p);
        if (guardian == null || ally == null) return;
        Vec3 mid = guardian.position().add(0, guardian.getBbHeight() * 0.55, 0).lerp(ally.position().add(0, ally.getBbHeight() * 0.55, 0), 0.5);
        FxParticles.sparks(mid.x, mid.y - 0.3, mid.z, 14, 0.35f, 0xFFD090, 0.05f);
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, float yaw, float age) {
        Vec3 t = target(p);
        int c = p.color();
        int pale = mix(c, 0xFFFFFF, 0.55f);
        float lands = p.duration() / 20f;
        switch (p.kind()) {
            case GAUNTLET -> {
                if (moment(age, lands)) {
                    // steel on whatever it struck
                    Entity foe = other(p);
                    if (foe == null) break;
                    Vec3 hit = foe.position().add(0, foe.getBbHeight() * 0.55, 0);
                    FxParticles.sparks(hit.x, hit.y, hit.z, 16, 0.45f, 0xFFE2A8, 0.05f);
                    FxParticles.flash(hit.x, hit.y, hit.z, 0.9f, pale);
                } else if (moment(age, lands + DROP)) {
                    Vec3[] fell = FELL.get(p);
                    if (fell != null) FxParticles.dust(level, fell[1].x, fell[1].y, fell[1].z, 0.4f, 4, 0.2f);
                }
            }
            case STANDARD -> {
                float drop = GuardianSkills.STANDARD_DROP / 20f;
                if (moment(age, drop)) {
                    // driven in: the ground gives round its foot, and a shock runs out as far as it throws them back
                    SkillMatter.crater(level, t, 1.4f, 7, 3, level.random.nextLong());
                    FxParticles.dust(level, t.x, t.y, t.z, 2.2f, 12, 0.45f);
                    FxParticles.shockwave(t.x, t.y, t.z, (float) GuardianSkills.PLANT_RADIUS + 0.5f, 12, pale, 0.5f);
                    SkillShake.hit(t, 0.35f, 12, SkillShake.SLAM);
                } else if (age > drop && age < lands && Math.floorMod((int) (age * 20), 8) == 0) {
                    FxParticles.motes(t.x, t.y + 3.4, t.z, 0.15, 1, mix(c, 0xFFE6A0, 0.6f), 0.03f);
                }
            }
            case MILLSTONE -> {
                if (age > lands || e == null) break;
                int tick = (int) (age * 20);
                for (int i = 0; i < 2; i++) {
                    Vec3 foot = e.position().add(GuardianSkills.millstone(yaw, age * 20, i)).add(0, -GuardianSkills.MILL_STONE + 0.05, 0);
                    // grit and dust ground out where they roll, and now and then a clod thrown up
                    if (Math.floorMod(tick, 2) == 0) FxParticles.dust(level, foot.x, foot.y, foot.z, 0.35f, 2, 0.22f);
                    if (Math.floorMod(tick + i * 3, 6) == 0) {
                        Vec3 out = new Vec3(foot.x - e.getX(), 0, foot.z - e.getZ()).normalize();
                        SkillMatter.debris(level, foot, 1, 0.22f, out, 0.08f, level.random.nextLong(), 0, null);
                    }
                }
            }
            case ANCHOR -> {
                if (p.size() < -0.5f || !moment(age, lands)) break;
                // it comes down: the ground caves under it, and the sea it was dragged out of goes everywhere
                SkillMatter.crater(level, t, 2.3f, 9, 5, level.random.nextLong());
                FxParticles.dust(level, t.x, t.y, t.z, 2.6f, 14, 0.5f);
                FxParticles.drops(t.x, t.y + 0.4, t.z, 44, 0.55f, mix(c, 0x6AB6FF, 0.5f));
                FxParticles.shockwave(t.x, t.y, t.z, (float) GuardianSkills.ANCHOR_RADIUS + 0.8f, 14, pale, 0.55f);
                SkillShake.hit(t, 0.7f, 18, SkillShake.SLAM);
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case GAUNTLET -> gauntlet(pose, buffers, camera, p, e, at, origin, yaw, age, life, time, partial, seed, self);
            case VOW -> vow(pose, buffers, camera, p, e, at, age, life, time, partial, self);
            case STANDARD -> standard(pose, buffers, camera, p, at, yaw, look, age, life, time);
            case MILLSTONE -> millstones(pose, buffers, p, at, yaw, age);
            case ANCHOR -> {
                if (p.size() < -0.5f) mooring(pose, buffers, p, e, at, age, life, time, partial);
                else anchor(pose, buffers, camera, p, e, at, origin, yaw, look, age, life, time, partial, seed, self);
            }
            default -> {}
        }
    }

    // ================================================================ a gauntlet thrown down

    private static void gauntlet(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                                 float yaw, float age, float life, float time, float partial, long seed, boolean self) {
        int c = p.color();
        float fly = Math.max(0.05f, p.duration() / 20f);
        Entity foe = other(p);
        Solids.Mat steel = steel(c);
        // a good deal bigger than a hand: it is a challenge, it has to be seen
        float s = 2.2f;
        if (age < fly) {
            Vec3 from = self ? view(camera, at, 0.6, 0.35, 0.3) : (e != null ? hand(e.getViewYRot(partial)) : origin.subtract(at).add(hand(yaw)));
            Vec3 to = (foe != null ? foe.getPosition(partial).add(0, foe.getBbHeight() * 0.55, 0) : aimless(p, origin, yaw)).subtract(at);
            float k = age / fly;
            Vec3 pos = from.lerp(to, k).add(0, (0.2 + 0.05 * p.size()) * 4 * k * (1 - k), 0);
            Vec3 dir = to.subtract(from);
            dir = dir.lengthSqr() < 1.0e-6 ? Vec3.directionFromRotation(0, yaw) : dir.normalize();
            Vec3 side = dir.cross(UP);
            side = side.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : side.normalize();
            // turning end over end as it flies
            float turn = age * 24;
            Vec3 up = side.cross(dir);
            Vec3 fwd = dir.scale(Mth.cos(turn)).add(up.scale(Mth.sin(turn)));
            glove(pose, buffers, steel, pos, fwd, side.cross(fwd), s, 1);
            return;
        }
        // it struck: off it bounces, turning, and down at the foe's feet it lies
        Vec3[] fell = FELL.computeIfAbsent(p, k -> fall(p, foe, origin, yaw, seed));
        float since = age - fly;
        float presence = Mth.clamp((life - age) / 0.5f, 0, 1);
        Vec3 rest = fell[1];
        Vec3 lie = Vec3.directionFromRotation(0, (float) fell[2].x);
        if (since < DROP) {
            float k = since / DROP;
            Vec3 struck = fell[0];
            double y = struck.y + 0.9 * k - (struck.y - rest.y + 0.9) * k * k;
            Vec3 pos = new Vec3(Mth.lerp(k, struck.x, rest.x), y, Mth.lerp(k, struck.z, rest.z)).subtract(at);
            // tumbling, then settling palm down
            float turn = (1 - k) * (1 - k) * 9;
            Vec3 side = lie.cross(UP);
            Vec3 fwd = lie.scale(Mth.cos(turn)).add(UP.scale(Mth.sin(turn)));
            glove(pose, buffers, steel, pos, fwd, side.cross(fwd).scale(-1), s, presence);
            return;
        }
        glove(pose, buffers, steel, rest.subtract(at), lie, UP, s, presence);
        // now and then light catches on it, lying there
        float glint = (time + (seed & 63)) % 50;
        if (glint < 8) {
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), rest.subtract(at).add(lie.scale(0.1 * s)).add(0, 0.06, 0),
                    0.18f, 0xFFFFFF, presence * Mth.sin(glint / 8 * Mth.PI) * 0.8f, time * 4);
        }
    }

    /** Where a gauntlet thrown at nothing it can see goes: as far as it was thrown, the way the thrower faced. */
    private static Vec3 aimless(SkillFxPayload p, Vec3 origin, float yaw) {
        return origin.add(Vec3.directionFromRotation(0, yaw).scale(p.size())).add(0, 1.2, 0);
    }

    /** Where a gauntlet struck, where it comes down (a little back towards the thrower, at the foe's feet), and which way it lies. */
    private static Vec3[] fall(SkillFxPayload p, @Nullable Entity foe, Vec3 origin, float yaw, long seed) {
        Vec3 struck = foe != null ? foe.position().add(0, foe.getBbHeight() * 0.55, 0) : aimless(p, origin, yaw);
        double ground = foe != null ? foe.getY() : struck.y - 1.2;
        Vec3 back = new Vec3(origin.x - struck.x, 0, origin.z - struck.z);
        back = back.lengthSqr() < 1.0e-4 ? Vec3.ZERO : back.normalize();
        double out = (foe != null ? foe.getBbWidth() * 0.5 : 0.3) + 0.45;
        // on its curled fingertips and the rim of its cuff
        Vec3 rest = new Vec3(struck.x + back.x * out, ground + 0.27, struck.z + back.z * out);
        return new Vec3[]{struck, rest, new Vec3((seed % 360 + 360) % 360, 0, 0)};
    }

    /**
     * A steel gauntlet at {@code at} (the middle of the back of its hand), its fingers along {@code fwd} and the back of
     * its hand along {@code up}, {@code s} times life size: plates over the hand, a brass knuckle guard, four fingers in
     * three lames each curled a little, a thumb, and a cuff flaring back from the wrist with a brass lip.
     */
    private static void glove(PoseStack pose, MultiBufferSource buffers, Solids.Mat steel, Vec3 at, Vec3 fwd, Vec3 up, float s, float presence) {
        if (presence <= 0.01f) return;
        Vec3 side = fwd.cross(up).normalize();
        Solids.box(pose, buffers, steel, at, fwd.scale(0.085 * s), up.scale(0.03 * s), side.scale(0.08 * s), presence);
        Solids.box(pose, buffers, steel, at.add(fwd.scale(-0.04 * s)).add(up.scale(0.02 * s)), fwd.scale(0.045 * s), up.scale(0.02 * s),
                side.scale(0.074 * s), presence);
        Solids.box(pose, buffers, BRASS, at.add(fwd.scale(0.082 * s)).add(up.scale(0.026 * s)), fwd.scale(0.018 * s), up.scale(0.02 * s),
                side.scale(0.083 * s), presence);
        float[] len = {0.062f, 0.05f, 0.042f};
        for (int i = 0; i < 4; i++) {
            Vec3 joint = at.add(fwd.scale(0.098 * s)).add(side.scale((-0.057 + 0.038 * i) * s));
            float bend = 0;
            for (int j = 0; j < 3; j++) {
                bend += 0.4f;
                Vec3 d = fwd.scale(Mth.cos(bend)).subtract(up.scale(Mth.sin(bend)));
                Vec3 n = up.scale(Mth.cos(bend)).add(fwd.scale(Mth.sin(bend)));
                float l = len[j] * s;
                Solids.box(pose, buffers, steel, joint.add(d.scale(l / 2)), d.scale(l * 0.47), n.scale(0.017 * s), side.scale((0.0165 - 0.002 * j) * s),
                        presence);
                joint = joint.add(d.scale(l));
            }
        }
        // the thumb, out from the side of the palm and bent in towards the fingers
        Vec3 joint = at.add(fwd.scale(0.02 * s)).add(side.scale(0.082 * s)).add(up.scale(-0.012 * s));
        Vec3[] dirs = {fwd.scale(0.6).add(side.scale(0.7)).subtract(up.scale(0.2)).normalize(), fwd.scale(0.9).add(side.scale(0.15)).subtract(up.scale(0.4)).normalize()};
        for (int j = 0; j < 2; j++) {
            float l = (j == 0 ? 0.06f : 0.05f) * s;
            Vec3 n = dirs[j].cross(side).cross(dirs[j]).normalize();
            Solids.box(pose, buffers, steel, joint.add(dirs[j].scale(l / 2)), dirs[j].scale(l * 0.47), n.scale(0.018 * s), dirs[j].cross(n).scale(0.017 * s),
                    presence);
            joint = joint.add(dirs[j].scale(l));
        }
        Vec3 wrist = at.add(fwd.scale(-0.08 * s));
        Solids.lathe(pose, buffers, steel, wrist, fwd.scale(-1), scaled(CUFF, s), 12, 0, 1, 2, presence);
        hoop(pose, buffers, BRASS, wrist.subtract(fwd.scale(0.21 * s)), fwd, 0.128f * s, 0.012f * s, presence);
    }

    // ================================================================ an iron vow

    private static void vow(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age, float life,
                            float time, float partial, boolean self) {
        Entity ally = other(p);
        if (e == null || ally == null) return;
        int c = p.color();
        Solids.Mat iron = iron(c);
        boolean allySelf = firstPerson(ally);
        // the guardian's end at their waist (in their own sight, before them), the hunter's at theirs
        Vec3 a = self ? view(camera, at, 0.5, 0.1, 0.75) : new Vec3(0, e.getBbHeight() * 0.5, 0);
        Vec3 b = ally.getPosition(partial).add(0, ally.getBbHeight() * 0.5, 0).subtract(at);
        double dist = a.distanceTo(b);
        if (dist < 0.3) return;
        // slack when they stand close, nearly taut at the end of its reach, swaying a little
        float sag = (float) Mth.clamp((GuardianSkills.VOW_REACH - dist) * 0.06, 0.12, 0.9);
        Vec3 sway = b.subtract(a).cross(UP);
        sway = sway.lengthSqr() < 1.0e-6 ? Vec3.ZERO : sway.normalize().scale(0.07 * Mth.sin(time * 0.08f));
        if (p.size() < 0.5f) {
            // a blow on the hunter, running down the chain to the guardian
            float k = Mth.clamp(age / 0.3f, 0, 1);
            Vec3 glint = hang(a, b, 1 - k, sag, sway);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), glint, 0.42f, mix(c, 0xFFE8B0, 0.5f), 1 - k * k, time * 6);
            return;
        }
        float natural = life(p);
        boolean broken = life < natural - 0.01f;
        float end = life - SNAP;
        if (broken && age > end) {
            // snapped in the middle: the two halves fall away from the break, hanging from their ends
            float k = (age - end) / SNAP;
            float whole = 1 - k;
            chainHalf(pose, buffers, iron, a, b, sag, sway, k, whole);
            chainHalf(pose, buffers, iron, b, a, sag, sway, k, whole);
        } else {
            float reach = SkinFx.easeOut(Mth.clamp(age / 0.25f, 0, 1));
            float whole = broken ? 1 : Mth.clamp((life - age) / SNAP, 0, 1);
            int n = 24;
            Vec3[] pts = new Vec3[n + 1];
            for (int i = 0; i <= n; i++) pts[i] = hang(a, b, reach * i / n, sag, sway);
            SkillWorldFx.chain(pose, buffers, iron, pts, 0.2f, whole);
            if (reach < 1) {
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), pts[n], 0.35f, mix(c, 0xFFE8B0, 0.5f), 1 - reach, time * 5);
            }
        }
        // an iron band round each of them, the chain made fast to it; not round the eyes of whoever looks out of it
        float bands = Mth.clamp(age / 0.25f, 0, 1) * Mth.clamp((life - age) / SNAP, 0, 1);
        if (!self) hoop(pose, buffers, iron, a, UP, e.getBbWidth() * 0.55f + 0.06f, 0.035f, bands);
        if (!allySelf) hoop(pose, buffers, iron, b, UP, ally.getBbWidth() * 0.55f + 0.06f, 0.035f, bands);
    }

    /** A point {@code k} of the way along a chain hanging from {@code a} to {@code b}. */
    private static Vec3 hang(Vec3 a, Vec3 b, double k, double sag, Vec3 sway) {
        double bow = Math.sin(k * Math.PI);
        return a.lerp(b, k).add(sway.scale(bow)).add(0, -bow * sag, 0);
    }

    /** The half of a snapped chain still fast at {@code from}: it swings down, its loose end falling, {@code k} of the way through. */
    private static void chainHalf(PoseStack pose, MultiBufferSource buffers, Solids.Mat iron, Vec3 from, Vec3 to, float sag, Vec3 sway, float k,
                                  float whole) {
        int n = 12;
        Vec3[] pts = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            double along = 0.5 * i / n;
            double loose = i / (double) n;
            Vec3 was = hang(from, to, along, sag, sway);
            // back towards the end it hangs from as it falls
            pts[i] = was.lerp(from, 0.35 * k * loose).add(0, -2.2 * k * k * loose * loose, 0);
        }
        SkillWorldFx.chain(pose, buffers, iron, pts, 0.2f, whole);
    }

    // ================================================================ a war standard

    private static void standard(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, float yaw, Skins.Look look,
                                 float age, float life, float time) {
        int c = p.color();
        Vec3 g = target(p).subtract(at);
        float drop = GuardianSkills.STANDARD_DROP / 20f;
        // brought down out of the air and driven in, and at the end drawn back down into the ground
        float fall = Mth.clamp(age / drop, 0, 1);
        float sink = Mth.clamp((age - (life - 0.6f)) / 0.6f, 0, 1);
        float presence = 1 - sink;
        Vec3 base = g.add(0, 5 * (1 - fall * fall) - 0.8 * sink * sink, 0);
        Vec3 f = Vec3.directionFromRotation(0, yaw);
        Vec3 across = new Vec3(-f.z, 0, f.x);
        float top = 3.35f, bar = 3.22f;
        Solids.sweep(pose, buffers, POLE, new Vec3[]{base.add(0, -0.45, 0), base.add(0, top, 0)}, new float[]{0.05f, 0.045f}, 8, 0, 0, 1, 1,
                new float[]{presence, presence});
        hoop(pose, buffers, GOLD, base.add(0, 1.25, 0), UP, 0.058f, 0.018f, presence);
        hoop(pose, buffers, GOLD, base.add(0, 2.95, 0), UP, 0.055f, 0.018f, presence);
        // the finial: a gold ball and a spearhead over it
        Solids.ball(pose, buffers, GOLD, base.add(0, top + 0.05, 0), 0.075f, 0, presence);
        Solids.spear(pose, buffers, GOLD, base.add(0, top + 0.1, 0), base.add(0, top + 0.68, 0), 0.19f, yaw * Mth.DEG_TO_RAD, presence);
        // the crossbar the cloth hangs from, a gold knob at each end
        Vec3 barMid = base.add(0, bar, 0);
        Solids.sweep(pose, buffers, POLE, new Vec3[]{barMid.subtract(across.scale(0.68)), barMid.add(across.scale(0.68))}, new float[]{0.034f, 0.034f}, 6,
                0, 0, 1, 1, new float[]{presence, presence});
        Solids.ball(pose, buffers, GOLD, barMid.subtract(across.scale(0.7)), 0.052f, 0, presence);
        Solids.ball(pose, buffers, GOLD, barMid.add(across.scale(0.7)), 0.052f, 0, presence);
        // its cloth, rolled up as it comes down, unrolling once it is in
        float unroll = SkinFx.easeOut(Mth.clamp((age - drop) / 0.45f, 0, 1));
        flag(pose, buffers, c, barMid.add(0, -0.05, 0), f, across, unroll, time, presence);
        if (fall >= 1) {
            // as far as it holds: a ring of its light runs out over the ground and stays there, faint
            float since = age - drop;
            float r = (float) GuardianSkills.STANDARD_RADIUS * SkinFx.easeOut(Mth.clamp(since / 0.5f, 0, 1));
            float a = (since < 0.5f ? 0.8f : 0.22f + 0.06f * Mth.sin(time * 0.1f)) * presence;
            Skins.ring(pose, buffers, ModRenderTypes.energy(Skins.BEAM), g.add(0, 0.06, 0), r, 0.22f, look.light(c), a, time * 0.01f, 4);
            float pulse = 0.75f + 0.25f * Mth.sin(time * 0.12f);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), base.add(0, top + 0.35, 0), 0.55f * pulse, mix(c, 0xFFE6A0, 0.6f),
                    0.45f * presence, time);
        }
    }

    /**
     * The standard's cloth hanging from its crossbar at {@code top}, {@code unroll} of it let down: crimson with a gold
     * hem, cut in a swallowtail, rippling, and a gold crest on both its faces.
     */
    private static void flag(PoseStack pose, MultiBufferSource buffers, int c, Vec3 top, Vec3 f, Vec3 across, float unroll, float time, float presence) {
        if (presence <= 0.01f) return;
        Solids.Mat cloth = new Solids.Mat(Solids.CLOTH, false, mix(c, 0xA01C1C, 0.35f));
        int nu = 8, nv = 10;
        float wide = 1.2f, longest = 1.65f;
        Vec3[][] pt = new Vec3[nu + 1][nv + 1];
        for (int i = 0; i <= nu; i++) {
            float u = i / (float) nu;
            float tail = 1 - 0.2f * (1 - Math.abs(2 * u - 1)) * unroll;
            for (int j = 0; j <= nv; j++) {
                float v = j / (float) nv;
                float wave = 0.1f * (float) Math.pow(v, 1.3) * Mth.sin(time * 0.15f + u * 4.5f + v * 2.2f) + 0.03f * v * Mth.sin(time * 0.27f + u * 9);
                pt[i][j] = top.add(across.scale((u - 0.5) * wide)).add(0, -v * longest * unroll * tail, 0).add(f.scale((wave - 0.1f * v * v) * unroll));
            }
        }
        // the cloth, then its gold hem along the bottom row: one material's mesh at a time, as each takes its own buffer
        cloth(pose, buffers, cloth, pt, f, 0, nv - 1, presence);
        cloth(pose, buffers, GOLD, pt, f, nv - 1, nv, presence);
        if (unroll < 0.98f) {
            // what is still rolled up, along its bottom edge
            Vec3[] edge = new Vec3[nu + 1];
            float[] r = new float[nu + 1], a = new float[nu + 1];
            for (int i = 0; i <= nu; i++) {
                edge[i] = pt[i][nv];
                r[i] = 0.03f + 0.07f * (1 - unroll);
                a[i] = presence;
            }
            Solids.sweep(pose, buffers, cloth, edge, r, 8, 0, unroll * 20, 2, 1, a);
        }
        if (unroll > 0.6f) {
            // the crest, on both faces where the cloth is
            Vec3 c0 = pt[nu / 2][4], c1 = pt[nu / 2 + 1][4], c2 = pt[nu / 2][5];
            Vec3 n = c1.subtract(c0).cross(c2.subtract(c0));
            if (n.lengthSqr() > 1.0e-10) {
                n = n.normalize();
                if (n.dot(f) < 0) n = n.scale(-1);
                Vec3 mid = c0.lerp(pt[nu / 2][5], 0.5);
                float show = presence * Mth.clamp((unroll - 0.6f) / 0.3f, 0, 1);
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 face = n.scale(side);
                    Solids.plate(pose, buffers, GOLD, mid.add(face.scale(0.018)), face, 0.2f, 0.016f, Mth.HALF_PI, show);
                    Solids.plate(pose, buffers, steelOf(c), mid.add(face.scale(0.03)), face, 0.1f, 0.012f, Mth.HALF_PI, show);
                }
            }
        }
    }

    /** Rows {@code from} to {@code to} of a cloth's grid of points, both its faces, a hair apart. */
    private static void cloth(PoseStack pose, MultiBufferSource buffers, Solids.Mat mat, Vec3[][] pt, Vec3 f, int from, int to, float presence) {
        Solids.Mesh mesh = new Solids.Mesh(pose, buffers, mat, presence);
        int nu = pt.length - 1, nv = pt[0].length - 1;
        float lip = 0.006f;
        for (int i = 0; i < nu; i++) {
            for (int j = from; j < to; j++) {
                Vec3 p0 = pt[i][j], p1 = pt[i + 1][j], p2 = pt[i + 1][j + 1], p3 = pt[i][j + 1];
                Vec3 n = p1.subtract(p0).cross(p3.subtract(p0));
                if (n.lengthSqr() < 1.0e-12) continue;
                n = n.normalize();
                if (n.dot(f) < 0) n = n.scale(-1);
                float u0 = 2f * i / nu, u1 = 2f * (i + 1) / nu, v0 = j / (float) nv, v1 = (j + 1) / (float) nv;
                float[] uv = {u0, v0, u1, v0, u1, v1, u0, v1};
                Vec3 o = n.scale(lip);
                mesh.quad(p0.add(o), p1.add(o), p2.add(o), p3.add(o), uv, n, null);
                mesh.quad(p0.subtract(o), p1.subtract(o), p2.subtract(o), p3.subtract(o), uv, n.scale(-1), null);
            }
        }
    }

    private static Solids.Mat steelOf(int c) {
        return new Solids.Mat(Solids.METAL, false, mix(c, 0xD8DCE4, 0.7f));
    }

    // ================================================================ millstones

    private static void millstones(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, float yaw, float age) {
        Solids.Mat stone = new Solids.Mat(Solids.STONE, false, mix(p.color(), 0x5E5A54, 0.8f));
        Solids.Mat fitting = iron(p.color());
        float rolling = p.duration() / 20f;
        float ticks = Math.min(age, rolling) * 20;
        // up out of the ground as they set off, and over on their sides when they stop
        float rise = SkinFx.easeOut(Mth.clamp(age / 0.25f, 0, 1));
        float fall = Mth.clamp((age - rolling) / (TOPPLE * 0.6f), 0, 1);
        float topple = fall * fall;
        float presence = 1 - Mth.clamp((age - rolling - TOPPLE * 0.5f) / (TOPPLE * 0.5f), 0, 1);
        float rolled = (float) (ticks / GuardianSkills.MILL_LAP * Mth.TWO_PI * GuardianSkills.MILL_RING / STONE_R);
        for (int i = 0; i < 2; i++) {
            Vec3 centre = GuardianSkills.millstone(yaw, ticks, i);
            Vec3 out = new Vec3(centre.x, 0, centre.z).normalize();
            float lean = topple * Mth.HALF_PI;
            // its face looks out from the guardian; toppled, it lies on that face's far side
            Vec3 axle = out.scale(Mth.cos(lean)).add(UP.scale(Mth.sin(lean)));
            centre = centre.add(out.scale(0.45 * topple)).add(0, -(1 - rise) * 1.5 - topple * (STONE_R - STONE_THICK * 0.5) - (1 - presence) * 0.3, 0);
            float spin = (i == 0 ? 1 : -1) * rolled;
            Solids.lathe(pose, buffers, stone, centre.subtract(axle.scale(STONE_THICK / 2)), axle, MILLSTONE, 20, spin, 3, 1.2f, presence);
            // the iron fitting through its middle, turning with it
            Vec3 e1 = axle.cross(Math.abs(axle.y) < 0.95 ? UP : new Vec3(1, 0, 0)).normalize(), e2 = axle.cross(e1);
            Vec3 r1 = e1.scale(Mth.cos(spin)).add(e2.scale(Mth.sin(spin))), r2 = axle.cross(r1);
            Solids.box(pose, buffers, fitting, centre, r1.scale(0.09), r2.scale(0.09), axle.scale(STONE_THICK * 0.56), presence);
        }
    }

    // ================================================================ an anchor and its chain

    /** Cast iron, rough and dark: the stone skin's grain, without the lines of light that ring wrought metal. */
    private static Solids.Mat anchorIron(int c) {
        return new Solids.Mat(Solids.STONE, false, mix(c, 0x4A525C, 0.6f));
    }

    /** Which way an anchor standing at {@code ground} leans: a little, the same way for its chain as for its body. */
    private static Vec3 lean(Vec3 ground) {
        float h = Mth.sin((float) (ground.x * 12.9898 + ground.z * 78.233)) * 43758.547f;
        float ang = (h - Mth.floor(h)) * Mth.TWO_PI;
        return new Vec3(Mth.cos(ang) * 0.12, 1, Mth.sin(ang) * 0.12).normalize();
    }

    private static void anchor(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                               float yaw, Skins.Look look, float age, float life, float time, float partial, long seed, boolean self) {
        int c = p.color();
        Solids.Mat iron = anchorIron(c);
        float fly = Math.max(0.05f, p.duration() / 20f);
        Vec3 g = target(p).subtract(at);
        if (age < fly) {
            // swung up and flung: in the thrower's own sight it starts out ahead of them and above, it is that big
            Vec3 from = self ? view(camera, at, 2.4, 0.5, -0.9) : (e != null ? hand(e.getViewYRot(partial)) : origin.subtract(at).add(hand(yaw))).add(0, 0.6, 0);
            float k = age / fly;
            Vec3 land = g.add(0, ANCHOR_MID - BURY, 0);
            double arc = 1.4 + 0.12 * from.distanceTo(land);
            Vec3 centre = from.lerp(land, k).add(0, arc * 4 * k * (1 - k), 0);
            Vec3 dir = new Vec3(land.x - from.x, 0, land.z - from.z);
            dir = dir.lengthSqr() < 1.0e-6 ? Vec3.directionFromRotation(0, yaw) : dir.normalize();
            // turning over as it goes, so that it comes down crown first and upright
            float left = (1 - SkinFx.easeOut(k)) * 1.3f * Mth.PI;
            Vec3 axis = UP.scale(Mth.cos(left)).add(dir.scale(-Mth.sin(left)));
            Vec3 side = dir.cross(UP).normalize();
            anchorBody(pose, buffers, iron, centre.subtract(axis.scale(ANCHOR_MID)), axis, side, 1);
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.WATER), centre, centre.subtract(dir.scale(1.5)).add(0, 0.4, 0), 4, 0.9f,
                    kk -> 1 - kk, 0.35f, kk -> 1 - kk, look.light(c), -time * 0.2f, 0.5f);
            return;
        }
        float since = age - fly;
        float stand = p.size() / 20f;
        float sink = Mth.clamp((age - (fly + stand)) / SINK, 0, 1);
        float presence = 1 - sink * sink;
        // driven in a little further after it strikes, then into the ground at the end
        float drive = 0.35f * (1 - SkinFx.easeOut(Mth.clamp(since / 0.12f, 0, 1)));
        Vec3 axis = lean(target(p));
        Vec3 side = Vec3.directionFromRotation(0, yaw).cross(UP).normalize();
        Vec3 base = g.add(0, -BURY + drive - 2.2 * sink, 0);
        anchorBody(pose, buffers, iron, base, axis, side, presence);
        if (since < 0.55f) {
            // the sea it came out of, thrown up round it in a crown, falling back
            Solids.Mat water = Solids.crystal(Skins.Look.WATER, c);
            float leap = Mth.clamp(since / 0.08f, 0, 1) * Mth.clamp(1 - (since - 0.1f) / 0.45f, 0, 1);
            RandomSource rs = RandomSource.create(seed);
            for (int i = 0; i < 18; i++) {
                double ang = Mth.TWO_PI * i / 18 + rs.nextFloat() * 0.3;
                double dist = 0.7 + 0.4 * rs.nextFloat() + since * 2.2;
                Vec3 foot = g.add(Math.cos(ang) * dist, 0, Math.sin(ang) * dist);
                Vec3 out = new Vec3(Math.cos(ang) * 0.7, 1, Math.sin(ang) * 0.7).normalize();
                Solids.spike(pose, buffers, water, foot, foot.add(out.scale((0.7 + 0.7 * rs.nextFloat()) * leap)), 0.22f, 5, (float) ang, leap);
            }
        }
    }

    /**
     * A ship's anchor standing on {@code base} (the point of its crown) along {@code axis}, its arms out along {@code side}:
     * a shank with a ring at its head and a stock across under it, two arms curving up from the crown, a fluke on each.
     */
    private static void anchorBody(PoseStack pose, MultiBufferSource buffers, Solids.Mat iron, Vec3 base, Vec3 axis, Vec3 side, float presence) {
        if (presence <= 0.01f) return;
        Vec3 a = axis.normalize();
        Vec3 s = side.subtract(a.scale(side.dot(a))).normalize();
        Vec3 t = a.cross(s);
        float[] whole = {presence, presence};
        Solids.sweep(pose, buffers, iron, new Vec3[]{base.add(a.scale(0.1)), base.add(a.scale(2.28))}, new float[]{0.14f, 0.105f}, 10, 0, 0, 1, 1, whole);
        Solids.link(pose, buffers, iron, base.add(a.scale(RING_UP)), a, 0.44f, 0.4f, 0.09f, Mth.HALF_PI, presence);
        Vec3 stock = base.add(a.scale(2.06));
        Solids.sweep(pose, buffers, iron, new Vec3[]{stock.subtract(t.scale(0.85)), stock.add(t.scale(0.85))}, new float[]{0.075f, 0.075f}, 8, 0, 0, 1, 1, whole);
        Solids.ball(pose, buffers, iron, stock.subtract(t.scale(0.88)), 0.12f, 0, presence);
        Solids.ball(pose, buffers, iron, stock.add(t.scale(0.88)), 0.12f, 0, presence);
        Solids.ball(pose, buffers, iron, base.add(a.scale(0.15)), 0.21f, 0, presence);
        Solids.spike(pose, buffers, iron, base.add(a.scale(0.08)), base.subtract(a.scale(0.2)), 0.16f, 6, 0, presence);
        float[][] arm = {{0, 0.12f}, {0.32f, 0.05f}, {0.64f, 0.18f}, {0.86f, 0.46f}, {0.95f, 0.74f}};
        float[] rad = {0.16f, 0.145f, 0.13f, 0.113f, 0.088f};
        float[] al = {presence, presence, presence, presence, presence};
        for (int k = -1; k <= 1; k += 2) {
            Vec3[] path = new Vec3[arm.length];
            for (int i = 0; i < arm.length; i++) path[i] = base.add(s.scale(k * arm[i][0])).add(a.scale(arm[i][1]));
            Solids.sweep(pose, buffers, iron, path, rad, 8, 0, 0, 1, 1, al);
            Vec3 tip = path[arm.length - 1];
            Vec3 along = tip.subtract(path[arm.length - 2]).normalize();
            Solids.leaf(pose, buffers, iron, tip.subtract(along.scale(0.34)), along, t, 0.72f, 0.56f, 0.05f, presence);
        }
    }

    private static void mooring(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age, float life,
                                float time, float partial) {
        if (e == null) return;
        int c = p.color();
        Solids.Mat iron = iron(c);
        Vec3 ground = target(p);
        Vec3 ring = ground.add(0, -BURY, 0).add(lean(ground).scale(RING_UP - 0.24)).subtract(at);
        Vec3 b = new Vec3(0, e.getBbHeight() * 0.45, 0);
        double flat = Math.sqrt((ground.x - at.x) * (ground.x - at.x) + (ground.z - at.z) * (ground.z - at.z));
        // slack while it stands close (lying on the ground in the middle), drawn taut and trembling at the end of its reach,
        // and slack again as it lets go
        float slack = (float) Mth.clamp((GuardianSkills.MOOR_REACH + 0.3 - flat) / GuardianSkills.MOOR_REACH, 0, 1);
        float letGo = Mth.clamp((age - (life - 0.4f)) / 0.4f, 0, 1);
        float sag = 0.1f + 1.5f * Math.max(slack, letGo);
        Vec3 shake = ring.subtract(b).cross(UP);
        shake = shake.lengthSqr() < 1.0e-6 ? Vec3.ZERO : shake.normalize().scale(0.035 * (1 - slack) * Mth.sin(time * 2.3f));
        float reach = SkinFx.easeOut(Mth.clamp(age / 0.15f, 0, 1));
        double floor = ground.y - at.y + 0.08;
        int n = 20;
        Vec3[] pts = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            Vec3 pt = hang(ring, b, reach * i / (double) n, sag, shake);
            pts[i] = pt.y < floor ? new Vec3(pt.x, floor, pt.z) : pt;
        }
        float whole = 1 - letGo;
        SkillWorldFx.chain(pose, buffers, iron, pts, 0.26f, whole);
        // a collar of iron round its middle
        hoop(pose, buffers, iron, b, UP, e.getBbWidth() * 0.55f + 0.08f, 0.055f, Mth.clamp(age / 0.15f, 0, 1) * whole);
    }

    // ================================================================ helpers

    /** A hoop of {@code mat} round {@code centre}, square to {@code axis}, {@code radius} out and {@code thick} through. */
    private static void hoop(PoseStack pose, MultiBufferSource buffers, Solids.Mat mat, Vec3 centre, Vec3 axis, float radius, float thick, float presence) {
        if (presence <= 0.01f) return;
        Vec3 a = axis.normalize();
        Vec3 e1 = a.cross(Math.abs(a.y) < 0.95 ? UP : new Vec3(1, 0, 0)).normalize(), e2 = a.cross(e1);
        int n = 24;
        Vec3[] path = new Vec3[n + 1];
        float[] rad = new float[n + 1], al = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            double th = Mth.TWO_PI * i / n;
            path[i] = centre.add(e1.scale(Math.cos(th) * radius)).add(e2.scale(Math.sin(th) * radius));
            rad[i] = thick;
            al[i] = presence;
        }
        Solids.sweep(pose, buffers, mat, path, rad, 5, 0, 0, 1, 2, al);
    }

    private static float[] scaled(float[] outline, float k) {
        float[] out = new float[outline.length];
        for (int i = 0; i < outline.length; i++) out[i] = outline[i] * k;
        return out;
    }

    private GuardianFx() {}
}
