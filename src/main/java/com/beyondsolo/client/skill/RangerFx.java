package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The ranger's things, made solid: real arrows of wood and iron (one that splits in the air, one with a blunt iron
 * head), a row of sharpened stakes driven up out of the ground, a flare burning where it stuck, and a ballista bolt the
 * size of a spear. Drawn for {@link SkillWorldFx} like {@link MartialFx}: positions are relative to the pose's origin,
 * which sits at {@code at}.
 */
final class RangerFx {
    /** The blocks a skill's arrow flies a tick, as the server has it (for a flare, whose flight is not sent). */
    private static final double ARROW_SPEED = 3;
    /** Where each stake's foot is, by effect: its height for each. */
    private static final Map<SkillFxPayload, float[]> FEET = new WeakHashMap<>();
    static final int STAKES = 11;

    static final Solids.Mat WOOD = new Solids.Mat(Solids.BARK, false, 0x6A4A2C);
    static final Solids.Mat FEATHER = new Solids.Mat(Solids.METAL, false, 0xD8D2C4);

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case SPLIT -> lasting + (p.size() >= 1 ? 0.45f : 0.3f);
            case BLUNT -> lasting + 0.55f;
            case STAKES -> lasting + 0.3f;
            case FLARE -> lasting + 0.3f;
            case BALLISTA -> lasting + 1.6f;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static boolean moment(float age, float at) {
        return age >= at && age < at + 0.051f;
    }

    /** Where the arrow leaves the bow: the body's middle, a little to the side of the bow hand. */
    private static Vec3 bow(Vec3 origin, float yaw) {
        Vec3 f = Vec3.directionFromRotation(0, yaw);
        return origin.add(f.x * 0.4 - f.z * 0.2, 1.4, f.z * 0.4 + f.x * 0.2);
    }

    /** Seconds a flare flies before it sticks. */
    private static float flareFlight(SkillFxPayload p, Vec3 origin, float yaw) {
        return Math.max(1, (int) Math.ceil(bow(origin, yaw).distanceTo(target(p)) / ARROW_SPEED)) / 20f;
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin) {
        Vec3 t = target(p);
        if (p.kind() == SkillFxPayload.Kind.STAKES) {
            // earth thrown up where each stake bursts out
            FxParticles.dust(level, t.x, t.y + 0.1, t.z, p.size(), 10, 0.35f);
            SkillShake.hit(t, 0.2f, 10, SkillShake.SLAM);
        }
    }

    /** Called every tick it lives: what lands later bursts when it does. */
    static void tick(ClientLevel level, SkillFxPayload p, Vec3 origin, float yaw, float age) {
        Vec3 t = target(p);
        int c = p.color();
        float lands = p.duration() / 20f;
        switch (p.kind()) {
            case SPLIT -> {
                if (p.size() >= 1 && moment(age, lands)) FxParticles.sparks(t.x, t.y, t.z, 6, 0.3f, mix(c, 0xFFFFFF, 0.4f), 0.03f);
            }
            case BLUNT -> {
                if (moment(age, lands)) {
                    FxParticles.sparks(t.x, t.y, t.z, 12, 0.45f, 0xFFD9A0, 0.05f);
                    FxParticles.dust(level, t.x, t.y - 0.4, t.z, 0.8f, 4, 0.25f);
                    SkillShake.hit(t, 0.3f, 12, SkillShake.SLAM);
                }
            }
            case FLARE -> {
                float lit = flareFlight(p, origin, yaw);
                if (age > lit && age < life(p) - 0.5f && Math.floorMod((int) (age * 20), 4) == 0) {
                    FxParticles.sparks(t.x, t.y + 0.15, t.z, 1, 0.08f, mix(c, 0xFFFFFF, 0.5f), 0.04f);
                }
            }
            case BALLISTA -> {
                if (moment(age, lands)) {
                    if (p.size() >= 1) {
                        FxParticles.dust(level, t.x, t.y, t.z, 0.9f, 8, 0.35f);
                        FxParticles.sparks(t.x, t.y, t.z, 14, 0.5f, 0xFFD9A0, 0.05f);
                    }
                    SkillShake.hit(t, 0.4f, 14, SkillShake.SLAM);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial) {
        switch (p.kind()) {
            case SPLIT -> split(pose, buffers, camera, p, e, at, origin, yaw, look, age, life, seed, partial);
            case BLUNT -> blunt(pose, buffers, camera, p, at, origin, yaw, look, age, life, seed);
            case STAKES -> stakes(pose, buffers, p, at, yaw, age, life, seed);
            case FLARE -> flare(pose, buffers, camera, p, at, origin, yaw, look, age, life, time, seed);
            case BALLISTA -> ballista(pose, buffers, camera, p, at, origin, yaw, look, age, life, time, seed);
            default -> {}
        }
    }

    /** A wooden arrow with an iron head, its point at {@code tip}. */
    private static void arrow(PoseStack pose, MultiBufferSource buffers, int c, Vec3 tip, Vec3 dir, float scale, float roll, float presence) {
        Solids.arrow(pose, buffers, WOOD, Solids.metal(c), FEATHER, tip, dir, scale, roll, presence);
    }

    /** The air an arrow tears through, behind its point. */
    private static void streak(PoseStack pose, MultiBufferSource buffers, Camera camera, Vec3 at, Skins.Look look, int c, Vec3 from, Vec3 pos,
                               float width, float alpha) {
        if (pos.distanceToSqr(from) < 1.0e-4) return;
        Vec3 tail = pos.subtract(pos.subtract(from).normalize().scale(Math.min(pos.distanceTo(from), 2.4)));
        Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.BEAM), tail, pos, 4, width, kk -> kk, alpha, kk -> kk, look.light(c), 0, 0);
    }

    // ================================================================ an arrow that splits

    private static void split(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                              float yaw, Skins.Look look, float age, float life, long seed, float partial) {
        int c = p.color();
        float fly = Math.max(0.05f, p.duration() / 20f);
        Vec3 split = target(p).subtract(at);
        if (p.size() < 1) {
            // a piece: from where it split into the creature it found
            if (e == null) return;
            Vec3 into = new Vec3(0, e.getBbHeight() * 0.5, 0);
            Vec3 d = into.subtract(split);
            if (d.lengthSqr() < 1.0e-4) return;
            float k = Mth.clamp(age / fly, 0, 1);
            Vec3 tip = split.lerp(into.subtract(d.normalize().scale(e.getBbWidth() * 0.3)), k);
            float a = Mth.clamp((life - age) / 0.15f, 0, 1);
            arrow(pose, buffers, c, tip, d, 0.75f, 0, a);
            if (k < 1) streak(pose, buffers, camera, at, look, c, split, tip, 0.12f, 0.4f);
            return;
        }
        Vec3 from = bow(origin, yaw).subtract(at);
        Vec3 d = split.subtract(from);
        if (d.lengthSqr() < 1.0e-4) return;
        Vec3 dir = d.normalize();
        if (age < fly) {
            Vec3 tip = from.lerp(split, age / fly);
            arrow(pose, buffers, c, tip, dir, 0.85f, 0, 1);
            streak(pose, buffers, camera, at, look, c, from, tip, 0.14f, 0.45f);
            return;
        }
        float since = age - fly;
        // the moment it splits: a crack of light, splinters of the shaft
        if (since < 0.12f) {
            float k = 1 - since / 0.12f;
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), split, 0.45f * (0.5f + k), 0xFFFFFF, k, seed % 90);
        }
        Solids.burst(pose, buffers, WOOD, split, dir, seed, 5, 0.6f, since, 0.4f);
        // the pieces that find nothing fly on, fanned out
        int strays = Math.round(p.size()) - 1;
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1.0e-4 ? new Vec3(1, 0, 0) : side.normalize();
        float a = Mth.clamp(1 - since / 0.3f, 0, 1);
        for (int i = 0; i < strays; i++) {
            float spread = strays == 1 ? 0 : (i / (float) (strays - 1) - 0.5f) * 0.6f;
            Vec3 way = dir.add(side.scale(spread)).add(0, 0.04 * (i % 2), 0).normalize();
            Vec3 tip = split.add(way.scale(Math.min(since, 0.3f) * 3 * 20));
            arrow(pose, buffers, c, tip, way, 0.75f, 0, a);
        }
    }

    // ================================================================ a blunt iron head

    private static void blunt(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw,
                              Skins.Look look, float age, float life, long seed) {
        int c = p.color();
        float fly = Math.max(0.05f, p.duration() / 20f);
        Vec3 from = bow(origin, yaw).subtract(at);
        Vec3 to = target(p).subtract(at);
        Vec3 d = to.subtract(from);
        if (d.lengthSqr() < 1.0e-4) return;
        Vec3 dir = d.normalize();
        Solids.Mat iron = Solids.metal(mix(c, 0x55575E, 0.4f));
        Vec3 tip;
        Vec3 way = dir;
        float a = 1;
        if (age < fly) {
            tip = from.lerp(to, age / fly);
            streak(pose, buffers, camera, at, look, c, from, tip, 0.2f, 0.5f);
        } else {
            // it rebounds off what it struck and drops, turning over
            float since = age - fly;
            tip = to.subtract(dir.scale(0.4 + since * 1.6)).add(0, 0.9 * since - 4.5 * since * since, 0);
            way = dir.scale(Mth.cos(since * 9)).add(0, Mth.sin(since * 9), 0);
            a = Mth.clamp((life - age) / 0.2f, 0, 1);
            if (since < 0.14f) {
                float k = 1 - since / 0.14f;
                Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), to, 0.7f * (0.5f + k), 0xFFFFFF, k, seed % 90);
                Skins.spikes(pose, buffers, camera, to, seed, 10, 1.3f, 0.16f, look.light(c), k);
            }
            Solids.burst(pose, buffers, iron, to, dir.scale(-1), seed, 5, 0.5f, since, life - fly);
        }
        arrow(pose, buffers, c, tip, way, 0.95f, 0, a);
        // the head: a heavy iron knob in place of a point
        Solids.ball(pose, buffers, iron, tip.subtract(way.scale(0.02)), 0.11f, age * 6, a);
    }

    // ================================================================ a row of stakes

    private static void stakes(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, float yaw, float age, float life, long seed) {
        float[] feet = FEET.computeIfAbsent(p, k -> feet(p, yaw));
        Vec3 dir = Vec3.directionFromRotation(0, yaw);
        Vec3 across = new Vec3(-dir.z, 0, dir.x);
        Vec3 centre = target(p).subtract(at);
        int half = STAKES / 2;
        float spacing = p.size() / half;
        RandomSource r = RandomSource.create(seed);
        Solids.Mat bark = WOOD;
        Solids.Mat cut = new Solids.Mat(Solids.BARK, false, 0xB08A5C);
        float sink = Mth.clamp((age - (life - 0.4f)) / 0.4f, 0, 1);
        Vec3[] tops = new Vec3[STAKES];
        for (int i = 0; i < STAKES; i++) {
            int o = i - half;
            float tall = 1.7f + r.nextFloat() * 0.5f;
            float thick = 0.15f + r.nextFloat() * 0.05f;
            float lean = 0.22f + r.nextFloat() * 0.12f;
            float jog = (r.nextFloat() - 0.5f) * 0.25f;
            // up out of the ground, the middle one first, and back down into it at the end
            float rise = SkinFx.easeOut(Mth.clamp((age - Math.abs(o) * 0.03f) / 0.14f, 0, 1));
            float up = tall * (rise - sink);
            if (up <= 0.02f) continue;
            Vec3 foot = centre.add(across.scale(o * spacing)).add(dir.scale(jog));
            foot = new Vec3(foot.x, feet[i] - at.y, foot.z);
            // leaning out towards whatever comes, the point cut clean
            Vec3 axis = new Vec3(0, 1, 0).add(dir.scale(lean)).normalize();
            Vec3 base = foot.subtract(axis.scale(0.35));
            Vec3 neck = foot.add(axis.scale(up - 0.4));
            Vec3 tip = foot.add(axis.scale(up));
            float roll = r.nextFloat() * Mth.TWO_PI;
            Solids.sweep(pose, buffers, bark, new Vec3[]{base, neck}, new float[]{thick, thick * 0.95f}, 6, 0, roll, 1, 2, null);
            Solids.sweep(pose, buffers, cut, new Vec3[]{neck, tip}, new float[]{thick * 0.95f, 0}, 6, 0, roll, 1, 2, null);
            tops[i] = foot.add(axis.scale(Math.min(up, 0.75f)));
        }
        // lashed together low down
        Solids.Mat rope = new Solids.Mat(Solids.BARK, false, 0x9A8458);
        for (int i = 0; i + 1 < STAKES; i++) {
            if (tops[i] == null || tops[i + 1] == null) continue;
            Solids.sweep(pose, buffers, rope, new Vec3[]{tops[i], tops[i + 1]}, new float[]{0.025f, 0.025f}, 4, 0, 0, 1, 2, null);
        }
    }

    /** The height of the ground under each stake of an effect. */
    private static float[] feet(SkillFxPayload p, float yaw) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 dir = Vec3.directionFromRotation(0, yaw);
        Vec3 across = new Vec3(-dir.z, 0, dir.x);
        Vec3 centre = target(p);
        int half = STAKES / 2;
        float[] out = new float[STAKES];
        for (int i = 0; i < STAKES; i++) {
            Vec3 at = centre.add(across.scale((i - half) * p.size() / half));
            double y = centre.y;
            if (mc.level != null) {
                var hit = mc.level.clip(new ClipContext(at.add(0, 1.5, 0), at.add(0, -3, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                        CollisionContext.empty()));
                if (hit.getType() != HitResult.Type.MISS) y = hit.getLocation().y;
            }
            out[i] = (float) y;
        }
        return out;
    }

    // ================================================================ a flare

    private static void flare(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw,
                              Skins.Look look, float age, float life, float time, long seed) {
        int c = p.color();
        float fly = flareFlight(p, origin, yaw);
        Vec3 from = bow(origin, yaw).subtract(at);
        Vec3 to = target(p).subtract(at);
        Vec3 d = to.subtract(from);
        if (d.lengthSqr() < 1.0e-4) return;
        Vec3 dir = d.normalize();
        float a = Mth.clamp((life - age) / 0.5f, 0, 1);
        Vec3 tip = age < fly ? from.lerp(to, age / fly) : to;
        arrow(pose, buffers, c, tip, dir, 0.9f, 0, a);
        // the head burns: white at its heart, warm round it, flickering
        Vec3 head = tip.subtract(dir.scale(0.1));
        float flick = 0.85f + 0.15f * Mth.sin(time * 1.7f) * Mth.sin(time * 0.63f + 1);
        float lit = age < fly ? 0.5f : Mth.clamp((age - fly) / 0.15f, 0.5f, 1);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), head, 0.55f * flick * lit, 0xFFFFFF, a, time * 3);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), head, 1.8f * flick * lit, mix(c, 0xFF9A40, 0.35f), 0.7f * a * lit,
                45 + time * 2);
        // and the light it throws round it once it burns
        if (age >= fly) {
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), head, 4.5f * flick, mix(c, 0xFFB060, 0.5f), 0.22f * a * lit, time);
        }
        if (age < fly) {
            streak(pose, buffers, camera, at, look, c, from, tip, 0.16f, 0.55f);
            return;
        }
        // a thread of smoke rising off it
        RandomSource r = RandomSource.create(seed);
        for (int i = 0; i < 4; i++) {
            float k = ((time / 30f) + i / 4f + r.nextFloat() * 0.1f) % 1f;
            Vec3 puff = head.add(Mth.sin(k * 6 + i) * 0.15, 0.2 + k * 2.2, Mth.cos(k * 5 + i) * 0.15);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.softTexture(Skins.SMOKE), puff, 0.25f + k * 0.5f, 0xB8B4AE, 0.35f * (1 - k) * a,
                    k * 200 + i * 40);
        }
    }

    // ================================================================ a ballista bolt

    private static void ballista(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw,
                                 Skins.Look look, float age, float life, float time, long seed) {
        int c = p.color();
        boolean wall = p.size() >= 1;
        float fly = Math.max(0.05f, p.duration() / 20f);
        Vec3 from = bow(origin, yaw).subtract(at);
        Vec3 to = target(p).subtract(at);
        Vec3 d = to.subtract(from);
        if (d.lengthSqr() < 1.0e-4) return;
        Vec3 dir = d.normalize();
        float scale = 2.6f;
        if (age < fly) {
            Vec3 tip = from.lerp(to, age / fly);
            Solids.arrow(pose, buffers, WOOD, Solids.metal(c), FEATHER, tip, dir, scale, 0, 1);
            // the air it tears open, wide and white behind it
            Vec3 tail = tip.subtract(dir.scale(Math.min(tip.distanceTo(from), 6)));
            Skins.line(pose, buffers, camera, at, ModRenderTypes.energy(Skins.WIND), tail, tip, 6, 0.7f, kk -> kk, 0.5f, kk -> kk * kk, look.light(c),
                    -time * 0.2f, 0.4f);
            return;
        }
        float since = age - fly;
        if (!wall) {
            // nothing stopped it: it flies on out of sight
            float a = Mth.clamp(1 - since / 0.2f, 0, 1);
            Solids.arrow(pose, buffers, WOOD, Solids.metal(c), FEATHER, to.add(dir.scale(since * 64)), dir, scale, 0, a);
            return;
        }
        // it stands in the wall, a third of its head buried, the shaft still shaking
        float a = Mth.clamp((life - age) / 0.4f, 0, 1);
        float shake = (float) Math.exp(-since * 6) * Mth.sin(since * 70) * 0.08f;
        Vec3 side = dir.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1.0e-4 ? new Vec3(1, 0, 0) : side.normalize();
        Vec3 sway = dir.add(side.scale(shake)).add(0, shake * 0.5, 0).normalize();
        Solids.arrow(pose, buffers, WOOD, Solids.metal(c), FEATHER, to.add(dir.scale(0.3)), sway, scale, 0, a);
        if (since < 0.15f) {
            float k = 1 - since / 0.15f;
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), to, 1.1f * (0.5f + k), 0xFFFFFF, k, seed % 90);
        }
        Solids.burst(pose, buffers, new Solids.Mat(Solids.METAL, false, 0x6E6A64), to, dir.scale(-1), seed, 9, 1.1f, since, 0.9f);
    }

    private RangerFx() {}
}
