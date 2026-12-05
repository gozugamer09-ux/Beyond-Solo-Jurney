package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.party.Parties;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.beyondsolo.skill.SkillActions.canHit;
import static com.beyondsolo.skill.SkillActions.f;
import static com.beyondsolo.skill.SubclassKit.*;

/**
 * The ranger's second set of skills, before and after the job change: an arrow that splits in the air and finds a foe
 * with each piece, a blunt iron-headed arrow that knocks a creature senseless, a row of sharpened stakes driven up out
 * of the ground, a flare that lights up everything near it for the ranger's shots, barbed heads that make arrows bleed,
 * and a ballista bolt that goes through a whole line and nails the first creature to the wall. Same shape as
 * {@link SharedSkills}.
 *
 * <p>No circles: what is seen is the arrows themselves, iron, wood, fire and a bolt the size of a spear.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class RangerSkills {
    public static final Skill FORKED_SHOT = active("forked_shot", PlayerRank.E, 5, 0xD8F07A, 8, 100, 60,
            RangerSkills::forkedShot, (l, t) -> a(f(splitArrows(l)), f(splitDamage(l, t))));
    public static final Skill HAMMERHEAD_ARROW = active("hammerhead_arrow", PlayerRank.D, 9, 0xC8B090, 10, 200, 120,
            RangerSkills::hammerhead, (l, t) -> a(f(hammerDamage(l, t)), f(RangerSkills.DAZE / 20f)));
    public static final Skill PALISADE = active("palisade", PlayerRank.C, 12, 0xA07850, 14, 400, 260,
            RangerSkills::palisade, (l, t) -> a(f(stakeDamage(l, t)), f(palisadeTicks(l) / 20f)));
    public static final Skill FLARE_ARROW = active("flare_arrow", PlayerRank.C, 18, 0xFFE0A0, 10, 600, 400,
            RangerSkills::flareArrow, (l, t) -> a(f(flareTicks(l) / 20f), f(flareBonus(l))));
    public static final Skill BARBED_ARROWS = passive("barbed_arrows", PlayerRank.C, 22, 0xB04040,
            (l, t) -> a(f(barbBleed(l))));
    public static final Skill BALLISTA_BOLT = active("ballista_bolt", PlayerRank.B, 24, 0xE8D0A0, 24, 500, 320,
            RangerSkills::ballista, (l, t) -> a(f(boltDamage(l, t))));

    static {
        FORKED_SHOT.element(SkillElement.AIR);
        HAMMERHEAD_ARROW.element(SkillElement.EARTH);
        PALISADE.element(SkillElement.NATURE);
        FLARE_ARROW.element(SkillElement.LIGHT);
        BARBED_ARROWS.element(SkillElement.PHYSICAL);
        BALLISTA_BOLT.element(SkillElement.PHYSICAL);
    }

    // ================================================================ numbers

    /** Blocks a skill's arrow flies a tick, and a ballista bolt. */
    public static final double ARROW_SPEED = 3, BOLT_SPEED = 3.2;
    /** Forked Shot forks this far out and looks this far round the split for foes. */
    public static final double SPLIT_AT = 5, SPLIT_REACH = 16;
    public static final double HAMMER_RANGE = 28;
    /** Ticks a hammerhead's blow leaves a creature senseless. */
    public static final int DAZE = 30;
    /** The stakes stand this far ahead, this far to either side of the middle one. */
    public static final double STAKES_AHEAD = 3, STAKES_HALF = 3;
    public static final double FLARE_RANGE = 30, FLARE_REACH = 20;
    /** A blow from at least this far away counts as a shot for the flare's light. */
    public static final double SHOT_DISTANCE = 6;
    public static final double BOLT_RANGE = 32;

    public static int splitArrows(int l) { return 3 + (l >= 4 ? 1 : 0) + (l >= 8 ? 1 : 0); }
    public static float splitDamage(int l, int t) { return 3 * m(l, t); }
    public static float hammerDamage(int l, int t) { return 4.5f * m(l, t); }
    public static float stakeDamage(int l, int t) { return 4 * m(l, t); }
    public static int palisadeTicks(int l) { return 120 + 8 * l; }
    public static int flareTicks(int l) { return 200 + 10 * l; }
    /** Percent more damage shots deal to what the flare lights. */
    public static float flareBonus(int l) { return 10 + 1.5f * l; }
    /** Bleed buildup each arrow leaves. */
    public static float barbBleed(int l) { return 4 + 1.2f * l; }
    public static float boltDamage(int l, int t) { return 9 * m(l, t); }

    /** Ticks a skill's arrow takes over a distance. */
    static int flight(double distance, double speed) {
        return Math.max(1, (int) Math.ceil(distance / speed));
    }

    /** The creatures a line from {@code a} to {@code b} passes through, nearest first. */
    private static List<LivingEntity> onLine(ServerPlayer p, Vec3 a, Vec3 b, double grow) {
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, new AABB(a, b).inflate(grow + 1), x -> canHit(p, x))) {
            if (e.getBoundingBox().inflate(grow).clip(a, b).isPresent()) out.add(e);
        }
        out.sort(Comparator.comparingDouble(e -> e.distanceToSqr(a)));
        return out;
    }

    private static Vec3 middle(LivingEntity e) {
        return e.position().add(0, e.getBbHeight() * 0.5, 0);
    }

    // ================================================================ Forked Shot

    /**
     * An arrow that splits a few blocks out into several, each finding one of the foes nearest the aim. Arrows that find
     * nothing fly on, fanned out.
     */
    static boolean forkedShot(ServerPlayer p, Skill s, int l) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        Vec3 split = SkillActions.aimPoint(p, SPLIT_AT).subtract(look.scale(0.3));
        int n = splitArrows(l);
        List<LivingEntity> picks = foes(p, split, SPLIT_REACH).stream()
                .filter(e -> middle(e).subtract(eye).normalize().dot(look) >= 0.75 || e.distanceTo(p) < SPLIT_AT)
                .filter(p::hasLineOfSight)
                .sorted(Comparator.comparingDouble(e -> -middle(e).subtract(eye).normalize().dot(look)))
                .limit(n)
                .toList();
        int out = flight(eye.distanceTo(split), ARROW_SPEED);
        // size: one more than the arrows that fly on with nothing to find
        fx(p, Kind.SPLIT, s.color(), split, 1 + n - picks.size(), out);
        sound(p, SoundEvents.ARROW_SHOOT, 1f, 1.2f);
        float dmg = splitDamage(l, tier(p)) + stat(p, Stat.AGI, 0.1f);
        later(p, out, () -> {
            sound(p.serverLevel(), split, SoundEvents.CROSSBOW_SHOOT, 0.6f, 1.8f);
            for (LivingEntity e : picks) {
                if (!e.isAlive()) continue;
                int d = flight(split.distanceTo(middle(e)), ARROW_SPEED);
                // drawn from where it split to the creature it found (size 0: a piece)
                SkillFx.play(e, Kind.SPLIT, s.color(), split, 0, d, s.element());
                later(p, d, () -> {
                    if (!e.isAlive() || !canHit(p, e)) return;
                    hit(p, s, e, dmg);
                    sound(e, SoundEvents.ARROW_HIT, 0.8f, 1.1f);
                });
            }
        });
        return true;
    }

    // ================================================================ Hammerhead Arrow

    /** An arrow with a blunt iron head: the first creature it meets is knocked back and senseless (bosses only slowed). */
    static boolean hammerhead(ServerPlayer p, Skill s, int l) {
        Vec3 eye = p.getEyePosition();
        Vec3 end = SkillActions.aimPoint(p, HAMMER_RANGE);
        List<LivingEntity> line = onLine(p, eye, end, 0.3);
        LivingEntity target = line.isEmpty() ? null : line.get(0);
        Vec3 impact = target != null ? target.getBoundingBox().inflate(0.3).clip(eye, end).orElse(middle(target)) : end;
        int d = flight(eye.distanceTo(impact), ARROW_SPEED);
        fx(p, Kind.BLUNT, s.color(), impact, 1, d);
        sound(p, SoundEvents.CROSSBOW_SHOOT, 1f, 0.6f);
        float dmg = hammerDamage(l, tier(p)) + stat(p, Stat.AGI, 0.15f);
        Vec3 dir = impact.subtract(eye).normalize();
        later(p, d, () -> {
            sound(p.serverLevel(), impact, SoundEvents.ANVIL_PLACE, 0.6f, 1.6f);
            if (target != null && target.isAlive() && canHit(p, target)) {
                hit(p, s, target, dmg);
                if (Statuses.tough(target)) {
                    target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, DAZE, 1));
                } else {
                    target.knockback(1.4, -dir.x, -dir.z);
                    SubclassActions.stun(target, DAZE);
                }
            }
            for (LivingEntity e : foes(p, impact, 2)) if (e != target) push(e, impact, 0.5, 0.25);
        });
        return true;
    }

    // ================================================================ Palisade

    /**
     * Sharpened stakes driven up out of the ground in a row across the way the ranger faces: what stands there is struck
     * and thrown back, and while they stand nothing walks through them.
     */
    static boolean palisade(ServerPlayer p, Skill s, int l) {
        Vec3 dir = facing(p);
        Vec3 across = new Vec3(-dir.z, 0, dir.x);
        Vec3 centre = ground(p.serverLevel(), p.position().add(dir.scale(STAKES_AHEAD)));
        int ticks = palisadeTicks(l);
        fx(p, Kind.STAKES, s.color(), centre, (float) STAKES_HALF, ticks);
        sound(p, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, 0.7f, 1.3f);
        sound(p, SoundEvents.ROOTED_DIRT_BREAK, 1f, 0.7f);
        float dmg = stakeDamage(l, tier(p)) + stat(p, Stat.AGI, 0.12f);
        for (LivingEntity e : foes(p, centre, STAKES_HALF + 2)) {
            if (!onStakes(e, centre, dir, across)) continue;
            hit(p, s, e, dmg);
            push(e, p.position(), 0.9, 0.5);
        }
        Map<Integer, Long> scratched = new HashMap<>();
        repeat(p, ticks, 2, () -> {
            long now = p.level().getGameTime();
            for (LivingEntity e : foes(p, centre, STAKES_HALF + 2)) {
                if (!onStakes(e, centre, dir, across)) continue;
                // back the way it came, and a scratch from the points once a second
                double depth = e.position().subtract(centre).dot(dir);
                Vec3 back = dir.scale(depth >= 0 ? 1 : -1);
                e.setDeltaMovement(back.x * 0.35, Math.max(e.getDeltaMovement().y, 0.1), back.z * 0.35);
                e.hurtMarked = true;
                if (scratched.getOrDefault(e.getId(), 0L) <= now) {
                    scratched.put(e.getId(), now + 20);
                    RangerPath.unmoved(e, () -> hit(p, s, e, dmg * 0.25f));
                }
            }
        });
        return true;
    }

    /** Whether a creature stands among the stakes. */
    private static boolean onStakes(LivingEntity e, Vec3 centre, Vec3 dir, Vec3 across) {
        Vec3 rel = e.position().subtract(centre);
        return Math.abs(rel.dot(across)) <= STAKES_HALF + 0.4 && Math.abs(rel.dot(dir)) <= 0.9 + e.getBbWidth() / 2 && Math.abs(rel.y) <= 2.5;
    }

    // ================================================================ Flare Arrow

    /** A flare burning: whose, where, how much more their party's shots deal to what it lights, until when. Server thread only. */
    private record Flare(ResourceKey<Level> level, UUID owner, Vec3 at, float bonus, long until) {
        boolean lights(LivingEntity e) {
            return e.level().dimension() == level && e.level().getGameTime() < until && e.position().distanceToSqr(at) <= FLARE_REACH * FLARE_REACH;
        }

        boolean helps(Player by) {
            return by.getUUID().equals(owner) || by.getServer() != null && Parties.together(by.getServer(), owner, by.getUUID())
                    && !PlayerDuels.rivals(owner, by.getUUID());
        }
    }

    private static final List<Flare> FLARES = new ArrayList<>();

    /**
     * A flare shot where the ranger looks, to burn where it lands: everything near it glows, seen through walls, and
     * takes more from the ranger's and their party's shots (blows from six blocks or more).
     */
    static boolean flareArrow(ServerPlayer p, Skill s, int l) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        var clip = p.level().clip(new ClipContext(eye, eye.add(look.scale(FLARE_RANGE)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        // in a wall or the ground it sticks; shot into the open it comes down on the ground under where it ran out
        Vec3 at = clip.getType() == HitResult.Type.MISS ? ground(p.serverLevel(), clip.getLocation()) : clip.getLocation().subtract(look.scale(0.15));
        int d = flight(eye.distanceTo(at), ARROW_SPEED);
        int ticks = flareTicks(l);
        fx(p, Kind.FLARE, s.color(), at, (float) FLARE_REACH, d + ticks);
        sound(p, SoundEvents.ARROW_SHOOT, 1f, 0.8f);
        ServerLevel level = p.serverLevel();
        UUID owner = p.getUUID();
        float bonus = flareBonus(l);
        later(p, d, () -> {
            long now = level.getGameTime();
            FLARES.removeIf(f -> now >= f.until);
            FLARES.add(new Flare(level.dimension(), owner, at, bonus, now + ticks));
            sound(level, at, SoundEvents.FIRECHARGE_USE, 1f, 1.4f);
        });
        for (int t = d; t < d + ticks; t += 20) {
            later(p, t, () -> {
                for (LivingEntity e : foes(p, at, FLARE_REACH)) e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 30, 0, false, false));
            });
        }
        return true;
    }

    /** Percent more damage a shot by {@code by} deals to {@code e}: the strongest flare of theirs or their party's lighting it, 0 if none. */
    public static float lit(LivingEntity e, Player by) {
        if (FLARES.isEmpty()) return 0;
        float best = 0;
        for (Flare f : FLARES) if (f.lights(e) && f.helps(by)) best = Math.max(best, f.bonus);
        return best;
    }

    @SubscribeEvent
    static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide || FLARES.isEmpty() || !(event.getSource().getEntity() instanceof Player by)) return;
        if (by.distanceTo(e) < SHOT_DISTANCE) return;
        float more = lit(e, by);
        if (more > 0) event.setAmount(event.getAmount() * (1 + more / 100f));
    }

    // ================================================================ Barbed Arrows

    /** Barbed Arrows: every arrow of the ranger's that strikes home leaves bleed buildup. */
    @SubscribeEvent
    static void onArrow(LivingDamageEvent.Post event) {
        if (!(event.getSource().getDirectEntity() instanceof AbstractArrow) || !(event.getSource().getEntity() instanceof ServerPlayer p)) return;
        LivingEntity e = event.getEntity();
        if (e == p || event.getNewDamage() <= 0 || !e.isAlive()) return;
        int l = SkillAPI.level(p, BARBED_ARROWS);
        if (l > 0) Buildups.add(e, Buildups.BLOOD, barbBleed(l), p);
    }

    // ================================================================ Ballista Bolt

    /**
     * A bolt as long as a spear, loosed at full draw: it goes through everything in a line, a little weaker with each,
     * carries the first creature (not a boss) along, and nails it to the wall if one is close behind.
     */
    static boolean ballista(ServerPlayer p, Skill s, int l) {
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        var clip = p.level().clip(new ClipContext(eye, eye.add(look.scale(BOLT_RANGE)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        boolean wall = clip.getType() != HitResult.Type.MISS;
        Vec3 end = clip.getLocation();
        List<LivingEntity> line = onLine(p, eye, end, 0.6);
        int d = flight(eye.distanceTo(end), BOLT_SPEED);
        fx(p, Kind.BALLISTA, s.color(), end, wall ? 1 : 0, d);
        sound(p, SoundEvents.CROSSBOW_SHOOT, 1.2f, 0.5f);
        sound(p, SoundEvents.TRIDENT_THROW.value(), 1f, 0.6f);
        float dmg = boltDamage(l, tier(p)) + stat(p, Stat.AGI, 0.25f);
        LivingEntity carried = line.stream().filter(e -> !Statuses.tough(e)).findFirst().orElse(null);
        for (int i = 0; i < line.size(); i++) {
            LivingEntity e = line.get(i);
            float share = Math.max(0.4f, 1 - 0.15f * i);
            later(p, flight(eye.distanceTo(middle(e)), BOLT_SPEED), () -> {
                if (!e.isAlive() || !canHit(p, e)) return;
                hit(p, s, e, dmg * share);
                sound(e, SoundEvents.TRIDENT_HIT, 1f, 0.6f);
                if (e == carried) {
                    e.setDeltaMovement(look.x * 2.2, 0.15, look.z * 2.2);
                    e.hurtMarked = true;
                } else {
                    e.knockback(0.6, -look.x, -look.z);
                }
            });
        }
        if (wall && carried != null) {
            later(p, d + 3, () -> {
                if (!carried.isAlive() || !canHit(p, carried) || carried.position().distanceTo(end) > 2.5 + carried.getBbWidth()) return;
                // nailed to the wall: held there, and the blow of it
                SubclassActions.stun(carried, 40);
                hit(p, s, carried, dmg * 0.5f);
                sound(carried, SoundEvents.ANVIL_LAND, 0.7f, 0.8f);
                fxAt(p.serverLevel(), Kind.SHARDS, s.color(), middle(carried), 1f, 1);
            });
        }
        return true;
    }

    // ================================================================ builders

    private static Skill active(String path, PlayerRank grade, int unlock, int color, float mana, int cooldown, int cooldownAtMax,
                                Skill.Action action, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.ACTIVE, PlayerClass.RANGER, grade, unlock, false, color, mana, cooldown, cooldownAtMax, action, args));
    }

    private static Skill passive(String path, PlayerRank grade, int unlock, int color, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.PASSIVE, PlayerClass.RANGER, grade, unlock, false, color, 0, 0, 0, null, args));
    }

    /** Touch the class so its skills are registered. */
    static void init() {}

    private RangerSkills() {}
}
