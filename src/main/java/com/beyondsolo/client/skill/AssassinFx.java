package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The assassin's things, made solid: a dagger run through a body and out the far side, iron caltrops strewn over the
 * ground, three cuts across a foe, a smoke bomb's cloud, and razor wire from the hand to a loop round each foe. Drawn
 * for {@link SkillWorldFx} like {@link MartialFx}: positions are relative to the pose's origin, which sits at {@code at}.
 */
final class AssassinFx {
    /** The creature each wire was thrown round, by effect: the wire follows it. */
    private static final Map<SkillFxPayload, Integer> WIRED = new WeakHashMap<>();
    /** Where each caltrop came to rest, by effect: x, y, z for each. */
    private static final Map<SkillFxPayload, float[]> STREWN = new WeakHashMap<>();
    static final int CALTROPS = 18;

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case STAB -> 0.55f;
            case CALTROPS -> lasting + 0.3f;
            case CUTS -> 2 * lasting + 0.5f;
            case SMOKE -> lasting + 0.6f;
            case WEB -> lasting + 0.45f;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    /** What goes off the moment it arrives: sparks and smoke (particles), and which creature a wire went round. */
    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin) {
        Vec3 t = target(p);
        int c = p.color();
        switch (p.kind()) {
            case STAB -> {
                FxParticles.sparks(t.x, t.y, t.z, p.duration() == 1 ? 14 : 8, 0.35f, mix(c, 0xFFE0B0, 0.4f), 0.05f);
                SkillShake.hit(t, p.duration() == 1 ? 0.25f : 0.15f, 10, SkillShake.SWEEP);
            }
            case SMOKE -> {
                FxParticles.smokeRing(t.x, t.y + 0.2, t.z, 14, mix(c, 0x50545C, 0.5f), 0.7f, 0.3f);
                SkillShake.hit(t, 0.15f, 10, SkillShake.BLAST);
            }
            case WEB -> {
                LivingEntity best = null;
                double near = 1.5 * 1.5;
                for (LivingEntity x : level.getEntitiesOfClass(LivingEntity.class, new AABB(t, t).inflate(2.5), x -> x != e && x.isAlive())) {
                    double d = x.getBoundingBox().getCenter().distanceToSqr(t);
                    if (d < near) {
                        near = d;
                        best = x;
                    }
                }
                if (best != null) WIRED.put(p, best.getId());
            }
            default -> {}
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, Vec3 origin, float age) {
        Vec3 t = target(p);
        int c = p.color();
        switch (p.kind()) {
            case CUTS -> {
                for (int i = 0; i < 3; i++) {
                    if (moment(age, i * p.duration() / 20f + 0.05f)) FxParticles.sparks(t.x, t.y, t.z, 5, 0.3f, mix(c, 0x6A0A14, 0.5f), 0.06f);
                }
            }
            case CALTROPS -> {
                if (moment(age, 0.3f)) FxParticles.dust(level, t.x, t.y + 0.05, t.z, p.size(), 6, 0.25f);
            }
            case WEB -> {
                if (moment(age, p.duration() / 20f)) FxParticles.sparks(t.x, t.y, t.z, 8, 0.35f, 0xF4F8FF, 0.04f);
            }
            default -> {}
        }
    }

    private static boolean moment(float age, float at) {
        return age >= at && age < at + 0.051f;
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case STAB -> stab(pose, buffers, camera, p, at, origin, look, age, life, seed);
            case CALTROPS -> caltrops(pose, buffers, camera, p, at, origin, yaw, age, life, time, seed);
            case CUTS -> cuts(pose, buffers, camera, p, at, origin, look, age, seed);
            case SMOKE -> smoke(pose, buffers, camera, p, at, age, life, time, seed);
            case WEB -> web(pose, buffers, camera, p, e, at, look, age, life, time, partial, self);
            default -> {}
        }
    }

    // ================================================================ a dagger through the body

    private static void stab(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, Skins.Look look,
                             float age, float life, long seed) {
        int c = p.color();
        boolean behind = p.duration() == 1;
        Vec3 mid = target(p).subtract(at);
        Vec3 run = target(p).subtract(origin.add(0, 1.2, 0));
        Vec3 dir = new Vec3(run.x, run.y * 0.3, run.z);
        if (dir.lengthSqr() < 1.0e-4) return;
        dir = dir.normalize();
        float half = Math.max(0.3f, p.size() / 2);
        // driven in, held, drawn out again
        float in = SkinFx.easeOut(Mth.clamp(age / 0.07f, 0, 1));
        float out = Mth.clamp((age - 0.3f) / 0.12f, 0, 1);
        float reach = in * (1 - out * out);
        float len = 2 * half + 0.75f;
        // the point comes out the far side; the hilt stays at the near one
        Vec3 tip = mid.add(dir.scale(half + 0.4f - (1 - reach) * (len * 0.85f)));
        Vec3 across = new Vec3(-dir.z, 0, dir.x);
        float a = Mth.clamp((life - age) / 0.1f, 0, 1);
        Solids.sword(pose, buffers, Solids.blade(look, c), Solids.metal(c), tip, dir.scale(-1), across, len, 0.11f, a * Math.min(1, reach * 3));
        Vec3 exit = mid.add(dir.scale(half + 0.05f));
        float since = age - 0.07f;
        if (since >= 0 && since < 0.2f) {
            float k = 1 - since / 0.2f;
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), exit, (behind ? 0.6f : 0.35f) * (0.6f + k), 0xFFFFFF, k, seed % 90);
            if (behind) Skins.spikes(pose, buffers, camera, exit, seed, 9, 1.1f, 0.12f, look.light(c), k);
        }
        // from behind, what it cut through bursts out ahead of the point
        if (behind && since >= 0) {
            Solids.burst(pose, buffers, Solids.crystal(look, c), exit, dir, seed, 7, 0.9f, since, life - 0.07f);
        }
    }

    // ================================================================ caltrops

    private static void caltrops(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw,
                                 float age, float life, float time, long seed) {
        float[] rest = STREWN.computeIfAbsent(p, k -> strew(p, seed));
        Vec3 facing = Vec3.directionFromRotation(0, yaw);
        Vec3 hand = origin.add(-facing.z * 0.35, 1.2, facing.x * 0.35).subtract(at);
        Solids.Mat iron = Solids.metal(mix(p.color(), 0x4A4E56, 0.35f));
        float fade = Mth.clamp((life - age) / 0.4f, 0, 1);
        RandomSource r = RandomSource.create(seed);
        for (int i = 0; i < CALTROPS; i++) {
            Vec3 ground = new Vec3(rest[i * 3], rest[i * 3 + 1], rest[i * 3 + 2]).subtract(at);
            float turn = r.nextFloat() * Mth.TWO_PI;
            float tumble = (r.nextFloat() - 0.5f) * 20;
            float fly = 0.3f + 0.012f * i;
            Vec3 pos;
            float spin;
            if (age < fly) {
                // tossed out of the hand in a low arc, tumbling
                float k = age / fly;
                pos = hand.lerp(ground, k).add(0, 1.3 * k * (1 - k) + 0.12, 0);
                spin = tumble * age;
            } else {
                // a little hop where it lands, then still on its three lower points
                float b = Mth.clamp((age - fly) / 0.14f, 0, 1);
                pos = ground.add(0, 0.08 + 0.18 * b * (1 - b), 0);
                spin = tumble * fly;
            }
            caltrop(pose, buffers, iron, pos, turn, age < fly ? spin : 0, fade);
        }
        // now and then one catches the light
        int glint = (int) (time / 7) % CALTROPS;
        if (age > 0.45f) {
            float g = Mth.sin(Mth.PI * ((time / 7) % 1f));
            Vec3 at2 = new Vec3(rest[glint * 3], rest[glint * 3 + 1], rest[glint * 3 + 2]).subtract(at).add(0, 0.3, 0);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), at2, 0.12f, 0xFFFFFF, g * 0.6f * fade, time * 9);
        }
    }

    /** A caltrop: four iron points out of one middle, one always standing up however it falls. */
    private static void caltrop(PoseStack pose, MultiBufferSource buffers, Solids.Mat mat, Vec3 centre, float turn, float tumble, float presence) {
        float len = 0.23f;
        Vec3[] points = {
                new Vec3(0, 1, 0),
                new Vec3(0.943, -0.333, 0),
                new Vec3(-0.471, -0.333, 0.816),
                new Vec3(-0.471, -0.333, -0.816)
        };
        for (Vec3 v : points) {
            Vec3 d = v.xRot(tumble).yRot(turn);
            Solids.spike(pose, buffers, mat, centre, centre.add(d.scale(len)), 0.07f, 4, turn, presence);
        }
    }

    /** Where each caltrop of an effect comes to rest: scattered round the middle, on whatever ground is there. */
    private static float[] strew(SkillFxPayload p, long seed) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 centre = target(p);
        RandomSource r = RandomSource.create(seed * 17 + 3);
        float[] out = new float[CALTROPS * 3];
        for (int i = 0; i < CALTROPS; i++) {
            double ang = Mth.TWO_PI * (i + r.nextFloat() * 0.7) / CALTROPS;
            double d = p.size() * (0.25 + 0.75 * Math.sqrt(r.nextFloat()));
            double x = centre.x + Math.cos(ang) * d, z = centre.z + Math.sin(ang) * d;
            double y = centre.y;
            if (mc.level != null) {
                var hit = mc.level.clip(new ClipContext(new Vec3(x, centre.y + 1.2, z), new Vec3(x, centre.y - 2.5, z), ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, CollisionContext.empty()));
                if (hit.getType() != HitResult.Type.MISS) y = hit.getLocation().y;
            }
            out[i * 3] = (float) x;
            out[i * 3 + 1] = (float) y;
            out[i * 3 + 2] = (float) z;
        }
        return out;
    }

    // ================================================================ three cuts

    private static void cuts(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, Skins.Look look,
                             float age, long seed) {
        int c = p.color();
        Vec3 mid = target(p).subtract(at);
        Vec3 run = target(p).subtract(origin);
        float yaw = (float) (Mth.atan2(-run.x, run.z) * Mth.RAD_TO_DEG);
        float gap = p.duration() / 20f;
        float r = 0.9f + 0.35f * p.size();
        // down to the right, down to the left, then straight across
        float[] rolls = {38, -38, 4};
        for (int i = 0; i < 3; i++) {
            float since = age - i * gap;
            if (since < 0) continue;
            float sweep = SkinFx.easeOut(Mth.clamp(since / 0.07f, 0, 1));
            float steel = Mth.clamp(1 - (since - 0.1f) / 0.12f, 0, 1);
            float wound = Mth.clamp(1 - (since - 0.08f) / 0.35f, 0, 1);
            if (steel <= 0 && wound <= 0) continue;
            pose.pushPose();
            pose.translate(mid.x, mid.y, mid.z);
            pose.mulPose(Axis.YP.rotationDegrees(-yaw));
            pose.mulPose(Axis.ZP.rotationDegrees(rolls[i]));
            // the turn of the cut sits towards the cutter and its middle crosses the front of the body, so the whole edge
            // is seen going through instead of vanishing inside a big creature
            pose.translate(0, 0, -r - 0.45f * p.size());
            float from = -58, to = Mth.lerp(sweep, -58, 58);
            if (steel > 0) {
                Solids.crescent(pose, buffers, Solids.blade(look, c), r, 0.22f, 0.045f, from, to, kk -> steel * Math.min(1, kk * 4));
            }
            // the line of the wound hangs a moment where the edge went through
            Skins.crescent(pose, buffers, ModRenderTypes.energy(Skins.BLADE), r - 0.02f, 0.07f, from, to, mix(c, 0xFF2030, 0.5f), wound * 0.9f, 0.3f, 0, 1);
            pose.popPose();
        }
    }

    // ================================================================ smoke

    private static void smoke(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, float age, float life,
                              float time, long seed) {
        int c = p.color();
        Vec3 centre = target(p).subtract(at);
        float radius = p.size();
        // the bomb: a dark ball out of the hand, shattering on the ground
        if (age < 0.6f) {
            Solids.burst(pose, buffers, new Solids.Mat(Solids.METAL, false, 0x34302C), centre.add(0, 0.15, 0), new Vec3(0, 0.6, 0), seed, 8, 0.7f, age,
                    0.6f);
        }
        float thin = Mth.clamp((life - age) / 1.2f, 0, 1);
        Vec3 eye = camera.getPosition().subtract(at);
        RandomSource r = RandomSource.create(seed * 13 + 5);
        int n = 34;
        for (int i = 0; i < n; i++) {
            // the first few stay thick in the middle, round whoever threw it
            boolean core = i < 8;
            double ang = r.nextDouble() * Mth.TWO_PI;
            double d = Math.sqrt(r.nextDouble()) * radius * (core ? 0.3 : 0.85);
            double h = (core ? 0.5 : 0.3) + r.nextDouble() * (core ? 1.6 : 2.4);
            float delay = r.nextFloat() * 0.18f;
            float size = (core ? 1.4f : 1.0f) + r.nextFloat() * 0.9f;
            float drift = r.nextFloat() * 360;
            int tint = mix(mix(c, 0x6E727A, 0.5f), 0xC8CCD2, r.nextFloat() * 0.45f);
            float k = SkinFx.easeOut(Mth.clamp((age - delay) / 0.55f, 0, 1));
            if (k <= 0) continue;
            // rolling out from the middle as it bursts, then hanging, swelling a little and drifting up
            Vec3 at2 = centre.add(Math.cos(ang) * d * k, h * (0.4 + 0.6 * k) + age * 0.05, Math.sin(ang) * d * k);
            float half = size * (0.45f + 0.55f * k) * (1 + age * 0.03f);
            float a = 0.8f * k * thin;
            // whoever stands in it still sees: the puffs right at the eyes thin out
            double near = at2.distanceTo(eye);
            a *= (float) Mth.clamp((near - 0.5) / 1.4, 0.12, 1);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.softTexture(Skins.SMOKE), at2, half, tint, a, drift + time * 0.6f);
        }
    }

    // ================================================================ razor wire

    private static void web(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at,
                            Skins.Look look, float age, float life, float time, float partial, boolean self) {
        Minecraft mc = Minecraft.getInstance();
        int c = p.color();
        Vec3 hand;
        if (self) {
            Vector3f lv = camera.getLookVector(), left = camera.getLeftVector(), up = camera.getUpVector();
            hand = camera.getPosition().subtract(at).add(lv.x() * 0.5 - left.x() * 0.25 - up.x() * 0.3, lv.y() * 0.5 - left.y() * 0.25 - up.y() * 0.3,
                    lv.z() * 0.5 - left.z() * 0.25 - up.z() * 0.3);
        } else {
            Vec3 f = Vec3.directionFromRotation(0, e != null ? e.getViewYRot(partial) : 0);
            hand = new Vec3(-f.z * 0.36, 1.2, f.x * 0.36);
        }
        Vec3 end = target(p).subtract(at);
        float girth = Math.max(0.3f, p.size() / 2 + 0.08f);
        Integer wired = WIRED.get(p);
        if (wired != null && mc.level != null) {
            Entity w = mc.level.getEntity(wired);
            if (w != null && w.isAlive()) end = w.getPosition(partial).add(0, w.getBbHeight() * 0.5, 0).subtract(at);
        }
        float snapAt = p.duration() / 20f;
        float throwK = SkinFx.easeOut(Mth.clamp(age / 0.16f, 0, 1));
        float taut = Mth.clamp((age - snapAt) / 0.05f, 0, 1);
        float gone = Mth.clamp((age - snapAt - 0.12f) / 0.3f, 0, 1);
        float presence = 1 - gone;
        if (presence <= 0.01f) return;
        Vec3 head = hand.lerp(end, throwK);
        // slack while it hangs, a straight line once pulled; after, it drops away. From the eyes the hand is half a
        // block off: there it hangs less and is finer at the hand, or it seems to sag along the floor in thick bands
        float sag = (float) head.distanceTo(hand) * (0.12f * (1 - taut) + 0.25f * gone) * (self ? 0.35f : 1);
        int n = 10;
        Vec3[] path = new Vec3[n + 1];
        float[] rad = new float[n + 1], al = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n;
            path[i] = hand.lerp(head, k).add(0, -sag * 4 * k * (1 - k), 0);
            rad[i] = self ? 0.006f + 0.008f * k : 0.014f;
            al[i] = presence;
        }
        Solids.Mat steel = Solids.metal(mix(c, 0xE8EEF8, 0.3f));
        Solids.sweep(pose, buffers, steel, path, rad, 4, 0, 0, 1, 2, al);
        // a fine line of light along it, so it reads from afar (from the eyes it starts a little way out)
        Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), hand, head, 4, 0.05f, Skins.FLAT, 0.35f * presence * (0.4f + 0.6f * taut),
                kk -> self ? Mth.clamp(kk * 4, 0, 1) : 1, look.light(c), 0, 0);
        if (throwK < 1) return;
        // the loop round its middle, drawn in as it is pulled
        float loop = girth * (1 - 0.15f * taut);
        int m = 16;
        Vec3[] ring = new Vec3[m + 1];
        float[] rr = new float[m + 1], ra = new float[m + 1];
        for (int i = 0; i <= m; i++) {
            double th = Mth.TWO_PI * i / m;
            ring[i] = end.add(Math.cos(th) * loop, Math.sin(th * 3 + time * 0.2) * 0.03, Math.sin(th) * loop);
            rr[i] = 0.016f;
            ra[i] = presence;
        }
        Solids.sweep(pose, buffers, steel, ring, rr, 4, 0, 0, 1, 2, ra);
        // the moment it is pulled tight a glint runs out along it to the foe
        float run = (age - snapAt) / 0.1f;
        if (run >= 0 && run <= 1) {
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), hand.lerp(end, run), 0.25f, 0xFFFFFF, 1 - run * 0.5f, time * 20);
        }
    }

    private AssassinFx() {}
}
