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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * A fighter's things, made solid: knives turning over in the air, a grappling hook biting in at the end of its chain,
 * an edge held across for a parry and the clash when a blow meets it, an axe spinning out and back to the hand,
 * fetters snapping off a body, a point of rock under a diving fighter, armour bursting into shards, and a headsman's
 * frame whose blade drops. Drawn for {@link SkillWorldFx}: positions are relative to the pose's origin, which sits at
 * {@code at} in the world, as there.
 */
final class MartialFx {
    /** The creature a grappling hook flew at, by effect: its chain follows it. */
    private static final Map<SkillFxPayload, Integer> HOOKED = new WeakHashMap<>();

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case KNIFE -> flight(p) + 0.25f;
            case GRAPPLE, PLUNGE -> Math.max(0.3f, lasting);
            case PARRY -> p.duration() > 0 ? lasting : 0.45f;
            case AXE -> 2 * flight(p) + 0.1f;
            case BREAK -> 0.9f;
            case SHARDS -> 0.75f;
            case GUILLOTINE -> flight(p) + 0.7f;
            default -> 1;
        };
    }

    /** Seconds a thrown knife or axe takes to its mark, and the headsman's blade to fall. */
    private static float flight(SkillFxPayload p) {
        return Math.max(0.05f, p.duration() / 20f);
    }

    /** Seconds the hook flies before it bites: as the server works it out, from the thrower's eye to the mark. */
    private static float hookFlight(SkillFxPayload p, Vec3 origin) {
        double dist = origin.add(0, 1.62, 0).distanceTo(target(p));
        return Mth.clamp((int) Math.ceil(dist / 8), 2, 4) / 20f;
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static boolean moment(float age, float at) {
        return age >= at && age < at + 0.051f;
    }

    /** What goes off the moment it arrives: sparks and dust (particles), and which creature a hook flew at. */
    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin) {
        Vec3 t = target(p);
        int c = p.color();
        switch (p.kind()) {
            case GRAPPLE -> {
                LivingEntity best = null;
                double near = 1.2 * 1.2;
                for (LivingEntity x : level.getEntitiesOfClass(LivingEntity.class, new AABB(t, t).inflate(2), x -> x != e && x.isAlive())) {
                    double d = x.getBoundingBox().getCenter().distanceToSqr(t);
                    if (d < near) {
                        near = d;
                        best = x;
                    }
                }
                if (best != null) HOOKED.put(p, best.getId());
            }
            case PARRY -> {
                if (p.duration() > 0) break;
                // steel on steel: sparks thrown off the edge
                FxParticles.sparks(t.x, t.y, t.z, 22, 0.55f, mix(c, 0xFFD27A, 0.4f), 0.04f);
                FxParticles.flash(t.x, t.y, t.z, 1.1f, c);
            }
            case BREAK -> {
                FxParticles.smokeRing(origin.x, origin.y, origin.z, 16, FxParticles.groundColor(level, origin.x, origin.y, origin.z), 0.5f, 0.35f);
                FxParticles.sparks(origin.x, origin.y + 1, origin.z, 14, 0.45f, c, 0.04f);
                SkillShake.hit(origin, 0.25f, 14, SkillShake.BLAST);
            }
            case SHARDS -> {
                boolean metal = p.duration() == 1;
                FxParticles.sparks(t.x, t.y, t.z, metal ? 12 : 6, 0.4f, metal ? 0xFFC070 : c, 0.05f);
                FxParticles.flash(t.x, t.y, t.z, 0.45f + p.size() * 0.25f, c);
            }
            default -> {}
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, Vec3 origin, float age) {
        Vec3 t = target(p);
        int c = p.color();
        switch (p.kind()) {
            case KNIFE -> {
                if (moment(age, flight(p))) FxParticles.sparksAlong(t.x, t.y, t.z, origin.add(0, 1.3, 0).subtract(t), 0.7, 5, 0.3f, c, 0.04f);
            }
            case GRAPPLE -> {
                if (moment(age, hookFlight(p, origin))) {
                    FxParticles.sparks(t.x, t.y, t.z, 8, 0.3f, 0xFFD9A0, 0.05f);
                    FxParticles.dust(level, t.x, t.y, t.z, 0.3f, 3, 0.2f);
                }
            }
            case GUILLOTINE -> {
                if (moment(age, flight(p))) {
                    FxParticles.sparks(t.x, t.y + 0.3, t.z, 18, 0.5f, 0xFFD9A0, 0.05f);
                    FxParticles.smokeRing(t.x, t.y, t.z, 12, FxParticles.groundColor(level, t.x, t.y, t.z), 0.45f, 0.3f);
                    SkillShake.hit(t, 0.35f, 16, SkillShake.SLAM);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case KNIFE -> knife(pose, buffers, camera, p, at, origin, yaw, look, age, time);
            case GRAPPLE -> grapple(pose, buffers, camera, p, e, at, origin, age, life, time, partial, self);
            case PARRY -> parry(pose, buffers, camera, p, e, at, look, age, life, time, partial, self, seed);
            case AXE -> axe(pose, buffers, camera, p, at, origin, look, age, life);
            case BREAK -> fetters(pose, buffers, camera, p, at, origin, look, age, seed, self);
            case PLUNGE -> plunge(pose, buffers, camera, p, e, at, origin, look, age, life, time, seed);
            case SHARDS -> {
                Vec3 cc = target(p).subtract(at);
                Solids.Mat mat = p.duration() == 1 ? Solids.metal(p.color()) : Solids.crystal(look, p.color());
                Solids.burst(pose, buffers, mat, cc, new Vec3(0, 0.5, 0), seed, 6 + Math.round(p.size() * 5), p.size(), age, life);
                if (age < 0.1f) {
                    Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), cc, 0.3f + 0.3f * p.size(), 0xFFFFFF, 1 - age / 0.1f, seed % 90);
                }
            }
            case GUILLOTINE -> guillotine(pose, buffers, camera, p, at, yaw, look, age, life, seed);
            default -> {}
        }
    }

    // ================================================================ a thrown knife

    private static void knife(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw,
                              Skins.Look look, float age, float time) {
        float flight = flight(p);
        Vec3 facing = Vec3.directionFromRotation(0, yaw);
        // out of the throwing hand
        Vec3 from = origin.add(-facing.z * 0.35, 1.3, facing.x * 0.35).subtract(at);
        Vec3 to = target(p).subtract(at);
        Vec3 d = to.subtract(from);
        double dist = d.length();
        if (dist < 0.1) return;
        Vec3 dir = d.scale(1 / dist);
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        if (side.lengthSqr() < 1.0e-6) side = new Vec3(1, 0, 0);
        side = side.normalize();
        Vec3 up = side.cross(dir);
        float k = Mth.clamp(age / flight, 0, 1);
        float s = p.size();
        float len = 0.36f * s, wide = 0.1f * s;
        // it turns over a whole number of times on the way, to arrive point first
        int turns = Mth.clamp((int) Math.round(dist / 5), 1, 4);
        float spin = (1 - k) * turns * Mth.TWO_PI;
        Vec3 blade = dir.scale(Mth.cos(spin)).add(up.scale(Mth.sin(spin)));
        Vec3 flat = up.scale(Mth.cos(spin)).subtract(dir.scale(Mth.sin(spin)));
        Vec3 pos = from.lerp(to, k);
        float presence = 1;
        if (age >= flight) {
            // it stands in what it struck for a moment, then burns away
            pos = to.subtract(dir.scale(len * 0.2f));
            blade = dir;
            flat = up;
            presence = 1 - Mth.clamp((age - flight) / 0.25f, 0, 1);
        } else {
            Vec3 tail = pos.subtract(dir.scale(Math.min(dist * k, 2.2)));
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), tail, pos, 4, 0.1f * s, kk -> kk, 0.45f, kk -> kk,
                    look.light(p.color()), 0, 0);
        }
        Solids.sword(pose, buffers, Solids.blade(look, p.color()), Solids.metal(p.color()), pos.add(blade.scale(len * 0.55f)), blade.scale(-1), flat,
                len, wide, presence);
        if (age < flight) {
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), pos, 0.15f * s, 0xFFFFFF, 0.55f, time * 40);
        }
    }

    // ================================================================ a grappling hook on its chain

    private static void grapple(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at,
                                Vec3 origin, float age, float life, float time, float partial, boolean self) {
        Minecraft mc = Minecraft.getInstance();
        // the hand that threw it, where the body is now
        Vec3 hand;
        if (self) {
            Vector3f look = camera.getLookVector(), left = camera.getLeftVector(), up = camera.getUpVector();
            hand = camera.getPosition().subtract(at).add(look.x() * 0.5 - left.x() * 0.3 - up.x() * 0.28, look.y() * 0.5 - left.y() * 0.3 - up.y() * 0.28,
                    look.z() * 0.5 - left.z() * 0.3 - up.z() * 0.28);
        } else {
            Vec3 f = Vec3.directionFromRotation(0, e != null ? e.getViewYRot(partial) : 0);
            hand = new Vec3(-f.z * 0.38, 1.25, f.x * 0.38);
        }
        Vec3 end = target(p).subtract(at);
        Integer hooked = HOOKED.get(p);
        if (hooked != null && mc.level != null) {
            Entity h = mc.level.getEntity(hooked);
            if (h != null && h.isAlive()) end = h.getPosition(partial).add(0, h.getBbHeight() * 0.5, 0).subtract(at);
        }
        float fly = hookFlight(p, origin);
        // out to the mark, held there while it hauls, and at the last it lets go and is reeled back to the hand
        float reach = Math.min(SkinFx.easeOut(Mth.clamp(age / fly, 0, 1)), Mth.clamp((life - age) / 0.15f, 0, 1));
        Vec3 head = hand.lerp(end, reach);
        Vec3 span = head.subtract(hand);
        double len = span.length();
        if (len < 0.15) return;
        Vec3 dir = span.scale(1 / len);
        float size = p.size();
        Solids.Mat steel = Solids.metal(p.color());
        // links of steel, each through the last and turned a quarter from it
        float pitch = size * 0.72f;
        int links = Math.max(1, (int) (len / pitch));
        for (int i = 0; i < links; i++) {
            Vec3 c = hand.add(dir.scale((i + 0.5) * len / links));
            Solids.link(pose, buffers, steel, c, dir, size * 0.95f, size * 0.42f, size * 0.1f, (i % 2) * Mth.HALF_PI, 1);
        }
        hook(pose, buffers, steel, head, dir, 1, (links % 2) * Mth.HALF_PI);
        // the moment it bites the chain snaps taut: a glint runs down it to the hand
        float snap = (age - fly) / 0.12f;
        if (snap >= 0 && snap <= 1) {
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), head.lerp(hand, snap), 0.3f, 0xFFFFFF, 1 - snap, time * 20);
        }
    }

    /** A grapnel at {@code head}, along {@code dir}: a shank with a ring at its butt and three prongs curving back. */
    private static void hook(PoseStack pose, MultiBufferSource buffers, Solids.Mat mat, Vec3 head, Vec3 dir, float scale, float roll) {
        Vec3 s = dir.cross(Math.abs(dir.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize(), t = dir.cross(s);
        Vec3 butt = head.subtract(dir.scale(0.5 * scale));
        Solids.sweep(pose, buffers, mat, new Vec3[]{butt, head}, new float[]{0.045f * scale, 0.055f * scale}, 6, 0, 0, 1, 2, null);
        Solids.link(pose, buffers, mat, butt.subtract(dir.scale(0.08 * scale)), dir, 0.22f * scale, 0.16f * scale, 0.04f * scale, roll, 1);
        for (int i = 0; i < 3; i++) {
            double th = roll + Mth.TWO_PI * i / 3;
            Vec3 out = s.scale(Math.cos(th)).add(t.scale(Math.sin(th)));
            Vec3[] path = {
                    head,
                    head.add(dir.scale(0.08 * scale)).add(out.scale(0.1 * scale)),
                    head.add(dir.scale(0.02 * scale)).add(out.scale(0.24 * scale)),
                    head.subtract(dir.scale(0.16 * scale)).add(out.scale(0.3 * scale))
            };
            Solids.sweep(pose, buffers, mat, path, new float[]{0.05f * scale, 0.042f * scale, 0.032f * scale, 0}, 5, 0, 0, 1, 2, null);
        }
    }

    // ================================================================ a parry

    private static void parry(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at,
                              Skins.Look look, float age, float life, float time, float partial, boolean self, long seed) {
        int c = p.color();
        if (p.duration() > 0) {
            if (e == null) return;
            // the guard: an edge held across in front of the body, a glint running along it while it is up
            float up = Mth.clamp(age / 0.06f, 0, 1) * Mth.clamp((life - age) / 0.12f, 0, 1);
            float yaw = e.getViewYRot(partial);
            // its owner sees it low in the view, as light only, so the fight stays in sight
            float centre = self ? e.getBbHeight() * 0.48f : e.getBbHeight() * 0.62f - 0.3f;
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-yaw));
            pose.translate(0, centre, 0.55);
            pose.mulPose(Axis.XP.rotationDegrees(90));
            if (self) {
                Skins.crescent(pose, buffers, ModRenderTypes.energy(Skins.BLADE), 0.6f, 0.08f, 128, 232, look.light(c), up * 0.4f, 0.3f, 0, 1);
            } else {
                Solids.crescent(pose, buffers, Solids.blade(look, c), 0.7f, 0.1f, 0.05f, 125, 235, kk -> up);
                Skins.crescent(pose, buffers, ModRenderTypes.energy(Skins.BLADE), 0.72f, 0.07f, 125, 235, look.light(c), up * 0.6f, 0.2f, 0, 1);
            }
            pose.popPose();
            if (!self) {
                // the glint, worked out in the world's frame (a picture that faces the camera needs an unturned pose)
                float ang = Mth.lerp((time * 0.08f) % 1f, 125, 235) * Mth.DEG_TO_RAD;
                float yr = yaw * Mth.DEG_TO_RAD;
                Vec3 glint = new Vec3(Mth.cos(yr), 0, Mth.sin(yr)).scale(Mth.sin(ang) * 0.7f).add(0, centre - Mth.cos(ang) * 0.7f, 0)
                        .add(Vec3.directionFromRotation(0, yaw).scale(0.55));
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), glint, 0.14f, 0xFFFFFF, up * 0.8f, time * 10);
            }
            return;
        }
        // the clash where the blow met the edge: a star of light, a burst of rays, flakes of steel knocked off
        Vec3 cc = target(p).subtract(at);
        float k = Mth.clamp(age / life, 0, 1);
        float pop = (1 - k) * (1 - k);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), cc, 0.5f + 0.6f * SkinFx.easeOut(Math.min(1, k * 3)), 0xFFFFFF, pop,
                seed % 90);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), cc, 0.9f + 0.4f * k, look.light(c), pop * 0.5f, 45 + seed % 90);
        if (age < 0.15f) Skins.spikes(pose, buffers, camera, cc, seed, 10, 1.0f + 0.6f * age / 0.15f, 0.12f, mix(c, 0xFFFFFF, 0.4f), 1 - age / 0.15f);
        Solids.burst(pose, buffers, Solids.metal(c), cc, null, seed, 6, 0.35f, age, life);
    }

    // ================================================================ an axe thrown out and back

    private static void axe(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, Skins.Look look,
                            float age, float life) {
        float out = flight(p);
        Vec3 from = origin.add(0, 1.1, 0).subtract(at);
        Vec3 far = target(p).subtract(at);
        // back to the hand of its thrower, wherever that is now
        Vec3 hand = new Vec3(0, 1.1, 0);
        boolean outward = age < out;
        float k = outward ? age / out : Mth.clamp((age - out) / out, 0, 1);
        Vec3 start = outward ? from : far, goal = outward ? far : hand;
        Vec3 pos = start.lerp(goal, k);
        float a = Mth.clamp((life - age) / 0.08f, 0, 1);
        float s = p.size();
        int c = p.color();
        Vec3 heading = goal.subtract(start);
        if (heading.lengthSqr() > 1.0e-4) {
            // the air it cuts, behind it
            Vec3 tail = pos.subtract(heading.normalize().scale(Math.min(pos.distanceTo(start), 1.8)));
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), tail, pos, 4, 0.5f * s, kk -> kk, 0.3f * a, kk -> kk, look.light(c), 0, 0);
        }
        // it spins flat, three turns a second
        pose.pushPose();
        pose.translate(pos.x, pos.y, pos.z);
        pose.mulPose(Axis.YP.rotationDegrees(-age * 1080));
        pose.scale(s, s, s);
        Solids.Mat steel = Solids.metal(c);
        Solids.sweep(pose, buffers, new Solids.Mat(Solids.BARK, false, 0x6A4A2C), new Vec3[]{new Vec3(0, 0, -0.5), new Vec3(0, 0, 0.42)},
                new float[]{0.04f, 0.035f}, 6, 0, 0, 1, 2, new float[]{a, a});
        // the socket round the haft, the poll behind it, the curved blade in front
        Solids.box(pose, buffers, steel, new Vec3(0, 0, 0.3), new Vec3(0.055, 0, 0), new Vec3(0, 0.05, 0), new Vec3(0, 0, 0.1), a);
        Solids.box(pose, buffers, steel, new Vec3(-0.09, 0, 0.3), new Vec3(0.04, 0, 0), new Vec3(0, 0.04, 0), new Vec3(0, 0, 0.06), a);
        pose.pushPose();
        pose.translate(0, 0, 0.3);
        Solids.crescent(pose, buffers, Solids.blade(look, c), 0.32f, 0.24f, 0.07f, 35, 145, kk -> a);
        pose.popPose();
        pose.popPose();
        // the blur of its turning
        Skins.ring(pose, buffers, ModRenderTypes.energy(Skins.BEAM), pos, 0.55f * s, 0.07f * s, look.light(c), 0.35f * a, 0, 2);
    }

    // ================================================================ fetters breaking

    private static void fetters(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, Skins.Look look,
                                float age, long seed, boolean self) {
        int c = p.color();
        float snap = 0.1f;
        Vec3 feet = origin.subtract(at);
        // drawn tight round the body and glowing as they strain; then they burst and the links fly
        Solids.Mat hot = new Solids.Mat(Solids.HOT, false, mix(c, 0xFFE0C0, 0.3f));
        Solids.Mat iron = Solids.metal(c);
        RandomSource r = RandomSource.create(seed);
        int per = 12;
        float t = age - snap;
        for (int ring = 0; ring < 2; ring++) {
            float y = ring == 0 ? 0.5f : 1.1f;
            for (int i = 0; i < per; i++) {
                double th = Mth.TWO_PI * (i + 0.5 * ring) / per;
                Vec3 radial = new Vec3(Math.cos(th), 0, Math.sin(th));
                Vec3 tangent = new Vec3(-Math.sin(th), 0, Math.cos(th));
                Vec3 home = feet.add(radial.scale(0.42)).add(0, y, 0);
                float roll = (i % 2) * Mth.HALF_PI;
                if (t < 0) {
                    if (!self) Solids.link(pose, buffers, hot, home, tangent, 0.28f, 0.13f, 0.04f, roll, 1);
                    continue;
                }
                Vec3 v = radial.scale(4.5 + 3 * r.nextFloat()).add(0, 1.2 + 2.0 * r.nextFloat(), 0);
                float go = (1 - (float) Math.exp(-t * 4)) / 4;
                Vec3 pos = home.add(v.scale(go)).add(0, -3.5 * t * t, 0);
                Vec3 axis = tangent.scale(Math.cos(t * 14 + i)).add(0, Math.sin(t * 14 + i), 0);
                Solids.link(pose, buffers, iron, pos, axis, 0.28f, 0.13f, 0.04f, roll + t * 9, 1 - Mth.clamp((t - 0.35f) / 0.4f, 0, 1));
            }
        }
        if (t < 0) return;
        // the shock of it running out over the ground, and the flash at the moment they break
        SkinFx.shock(pose, buffers, camera, at, feet, 0.6f + 2.8f * SkinFx.easeOut(t / 0.35f), 0.5f, SkinFx.fadeOut(t, 0.1f, 0.35f), look.light(c), seed);
        if (t < 0.12f && !self) {
            float f = 1 - t / 0.12f;
            Vec3 chest = feet.add(0, 1.0, 0);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), chest, 0.3f + 1.1f * f, 0xFFFFFF, f, seed % 90);
            Skins.spikes(pose, buffers, camera, chest, seed, 12, 1.6f, 0.2f, look.light(c), f);
        }
    }

    // ================================================================ a dive from the sky

    private static void plunge(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at,
                               Vec3 origin, Skins.Look look, float age, float life, float time, long seed) {
        if (e == null) return;
        int c = p.color();
        float a = Mth.clamp(age / 0.06f, 0, 1) * Mth.clamp((life - age) / 0.12f, 0, 1);
        Vec3 body = new Vec3(0, 1.0, 0);
        double drop = origin.y - at.y;
        if (drop > 0.3) {
            // the air it tears through, from where the dive began down to the body
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), body.add(0, drop, 0), body, 8, 0.9f, kk -> 0.3f + 0.7f * kk,
                    0.4f * a, kk -> kk * kk, look.light(c), -time * 0.3f, 0.5f);
            for (int i = 0; i < 4; i++) {
                double th = Mth.TWO_PI * i / 4 + (seed & 7);
                Vec3 o = new Vec3(Math.cos(th) * 0.55, 0, Math.sin(th) * 0.55);
                Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), body.add(o).add(0, Math.min(drop, 4.5), 0),
                        body.add(o.scale(0.6)).add(0, -0.4, 0), 4, 0.08f, Skins.FLAT, 0.5f * a, kk -> kk, 0xFFFFFF, 0, 0);
            }
        }
        // a point of rock gathered under the feet, its top still forming, driven down like a stake: the ground takes it
        Solids.sweep(pose, buffers, Solids.crystal(look, c), new Vec3[]{new Vec3(0, 0.85, 0), new Vec3(0, 0.2, 0), new Vec3(0, -1.1, 0)},
                new float[]{0.5f, 0.42f, 0}, 6, 0.08f, time * 0.05f, 1, 0.6f, new float[]{a * 0.55f, a, a});
    }

    // ================================================================ a headsman's frame

    private static void guillotine(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, float yaw,
                                   Skins.Look look, float age, float life, long seed) {
        int c = p.color();
        Vec3 cc = target(p).subtract(at);
        float fall = flight(p);
        float h = p.size();
        float u = h / 3.4f;
        float half = 0.42f * h;
        // it faces whoever brought it down
        Vec3 f = Vec3.directionFromRotation(0, yaw);
        Vec3 across = new Vec3(-f.z, 0, f.x);
        Vec3 up = new Vec3(0, 1, 0);
        // up out of the ground, standing while the blade falls, burning away after
        float lift = h * (SkinFx.easeOut(Mth.clamp(age / (fall * 0.4f), 0, 1)) - 1);
        float whole = age < fall ? 1 : 1 - Mth.clamp((age - fall - 0.2f) / 0.5f, 0, 1);
        Solids.Mat frame = Solids.metal(mix(c, 0x23262E, 0.55f));
        for (int side = -1; side <= 1; side += 2) {
            Solids.box(pose, buffers, frame, cc.add(across.scale(side * half)).add(0, lift + h / 2, 0), across.scale(0.09 * u), up.scale(h / 2),
                    f.scale(0.09 * u), whole);
        }
        Solids.box(pose, buffers, frame, cc.add(0, lift + h + 0.1 * u, 0), across.scale(half + 0.22 * u), up.scale(0.12 * u), f.scale(0.13 * u), whole);
        // the blade hangs under the crossbar, then drops, faster and faster, through to the ground
        float tall = 0.24f * h;
        float hang = lift + h - 0.38f * u;
        float drop = Mth.clamp((age - fall * 0.45f) / (fall * 0.55f), 0, 1);
        float top = Mth.lerp(drop * drop, hang, tall + 0.05f);
        if (drop > 0 && drop < 1) {
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), cc.add(0, top + 0.4 * u, 0), cc.add(0, top + 2.2 * u, 0), 4,
                    half * 1.3f, Skins.FLAT, 0.35f * drop, kk -> 1 - kk, look.light(c), 0, 0);
        }
        blade(pose, buffers, Solids.blade(look, c), cc.add(0, top, 0), across, f, half - 0.1f * u, tall, 0.06f * u, whole);
        Solids.box(pose, buffers, frame, cc.add(0, top + 0.17 * u, 0), across.scale((half - 0.1f * u) * 0.6f), up.scale(0.16 * u), f.scale(0.08 * u),
                whole);
        float since = age - fall;
        if (since >= 0 && since < 0.15f) {
            float k = 1 - since / 0.15f;
            Vec3 hit = cc.add(0, 0.4 * u, 0);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), hit, 1.2f * u * (0.5f + k), 0xFFFFFF, k, seed % 90);
            Skins.spikes(pose, buffers, camera, hit, seed, 12, 2.2f * u, 0.22f, look.light(c), k);
        }
    }

    /**
     * A headsman's blade: a slab {@code half} to either side of {@code top} along {@code across}, its top level, its
     * cutting edge slanting from {@code tall} under the top on the {@code +across} end to half that on the other,
     * {@code thick} through and ground to an edge along its foot.
     */
    private static void blade(PoseStack pose, MultiBufferSource buffers, Solids.Mat mat, Vec3 top, Vec3 across, Vec3 f, float half, float tall,
                              float thick, float presence) {
        if (presence <= 0.01f) return;
        Vec3 tl = top.subtract(across.scale(half)), tr = top.add(across.scale(half));
        float shallow = tall * 0.5f;
        // where the grinding starts, and the edge
        Vec3 bl = tl.add(0, -shallow * 0.62, 0), br = tr.add(0, -tall * 0.62, 0);
        Vec3 el = tl.add(0, -shallow, 0), er = tr.add(0, -tall, 0);
        Vec3 fw = f.scale(thick / 2), bw = f.scale(-thick / 2);
        Vec3 down = new Vec3(0, -1, 0), back = f.scale(-1);
        // the edge picture: its white-hot edge at v 0, the spine's line of light at v 0.5
        float[] slab = {0, 0.5f, 1, 0.5f, 1, 0.2f, 0, 0.2f}, bevel = {0, 0.2f, 1, 0.2f, 1, 0, 0, 0}, spine = {0, 0.5f, 1, 0.5f, 1, 0.5f, 0, 0.5f};
        Solids.Mesh m = new Solids.Mesh(pose, buffers, mat, presence);
        m.quad(tl.add(fw), tr.add(fw), br.add(fw), bl.add(fw), slab, f, null);
        m.quad(tl.add(bw), tr.add(bw), br.add(bw), bl.add(bw), slab, back, null);
        m.quad(bl.add(fw), br.add(fw), er, el, bevel, f.add(down), null);
        m.quad(bl.add(bw), br.add(bw), er, el, bevel, back.add(down), null);
        m.quad(tl.add(fw), tr.add(fw), tr.add(bw), tl.add(bw), spine, new Vec3(0, 1, 0), null);
        m.quad(tl.add(fw), bl.add(fw), bl.add(bw), tl.add(bw), spine, across.scale(-1), null);
        m.quad(tr.add(fw), br.add(fw), br.add(bw), tr.add(bw), spine, across, null);
        m.quad(bl.add(fw), el, el, bl.add(bw), bevel, across.scale(-1), null);
        m.quad(br.add(fw), er, er, br.add(bw), bevel, across, null);
    }

    private MartialFx() {}
}
