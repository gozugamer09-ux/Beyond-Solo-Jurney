package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.AssassinPath;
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
 * The assassin subclasses' things, made solid: a steel wire round a throat, a scorpion's tail of chitin breaking up out of
 * the ground, two war fans thrown spinning, leg irons and the chain between them (or an iron ball), and black glass
 * spikes out of every foe's own shadow (drawn by {@link SkillMatter}, over the dark pool drawn here). Drawn for
 * {@link SkillWorldFx} like {@link GuardianFx}: positions are relative to the pose's origin, which sits at {@code at}.
 */
final class AssassinPathFx {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Solids.Mat TOGGLE = new Solids.Mat(Solids.BARK, false, 0x3A2A20);
    private static final Solids.Mat STINGER = new Solids.Mat(Solids.METAL, false, 0x14140E);
    private static final Solids.Mat POOL = new Solids.Mat(Solids.CRYSTAL, false, 0x07040C);

    /** Seconds a wire takes to come away at the end, or to fall off when it slips. */
    static final float LET_GO = 0.25f;
    /** Seconds a tail holds in what it stung, and takes to go back into the ground. */
    private static final float STUNG = 0.15f, WITHDRAW = 0.45f;
    /** Seconds a spike out of a shadow stands before it sinks. */

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case GARROTE -> lasting + LET_GO + 0.05f;
            case STING -> lasting + STUNG + WITHDRAW;
            case TESSEN -> lasting + 0.05f;
            case SHACKLE -> p.size() < -0.5f ? 0.35f : Math.max(0.3f, lasting);
            case IMPALE -> strike(p) + lasting + 0.6f;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static Solids.Mat iron(int c) {
        return new Solids.Mat(Solids.METAL, false, mix(c, 0x5C5F68, 0.6f));
    }

    private static Solids.Mat castIron(int c) {
        return new Solids.Mat(Solids.STONE, false, mix(c, 0x3A3E44, 0.7f));
    }

    private static Solids.Mat chitin(int c) {
        return new Solids.Mat(Solids.METAL, false, mix(c, 0x2A1E10, 0.8f));
    }

    /** How high a creature's irons sit: about its ankles. */
    private static float ankle(Entity e) {
        return Math.min(0.25f, e.getBbHeight() * 0.15f);
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed) {
        int c = p.color();
        Vec3 t = target(p);
        switch (p.kind()) {
            case STING -> {
                // the ground breaks where it comes up
                SkillMatter.crater(level, t, 1.1f, 5, 3, seed);
                FxParticles.dust(level, t.x, t.y, t.z, 1.6f, 8, 0.35f);
                SkillShake.hit(t, 0.2f, 10, SkillShake.SLAM);
            }
            case SHACKLE -> {
                if (p.size() > -0.5f || e == null) break;
                // a blow on it jolts down the chain: sparks at the other end
                Entity other = GuardianFx.other(p);
                if (other != null) FxParticles.sparks(other.getX(), other.getY() + ankle(other), other.getZ(), 8, 0.25f, 0xFFE0B0, 0.06f);
            }
            case IMPALE -> {
                if (e == null) break;
                // the spike out of its shadow, when the blow lands: up through it if it is lifted on it, beside it if not
                int delay = Math.round(Math.abs(p.size()));
                int stand = p.duration() - 2;
                float h = e.getBbHeight(), w = e.getBbWidth();
                RandomSource r = RandomSource.create(seed);
                Vec3 foot = t;
                if (p.size() > 0) {
                    SkillMatter.spike(level, foot, (1.2f + 0.7f * h) / 0.85f, 0.3f + w * 0.15f, delay, stand, Skins.Look.SHADOW, seed);
                } else {
                    double a = r.nextDouble() * Mth.TWO_PI;
                    Vec3 beside = foot.add(Math.cos(a) * (w / 2 + 0.35), 0, Math.sin(a) * (w / 2 + 0.35));
                    SkillMatter.spike(level, beside, h * 0.9f / 0.85f + 0.3f, 0.34f + w * 0.1f, delay, stand, Skins.Look.SHADOW, seed);
                }
                int n = 3 + r.nextInt(2);
                for (int i = 0; i < n; i++) {
                    double a = Mth.TWO_PI * i / n + r.nextDouble() * 0.6;
                    double d = w / 2 + 0.45 + r.nextDouble() * 0.3;
                    SkillMatter.spike(level, foot.add(Math.cos(a) * d, 0, Math.sin(a) * d), 0.6f + 0.45f * r.nextFloat(), 0.2f + 0.08f * r.nextFloat(),
                            delay + 1 + r.nextInt(3), stand - 3, Skins.Look.SHADOW, r.nextLong());
                }
            }
            default -> {}
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed, float age) {
        int c = p.color();
        Vec3 t = target(p);
        switch (p.kind()) {
            case GARROTE -> {
                if (e == null || !GuardianFx.moment(age, p.duration() / 20f) || age > life(p) - LET_GO - 0.06f) break;
                // the last pull
                Vec3 neck = e.position().add(0, e.getBbHeight() * 0.77, 0);
                FxParticles.sparks(neck.x, neck.y, neck.z, 8, 0.2f, mix(c, 0xFFFFFF, 0.5f), 0.04f);
                FxParticles.drops(neck.x, neck.y, neck.z, 10, 0.18f, 0x8A0A14);
            }
            case STING -> {
                float strike = (AssassinPath.STING_RISE + AssassinPath.STING_STRIKE) / 20f;
                if (e != null && GuardianFx.moment(age, strike)) {
                    Vec3 mid = e.position().add(0, e.getBbHeight() * 0.55, 0);
                    FxParticles.drops(mid.x, mid.y, mid.z, 22, 0.3f, mix(c, 0x6AE020, 0.4f));
                    FxParticles.smoke(mid.x, mid.y, mid.z, 0.3, 4, mix(c, 0x2A4A10, 0.5f), 0.35f, 0.02f);
                    SkillShake.hit(mid, 0.25f, 9, SkillShake.BLAST);
                } else if (GuardianFx.moment(age, strike + STUNG)) {
                    FxParticles.dust(level, t.x, t.y, t.z, 1.2f, 6, 0.3f);
                } else if (age > 0.2f && age < strike + STUNG && Math.floorMod((int) (age * 20), 3) == 0 && e != null) {
                    // venom running off the stinger
                    Vec3 tip = stingerTip(p, e.position(), e.getBbHeight(), age);
                    FxParticles.drops(tip.x, tip.y, tip.z, 1, 0.02f, mix(c, 0x6AE020, 0.4f));
                }
            }
            case TESSEN -> {
                if (e == null) break;
                float k = Mth.clamp(age / Math.max(0.05f, p.duration() / 20f), 0, 1);
                Vec3 hand = e.position().add(0, 1.1, 0);
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 at = AssassinPath.fanAt(hand, t, side, k);
                    FxParticles.motes(at.x, at.y, at.z, 0.15, 1, mix(c, 0xFFFFFF, 0.3f), 0.01f);
                }
            }
            case IMPALE -> {
                float strike = strike(p);
                if (GuardianFx.moment(age, strike)) {
                    FxParticles.smoke(t.x, t.y + 0.3, t.z, 0.5, 6, 0x120A1C, 0.5f, 0.04f);
                    FxParticles.sparks(t.x, t.y + 0.4, t.z, 8, 0.3f, mix(c, 0xFFFFFF, 0.3f), 0.05f);
                    FxParticles.flash(t.x, t.y + 1, t.z, 1.2f, c);
                    SkillShake.hit(t, 0.2f, 10, SkillShake.BLAST);
                } else if (GuardianFx.moment(age, strike + p.duration() / 20f - 0.1f)) {
                    // it breaks up as it goes back into the dark
                    FxParticles.shards(t.x, t.y + 1, t.z, 14, 0.3f, 0x1A1024, 0.12f);
                } else if (age < strike && Math.floorMod((int) (age * 20), 2) == 0) {
                    FxParticles.wisps(t.x, t.y + 0.1, t.z, 0.4, 1, mix(c, 0x100818, 0.6f), 0.25f);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case GARROTE -> garrote(pose, buffers, camera, p, e, at, age, life, time, partial);
            case STING -> sting(pose, buffers, camera, p, e, at, age, time);
            case TESSEN -> fans(pose, buffers, camera, p, e, at, age, life, partial, self);
            case SHACKLE -> {
                if (p.size() < -0.5f) jolt(pose, buffers, camera, p, e, at, age, time, partial);
                else shackle(pose, buffers, p, e, at, age, life, time, partial);
            }
            case IMPALE -> pool(pose, buffers, p, at, seed, age, life);
            default -> {}
        }
    }

    // ================================================================ a garrote

    /** How hard the wire is pulled back now: at each bite, and hardest at the last pull. */
    private static float tug(float age, float hold) {
        float pulse = AssassinPath.GARROTE_PULSE / 20f;
        float t = age < pulse ? 0 : Math.max(0, 1 - (age % pulse) / 0.18f);
        if (age >= hold) t = Math.max(t, 1.7f * Math.max(0, 1 - (age - hold) / 0.3f));
        return t * t;
    }

    private static void garrote(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age,
                                float life, float time, float partial) {
        Entity blade = GuardianFx.other(p);
        if (e == null || blade == null) return;
        int c = p.color();
        float hold = p.duration() / 20f;
        boolean slipped = life < life(p) - 0.01f;
        float letGo = Mth.clamp((age - (life - LET_GO)) / LET_GO, 0, 1);
        if (!slipped && age < hold) letGo = 0;
        float tug = tug(age, hold) * (slipped ? 0 : 1);
        // the hands: low before the nightblade's eyes, or before their chest
        Vec3 left, right;
        if (GuardianFx.firstPerson(blade)) {
            left = GuardianFx.view(camera, at, 0.42 - 0.12 * tug, -0.22, 0.27);
            right = GuardianFx.view(camera, at, 0.42 - 0.12 * tug, 0.22, 0.27);
        } else {
            float byaw = blade instanceof LivingEntity l ? Mth.rotLerp(partial, l.yBodyRotO, l.yBodyRot) : blade.getViewYRot(partial);
            Vec3 f = Vec3.directionFromRotation(0, byaw), r = new Vec3(-f.z, 0, f.x);
            Vec3 chest = blade.getPosition(partial).subtract(at).add(0, blade.getBbHeight() * 0.62, 0).add(f.scale(0.32 - 0.16 * tug));
            left = chest.subtract(r.scale(0.22));
            right = chest.add(r.scale(0.22));
        }
        // round its throat, drawn tighter as it holds, and hardest at the end
        Vec3 neck = new Vec3(0, e.getBbHeight() * 0.77, 0);
        float k = Mth.clamp(age / hold, 0, 1);
        float radius = (e.getBbWidth() * 0.42f + 0.04f) * (1 - 0.22f * k - 0.25f * Math.min(1, tug));
        // coming away (the last pull done) or slipping off, the loop opens out and drops
        radius *= 1 + 1.8f * letGo;
        neck = neck.add(0, -0.6 * letGo * letGo, 0);
        Vec3 mid = left.add(right).scale(0.5);
        Vec3 d = new Vec3(mid.x - neck.x, 0, mid.z - neck.z);
        d = d.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : d.normalize();
        Vec3 side = new Vec3(-d.z, 0, d.x);
        int n = 18;
        Vec3[] path = new Vec3[n + 3];
        path[0] = left;
        for (int i = 0; i <= n; i++) {
            // round from the side nearest the right hand to the side nearest the left, crossing behind the neck
            double th = 0.25 + (Mth.TWO_PI - 0.5) * i / n;
            path[i + 1] = neck.add(d.scale(Math.cos(th) * radius)).add(side.scale(Math.sin(th) * radius));
        }
        path[n + 2] = right;
        float whole = 1 - letGo;
        float[] rad = new float[path.length], al = new float[path.length];
        for (int i = 0; i < path.length; i++) {
            rad[i] = 0.016f;
            al[i] = whole;
        }
        Solids.Mat wire = new Solids.Mat(Solids.METAL, false, mix(c, 0xD8DCE4, 0.8f));
        Solids.sweep(pose, buffers, wire, path, rad, 4, 0, 0, 1, 6, al);
        // a wooden toggle in each hand
        for (Vec3 hand : new Vec3[]{left, right}) {
            Vec3 along = neck.subtract(hand);
            Vec3 across = along.cross(UP);
            across = across.lengthSqr() < 1.0e-6 ? side : across.normalize();
            Solids.sweep(pose, buffers, TOGGLE, new Vec3[]{hand.subtract(across.scale(0.07)), hand.add(across.scale(0.07))}, new float[]{0.024f, 0.024f}, 6,
                    0, 0, 1, 2, new float[]{whole, whole});
        }
        float pulse = AssassinPath.GARROTE_PULSE / 20f;
        float since = age % pulse;
        if (!slipped && age > pulse && since < 0.15f && age < hold + 0.1f) {
            // a glint runs down the wire as it bites
            float g = since / 0.15f;
            Vec3 glint = left.lerp(path[n / 2 + 1], g);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), glint, 0.14f, mix(c, 0xFFFFFF, 0.5f), 0.8f * (1 - g), time * 4);
        }
    }

    // ================================================================ a scorpion's tail

    /** Where the stinger's root is and which way it points, {@code age} into a sting: [root, along]. */
    private static Vec3[] stinger(Vec3 base, Vec3 mid, float h, float age) {
        Vec3 d = new Vec3(mid.x - base.x, 0, mid.z - base.z);
        d = d.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : d.normalize();
        float strike = (AssassinPath.STING_RISE + AssassinPath.STING_STRIKE) / 20f, rise = AssassinPath.STING_RISE / 20f;
        // cocked over it and drawn back, then driven down into its middle
        Vec3 cocked = mid.add(0, h * 0.5 + 1.3, 0).subtract(d.scale(0.45));
        Vec3 struck = mid.subtract(d.scale(0.3)).add(0, 0.35, 0);
        float k = Mth.clamp((age - rise) / (strike - rise), 0, 1);
        Vec3 root = cocked.lerp(struck, k * k);
        Vec3 point = mid.subtract(root);
        Vec3 along = point.lengthSqr() < 1.0e-6 ? d : point.normalize();
        return new Vec3[]{root, along};
    }

    /** Where a stinger's point is, in the world, for the creature standing at {@code feet}. */
    private static Vec3 stingerTip(SkillFxPayload p, Vec3 feet, float h, float age) {
        Vec3[] s = stinger(target(p), feet.add(0, h * 0.55, 0), h, age);
        return s[0].add(s[1].scale(0.7));
    }

    /** A point {@code t} along a cubic curve. */
    private static Vec3 bezier(Vec3 a, Vec3 b, Vec3 c, Vec3 d, double t) {
        double u = 1 - t;
        return a.scale(u * u * u).add(b.scale(3 * u * u * t)).add(c.scale(3 * u * t * t)).add(d.scale(t * t * t));
    }

    private static void sting(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age, float time) {
        int c = p.color();
        float h = e != null ? e.getBbHeight() : p.size();
        Vec3 base = target(p).subtract(at);
        Vec3 mid = new Vec3(0, h * 0.55, 0);
        float rise = AssassinPath.STING_RISE / 20f, strike = (AssassinPath.STING_RISE + AssassinPath.STING_STRIKE) / 20f;
        // up out of the ground, and back down into it when it has stung
        float up = SkinFx.easeOut(Mth.clamp(age / rise, 0, 1));
        float down = Mth.clamp((age - strike - STUNG) / WITHDRAW, 0, 1);
        double sunk = (h + 3.5) * ((1 - up) + down * down);
        Vec3[] s = stinger(base, mid, h, Math.min(age, strike));
        Vec3 d = new Vec3(mid.x - base.x, 0, mid.z - base.z).normalize();
        Vec3 drop = new Vec3(0, -sunk, 0);
        Vec3 p0 = base.add(0, -1.2, 0).add(drop), p1 = base.add(0, 1.4 + h * 0.3, 0).add(drop);
        Vec3 p2 = base.add(d.scale(0.25)).add(0, h + 2.3, 0).add(drop), p3 = s[0].add(drop);
        Solids.Mat shell = chitin(c);
        int n = 10;
        for (int i = 0; i < n; i++) {
            Vec3 a = bezier(p0, p1, p2, p3, i / (double) n), b = bezier(p0, p1, p2, p3, (i + 1) / (double) n);
            Vec3 axis = b.subtract(a);
            float len = (float) axis.length() * 1.06f;
            if (len < 1.0e-3) continue;
            // a segment of the tail: a plate of chitin swelling out and closing in, each a little smaller than the last
            float r = 0.3f - 0.16f * i / (n - 1f);
            Solids.lathe(pose, buffers, shell, a, axis, new float[]{r * 0.7f, 0, r, len * 0.3f, r * 0.92f, len * 0.8f, r * 0.68f, len}, 10, i * 0.4f, 1, 2,
                    1);
        }
        // the bulb, the hooked stinger out of it, its point wet with venom
        Vec3 root = p3, along = s[1];
        Solids.ball(pose, buffers, shell, root.add(along.scale(0.08)), 0.17f, 0, 1);
        Vec3 hook = along.add(0, 0.25, 0).normalize();
        Solids.spike(pose, buffers, STINGER, root.add(along.scale(0.18)), root.add(hook.scale(0.45)).add(along.scale(0.27)), 0.13f, 5, 0, 1);
        Vec3 tip = root.add(hook.scale(0.45)).add(along.scale(0.27));
        float pulse = 0.7f + 0.3f * Mth.sin(time * 0.4f);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), tip, 0.16f * pulse, mix(c, 0xC8FF60, 0.4f), 0.75f * (1 - down), time * 3);
    }

    // ================================================================ twin fans

    private static void fans(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age,
                             float life, float partial, boolean self) {
        if (e == null) return;
        int c = p.color();
        float fly = Math.max(0.05f, p.duration() / 20f);
        float k = Mth.clamp(age / fly, 0, 1);
        Vec3 point = target(p);
        Solids.Mat leaf = new Solids.Mat(Solids.CLOTH, false, mix(c, 0xF2EBDD, 0.35f));
        Solids.Mat rib = new Solids.Mat(Solids.METAL, false, mix(c, 0x3A3C46, 0.7f));
        float presence = Mth.clamp(age / 0.05f, 0, 1) * Mth.clamp((life - age) / 0.1f, 0, 1);
        for (int side = -1; side <= 1; side += 2) {
            // thrown from (and caught in) the hand on its own side; in the dancer's own sight, low at the edge of it
            Vec3 hand = self ? GuardianFx.view(camera, at, 0.6, side * 0.32, 0.28).add(at) : e.getPosition(partial).add(0, 1.1, 0);
            Vec3 pos = AssassinPath.fanAt(hand, point, side, k).subtract(at);
            // spinning flat as it flies, tipped a little towards the outside of its curve
            Vec3 tipped = UP.add(new Vec3(pos.x - (point.x - at.x), 0, pos.z - (point.z - at.z)).normalize().scale(0.15 * side)).normalize();
            fan(pose, buffers, leaf, rib, pos, tipped, age * 28 * side, presence);
        }
    }

    /**
     * A steel war fan opened into a half disc round its pivot {@code at}, square to {@code normal}, turned {@code spin}:
     * a folded leaf from partway out to its rim, steel ribs over it from the pivot, the two outer guards heavier.
     */
    private static void fan(PoseStack pose, MultiBufferSource buffers, Solids.Mat leaf, Solids.Mat rib, Vec3 at, Vec3 normal, float spin, float presence) {
        if (presence <= 0.01f) return;
        Vec3 nn = normal.normalize();
        Vec3 e1 = nn.cross(Math.abs(nn.y) < 0.95 ? UP : new Vec3(1, 0, 0)).normalize(), e2 = nn.cross(e1);
        int n = 10;
        float reach = 0.5f, from = 0.17f;
        Vec3[] dir = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            double a = spin + Math.PI * i / n;
            dir[i] = e1.scale(Math.cos(a)).add(e2.scale(Math.sin(a)));
        }
        Solids.Mesh mesh = new Solids.Mesh(pose, buffers, leaf, presence);
        for (int i = 0; i < n; i++) {
            // folded: each pleat up or down a little at its rim
            Vec3 o0 = nn.scale((i & 1) == 0 ? 0.025 : -0.025), o1 = nn.scale((i & 1) == 0 ? -0.025 : 0.025);
            Vec3 a0 = at.add(dir[i].scale(from)), a1 = at.add(dir[i + 1].scale(from));
            Vec3 b0 = at.add(dir[i].scale(reach)).add(o0), b1 = at.add(dir[i + 1].scale(reach)).add(o1);
            float u0 = i / (float) n, u1 = (i + 1) / (float) n;
            float[] uv = {u0, 0, u0, 1, u1, 1, u1, 0};
            mesh.quad(a0, b0, b1, a1, uv, nn, null);
            mesh.quad(a0, b0, b1, a1, uv, nn.scale(-1), null);
        }
        for (int i = 0; i <= n; i++) {
            boolean guard = i == 0 || i == n;
            float len = reach * (guard ? 1.04f : 0.97f);
            Vec3 across = nn.cross(dir[i]);
            Solids.box(pose, buffers, rib, at.add(dir[i].scale(len / 2)), dir[i].scale(len / 2), nn.scale(guard ? 0.018 : 0.009),
                    across.scale(guard ? 0.022 : 0.011), presence);
        }
        Solids.ball(pose, buffers, rib, at, 0.035f, spin, presence);
    }

    // ================================================================ a chain gang

    private static void shackle(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age, float life,
                                float time, float partial) {
        if (e == null || !e.isAlive()) return;
        int c = p.color();
        Solids.Mat iron = iron(c);
        // snapped shut, and gone at the end
        float whole = Mth.clamp(age / 0.15f, 0, 1) * Mth.clamp((life - age) / 0.2f, 0, 1);
        Vec3 a = new Vec3(0, ankle(e), 0);
        GuardianFx.hoop(pose, buffers, iron, a, UP, e.getBbWidth() * 0.5f + 0.06f, 0.04f, whole);
        Vec3 b;
        double slack, floorB;
        if (p.size() > 1.5f) {
            // an iron ball lying on the ground
            Vec3 ball = target(p).subtract(at).add(0, 0.3, 0);
            Solids.ball(pose, buffers, castIron(c), ball, 0.32f, 0, whole);
            b = ball.add(0, 0.18, 0);
            slack = 3;
            floorB = ball.y - 0.3;
        } else {
            Entity other = GuardianFx.other(p);
            if (other == null || !other.isAlive()) return;
            Vec3 feet = other.getPosition(partial).subtract(at);
            b = feet.add(0, ankle(other), 0);
            GuardianFx.hoop(pose, buffers, iron, b, UP, other.getBbWidth() * 0.5f + 0.06f, 0.04f, whole);
            slack = 4;
            floorB = feet.y;
        }
        double flat = Math.sqrt((b.x - a.x) * (b.x - a.x) + (b.z - a.z) * (b.z - a.z));
        // lying slack on the ground between them when they are close, drawn taut and trembling at the end of it
        float loose = (float) Mth.clamp((slack + 0.3 - flat) / slack, 0, 1);
        float sag = 0.1f + 1.4f * loose;
        Vec3 shake = b.subtract(a).cross(UP);
        shake = shake.lengthSqr() < 1.0e-6 ? Vec3.ZERO : shake.normalize().scale(0.03 * (1 - loose) * Mth.sin(time * 2.1f));
        float reach = SkinFx.easeOut(Mth.clamp(age / 0.15f, 0, 1));
        int n = 22;
        Vec3[] pts = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            double k = reach * i / (double) n;
            Vec3 pt = GuardianFx.hang(a, b, k, sag, shake);
            double floor = Mth.lerp(k, 0, floorB) + 0.05;
            pts[i] = pt.y < floor ? new Vec3(pt.x, floor, pt.z) : pt;
        }
        SkillWorldFx.chain(pose, buffers, iron, pts, 0.15f, whole);
    }

    private static void jolt(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age, float time,
                             float partial) {
        Entity other = GuardianFx.other(p);
        if (e == null || other == null) return;
        Vec3 a = new Vec3(0, ankle(e), 0);
        Vec3 b = other.getPosition(partial).subtract(at).add(0, ankle(other), 0);
        double flat = Math.sqrt((b.x - a.x) * (b.x - a.x) + (b.z - a.z) * (b.z - a.z));
        float sag = 0.1f + 1.4f * (float) Mth.clamp((4.3 - flat) / 4, 0, 1);
        float k = Mth.clamp(age / 0.3f, 0, 1);
        Vec3 glint = GuardianFx.hang(a, b, k, sag, Vec3.ZERO);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), glint.add(0, 0.05, 0), 0.35f, mix(p.color(), 0xFFE8B0, 0.6f),
                1 - k * k, time * 6);
    }

    // ================================================================ a shadow turned on its owner

    /** The creature's own shadow under it, darkening and spreading before the spike comes up out of it, and drawn back after. */
    /** Seconds till a shadow spike strikes up. */
    private static float strike(SkillFxPayload p) {
        return Math.abs(p.size()) / 20f;
    }

    private static void pool(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, long seed, float age, float life) {
        float strike = strike(p);
        float grow = SkinFx.easeOut(Mth.clamp(age / Math.max(0.1f, strike), 0, 1));
        float shrink = Mth.clamp((age - (life - 0.5f)) / 0.5f, 0, 1);
        float size = grow * (1 - shrink);
        if (size <= 0.01f) return;
        Vec3 g = target(p).subtract(at).add(0, 0.03, 0);
        RandomSource r = RandomSource.create(seed);
        // a blot of black glass, not a ring: a few plates laid over each other
        for (int i = 0; i < 4; i++) {
            double a = r.nextDouble() * Mth.TWO_PI, d = i == 0 ? 0 : 0.25 + r.nextDouble() * 0.3;
            float rad = (i == 0 ? 0.85f : 0.45f + 0.25f * r.nextFloat()) * size;
            Solids.plate(pose, buffers, POOL, g.add(Math.cos(a) * d * size, 0.004 * i, Math.sin(a) * d * size), UP, rad, 0.02f, r.nextFloat() * 6, 1);
        }
    }

    private AssassinPathFx() {}
}
