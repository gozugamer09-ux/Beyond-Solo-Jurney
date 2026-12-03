package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.ModEffects;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;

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
 * The warrior's second set of skills, before and after the job change: an axe thrown out and caught again, a blow that
 * breaks armour open, a dive from the sky, a shout that throws off what holds the body, an executioner's blade, and a
 * passive that carries a killing blow on into the next foe. Same shape as {@link SharedSkills}.
 *
 * <p>No circles: what is seen is the axe turning in the air, armour bursting into shards, the ground caving in.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class WarriorSkills {
    /** Break Free: stuns, heavy slows and the cold slide off for a moment. */
    public static final String BUFF_UNBOUND = "unbound";

    public static final Skill RETURNING_AXE = active("returning_axe", PlayerRank.E, 5, 0xD8C8A8, 10, 140, 80,
            WarriorSkills::returningAxe, (l, t) -> a(f(axeRange(l)), f(axeDamage(l, t))));
    public static final Skill SUNDERING_BLOW = active("sundering_blow", PlayerRank.D, 9, 0xC8A070, 12, 120, 70,
            WarriorSkills::sunderingBlow, (l, t) -> a(f(sunderDamage(l, t)), f(sunderStack(l)), f(WarriorSkills.MAX_SUNDER * sunderStack(l))));
    public static final Skill PLUNGE = active("plunge", PlayerRank.C, 12, 0xFF9A4A, 14, 220, 130,
            WarriorSkills::plunge, (l, t) -> a(f(plungeDamage(l, t)), f(1 + WarriorSkills.PLUNGE_HEIGHT / WarriorSkills.PLUNGE_PER)));
    public static final Skill BREAK_FREE = active("break_free", PlayerRank.C, 18, 0xFF6A3A, 12, 500, 300,
            WarriorSkills::breakFree, (l, t) -> a(f(unboundTicks(l) / 20f)));
    public static final Skill OVERKILL = passive("overkill", PlayerRank.C, 22, 0xE04A3A,
            (l, t) -> a(f(overkillShare(l))));
    public static final Skill GUILLOTINE = active("guillotine", PlayerRank.B, 24, 0xB8C4D8, 22, 400, 260,
            WarriorSkills::guillotine, (l, t) -> a(f(guillotineDamage(l, t))));

    static {
        RETURNING_AXE.element(SkillElement.AIR);
        SUNDERING_BLOW.element(SkillElement.PHYSICAL);
        PLUNGE.element(SkillElement.EARTH);
        BREAK_FREE.element(SkillElement.FIRE);
        OVERKILL.element(SkillElement.PHYSICAL);
        GUILLOTINE.element(SkillElement.PHYSICAL);
    }

    // ================================================================ numbers

    /** How fast the axe flies, in blocks a tick. */
    static final double AXE_SPEED = 1.1;
    public static final int MAX_SUNDER = 3;
    /** Plunge: the fall that counts, at most, and how many blocks of it add the blow's whole strength again. */
    static final float PLUNGE_HEIGHT = 24, PLUNGE_PER = 8;
    /** Ticks the executioner's blade takes to fall. */
    public static final int BLADE_DROP = 8;

    public static float axeRange(int l) { return 12 + 0.4f * (l - 1); }
    public static float axeDamage(int l, int t) { return 4 * m(l, t); }
    public static float sunderDamage(int l, int t) { return 7 * m(l, t); }
    /** Percent more damage a sundered creature takes, per crack. */
    public static float sunderStack(int l) { return 5 + 0.5f * l; }
    public static float plungeDamage(int l, int t) { return 5 * m(l, t); }
    public static int unboundTicks(int l) { return 40 + 4 * l; }
    /** Percent of a killing blow's leftover the next foe takes. */
    public static float overkillShare(int l) { return 30 + 4 * l; }
    public static float guillotineDamage(int l, int t) { return 9 * m(l, t); }

    // ================================================================ Returning Axe

    /** An axe thrown flat out ahead, spinning, and back to the hand: it cuts everything it passes, both ways. */
    static boolean returningAxe(ServerPlayer p, Skill s, int l) {
        Vec3 dir = facing(p);
        Vec3 from = p.position().add(0, 1.1, 0);
        Vec3 end = from.add(dir.scale(axeRange(l)));
        var wall = p.level().clip(new ClipContext(from, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (wall.getType() != HitResult.Type.MISS) end = wall.getLocation().subtract(dir.scale(0.5));
        int out = Math.max(3, (int) Math.ceil(from.distanceTo(end) / AXE_SPEED));
        float dmg = axeDamage(l, tier(p)) + stat(p, Stat.STR, 0.12f);
        fx(p, Kind.AXE, s.color(), end, 1, out);
        sound(p, SoundEvents.TRIDENT_THROW.value(), 0.9f, 0.7f);
        Set<Integer> outward = new HashSet<>(), back = new HashSet<>();
        Vec3 far = end;
        for (int t = 1; t <= out; t++) {
            double k = t / (double) out;
            later(p, t, () -> cut(p, s, from.lerp(far, k), dir, dmg, outward));
        }
        for (int t = 1; t <= out; t++) {
            double k = t / (double) out;
            boolean last = t == out;
            later(p, out + t, () -> {
                Vec3 hand = p.position().add(0, 1.1, 0);
                cut(p, s, far.lerp(hand, k), hand.subtract(far).normalize(), dmg * 0.7f, back);
                if (last) sound(p, SoundEvents.ARMOR_EQUIP_CHAIN.value(), 1f, 0.8f);
            });
        }
        return true;
    }

    private static void cut(ServerPlayer p, Skill s, Vec3 at, Vec3 dir, float dmg, Set<Integer> struck) {
        for (LivingEntity e : p.level().getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(1.3), x -> canHit(p, x))) {
            if (!struck.add(e.getId())) continue;
            hit(p, s, e, dmg);
            e.knockback(0.3, -dir.x, -dir.z);
            sound(e, SoundEvents.PLAYER_ATTACK_SWEEP, 0.8f, 1.3f);
        }
        if (p.tickCount % 3 == 0) sound(p.serverLevel(), at, SoundEvents.PLAYER_ATTACK_NODAMAGE, 0.5f, 1.6f);
    }

    // ================================================================ Sundering Blow

    /** Sundered creature -> {end game time, cracks, the skill level that cracked it}. Server thread only. */
    static final Map<LivingEntity, long[]> SUNDERED = new WeakHashMap<>();

    /** An overhead blow that cracks armour open: each crack makes it take more from every blow, up to three. */
    static boolean sunderingBlow(ServerPlayer p, Skill s, int l) {
        List<LivingEntity> struck = cone(p, 3.8, 0.5);
        if (struck.isEmpty()) return false;
        Vec3 dir = facing(p);
        fx(p, Kind.CRACK, s.color(), ground(p.serverLevel(), p.position().add(dir.scale(2.2))), 2.2f, 0);
        float dmg = sunderDamage(l, tier(p)) + stat(p, Stat.STR, 0.18f);
        long now = p.level().getGameTime();
        for (LivingEntity e : struck) {
            long[] was = SUNDERED.get(e);
            int cracks = was != null && was[0] > now ? (int) Math.min(MAX_SUNDER, was[1] + 1) : 1;
            SUNDERED.put(e, new long[]{now + 160, cracks, l});
            hit(p, s, e, dmg);
            // the armour bursts: steel shards off it, more for each crack
            fxAt(p.serverLevel(), Kind.SHARDS, s.color(), e.position().add(0, e.getBbHeight() * 0.6, 0), 0.6f + 0.25f * cracks, 1);
        }
        sound(p, SoundEvents.ANVIL_LAND, 0.6f, 0.7f);
        sound(p, SoundEvents.ZOMBIE_ATTACK_IRON_DOOR, 0.7f, 0.8f);
        return true;
    }

    /** Percent more damage {@code e} takes from its cracks, 0 if it has none. */
    static float sundered(LivingEntity e, long now) {
        if (SUNDERED.isEmpty()) return 0;
        long[] s = SUNDERED.get(e);
        if (s == null) return 0;
        if (s[0] <= now) {
            SUNDERED.remove(e);
            return 0;
        }
        return s[1] * sunderStack((int) s[2]);
    }

    // ================================================================ Plunge

    /**
     * Drives down out of the air onto the ground below, harder the further it falls: from the ground the warrior springs
     * up first. Nothing of the fall hurts the one who plunges.
     */
    static boolean plunge(ServerPlayer p, Skill s, int l) {
        if (p.isPassenger() || p.isFallFlying() || p.getAbilities().flying || p.isInWater()) return false;
        if (p.onGround()) {
            Vec3 dir = facing(p);
            move(p, new Vec3(dir.x * 0.25, 1.05, dir.z * 0.25));
            fx(p, Kind.UPDRAFT, s.color(), p.position(), 0.7f, 8);
            sound(p, SoundEvents.WIND_CHARGE_BURST.value(), 0.7f, 0.8f);
            later(p, 9, () -> dive(p, s, l));
        } else {
            dive(p, s, l);
        }
        return true;
    }

    private static void dive(ServerPlayer p, Skill s, int l) {
        double top = p.getY();
        move(p, new Vec3(p.getDeltaMovement().x * 0.3, -2.4, p.getDeltaMovement().z * 0.3));
        fx(p, Kind.PLUNGE, s.color(), p.position(), 1, 40);
        sound(p, SoundEvents.BREEZE_JUMP, 0.8f, 0.5f);
        falling(p, s, l, top, 0);
    }

    private static void falling(ServerPlayer p, Skill s, int l, double top, int ticks) {
        later(p, 1, () -> {
            p.fallDistance = 0;
            if ((ticks > 0 && p.onGround()) || p.isInWater() || ticks > 60) {
                land(p, s, l, (float) Math.max(0, top - p.getY()));
                return;
            }
            if (p.getDeltaMovement().y > -2.4) move(p, new Vec3(p.getDeltaMovement().x, -2.4, p.getDeltaMovement().z));
            falling(p, s, l, top, ticks + 1);
        });
    }

    private static void land(ServerPlayer p, Skill s, int l, float fell) {
        float h = Math.min(PLUNGE_HEIGHT, fell);
        float radius = 2.5f + Math.min(h / 6f, 2.5f);
        float dmg = (plungeDamage(l, tier(p)) + stat(p, Stat.STR, 0.12f)) * (1 + h / PLUNGE_PER);
        Vec3 at = p.position();
        for (LivingEntity e : foes(p, at, radius)) {
            hit(p, s, e, dmg * (1f - 0.3f * (float) (e.distanceTo(p) / radius)));
            push(e, at, 0.4, 0.45 + h * 0.015);
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 2));
        }
        p.fallDistance = 0;
        SkillFx.aside(() -> fx(p, Kind.PLUNGE, s.color(), at, 0, 0));
        fx(p, Kind.SLAM, s.color(), at, radius, 0);
        sound(p, SoundEvents.GENERIC_EXPLODE.value(), 0.6f + h * 0.02f, 0.9f - h * 0.01f);
        sound(p, SoundEvents.ANVIL_LAND, 0.5f, 0.5f);
    }

    // ================================================================ Break Free

    /**
     * A roar that throws off what holds the body: stuns, heavy slows, freezing and frostbite fall away, and for a moment
     * none of them takes hold again. Foes close by are thrown back.
     */
    static boolean breakFree(ServerPlayer p, Skill s, int l) {
        for (MobEffectInstance e : new ArrayList<>(p.getActiveEffects())) {
            if (hindrance(e)) p.removeEffect(e.getEffect());
        }
        SkillAPI.setBuff(p, BUFF_UNBOUND, unboundTicks(l));
        for (LivingEntity e : foes(p, p.position(), 3.2)) push(e, p.position(), 0.8, 0.3);
        fx(p, Kind.BREAK, s.color(), p.position(), 1, 0);
        sound(p, SoundEvents.RAVAGER_ROAR, 0.6f, 1.5f);
        sound(p, SoundEvents.CHAIN_BREAK, 1f, 0.7f);
        return true;
    }

    /**
     * What Break Free throws off: the combat's holds, never what the world, a penalty or a skill's own price puts on a
     * body (those slow by a step or two, and use blindness and levitation as scenes).
     */
    static boolean hindrance(MobEffectInstance i) {
        Holder<MobEffect> e = i.getEffect();
        if (e.is(MobEffects.MOVEMENT_SLOWDOWN)) return i.getAmplifier() >= 2;
        if (e.is(MobEffects.WEAKNESS)) return i.getAmplifier() >= 1;
        return e.is(ModEffects.FROZEN) || e.is(ModEffects.FROSTBITE) || e.is(MobEffects.CONFUSION);
    }

    @SubscribeEvent
    static void onEffect(MobEffectEvent.Applicable event) {
        if (event.getEntity() instanceof ServerPlayer p && hindrance(event.getEffectInstance()) && SkillAPI.hasBuff(p, BUFF_UNBOUND)) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    // ================================================================ Guillotine

    /** An executioner's blade falls on the foe in front: the less health it has left, the harder (bosses half as much). */
    static boolean guillotine(ServerPlayer p, Skill s, int l) {
        LivingEntity target = SkillActions.aim(p, 6, x -> canHit(p, x));
        if (target == null) target = cone(p, 3.5, 0.6).stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(p))).orElse(null);
        if (target == null) return false;
        LivingEntity victim = target;
        // a headsman's frame stands up round it, tall enough for whatever it is
        fx(p, Kind.GUILLOTINE, s.color(), victim.position(), Mth.clamp(victim.getBbHeight() + 1.6f, 3f, 8f), BLADE_DROP);
        sound(p, SoundEvents.ARMOR_EQUIP_IRON.value(), 1f, 0.6f);
        float base = guillotineDamage(l, tier(p)) + stat(p, Stat.STR, 0.22f);
        later(p, BLADE_DROP, () -> {
            if (!victim.isAlive() || !canHit(p, victim)) return;
            float missing = 1 - Mth.clamp(victim.getHealth() / victim.getMaxHealth(), 0, 1);
            hit(p, s, victim, base * (1 + (Statuses.tough(victim) ? 1 : 2) * missing));
            fxAt(p.serverLevel(), Kind.SHARDS, s.color(), victim.position().add(0, victim.getBbHeight() * 0.5, 0), 1.2f, 1);
            sound(victim, SoundEvents.ANVIL_LAND, 0.7f, 0.6f);
            if (!victim.isAlive() || victim.isDeadOrDying()) {
                // a head taken: the blade is ready again in half the time
                SkillData data = SkillAPI.get(p);
                long now = p.level().getGameTime();
                long left = data.cooldownLeft(s.path(), now);
                if (left > 0) {
                    data.startCooldown(s.path(), now, (int) (left / 2));
                    SkillAPI.sync(p);
                }
            }
        });
        return true;
    }

    // ================================================================ hooks

    /** Sundered creatures take more from every blow. */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void onIncoming(LivingIncomingDamageEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level().isClientSide) return;
        float more = sundered(e, e.level().getGameTime());
        if (more > 0) event.setAmount(event.getAmount() * (1 + more / 100f));
    }

    /** Overkill is carrying a blow on: what it carries carries nothing further. */
    private static boolean carrying;

    /**
     * Overkill: a blow that kills with damage to spare carries a share of the spare into the nearest foe (at most the
     * fallen creature's own health, so a giant blow on a rat does not fell a boss behind it).
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onDamage(LivingDamageEvent.Pre event) {
        LivingEntity victim = event.getEntity();
        if (carrying || victim.level().isClientSide || !(event.getSource().getEntity() instanceof ServerPlayer p) || victim == p) return;
        int l = SkillAPI.level(p, OVERKILL);
        float spare = event.getNewDamage() - victim.getHealth();
        if (l <= 0 || spare <= 0) return;
        float carried = Math.min(spare, victim.getMaxHealth()) * overkillShare(l) / 100f;
        Vec3 from = victim.position();
        later(p, 1, () -> {
            if (victim.isAlive() && !victim.isDeadOrDying()) return;
            LivingEntity next = null;
            double best = 25;
            for (LivingEntity e : foes(p, from, 5)) {
                if (e == victim) continue;
                double d = e.distanceToSqr(from);
                if (d < best) {
                    best = d;
                    next = e;
                }
            }
            if (next == null) return;
            carrying = true;
            try {
                next.invulnerableTime = 0;
                next.hurt(p.damageSources().playerAttack(p), carried);
            } finally {
                carrying = false;
            }
            LivingEntity struck = next;
            SkillFx.aside(() -> fxAt(p.serverLevel(), Kind.SHARDS, OVERKILL.color(), struck.position().add(0, struck.getBbHeight() * 0.6, 0), 0.7f, 1));
            sound(next, SoundEvents.PLAYER_ATTACK_CRIT, 0.8f, 0.8f);
        });
    }

    // ================================================================ builders

    private static Skill active(String path, PlayerRank grade, int unlock, int color, float mana, int cooldown, int cooldownAtMax,
                                Skill.Action action, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.ACTIVE, PlayerClass.WARRIOR, grade, unlock, false, color, mana, cooldown, cooldownAtMax, action, args));
    }

    private static Skill passive(String path, PlayerRank grade, int unlock, int color, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.PASSIVE, PlayerClass.WARRIOR, grade, unlock, false, color, 0, 0, 0, null, args));
    }

    /** Touch the class so its skills are registered. */
    static void init() {}

    private WarriorSkills() {}
}
