package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.BalanceHooks;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static com.beyondsolo.skill.SkillActions.canHit;
import static com.beyondsolo.skill.SkillActions.f;
import static com.beyondsolo.skill.SubclassKit.*;

/**
 * The guardian's second set of skills, before and after the job change: a steel gauntlet thrown down as a challenge, an
 * iron chain binding the guardian to a hunter whose blows they take, a war standard planted to hold the line, two
 * millstones rolling round the guardian, a passive that steadies them under every blow, and a ship's anchor flung onto a
 * monster and moored to it. Same shape as {@link SharedSkills}.
 *
 * <p>Every one of them is a thing: steel, iron links, a pole and its cloth, dressed stone, an anchor. Guards go through
 * {@link BalanceHooks#keep}, so no stack of them makes a hunter untouchable.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class GuardianSkills {
    public static final Skill THROWN_GAUNTLET = active("thrown_gauntlet", PlayerRank.E, 5, 0xC9CED8, 10, 200, 120,
            GuardianSkills::thrownGauntlet, (l, t) -> a(f(gauntletDamage(l, t)), f(challengeTicks(l) / 20f)));
    public static final Skill IRON_VOW = active("iron_vow", PlayerRank.D, 9, 0xB4AA96, 14, 400, 260,
            GuardianSkills::ironVow, (l, t) -> a(f(GuardianSkills.VOW_TICKS / 20f), f(vowShare(l))));
    public static final Skill WAR_STANDARD = active("war_standard", PlayerRank.C, 12, 0xD8463A, 18, 600, 400,
            GuardianSkills::warStandard, (l, t) -> a(f(plantDamage(l, t)), f(standardTicks(l) / 20f), f(standardCut(l))));
    public static final Skill MILLSTONES = active("millstones", PlayerRank.C, 18, 0xB0A48C, 18, 360, 220,
            GuardianSkills::millstones, (l, t) -> a(f(GuardianSkills.MILL_TICKS / 20f), f(millDamage(l, t))));
    public static final Skill STALWART = passive("stalwart", PlayerRank.C, 22, 0xC8B890,
            (l, t) -> a(f(stalwartRelief(l))));
    public static final Skill IRON_ANCHOR = active("iron_anchor", PlayerRank.B, 24, 0x7A8696, 24, 420, 280,
            GuardianSkills::ironAnchor, (l, t) -> a(f(anchorDamage(l, t)), f(moorTicks(l) / 20f)));

    static {
        THROWN_GAUNTLET.element(SkillElement.PHYSICAL);
        IRON_VOW.element(SkillElement.PHYSICAL);
        WAR_STANDARD.element(SkillElement.LIGHT);
        MILLSTONES.element(SkillElement.EARTH);
        STALWART.element(SkillElement.EARTH);
        // dredged up out of the deep, still streaming
        IRON_ANCHOR.element(SkillElement.WATER);
    }

    // ================================================================ numbers

    public static final double GAUNTLET_RANGE = 16, GAUNTLET_SPEED = 0.9;
    /** The least a thrown gauntlet is in the air, so that it is seen going. */
    public static final int GAUNTLET_FLIGHT = 4;
    /** What a challenged creature's blows on anyone but its challenger keep. */
    public static final float CHALLENGE_KEEP = 0.6f;
    /** How far a hunter may be to be bound, and how far apart the chain lets them go before it breaks. */
    public static final double VOW_RANGE = 16, VOW_REACH = 24;
    public static final int VOW_TICKS = 200;
    public static final double STANDARD_RADIUS = 6, PLANT_RADIUS = 2.5;
    /** Ticks the standard falls before it is planted, and the fatigue (percent of the meter) it eases a second. */
    public static final int STANDARD_DROP = 4;
    public static final float STANDARD_RELIEF = 0.5f;
    /** How far out the millstones roll, how big they are, the ticks of a lap, and how long they roll. */
    public static final double MILL_RING = 2.5, MILL_STONE = 0.7;
    public static final int MILL_LAP = 24, MILL_TICKS = 100;
    /** Ticks before the stones strike the same creature again. */
    public static final int MILL_GAP = 8;
    public static final double ANCHOR_RANGE = 18, ANCHOR_RADIUS = 2.5, ANCHOR_SPEED = 1.3;
    /** The least it is in the air: it is heavy. */
    public static final int ANCHOR_FLIGHT = 10;
    /** How far its chain lets a moored creature go from it. */
    public static final double MOOR_REACH = 3.5;
    /** How far short of the monster's edge it comes down: at its feet, where it is seen and not lost inside it. */
    public static final double ANCHOR_SHORT = 1.2;

    public static float gauntletDamage(int l, int t) { return 3.5f * m(l, t); }
    public static int challengeTicks(int l) { return 100 + 6 * l; }
    /** Percent of every blow on the bound hunter the guardian takes instead. */
    public static float vowShare(int l) { return 30 + 2 * l; }
    public static float plantDamage(int l, int t) { return 3 * m(l, t); }
    public static int standardTicks(int l) { return 160 + 8 * l; }
    /** Percent less every blow on a hunter by the standard does. */
    public static float standardCut(int l) { return 10 + 1.5f * l; }
    public static float millDamage(int l, int t) { return 1.3f * m(l, t); }
    /** Fatigue (percent of the meter) each blow takes off, at most once a second. */
    public static float stalwartRelief(int l) { return 0.3f + 0.07f * l; }
    public static float anchorDamage(int l, int t) { return 7 * m(l, t); }
    public static int moorTicks(int l) { return 60 + 4 * l; }

    /** A second body an effect needs: its entity id, split so a float carries it exactly (as {@code SkillWorldFx.holderId} reads it). */
    private static Vec3 idOf(Entity e, double z) {
        return new Vec3(e.getId() >>> 12, e.getId() & 0xFFF, z);
    }

    private static void taunt(ServerPlayer p, LivingEntity e) {
        if (e instanceof Mob mob && !p.isCreative()) mob.setTarget(p);
    }

    private static Vec3 mid(LivingEntity e) {
        return e.position().add(0, e.getBbHeight() * 0.55, 0);
    }

    // ================================================================ Thrown Gauntlet

    /** A challenged creature: who challenged it, and until when. Server thread only. */
    private record Challenge(ServerPlayer by, long until) {}

    private static final Map<LivingEntity, Challenge> CHALLENGED = new WeakHashMap<>();

    /**
     * A steel gauntlet thrown at the monster in the guardian's sights: it strikes, falls at its feet, and the monster is
     * challenged. It comes for the guardian, and its blows on anyone else land lighter.
     */
    static boolean thrownGauntlet(ServerPlayer p, Skill s, int l) {
        LivingEntity target = SkillActions.aim(p, GAUNTLET_RANGE, x -> canHit(p, x));
        if (target == null) return false;
        double dist = p.getEyePosition().distanceTo(mid(target));
        int d = Math.max(GAUNTLET_FLIGHT, RangerSkills.flight(dist, GAUNTLET_SPEED));
        int ticks = Statuses.tough(target) ? challengeTicks(l) / 2 : challengeTicks(l);
        fx(p, Kind.GAUNTLET, s.color(), idOf(target, ticks), (float) dist, d);
        sound(p, SoundEvents.TRIDENT_THROW.value(), 1f, 0.6f);
        float dmg = gauntletDamage(l, tier(p)) + stat(p, Stat.VIT, 0.1f);
        later(p, d, () -> {
            if (!target.isAlive() || !canHit(p, target)) return;
            hit(p, s, target, dmg);
            challenge(p, target, ticks);
            sound(target, SoundEvents.ANVIL_PLACE, 0.6f, 1.5f);
            sound(target, SoundEvents.ARMOR_EQUIP_IRON.value(), 1f, 0.7f);
        });
        return true;
    }

    /** {@code e} is challenged by {@code p} for {@code ticks}: it turns on them at once, and again every half second. */
    public static void challenge(ServerPlayer p, LivingEntity e, int ticks) {
        CHALLENGED.put(e, new Challenge(p, p.level().getGameTime() + ticks));
        taunt(p, e);
    }

    /** Who has challenged {@code e} now, or null. Public for the game tests. */
    public static ServerPlayer challenger(LivingEntity e) {
        Challenge c = CHALLENGED.get(e);
        return c != null && e.level().getGameTime() < c.until ? c.by : null;
    }

    // ================================================================ Iron Vow

    /** A guardian's vow to a hunter: the share of each blow on them the guardian takes, and until when. Server thread only. */
    private record Vow(ServerPlayer guardian, Player ally, long until, float share) {}

    /** Vows by the hunter they protect: one guardian a hunter, one hunter a guardian. */
    private static final Map<Player, Vow> VOWS = new WeakHashMap<>();
    /** A share of a blow is being handed over: the blow it becomes is not shared again (two guardians bound to each other). */
    private static boolean sharing;

    /** An iron chain binds the guardian to the hunter in their sights: a share of every blow on them falls on the guardian. */
    static boolean ironVow(ServerPlayer p, Skill s, int l) {
        LivingEntity aimed = SkillActions.aim(p, VOW_RANGE, x -> x instanceof Player && x != p && !x.isSpectator() && !PlayerDuels.rivals(p, x));
        if (!(aimed instanceof Player ally)) return false;
        vow(p, ally, l);
        return true;
    }

    /** {@code p} binds themselves to {@code ally} at skill level {@code l}, breaking any vow either had. Public for the game tests. */
    public static void vow(ServerPlayer p, Player ally, int l) {
        for (Vow v : new ArrayList<>(VOWS.values())) {
            // sworn again to the same hunter: the same chain, renewed
            if (v.guardian == p && v.ally == ally) VOWS.remove(ally);
            else if (v.guardian == p || v.ally == ally) breakVow(v);
        }
        VOWS.put(ally, new Vow(p, ally, p.level().getGameTime() + VOW_TICKS, vowShare(l) / 100f));
        fx(p, Kind.VOW, IRON_VOW.color(), idOf(ally, 0), 1, VOW_TICKS);
        sound(p, SoundEvents.CHAIN_PLACE, 1.2f, 0.6f);
        sound(ally, SoundEvents.ARMOR_EQUIP_CHAIN.value(), 1f, 0.8f);
        sound(p, SoundEvents.BEACON_POWER_SELECT, 0.5f, 0.6f);
    }

    /** The guardian who has sworn to take {@code ally}'s blows now, or null. Public for the game tests. */
    public static ServerPlayer sworn(Player ally) {
        Vow v = VOWS.get(ally);
        return v != null && ally.level().getGameTime() < v.until ? v.guardian : null;
    }

    /** The vow is broken before its time: its chain snaps. */
    private static void breakVow(Vow v) {
        VOWS.remove(v.ally);
        if (!v.guardian.isRemoved()) {
            // not a cast's look: it goes out whatever the guardian is doing
            SkillFx.play(v.guardian, Kind.VOW, IRON_VOW.color(), idOf(v.ally, 0), -1, 0, SkillElement.PHYSICAL);
            sound(v.guardian, SoundEvents.CHAIN_BREAK, 1f, 0.7f);
        }
    }

    /**
     * The bound hunter keeps less of a blow from someone; the guardian takes the rest, as a blow of the same kind from the
     * same attacker (their own armour and guards count).
     */
    private static void share(LivingIncomingDamageEvent event, Player ally) {
        Vow v = VOWS.get(ally);
        DamageSource source = event.getSource();
        Entity by = source.getEntity();
        ServerPlayer guardian = v == null ? null : v.guardian;
        if (guardian == null || by == null || by == guardian || by == ally || !guardian.isAlive() || ally.level().getGameTime() >= v.until) return;
        float amount = event.getAmount();
        float kept = BalanceHooks.keep(ally, 1 - v.share);
        if (kept >= 1) return;
        event.setAmount(amount * kept);
        float taken = amount * (1 - kept);
        // a plain creature's blow was sized for the hunter it fell on: the guardian's hooks would size it again for them
        if (BalanceHooks.sizedForVanilla(source)) taken /= (float) Balance.legacyScale(guardian);
        // it lands whatever just struck the guardian, and leaves their own hit cooldown as it was
        int invulnerable = guardian.invulnerableTime;
        float lastHurt = guardian.lastHurt;
        sharing = true;
        try {
            guardian.invulnerableTime = 0;
            guardian.hurt(source, taken);
        } finally {
            sharing = false;
            guardian.invulnerableTime = invulnerable;
            guardian.lastHurt = lastHurt;
        }
        SkillFx.play(guardian, Kind.VOW, IRON_VOW.color(), idOf(ally, 0), 0, 0, SkillElement.PHYSICAL);
        sound(guardian, SoundEvents.CHAIN_HIT, 1f, 0.7f);
    }

    // ================================================================ War Standard

    /** A standard planted: where, until when, what a hunter by it keeps of a blow, and when it was planted. Server thread only. */
    private record Standard(Level level, Vec3 at, long until, float keep, long planted) {}

    /** One standard a guardian: a new one takes the place of the old. */
    private static final Map<ServerPlayer, Standard> STANDARDS = new WeakHashMap<>();

    /**
     * The guardian's standard, driven into the ground just ahead of them: it throws back monsters close by, and while it stands
     * hunters round it take less from every blow and shake off a little fatigue every second.
     */
    static boolean warStandard(ServerPlayer p, Skill s, int l) {
        ServerLevel level = p.serverLevel();
        Vec3 at = ground(level, p.position().add(standardSide(p.getYRot())));
        int ticks = standardTicks(l);
        long now = level.getGameTime();
        STANDARDS.put(p, new Standard(level, at, now + STANDARD_DROP + ticks, 1 - standardCut(l) / 100f, now + STANDARD_DROP));
        fx(p, Kind.STANDARD, s.color(), at, (float) STANDARD_RADIUS, STANDARD_DROP + ticks);
        sound(p, SoundEvents.ENDER_DRAGON_FLAP, 0.5f, 1.6f);
        float dmg = plantDamage(l, tier(p)) + stat(p, Stat.VIT, 0.08f);
        later(p, STANDARD_DROP, () -> {
            for (LivingEntity e : foes(p, at, PLANT_RADIUS)) {
                hit(p, s, e, dmg);
                if (!Statuses.tough(e)) push(e, at, 0.75, 0.35);
            }
            sound(level, at, SoundEvents.ANVIL_LAND, 0.7f, 0.6f);
            sound(level, at, SoundEvents.RAID_HORN.value(), 0.35f, 1.4f);
        });
        return true;
    }

    /**
     * Where the standard is planted, from the guardian's feet: a little ahead and to their right, where they see it come
     * down without its cloth hanging in their eyes.
     */
    public static Vec3 standardSide(float yaw) {
        return Vec3.directionFromRotation(0, yaw + 25).scale(2.6);
    }

    /** What {@code ally} keeps of a blow standing by a standard: the strongest one they stand by, 1 for none. */
    private static float standing(Player ally) {
        float best = 1;
        long now = ally.level().getGameTime();
        for (Standard st : STANDARDS.values()) {
            if (st.level != ally.level() || now < st.planted || now >= st.until || !near(ally, st.at, STANDARD_RADIUS)) continue;
            best = Math.min(best, st.keep);
        }
        return best;
    }

    /** Whether {@code e} stands within {@code radius} of a spot on the ground (and not far above or below it). */
    private static boolean near(Entity e, Vec3 at, double radius) {
        double dx = e.getX() - at.x, dz = e.getZ() - at.z;
        return dx * dx + dz * dz <= radius * radius && Math.abs(e.getY() - at.y) <= 3;
    }

    /** Whether a hunter stands by a standard now. Public for the game tests. */
    public static boolean rallied(Player ally) {
        return !STANDARDS.isEmpty() && standing(ally) < 1;
    }

    // ================================================================ Millstones

    /**
     * Two millstones roll round the guardian on their edges: each monster they go over is struck and thrown back (bosses
     * and elites stand their ground), and what is shot or thrown at the guardian is ground to nothing on them.
     */
    static boolean millstones(ServerPlayer p, Skill s, int l) {
        float dmg = millDamage(l, tier(p)) + stat(p, Stat.VIT, 0.04f);
        float from = p.getYRot();
        fx(p, Kind.MILLSTONE, s.color(), p.position(), (float) MILL_RING, MILL_TICKS);
        sound(p, SoundEvents.GRINDSTONE_USE, 1f, 0.5f);
        sound(p, SoundEvents.ROOTED_DIRT_BREAK, 1f, 0.6f);
        Map<Integer, Long> struck = new HashMap<>();
        for (int t = 1; t <= MILL_TICKS; t++) {
            int tick = t;
            later(p, t, () -> grind(p, s, dmg, from, tick, struck));
        }
        return true;
    }

    /**
     * Where the middle of millstone {@code stone} (0 or 1) is, from the guardian's feet, {@code tick} ticks into its
     * rolling begun facing {@code from}: the two go round opposite each other, their edges on the ground.
     */
    public static Vec3 millstone(float from, float tick, int stone) {
        return Vec3.directionFromRotation(0, millYaw(from, tick) + 180 * stone).scale(MILL_RING).add(0, MILL_STONE, 0);
    }

    /** Which way the first millstone lies from the guardian, in degrees of yaw. */
    public static float millYaw(float from, float tick) {
        return from + 360f * tick / MILL_LAP;
    }

    private static void grind(ServerPlayer p, Skill s, float dmg, float from, int tick, Map<Integer, Long> struck) {
        ServerLevel level = p.serverLevel();
        long now = level.getGameTime();
        for (int i = 0; i < 2; i++) {
            Vec3 c = p.position().add(millstone(from, tick, i));
            for (LivingEntity e : foes(p, c, MILL_STONE + 0.4)) {
                Long next = struck.get(e.getId());
                if (next != null && next > now) continue;
                struck.put(e.getId(), now + MILL_GAP);
                if (Statuses.tough(e)) {
                    RangerPath.unmoved(e, () -> hit(p, s, e, dmg));
                } else {
                    hit(p, s, e, dmg);
                    push(e, p.position(), 0.6, 0.3);
                }
                sound(e, SoundEvents.STONE_BREAK, 0.9f, 0.6f);
            }
            // nothing shot at the guardian gets through them
            for (Projectile shot : level.getEntitiesOfClass(Projectile.class, new AABB(c, c).inflate(MILL_STONE + 0.5), x -> !(x.getOwner() instanceof Player))) {
                SkillParticles.send(level, net.minecraft.core.particles.ParticleTypes.CRIT, shot.getX(), shot.getY(), shot.getZ(), 5, 0.1, 0.1, 0.1, 0.2);
                sound(level, shot.position(), SoundEvents.GRINDSTONE_USE, 0.6f, 1.6f);
                shot.discard();
            }
        }
        if (tick % 8 == 0) sound(p, SoundEvents.GRINDSTONE_USE, 0.5f, 0.45f);
    }

    // ================================================================ Stalwart

    /** When each guardian may next be steadied by a blow. Server thread only. */
    private static final Map<Player, Long> STEADIED = new WeakHashMap<>();

    // ================================================================ Iron Anchor

    /** A creature moored to an anchor: where the anchor is, and until when. Server thread only. */
    private record Mooring(Level level, Vec3 at, long until) {}

    private static final Map<LivingEntity, Mooring> MOORED = new WeakHashMap<>();

    /**
     * A ship's anchor flung down at the feet of the monster in the guardian's sights: it comes down on everything round
     * it, and the monster is moored to it on its chain for a while (bosses and elites tear free sooner).
     */
    static boolean ironAnchor(ServerPlayer p, Skill s, int l) {
        LivingEntity target = SkillActions.aim(p, ANCHOR_RANGE, x -> canHit(p, x));
        if (target == null) return false;
        ServerLevel level = p.serverLevel();
        Vec3 back = new Vec3(p.getX() - target.getX(), 0, p.getZ() - target.getZ());
        double apart = back.length();
        Vec3 spot = apart < 1.0e-3 ? target.position() : target.position().add(back.scale(Math.min(ANCHOR_SHORT + target.getBbWidth() / 2, apart / 2) / apart));
        Vec3 at = ground(level, spot);
        int d = Math.max(ANCHOR_FLIGHT, RangerSkills.flight(p.getEyePosition().distanceTo(at), ANCHOR_SPEED));
        int moor = Statuses.tough(target) ? moorTicks(l) / 3 : moorTicks(l);
        fx(p, Kind.ANCHOR, s.color(), at, moor, d);
        sound(p, SoundEvents.TRIDENT_THROW.value(), 1f, 0.4f);
        sound(p, SoundEvents.CHAIN_PLACE, 1f, 0.5f);
        float dmg = anchorDamage(l, tier(p)) + stat(p, Stat.VIT, 0.18f);
        later(p, d, () -> {
            for (LivingEntity e : foes(p, at, ANCHOR_RADIUS)) {
                hit(p, s, e, dmg);
                e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 2));
            }
            sound(level, at, SoundEvents.ANVIL_LAND, 1.2f, 0.5f);
            sound(level, at, SoundEvents.GENERIC_EXPLODE.value(), 0.6f, 0.6f);
            sound(level, at, SoundEvents.GENERIC_SPLASH, 1f, 0.6f);
            if (!target.isAlive() || !canHit(p, target) || target.position().distanceTo(at) > MOOR_REACH * 2) return;
            moor(target, at, moor);
            SkillFx.play(target, Kind.ANCHOR, s.color(), at, -1, moor, SkillElement.WATER);
        });
        return true;
    }

    /** {@code e} is moored to an anchor at {@code at} for {@code ticks}. */
    private static void moor(LivingEntity e, Vec3 at, int ticks) {
        MOORED.put(e, new Mooring(e.level(), at, e.level().getGameTime() + ticks));
    }

    /** Whether a creature is moored now. Public for the game tests. */
    public static boolean moored(LivingEntity e) {
        return mooredTo(e) != null;
    }

    /** Where the anchor a creature is moored to stands, or null. Public for the game tests. */
    public static Vec3 mooredTo(LivingEntity e) {
        Mooring m = MOORED.get(e);
        return m != null && e.level().getGameTime() < m.until ? m.at : null;
    }

    /** A moored creature that strays past its chain's reach is hauled back towards the anchor; one far off has torn free. */
    private static void haul(LivingEntity e, Mooring m, long now) {
        Vec3 to = m.at.add(0, 0.5, 0).subtract(e.position());
        double flat = Math.sqrt(to.x * to.x + to.z * to.z);
        if (flat <= MOOR_REACH) return;
        double over = flat - MOOR_REACH;
        double pull = Math.min(0.8, 0.25 + over * 0.45);
        Vec3 v = e.getDeltaMovement();
        e.setDeltaMovement(to.x / flat * pull, Math.max(v.y, Math.min(0.25, to.y * 0.2)), to.z / flat * pull);
        e.hurtMarked = true;
        if (now % 10 == 0) e.level().playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.CHAIN_HIT, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 0.6f);
    }

    // ================================================================ hooks

    /**
     * Guards over a blow: a challenged creature's blows on anyone but its challenger land lighter, a hunter by a standard
     * keeps less of it, a bound hunter's guardian takes a share. And a blow steadies a stalwart guardian.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide || event.getAmount() <= 0) return;
        Entity by = event.getSource().getEntity();
        if (!CHALLENGED.isEmpty() && by instanceof LivingEntity attacker) {
            ServerPlayer challenger = challenger(attacker);
            if (challenger != null && challenger != victim) event.setAmount(event.getAmount() * BalanceHooks.keep(victim, CHALLENGE_KEEP));
        }
        if (!(victim instanceof Player hunter)) return;
        if (!STANDARDS.isEmpty()) {
            float keep = standing(hunter);
            if (keep < 1) event.setAmount(event.getAmount() * BalanceHooks.keep(hunter, keep));
        }
        if (!VOWS.isEmpty() && !sharing) share(event, hunter);
        if (hunter instanceof ServerPlayer p && by instanceof LivingEntity && !(by instanceof Player)) {
            int l = SkillAPI.level(p, STALWART);
            long now = p.level().getGameTime();
            Long next = STEADIED.get(p);
            if (l > 0 && (next == null || next <= now)) {
                STEADIED.put(p, now + 20);
                SystemAPI.addExhaustion(p, -stalwartRelief(l));
            }
        }
    }

    /** Challenges renewed and run out, vows kept or broken, standards easing fatigue, moored creatures hauled back. */
    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (!CHALLENGED.isEmpty()) {
            List<LivingEntity> done = new ArrayList<>();
            for (var entry : CHALLENGED.entrySet()) {
                LivingEntity e = entry.getKey();
                Challenge c = entry.getValue();
                long now = e.level().getGameTime();
                if (!e.isAlive() || now >= c.until || !c.by.isAlive() || c.by.hasDisconnected() || c.by.level() != e.level()) done.add(e);
                else if (now % 10 == 0) taunt(c.by, e);
            }
            done.forEach(CHALLENGED::remove);
        }
        if (!VOWS.isEmpty()) {
            for (Vow v : new ArrayList<>(VOWS.values())) {
                long now = v.ally.level().getGameTime();
                if (now >= v.until) {
                    VOWS.remove(v.ally);
                } else if (!v.ally.isAlive() || v.ally.isRemoved() || !v.guardian.isAlive() || v.guardian.hasDisconnected()
                        || v.ally.level() != v.guardian.level() || v.ally.distanceTo(v.guardian) > VOW_REACH) {
                    breakVow(v);
                }
            }
        }
        if (!STANDARDS.isEmpty()) {
            List<ServerPlayer> done = new ArrayList<>();
            for (var entry : STANDARDS.entrySet()) {
                Standard st = entry.getValue();
                long now = st.level.getGameTime();
                if (now >= st.until) {
                    done.add(entry.getKey());
                } else if (now > st.planted && (now - st.planted) % 20 == 0) {
                    for (Player ally : byStandard(entry.getKey(), st)) {
                        if (ally instanceof ServerPlayer sp) SystemAPI.addExhaustion(sp, -STANDARD_RELIEF);
                    }
                }
            }
            done.forEach(STANDARDS::remove);
        }
        if (!MOORED.isEmpty()) {
            List<LivingEntity> done = new ArrayList<>();
            for (var entry : MOORED.entrySet()) {
                LivingEntity e = entry.getKey();
                Mooring m = entry.getValue();
                long now = e.level().getGameTime();
                if (!e.isAlive() || now >= m.until || e.level() != m.level || e.position().distanceTo(m.at) > MOOR_REACH * 4) done.add(e);
                else haul(e, m, now);
            }
            done.forEach(MOORED::remove);
        }
    }

    /** The hunters by a standard, its guardian among them if they stand there (a stand-in player is in no level's lists). */
    private static List<Player> byStandard(ServerPlayer guardian, Standard st) {
        List<Player> out = new ArrayList<>(st.level.getEntitiesOfClass(Player.class, new AABB(st.at, st.at).inflate(STANDARD_RADIUS + 1, 4, STANDARD_RADIUS + 1)));
        if (!out.contains(guardian) && guardian.level() == st.level) out.add(guardian);
        out.removeIf(x -> !x.isAlive() || x.isSpectator() || !near(x, st.at, STANDARD_RADIUS) || PlayerDuels.rivals(guardian, x));
        return out;
    }

    // ================================================================ builders

    private static Skill active(String path, PlayerRank grade, int unlock, int color, float mana, int cooldown, int cooldownAtMax,
                                Skill.Action action, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.ACTIVE, PlayerClass.GUARDIAN, grade, unlock, false, color, mana, cooldown, cooldownAtMax, action, args));
    }

    private static Skill passive(String path, PlayerRank grade, int unlock, int color, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.PASSIVE, PlayerClass.GUARDIAN, grade, unlock, false, color, 0, 0, 0, null, args));
    }

    /** Touch the class so its skills are registered. */
    static void init() {}

    private GuardianSkills() {}
}
