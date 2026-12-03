package com.beyondsolo.client.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.client.render.ModRenderTypes;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Solid skill effects: bodies with a thickness that are lit from above, catch a highlight and hide what is behind them
 * (the solid shader, {@link ModRenderTypes#solid}). A blade is a crescent of edged steel or of the element hardened into
 * one, a spear a faceted lance, an impact throws shards of the element, a barrier is built of hexagonal plates, chains
 * are links of metal. Where {@link Skins} draws light (thin, glowing, see-through), this draws things: they stay
 * visible in daylight and under shader packs, and read as being there.
 *
 * <p>Each body is a closed mesh written face by face; a face is wound from the outward direction it is given, so the
 * shapes need not care which way round they list their corners. Positions are in the pose's frame, as for
 * {@link Skins}. The vertex alpha is how much of a body is still there: below 1 it burns away along the texture's
 * noise, at a glowing edge (the shader's dissolve). The pictures come from {@code tools/gen_solid_skins.py}.</p>
 */
final class Solids {
    /** Blades: a white-hot cutting edge round the section at v 0 (and 1), a line of light along the spine at v 0.5. */
    static final ResourceLocation EDGE = skin("edge");
    /** Ice, light, shards and plates: veins of light in a clouded body; lets some light through as glass. */
    static final ResourceLocation CRYSTAL = skin("crystal");
    /** Rock with fire in its cracks: meteors, molten chunks, earth hardened by power. */
    static final ResourceLocation MAGMA = skin("magma");
    /** Brushed metal with lines of light cut into it: chains, hammers, guards. */
    static final ResourceLocation METAL = skin("metal");
    /** Thorns and vines. */
    static final ResourceLocation BARK = skin("bark");
    /** Water: caustics over a clear body, mostly see-through. */
    static final ResourceLocation WATER = skin("water");
    /** Light through and through: cores, the white-hot heart of a blow. */
    static final ResourceLocation HOT = skin("hot");
    /** Linen and straps: a weave of threads, u along the strip and v across it, a faint warm thread along each hem. */
    static final ResourceLocation CLOTH = skin("cloth");
    /** Dressed stone: grey grain, no light of its own. */
    static final ResourceLocation STONE = skin("stone");
    private static final ResourceLocation[] SOLID = {EDGE, CRYSTAL, MAGMA, METAL, BARK, HOT, CLOTH, STONE};
    private static final ResourceLocation[] GLASS = {CRYSTAL, WATER};

    private static ResourceLocation skin(String name) {
        return BeyondSolo.id("textures/effect/solid/" + name + ".png");
    }

    /**
     * How lit the world about the camera is, for the bodies drawn this frame: about a third on a night or in a dark cave
     * (their own light still burns), 1 by day or by a lamp.
     */
    static float ambient(Camera camera, float partial) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return 1;
        BlockPos at = BlockPos.containing(camera.getPosition());
        float day = Mth.clamp((level.getSkyDarken(partial) - 0.2f) / 0.8f, 0, 1);
        float sky = level.getBrightness(LightLayer.SKY, at) / 15f * day;
        float block = level.getBrightness(LightLayer.BLOCK, at) / 15f;
        return 0.32f + 0.68f * Math.max(sky, block * 0.9f);
    }

    /** Draws every solid batch still open, the see-through ones last. */
    static void flush(MultiBufferSource.BufferSource buffers) {
        for (ResourceLocation tex : SOLID) buffers.endBatch(ModRenderTypes.solid(tex));
        for (ResourceLocation tex : GLASS) buffers.endBatch(ModRenderTypes.glass(tex));
    }

    // ---- what bodies are made of ----

    /** A body's material: its picture, whether it lets some of what is behind it through, and its colour. */
    record Mat(ResourceLocation tex, boolean glass, int body) {
        RenderType type() {
            return glass ? ModRenderTypes.glass(tex) : ModRenderTypes.solid(tex);
        }

        Mat tint(int rgb) {
            return new Mat(tex, glass, rgb);
        }
    }

    /**
     * An edge of the element: a blade's crescent, a thrown knife, a sword. Bright edged steel tinted by the skill for a
     * plain blow; the element hardened into an edge otherwise. Shadow is a black blade whose edges burn.
     */
    static Mat blade(Skins.Look look, int c) {
        int body = switch (look) {
            case PHYSICAL -> SkillWorldFx.mix(c, 0x7E8A9C, 0.6f);
            case FIRE -> SkillWorldFx.mix(c, 0x4A1206, 0.55f);
            case WATER -> SkillWorldFx.mix(c, 0x2A72D0, 0.35f);
            case LIGHTNING -> SkillWorldFx.mix(c, 0xD6EAFF, 0.45f);
            case AIR -> SkillWorldFx.mix(c, 0xDFFFF6, 0.45f);
            case EARTH -> SkillWorldFx.mix(c, 0x6A4422, 0.5f);
            case SHADOW -> SkillWorldFx.mix(c, 0x07040E, 0.86f);
            case LIGHT -> SkillWorldFx.mix(c, 0xFFF6DC, 0.5f);
            case NATURE -> SkillWorldFx.mix(c, 0x4A7A2A, 0.4f);
            case ARCANE -> SkillWorldFx.mix(c, 0x4A32A0, 0.4f);
        };
        return new Mat(EDGE, false, body);
    }

    /**
     * The element made solid: a spear, a shard thrown off a blow, a plate of a barrier, a spike. Fire and earth are
     * rock with power in its cracks, water and wind are glass, lightning and arcane power crystal, light a body of
     * white-gold, shadow a black crystal whose veins burn, nature bark, a plain blow steel.
     */
    static Mat crystal(Skins.Look look, int c) {
        return switch (look) {
            case FIRE -> new Mat(MAGMA, false, SkillWorldFx.mix(c, 0x2A0C04, 0.78f));
            case EARTH -> new Mat(MAGMA, false, SkillWorldFx.mix(c, 0x3A2614, 0.72f));
            case WATER -> new Mat(WATER, true, SkillWorldFx.mix(c, 0x4A92EE, 0.35f));
            case AIR -> new Mat(CRYSTAL, true, SkillWorldFx.mix(c, 0xE0FFF8, 0.5f));
            case LIGHTNING -> new Mat(CRYSTAL, true, SkillWorldFx.mix(c, 0xCCE6FF, 0.45f));
            case ARCANE -> new Mat(CRYSTAL, true, SkillWorldFx.mix(c, 0x8E62F2, 0.3f));
            case LIGHT -> new Mat(CRYSTAL, false, SkillWorldFx.mix(c, 0xFFF2C8, 0.5f));
            case SHADOW -> new Mat(CRYSTAL, false, SkillWorldFx.mix(c, 0x080510, 0.85f));
            case NATURE -> new Mat(BARK, false, SkillWorldFx.mix(c, 0x4A3A1C, 0.55f));
            case PHYSICAL -> new Mat(METAL, false, SkillWorldFx.mix(c, 0x9AA4B4, 0.6f));
        };
    }

    /** Forged metal: chains, a sword's guard and grip, hammers. Tinted a little by the skill's colour. */
    static Mat metal(int c) {
        return new Mat(METAL, false, SkillWorldFx.mix(c, 0x8A93A3, 0.7f));
    }

    // ---- writing faces ----

    /**
     * Writes the faces of solid bodies of one material into the pose's frame, normals worked out face by face (flat:
     * a body reads as cut, not moulded). {@code presence} is how much of it is still there (1 whole, towards 0 burnt
     * away); a single face may say otherwise.
     */
    static final class Mesh {
        private final VertexConsumer out;
        private final PoseStack.Pose pose;
        private final Matrix4f m;
        private final int r, g, b;
        private final float presence;

        Mesh(PoseStack pose, MultiBufferSource buffers, Mat mat, float presence) {
            this.out = buffers.getBuffer(mat.type());
            this.pose = pose.last();
            this.m = this.pose.pose();
            this.r = (mat.body() >> 16) & 0xFF;
            this.g = (mat.body() >> 8) & 0xFF;
            this.b = mat.body() & 0xFF;
            this.presence = presence;
        }

        /**
         * A four-cornered face, its corners in order round it (either way round), facing roughly {@code outward}: it is
         * wound so that its front faces that way. {@code a} is its presence at each corner, null for the mesh's.
         */
        void quad(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float[] uv, Vec3 outward, float[] a) {
            Vec3 n = p2.subtract(p0).cross(p3.subtract(p1));
            double len = n.length();
            if (len < 1.0e-9) {
                // degenerate along one diagonal (a triangle written as a quad): the two edges at its first corner
                n = p1.subtract(p0).cross(p2.subtract(p0));
                len = n.length();
                if (len < 1.0e-9) return;
            }
            n = n.scale(1 / len);
            boolean flip = outward != null && n.dot(outward) < 0;
            if (flip) n = n.scale(-1);
            float nx = (float) n.x, ny = (float) n.y, nz = (float) n.z;
            if (!flip) {
                vertex(p0, uv[0], uv[1], a == null ? presence : a[0], nx, ny, nz);
                vertex(p1, uv[2], uv[3], a == null ? presence : a[1], nx, ny, nz);
                vertex(p2, uv[4], uv[5], a == null ? presence : a[2], nx, ny, nz);
                vertex(p3, uv[6], uv[7], a == null ? presence : a[3], nx, ny, nz);
            } else {
                vertex(p0, uv[0], uv[1], a == null ? presence : a[0], nx, ny, nz);
                vertex(p3, uv[6], uv[7], a == null ? presence : a[3], nx, ny, nz);
                vertex(p2, uv[4], uv[5], a == null ? presence : a[2], nx, ny, nz);
                vertex(p1, uv[2], uv[3], a == null ? presence : a[1], nx, ny, nz);
            }
        }

        private void vertex(Vec3 p, float u, float v, float a, float nx, float ny, float nz) {
            out.addVertex(m, (float) p.x, (float) p.y, (float) p.z).setUv(u, v)
                    .setColor(r, g, b, Mth.clamp(Math.round(a * 255), 0, 255)).setNormal(pose, nx, ny, nz);
        }
    }

    // ---- shapes ----

    /**
     * A blade's crescent in the pose's XZ plane round its origin, the solid twin of {@link Skins#crescent}: its outer
     * (cutting) edge on {@code radius}, from angle {@code from} (the tail) to {@code to} (the head), in degrees from +z
     * towards +x; {@code width} deep at its widest, a little behind the head; {@code thick} through at its spine,
     * thinning with its depth to points at both ends. The section is a diamond: edge, upper spine, inner edge, lower
     * spine. u runs from the tail (0) to the head (1); {@code presence} says how much of it is there along it.
     */
    static void crescent(PoseStack pose, MultiBufferSource buffers, Mat mat, float radius, float width, float thick, float from, float to,
                         Skins.Profile presence) {
        if (Math.abs(to - from) < 0.5f || width <= 0.005f) return;
        int n = Mth.clamp((int) (Math.abs(to - from) / 5), 6, 40);
        Vec3[] edge = new Vec3[n + 1], up = new Vec3[n + 1], in = new Vec3[n + 1], down = new Vec3[n + 1];
        float[] u = new float[n + 1], al = new float[n + 1];
        boolean any = false;
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n;
            float ang = Mth.lerp(k, from, to) * Mth.DEG_TO_RAD;
            float deep = width * (float) Math.pow(Math.max(0, Mth.sin(Mth.PI * (float) Math.pow(k, 0.72))), 0.75);
            float s = Mth.sin(ang), c = Mth.cos(ang);
            float mid = radius - deep * 0.42f;
            float t = thick * deep / width * 0.5f;
            edge[i] = new Vec3(s * radius, 0, c * radius);
            in[i] = new Vec3(s * (radius - deep), 0, c * (radius - deep));
            up[i] = new Vec3(s * mid, t, c * mid);
            down[i] = new Vec3(s * mid, -t, c * mid);
            u[i] = k;
            al[i] = presence.at(k);
            any |= al[i] > 0.01f;
        }
        if (!any) return;
        Mesh mesh = new Mesh(pose, buffers, mat, 1);
        Vec3 yUp = new Vec3(0, 1, 0), yDown = new Vec3(0, -1, 0);
        for (int i = 0; i < n; i++) {
            if (al[i] <= 0.01f && al[i + 1] <= 0.01f) continue;
            float[] a = {al[i], al[i + 1], al[i + 1], al[i]};
            Vec3 outward = edge[i].add(edge[i + 1]);
            // edge to upper spine, upper spine to inner edge, inner edge to lower spine, lower spine to edge
            mesh.quad(edge[i], edge[i + 1], up[i + 1], up[i], new float[]{u[i], 0, u[i + 1], 0, u[i + 1], 0.5f, u[i], 0.5f}, yUp.add(outward.scale(0.3)), a);
            mesh.quad(up[i], up[i + 1], in[i + 1], in[i], new float[]{u[i], 0.5f, u[i + 1], 0.5f, u[i + 1], 1, u[i], 1}, yUp.subtract(outward.scale(0.3)), a);
            mesh.quad(in[i], in[i + 1], down[i + 1], down[i], new float[]{u[i], 1, u[i + 1], 1, u[i + 1], 0.5f, u[i], 0.5f}, yDown.subtract(outward.scale(0.3)), a);
            mesh.quad(down[i], down[i + 1], edge[i + 1], edge[i], new float[]{u[i], 0.5f, u[i + 1], 0.5f, u[i + 1], 0, u[i], 0}, yDown.add(outward.scale(0.3)), a);
        }
    }

    /**
     * A body swept along {@code path}: a ring of {@code sides} corners round each point, {@code radius[i]} out from it,
     * turned by {@code twist} turns from end to end; a radius of 0 closes it to a point. Flat facets (a crystal, a
     * spear's head, a spike). u runs round it ({@code uTurns} times), v along it, {@code vPerBlock} a block.
     * {@code presence} null is whole.
     */
    static void sweep(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3[] path, float[] radius, int sides, float twist, float roll,
                      float uTurns, float vPerBlock, float[] presence) {
        sweep(pose, buffers, mat, path, radius, sides, twist, roll, uTurns, vPerBlock, presence, false);
    }

    /**
     * {@link #sweep}, the picture turned a quarter when {@code along}: u then runs along the body and v round it, so
     * the edge picture's hot lines run down its corners (a spear's edges) instead of round it.
     */
    static void sweep(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3[] path, float[] radius, int sides, float twist, float roll,
                      float uTurns, float vPerBlock, float[] presence, boolean along) {
        int n = path.length;
        if (n < 2 || sides < 3) return;
        Vec3 axis = path[n - 1].subtract(path[0]);
        if (axis.lengthSqr() < 1.0e-10) return;
        Vec3 ref = Math.abs(axis.normalize().y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
        Vec3[][] ring = new Vec3[n][sides];
        float[] v = new float[n];
        double run = 0;
        for (int i = 0; i < n; i++) {
            Vec3 t = path[Math.min(n - 1, i + 1)].subtract(path[Math.max(0, i - 1)]);
            if (t.lengthSqr() < 1.0e-12) t = axis;
            t = t.normalize();
            Vec3 e1 = t.cross(ref);
            if (e1.lengthSqr() < 1.0e-8) e1 = t.cross(new Vec3(0, 0, 1));
            e1 = e1.normalize();
            Vec3 e2 = t.cross(e1);
            if (i > 0) run += path[i].distanceTo(path[i - 1]);
            v[i] = (float) (run * vPerBlock);
            double turn = roll + twist * Mth.TWO_PI * i / (n - 1);
            for (int j = 0; j < sides; j++) {
                double th = turn + Mth.TWO_PI * j / sides;
                ring[i][j] = path[i].add(e1.scale(Math.cos(th) * radius[i])).add(e2.scale(Math.sin(th) * radius[i]));
            }
        }
        Mesh mesh = new Mesh(pose, buffers, mat, 1);
        for (int i = 0; i < n - 1; i++) {
            float a0 = presence == null ? 1 : presence[i], a1 = presence == null ? 1 : presence[i + 1];
            if (a0 <= 0.01f && a1 <= 0.01f) continue;
            if (radius[i] <= 0 && radius[i + 1] <= 0) continue;
            Vec3 mid = path[i].add(path[i + 1]).scale(0.5);
            for (int j = 0; j < sides; j++) {
                int j1 = (j + 1) % sides;
                float ua = uTurns * j / sides, ub = uTurns * (j + 1) / sides;
                Vec3 out = ring[i][j].add(ring[i][j1]).add(ring[i + 1][j]).add(ring[i + 1][j1]).scale(0.25).subtract(mid);
                float[] uv = along ? new float[]{v[i], ua, v[i], ub, v[i + 1], ub, v[i + 1], ua}
                        : new float[]{ua, v[i], ub, v[i], ub, v[i + 1], ua, v[i + 1]};
                mesh.quad(ring[i][j], ring[i][j1], ring[i + 1][j1], ring[i + 1][j], uv, out, new float[]{a0, a0, a1, a1});
            }
        }
        // caps where an end is open
        cap(mesh, ring[0], path[0], path[0].subtract(path[1]), radius[0], presence == null ? 1 : presence[0]);
        cap(mesh, ring[n - 1], path[n - 1], path[n - 1].subtract(path[n - 2]), radius[n - 1], presence == null ? 1 : presence[n - 1]);
    }

    private static void cap(Mesh mesh, Vec3[] ring, Vec3 centre, Vec3 outward, float radius, float presence) {
        if (radius <= 0.001f || presence <= 0.01f) return;
        int sides = ring.length;
        float[] a = {presence, presence, presence, presence};
        for (int j = 0; j < sides; j++) {
            Vec3 p = ring[j], q = ring[(j + 1) % sides];
            mesh.quad(centre, p, q, q, new float[]{0.5f, 0.5f, 0.5f + 0.5f * (float) Math.cos(j * Mth.TWO_PI / sides), 0.5f,
                    0.5f, 0.5f + 0.5f * (float) Math.sin(j * Mth.TWO_PI / sides), 0.5f, 0.5f}, outward, a);
        }
    }

    /**
     * A shard of the element: a long crystal with {@code sides} facets, pointed at both ends (the front point longer),
     * {@code len} from end to end along {@code axis}, {@code wide} across, centred on {@code at}.
     */
    static void shard(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 at, Vec3 axis, float len, float wide, float roll, int sides,
                      float presence) {
        if (presence <= 0.01f || len <= 0.01f || axis.lengthSqr() < 1.0e-8) return;
        Vec3 d = axis.normalize();
        Vec3 back = at.subtract(d.scale(len * 0.4f)), front = at.add(d.scale(len * 0.6f)), belt = at.subtract(d.scale(len * 0.1f));
        Vec3 mid = at.add(d.scale(len * 0.18f));
        sweep(pose, buffers, mat, new Vec3[]{back, belt, mid, front}, new float[]{0, wide * 0.5f, wide * 0.42f, 0}, sides, 0, roll, 1, 1f / len,
                new float[]{presence, presence, presence, presence});
    }

    /**
     * A spike standing on {@code foot}, its point at {@code tip}: {@code sides} facets, {@code wide} across its foot,
     * a little swollen above it. Rock, ice, crystal, a thorn.
     */
    static void spike(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 foot, Vec3 tip, float wide, int sides, float roll, float presence) {
        if (presence <= 0.01f || foot.distanceToSqr(tip) < 1.0e-6) return;
        Vec3 knee = foot.lerp(tip, 0.3);
        sweep(pose, buffers, mat, new Vec3[]{foot, knee, tip}, new float[]{wide * 0.5f, wide * 0.43f, 0}, sides, 0.08f, roll, 1,
                0.6f, new float[]{presence, presence, presence});
    }

    /**
     * A spear of the element from {@code tail} to {@code head}: a four-sided shaft swelling into a broad head that comes
     * to a point, {@code wide} across the head. Its two cutting edges burn along their length (the edge picture); it
     * lies flat, its edges level, unless {@code roll} turns it.
     */
    static void spear(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 tail, Vec3 head, float wide, float roll, float presence) {
        if (presence <= 0.01f || tail.distanceToSqr(head) < 1.0e-6) return;
        Vec3 d = head.subtract(tail);
        float len = (float) d.length();
        Vec3[] path = {tail, tail.add(d.scale(0.08)), tail.add(d.scale(0.6)), tail.add(d.scale(0.74)), head};
        float[] r = {0, wide * 0.16f, wide * 0.18f, wide * 0.5f, 0};
        float[] a = {presence, presence, presence, presence, presence};
        sweep(pose, buffers, mat, path, r, 4, 0, roll, 2, 1f / len, a, true);
    }

    /**
     * An arrow flying point first along {@code dir}, its point at {@code tip}, {@code scale} long about a block: a
     * shaft, a two-edged head and three vanes round its end.
     */
    static void arrow(PoseStack pose, MultiBufferSource buffers, Mat shaft, Mat head, Mat vanes, Vec3 tip, Vec3 dir, float scale, float roll,
                      float presence) {
        if (presence <= 0.01f || dir.lengthSqr() < 1.0e-8) return;
        Vec3 d = dir.normalize();
        Vec3 tail = tip.subtract(d.scale(1.15f * scale)), neck = tip.subtract(d.scale(0.32f * scale));
        sweep(pose, buffers, shaft, new Vec3[]{tail, neck}, new float[]{0.028f * scale, 0.028f * scale}, 5, 0, roll, 1, 2,
                new float[]{presence, presence});
        sweep(pose, buffers, head, new Vec3[]{neck.subtract(d.scale(0.03f * scale)), neck.add(d.scale(0.12f * scale)), tip},
                new float[]{0.04f * scale, 0.13f * scale, 0}, 4, 0, roll, 2, 1f / (0.35f * scale), new float[]{presence, presence, presence}, true);
        Vec3 s = d.cross(Math.abs(d.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize(), t = d.cross(s);
        for (int i = 0; i < 3; i++) {
            double th = roll + Mth.TWO_PI * i / 3;
            Vec3 out = s.scale(Math.cos(th)).add(t.scale(Math.sin(th)));
            Vec3 thin = d.cross(out).scale(0.006f * scale);
            box(pose, buffers, vanes, tail.add(d.scale(0.15f * scale)).add(out.scale(0.07f * scale)), d.scale(0.13f * scale), out.scale(0.045f * scale),
                    thin, presence);
        }
    }

    /**
     * A ball of the element round {@code centre}: a smooth body cut in small flat faces, like a polished stone, turned
     * by {@code spin} about its upright.
     */
    static void ball(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 centre, float radius, float spin, float presence) {
        if (presence <= 0.01f || radius <= 0.01f) return;
        int lat = 8, lon = 14;
        Vec3[][] p = new Vec3[lat + 1][lon + 1];
        for (int i = 0; i <= lat; i++) {
            double phi = Math.PI * i / lat;
            for (int j = 0; j <= lon; j++) {
                double th = Mth.TWO_PI * j / lon + spin;
                p[i][j] = centre.add(Math.sin(phi) * Math.cos(th) * radius, Math.cos(phi) * radius, Math.sin(phi) * Math.sin(th) * radius);
            }
        }
        Mesh mesh = new Mesh(pose, buffers, mat, presence);
        for (int i = 0; i < lat; i++) {
            for (int j = 0; j < lon; j++) {
                Vec3 a = p[i][j], b = p[i][j + 1], c = p[i + 1][j + 1], d = p[i + 1][j];
                float u0 = 2f * j / lon, u1 = 2f * (j + 1) / lon, v0 = i / (float) lat, v1 = (i + 1) / (float) lat;
                mesh.quad(a, b, c, d, new float[]{u0, v0, u1, v0, u1, v1, u0, v1}, a.add(b).add(c).add(d).scale(0.25).subtract(centre), null);
            }
        }
    }

    /**
     * A hexagonal plate centred on {@code centre}, its face towards {@code facing}, {@code radius} from its middle to a
     * corner and {@code thick} through: a tile of a barrier.
     */
    static void plate(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 centre, Vec3 facing, float radius, float thick, float spin,
                      float presence) {
        plate(pose, buffers, mat, centre, facing, radius, thick, spin, presence, true);
    }

    /**
     * {@link #plate}, without its back face when {@code inner} is false: a tile of a shell seen from inside it is then only
     * its rim, so who stands in a dome still sees out of it through a lattice.
     */
    static void plate(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 centre, Vec3 facing, float radius, float thick, float spin,
                      float presence, boolean inner) {
        if (presence <= 0.01f || radius <= 0.005f || facing.lengthSqr() < 1.0e-8) return;
        Vec3 f = facing.normalize();
        Vec3 sx = f.cross(Math.abs(f.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
        Vec3 sy = f.cross(sx);
        Vec3 front = centre.add(f.scale(thick / 2)), back = centre.subtract(f.scale(thick / 2));
        Vec3[] top = new Vec3[6], bot = new Vec3[6];
        float[] uvx = new float[6], uvy = new float[6];
        for (int i = 0; i < 6; i++) {
            double th = spin + i * Math.PI / 3;
            Vec3 o = sx.scale(Math.cos(th) * radius).add(sy.scale(Math.sin(th) * radius));
            // the front face a little smaller: a bevel round its rim
            top[i] = front.add(o.scale(0.86));
            bot[i] = back.add(o);
            uvx[i] = 0.5f + 0.5f * (float) Math.cos(th);
            uvy[i] = 0.5f + 0.5f * (float) Math.sin(th);
        }
        Mesh mesh = new Mesh(pose, buffers, mat, presence);
        Vec3 nf = f, nb = f.scale(-1);
        mesh.quad(top[0], top[1], top[2], top[3], new float[]{uvx[0], uvy[0], uvx[1], uvy[1], uvx[2], uvy[2], uvx[3], uvy[3]}, nf, null);
        mesh.quad(top[3], top[4], top[5], top[0], new float[]{uvx[3], uvy[3], uvx[4], uvy[4], uvx[5], uvy[5], uvx[0], uvy[0]}, nf, null);
        if (inner) {
            mesh.quad(bot[0], bot[1], bot[2], bot[3], new float[]{uvx[0], uvy[0], uvx[1], uvy[1], uvx[2], uvy[2], uvx[3], uvy[3]}, nb, null);
            mesh.quad(bot[3], bot[4], bot[5], bot[0], new float[]{uvx[3], uvy[3], uvx[4], uvy[4], uvx[5], uvy[5], uvx[0], uvy[0]}, nb, null);
        }
        for (int i = 0; i < 6; i++) {
            int j = (i + 1) % 6;
            Vec3 out = top[i].add(top[j]).scale(0.5).subtract(front);
            // the rim: the edge texture's hot line runs round it
            mesh.quad(top[i], top[j], bot[j], bot[i], new float[]{i / 6f, 0, (i + 1) / 6f, 0, (i + 1) / 6f, 0.35f, i / 6f, 0.35f}, out, null);
        }
    }

    /**
     * A link of a chain at {@code centre}: an oval ring {@code len} long along {@code along}, {@code wide} across, of
     * metal {@code bar} thick, its plane turned by {@code roll} about its length.
     */
    static void link(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 centre, Vec3 along, float len, float wide, float bar, float roll,
                     float presence) {
        if (presence <= 0.01f || along.lengthSqr() < 1.0e-8) return;
        Vec3 d = along.normalize();
        Vec3 s = d.cross(Math.abs(d.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
        Vec3 t = d.cross(s);
        Vec3 side = s.scale(Math.cos(roll)).add(t.scale(Math.sin(roll)));
        Vec3 normal = d.cross(side);
        int segs = 12, sides = 5;
        float half = len / 2 - wide / 2, rr = wide / 2;
        Vec3[][] ring = new Vec3[segs][sides];
        for (int i = 0; i < segs; i++) {
            // a stadium: two half circles joined by straight sides
            double th = Mth.TWO_PI * i / segs;
            double ox = Math.cos(th) * rr, oy = Math.sin(th) * rr + (Math.sin(th) >= 0 ? half : -half);
            Vec3 c = centre.add(side.scale(ox)).add(d.scale(oy));
            Vec3 radial = side.scale(Math.cos(th)).add(d.scale(Math.sin(th)));
            for (int j = 0; j < sides; j++) {
                double ph = Mth.TWO_PI * j / sides;
                ring[i][j] = c.add(radial.scale(Math.cos(ph) * bar / 2)).add(normal.scale(Math.sin(ph) * bar / 2));
            }
        }
        Mesh mesh = new Mesh(pose, buffers, mat, presence);
        for (int i = 0; i < segs; i++) {
            int i1 = (i + 1) % segs;
            // the bar's own centre line between the two rings: each face looks away from it
            Vec3 barMid = centreOf(ring[i]).add(centreOf(ring[i1])).scale(0.5);
            for (int j = 0; j < sides; j++) {
                int j1 = (j + 1) % sides;
                Vec3 face = ring[i][j].add(ring[i][j1]).add(ring[i1][j]).add(ring[i1][j1]).scale(0.25);
                Vec3 out = face.subtract(barMid);
                mesh.quad(ring[i][j], ring[i][j1], ring[i1][j1], ring[i1][j],
                        new float[]{i / (float) segs, j / (float) sides, i1 / (float) segs, j1 / (float) sides, i1 / (float) segs, j1 / (float) sides,
                                i / (float) segs, j / (float) sides}, out, null);
            }
        }
    }

    private static Vec3 centreOf(Vec3[] ring) {
        Vec3 c = Vec3.ZERO;
        for (Vec3 p : ring) c = c.add(p);
        return c.scale(1.0 / ring.length);
    }

    /**
     * A rough boulder round {@code centre}: a ball of {@code radius} with its surface broken up (seeded), cut in flat
     * faces like a rock. Each face takes the picture straight on, so it has no seam.
     */
    static void boulder(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 centre, float radius, long seed, float spin, float presence) {
        if (presence <= 0.01f || radius <= 0.01f) return;
        RandomSource r = RandomSource.create(seed);
        int lat = 5, lon = 8;
        Vec3[][] p = new Vec3[lat + 1][lon];
        float cs = Mth.cos(spin), sn = Mth.sin(spin);
        for (int i = 0; i <= lat; i++) {
            double phi = Math.PI * i / lat;
            for (int j = 0; j < lon; j++) {
                double th = Mth.TWO_PI * (j + (i % 2) * 0.5) / lon;
                float bump = i == 0 || i == lat ? 0.85f + 0.2f * r.nextFloat() : 0.78f + 0.36f * r.nextFloat();
                double x = Math.sin(phi) * Math.cos(th), y = Math.cos(phi), z = Math.sin(phi) * Math.sin(th);
                // turned about its own y so a tumbling rock shows another face
                double rx = x * cs - y * sn, ry = x * sn + y * cs;
                p[i][j] = centre.add(new Vec3(rx, ry, z).scale(radius * bump));
            }
        }
        Mesh mesh = new Mesh(pose, buffers, mat, presence);
        for (int i = 0; i < lat; i++) {
            for (int j = 0; j < lon; j++) {
                int j1 = (j + 1) % lon;
                Vec3 a = p[i][j], b = p[i][j1], c = p[i + 1][j1], d = p[i + 1][j];
                Vec3 out = a.add(b).add(c).add(d).scale(0.25).subtract(centre);
                mesh.quad(a, b, c, d, planar(a, b, c, d, out, radius), out, null);
            }
        }
    }

    /** UVs that lay the picture straight onto a face: its two coordinates across its main axis, a tile a block and a half. */
    private static float[] planar(Vec3 a, Vec3 b, Vec3 c, Vec3 d, Vec3 n, float size) {
        double ax = Math.abs(n.x), ay = Math.abs(n.y), az = Math.abs(n.z);
        Vec3[] q = {a, b, c, d};
        float[] uv = new float[8];
        float s = 0.7f;
        for (int i = 0; i < 4; i++) {
            double u, v;
            if (ax >= ay && ax >= az) {
                u = q[i].z;
                v = q[i].y;
            } else if (ay >= az) {
                u = q[i].x;
                v = q[i].z;
            } else {
                u = q[i].x;
                v = q[i].y;
            }
            uv[i * 2] = (float) (u * s);
            uv[i * 2 + 1] = (float) (v * s);
        }
        return uv;
    }

    /** A box between two opposite corners along the pose's axes, turned by nothing: a sword's guard, a block of light. */
    static void box(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 centre, Vec3 ax, Vec3 ay, Vec3 az, float presence) {
        if (presence <= 0.01f) return;
        Vec3[] c = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            c[i] = centre.add(ax.scale((i & 1) == 0 ? -1 : 1)).add(ay.scale((i & 2) == 0 ? -1 : 1)).add(az.scale((i & 4) == 0 ? -1 : 1));
        }
        Mesh mesh = new Mesh(pose, buffers, mat, presence);
        int[][] faces = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}};
        for (int[] f : faces) {
            Vec3 out = c[f[0]].add(c[f[1]]).add(c[f[2]]).add(c[f[3]]).scale(0.25).subtract(centre);
            mesh.quad(c[f[0]], c[f[1]], c[f[2]], c[f[3]], new float[]{0, 0.5f, 1, 0.5f, 1, 1, 0, 1}, out, null);
        }
    }

    /**
     * A sword standing point down on {@code tip}, its blade {@code len} long and {@code width} wide, its flat across
     * {@code across}: an edged blade with a ridge down its middle, a cross-guard, a grip and a pommel.
     */
    static void sword(PoseStack pose, MultiBufferSource buffers, Mat blade, Mat hilt, Vec3 tip, Vec3 up, Vec3 across, float len, float width,
                      float presence) {
        if (presence <= 0.01f) return;
        Vec3 u = up.normalize(), a = across.normalize();
        Vec3 flat = u.cross(a).normalize();
        Vec3 guard = tip.add(u.scale(len));
        int n = 10;
        Vec3[] left = new Vec3[n + 1], right = new Vec3[n + 1], front = new Vec3[n + 1], back = new Vec3[n + 1];
        float[] v = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n;
            // a point, then the blade widening to a little under its full width at the guard
            float w = width * 0.5f * (k < 0.16f ? k / 0.16f : 1 - 0.12f * (k - 0.16f));
            float th = width * 0.11f * (k < 0.16f ? k / 0.16f : 1);
            Vec3 c = tip.add(u.scale(len * k));
            left[i] = c.subtract(a.scale(w));
            right[i] = c.add(a.scale(w));
            front[i] = c.add(flat.scale(th));
            back[i] = c.subtract(flat.scale(th));
            v[i] = k * len / Math.max(0.5f, width) * 0.5f;
        }
        Mesh mesh = new Mesh(pose, buffers, blade, presence);
        for (int i = 0; i < n; i++) {
            // the edges at u 0 (and 1) of the edge picture, the ridge at 0.5
            mesh.quad(left[i], left[i + 1], front[i + 1], front[i], new float[]{v[i], 0, v[i + 1], 0, v[i + 1], 0.5f, v[i], 0.5f},
                    flat.subtract(a), null);
            mesh.quad(front[i], front[i + 1], right[i + 1], right[i], new float[]{v[i], 0.5f, v[i + 1], 0.5f, v[i + 1], 1, v[i], 1},
                    flat.add(a), null);
            mesh.quad(right[i], right[i + 1], back[i + 1], back[i], new float[]{v[i], 1, v[i + 1], 1, v[i + 1], 0.5f, v[i], 0.5f},
                    a.subtract(flat), null);
            mesh.quad(back[i], back[i + 1], left[i + 1], left[i], new float[]{v[i], 0.5f, v[i + 1], 0.5f, v[i + 1], 0, v[i], 0},
                    a.add(flat).scale(-1), null);
        }
        // the guard across, the grip above it, the pommel on top
        box(pose, buffers, hilt, guard.add(u.scale(width * 0.12f)), a.scale(width * 0.95f), u.scale(width * 0.12f), flat.scale(width * 0.16f), presence);
        Vec3 gripEnd = guard.add(u.scale(len * 0.26f));
        sweep(pose, buffers, hilt, new Vec3[]{guard.add(u.scale(width * 0.2f)), gripEnd}, new float[]{width * 0.11f, width * 0.11f}, 6, 0, 0, 1, 2,
                new float[]{presence, presence});
        boulder(pose, buffers, hilt, gripEnd.add(u.scale(width * 0.14f)), width * 0.2f, 7, 0, presence);
    }

    /**
     * A body turned on a lathe round {@code axis} through {@code base}: a bell, a flask, a censer. {@code profile} is its
     * outline as (radius, height) pairs, listed so that the body lies to the left of the way the outline runs (the
     * radius to the right, the height up): up its outside, and down its inside if it is hollow. A radius of 0 at an
     * end closes it there. u runs round it ({@code uTurns} times), v along the outline, {@code vPerBlock} a block: the
     * metal picture's lines of light then ring it.
     */
    static void lathe(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 base, Vec3 axis, float[] profile, int sides, float spin,
                      float uTurns, float vPerBlock, float presence) {
        int n = profile.length / 2;
        if (presence <= 0.01f || n < 2 || sides < 3 || axis.lengthSqr() < 1.0e-8) return;
        Vec3 up = axis.normalize();
        Vec3 e1 = up.cross(Math.abs(up.y) < 0.95 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
        Vec3 e2 = up.cross(e1);
        Vec3[] radial = new Vec3[sides + 1];
        for (int j = 0; j <= sides; j++) {
            double th = spin + Mth.TWO_PI * j / sides;
            radial[j] = e1.scale(Math.cos(th)).add(e2.scale(Math.sin(th)));
        }
        Mesh mesh = new Mesh(pose, buffers, mat, presence);
        float run = 0;
        for (int i = 0; i + 1 < n; i++) {
            float r0 = profile[2 * i], h0 = profile[2 * i + 1], r1 = profile[2 * i + 2], h1 = profile[2 * i + 3];
            float dr = r1 - r0, dh = h1 - h0;
            float len = Mth.sqrt(dr * dr + dh * dh);
            if (len < 1.0e-5f) continue;
            // the outline's outer side: its way turned a quarter to the right
            float nr = dh / len, nh = -dr / len;
            float v0 = run * vPerBlock, v1 = (run + len) * vPerBlock;
            run += len;
            for (int j = 0; j < sides; j++) {
                Vec3 a = base.add(radial[j].scale(r0)).add(up.scale(h0)), b = base.add(radial[j + 1].scale(r0)).add(up.scale(h0));
                Vec3 c = base.add(radial[j + 1].scale(r1)).add(up.scale(h1)), d = base.add(radial[j].scale(r1)).add(up.scale(h1));
                Vec3 out = radial[j].add(radial[j + 1]).scale(0.5 * nr).add(up.scale(nh));
                float ua = uTurns * j / sides, ub = uTurns * (j + 1) / sides;
                mesh.quad(a, b, c, d, new float[]{ua, v0, ub, v0, ub, v1, ua, v1}, out, null);
            }
        }
    }

    /**
     * A flat band along {@code path}: {@code width[i]} across at each point along {@code across[i]}, {@code thick}
     * through. A strip of linen wound round a body, a strap, a leaf. u runs along it, {@code uPerBlock} a block, v across
     * it from 0 to 1; {@code presence} null is whole.
     */
    static void band(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3[] path, Vec3[] across, float[] width, float thick, float uPerBlock,
                     float[] presence) {
        int n = path.length;
        if (n < 2) return;
        Vec3[] a = new Vec3[n], b = new Vec3[n], lift = new Vec3[n];
        float[] u = new float[n];
        double run = 0;
        Vec3 last = null;
        for (int i = 0; i < n; i++) {
            Vec3 t = path[Math.min(n - 1, i + 1)].subtract(path[Math.max(0, i - 1)]);
            Vec3 s = across[i].lengthSqr() < 1.0e-10 ? new Vec3(0, 1, 0) : across[i].normalize();
            Vec3 face = t.cross(s);
            if (face.lengthSqr() < 1.0e-12) face = last != null ? last : new Vec3(0, 0, 1);
            face = face.normalize();
            if (last != null && face.dot(last) < 0) face = face.scale(-1);
            last = face;
            a[i] = path[i].subtract(s.scale(width[i] / 2));
            b[i] = path[i].add(s.scale(width[i] / 2));
            lift[i] = face.scale(thick / 2);
            if (i > 0) run += path[i].distanceTo(path[i - 1]);
            u[i] = (float) (run * uPerBlock);
        }
        Mesh mesh = new Mesh(pose, buffers, mat, 1);
        for (int i = 0; i + 1 < n; i++) {
            float a0 = presence == null ? 1 : presence[i], a1 = presence == null ? 1 : presence[i + 1];
            if (a0 <= 0.01f && a1 <= 0.01f) continue;
            float[] al = {a0, a1, a1, a0};
            Vec3 f0 = lift[i], f1 = lift[i + 1];
            Vec3 face = f0.add(f1);
            Vec3 side = b[i].add(b[i + 1]).subtract(a[i]).subtract(a[i + 1]);
            // its two faces, then its two thin edges
            mesh.quad(a[i].add(f0), a[i + 1].add(f1), b[i + 1].add(f1), b[i].add(f0), new float[]{u[i], 0, u[i + 1], 0, u[i + 1], 1, u[i], 1}, face, al);
            mesh.quad(a[i].subtract(f0), a[i + 1].subtract(f1), b[i + 1].subtract(f1), b[i].subtract(f0),
                    new float[]{u[i], 0, u[i + 1], 0, u[i + 1], 1, u[i], 1}, face.scale(-1), al);
            mesh.quad(b[i].add(f0), b[i + 1].add(f1), b[i + 1].subtract(f1), b[i].subtract(f0),
                    new float[]{u[i], 0.98f, u[i + 1], 0.98f, u[i + 1], 1, u[i], 1}, side, al);
            mesh.quad(a[i].add(f0), a[i + 1].add(f1), a[i + 1].subtract(f1), a[i].subtract(f0),
                    new float[]{u[i], 0, u[i + 1], 0, u[i + 1], 0.02f, u[i], 0.02f}, side.scale(-1), al);
        }
    }

    /**
     * A leaf or a petal: a thin blade {@code len} long out of {@code base} along {@code along}, {@code width} across at its
     * widest (across {@code flat}), narrow at its foot and pointed at its tip, its tip curled {@code curl} blocks towards
     * the side its face looks.
     */
    static void leaf(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 base, Vec3 along, Vec3 flat, float len, float width, float curl,
                     float presence) {
        if (presence <= 0.01f || len <= 0.005f || along.lengthSqr() < 1.0e-10) return;
        Vec3 d = along.normalize();
        Vec3 s = flat.subtract(d.scale(flat.dot(d)));
        if (s.lengthSqr() < 1.0e-10) return;
        s = s.normalize();
        Vec3 face = d.cross(s);
        int n = 7;
        Vec3[] path = new Vec3[n + 1], across = new Vec3[n + 1];
        float[] w = new float[n + 1], al = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            float k = i / (float) n;
            path[i] = base.add(d.scale(len * k)).add(face.scale(curl * k * k));
            // bent with it: across stays square to the curled midrib
            across[i] = s;
            w[i] = width * (float) Math.pow(Mth.sin(Mth.PI * (float) Math.pow(k, 0.75)), 0.8) + (i == 0 ? width * 0.12f : 0);
            al[i] = presence;
        }
        band(pose, buffers, mat, path, across, w, Math.max(0.004f, len * 0.035f), 1 / len, al);
    }

    // ---- bursts ----

    /**
     * Shards of the element bursting out of {@code at}, {@code age} seconds after the blow: {@code n} of them flying out
     * (along {@code bias} more than against it, if given), tumbling and slowing, falling a little, and burning away
     * by {@code life}. {@code size} is the reach of the burst in blocks.
     */
    static void burst(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 at, Vec3 bias, long seed, int n, float size, float age, float life) {
        if (age < 0 || age > life) return;
        RandomSource r = RandomSource.create(seed * 7919L + 13);
        float burn = Mth.clamp((age - life * 0.45f) / (life * 0.55f), 0, 1);
        float presence = 1 - burn;
        for (int i = 0; i < n; i++) {
            Vec3 dir = new Vec3(r.nextDouble() - 0.5, r.nextDouble() * 0.8 - 0.1, r.nextDouble() - 0.5);
            if (bias != null) dir = dir.add(bias.scale(0.9));
            if (dir.lengthSqr() < 1.0e-4) dir = new Vec3(0, 1, 0);
            dir = dir.normalize();
            float speed = size * (2.6f + 2.4f * r.nextFloat());
            float len = size * (0.22f + 0.22f * r.nextFloat());
            float spinSpeed = (r.nextFloat() - 0.5f) * 14;
            Vec3 tumble = new Vec3(r.nextDouble() - 0.5, r.nextDouble() - 0.5, r.nextDouble() - 0.5);
            // out fast, slowing, then falling
            float go = (1 - (float) Math.exp(-age * 5)) / 5;
            Vec3 p = at.add(dir.scale(speed * go)).add(0, -2.2 * age * age, 0);
            Vec3 axis = dir.add(tumble.scale(Math.sin(age * spinSpeed))).normalize();
            shard(pose, buffers, mat, p, axis, len, len * 0.34f, age * spinSpeed, 4 + (i & 1), presence * (0.7f + 0.3f * r.nextFloat()));
        }
    }

    /** {@link #burst} as a ring: shards thrown out flat over the ground round {@code at}, a nova's blast made solid. */
    static void ringBurst(PoseStack pose, MultiBufferSource buffers, Mat mat, Vec3 at, long seed, int n, float reach, float age, float life) {
        if (age < 0 || age > life) return;
        RandomSource r = RandomSource.create(seed * 31L + 5);
        float burn = Mth.clamp((age - life * 0.4f) / (life * 0.6f), 0, 1);
        float k = 1 - (float) Math.exp(-age * 6);
        for (int i = 0; i < n; i++) {
            double ang = Mth.TWO_PI * i / n + r.nextDouble() * 0.4;
            Vec3 dir = new Vec3(Math.cos(ang), 0.18 + 0.3 * r.nextDouble(), Math.sin(ang)).normalize();
            float len = 0.35f + reach * (0.08f + 0.06f * r.nextFloat());
            Vec3 p = at.add(dir.scale(0.6 + reach * k * (0.75 + 0.3 * r.nextDouble()))).add(0, -1.5 * age * age, 0);
            shard(pose, buffers, mat, p, dir, len, len * 0.32f, (float) ang, 4, (1 - burn) * (0.75f + 0.25f * r.nextFloat()));
        }
    }

    private Solids() {}
}
