package com.beyondsolo.client.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.GuardianPath;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The guardian subclasses' things, made solid: oak stocks bound in gold that come down on a foe and lock round its
 * neck, an iron portcullis dropping between two stone posts, strips of paper written with glowing runes stuck on foes,
 * a great black sword hanging on a chain over a foe and falling on it, and a giant of rock heaving up out of the ground
 * behind the colossus to pound the ground before them. Drawn for {@link SkillWorldFx} like {@link GuardianFx}:
 * positions are relative to the pose's origin, which sits at {@code at}.
 */
final class GuardianPathFx {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Solids.Mat OAK = new Solids.Mat(Solids.BARK, false, 0x8A6A44);
    private static final Solids.Mat GOLD = new Solids.Mat(Solids.METAL, false, 0xE6BC52);
    private static final Solids.Mat IRON = new Solids.Mat(Solids.METAL, false, 0x3E4048);
    /** The portcullis's posts and lintel: dressed stone (the metal picture's streaks would read as stripes on them). */
    private static final Solids.Mat ASHLAR = new Solids.Mat(Solids.STONE, false, 0x8E8A82);
    private static final Solids.Mat GRATE = new Solids.Mat(Solids.METAL, false, 0x4A4E56);
    private static final Solids.Mat PAPER = new Solids.Mat(Solids.CLOTH, false, 0xEDE3C8);
    /** A near-black blade: its edges burn in the hue of its tint. */
    private static final Solids.Mat BLACK = new Solids.Mat(Solids.EDGE, false, 0x2A1A14);
    private static final Solids.Mat HILT = new Solids.Mat(Solids.METAL, false, 0x34282A);
    private static final Solids.Mat ROCK = new Solids.Mat(Solids.STONE, false, 0x8A7A64);
    private static final Solids.Mat SEAM = new Solids.Mat(Solids.MAGMA, false, 0xFF7A2A);
    private static final Solids.Mat HOT = new Solids.Mat(Solids.HOT, false, 0xFFC040);

    /** Runes written down a seal: a warding eye, a lock, a moon. Flushed with {@link SkillWorldFx}'s own pictures of light. */
    static final ResourceLocation[] RUNES = {BeyondSolo.id("textures/effect/rune_glyph_9.png"), BeyondSolo.id("textures/effect/rune_glyph_10.png"),
            BeyondSolo.id("textures/effect/rune_glyph_6.png")};

    /** Seconds stocks take to burst; how high up a creature its neck is, as a share of its height. */
    private static final float BREAK = 0.6f, NECK = 0.78f;

    /** Seconds a portcullis takes to be hauled up and its posts to sink, to be torn down; how thick its posts are (half). */
    private static final float HAUL = 0.8f;
    static final float BURST = 0.9f;
    private static final float POST = 0.35f;
    private static final int BARS = 15;

    /** A seal: how long and wide its paper is, seconds it burns before its time is up, seconds its burst lasts. */
    private static final float SEAL_LONG = 0.5f, SEAL_WIDE = 0.19f, SEAL_BURN = 1f, POP = 0.7f;

    /** The sword: how far over its foe's head its point hangs, its blade's length and width, how deep it goes in, seconds it stands and burns away. */
    private static final float HANG_UP = 1.2f, BLADE = 3.2f, BLADE_W = 0.8f, BURY = 0.8f, STAND = 1.2f, BURN = 0.5f;

    /** The giant: how far it is from out of the ground to whole, how long each part of its arm is, how far over the ground its fists are when down. */
    private static final float GIANT_TALL = 7.5f, ARM = 3.5f, FIST = 0.9f;

    /** Each portcullis torn down: seconds into it when it was. */
    private static final Map<SkillFxPayload, Float> BROKEN = new WeakHashMap<>();
    /** Each seal: where on its foe it sticks (radians round from its front, height as a share, tilt). */
    private static final Map<SkillFxPayload, float[]> STUCK = new WeakHashMap<>();
    /** Each falling sword: how high over the ground its point hung when the chain snapped. */
    private static final Map<SkillFxPayload, Float> HUNG = new WeakHashMap<>();
    /** Each stone giant: where it rises, where its left fist, its right and both together come down. */
    private static final Map<SkillFxPayload, Vec3[]> GIANTS = new WeakHashMap<>();

    static void clear() {
        BROKEN.clear();
        STUCK.clear();
        HUNG.clear();
        GIANTS.clear();
    }

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case PILLORY -> (p.duration() + p.size()) / 20f + BREAK;
            case PORTCULLIS -> p.size() > 0.05f ? (p.duration() + GuardianPath.GATE_TICKS) / 20f + HAUL : 0.05f;
            case SEAL -> p.size() > 0.5f ? lasting + 0.05f : POP;
            case GRIEVANCE -> p.size() > 0.5f ? lasting + 0.1f : lasting + STAND + BURN;
            case GIANT -> lasting + 0.25f;
            default -> 1;
        };
    }

    /** A portcullis whose effect is {@code p} was torn down {@code age} seconds into it: its bars fly apart from then. */
    static void broken(SkillFxPayload p, float age) {
        BROKEN.putIfAbsent(p, age);
    }

    /** Where a portcullis was torn down: what is thrown off it as it goes. */
    static void crash(ClientLevel level, Vec3 at, int c) {
        FxParticles.sparks(at.x, at.y + 1.5, at.z, 30, 0.5f, 0xFFD8A0, 0.06f);
        FxParticles.dust(level, at.x, at.y, at.z, 3.5f, 20, 0.5f);
        FxParticles.flash(at.x, at.y + 1.6, at.z, 2.2f, mix(c, 0xFFFFFF, 0.4f));
        SkillShake.hit(at, 0.4f, 16, SkillShake.BLAST);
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

    /** How far a creature has gone in dying (0 alive, 1 about gone): what is on it goes with it. */
    private static float dying(@Nullable Entity e, float partial) {
        return e instanceof LivingEntity l && l.deathTime > 0 ? clamp01((l.deathTime + partial) / 12f) : 0;
    }

    private static float bodyYaw(Entity e, float partial) {
        return e instanceof LivingEntity l ? Mth.rotLerp(partial, l.yBodyRotO, l.yBodyRot) : e.getViewYRot(partial);
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed) {
        int c = p.color();
        Vec3 t = target(p);
        RandomSource r = RandomSource.create(seed);
        switch (p.kind()) {
            case PILLORY -> {
                if (e != null) FxParticles.motesBurst(e.getX(), e.getY() + e.getBbHeight() + 3.5, e.getZ(), 12, 0.2f, mix(c, 0xFFFFFF, 0.4f));
            }
            case PORTCULLIS -> {
                // two posts of stone heave up out of the ground
                Vec3 dir = flat(origin, t), side = new Vec3(-dir.z, 0, dir.x);
                for (int s = -1; s <= 1; s += 2) {
                    Vec3 post = t.add(side.scale(s * (p.size() / 2 + POST)));
                    FxParticles.dust(level, post.x, post.y, post.z, 1.2f, 10, 0.4f);
                    SkillMatter.debris(level, post, 6, 0.25f, UP, 0.14f, seed + s, 0, Skins.Look.EARTH);
                }
                SkillShake.hit(t, 0.15f, 12, SkillShake.SLAM);
            }
            case SEAL -> {
                if (p.size() > 0.5f) {
                    FxParticles.motesBurst(t.x, t.y, t.z, 6, 0.12f, mix(c, 0xFFFFFF, 0.4f));
                    STUCK.put(p, new float[]{(r.nextFloat() - 0.5f) * 1.8f, 0.45f + 0.28f * r.nextFloat(), (r.nextFloat() - 0.5f) * 0.6f});
                    break;
                }
                // its time is up, or its foe died: it burns away, and its runes burst off it
                FxParticles.flash(t.x, t.y, t.z, 1.3f, c);
                FxParticles.smoke(t.x, t.y, t.z, 0.3, 6, 0x3A342C, 0.35f, 0.04f);
                FxParticles.embers(t.x, t.y, t.z, 0.3, 10, 0xFFB050);
                FxParticles.motesBurst(t.x, t.y, t.z, 14, 0.25f, mix(c, 0xFFFFFF, 0.3f));
                SkillShake.hit(t, 0.1f, 8, SkillShake.BLAST);
            }
            case GRIEVANCE -> {
                if (e == null) break;
                if (p.size() > 0.5f) {
                    Vec3 top = e.position().add(0, e.getBbHeight() + HANG_UP + BLADE, 0);
                    FxParticles.smoke(top.x, top.y, top.z, 0.5, 8, 0x1A1010, 0.5f, 0.02f);
                    FxParticles.embers(top.x, top.y - 1, top.z, 0.4, 8, 0xFF5A20);
                    break;
                }
                // the chain snaps: it falls from where it hung
                float hung = (float) (e.getY() - t.y) + e.getBbHeight() + HANG_UP;
                HUNG.put(p, Math.max(1f, hung));
                Vec3 snap = t.add(0, hung + BLADE * 1.3, 0);
                FxParticles.sparks(snap.x, snap.y, snap.z, 14, 0.3f, 0xFFC080, 0.05f);
            }
            case GIANT -> {
                Vec3 rise = giant(level, p, origin)[0];
                SkillMatter.crater(level, rise, 2.6f, 10, 8, seed);
                FxParticles.dust(level, rise.x, rise.y, rise.z, 3.5f, 24, 0.6f);
                SkillShake.hit(rise, 0.35f, 18, SkillShake.SLAM);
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
            case PILLORY -> {
                if (e == null || dying(e, 0) > 0) break;
                int drop = p.duration(), held = drop + Math.round(p.size());
                Vec3 neck = e.position().add(0, e.getBbHeight() * NECK, 0);
                if (ticks == drop) {
                    // it claps shut on the neck
                    FxParticles.dust(level, e.getX(), e.getY(), e.getZ(), 1.4f, 10, 0.4f);
                    FxParticles.shards(neck.x, neck.y, neck.z, 8, 0.2f, 0xC8A070, 0.08f);
                    FxParticles.flash(neck.x, neck.y, neck.z, 1.2f, mix(c, 0xFFFFFF, 0.3f));
                    SkillShake.hit(neck, 0.2f, 10, SkillShake.SLAM);
                } else if (ticks == held) {
                    // it bursts
                    FxParticles.shards(neck.x, neck.y, neck.z, 16, 0.35f, 0xB08A5A, 0.12f);
                    FxParticles.motesBurst(neck.x, neck.y, neck.z, 16, 0.3f, mix(c, 0xFFFFFF, 0.3f));
                    SkillShake.hit(neck, 0.15f, 10, SkillShake.BLAST);
                } else if (ticks > drop && ticks < held && ticks % 5 == 0) {
                    FxParticles.motes(neck.x, neck.y + 0.2, neck.z, 0.5, 1, c, 0.02f);
                }
            }
            case PORTCULLIS -> {
                if (p.size() < 0.05f) break;
                Vec3 dir = flat(origin, t), side = new Vec3(-dir.z, 0, dir.x);
                float half = p.size() / 2;
                if (ticks == p.duration()) {
                    // it comes down: its spikes bite into the ground the whole way across
                    for (int i = -3; i <= 3; i++) {
                        Vec3 at = t.add(side.scale(half * i / 3.5));
                        FxParticles.dust(level, at.x, at.y, at.z, 0.8f, 4, 0.35f);
                    }
                    FxParticles.sparksAlong(t.x, t.y + 0.1, t.z, side, half, 24, 0.3f, 0xFFD8A0, 0.06f);
                    SkillMatter.debris(level, t, 10, 0.3f, UP, 0.12f, seed, 0, Skins.Look.EARTH);
                    SkillShake.hit(t, 0.3f, 14, SkillShake.SLAM);
                } else if (ticks == p.duration() + GuardianPath.GATE_TICKS && !BROKEN.containsKey(p)) {
                    for (int s = -1; s <= 1; s += 2) {
                        Vec3 post = t.add(side.scale(s * (half + POST)));
                        FxParticles.dust(level, post.x, post.y, post.z, 1.2f, 8, 0.4f);
                    }
                }
            }
            case SEAL -> {
                if (p.size() < 0.5f || e == null || age < p.duration() / 20f - SEAL_BURN || ticks % 2 != 0) break;
                // it smoulders before its time is up
                Vec3 at = e.position().add(sealSpot(p, e, 1, SEAL_LONG * 0.3f));
                FxParticles.embers(at.x, at.y, at.z, 0.06, 1, 0xFFA040);
                if (ticks % 6 == 0) FxParticles.smoke(at.x, at.y + 0.1, at.z, 0.05, 1, 0x3A342C, 0.18f, 0.02f);
            }
            case GRIEVANCE -> {
                if (p.size() > 0.5f) {
                    if (e == null || ticks % 3 != 0) break;
                    // embers drip off the blade over the foe
                    Vec3 blade = e.position().add((r.nextFloat() - 0.5f) * 0.3, e.getBbHeight() + HANG_UP + r.nextFloat() * BLADE, (r.nextFloat() - 0.5f) * 0.3);
                    FxParticles.embers(blade.x, blade.y, blade.z, 0.05, 1, 0xFF5A20);
                    break;
                }
                int fall = p.duration();
                if (ticks == fall) {
                    // it comes down through the foe and into the ground
                    SkillMatter.crater(level, t, 2.2f, 10, 8, seed);
                    FxParticles.dust(level, t.x, t.y, t.z, 3f, 18, 0.5f);
                    FxParticles.fireRing(t.x, t.y + 0.1, t.z, 0.6, 16, 0.4f, 0.2f, 0xFFB060, 0xC02010);
                    FxParticles.sparks(t.x, t.y + 0.5, t.z, 26, 0.5f, 0xFFB070, 0.06f);
                    FxParticles.shockwave(t.x, t.y, t.z, 3.2f, 12, mix(c, 0xFFD0A0, 0.4f), 0.8f);
                    SkillShake.hit(t, 0.45f, 18, SkillShake.SLAM);
                } else if (ticks > fall && ticks < fall + Math.round((STAND + BURN) * 20) && ticks % 3 == 0) {
                    // it smoulders where it stands
                    FxParticles.embers(t.x + (r.nextFloat() - 0.5f) * 0.4, t.y + 0.3 + r.nextFloat() * 2.2, t.z + (r.nextFloat() - 0.5f) * 0.4, 0.05, 1,
                            0xFF6A20);
                    if (ticks % 6 == 0) FxParticles.smoke(t.x, t.y + 0.4, t.z, 0.6, 1, 0x2A2220, 0.45f, 0.03f);
                }
            }
            case GIANT -> {
                Vec3[] at = giant(level, p, origin);
                if (ticks < GuardianPath.GIANT_RISE && ticks % 2 == 0) FxParticles.dust(level, at[0].x, at[0].y, at[0].z, 2.8f, 5, 0.5f);
                int sink = GuardianPath.GIANT_BOTH + 6;
                if (ticks > sink && ticks < p.duration() && ticks % 2 == 0) FxParticles.dust(level, at[0].x, at[0].y, at[0].z, 2.8f, 5, 0.5f);
                int[] when = {GuardianPath.GIANT_LEFT, GuardianPath.GIANT_RIGHT, GuardianPath.GIANT_BOTH};
                for (int i = 0; i < 3; i++) {
                    if (ticks != when[i]) continue;
                    // a fist comes down: the ground breaks under it
                    Vec3 blow = at[i + 1];
                    boolean both = i == 2;
                    SkillMatter.crater(level, blow, both ? 3.2f : 2f, both ? 14 : 9, both ? 10 : 6, seed + i);
                    FxParticles.dust(level, blow.x, blow.y, blow.z, both ? 4.2f : 2.6f, both ? 26 : 14, 0.6f);
                    SkillMatter.debris(level, blow, both ? 14 : 8, 0.35f, UP, 0.16f, seed + 7 + i, 0, Skins.Look.EARTH);
                    FxParticles.shockwave(blow.x, blow.y, blow.z, both ? 4.5f : 2.8f, 12, mix(c, 0xFFFFFF, 0.5f), 0.7f);
                    SkillShake.hit(blow, both ? 0.55f : 0.32f, both ? 22 : 16, SkillShake.SLAM);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case PILLORY -> pillory(pose, buffers, camera, p, e, seed, age, life, time, partial);
            case PORTCULLIS -> portcullis(pose, buffers, p, at, origin, seed, age);
            case SEAL -> seal(pose, buffers, camera, p, e, at, seed, age, life, time, partial);
            case GRIEVANCE -> grievance(pose, buffers, camera, p, e, at, seed, age, life, time, partial);
            case GIANT -> giant(pose, buffers, camera, p, at, origin, seed, age, life, time);
            default -> {}
        }
    }

    // ================================================================ stocks

    private static void pillory(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, long seed, float age,
                                float life, float time, float partial) {
        if (e == null) return;
        int c = p.color();
        float drop = p.duration() / 20f, held = (p.duration() + p.size()) / 20f;
        float h = e.getBbHeight(), w = Math.max(1.7f, e.getBbWidth() * 2.8f);
        Vec3 neck = new Vec3(0, h * NECK, 0);
        float dying = dying(e, partial);
        if (age >= held) {
            // it bursts: splinters of oak and its gold bands thrown off
            if (dying > 0) return;
            float k = age - held, span = Math.max(0.1f, life - held);
            Solids.burst(pose, buffers, OAK, neck, UP, seed, 14, 0.45f + 0.1f * w, k, span);
            Solids.burst(pose, buffers, GOLD, neck, UP, seed + 1, 6, 0.35f + 0.1f * w, k, span);
            float flash = 1 - clamp01(k / 0.3f);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), neck, 0.8f + 2.5f * k, mix(c, 0xFFF6DC, 0.4f), 0.8f * flash,
                    time * 2);
            return;
        }
        float whole = clamp01(age / 0.06f) * (1 - dying);
        if (whole <= 0.01f) return;
        Vec3 f = Vec3.directionFromRotation(0, bodyYaw(e, partial)), r = new Vec3(-f.z, 0, f.x);
        // it comes down out of the sky open, and claps shut on the neck
        float k = clamp01(age / Math.max(0.05f, drop));
        Vec3 fall = new Vec3(0, 4.5 * (1 - k * k), 0);
        float open = 1 - clamp01((age - drop) / 0.06f);
        float plank = Mth.clamp(h * 0.12f, 0.12f, 0.4f), deep = 0.075f, reach = w / 2 + 0.1f;
        Vec3 low = neck.add(fall).subtract(0, plank / 2, 0), high = neck.add(fall).add(0, plank / 2 + 0.45 * open, 0);
        Solids.box(pose, buffers, OAK, low, r.scale(reach), UP.scale(plank / 2), f.scale(deep), whole);
        Solids.box(pose, buffers, OAK, high, r.scale(reach), UP.scale(plank / 2), f.scale(deep), whole);
        // bound in gold
        for (int s = -1; s <= 1; s += 2) {
            for (Vec3 board : new Vec3[]{low, high}) {
                Solids.box(pose, buffers, GOLD, board.add(r.scale(s * reach * 0.62)), r.scale(0.05), UP.scale(plank / 2 + 0.015), f.scale(deep + 0.015),
                        whole);
            }
        }
        // the posts it stands on, a sun of gold on each
        float top = (float) neck.y + plank + 0.2f;
        for (int s = -1; s <= 1; s += 2) {
            Vec3 foot = r.scale(s * (reach + 0.09)).add(fall);
            Solids.box(pose, buffers, OAK, foot.add(0, top / 2, 0), r.scale(0.09), UP.scale(top / 2), f.scale(0.1), whole);
            Vec3 sun = foot.add(0, top + 0.14, 0);
            Solids.ball(pose, buffers, GOLD, sun, 0.1f, time * 0.02f, whole);
            for (int i = 0; i < 8; i++) {
                double a = Mth.TWO_PI * i / 8 + time * 0.02;
                Vec3 out = r.scale(Math.cos(a)).add(UP.scale(Math.sin(a)));
                Solids.spike(pose, buffers, GOLD, sun.add(out.scale(0.07)), sun.add(out.scale(i % 2 == 0 ? 0.25 : 0.17)), 0.06f, 4, 0, whole);
            }
        }
        // a padlock on the seam, once it is shut
        Vec3 lock = neck.add(fall).add(r.scale(reach * 0.8)).add(f.scale(deep + 0.05)).subtract(0, 0.12, 0);
        Solids.box(pose, buffers, IRON, lock, r.scale(0.07), UP.scale(0.075), f.scale(0.035), whole * (1 - open));
        Solids.link(pose, buffers, IRON, lock.add(0, 0.11, 0), UP, 0.15f, 0.11f, 0.025f, 0, whole * (1 - open));
        // the light of the oath on it while it holds
        float pulse = 0.55f + 0.25f * Mth.sin(time * 0.25f);
        Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), neck.add(fall), 0.9f + 0.25f * w, c, 0.3f * pulse * whole, 0);
    }

    // ================================================================ a portcullis

    private static void portcullis(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, Vec3 origin, long seed, float age) {
        Vec3 t = target(p), base = t.subtract(at);
        Vec3 dir = flat(origin, t), side = new Vec3(-dir.z, 0, dir.x);
        float drop = p.duration() / 20f, stand = GuardianPath.GATE_TICKS / 20f, half = p.size() / 2, high = GuardianPath.GATE_HIGH;
        Float broke = BROKEN.get(p);
        float postH = high + 0.9f;
        // the posts heave up out of the ground at once; at the end the grate is hauled up and they sink back
        float rise = SkinFx.easeOut(age / Math.max(0.05f, drop * 0.5f));
        float haul = broke != null ? 0 : smooth((age - drop - stand) / (HAUL * 0.6f));
        float sink = broke != null ? 0 : smooth((age - drop - stand - HAUL * 0.4f) / (HAUL * 0.6f));
        float crumble = broke == null ? 0 : clamp01((age - broke) / BURST);
        float stone = clamp01(age / 0.05f) * (1 - sink) * (1 - crumble);
        Vec3 lift = new Vec3(0, -postH * (1 - rise + sink), 0);
        for (int s = -1; s <= 1; s += 2) {
            Vec3 foot = base.add(side.scale(s * (half + POST))).add(lift);
            Solids.box(pose, buffers, ASHLAR, foot.add(0, postH / 2, 0), side.scale(POST), UP.scale(postH / 2), dir.scale(POST), stone);
            Solids.box(pose, buffers, ASHLAR, foot.add(0, postH + 0.12, 0), side.scale(POST + 0.08), UP.scale(0.12), dir.scale(POST + 0.08), stone);
            if (broke != null) Solids.burst(pose, buffers, ASHLAR, foot.add(0, postH * 0.7, 0), UP, seed + s, 6, 0.5f, age - broke, BURST);
        }
        Vec3 lintel = base.add(lift).add(0, high + 0.55, 0);
        Solids.box(pose, buffers, ASHLAR, lintel, side.scale(half + 2 * POST), UP.scale(0.3), dir.scale(POST * 0.85), stone);
        float barH = high - 0.1f;
        if (broke != null) {
            // torn down: its bars fly apart, the lintel comes down in pieces
            Solids.burst(pose, buffers, ASHLAR, lintel, UP, seed + 5, 10, 0.7f, age - broke, BURST);
            float k = age - broke;
            float burnt = 1 - clamp01((k - BURST * 0.45f) / (BURST * 0.55f));
            RandomSource r = RandomSource.create(seed);
            for (int i = 0; i < BARS; i++) {
                float x = -half + 0.25f + i * (2 * half - 0.5f) / (BARS - 1);
                double way = r.nextBoolean() ? 1 : -1;
                Vec3 v = dir.scale(way * (2.5 + 3 * r.nextDouble())).add(side.scale(x * 0.5)).add(0, 2 + 3 * r.nextDouble(), 0);
                Vec3 mid = base.add(side.scale(x)).add(0, barH / 2, 0).add(v.scale(k)).add(0, -6 * k * k, 0);
                double spin = (r.nextDouble() - 0.5) * 10 * k;
                Vec3 axis = UP.scale(Math.cos(spin)).add(dir.scale(Math.sin(spin) * way));
                Solids.sweep(pose, buffers, GRATE, new Vec3[]{mid.subtract(axis.scale(barH / 2)), mid.add(axis.scale(barH / 2))}, new float[]{0.06f, 0.06f},
                        4, 0, Mth.PI / 4, 1, 1, new float[]{burnt, burnt});
            }
            return;
        }
        // the grate: it drops into place, and at the end it is hauled up and gone
        float k = clamp01(age / Math.max(0.05f, drop));
        float gy = high * (1 - k * k) + high * 1.05f * haul;
        float grate = clamp01(age / 0.05f) * (1 - haul);
        if (grate <= 0.01f) return;
        for (int i = 0; i < BARS; i++) {
            float x = -half + 0.25f + i * (2 * half - 0.5f) / (BARS - 1);
            Vec3 foot = base.add(side.scale(x)).add(0, gy, 0);
            Solids.box(pose, buffers, GRATE, foot.add(0, barH / 2, 0), side.scale(0.05), UP.scale(barH / 2), dir.scale(0.05), grate);
            Solids.spike(pose, buffers, GRATE, foot.add(0, 0.05, 0), foot.add(0, -0.32, 0), 0.11f, 4, Mth.PI / 4, grate);
        }
        for (int j = 0; j < 6; j++) {
            float y = gy + 0.4f + j * (barH - 0.6f) / 5;
            Solids.box(pose, buffers, GRATE, base.add(0, y, 0), side.scale(half - 0.15f), UP.scale(0.045f), dir.scale(0.075f), grate);
        }
    }

    // ================================================================ seals

    /**
     * Where a seal sticks on its creature, from its feet: {@code along} on down the paper from its middle. Turned with
     * the creature's body.
     */
    private static Vec3 sealSpot(SkillFxPayload p, Entity e, float partial, float along) {
        float[] s = STUCK.computeIfAbsent(p, k -> new float[]{0, 0.6f, 0});
        Vec3 f = Vec3.directionFromRotation(0, bodyYaw(e, partial)), r = new Vec3(-f.z, 0, f.x);
        Vec3 out = f.scale(Mth.cos(s[0])).add(r.scale(Mth.sin(s[0])));
        Vec3 tangent = UP.cross(out).normalize();
        Vec3 down = UP.scale(-Mth.cos(s[2])).add(tangent.scale(Mth.sin(s[2])));
        return out.scale(e.getBbWidth() / 2 + 0.04).add(0, e.getBbHeight() * s[1], 0).add(down.scale(along));
    }

    private static void seal(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, long seed,
                             float age, float life, float time, float partial) {
        int c = p.color();
        int light = mix(c, 0xFFFFFF, 0.25f);
        if (p.size() < 0.5f) {
            // burnt away: scraps of the paper thrown off, its three runes flying out of it and fading
            Vec3 o = target(p).subtract(at);
            Solids.burst(pose, buffers, PAPER, o, null, seed, 9, 0.28f, age, life);
            float k = clamp01(age / life);
            for (int i = 0; i < RUNES.length; i++) {
                double a = Mth.TWO_PI * i / RUNES.length + seed % 7;
                Vec3 to = o.add(Math.cos(a) * 0.9 * SkinFx.easeOut(k), 0.4 + 0.5 * k, Math.sin(a) * 0.9 * SkinFx.easeOut(k));
                Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(RUNES[i]), to, 0.16f + 0.2f * k, light, 1.2f * (1 - k), 0);
            }
            Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), o, 0.9f, c, 0.6f * (1 - k), 0);
            return;
        }
        if (e == null) return;
        float flight = GuardianPath.SEAL_FLIGHT / 20f;
        float[] stuck = STUCK.computeIfAbsent(p, k -> new float[]{0, 0.6f, 0});
        Vec3 f = Vec3.directionFromRotation(0, bodyYaw(e, partial)), r = new Vec3(-f.z, 0, f.x);
        Vec3 out = f.scale(Mth.cos(stuck[0])).add(r.scale(Mth.sin(stuck[0])));
        Vec3 tangent = UP.cross(out).normalize();
        Vec3 down = UP.scale(-Mth.cos(stuck[2])).add(tangent.scale(Mth.sin(stuck[2])));
        Vec3 across = tangent.scale(Mth.cos(stuck[2])).add(UP.scale(Mth.sin(stuck[2])));
        Vec3 spot = sealSpot(p, e, partial, 0);
        Vec3 centre = spot, face = out;
        float flutter = 0.04f + 0.03f * Mth.sin(time * 0.4f + seed % 11);
        if (age < flight) {
            // thrown from the warden's hand, turning over as it flies
            float k = age / flight;
            Vec3 hand = target(p).subtract(at);
            centre = hand.lerp(spot, k).add(0, 0.35 * Math.sin(Math.PI * k), 0);
            double spin = (1 - k) * 9;
            Vec3 along = spot.subtract(hand).normalize();
            Vec3 a0 = along.cross(UP);
            a0 = a0.lengthSqr() < 1.0e-6 ? tangent : a0.normalize();
            Vec3 b0 = a0.cross(along);
            face = a0.scale(Math.cos(spin)).add(b0.scale(Math.sin(spin)));
            down = along.scale(-0.3).add(face.cross(along).normalize().scale(-0.95)).normalize();
            across = face.cross(down).normalize();
            flutter = 0.06f;
        }
        // the paper, its foot lifting off the body as the air takes it; burning up from its foot before its time is up
        float burnt = clamp01((age - (p.duration() / 20f - SEAL_BURN)) / SEAL_BURN);
        int n = 4;
        Vec3[] path = new Vec3[n + 1], wide = new Vec3[n + 1];
        float[] w = new float[n + 1], al = new float[n + 1];
        Vec3 top = centre.subtract(down.scale(SEAL_LONG / 2));
        for (int i = 0; i <= n; i++) {
            float q = i / (float) n;
            path[i] = top.add(down.scale(SEAL_LONG * q)).add(face.scale(flutter * q * q));
            wide[i] = across;
            w[i] = SEAL_WIDE;
            al[i] = clamp01(((1 - burnt) * 1.15f - q) * 6 + 0.5f);
        }
        Solids.band(pose, buffers, PAPER, path, wide, w, 0.012f, 2, al);
        // its runes, glowing
        for (int j = 0; j < RUNES.length; j++) {
            float q = 0.2f + 0.3f * j;
            float alpha = clamp01(((1 - burnt) * 1.15f - q) * 6 + 0.5f) * (0.85f + 0.15f * Mth.sin(time * 0.3f + j));
            Vec3 mid = top.add(down.scale(SEAL_LONG * q)).add(face.scale(flutter * q * q + 0.012));
            sheet(pose, buffers, RUNES[j], mid, across.scale(0.07), down.scale(0.07), light, alpha);
        }
        Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), centre.add(face.scale(0.05)), 0.45f, c,
                0.3f * (1 - burnt), 0);
    }

    /** A picture of light laid on a face: {@code across} and {@code along} are half its sides. */
    private static void sheet(PoseStack pose, MultiBufferSource buffers, ResourceLocation tex, Vec3 centre, Vec3 across, Vec3 along, int rgb, float alpha) {
        if (alpha <= 0.004f) return;
        var out = buffers.getBuffer(ModRenderTypes.lightTexture(tex));
        var m = pose.last().pose();
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        Vec3 a0 = centre.subtract(across).subtract(along), a1 = centre.add(across).subtract(along);
        Vec3 a2 = centre.add(across).add(along), a3 = centre.subtract(across).add(along);
        Skins.vertex(out, m, a0.x, a0.y, a0.z, 0, 0, r, g, b, alpha);
        Skins.vertex(out, m, a1.x, a1.y, a1.z, 1, 0, r, g, b, alpha);
        Skins.vertex(out, m, a2.x, a2.y, a2.z, 1, 1, r, g, b, alpha);
        Skins.vertex(out, m, a3.x, a3.y, a3.z, 0, 1, r, g, b, alpha);
    }

    // ================================================================ a hanging sword

    private static void grievance(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, long seed,
                                  float age, float life, float time, float partial) {
        int c = p.color();
        int ember = mix(c, 0xC02010, 0.4f);
        if (p.size() > 0.5f) {
            // hung over the foe on a chain lost in the air above, swaying, and following it
            if (e == null) return;
            float whole = clamp01(age / 0.15f) * (1 - dying(e, partial));
            if (whole <= 0.01f) return;
            float in = SkinFx.easeOut(age / 0.35f);
            Vec3 up = new Vec3(0.06 * Mth.sin(time * 0.12f), 1, 0.05 * Mth.cos(time * 0.09f)).normalize();
            Vec3 tip = new Vec3(0, e.getBbHeight() + HANG_UP + 1.6 * (1 - in), 0);
            double turn = time * 0.01 + seed % 5;
            Vec3 across = new Vec3(Math.cos(turn), 0, Math.sin(turn));
            Solids.sword(pose, buffers, BLACK, HILT, tip, up, across, BLADE, BLADE_W, whole);
            Vec3 top = tip.add(up.scale(BLADE * 1.26 + BLADE_W * 0.34));
            for (int k = 0; k < 3; k++) {
                SkillWorldFx.chain(pose, buffers, IRON, new Vec3[]{top.add(0, 2.0 * k, 0), top.add(0, 2.0 * (k + 1), 0)}, 0.2f, whole * (1 - 0.33f * k));
            }
            Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), tip.add(up.scale(BLADE * 0.5)), 1.7f, ember,
                    0.35f * whole, 0);
            return;
        }
        // the chain snapped: it falls point first, goes in to the hilt's shadow, stands smouldering and burns away
        Vec3 spot = target(p).subtract(at);
        float fall = Math.max(0.05f, p.duration() / 20f);
        float hung = HUNG.getOrDefault(p, 4f);
        float k = clamp01(age / fall);
        float tipY = hung - (hung + BURY) * k * k;
        float whole = 1 - clamp01((age - fall - STAND) / BURN);
        double turn = seed % 5;
        Vec3 across = new Vec3(Math.cos(turn), 0, Math.sin(turn));
        Vec3 tip = spot.add(0, tipY, 0);
        Solids.sword(pose, buffers, BLACK, HILT, tip, UP, across, BLADE, BLADE_W, whole);
        // what is left of its chain comes down after it and slumps
        float slump = clamp01((age - fall) / 0.35f);
        if (slump < 1) {
            Vec3 top = tip.add(0, BLADE * 1.26 + BLADE_W * 0.34, 0);
            Vec3 end = top.add(across.scale(1.2 * slump)).add(0, 1.8 * (1 - slump), 0);
            SkillWorldFx.chain(pose, buffers, IRON, new Vec3[]{top, end}, 0.2f, 1 - slump);
        }
        if (age >= fall) {
            float flash = 1 - clamp01((age - fall) / 0.4f);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), spot.add(0, 0.6, 0), 1.6f + 2.4f * (1 - flash),
                    mix(c, 0xFFD0A0, 0.4f), 0.9f * flash, time * 2);
            SkinFx.scorch(pose, buffers, spot.add(0, 0.03, 0), 1.6f, 0.8f * whole, seed);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), spot.add(0, 0.5, 0), 1.6f, ember, 0.5f * whole, 0);
        }
    }

    // ================================================================ a stone giant

    /** Where a stone giant rises, where its left fist, its right and both together come down (on the ground). */
    private static Vec3[] giant(ClientLevel level, SkillFxPayload p, Vec3 origin) {
        return GIANTS.computeIfAbsent(p, k -> {
            Vec3 slam = target(p);
            Vec3 fwd = flat(origin, slam);
            return new Vec3[]{ArtFx.ground(level, origin.subtract(fwd.scale(GuardianPath.GIANT_BACK))),
                    ArtFx.ground(level, GuardianPath.giantBlow(origin, fwd, -1)), ArtFx.ground(level, GuardianPath.giantBlow(origin, fwd, 1)), slam};
        });
    }

    /** Up from 0 to 1 over the ticks from {@code from} to {@code to}. */
    private static float ramp(float ticks, float from, float to) {
        return smooth((ticks - from) / (to - from));
    }

    /** 1 about a blow at {@code at}: leaning into it as the fist goes up, back again after. */
    private static float bump(float ticks, int at) {
        return ramp(ticks, at - 7, at) * (1 - ramp(ticks, at + 4, at + 11));
    }

    /** Where a fist of the giant is ({@code side} -1 its left, 1 its right), {@code ticks} in: raised, brought down, and back. */
    private static Vec3 fist(int side, float ticks, Vec3 shoulder, Vec3 fwd, Vec3 right, Vec3 own, Vec3 slam) {
        Vec3 rest = shoulder.add(fwd.scale(1.7)).add(0, -2.3, 0).add(right.scale(side * 0.3));
        Vec3 raised = shoulder.add(fwd.scale(0.7)).add(0, 2.1, 0).add(right.scale(side * 0.5));
        Vec3 high = shoulder.add(fwd.scale(0.3)).add(0, 2.8, 0).add(right.scale(-side * 0.9));
        int strike = side < 0 ? GuardianPath.GIANT_LEFT : GuardianPath.GIANT_RIGHT, both = GuardianPath.GIANT_BOTH;
        Vec3 blow = own.add(0, FIST, 0), together = slam.add(right.scale(side * 0.8)).add(0, FIST, 0);
        Vec3 at = rest;
        at = at.lerp(raised, ramp(ticks, strike - 7, strike - 2));
        float down = clamp01((ticks - (strike - 2)) / 2f);
        at = at.lerp(blow, down * down);
        at = at.lerp(rest, ramp(ticks, strike + 5, strike + 12));
        at = at.lerp(high, ramp(ticks, both - 9, both - 2));
        float slamDown = clamp01((ticks - (both - 2)) / 2f);
        return at.lerp(together, slamDown * slamDown);
    }

    private static void giant(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, Vec3 at, Vec3 origin, long seed,
                              float age, float life, float time) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        Vec3[] pts = giant(level, p, origin);
        Vec3 fwd = flat(origin, target(p)), right = new Vec3(-fwd.z, 0, fwd.x);
        float ticks = age * 20;
        int both = GuardianPath.GIANT_BOTH;
        // up out of the ground behind the colossus, and back down into it once it is done
        float up = SkinFx.easeOut(ticks / GuardianPath.GIANT_RISE);
        float down = ramp(ticks, both + 6, p.duration());
        Vec3 drop = new Vec3(0, -GIANT_TALL * (1 - up + down * down), 0);
        float whole = clamp01(age / 0.05f) * (1 - clamp01((age - life + 0.25f) / 0.25f));
        if (whole <= 0.01f) return;
        float lean = 1.2f * bump(ticks, GuardianPath.GIANT_LEFT) + 1.2f * bump(ticks, GuardianPath.GIANT_RIGHT) + 2.3f * bump(ticks, both);
        Vec3 root = pts[0].subtract(at).add(drop);
        Vec3 hips = root.add(0, 1.3, 0), chest = root.add(0, 3.2, 0).add(fwd.scale(lean * 0.35));
        Vec3 head = root.add(0, 5.2, 0).add(fwd.scale(0.25 + lean * 0.8));
        // a body of boulders with fire in its seams
        Solids.ball(pose, buffers, SEAM, chest, 1.45f, time * 0.01f, whole);
        Solids.boulder(pose, buffers, ROCK, hips, 1.5f, seed, 0, whole);
        Solids.boulder(pose, buffers, ROCK, chest, 1.75f, seed + 1, 0.3f, whole);
        Solids.boulder(pose, buffers, ROCK, chest.add(fwd.scale(0.75)).add(0, 0.35, 0), 1.15f, seed + 2, 0.6f, whole);
        Solids.ball(pose, buffers, SEAM, chest.lerp(head, 0.62), 0.55f, 0, whole);
        Solids.boulder(pose, buffers, ROCK, head, 0.82f, seed + 3, 0.2f, whole);
        // its eyes, burning
        Vec3 look = fwd.scale(0.95).add(0, -0.25 * lean / 2.3, 0).normalize();
        for (int s = -1; s <= 1; s += 2) {
            Vec3 eye = head.add(look.scale(0.66)).add(right.scale(s * 0.27)).add(0, 0.12, 0);
            Solids.ball(pose, buffers, HOT, eye, 0.09f, 0, whole);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.lightTexture(SkillWorldFx.GLOW), eye, 0.35f, 0xFFA030, 0.8f * whole, 0);
        }
        // shoulders, arms and fists
        Vec3 slam = pts[3].subtract(at);
        for (int s = -1; s <= 1; s += 2) {
            Vec3 shoulder = chest.add(0, 1.05, 0).add(right.scale(s * 2.05)).add(fwd.scale(lean * 0.15));
            Vec3 own = pts[s < 0 ? 1 : 2].subtract(at);
            Vec3 hand = fist(s, ticks, shoulder, fwd, right, own, slam);
            // while it rises and sinks its fists go with it
            if (ticks < GuardianPath.GIANT_RISE + 2 || down > 0) hand = hand.add(0, ticks < GuardianPath.GIANT_RISE + 2 ? 0 : drop.y * 0.4, 0);
            arm(pose, buffers, shoulder, hand, right.scale(s).add(0, 0.6, 0).subtract(fwd.scale(0.3)), seed + 10 + s, whole);
            Solids.ball(pose, buffers, SEAM, shoulder, 0.75f, 0, whole);
            Solids.boulder(pose, buffers, ROCK, shoulder, 1.0f, seed + 20 + s, 0.4f * s, whole);
            Solids.ball(pose, buffers, SEAM, hand, 0.66f, 0, whole);
            Solids.boulder(pose, buffers, ROCK, hand, 0.95f, seed + 30 + s, 0.8f * s, whole);
        }
    }

    /** An arm of rock from the shoulder to the fist, its elbow bent out the way {@code out} says when it is not at full reach. */
    private static void arm(PoseStack pose, MultiBufferSource buffers, Vec3 shoulder, Vec3 fist, Vec3 out, long seed, float whole) {
        double len = shoulder.distanceTo(fist);
        if (len < 1.0e-3) return;
        Vec3 along = fist.subtract(shoulder).scale(1 / len);
        Vec3 bend = out.subtract(along.scale(out.dot(along)));
        bend = bend.lengthSqr() < 1.0e-6 ? UP : bend.normalize();
        double lift = len < 2 * ARM ? Math.sqrt(ARM * ARM - len * len / 4) : 0;
        Vec3 elbow = shoulder.lerp(fist, 0.5).add(bend.scale(lift));
        float[] al = {whole, whole};
        Solids.sweep(pose, buffers, ROCK, new Vec3[]{shoulder, elbow}, new float[]{0.62f, 0.5f}, 6, 0.08f, seed % 5, 1, 0.6f, al);
        Solids.sweep(pose, buffers, ROCK, new Vec3[]{elbow, fist}, new float[]{0.48f, 0.58f}, 6, -0.08f, seed % 3, 1, 0.6f, al);
        Solids.ball(pose, buffers, SEAM, elbow, 0.5f, 0, whole);
        Solids.boulder(pose, buffers, ROCK, elbow, 0.64f, seed + 2, 0.5f, whole);
    }

    private GuardianPathFx() {}
}
