package com.beyondsolo.client.skill;

import com.beyondsolo.client.render.ModRenderTypes;
import com.beyondsolo.network.SkillFxPayload;
import com.beyondsolo.skill.WarriorPath;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.client.skill.SkillWorldFx.mix;

/**
 * The warrior subclasses' things, made solid: plates of the bloodrager's own blood hardened over them, javelins thrown
 * from the ranks behind the warlord, a ring of swords standing round the blademaster's foe, a creature swung round by
 * its feet by the juggernaut, and (drawn by {@link SkillMatter}) a slab of the ground the worldbreaker tears up and
 * brings down. Drawn for {@link SkillWorldFx} like {@link GuardianFx}: positions are relative to the pose's origin,
 * which sits at {@code at}.
 */
final class WarriorPathFx {
    private static final Vec3 UP = new Vec3(0, 1, 0);

    /**
     * The pieces of a mail, in the order they go on (the last on is the first knocked off): lames round the trunk from the
     * waist up, each one's lower edge standing out over the one below, three over each shoulder and a gorget. Only on
     * the trunk and shoulders, which do not swing as it walks.
     */
    private static final int LAMES = 5, SHOULDER = 3, PIECES = LAMES + 2 * SHOULDER + 1;
    /** How much further out the mail stands over worn armour. */
    private static final float OVER_ARMOUR = 0.08f;

    /** A piece of a mail: the points along its middle, the way across it at each, and how wide it is. */
    private record Piece(Vec3[] path, Vec3[] across, float width) {}

    /** Seconds the plates take to go on, and a plate knocked off takes to fall away. */
    private static final float DON = 0.45f, FALL = 0.6f;

    /** A mail as blows take it: its most absorption seen, how many plates are still on, and each knocked-off plate's fall. */
    private static final class Mail {
        float most;
        int on = PIECES;
        /** When each plate was knocked off (seconds in, or -1), where the body stood then and which way it faced. */
        final float[] knocked = new float[PIECES], facing = new float[PIECES];
        final Vec3[] where = new Vec3[PIECES];

        Mail() {
            java.util.Arrays.fill(knocked, -1);
        }
    }

    private static final Map<SkillFxPayload, Mail> MAILS = new WeakHashMap<>();

    /** A javelin: its length, how deep it goes in, how long it stands there and takes to sink away. */
    private static final float JAVELIN = 2.1f, BURY = 0.45f, STAND = 3f, SINK = 0.5f;
    private static final Solids.Mat ASH = new Solids.Mat(Solids.BARK, false, 0xA88458);
    private static final Solids.Mat HILT = new Solids.Mat(Solids.METAL, false, 0x4E443A);

    /** Seconds a sword stays in the creature it flew into. */
    private static final float STUCK = 0.35f;

    /** Seconds a creature let go of tumbles at most before it is drawn upright again (if its crash never came). */
    private static final float TUMBLE = 2.5f;

    /** A creature being swung by a juggernaut (whose id is {@code holder}): from where round them, let go where, since when. */
    private record Swung(float start, double from, double to, int holder) {}

    private static final Map<Integer, Swung> SWUNG = new HashMap<>();
    /** The creatures whose drawing is turned now, innermost last: each is turned back once it is drawn. */
    private static final Deque<Entity> TILTED = new ArrayDeque<>();

    /** Seconds the effect lives. */
    static float life(SkillFxPayload p) {
        float lasting = p.duration() / 20f;
        return switch (p.kind()) {
            case MAIL -> p.size() < 0 ? 1.1f : lasting + 0.3f;
            case JAVELIN -> lasting + STAND + SINK;
            case SWORDS -> (p.duration() + WarriorPath.CIRCLE_TEAR + (WarriorPath.CIRCLE_SWORDS - 1) * WarriorPath.CIRCLE_GAP) / 20f + STUCK + 0.05f;
            case SWING -> p.duration() == 0 ? 1.1f : lasting + TUMBLE;
            case HEAVE -> lasting + 0.9f;
            default -> 1;
        };
    }

    private static Vec3 target(SkillFxPayload p) {
        return new Vec3(p.x(), p.y(), p.z());
    }

    private static Solids.Mat blood(int c) {
        return new Solids.Mat(Solids.CRYSTAL, false, mix(c, 0x4A0008, 0.45f));
    }

    private static Solids.Mat steel(int c) {
        return new Solids.Mat(Solids.METAL, false, mix(c, 0xB8C0CC, 0.75f));
    }

    static void clear() {
        SWUNG.clear();
        TILTED.clear();
        MAILS.clear();
    }

    static void start(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, long seed) {
        int c = p.color();
        Vec3 t = target(p);
        switch (p.kind()) {
            case MAIL -> {
                if (p.size() > 0.5f) {
                    // the blood let out of them, drawn back over them
                    if (e != null) FxParticles.drops(e.getX(), e.getY() + 1.1, e.getZ(), 16, 0.22f, 0x9A0A18);
                    break;
                }
                // they burst off: shards and blood everywhere, a crack of it
                boolean broken = p.size() < -1.5f;
                FxParticles.drops(t.x, t.y + 1.1, t.z, broken ? 46 : 30, 0.5f, 0xA00C1C);
                FxParticles.smoke(t.x, t.y + 1, t.z, 0.8, 8, 0x5A0A10, 0.5f, 0.02f);
                FxParticles.flash(t.x, t.y + 1.1, t.z, broken ? 1.8f : 1.3f, mix(c, 0xFFFFFF, 0.3f));
                FxParticles.shockwave(t.x, t.y, t.z, 4.5f, 12, c, 0.5f);
                SkillShake.hit(t, broken ? 0.45f : 0.3f, 10, SkillShake.BLAST);
            }
            case SWING -> {
                if (e == null) break;
                if (p.duration() > 0) {
                    ClientLevel lv = Minecraft.getInstance().level;
                    SWUNG.put(e.getId(), new Swung(lv == null ? 0 : lv.getGameTime(), p.size(), p.z(), SkillWorldFx.holderId(p)));
                    break;
                }
                // it comes down: the swing is over, and the ground caves under it
                SWUNG.remove(e.getId());
                SkillMatter.crater(level, t, 2.4f, 8, 5, seed);
                FxParticles.dust(level, t.x, t.y, t.z, 2.6f, 14, 0.45f);
                FxParticles.shockwave(t.x, t.y, t.z, 3.2f, 12, mix(c, 0xFFFFFF, 0.5f), 0.5f);
                SkillShake.hit(t, 0.6f, 16, SkillShake.SLAM);
            }
            case HEAVE -> {
                // the ground breaks open where it is torn up, and the slab comes up out of it
                Vec3 tear = tearAt(p, origin);
                SkillMatter.crater(level, tear, 1.8f, 7, 3, seed);
                SkillMatter.heave(level, tear, t, WarriorPath.HEAVE_LIFT, WarriorPath.HEAVE_FALL, seed);
                FxParticles.dust(level, tear.x, tear.y, tear.z, 2.4f, 12, 0.4f);
                SkillShake.hit(tear, 0.3f, 12, SkillShake.SLAM);
            }
            default -> {}
        }
    }

    /** Where a heave tears the ground up: {@code size} before where the worldbreaker stood, towards where it comes down. */
    private static Vec3 tearAt(SkillFxPayload p, Vec3 origin) {
        Vec3 t = target(p);
        Vec3 d = new Vec3(t.x - origin.x, 0, t.z - origin.z);
        d = d.lengthSqr() < 1.0e-6 ? Vec3.ZERO : d.normalize();
        return origin.add(d.scale(p.size()));
    }

    /** Called every tick it lives: a creature swung round is kept on its circle, the plates of a mail are knocked off. */
    static void tick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, Vec3 origin, float yaw, long seed, float age) {
        int c = p.color();
        Vec3 t = target(p);
        switch (p.kind()) {
            case MAIL -> {
                if (p.size() < 0.5f || !(e instanceof LivingEntity body)) break;
                Mail mail = MAILS.computeIfAbsent(p, k -> new Mail());
                float abs = body.getAbsorptionAmount();
                mail.most = Math.max(mail.most, abs);
                if (age < DON + 0.25f || mail.most <= 0) break;
                int keep = Mth.clamp(Mth.ceil(PIECES * abs / mail.most), 0, PIECES);
                float scale = body.getBbHeight() / 1.8f;
                Vec3 f = Vec3.directionFromRotation(0, body.yBodyRot), r = new Vec3(-f.z, 0, f.x);
                for (int i = keep; i < mail.on; i++) {
                    // struck off: it cracks as it comes away, and falls (drawn in mail())
                    mail.knocked[i] = age;
                    mail.where[i] = body.position();
                    mail.facing[i] = body.yBodyRot;
                    Vec3[] path = piece(i, f, r, scale, armoured(body)).path();
                    for (int j = 0; j < path.length; j += 6) {
                        Vec3 at = body.position().add(path[j]);
                        FxParticles.shards(at.x, at.y, at.z, 2, 0.12f, mix(c, 0x5A0008, 0.3f), 0.06f);
                        FxParticles.drops(at.x, at.y, at.z, 2, 0.12f, 0x9A0A18);
                    }
                }
                mail.on = Math.min(mail.on, keep);
            }
            case JAVELIN -> {
                if (!GuardianFx.moment(age, p.duration() / 20f)) break;
                FxParticles.dust(level, t.x, t.y, t.z, 0.9f, 4, 0.25f);
                SkillMatter.debris(level, t, 2, 0.22f, null, 0.1f, seed, 0, null);
                SkillShake.hit(t, 0.1f, 7, SkillShake.BLAST);
            }
            case SWORDS -> swordsTick(level, p, e, seed, age);
            case SWING -> {
                if (p.duration() == 0 || !(e instanceof LivingEntity swung)) break;
                float ticks = age * 20;
                if (ticks > WarriorPath.SWING_TICKS) break;
                Entity holder = level.getEntity(SkillWorldFx.holderId(p));
                if (holder == null) break;
                // the server moves it only every few ticks as others see it: kept on its circle here, smooth
                double ang = WarriorPath.swingAngle(p.size(), p.z(), ticks);
                double radius = WarriorPath.swingRadius(swung);
                Vec3 spot = holder.position().add(Math.cos(ang) * radius, WarriorPath.swingLift(swung), Math.sin(ang) * radius);
                swung.setPos(spot.x, spot.y, spot.z);
                if (Math.floorMod((int) ticks, 2) == 0) FxParticles.dust(level, spot.x, holder.getY(), spot.z, 0.6f, 2, 0.3f);
            }
            case HEAVE -> {
                float lands = p.duration() / 20f;
                Vec3 tear = tearAt(p, origin);
                BlockPos g = SkillMatter.ground(level, tear);
                if (age < lands && g != null) {
                    // clods and grit falling off it as it goes up and over
                    BlockState state = level.getBlockState(g);
                    BlockPos lg = SkillMatter.ground(level, t);
                    Vec3 foot = new Vec3(tear.x, g.getY() + 1 - 0.4, tear.z), land = new Vec3(t.x, (lg != null ? lg.getY() + 1 : t.y) + 0.42, t.z);
                    Vec3 at = SkillMatter.heaveCentre(foot, land, WarriorPath.HEAVE_LIFT, WarriorPath.HEAVE_FALL, age * 20);
                    for (int i = 0; i < 4; i++) {
                        level.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, state), at.x + FxParticles.rnd(1.1), at.y - 0.3, at.z + FxParticles.rnd(0.8),
                                0, -0.1, 0);
                    }
                } else if (GuardianFx.moment(age, lands)) {
                    // brought down: the ground caves in under it and everything round is thrown up
                    SkillMatter.crater(level, t, (float) WarriorPath.HEAVE_RADIUS, 11, 6, seed + 1);
                    FxParticles.dust(level, t.x, t.y, t.z, 4.2f, 20, 0.6f);
                    FxParticles.shockwave(t.x, t.y, t.z, (float) WarriorPath.HEAVE_RADIUS + 0.8f, 14, mix(c, 0xFFE0B0, 0.5f), 0.6f);
                    FxParticles.flash(t.x, t.y + 0.4, t.z, 2.2f, c);
                    FxParticles.embers(t.x, t.y + 0.3, t.z, 1.5, 18, c);
                    SkillShake.hit(t, 0.85f, 22, SkillShake.SLAM);
                }
            }
            default -> {}
        }
    }

    static void render(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, Vec3 origin,
                       float yaw, long seed, Skins.Look look, float age, float life, float time, float partial, boolean self) {
        switch (p.kind()) {
            case MAIL -> {
                if (p.size() < 0) mailBurst(pose, buffers, p, at, seed, age, life);
                else mail(pose, buffers, camera, p, e, at, age, life, time, partial, self);
            }
            case JAVELIN -> javelin(pose, buffers, p, at, origin, yaw, seed, age);
            case SWORDS -> swords(pose, buffers, camera, p, e, at, look, seed, age, time);
            default -> {}
        }
    }

    // ================================================================ blood mail

    private static boolean armoured(LivingEntity body) {
        return !body.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty();
    }

    /** Piece {@code i} of a mail on a body {@code scale} times 1.8 tall facing {@code f} (its right {@code r}), from its feet. */
    private static Piece piece(int i, Vec3 f, Vec3 r, float scale, boolean armoured) {
        float out = armoured ? OVER_ARMOUR : 0;
        if (i < LAMES || i == PIECES - 1) {
            // a band round the trunk (a rounded box), or round the neck flaring up for the gorget
            boolean gorget = i == PIECES - 1;
            double y = gorget ? 1.47 : 0.9 + 0.13 * i, hw = (gorget ? 0.16 : 0.275) + out, hd = (gorget ? 0.14 : 0.16) + out;
            int n = 24;
            Vec3[] path = new Vec3[n + 1], across = new Vec3[n + 1];
            for (int k = 0; k <= n; k++) {
                double t = Mth.TWO_PI * k / n, c = Math.cos(t), sn = Math.sin(t);
                double x = hd * Math.signum(c) * Math.sqrt(Math.abs(c)), z = hw * Math.signum(sn) * Math.sqrt(Math.abs(sn));
                Vec3 normal = f.scale(x * x * x / (hd * hd * hd * hd)).add(r.scale(z * z * z / (hw * hw * hw * hw)));
                normal = normal.lengthSqr() < 1.0e-12 ? Vec3.ZERO : normal.normalize();
                path[k] = f.scale(x).add(r.scale(z)).add(0, y, 0).scale(scale);
                across[k] = gorget ? UP.add(normal.scale(0.45)) : UP.subtract(normal.scale(0.3));
            }
            return new Piece(path, across, (gorget ? 0.11f : 0.16f) * scale);
        }
        // a lame arched over a shoulder from front to back, each further out and down the arm than the one before
        int j = (i - LAMES) % SHOULDER;
        Vec3 o = r.scale(i - LAMES < SHOULDER ? -1 : 1);
        double a = Math.toRadians(12 + 27 * j), rad = 0.22 - 0.014 * j + out;
        Vec3 pivot = o.scale(0.36).add(0, 1.33, 0);
        Vec3 d = UP.scale(Math.cos(a)).add(o.scale(Math.sin(a))), da = UP.scale(-Math.sin(a)).add(o.scale(Math.cos(a)));
        int n = 8;
        Vec3[] path = new Vec3[n + 1], across = new Vec3[n + 1];
        for (int k = 0; k <= n; k++) {
            double phi = Math.toRadians(-62 + 124.0 * k / n);
            path[k] = pivot.add(d.scale(rad * Math.cos(phi))).add(f.scale(rad * Math.sin(phi))).scale(scale);
            across[k] = da;
        }
        return new Piece(path, across, 0.15f * scale);
    }

    private static void mail(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at, float age,
                             float life, float time, float partial, boolean self) {
        if (!(e instanceof LivingEntity body)) return;
        int c = p.color();
        Solids.Mat blood = blood(c);
        Mail mail = MAILS.get(p);
        int on = mail == null ? PIECES : mail.on;
        float scale = body.getBbHeight() / 1.8f;
        boolean armoured = armoured(body);
        float yaw = Mth.rotLerp(partial, body.yBodyRotO, body.yBodyRot);
        Vec3 f = Vec3.directionFromRotation(0, yaw), r = new Vec3(-f.z, 0, f.x);
        float off = Mth.clamp((life - age) / 0.15f, 0, 1);
        for (int i = on; mail != null && i < PIECES; i++) {
            // knocked off: the plate comes away whole where the body stood, bursts outward a little and drops, and is gone
            float since = age - mail.knocked[i];
            if (mail.knocked[i] < 0 || since >= FALL || self && i >= LAMES) continue;
            float k = since / FALL;
            Vec3 kf = Vec3.directionFromRotation(0, mail.facing[i]);
            Piece pc = piece(i, kf, new Vec3(-kf.z, 0, kf.x), scale, armoured);
            Vec3 o = mail.where[i].subtract(at);
            double out = 1 + 0.45 * k, drop = 3.2 * since * since;
            float gone = Mth.clamp((k - 0.45f) / 0.55f, 0, 1);
            gone = gone * gone * (3 - 2 * gone);
            Vec3[] path = new Vec3[pc.path().length];
            float[] width = new float[path.length], presence = new float[path.length];
            for (int j = 0; j < path.length; j++) {
                Vec3 pt = pc.path()[j];
                path[j] = o.add(pt.x * out, Math.max(0.03, pt.y - drop), pt.z * out);
                width[j] = pc.width();
                presence[j] = (1 - gone) * (self ? 0.6f : 1);
            }
            Solids.band(pose, buffers, blood, path, pc.across(), width, 0.045f * scale, 2.5f, presence);
        }
        for (int i = 0; i < on; i++) {
            // seen from inside: only the lames round the trunk below their eyes, and only while they close in (the body
            // itself is not drawn there, so lames left on would stand round the eyes as a tube)
            if (self && i >= LAMES) continue;
            float k = SkinFx.easeOut(Mth.clamp((age - 0.03f - i * 0.03f) / 0.16f, 0, 1));
            float shown = self ? 4 * k * (1 - k) : 1;
            if (k <= 0 || shown <= 0.01f) continue;
            Piece pc = piece(i, f, r, scale, armoured);
            // they close in on the body from further out as they harden
            float wide = 1 + (1 - k) * 0.7f;
            Vec3[] path = new Vec3[pc.path().length];
            float[] width = new float[path.length], presence = new float[path.length];
            for (int j = 0; j < path.length; j++) {
                Vec3 pt = pc.path()[j];
                path[j] = new Vec3(pt.x * wide, pt.y, pt.z * wide);
                width[j] = pc.width() * (0.5f + 0.5f * k);
                presence[j] = k * off * shown;
            }
            Solids.band(pose, buffers, blood, path, pc.across(), width, 0.045f * scale, 2.5f, presence);
            if (i == LAMES || i == LAMES + SHOULDER) {
                // spikes of it standing off the top of each pauldron
                Vec3 o = r.scale(i == LAMES ? -1 : 1);
                for (int j = 0; j < 2; j++) {
                    Vec3 foot = path[j == 0 ? 3 : 5];
                    Vec3 up = UP.add(o.scale(0.6)).normalize();
                    Vec3 tip = foot.add(up.scale(0.22 * scale)).add(f.scale((j - 0.5) * 0.08 * scale));
                    Solids.spike(pose, buffers, blood, foot.subtract(up.scale(0.03)), tip, 0.075f * scale, 4, j, k * off);
                }
            }
        }
        if (on > 0 && !self) {
            // a heart beating under the breast, as long as any of it holds
            float beat = Mth.sin(time * 0.33f);
            beat = beat > 0 ? beat * beat * beat * beat : 0;
            Vec3 heart = f.scale((armoured ? 0.2 + OVER_ARMOUR : 0.2) * scale).add(0, 1.28 * scale, 0);
            Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), heart, 0.2f * scale, mix(c, 0xFF7080, 0.3f),
                    (0.12f + 0.35f * beat) * off * Mth.clamp(age / DON, 0, 1), time);
        }
    }

    private static void mailBurst(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, long seed, float age, float life) {
        boolean broken = p.size() < -1.5f;
        Solids.Mat blood = new Solids.Mat(Solids.CRYSTAL, false, mix(p.color(), 0x3A0006, 0.6f));
        Vec3 o = target(p).subtract(at).add(0, 1.1, 0);
        // flung out flat as far as they strike, and a spray of smaller ones up
        Solids.ringBurst(pose, buffers, blood, o, seed, broken ? 22 : 16, 4, age, life * 0.9f);
        Solids.burst(pose, buffers, blood, o.add(0, 0.2, 0), new Vec3(0, 0.7, 0), seed + 1, broken ? 12 : 8, 0.4f, age, life * 0.8f);
    }

    // ================================================================ javelins

    /** Where a javelin is thrown from: out of the ranks behind the warlord, well back and to either side. */
    private static Vec3 thrownFrom(Vec3 origin, float yaw, long seed) {
        Vec3 f = Vec3.directionFromRotation(0, yaw), r = new Vec3(-f.z, 0, f.x);
        RandomSource rs = RandomSource.create(seed);
        return origin.subtract(f.scale(8 + rs.nextFloat() * 3)).add(r.scale((rs.nextFloat() - 0.5) * 7)).add(0, 2.5 + rs.nextFloat(), 0);
    }

    private static void javelin(PoseStack pose, MultiBufferSource buffers, SkillFxPayload p, Vec3 at, Vec3 origin, float yaw, long seed, float age) {
        int c = p.color();
        float fly = Math.max(0.05f, p.duration() / 20f);
        Vec3 land = target(p);
        Vec3 from = thrownFrom(origin, yaw, seed);
        double rise = 4 + 0.18 * Math.sqrt((land.x - from.x) * (land.x - from.x) + (land.z - from.z) * (land.z - from.z));
        float roll = (seed & 255) / 40f;
        Vec3 tip, dir;
        float presence = 1;
        if (age < fly) {
            // up over the warlord's head from behind, and down on the foe
            float k = age / fly;
            tip = from.lerp(land, k).add(0, rise * 4 * k * (1 - k), 0);
            dir = land.subtract(from).add(0, rise * 4 * (1 - 2 * k), 0).normalize();
        } else {
            float since = age - fly;
            dir = land.subtract(from).add(0, -rise * 4, 0).normalize();
            // it stands where it went in, shuddering, then sinks away
            float sink = Mth.clamp((since - STAND) / SINK, 0, 1);
            tip = land.add(dir.scale(BURY + sink * JAVELIN * 0.8));
            presence = 1 - sink * sink;
            Vec3 side = dir.cross(UP);
            side = side.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : side.normalize();
            dir = dir.add(side.scale(0.09 * Mth.sin(since * 48) * Math.exp(-since * 6))).normalize();
        }
        javelinBody(pose, buffers, steel(c), new Solids.Mat(Solids.CLOTH, false, mix(c, 0x7A2A12, 0.55f)), tip.subtract(at), dir, roll, presence);
    }

    /** A javelin with its point at {@code tip}, along {@code dir}: an ash shaft, a leather grip at its middle, a steel head and butt cap. */
    private static void javelinBody(PoseStack pose, MultiBufferSource buffers, Solids.Mat head, Solids.Mat grip, Vec3 tip, Vec3 dir, float roll,
                                    float presence) {
        Vec3 neck = tip.subtract(dir.scale(0.34));
        Vec3 tail = tip.subtract(dir.scale(JAVELIN));
        float[] whole = {presence, presence};
        Solids.sweep(pose, buffers, ASH, new Vec3[]{tail.add(dir.scale(0.05)), neck}, new float[]{0.032f, 0.03f}, 6, 0, roll, 1, 1.5f, whole);
        Solids.spear(pose, buffers, head, neck.subtract(dir.scale(0.06)), tip, 0.12f, roll, presence);
        Solids.sweep(pose, buffers, grip, new Vec3[]{tail.add(dir.scale(JAVELIN * 0.42)), tail.add(dir.scale(JAVELIN * 0.58))},
                new float[]{0.041f, 0.041f}, 6, 0, roll, 1, 3, whole);
        Solids.sweep(pose, buffers, head, new Vec3[]{tail, tail.add(dir.scale(0.07))}, new float[]{0.02f, 0.036f}, 6, 0, roll, 1, 2, whole);
    }

    // ================================================================ a circle of swords

    /** Where sword {@code i} of a ring stands, round its middle {@code centre}. */
    private static Vec3 out(long seed, int i) {
        int n = WarriorPath.CIRCLE_SWORDS;
        double ang = (seed & 1023) / 1023.0 * Mth.TWO_PI / n + Mth.TWO_PI * i / n;
        return new Vec3(Math.cos(ang), 0, Math.sin(ang));
    }

    /** Seconds into a ring when sword {@code i} strikes the creature in it. */
    private static float strikes(SkillFxPayload p, int i) {
        return (p.duration() + WarriorPath.CIRCLE_TEAR + i * WarriorPath.CIRCLE_GAP) / 20f;
    }

    private static void swordsTick(ClientLevel level, SkillFxPayload p, @Nullable Entity e, long seed, float age) {
        Vec3 centre = target(p);
        float land = WarriorPath.CIRCLE_DROP / 20f, end = p.duration() / 20f;
        int c = p.color();
        if (GuardianFx.moment(age, land)) {
            // they come down all at once, and the ground takes them
            for (int i = 0; i < WarriorPath.CIRCLE_SWORDS; i++) {
                Vec3 g = centre.add(out(seed, i).scale(p.size()));
                FxParticles.dust(level, g.x, g.y, g.z, 0.7f, 3, 0.25f);
                FxParticles.sparks(g.x, g.y + 0.05, g.z, 3, 0.2f, 0xFFF0D0, 0.06f);
            }
            SkillShake.hit(centre, 0.3f, 12, SkillShake.SLAM);
        }
        if (e == null) return;
        if (age > land && age < end && Math.floorMod((int) (age * 20), 10) == 0) {
            // it comes to the ring and is cut: sparks off the nearest sword
            double dx = e.getX() - centre.x, dz = e.getZ() - centre.z;
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d >= p.size() - 0.35 - e.getBbWidth() / 2 && d <= p.size() + 2.5 && d > 1.0e-3) {
                Vec3 at = centre.add(dx / d * p.size(), 1.0, dz / d * p.size());
                FxParticles.sparks(at.x, at.y, at.z, 10, 0.3f, mix(c, 0xFFFFFF, 0.5f), 0.05f);
            }
        }
        for (int i = 0; i < WarriorPath.CIRCLE_SWORDS; i++) {
            if (!GuardianFx.moment(age, strikes(p, i))) continue;
            Vec3 heart = e.position().add(0, e.getBbHeight() * 0.55, 0);
            FxParticles.sparks(heart.x, heart.y, heart.z, 8, 0.32f, 0xFFF0D0, 0.05f);
            FxParticles.flash(heart.x, heart.y, heart.z, 0.7f, mix(c, 0xFFFFFF, 0.5f));
        }
    }

    private static void swords(PoseStack pose, MultiBufferSource buffers, Camera camera, SkillFxPayload p, @Nullable Entity e, Vec3 at,
                               Skins.Look look, long seed, float age, float time) {
        int c = p.color();
        Solids.Mat blade = Solids.blade(look, c);
        Vec3 centre = target(p).subtract(at);
        float land = WarriorPath.CIRCLE_DROP / 20f, end = p.duration() / 20f, tear = (p.duration() + WarriorPath.CIRCLE_TEAR) / 20f;
        float len = 1.5f, width = 0.17f;
        // gone (its body taken away): the swords sink back into the ground
        boolean there = e != null;
        Vec3 heart = there ? new Vec3(0, e.getBbHeight() * 0.55, 0) : centre.add(0, 1, 0);
        for (int i = 0; i < WarriorPath.CIRCLE_SWORDS; i++) {
            Vec3 out = out(seed, i);
            Vec3 across = new Vec3(-out.z, 0, out.x);
            Vec3 ground = centre.add(out.scale(p.size()));
            Vec3 standUp = out.scale(0.2).add(UP).normalize();
            Vec3 standTip = ground.add(0, -0.45, 0);
            if (age < end || !there) {
                // it comes down point first and stands there, leaning out
                float fall = 0.28f + 0.03f * (i % 3);
                if (age < land - fall) continue;
                float k = Mth.clamp((age - (land - fall)) / fall, 0, 1);
                float gone = age < end ? 0 : Mth.clamp((age - end) / 0.6f, 0, 1);
                if (gone >= 1) continue;
                Vec3 tip = standTip.add(0, 11 * (1 - k * k) - 1.2 * gone, 0);
                Solids.sword(pose, buffers, blade, HILT, tip, standUp, across, len, width, Mth.clamp(k * 4, 0, 1) * (1 - gone));
                if (age > land && Math.floorMod((int) (time + i * 7 + (seed & 31)), 60) < 4) {
                    // now and then light runs down a blade
                    Vec3 glint = tip.add(standUp.scale(len * (1 - Math.floorMod((int) (time + i * 7 + (seed & 31)), 60) / 4f)));
                    Skins.billboard(pose, buffers, camera, ModRenderTypes.energy(Skins.FLARE), glint, 0.16f, 0xFFFFFF, 0.7f, time * 3);
                }
                continue;
            }
            float hit = strikes(p, i);
            if (age > hit + STUCK) continue;
            // torn up out of the ground, it hangs over its place with its point turned on the creature, then flies into it
            Vec3 hover = ground.add(out.scale(0.3)).add(0, 1.4, 0);
            Vec3 aim = heart.subtract(hover);
            aim = aim.lengthSqr() < 1.0e-6 ? out.scale(-1) : aim.normalize();
            Vec3 hoverTip = hover.add(aim.scale(len * 0.55));
            Vec3 up = aim.scale(-1);
            Vec3 tip;
            float presence = 1;
            if (age < hit - 0.1f) {
                float k = SkinFx.easeOut(Mth.clamp((age - end) / Math.max(0.05f, tear - end), 0, 1));
                tip = standTip.lerp(hoverTip, k);
                up = standUp.lerp(up, k).normalize();
            } else if (age < hit) {
                float k = (age - (hit - 0.1f)) / 0.1f;
                tip = hoverTip.lerp(heart.add(aim.scale(0.25)), k * k);
            } else {
                tip = heart.add(aim.scale(0.25));
                presence = 1 - (age - hit) / STUCK;
            }
            Vec3 side = up.cross(UP);
            Solids.sword(pose, buffers, blade, HILT, tip, up, side.lengthSqr() < 1.0e-6 ? across : side, len, width, presence);
        }
    }

    // ================================================================ a giant swing

    /**
     * Before a creature is drawn: one being swung is turned off its feet to lie along its circle, head out, its feet in
     * the juggernaut's hands; let go, it goes on turning as it flies. Every call that turns it is matched by {@link #untilt}.
     */
    static void tilt(Entity e, PoseStack pose, float partial) {
        if (SWUNG.isEmpty()) return;
        Swung s = SWUNG.get(e.getId());
        ClientLevel level = Minecraft.getInstance().level;
        if (s == null || level == null) return;
        float ticks = level.getGameTime() + partial - s.start;
        if (ticks > WarriorPath.SWING_TICKS + TUMBLE * 20 || ticks < 0) {
            if (ticks > 0) SWUNG.remove(e.getId());
            return;
        }
        double body;
        float lean = 90;
        if (ticks <= WarriorPath.SWING_TICKS) {
            body = WarriorPath.swingAngle(s.from, s.to, ticks);
            // yanked off its feet
            lean *= Mth.clamp(ticks / 3f, 0, 1);
        } else {
            // let go, it keeps turning the way it was swung, slowing
            double turn = Mth.positiveModulo(s.to - s.from, Mth.TWO_PI) + Mth.TWO_PI;
            double spin = 2 * turn / WarriorPath.SWING_TICKS * 20;
            double t = (ticks - WarriorPath.SWING_TICKS) / 20.0;
            body = WarriorPath.swingAngle(s.from, s.to, WarriorPath.SWING_TICKS) + spin * (1 - Math.exp(-2 * t)) / 2;
        }
        float h = e.getBbHeight() / 2;
        pose.pushPose();
        pose.translate(0, h, 0);
        pose.mulPose(new Quaternionf().rotateAxis(lean * Mth.DEG_TO_RAD, (float) Math.sin(body), 0, (float) -Math.cos(body)));
        pose.translate(0, -h, 0);
        TILTED.push(e);
    }

    /** After a creature is drawn: what {@link #tilt} turned is turned back. */
    static void untilt(Entity e, PoseStack pose) {
        if (!TILTED.isEmpty() && TILTED.peek() == e) {
            TILTED.pop();
            pose.popPose();
        }
    }

    private WarriorPathFx() {}
}
