package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ModAttributes;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.BalanceHooks;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.jetbrains.annotations.Nullable;

import static com.beyondsolo.skill.SkillActions.canHit;
import static com.beyondsolo.skill.SkillActions.f;
import static com.beyondsolo.skill.SubclassKit.*;

/**
 * The second set of skills every class shares: a volley of thrown knives, a grappling hook, a parry, a breather in
 * the middle of a fight, and two passives (a body hardened against burns, venom and bleeding; skills that come back
 * sooner). Same shape as the class paths: what each one is, then what it does.
 *
 * <p>The knives, the hook and the parry are a fighter's moves: they tire the body, they cost no mana. What they show is
 * the thing itself: knives that turn over in the air, a chain with a hook bitten into the wall, a blade's edge catching
 * the blow.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class SharedSkills {
    /** Parry: the guard is up; the first blow in its window is turned aside. */
    public static final String BUFF_PARRY = "parry";

    public static final Skill KNIFE_VOLLEY = active("knife_volley", PlayerRank.E, 2, 0xC9D6E6, 8, 120, 60,
            SharedSkills::knifeVolley, (l, t) -> a(f(knifeDamage(l, t)))).martial(true);
    public static final Skill GRAPPLING_HOOK = active("grappling_hook", PlayerRank.D, 7, 0xB8C2CE, 10, 160, 80,
            SharedSkills::grapplingHook, (l, t) -> a(f(hookReach(l)), f(hookDamage(l, t)))).martial(true);
    public static final Skill PARRY = active("parry", PlayerRank.C, 10, 0xFFE2A8, 6, 160, 100,
            SharedSkills::parry, (l, t) -> a(f(parryWindow(l) / 20f), f(parryDamage(l, t)))).martial(true);
    public static final Skill TEMPERED_BODY = passive("tempered_body", PlayerRank.D, 14, 0xE08A5A,
            (l, t) -> a(f(2.5f * l)));
    public static final Skill RESPITE = active("respite", PlayerRank.C, 18, 0x8FE0C8, 5, 1000, 700,
            SharedSkills::respite, (l, t) -> a(f(respiteRelief(l)), f(respiteMana(l)))).martial(true);
    public static final Skill PRACTICED_HANDS = passive("practiced_hands", PlayerRank.B, 25, 0x9FD0FF,
            (l, t) -> a(f(1.5f * l)));

    static {
        KNIFE_VOLLEY.element(SkillElement.PHYSICAL);
        GRAPPLING_HOOK.element(SkillElement.PHYSICAL);
        PARRY.element(SkillElement.PHYSICAL);
        TEMPERED_BODY.element(SkillElement.FIRE);
        RESPITE.element(SkillElement.WATER);
        PRACTICED_HANDS.element(SkillElement.AIR);

        bonus(TEMPERED_BODY, ModAttributes.FIRE_RESISTANCE, 0.025f, ADD, "burn");
        bonus(TEMPERED_BODY, ModAttributes.POISON_RESISTANCE, 0.025f, ADD, "venom");
        bonus(TEMPERED_BODY, ModAttributes.BLOOD_RESISTANCE, 0.025f, ADD, "blood");
        bonus(TEMPERED_BODY, ModAttributes.CRIMSON_RESISTANCE, 0.025f, ADD, "crimson");
        bonus(PRACTICED_HANDS, ModAttributes.SKILL_HASTE, 0.015f, ADD, "haste");
    }

    // ================================================================ numbers

    static final double KNIFE_RANGE = 18;
    /** How fast the hook hauls its thrower, in blocks a tick. */
    static final double HAUL_SPEED = 1.5;

    public static float knifeDamage(int l, int t) { return 2.2f * m(l, t); }
    public static float hookReach(int l) { return 16 + l; }
    public static float hookDamage(int l, int t) { return 3 * m(l, t); }
    /** Ticks the guard is up. */
    public static int parryWindow(int l) { return 12 + l / 3; }
    public static float parryDamage(int l, int t) { return 4.5f * m(l, t); }
    /** Fatigue (percent) a breather takes off. */
    public static float respiteRelief(int l) { return 15 + 2 * l; }
    /** Mana it gives back, in percent of the most mana. */
    public static float respiteMana(int l) { return 8 + l; }

    // ================================================================ Knife Volley

    /** Three knives at the creature in your sights, one after another; the last pins it. */
    static boolean knifeVolley(ServerPlayer p, Skill s, int l) {
        LivingEntity target = SkillActions.aim(p, KNIFE_RANGE, x -> canHit(p, x));
        if (target == null) return false;
        float dmg = knifeDamage(l, tier(p)) + stat(p, Stat.AGI, 0.06f);
        // the first leaves the hand with the cast, so the body throws with it
        throwKnife(p, s, target, dmg, 0);
        later(p, 4, () -> throwKnife(p, s, target, dmg, 1));
        later(p, 8, () -> throwKnife(p, s, target, dmg, 2));
        return true;
    }

    private static void throwKnife(ServerPlayer p, Skill s, LivingEntity target, float dmg, int n) {
        if (!target.isAlive() || target.distanceTo(p) > KNIFE_RANGE + 4) return;
        Vec3 hand = p.getEyePosition().add(0, -0.3, 0);
        Vec3 at = target.position().add(0, target.getBbHeight() * 0.6, 0);
        int flight = Mth.clamp((int) Math.ceil(hand.distanceTo(at) / 2.4), 1, 8);
        fx(p, Kind.KNIFE, s.color(), at, 1, flight);
        sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 0.45f, 1.7f + 0.1f * n);
        later(p, flight, () -> {
            if (!target.isAlive()) return;
            hit(p, s, target, dmg);
            sound(target, SoundEvents.TRIDENT_HIT, 0.6f, 1.5f + 0.1f * n);
            // the last one pins it where it stands for a moment
            if (n == 2) target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 2));
        });
    }

    // ================================================================ Grappling Hook

    /**
     * Throws a hook on a chain at what you look at and hauls you to it: up a wall, across a gap, onto a ledge. Hooked
     * into a creature, it hauls you to that and you land a blow as you arrive.
     */
    static boolean grapplingHook(ServerPlayer p, Skill s, int l) {
        if (p.isPassenger() || p.isFallFlying() || p.getAbilities().flying) return false;
        double reach = hookReach(l);
        Vec3 eye = p.getEyePosition();
        LivingEntity target = SkillActions.aim(p, reach, x -> canHit(p, x));
        Vec3 point;
        if (target != null) {
            point = target.position().add(0, target.getBbHeight() * 0.5, 0);
        } else {
            var hit = p.level().clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(reach)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            if (hit.getType() == HitResult.Type.MISS) return false;
            point = hit.getLocation();
        }
        double dist = point.distanceTo(eye);
        if (dist < 3) return false;
        // the hook flies for a few ticks, then the chain goes taut and hauls
        int fly = Mth.clamp((int) Math.ceil(dist / 8), 2, 4);
        int haul = (int) Math.ceil(dist / HAUL_SPEED) + 6;
        fx(p, Kind.GRAPPLE, s.color(), point, 0.45f, fly + haul + 2);
        sound(p, SoundEvents.TRIDENT_THROW.value(), 0.7f, 1.3f);
        later(p, fly, () -> sound(p.serverLevel(), point, SoundEvents.CHAIN_PLACE, 1f, 0.8f));
        float dmg = hookDamage(l, tier(p)) + stat(p, Stat.AGI, 0.08f);
        later(p, fly, () -> reel(p, s, point, target, dmg, 0, haul, new double[]{Double.MAX_VALUE}));
        return true;
    }

    private static void reel(ServerPlayer p, Skill s, Vec3 point, @Nullable LivingEntity target, float dmg, int tick, int max, double[] last) {
        if (target != null && !target.isAlive()) target = null;
        Vec3 to = target != null ? target.position().add(0, target.getBbHeight() * 0.5, 0) : point;
        // where the body will be once the pull already on its way has moved it: the position the client last sent is
        // a tick behind, and without this the hunter flies a whole pull past the stop
        Vec3 d = to.subtract(p.position().add(0, p.getBbHeight() * 0.5, 0).add(p.getDeltaMovement()));
        double dist = d.length();
        double stop = target != null ? target.getBbWidth() / 2 + 1.4 : 1.5;
        // a wall or a ledge in the way: it gets no closer
        boolean stuck = tick > 4 && last[0] - dist < 0.1;
        if (dist < stop || stuck || tick >= max || p.isPassenger()) {
            arrive(p, s, point, d, target, dmg);
            return;
        }
        last[0] = dist;
        // the last pull ends at the stop, not past it (in a big creature's face the eyes would end up inside its body)
        Vec3 v = d.normalize().scale(Math.min(HAUL_SPEED, Math.max(0.3, dist - stop + 0.3)));
        move(p, new Vec3(v.x, v.y + 0.05, v.z));
        if (tick % 4 == 0) sound(p, SoundEvents.CHAIN_STEP, 0.5f, 1.4f);
        LivingEntity t = target;
        later(p, 1, () -> reel(p, s, point, t, dmg, tick + 1, max, last));
    }

    private static void arrive(ServerPlayer p, Skill s, Vec3 point, Vec3 travel, @Nullable LivingEntity target, float dmg) {
        Vec3 v = p.getDeltaMovement();
        if (target != null) {
            // land the blow and stop in front of it
            move(p, new Vec3(v.x * 0.15, Math.max(0.1, v.y * 0.2), v.z * 0.15));
            hit(p, s, target, dmg);
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 1));
            sound(target, SoundEvents.PLAYER_ATTACK_STRONG, 1f, 0.9f);
            fxAt(p.serverLevel(), Kind.SHARDS, s.color(), target.position().add(0, target.getBbHeight() * 0.6, 0), 0.8f, 1);
        } else {
            // at a wall whose top is in reach: up and over the lip, the way a climber goes over; else a last pull up
            Vec3 flat = new Vec3(travel.x, 0, travel.z);
            double top = flat.lengthSqr() < 1e-4 ? Double.NaN : climb(p, point, flat.normalize());
            if (!Double.isNaN(top)) mantle(p, flat.normalize(), top);
            else move(p, new Vec3(v.x * 0.25, travel.y > -0.5 ? 0.5 : Math.max(0.1, v.y * 0.2), v.z * 0.25));
        }
        p.fallDistance = 0;
        sound(p, SoundEvents.CHAIN_BREAK, 0.6f, 1.2f);
        // the hook lets go and is reeled back in
        SkillFx.aside(() -> fx(p, Kind.GRAPPLE, s.color(), p.position(), 0, 0));
    }

    /**
     * The height to stand at on top of the wall the hook bit, when that top is at most two blocks above the bite and has
     * room to stand; NaN when it has not.
     */
    public static double climb(ServerPlayer p, Vec3 point, Vec3 into) {
        // only from the bite itself, never from wherever the chain got stuck on the way (measured, like the haul, from
        // where the last pull is taking the body)
        if (p.position().add(p.getDeltaMovement()).add(0, p.getBbHeight() * 0.5, 0).distanceTo(point) > 2.5) return Double.NaN;
        Level level = p.level();
        BlockPos bite = BlockPos.containing(point.add(into.scale(0.3)));
        for (int up = 0; up <= 2; up++) {
            BlockPos at = bite.above(up);
            if (solid(level, at)) continue;
            if (!solid(level, at.below()) || solid(level, at.above())) return Double.NaN;
            return at.getY();
        }
        return Double.NaN;
    }

    /**
     * Springs the body up the wall and over its lip onto {@code top}. The wall takes the push toward it away every tick
     * the body still rubs against it, so the push is given again each tick, with the rise the body has by then (the
     * game's own gravity and drag), until it stands up there or starts to fall back.
     */
    private static void mantle(ServerPlayer p, Vec3 into, double top) {
        double vy = springFor(Math.max(0.3, top + 0.3 - (p.getY() + p.getDeltaMovement().y)));
        // once the feet are up at the lip, one gentle push carries the body just over the edge, not across the top
        int[] over = {0};
        for (int t = 0; t < 16 && vy > -0.4; t++) {
            Vec3 v = into.scale(0.3).add(0, vy, 0);
            if (t == 0) {
                move(p, v);
            } else {
                later(p, t, () -> {
                    if (!p.isAlive()) return;
                    boolean up = p.getY() > top - 0.05;
                    if (up && (p.onGround() || ++over[0] > 1)) return;
                    move(p, up ? new Vec3(into.x * 0.12, v.y, into.z * 0.12) : v);
                });
            }
            vy = (vy - 0.08) * 0.98;
        }
    }

    private static boolean solid(Level level, BlockPos pos) {
        return !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    /** The upward speed a body needs to rise {@code height} blocks under the game's gravity and drag. */
    public static double springFor(double height) {
        for (double v = 0.3; v < 1.5; v += 0.02) {
            double y = 0, vy = v;
            for (int t = 0; t < 40 && vy > 0; t++) {
                y += vy;
                vy = (vy - 0.08) * 0.98;
            }
            if (y >= height) return v;
        }
        return 1.5;
    }

    // ================================================================ Parry

    /** Raises the guard for a moment: the first blow in it is turned aside and the attacker reels. */
    static boolean parry(ServerPlayer p, Skill s, int l) {
        int window = parryWindow(l);
        SkillAPI.setBuff(p, BUFF_PARRY, window);
        fx(p, Kind.PARRY, s.color(), p.position(), 1, window);
        sound(p, SoundEvents.ARMOR_EQUIP_IRON.value(), 0.9f, 1.4f);
        return true;
    }

    /**
     * The blow that meets a raised guard: the parrier takes only what the guard floor lets through ({@link BalanceHooks#keep}),
     * the attacker reels (a boss or an elite only for a moment) and takes a cut back; an arrow or a spell is knocked aside.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onIncoming(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || p.level().isClientSide || !SkillAPI.hasBuff(p, BUFF_PARRY)) return;
        DamageSource source = event.getSource();
        Entity direct = source.getDirectEntity();
        if (direct == null || direct == p || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || event.getAmount() <= 0) return;
        SkillAPI.clearBuff(p, BUFF_PARRY);
        event.setAmount(event.getAmount() * BalanceHooks.keep(p, 0f));
        int l = Math.max(1, SkillAPI.level(p, PARRY));
        Vec3 clash = p.getEyePosition().lerp(direct.position().add(0, direct.getBbHeight() * 0.6, 0), 0.4);
        SkillFx.aside(() -> fx(p, Kind.PARRY, PARRY.color(), clash, 1, 0));
        sound(p, SoundEvents.SHIELD_BLOCK, 1f, 1.3f);
        sound(p, SoundEvents.ANVIL_PLACE, 0.35f, 2f);
        if (source.getEntity() instanceof LivingEntity attacker && direct == attacker && attacker.isAlive() && attacker.distanceTo(p) < 6) {
            // the riposte comes on the next tick, out of the blow's own working-out
            float dmg = parryDamage(l, tier(p)) + stat(p, Stat.STR, 0.1f) + stat(p, Stat.AGI, 0.05f);
            later(p, 1, () -> {
                if (!attacker.isAlive() || !canHit(p, attacker)) return;
                SkillCombat.stun(attacker, Statuses.tough(attacker) ? 10 : 30);
                hit(p, PARRY, attacker, dmg);
                SkillFx.aside(() -> fx(p, Kind.SLASH, PARRY.color(), p.position(), 2.6f, 1));
                sound(p, SoundEvents.PLAYER_ATTACK_CRIT, 1f, 1.1f);
            });
        } else if (direct instanceof net.minecraft.world.entity.projectile.Projectile shot) {
            // a shot knocked aside: it drops, spent
            shot.setDeltaMovement(shot.getDeltaMovement().scale(-0.15).add(0, 0.2, 0));
        }
    }

    // ================================================================ Respite

    /** A breath in the thick of it: fatigue falls away, some mana comes back and the body mends a little for 4 s. */
    static boolean respite(ServerPlayer p, Skill s, int l) {
        SystemData d = SystemAPI.get(p);
        boolean tired = d.exhaustion() >= 1, drained = d.mana() < d.maxMana() * 0.99f, hurt = p.getHealth() < p.getMaxHealth();
        if (!tired && !drained && !hurt) return false;
        SystemAPI.addExhaustion(p, -respiteRelief(l));
        SystemAPI.restoreMana(p, d.maxMana() * respiteMana(l) / 100f);
        repeat(p, 80, 20, () -> Balance.regen(p, p.getMaxHealth() * Balance.REGEN_CAP));
        fx(p, Kind.AURA, s.color(), p.position(), 1, 80);
        sound(p, SoundEvents.AMETHYST_BLOCK_CHIME, 1f, 0.7f);
        sound(p, SoundEvents.BREEZE_IDLE_GROUND, 0.4f, 1.4f);
        return true;
    }

    // ================================================================ builders

    private static Skill active(String path, PlayerRank grade, int unlock, int color, float mana, int cooldown, int cooldownAtMax,
                                Skill.Action action, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.ACTIVE, null, grade, unlock, false, color, mana, cooldown, cooldownAtMax, action, args));
    }

    private static Skill passive(String path, PlayerRank grade, int unlock, int color, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.PASSIVE, null, grade, unlock, false, color, 0, 0, 0, null, args));
    }

    /** Touch the class so its skills are registered. */
    static void init() {}

    private SharedSkills() {}
}
