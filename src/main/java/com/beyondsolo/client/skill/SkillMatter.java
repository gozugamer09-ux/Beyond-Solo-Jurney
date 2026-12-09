package com.beyondsolo.client.skill;

import com.beyondsolo.registry.ModEntities;
import com.beyondsolo.skill.SkillMatterEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * What skills tear out of the ground, made of the ground itself: slabs heaving up round a blow, chunks of earth flung
 * out and bouncing, spikes of rock, ice or crystal bursting up one after another. Each piece is cut from the block it
 * came out of (its top and side pictures, its colour in that biome) and drawn in the entity pass from a client-only
 * anchor ({@link SkillMatterEntity}), so it is lit, shadowed and fogged like the world: by the game, and by a shader
 * pack, which also gives it a shadow. Nothing of it exists on the server; it is the look of a skill, not its reach.
 *
 * <p>Pieces live on client ticks (they pause with the game and follow /tick rate) and are drawn between ticks, so
 * they move smoothly. A flung chunk falls, bounces and comes to rest, then sinks away; a slab or a spike rises out
 * of the ground, stands, and sinks back into it.</p>
 */
public final class SkillMatter {
    /** The anchor's id in the client's level: below the ids any server hands out. */
    private static final int ANCHOR_ID = -1_791_120_437;
    private static final int MAX = 260;
    private static final List<Piece> PIECES = new ArrayList<>();
    private static SkillMatterEntity anchor;
    private static ClientLevel level;

    /** What a piece is made of: the pictures of the block it came out of and their colours. */
    record Stuff(TextureAtlasSprite top, int topTint, TextureAtlasSprite side, int sideTint, TextureAtlasSprite bottom, int bottomTint) {}

    private enum Shape { CHUNK, SLAB, SPIKE, HEAVE }

    private static final class Piece {
        final Shape shape;
        final Stuff stuff;
        final long seed;
        /** Half its size along its own axes (a spike: x is its foot's radius, y its height). */
        final float sx, sy, sz;
        int delay;
        int age;
        final int life;
        // a flung chunk
        Vec3 pos, prev, vel;
        final Quaternionf rot = new Quaternionf(), prevRot = new Quaternionf();
        Vector3f spin;
        boolean resting;
        // a piece rising out of the ground: where its foot is, how it leans once up, how long it takes
        Vec3 foot;
        Quaternionf lean;
        int rise, stand, sink;
        float shrink = 1, prevShrink = 1;
        // a slab torn up and brought down: where it comes down (its middle), which way it is thrown, the ticks it falls
        Vec3 land;
        float phi;
        int fall;

        Piece(Shape shape, Stuff stuff, long seed, float sx, float sy, float sz, int life) {
            this.shape = shape;
            this.stuff = stuff;
            this.seed = seed;
            this.sx = sx;
            this.sy = sy;
            this.sz = sz;
            this.life = life;
        }
    }

    // ================================================================ what the ground gives

    /** The top of the ground at or a little below {@code at}, or null where there is none (air, water, a gap). */
    static BlockPos ground(ClientLevel level, Vec3 at) {
        BlockPos.MutableBlockPos p = BlockPos.containing(at.x, at.y + 0.6, at.z).mutable();
        for (int i = 0; i < 6; i++, p.move(Direction.DOWN)) {
            BlockState s = level.getBlockState(p);
            if (s.isAir() || !s.getFluidState().isEmpty()) continue;
            if (s.isCollisionShapeFullBlock(level, p) && s.getRenderShape() == RenderShape.MODEL) return p.immutable();
        }
        return null;
    }

    /** The pictures and colours of {@code state} as it stands at {@code pos}. */
    static Stuff stuff(ClientLevel level, BlockPos pos, BlockState state) {
        BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        Face top = face(level, pos, state, model, Direction.UP);
        Face side = face(level, pos, state, model, Direction.NORTH);
        Face bottom = face(level, pos, state, model, Direction.DOWN);
        return new Stuff(top.sprite, top.tint, side.sprite, side.tint, bottom.sprite, bottom.tint);
    }

    private record Face(TextureAtlasSprite sprite, int tint) {}

    private static Face face(ClientLevel level, BlockPos pos, BlockState state, BakedModel model, Direction dir) {
        List<BakedQuad> quads = model.getQuads(state, dir, RandomSource.create(42));
        if (quads.isEmpty()) quads = model.getQuads(state, null, RandomSource.create(42));
        if (quads.isEmpty()) return new Face(model.getParticleIcon(), 0xFFFFFF);
        BakedQuad q = quads.get(0);
        int tint = q.isTinted() ? Minecraft.getInstance().getBlockColors().getColor(state, level, pos, q.getTintIndex()) : -1;
        return new Face(q.getSprite(), tint == -1 ? 0xFFFFFF : tint & 0xFFFFFF);
    }

    /** The ground's own stuff at {@code pos}. */
    static Stuff groundStuff(ClientLevel level, BlockPos pos) {
        return stuff(level, pos, level.getBlockState(pos));
    }

    /**
     * What spikes of an element are made of: the rock under the ground for earth and plain blows (stone found a few
     * blocks down, else stone), magma for fire, packed ice for water and wind, obsidian for shadow, calcite for light,
     * amethyst for arcane power and lightning, dark wood for nature.
     */
    static Stuff rock(ClientLevel level, BlockPos ground, Skins.Look look) {
        BlockState s = switch (look) {
            case FIRE -> Blocks.MAGMA_BLOCK.defaultBlockState();
            case WATER, AIR -> Blocks.PACKED_ICE.defaultBlockState();
            case SHADOW -> Blocks.OBSIDIAN.defaultBlockState();
            case LIGHT -> Blocks.CALCITE.defaultBlockState();
            case ARCANE, LIGHTNING -> Blocks.AMETHYST_BLOCK.defaultBlockState();
            case NATURE -> Blocks.DARK_OAK_LOG.defaultBlockState();
            default -> null;
        };
        if (s != null) return stuff(level, ground, s);
        BlockPos.MutableBlockPos p = ground.mutable();
        for (int i = 0; i < 5; i++, p.move(Direction.DOWN)) {
            BlockState below = level.getBlockState(p);
            if (below.is(BlockTags.BASE_STONE_OVERWORLD) || below.is(BlockTags.BASE_STONE_NETHER) || below.is(BlockTags.TERRACOTTA)
                    || below.is(Blocks.SANDSTONE) || below.is(Blocks.RED_SANDSTONE) || below.is(Blocks.END_STONE)) {
                return stuff(level, p.immutable(), below);
            }
        }
        return stuff(level, ground, Blocks.STONE.defaultBlockState());
    }

    // ================================================================ making pieces

    /**
     * The ground heaving round a blow at {@code at}: {@code slabs} slabs of it pushed up in a ring out to {@code reach},
     * tipped away from the middle, the nearer ones first; {@code chunks} lumps flung out of the middle. Nothing where
     * there is no ground.
     */
    public static void crater(ClientLevel level, Vec3 at, float reach, int slabs, int chunks, long seed) {
        BlockPos g = ground(level, at);
        if (g == null) return;
        Stuff stuff = groundStuff(level, g);
        RandomSource r = RandomSource.create(seed);
        double top = g.getY() + 1;
        for (int i = 0; i < slabs; i++) {
            double ang = Mth.TWO_PI * i / slabs + (r.nextDouble() - 0.5) * 0.6;
            double dist = reach * (0.45 + 0.5 * r.nextDouble());
            Vec3 foot = new Vec3(at.x + Math.cos(ang) * dist, top, at.z + Math.sin(ang) * dist);
            BlockPos here = ground(level, foot);
            if (here == null) continue;
            foot = new Vec3(foot.x, here.getY() + 1, foot.z);
            float w = 0.35f + 0.25f * r.nextFloat() + reach * 0.05f;
            float tilt = 25 + 30 * r.nextFloat();
            // squared to the blow, then its inner edge heaved up so it leans away from it
            Quaternionf lean = new Quaternionf().rotateAxis(-tilt * Mth.DEG_TO_RAD, (float) -Math.sin(ang), 0, (float) Math.cos(ang)).rotateY((float) -ang);
            rise(Shape.SLAB, groundStuff(level, here), r.nextLong(), foot, lean, w, 0.18f + 0.1f * r.nextFloat(), w * (0.7f + 0.4f * r.nextFloat()),
                    (int) (dist / reach * 4), 4, 34 + r.nextInt(14), 12, 0.12f);
        }
        fling(level, at, chunks, 0.32f + reach * 0.04f, null, 0.2f + reach * 0.02f, stuff, r.nextLong(), 0);
    }

    /**
     * {@code n} lumps flung out of {@code at}, up and away (along {@code bias} more, if given), {@code delay} ticks from
     * now: of the ground there, or with a {@code look} of what the element makes of it (molten rock for fire...).
     */
    public static void debris(ClientLevel level, Vec3 at, int n, float speed, Vec3 bias, float size, long seed, int delay, Skins.Look look) {
        BlockPos g = ground(level, at);
        if (g == null) return;
        fling(level, at, n, speed, bias, size, look != null ? rock(level, g, look) : groundStuff(level, g), seed, delay);
    }

    private static void fling(ClientLevel level, Vec3 at, int n, float speed, Vec3 bias, float size, Stuff stuff, long seed, int delay) {
        RandomSource r = RandomSource.create(seed);
        BlockPos g = ground(level, at);
        double y = g != null ? g.getY() + 1.05 : at.y;
        for (int i = 0; i < n; i++) {
            float s = size * (0.55f + 0.7f * r.nextFloat());
            Piece p = new Piece(Shape.CHUNK, stuff, r.nextLong(), s, s * (0.6f + 0.4f * r.nextFloat()), s * (0.7f + 0.5f * r.nextFloat()), 70 + r.nextInt(40));
            double ang = r.nextDouble() * Mth.TWO_PI;
            Vec3 dir = new Vec3(Math.cos(ang), 0.9 + r.nextDouble() * 0.9, Math.sin(ang));
            if (bias != null) dir = dir.add(bias.scale(1.2));
            Vec3 v = dir.normalize().scale(speed * (0.6 + 0.7 * r.nextDouble()));
            p.pos = new Vec3(at.x + (r.nextDouble() - 0.5) * 0.5, y + s, at.z + (r.nextDouble() - 0.5) * 0.5);
            p.prev = p.pos;
            p.vel = v;
            p.rot.rotateXYZ(r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6);
            p.prevRot.set(p.rot);
            p.spin = new Vector3f(r.nextFloat() - 0.5f, r.nextFloat() - 0.5f, r.nextFloat() - 0.5f).normalize().mul(0.25f + 0.35f * r.nextFloat());
            p.delay = delay + r.nextInt(2);
            add(p);
        }
    }

    /**
     * Spikes bursting out of the ground at {@code feet}, one after another ({@code gap} ticks apart), each up to
     * {@code tall} high (give or take) and leaning a little: rock, ice or crystal as {@link #rock} gives for the element.
     */
    public static void spikes(ClientLevel level, List<Vec3> feet, float tall, float wide, float gap, int stand, Skins.Look look, long seed) {
        RandomSource r = RandomSource.create(seed);
        for (int i = 0; i < feet.size(); i++) {
            Vec3 f = feet.get(i);
            BlockPos g = ground(level, f);
            if (g == null) continue;
            Vec3 foot = new Vec3(f.x, g.getY() + 1, f.z);
            float h = tall * (0.7f + 0.55f * r.nextFloat());
            Quaternionf lean = new Quaternionf().rotateAxis((8 + 16 * r.nextFloat()) * Mth.DEG_TO_RAD, r.nextFloat() - 0.49f, 0, r.nextFloat() - 0.5f);
            int delay = Math.round(i * gap);
            rise(Shape.SPIKE, rock(level, g, look), r.nextLong(), foot, lean, wide * (0.75f + 0.5f * r.nextFloat()), h, 0, delay, 3, stand, 14, 0.25f);
            // the ground it broke through
            fling(level, foot, 2, 0.22f, null, 0.14f, groundStuff(level, g), r.nextLong(), delay);
        }
    }

    /**
     * A trap's row of stone spikes bursting out of the floor from {@code from} along {@code dir} for {@code length} blocks,
     * two staggered lines of them, all but at once; they stand {@code stand} ticks and sink back.
     */
    public static void trapSpikes(ClientLevel level, Vec3 from, Vec3 dir, float length, int stand, long seed) {
        Vec3 d = dir.lengthSqr() < 1.0e-6 ? new Vec3(1, 0, 0) : dir.normalize();
        Vec3 side = new Vec3(-d.z, 0, d.x);
        List<Vec3> feet = new ArrayList<>();
        for (float t = 0.4f; t < length; t += 1.15f) {
            feet.add(from.add(d.scale(t)).add(side.scale(-0.5)));
            if (t + 0.55f < length) feet.add(from.add(d.scale(t + 0.55f)).add(side.scale(0.5)));
        }
        spikes(level, feet, 1.35f, 0.5f, 0.08f, stand, Skins.Look.EARTH, seed);
    }

    /**
     * One spike of the element bursting up out of the ground at {@code at} in {@code delay} ticks: {@code tall} high,
     * {@code wide} at its foot, upright; it stands {@code stand} ticks and sinks back.
     */
    public static void spike(ClientLevel level, Vec3 at, float tall, float wide, int delay, int stand, Skins.Look look, long seed) {
        BlockPos g = ground(level, at);
        if (g == null) return;
        rise(Shape.SPIKE, rock(level, g, look), seed, new Vec3(at.x, g.getY() + 1, at.z), new Quaternionf(), wide, tall, 0, delay, 2, stand, 8, 0.15f);
        fling(level, at, 2, 0.24f, null, 0.13f, groundStuff(level, g), seed + 1, delay);
    }

    /** A spire of the element breaking out of the ground at {@code at}: a cluster of spikes, the middle one tallest. */
    public static void spire(ClientLevel level, Vec3 at, float tall, Skins.Look look, long seed) {
        BlockPos g = ground(level, at);
        if (g == null) return;
        RandomSource r = RandomSource.create(seed);
        Vec3 foot = new Vec3(at.x, g.getY() + 1, at.z);
        Stuff rock = rock(level, g, look);
        rise(Shape.SPIKE, rock, r.nextLong(), foot, new Quaternionf().rotateAxis(0.08f, 1, 0, 0), 0.55f + tall * 0.06f, tall, 0, 0, 3, 18, 12, 0.3f);
        int n = 4 + r.nextInt(2);
        for (int i = 0; i < n; i++) {
            double ang = Mth.TWO_PI * i / n + r.nextDouble() * 0.5;
            Vec3 f = foot.add(Math.cos(ang) * 0.45, 0, Math.sin(ang) * 0.45);
            Quaternionf lean = new Quaternionf().rotateAxis((22 + 18 * r.nextFloat()) * Mth.DEG_TO_RAD, (float) -Math.sin(ang), 0, (float) Math.cos(ang));
            rise(Shape.SPIKE, rock, r.nextLong(), f, lean, 0.32f + 0.1f * r.nextFloat(), tall * (0.35f + 0.3f * r.nextFloat()), 0, 1 + r.nextInt(3), 3,
                    16 + r.nextInt(6), 12, 0.25f);
        }
        fling(level, foot, 6, 0.38f, null, 0.18f, groundStuff(level, g), r.nextLong(), 0);
    }

    /** The ground split along a line from {@code a} to {@code b}: slabs pushed up either side of it as the cut runs on. */
    public static void fault(ClientLevel level, Vec3 a, Vec3 b, float wide, int ticks, long seed) {
        Vec3 d = b.subtract(a);
        double len = d.horizontalDistance();
        if (len < 0.5) return;
        Vec3 dir = new Vec3(d.x, 0, d.z).normalize();
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        RandomSource r = RandomSource.create(seed);
        int n = Mth.clamp((int) (len / 0.9), 2, 18);
        for (int i = 0; i < n; i++) {
            float k = (i + 0.5f) / n;
            for (int s = -1; s <= 1; s += 2) {
                Vec3 f = a.add(d.scale(k)).add(side.scale(s * (wide * 0.5 + 0.25 * r.nextDouble())));
                BlockPos g = ground(level, f);
                if (g == null) continue;
                Vec3 foot = new Vec3(f.x, g.getY() + 1, f.z);
                float tilt = 20 + 25 * r.nextFloat();
                // laid along the cut, then leaning away from it
                Quaternionf lean = new Quaternionf().rotateAxis(tilt * Mth.DEG_TO_RAD * s, (float) dir.x, 0, (float) dir.z)
                        .rotateY((float) Math.atan2(dir.x, dir.z));
                float w = 0.32f + 0.18f * r.nextFloat();
                rise(Shape.SLAB, groundStuff(level, g), r.nextLong(), foot, lean, w, 0.15f + 0.08f * r.nextFloat(), 0.4f + 0.2f * r.nextFloat(),
                        (int) (k * ticks), 3, 30 + r.nextInt(12), 12, 0.1f);
            }
        }
    }

    /**
     * A slab of the ground torn up whole at {@code from}: it heaves loose, is lifted high and turned over for {@code lift}
     * ticks, brought down on {@code to} upside down in {@code fall} more, and lies there a while before it sinks away.
     */
    public static void heave(ClientLevel level, Vec3 from, Vec3 to, int lift, int fall, long seed) {
        BlockPos g = ground(level, from);
        if (g == null) return;
        BlockPos land = ground(level, to);
        float sx = 1.25f, sy = 0.42f, sz = 0.95f;
        Piece p = new Piece(Shape.HEAVE, groundStuff(level, g), seed, sx, sy, sz, lift + fall + HEAVE_LIES + HEAVE_SINKS);
        // flush with the ground it is cut from (a hair over it), and lying on the ground where it lands
        p.foot = new Vec3(from.x, g.getY() + 1 - sy + 0.02, from.z);
        p.land = new Vec3(to.x, (land != null ? land.getY() + 1 : to.y) + sy, to.z);
        p.phi = (float) Math.atan2(to.x - from.x, to.z - from.z);
        p.rise = lift;
        p.fall = fall;
        p.stand = HEAVE_LIES;
        p.sink = HEAVE_SINKS;
        add(p);
    }

    /** Ticks a slab brought down lies on the ground, then takes to sink into it. */
    private static final int HEAVE_LIES = 40, HEAVE_SINKS = 16;

    /** Where the middle of a slab torn up at {@code foot} and brought down on {@code land} is, {@code t} ticks in. */
    static Vec3 heaveCentre(Vec3 foot, Vec3 land, int lift, int fall, float t) {
        double span = Math.sqrt((land.x - foot.x) * (land.x - foot.x) + (land.z - foot.z) * (land.z - foot.z));
        Vec3 apex = foot.lerp(land, 0.4);
        apex = new Vec3(apex.x, Math.max(foot.y, land.y) + 3.2 + span * 0.12, apex.z);
        if (t < lift) {
            // it breaks loose, heaving a little, then is torn up and away, slowing as it comes over the top
            float k = t / lift;
            return foot.lerp(apex, k < 0.25f ? 0.05f * k / 0.25f : 0.05f + 0.95f * ease((k - 0.25f) / 0.75f));
        }
        if (t < lift + fall) {
            float k = (t - lift) / fall;
            return apex.lerp(land, k * k);
        }
        return land;
    }

    /** How far over a heaved slab has turned {@code t} ticks in (radians): a little past upright as it comes over the top, upside down as it lands. */
    static float heaveFlip(int lift, int fall, float t) {
        float deg;
        if (t < lift) {
            float k = Mth.clamp((t / lift - 0.25f) / 0.75f, 0, 1);
            deg = 115 * k * k * (3 - 2 * k);
        } else {
            deg = 115 + 65 * Mth.clamp((t - lift) / fall, 0, 1);
        }
        return deg * Mth.DEG_TO_RAD;
    }

    private static void rise(Shape shape, Stuff stuff, long seed, Vec3 foot, Quaternionf lean, float sx, float sy, float sz, int delay, int rise,
                             int stand, int sink, float under) {
        Piece p = new Piece(shape, stuff, seed, sx, sy, sz, rise + stand + sink);
        p.foot = foot.subtract(0, under * (shape == Shape.SPIKE ? sy : 1), 0);
        p.lean = lean;
        p.delay = delay;
        p.rise = rise;
        p.stand = stand;
        p.sink = sink;
        add(p);
    }

    private static void add(Piece p) {
        PIECES.add(p);
        while (PIECES.size() > MAX) PIECES.remove(0);
    }

    // ================================================================ living

    /** Moves every piece on a tick and keeps the anchor they are drawn from with the player. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel now = mc.level;
        if (now != level) {
            // another level (or none): what was in the old one is gone with it
            PIECES.clear();
            anchor = null;
            level = now;
        }
        if (now == null || mc.player == null || mc.isPaused()) return;
        PIECES.removeIf(p -> step(now, p));
        if (PIECES.isEmpty()) {
            if (anchor != null) {
                now.removeEntity(ANCHOR_ID, Entity.RemovalReason.DISCARDED);
                anchor = null;
            }
            return;
        }
        if (anchor == null || anchor.isRemoved()) {
            anchor = new SkillMatterEntity(ModEntities.SKILL_MATTER.get(), now);
            anchor.setId(ANCHOR_ID);
            anchor.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ());
            anchor.setOldPosAndRot();
            now.addEntity(anchor);
        }
        anchor.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        AABB box = null;
        for (Piece p : PIECES) {
            Vec3 c = p.shape == Shape.CHUNK ? p.pos : p.foot;
            AABB b = new AABB(c, c).inflate(Math.max(p.sx, Math.max(p.sy, p.sz)) * 2 + 0.5);
            // a heaved slab goes high over the way from where it was torn up to where it comes down
            if (p.shape == Shape.HEAVE) b = b.minmax(new AABB(p.foot, p.land).expandTowards(0, 6, 0).inflate(2));
            box = box == null ? b : box.minmax(b);
        }
        anchor.reach(box);
    }

    /** One tick of a piece; true once it is gone. */
    private static boolean step(ClientLevel level, Piece p) {
        if (p.delay > 0) {
            p.delay--;
            return false;
        }
        p.age++;
        p.prevShrink = p.shrink;
        if (p.shape != Shape.CHUNK) return p.age > p.life;
        p.prev = p.pos;
        p.prevRot.set(p.rot);
        // the last stretch of its life it sinks into the ground and is gone
        int left = p.life - p.age;
        if (left < 16) p.shrink = Math.max(0, left / 16f);
        if (left <= 0) return true;
        if (p.resting) return false;
        Vec3 v = p.vel.add(0, -0.045, 0).scale(0.985);
        Vec3 next = p.pos.add(v);
        BlockPos below = BlockPos.containing(next.x, next.y - p.sy, next.z);
        BlockState s = level.getBlockState(below);
        if (!s.getCollisionShape(level, below).isEmpty() && v.y < 0) {
            // landed: it bounces, losing most of its speed, and comes to rest once it barely bounces any more
            double floor = below.getY() + s.getCollisionShape(level, below).max(Direction.Axis.Y);
            next = new Vec3(next.x, floor + p.sy, next.z);
            v = new Vec3(v.x * 0.55, -v.y * 0.32, v.z * 0.55);
            p.spin.mul(0.55f);
            if (Math.abs(v.y) < 0.07) {
                p.resting = true;
                v = Vec3.ZERO;
            }
        } else {
            BlockPos inside = BlockPos.containing(next);
            BlockState wall = level.getBlockState(inside);
            if (!wall.getCollisionShape(level, inside).isEmpty()) {
                // it struck a wall: it stops there and drops
                next = new Vec3(p.pos.x, next.y, p.pos.z);
                v = new Vec3(-v.x * 0.25, v.y, -v.z * 0.25);
            }
        }
        p.pos = next;
        p.vel = v;
        if (!p.resting) p.rot.rotateAxis(p.spin.length(), p.spin.x / Math.max(1.0e-4f, p.spin.length()), p.spin.y / Math.max(1.0e-4f, p.spin.length()),
                p.spin.z / Math.max(1.0e-4f, p.spin.length()));
        return false;
    }

    public static void clear() {
        PIECES.clear();
        anchor = null;
        level = null;
    }

    // ================================================================ drawing

    /** Draws every piece, from the anchor {@code e}'s place this frame (the pose's origin). */
    public static void render(SkillMatterEntity e, float partial, PoseStack pose, MultiBufferSource buffers) {
        ClientLevel lvl = level;
        if (PIECES.isEmpty() || lvl == null) return;
        // where the dispatcher put the pose's origin
        Vec3 origin = new Vec3(Mth.lerp(partial, e.xOld, e.getX()), Mth.lerp(partial, e.yOld, e.getY()), Mth.lerp(partial, e.zOld, e.getZ()));
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutout(TextureAtlas.LOCATION_BLOCKS));
        for (Piece p : PIECES) {
            if (p.delay > 0) continue;
            Vec3 at;
            Quaternionf rot;
            float scale = Mth.lerp(partial, p.prevShrink, p.shrink);
            float sink = 0;
            if (p.shape == Shape.CHUNK) {
                at = p.prev.lerp(p.pos, partial);
                rot = new Quaternionf(p.prevRot).slerp(p.rot, partial);
                sink = (1 - scale) * p.sy * 2;
                scale = Math.max(scale, 0.4f);
            } else if (p.shape == Shape.HEAVE) {
                float t = p.age + partial;
                at = heaveCentre(p.foot, p.land, p.rise, p.fall, t);
                float down = t - p.rise - p.fall - p.stand;
                if (down > 0) at = at.subtract(0, (p.sy * 2 + 0.3f) * ease(down / p.sink), 0);
                rot = new Quaternionf().rotateY(p.phi).rotateX(heaveFlip(p.rise, p.fall, t));
                scale = 1;
            } else {
                float t = p.age + partial;
                float up = t < p.rise ? ease(t / p.rise) : t < p.rise + p.stand ? 1 : 1 - ease((t - p.rise - p.stand) / p.sink);
                if (up <= 0.001f) continue;
                // it comes up out of the ground: from fully under it to where it stands
                float depth = p.shape == Shape.SPIKE ? p.sy : p.sy * 2 + 0.3f;
                at = p.foot.add(0, -depth * (1 - up), 0);
                rot = p.lean;
                scale = 1;
            }
            at = at.subtract(0, sink, 0);
            int light = light(lvl, at.add(0, p.shape == Shape.CHUNK || p.shape == Shape.HEAVE ? 0 : 0.6, 0));
            pose.pushPose();
            pose.translate(at.x - origin.x, at.y - origin.y, at.z - origin.z);
            pose.mulPose(rot);
            if (scale != 1) pose.scale(scale, scale, scale);
            if (p.shape == Shape.SPIKE) spike(out, pose, p, light);
            else if (p.shape == Shape.HEAVE) slab(out, pose, p, light);
            else lump(out, pose, p, light);
            pose.popPose();
        }
    }

    private static float ease(float k) {
        k = Mth.clamp(k, 0, 1);
        return 1 - (1 - k) * (1 - k) * (1 - k);
    }

    /** The light at {@code at}, or just above it if that is inside a block (a piece half sunk in the ground). */
    private static int light(ClientLevel level, Vec3 at) {
        BlockPos p = BlockPos.containing(at);
        if (level.getBlockState(p).isSolidRender(level, p)) p = p.above();
        return LevelRenderer.getLightColor(level, p);
    }

    /** A lump of ground (a chunk or a slab): a box with its corners knocked about, its top the ground's top. */
    private static void lump(VertexConsumer out, PoseStack pose, Piece p, int light) {
        RandomSource r = RandomSource.create(p.seed);
        float knock = p.shape == Shape.SLAB ? 0.12f : 0.3f;
        Vec3[] c = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            float x = ((i & 1) == 0 ? -1 : 1) * p.sx * (1 - knock * r.nextFloat());
            float y = ((i & 2) == 0 ? -1 : 1) * p.sy * (1 - knock * r.nextFloat());
            float z = ((i & 4) == 0 ? -1 : 1) * p.sz * (1 - knock * r.nextFloat());
            // a slab's foot sits at its origin, a chunk's middle does
            c[i] = new Vec3(x, p.shape == Shape.SLAB ? y + p.sy : y, z);
        }
        float u0 = r.nextFloat() * 0.4f, v0 = r.nextFloat() * 0.4f;
        // top, bottom, then the four sides
        face(out, pose, c[2], c[3], c[7], c[6], new Vec3(0, 1, 0), p.stuff.top, p.stuff.topTint, p.sx * 2, p.sz * 2, u0, v0, light);
        face(out, pose, c[0], c[1], c[5], c[4], new Vec3(0, -1, 0), p.stuff.bottom, p.stuff.bottomTint, p.sx * 2, p.sz * 2, u0, v0, light);
        face(out, pose, c[0], c[1], c[3], c[2], new Vec3(0, 0, -1), p.stuff.side, p.stuff.sideTint, p.sx * 2, p.sy * 2, u0, 0, light);
        face(out, pose, c[4], c[5], c[7], c[6], new Vec3(0, 0, 1), p.stuff.side, p.stuff.sideTint, p.sx * 2, p.sy * 2, v0, 0, light);
        face(out, pose, c[0], c[4], c[6], c[2], new Vec3(-1, 0, 0), p.stuff.side, p.stuff.sideTint, p.sz * 2, p.sy * 2, u0, 0, light);
        face(out, pose, c[1], c[5], c[7], c[3], new Vec3(1, 0, 0), p.stuff.side, p.stuff.sideTint, p.sz * 2, p.sy * 2, v0, 0, light);
    }

    /**
     * A slab of ground torn up whole: a box round its middle, its corners a little broken, each face laid in squares at
     * most a block across so its pictures keep the block's scale (grass on top, the ground's side round it, under it
     * what lay beneath).
     */
    private static void slab(VertexConsumer out, PoseStack pose, Piece p, int light) {
        RandomSource r = RandomSource.create(p.seed);
        Vec3[] c = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            float x = ((i & 1) == 0 ? -1 : 1) * p.sx * (1 - 0.08f * r.nextFloat());
            float y = ((i & 2) == 0 ? -1 : 1) * p.sy * (1 - 0.12f * r.nextFloat());
            float z = ((i & 4) == 0 ? -1 : 1) * p.sz * (1 - 0.08f * r.nextFloat());
            c[i] = new Vec3(x, y, z);
        }
        tiled(out, pose, c[2], c[3], c[7], c[6], new Vec3(0, 1, 0), p.stuff.top, p.stuff.topTint, light);
        tiled(out, pose, c[0], c[1], c[5], c[4], new Vec3(0, -1, 0), p.stuff.bottom, p.stuff.bottomTint, light);
        tiled(out, pose, c[0], c[1], c[3], c[2], new Vec3(0, 0, -1), p.stuff.side, p.stuff.sideTint, light);
        tiled(out, pose, c[4], c[5], c[7], c[6], new Vec3(0, 0, 1), p.stuff.side, p.stuff.sideTint, light);
        tiled(out, pose, c[0], c[4], c[6], c[2], new Vec3(-1, 0, 0), p.stuff.side, p.stuff.sideTint, light);
        tiled(out, pose, c[1], c[5], c[7], c[3], new Vec3(1, 0, 0), p.stuff.side, p.stuff.sideTint, light);
    }

    /** A face with corners in order round it (p0 to p1 across, p1 to p2 up), cut into squares at most a block across, each showing the picture from its top. */
    private static void tiled(VertexConsumer out, PoseStack pose, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, Vec3 outward, TextureAtlasSprite sprite,
                              int tint, int light) {
        double w = (p0.distanceTo(p1) + p3.distanceTo(p2)) / 2, h = (p1.distanceTo(p2) + p0.distanceTo(p3)) / 2;
        int nu = Math.max(1, (int) Math.ceil(w - 0.05)), nv = Math.max(1, (int) Math.ceil(h - 0.05));
        for (int i = 0; i < nu; i++) {
            for (int j = 0; j < nv; j++) {
                float u0 = i / (float) nu, u1 = (i + 1) / (float) nu, v0 = j / (float) nv, v1 = (j + 1) / (float) nv;
                face(out, pose, at(p0, p1, p2, p3, u0, v0), at(p0, p1, p2, p3, u1, v0), at(p0, p1, p2, p3, u1, v1), at(p0, p1, p2, p3, u0, v1), outward,
                        sprite, tint, (float) (w / nu), (float) (h / nv), 0, 0, light);
            }
        }
    }

    /** The point {@code u} across and {@code v} up a four-cornered face. */
    private static Vec3 at(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, float u, float v) {
        return p0.lerp(p1, u).lerp(p3.lerp(p2, u), v);
    }

    /**
     * A spike: five faces rising from a broken ring at its foot, breaking once at a craggy waist on the way up, to a
     * point; in bands a block high so its picture keeps the block's scale instead of stretching up it.
     */
    private static void spike(VertexConsumer out, PoseStack pose, Piece p, int light) {
        RandomSource r = RandomSource.create(p.seed);
        int sides = 5;
        Vec3 tip = new Vec3((r.nextDouble() - 0.5) * p.sx * 0.5, p.sy, (r.nextDouble() - 0.5) * p.sx * 0.5);
        float kink = 0.36f + 0.22f * r.nextFloat();
        Vec3[] base = new Vec3[sides], waist = new Vec3[sides], point = new Vec3[sides];
        for (int i = 0; i < sides; i++) {
            double th = Mth.TWO_PI * i / sides + r.nextDouble() * 0.35;
            float rr = p.sx * (0.75f + 0.4f * r.nextFloat());
            base[i] = new Vec3(Math.cos(th) * rr, 0, Math.sin(th) * rr);
            double tw = th + (r.nextDouble() - 0.5) * 0.4;
            float rw = rr * (1 - kink) * (0.85f + 0.4f * r.nextFloat());
            waist[i] = tip.scale(kink).add(Math.cos(tw) * rw, 0, Math.sin(tw) * rw);
            point[i] = tip;
        }
        facets(out, pose, p, base, waist, tip, 0, light);
        facets(out, pose, p, waist, point, tip, 0.37f, light);
    }

    /** The faces of a spike between two rings of its corners, in bands at most a block high. */
    private static void facets(VertexConsumer out, PoseStack pose, Piece p, Vec3[] lo, Vec3[] hi, Vec3 tip, float shift, int light) {
        int sides = lo.length;
        double height = (hi[0].y + hi[sides / 2].y) * 0.5 - (lo[0].y + lo[sides / 2].y) * 0.5;
        int bands = Math.max(1, (int) Math.ceil(height));
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            float width = (float) lo[i].distanceTo(lo[j]);
            for (int k = 0; k < bands; k++) {
                float k0 = k / (float) bands, k1 = (k + 1) / (float) bands;
                Vec3 a0 = lo[i].lerp(hi[i], k0), b0 = lo[j].lerp(hi[j], k0), a1 = lo[i].lerp(hi[i], k1), b1 = lo[j].lerp(hi[j], k1);
                Vec3 centre = a0.add(b0).add(a1).add(b1).scale(0.25);
                // out from the spike's own axis at that height, so a leaning or crooked one is still wound right
                Vec3 outward = centre.subtract(tip.scale(Mth.clamp(centre.y / Math.max(1.0e-3, tip.y), 0, 1)));
                face(out, pose, a0, b0, b1, a1, outward, p.stuff.side, p.stuff.sideTint, Math.min(1, width * (1 - k0)), (float) Math.min(1, height / bands),
                        (i * 0.31f + shift) % 0.5f, 0, light);
            }
        }
    }

    /**
     * One face of a piece, corners in order round it, wound to face {@code outward}; the picture laid over it at the
     * block's own scale ({@code w} by {@code h} blocks of it, at most a whole one), from {@code u0, v0} in it.
     */
    private static void face(VertexConsumer out, PoseStack pose, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, Vec3 outward, TextureAtlasSprite sprite, int tint,
                             float w, float h, float u0, float v0, int light) {
        Vec3 n = p2.subtract(p0).cross(p3.subtract(p1));
        double len = n.length();
        if (len < 1.0e-9) return;
        n = n.scale(1 / len);
        boolean flip = n.dot(outward) < 0;
        if (flip) n = n.scale(-1);
        float us = Math.min(1, w), vs = Math.min(1, h);
        u0 = Math.min(u0, 1 - us);
        v0 = Math.min(v0, 1 - vs);
        float ua = sprite.getU(u0), ub = sprite.getU(u0 + us), va = sprite.getV(v0), vb = sprite.getV(v0 + vs);
        int rr = (tint >> 16) & 0xFF, gg = (tint >> 8) & 0xFF, bb = tint & 0xFF;
        PoseStack.Pose last = pose.last();
        float nx = (float) n.x, ny = (float) n.y, nz = (float) n.z;
        Vec3[] q = flip ? new Vec3[]{p0, p3, p2, p1} : new Vec3[]{p0, p1, p2, p3};
        float[][] uv = flip ? new float[][]{{ua, vb}, {ua, va}, {ub, va}, {ub, vb}} : new float[][]{{ua, vb}, {ub, vb}, {ub, va}, {ua, va}};
        for (int i = 0; i < 4; i++) {
            out.addVertex(last, (float) q[i].x, (float) q[i].y, (float) q[i].z).setColor(rr, gg, bb, 255).setUv(uv[i][0], uv[i][1])
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(last, nx, ny, nz);
        }
    }

    /** True while there is anything to draw. */
    public static boolean any() {
        return !PIECES.isEmpty();
    }

    private SkillMatter() {}
}
