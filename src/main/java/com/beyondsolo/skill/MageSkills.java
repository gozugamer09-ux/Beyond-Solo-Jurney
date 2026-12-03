package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ArsenalHits;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import com.beyondsolo.util.ServerScheduler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import static com.beyondsolo.skill.SkillActions.canHit;
import static com.beyondsolo.skill.SkillActions.f;
import static com.beyondsolo.skill.SubclassKit.*;

/**
 * The mage's second set of skills, before and after the job change: a spear of ice that goes through to the one behind,
 * a boulder sent rolling over the land, a coffin of ice the next blow shatters, a crystal pylon that shoots what comes
 * near, an orb of frost that pelts everything it drifts past, and a passive that makes what is frozen brittle. Same
 * shape as {@link SharedSkills}.
 *
 * <p>Every one of them makes a thing: ice, rock, crystal. The cast circle under the mage is the class's own; the skills
 * themselves draw no circles.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class MageSkills {
    public static final Skill ICICLE_SPEAR = active("icicle_spear", PlayerRank.E, 5, 0x9FD8FF, 10, 80, 50,
            MageSkills::icicleSpear, (l, t) -> a(f(spearDamage(l, t))));
    public static final Skill RUNAWAY_BOULDER = active("runaway_boulder", PlayerRank.D, 9, 0xB89A6A, 16, 240, 150,
            MageSkills::runawayBoulder, (l, t) -> a(f(boulderDamage(l, t)), f(MageSkills.BOULDER_MOST)));
    public static final Skill ICE_COFFIN = active("ice_coffin", PlayerRank.C, 12, 0xBFE8FF, 18, 400, 260,
            MageSkills::iceCoffin, (l, t) -> a(f(coffinTicks(l) / 20f), f(coffinShatter(l))));
    public static final Skill ARCANE_PYLON = active("arcane_pylon", PlayerRank.C, 18, 0x9A8CFF, 20, 500, 320,
            MageSkills::arcanePylon, (l, t) -> a(f(pylonTicks(l) / 20f), f(pylonDamage(l, t))));
    public static final Skill SHATTERPOINT = passive("shatterpoint", PlayerRank.C, 22, 0xCFEFFF,
            (l, t) -> a(f(shatterBonus(l)), f(shardDamage(l, t))));
    public static final Skill FROST_ORB = active("frost_orb", PlayerRank.B, 24, 0x7FC8FF, 28, 600, 400,
            MageSkills::frostOrb, (l, t) -> a(f(icicleDamage(l, t)), f(orbDamage(l, t))));

    static {
        ICICLE_SPEAR.element(SkillElement.WATER);
        RUNAWAY_BOULDER.element(SkillElement.EARTH);
        ICE_COFFIN.element(SkillElement.WATER);
        ARCANE_PYLON.element(SkillElement.ARCANE);
        SHATTERPOINT.element(SkillElement.WATER);
        // a freezing wind round a heart of ice: with the spear's water it sets off Frost
        FROST_ORB.element(SkillElement.AIR);
    }

    // ================================================================ numbers

    /** Blocks the spear flies a tick, how far it looks for its mark, and how far past it a second may stand and be struck. */
    public static final double SPEAR_SPEED = 2.5, SPEAR_RANGE = 24, SPEAR_PIERCE = 4;
    /** What the one behind takes of the spear. */
    public static final float PIERCE_SHARE = 0.7f;
    /** Ticks the spear's chill slows, and ticks it freezes what was slowed already. */
    public static final int CHILL = 60, SPEAR_FREEZE = 25;
    /** Blocks the boulder rolls a tick, and the ticks it rolls at most. */
    public static final double ROLL_SPEED = 0.45;
    public static final int ROLL_TICKS = 40;
    /** The boulder's radius, the most its run multiplies a blow, and what each block of the run adds. */
    public static final float BOULDER_RADIUS = 0.75f, BOULDER_MOST = 2f, BOULDER_GROWTH = 0.06f;
    public static final double COFFIN_RANGE = 16;
    /** Ticks a boss or an elite is frozen in place of a coffin. */
    public static final int TOUGH_FREEZE = 30;
    public static final double PYLON_RANGE = 16, PYLON_REACH = 9, PYLON_SHOT_SPEED = 3;
    public static final float PYLON_HEIGHT = 2.4f;
    /** Ticks the pylon takes to rise before its first shot, and between shots. */
    public static final int PYLON_RISE = 8, PYLON_GAP = 20;
    public static final double SHARD_RADIUS = 3;
    /** Blocks the orb drifts a tick, how far round it its icicles reach, and how far its burst. */
    public static final double ORB_SPEED = 0.22, ORB_REACH = 5.5, ORB_BURST = 3.5, ICICLE_SPEED = 1.6;
    /** The orb's life in ticks, ticks between its volleys, how many each volley picks out, and ticks its burst freezes. */
    public static final int ORB_TICKS = 60, ORB_GAP = 10, ORB_TARGETS = 3, ORB_FREEZE = 30;

    public static float spearDamage(int l, int t) { return 6.5f * m(l, t); }
    public static float boulderDamage(int l, int t) { return 4 * m(l, t); }
    public static int coffinTicks(int l) { return 50 + 4 * l; }
    /** Percent more the blow that breaks a coffin deals. */
    public static float coffinShatter(int l) { return 40 + 4 * l; }
    public static int pylonTicks(int l) { return 160 + 8 * l; }
    public static float pylonDamage(int l, int t) { return 2.4f * m(l, t); }
    /** Percent more skill damage to what is frozen solid or sealed in ice. */
    public static float shatterBonus(int l) { return 8 + 1.5f * l; }
    public static float shardDamage(int l, int t) { return 3 * m(l, t); }
    public static float icicleDamage(int l, int t) { return 1.8f * m(l, t); }
    public static float orbDamage(int l, int t) { return 5 * m(l, t); }

    private static Vec3 middle(LivingEntity e) {
        return e.position().add(0, e.getBbHeight() * 0.5, 0);
    }

    /** Whether nothing solid stands between two points. */
    private static boolean sees(Level level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()))
                .getType() == HitResult.Type.MISS;
    }

    // ================================================================ Icicle Spear

    /**
     * A spear of ice at the creature in the mage's sights: it goes through to one close behind on the same line, and
     * slows what it strikes. What was slowed already freezes solid (bosses and elites are only slowed).
     */
    static boolean icicleSpear(ServerPlayer p, Skill s, int l) {
        Vec3 eye = p.getEyePosition();
        LivingEntity target = SkillActions.aim(p, SPEAR_RANGE, x -> canHit(p, x));
        Vec3 end;
        float through = 0;
        LivingEntity behind = null;
        if (target != null) {
            end = middle(target);
            Vec3 dir = end.subtract(eye).normalize();
            double best = SPEAR_PIERCE;
            for (LivingEntity e : foes(p, end, SPEAR_PIERCE + 1)) {
                if (e == target) continue;
                Vec3 rel = middle(e).subtract(end);
                double along = rel.dot(dir);
                double aside = rel.subtract(dir.scale(along)).length();
                if (along <= 0.2 || along > best || aside > 0.8 + e.getBbWidth() / 2 || !p.hasLineOfSight(e)) continue;
                best = along;
                behind = e;
            }
            if (behind != null) through = (float) best;
        } else {
            var clip = p.level().clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(SPEAR_RANGE)), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, p));
            end = clip.getLocation();
            // thrown into the open it finds nothing and flies on
            if (clip.getType() == HitResult.Type.MISS) through = -1;
        }
        int d = RangerSkills.flight(eye.distanceTo(end), SPEAR_SPEED);
        fx(p, Kind.ICICLE, s.color(), end, through, d);
        sound(p, SoundEvents.TRIDENT_THROW.value(), 0.8f, 1.5f);
        sound(p, SoundEvents.PLAYER_HURT_FREEZE, 0.7f, 1.3f);
        ServerLevel level = p.serverLevel();
        float dmg = spearDamage(l, tier(p)) + stat(p, Stat.INT, 0.22f);
        if (target == null) {
            if (through == 0) later(p, d, () -> sound(level, end, SoundEvents.GLASS_BREAK, 0.7f, 1.4f));
            return true;
        }
        LivingEntity first = target;
        later(p, d, () -> spear(p, s, first, dmg));
        if (behind != null) {
            LivingEntity second = behind;
            later(p, d + RangerSkills.flight(through, SPEAR_SPEED), () -> spear(p, s, second, dmg * PIERCE_SHARE));
        }
        return true;
    }

    /** The spear striking home: the blow, then its chill, or frozen solid if it was slowed already. */
    private static void spear(ServerPlayer p, Skill s, LivingEntity e, float dmg) {
        if (!e.isAlive() || !canHit(p, e)) return;
        boolean slowed = e.hasEffect(MobEffects.MOVEMENT_SLOWDOWN) || e.hasEffect(ModEffects.FROSTBITE);
        magic(p, s, e, dmg);
        sound(e, SoundEvents.GLASS_BREAK, 0.7f, 1.5f);
        if (!e.isAlive()) return;
        if (slowed && !Statuses.tough(e) && !e.hasEffect(ModEffects.FROZEN)) ArsenalHits.freeze(e, p, SPEAR_FREEZE);
        else e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, CHILL, 0));
    }

    // ================================================================ Runaway Boulder

    /**
     * A boulder wrenched out of the ground and sent rolling the way the mage faces, over the land: everything in its way
     * is struck once, harder the further it has rolled, knocked aside and slowed. A wall right ahead leaves no room.
     */
    static boolean runawayBoulder(ServerPlayer p, Skill s, int l) {
        Vec3 face = facing(p);
        // the client rolls the same boulder from the same numbers, so they go out as they are sent
        float yaw = (float) (Mth.atan2(-face.x, face.z) * Mth.RAD_TO_DEG);
        Vec3 dir = Vec3.directionFromRotation(0, yaw);
        Vec3 foot = ground(p.serverLevel(), p.position().add(dir.scale(1.4)));
        Vec3 start = new Vec3((float) foot.x, (float) foot.y, (float) foot.z);
        List<Vec3> path = roll(p.level(), start, dir, ROLL_TICKS);
        if (path.size() < 4) return false;
        int ticks = path.size() - 1;
        fx(p, Kind.BOULDER, s.color(), start, yaw, ticks);
        ServerLevel level = p.serverLevel();
        sound(level, start, SoundEvents.ROOTED_DIRT_BREAK, 1.2f, 0.5f);
        sound(level, start, SoundEvents.STONE_BREAK, 1f, 0.5f);
        float dmg = boulderDamage(l, tier(p)) + stat(p, Stat.INT, 0.15f);
        Vec3 side = new Vec3(-dir.z, 0, dir.x);
        Set<Integer> struck = new HashSet<>();
        for (int t = 1; t <= ticks; t++) {
            int tick = t;
            Vec3 centre = path.get(t).add(0, BOULDER_RADIUS, 0);
            later(p, t, () -> {
                float grown = Math.min(BOULDER_MOST, 1 + BOULDER_GROWTH * (float) (tick * ROLL_SPEED));
                for (LivingEntity e : foes(p, centre, BOULDER_RADIUS + 0.55)) {
                    if (!struck.add(e.getId())) continue;
                    magic(p, s, e, dmg * grown);
                    e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 0));
                    if (!Statuses.tough(e)) {
                        // thrown off to whichever side of it the creature stood
                        double way = e.position().subtract(centre).dot(side) >= 0 ? 1 : -1;
                        e.setDeltaMovement(side.x * way * 0.8 + dir.x * 0.3, 0.4, side.z * way * 0.8 + dir.z * 0.3);
                        e.hurtMarked = true;
                    }
                    sound(e, SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1f, 0.6f);
                }
                if (tick % 5 == 0) sound(level, centre, SoundEvents.GRAVEL_STEP, 1.2f, 0.5f);
                if (tick == ticks) {
                    sound(level, centre, SoundEvents.STONE_BREAK, 1.2f, 0.6f);
                    sound(level, centre, SoundEvents.GRAVEL_BREAK, 1f, 0.7f);
                }
            });
        }
        return true;
    }

    /**
     * Where a rolling boulder's foot is, tick by tick, from {@code start} along {@code dir}: over the ground, up a step,
     * down a slope, stopping at a wall, a low roof or a drop of more than a block. Both sides roll it from the same
     * numbers, so the boulder drawn is the one that strikes.
     */
    public static List<Vec3> roll(Level level, Vec3 start, Vec3 dir, int ticks) {
        List<Vec3> out = new ArrayList<>();
        if (!fits(level, start)) return out;
        out.add(start);
        Vec3 at = start;
        for (int t = 0; t < ticks; t++) {
            Vec3 next = at.add(dir.x * ROLL_SPEED, 0, dir.z * ROLL_SPEED);
            // the ground under the next spot, looked for from a step above it
            var hit = level.clip(new ClipContext(next.add(0, 1.1, 0), next.add(0, -1.3, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.MISS) break;
            Vec3 g = hit.getLocation();
            if (g.y > at.y + 1.05 || !fits(level, g)) break;
            at = g;
            out.add(at);
        }
        return out;
    }

    /** Whether a boulder standing on {@code foot} has room. */
    private static boolean fits(Level level, Vec3 foot) {
        double r = BOULDER_RADIUS * 0.8;
        return level.noCollision(new AABB(foot.x - r, foot.y + 0.1, foot.z - r, foot.x + r, foot.y + BOULDER_RADIUS * 2 - 0.1, foot.z + r));
    }

    // ================================================================ Ice Coffin

    /** A creature sealed in ice: until when, how much more the blow that breaks it deals, and whether one has. */
    private static final class Coffin {
        final long until;
        final float bonus;
        boolean broken;

        Coffin(long until, float bonus) {
            this.until = until;
            this.bonus = bonus;
        }
    }

    /** Server thread only. */
    private static final Map<LivingEntity, Coffin> COFFINS = new WeakHashMap<>();

    /**
     * The creature in the mage's sights sealed in a block of ice: it can't move or strike, and the first blow a hunter
     * lands breaks it for more. Bosses and elites are too big to seal: they are frozen solid a moment instead.
     */
    static boolean iceCoffin(ServerPlayer p, Skill s, int l) {
        LivingEntity target = SkillActions.aim(p, COFFIN_RANGE, x -> canHit(p, x));
        if (target == null) return false;
        sound(target, SoundEvents.PLAYER_HURT_FREEZE, 1f, 0.7f);
        sound(target, SoundEvents.GLASS_PLACE, 1.2f, 0.5f);
        if (Statuses.tough(target)) {
            // ice up its legs, holding it to the ground
            fx(target, Kind.COFFIN, s.color(), target.position(), 0.35f, TOUGH_FREEZE);
            ArsenalHits.freeze(target, p, TOUGH_FREEZE);
            return true;
        }
        int ticks = coffinTicks(l);
        COFFINS.put(target, new Coffin(p.level().getGameTime() + ticks, coffinShatter(l)));
        SkillCombat.stun(target, ticks);
        fx(target, Kind.COFFIN, s.color(), target.position(), 1, ticks);
        return true;
    }

    /** Whether {@code e} is sealed in a coffin of ice. Public for the game tests. */
    public static boolean encased(LivingEntity e) {
        if (COFFINS.isEmpty()) return false;
        Coffin c = COFFINS.get(e);
        return c != null && e.level().getGameTime() < c.until;
    }

    /** The first blow a hunter lands on a coffin breaks it for more and frees what was in it; from inside one, nothing lands. */
    @SubscribeEvent
    static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity e = event.getEntity();
        if (COFFINS.isEmpty() || e.level().isClientSide) return;
        if (event.getSource().getEntity() instanceof LivingEntity by && by != e && encased(by)) {
            event.setCanceled(true);
            return;
        }
        Coffin c = COFFINS.get(e);
        if (c == null || c.broken || e.level().getGameTime() >= c.until || event.getAmount() <= 0 || !(event.getSource().getEntity() instanceof Player)) {
            return;
        }
        c.broken = true;
        event.setAmount(event.getAmount() * (1 + c.bonus / 100f));
        SkillCombat.unstun(e);
        SkillFx.play(e, Kind.COFFIN, ICE_COFFIN.color(), e.position(), 0, 0, SkillElement.WATER);
        sound(e, SoundEvents.GLASS_BREAK, 1.3f, 0.7f);
        // still in it for the rest of this tick: the blow that breaks it may kill, and Shatterpoint sees that
        ServerScheduler.schedule(1, () -> COFFINS.remove(e, c));
    }

    // ================================================================ Arcane Pylon

    /**
     * A crystal pylon raised where the mage looks: once a second it shoots the nearest creature it can see within nine
     * blocks.
     */
    static boolean arcanePylon(ServerPlayer p, Skill s, int l) {
        ServerLevel level = p.serverLevel();
        Vec3 at = spot(p, PYLON_RANGE);
        int ticks = pylonTicks(l);
        fx(p, Kind.PYLON, s.color(), at, PYLON_HEIGHT, ticks);
        sound(level, at, SoundEvents.AMETHYST_CLUSTER_PLACE, 1.5f, 0.6f);
        sound(level, at, SoundEvents.BEACON_ACTIVATE, 0.7f, 1.6f);
        float dmg = pylonDamage(l, tier(p)) + stat(p, Stat.INT, 0.08f);
        Vec3 tip = at.add(0, PYLON_HEIGHT + 0.2, 0);
        for (int t = PYLON_RISE; t < ticks; t += PYLON_GAP) later(p, t, () -> pylonShot(p, s, level, tip, dmg));
        later(p, ticks, () -> sound(level, at, SoundEvents.AMETHYST_CLUSTER_BREAK, 1.2f, 0.7f));
        return true;
    }

    private static void pylonShot(ServerPlayer p, Skill s, ServerLevel level, Vec3 tip, float dmg) {
        LivingEntity target = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity e : foes(p, tip, PYLON_REACH)) {
            double d = middle(e).distanceToSqr(tip);
            if (d < best && sees(level, tip, middle(e))) {
                best = d;
                target = e;
            }
        }
        if (target == null) return;
        LivingEntity struck = target;
        int d = RangerSkills.flight(Math.sqrt(best), PYLON_SHOT_SPEED);
        // a shard from the pylon's tip into the creature (size 0)
        SkillFx.play(struck, Kind.PYLON, s.color(), tip, 0, d, s.element());
        sound(level, tip, SoundEvents.AMETHYST_BLOCK_RESONATE, 1f, 1.8f);
        later(p, d, () -> {
            if (!struck.isAlive() || !canHit(p, struck)) return;
            // a shot a second at the nearest must not drive it off
            RangerPath.unmoved(struck, () -> magic(p, s, struck, dmg));
            sound(struck, SoundEvents.AMETHYST_BLOCK_HIT, 1f, 1.2f);
        });
    }

    /** The ground where the mage looks, at most {@code range} away; in front of them if they look at the sky. */
    private static Vec3 spot(ServerPlayer p, double range) {
        Vec3 aim = SkillActions.aimPoint(p, range).subtract(p.getLookAngle().scale(0.4));
        var hit = p.level().clip(new ClipContext(aim.add(0, 0.5, 0), aim.add(0, -8, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty()));
        if (hit.getType() != HitResult.Type.MISS) return hit.getLocation();
        return ground(p.serverLevel(), p.position().add(facing(p).scale(3)));
    }

    // ================================================================ Shatterpoint

    /** Frozen solid or sealed in ice. Public for the game tests. */
    public static boolean brittle(LivingEntity e) {
        return e.hasEffect(ModEffects.FROZEN) || encased(e);
    }

    /** The share more a skill's blow by {@code p} deals to {@code e}: Shatterpoint on something brittle, else 0. */
    static float shatter(ServerPlayer p, LivingEntity e) {
        int l = SkillAPI.level(p, SHATTERPOINT);
        return l > 0 && brittle(e) ? shatterBonus(l) / 100f : 0;
    }

    /** Shatterpoint: what the mage kills while it is frozen or sealed bursts into shards that strike the creatures round it. */
    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide || !(event.getSource().getEntity() instanceof ServerPlayer p) || dead == p) return;
        int l = SkillAPI.level(p, SHATTERPOINT);
        if (l <= 0 || !brittle(dead)) return;
        Vec3 at = middle(dead);
        float dmg = shardDamage(l, tier(p)) + stat(p, Stat.INT, 0.08f);
        SkillFx.play(p, Kind.SHARDS, SHATTERPOINT.color(), at, 1.4f, 0, SkillElement.WATER);
        sound(p.serverLevel(), at, SoundEvents.GLASS_BREAK, 1.3f, 0.8f);
        later(p, 1, () -> {
            for (LivingEntity e : foes(p, at, SHARD_RADIUS)) magic(p, SHATTERPOINT, e, dmg);
        });
    }

    // ================================================================ Frost Orb

    /**
     * An orb of ice sent drifting the way the mage looks: twice a second it throws icicles at the creatures nearest it,
     * chilling them, and at the end it bursts, freezing solid the chilled ones close by (not bosses or elites).
     */
    static boolean frostOrb(ServerPlayer p, Skill s, int l) {
        Vec3 look = p.getLookAngle();
        Vec3 start = p.getEyePosition().add(look.scale(0.8)).add(0, -0.25, 0);
        double reach = ORB_SPEED * ORB_TICKS;
        var clip = p.level().clip(new ClipContext(start, start.add(look.scale(reach)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double go = clip.getType() == HitResult.Type.MISS ? reach : Math.max(0, start.distanceTo(clip.getLocation()) - 0.5);
        Vec3 end = start.add(look.scale(go));
        int arrive = Mth.clamp((int) Math.ceil(go / ORB_SPEED), 1, ORB_TICKS);
        fx(p, Kind.FROST, s.color(), end, arrive, ORB_TICKS);
        sound(p, SoundEvents.PLAYER_HURT_FREEZE, 1f, 0.6f);
        sound(p, SoundEvents.AMETHYST_BLOCK_RESONATE, 1f, 0.6f);
        float dmg = icicleDamage(l, tier(p)) + stat(p, Stat.INT, 0.03f);
        for (int t = ORB_GAP / 2; t < ORB_TICKS; t += ORB_GAP) {
            Vec3 orb = start.lerp(end, Math.min(1, t / (double) arrive));
            later(p, t, () -> volley(p, s, orb, dmg));
        }
        float burst = orbDamage(l, tier(p)) + stat(p, Stat.INT, 0.15f);
        later(p, ORB_TICKS, () -> orbBurst(p, s, end, burst));
        return true;
    }

    /** Icicles from the orb at the creatures nearest it that it can see. */
    private static void volley(ServerPlayer p, Skill s, Vec3 orb, float dmg) {
        List<LivingEntity> marks = foes(p, orb, ORB_REACH).stream()
                .filter(e -> sees(p.level(), orb, middle(e)))
                .sorted(Comparator.comparingDouble(e -> e.distanceToSqr(orb)))
                .limit(ORB_TARGETS)
                .toList();
        for (LivingEntity e : marks) {
            int d = RangerSkills.flight(orb.distanceTo(middle(e)), ICICLE_SPEED);
            SkillFx.play(e, Kind.FROST, s.color(), orb, 0, d, s.element());
            later(p, d, () -> {
                if (!e.isAlive() || !canHit(p, e)) return;
                RangerPath.unmoved(e, () -> magic(p, s, e, dmg));
                e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 0));
            });
        }
        if (!marks.isEmpty()) sound(p.serverLevel(), orb, SoundEvents.AMETHYST_BLOCK_HIT, 0.8f, 1.9f);
    }

    private static void orbBurst(ServerPlayer p, Skill s, Vec3 at, float dmg) {
        ServerLevel level = p.serverLevel();
        sound(level, at, SoundEvents.GLASS_BREAK, 1.4f, 0.6f);
        sound(level, at, SoundEvents.PLAYER_HURT_FREEZE, 1f, 0.5f);
        for (LivingEntity e : foes(p, at, ORB_BURST)) {
            boolean chilled = e.hasEffect(MobEffects.MOVEMENT_SLOWDOWN);
            // frozen where it stands, not flung
            RangerPath.unmoved(e, () -> magic(p, s, e, dmg));
            if (e.isAlive() && chilled && !Statuses.tough(e) && !e.hasEffect(ModEffects.FROZEN)) ArsenalHits.freeze(e, p, ORB_FREEZE);
        }
    }

    // ================================================================ builders

    private static Skill active(String path, PlayerRank grade, int unlock, int color, float mana, int cooldown, int cooldownAtMax,
                                Skill.Action action, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.ACTIVE, PlayerClass.MAGE, grade, unlock, false, color, mana, cooldown, cooldownAtMax, action, args));
    }

    private static Skill passive(String path, PlayerRank grade, int unlock, int color, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.PASSIVE, PlayerClass.MAGE, grade, unlock, false, color, 0, 0, 0, null, args));
    }

    /** Touch the class so its skills are registered. */
    static void init() {}

    private MageSkills() {}
}
