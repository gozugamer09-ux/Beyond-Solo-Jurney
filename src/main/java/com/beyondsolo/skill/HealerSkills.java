package com.beyondsolo.skill;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.combat.Buildups;
import com.beyondsolo.combat.Statuses;
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.network.SkillFxPayload.Kind;
import com.beyondsolo.party.Parties;
import com.beyondsolo.system.Balance;
import com.beyondsolo.system.BalanceHooks;
import com.beyondsolo.system.PlayerClass;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.Stat;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import static com.beyondsolo.skill.SkillActions.canHit;
import static com.beyondsolo.skill.SkillActions.f;
import static com.beyondsolo.skill.SubclassKit.*;

/**
 * The healer's second set of skills, before and after the job change: a flask of holy water that heals one way and
 * burns the other, linen bound round a hunter's wounds, a bronze bell brought down over a monster, a seed of life that
 * blooms when its bearer is low, a censer swung round on its chain, and a passive that heals stronger under fire. Same
 * shape as {@link SharedSkills}.
 *
 * <p>Every one of them is a thing: glass and water, linen, bronze, a bud, a censer and its smoke. Heals go through
 * {@link HealerPath#healing} like every healer's, and lasting ones through {@link Balance#regen}.</p>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class HealerSkills {
    public static final Skill HOLY_WATER = active("holy_water", PlayerRank.E, 5, 0xBFE4FF, 12, 160, 100,
            HealerSkills::holyWater, (l, t) -> a(f(splashHeal(l, t)), f(splashDamage(l, t))));
    public static final Skill BIND_WOUNDS = active("bind_wounds", PlayerRank.D, 9, 0xE8DCC0, 14, 300, 200,
            HealerSkills::bindWounds, (l, t) -> a(f(bindHeal(l, t)), f(HealerSkills.BIND_TICKS / 20f), f(100 * (1 - HealerSkills.BIND_KEEP))));
    public static final Skill TOLLING_BELL = active("tolling_bell", PlayerRank.C, 12, 0xD8A850, 18, 400, 260,
            HealerSkills::tollingBell, (l, t) -> a(f(tollDamage(l, t)), f(trapTicks(l) / 20f)));
    public static final Skill LIFESEED = active("lifeseed", PlayerRank.C, 18, 0x9CE07A, 16, 600, 400,
            HealerSkills::lifeseed, (l, t) -> a(f(HealerSkills.SEED_TICKS / 20f), f(bloomShare(l))));
    public static final Skill GRACE_UNDER_FIRE = passive("grace_under_fire", PlayerRank.C, 22, 0xFFD890,
            (l, t) -> a(f(graceBonus(l))));
    public static final Skill CENSER_SWEEP = active("censer_sweep", PlayerRank.B, 24, 0xE8C070, 26, 500, 320,
            HealerSkills::censerSweep, (l, t) -> a(f(censerDamage(l, t)), f(HealerSkills.INCENSE_TICKS / 20f)));

    static {
        HOLY_WATER.element(SkillElement.WATER);
        BIND_WOUNDS.element(SkillElement.NATURE);
        TOLLING_BELL.element(SkillElement.LIGHT);
        LIFESEED.element(SkillElement.NATURE);
        GRACE_UNDER_FIRE.element(SkillElement.LIGHT);
        // embers in its bowl
        CENSER_SWEEP.element(SkillElement.FIRE);
    }

    // ================================================================ numbers

    /** How far the flask is thrown, how far its splash reaches, and the blocks it flies a tick. */
    public static final double FLASK_RANGE = 14, SPLASH_RADIUS = 3.5, FLASK_SPEED = 1;
    /** How far a hunter may be for the healer to bind them or plant a seed on them. */
    public static final double ALLY_RANGE = 16;
    public static final int BIND_TICKS = 120;
    /** What a bound hunter keeps of each blow. */
    public static final float BIND_KEEP = 0.85f;
    public static final double BELL_RANGE = 16, TOLL_RADIUS = 4;
    /** Ticks the bell falls, between its tolls, and a boss or an elite is dazed by it. */
    public static final int BELL_DROP = 6, TOLL_GAP = 16, DAZE = 20;
    public static final int SEED_TICKS = 600;
    /** Below this share of its bearer's health a seed blooms. */
    public static final float BLOOM_AT = 0.35f;
    public static final int GRACE_TICKS = 80;
    public static final String BUFF_GRACE = "grace_under_fire";
    /** How far out the censer swings, the ticks of a lap, how many, and how long its incense hangs. */
    public static final double CENSER_REACH = 4.5, INCENSE_RADIUS = 5;
    public static final int LAP_TICKS = 12, LAPS = 2, INCENSE_TICKS = 120;

    public static float splashHeal(int l, int t) { return 4 * m(l, t); }
    public static float splashDamage(int l, int t) { return 4 * m(l, t); }
    public static float bindHeal(int l, int t) { return 3 * m(l, t); }
    /** Percent of max health a second bound wounds close by. */
    public static float bindRegen(int l) { return 1 + 0.1f * l; }
    public static float tollDamage(int l, int t) { return 2.5f * m(l, t); }
    public static int trapTicks(int l) { return 50 + 2 * l; }
    /** Percent of max health a seed heals when it blooms. */
    public static float bloomShare(int l) { return 15 + 1.5f * l; }
    /** Percent stronger heals under fire. */
    public static float graceBonus(int l) { return 10 + 2 * l; }
    public static float censerDamage(int l, int t) { return 3.5f * m(l, t); }
    /** Percent of max health a second the incense heals. */
    public static float incenseRegen(int l) { return 1 + 0.1f * l; }

    /** The hunter in the healer's sights, or the healer. */
    private static Player patient(ServerPlayer p) {
        LivingEntity aimed = SkillActions.aim(p, ALLY_RANGE, x -> x instanceof Player && x != p && !x.isSpectator() && !PlayerDuels.rivals(p, x));
        return aimed instanceof Player ally ? ally : p;
    }

    /** The hunters within {@code radius} of {@code at}, the healer among them if they stand there. */
    private static List<Player> hunters(ServerPlayer p, Vec3 at, double radius) {
        List<Player> out = new ArrayList<>(p.level().getEntitiesOfClass(Player.class, new AABB(at, at).inflate(radius + 1)));
        // the healer always counts (a stand-in player in the game tests is in no level's lists)
        if (!out.contains(p)) out.add(p);
        out.removeIf(x -> !x.isAlive() || x.isSpectator() || x.position().distanceTo(at) > radius || PlayerDuels.rivals(p, x));
        return out;
    }

    private static boolean undead(LivingEntity e) {
        return e.getType().is(EntityTypeTags.UNDEAD);
    }

    // ================================================================ Holy Water

    /**
     * A flask of holy water thrown where the healer looks (at the feet of whoever is in their sights): where it breaks,
     * hunters are healed and put out, and creatures are seared, the undead worst.
     */
    static boolean holyWater(ServerPlayer p, Skill s, int l) {
        ServerLevel level = p.serverLevel();
        LivingEntity aimed = SkillActions.aim(p, FLASK_RANGE, x -> x instanceof Player ? x != p && !x.isSpectator() : canHit(p, x));
        Vec3 at = aimed != null ? ground(level, aimed.position()) : aimGround(p, FLASK_RANGE);
        int d = RangerSkills.flight(p.getEyePosition().distanceTo(at), FLASK_SPEED);
        fx(p, Kind.FLASK, s.color(), at, (float) SPLASH_RADIUS, d);
        sound(p, SoundEvents.SPLASH_POTION_THROW, 1f, 0.8f);
        float heal = splashHeal(l, tier(p)) + stat(p, Stat.INT, 0.08f);
        float dmg = splashDamage(l, tier(p)) + stat(p, Stat.INT, 0.12f);
        later(p, d, () -> {
            sound(level, at, SoundEvents.SPLASH_POTION_BREAK, 1.2f, 0.9f);
            sound(level, at, SoundEvents.AMETHYST_BLOCK_CHIME, 1.2f, 1.3f);
            for (Player ally : hunters(p, at, SPLASH_RADIUS + 0.3)) {
                HealerPath.mend(p, ally, heal);
                ally.clearFire();
            }
            for (LivingEntity e : foes(p, at, SPLASH_RADIUS)) magic(p, s, e, undead(e) ? dmg * 1.5f : dmg);
        });
        return true;
    }

    // ================================================================ Bind Wounds

    /** Hunters whose wounds are bound, and until when. Server thread only. */
    private static final Map<Player, Long> BOUND = new WeakHashMap<>();

    /**
     * Linen bound round the wounds of the hunter in the healer's sights, or their own: a heal at once, the bleeding
     * stopped, and for a while every blow lands lighter while the wounds slowly close.
     */
    static boolean bindWounds(ServerPlayer p, Skill s, int l) {
        Player ally = patient(p);
        fx(ally, Kind.BANDAGE, s.color(), ally.position(), ally.getBbWidth(), BIND_TICKS);
        sound(ally, SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1f, 1.3f);
        sound(ally, SoundEvents.WOOL_PLACE, 1f, 1.1f);
        HealerPath.mend(p, ally, bindHeal(l, tier(p)) + stat(p, Stat.INT, 0.06f));
        Buildups.clear(ally, Buildups.BLOOD);
        BOUND.put(ally, p.level().getGameTime() + BIND_TICKS);
        float share = bindRegen(l) / 100f;
        for (int t = 20; t <= BIND_TICKS; t += 20) {
            later(p, t, () -> {
                if (ally.isAlive()) Balance.regen(ally, HealerPath.healing(p, ally.getMaxHealth() * share));
            });
        }
        return true;
    }

    /** Whether a hunter's wounds are bound now. Public for the game tests. */
    public static boolean bound(Player ally) {
        Long until = BOUND.get(ally);
        return until != null && ally.level().getGameTime() < until;
    }

    /** A bound hunter keeps less of each blow; Grace Under Fire is lit by a blow that comes. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void onIncoming(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim) || event.getAmount() <= 0) return;
        if (!BOUND.isEmpty() && bound(victim)) event.setAmount(event.getAmount() * BalanceHooks.keep(victim, BIND_KEEP));
        var by = event.getSource().getEntity();
        if (by != null && by != victim && SkillAPI.level(victim, GRACE_UNDER_FIRE) > 0) SkillAPI.setBuff(victim, BUFF_GRACE, GRACE_TICKS);
    }

    // ================================================================ Tolling Bell

    /**
     * A bronze bell brought down over the creature in the healer's sights: it is trapped under it (bosses and elites
     * only dazed), and the bell tolls three times, each toll striking and slowing everything round it, the one under it
     * hardest.
     */
    static boolean tollingBell(ServerPlayer p, Skill s, int l) {
        LivingEntity target = SkillActions.aim(p, BELL_RANGE, x -> canHit(p, x));
        if (target == null) return false;
        ServerLevel level = p.serverLevel();
        Vec3 at = ground(level, target.position());
        boolean tough = Statuses.tough(target);
        int trap = trapTicks(l);
        int life = Math.max(tough ? 0 : BELL_DROP + trap, BELL_DROP + 2 * TOLL_GAP + 14);
        // its mouth wide enough to go over what it falls on, and it tall enough to cover it (a giant stands out of it)
        float mouth = Math.max(0.8f, Math.max(target.getBbWidth() * 0.5f + 0.45f, Math.min(target.getBbHeight() * 0.5f, 2.5f)));
        fx(p, Kind.BELL, s.color(), at, mouth, life);
        sound(level, at, SoundEvents.BELL_RESONATE, 0.6f, 1.4f);
        float dmg = tollDamage(l, tier(p)) + stat(p, Stat.INT, 0.08f);
        boolean[] held = {false};
        later(p, BELL_DROP, () -> {
            if (!target.isAlive() || !canHit(p, target)) return;
            double dx = target.getX() - at.x, dz = target.getZ() - at.z;
            if (dx * dx + dz * dz > (mouth + 0.5) * (mouth + 0.5)) return;
            if (tough) {
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, DAZE, 1));
            } else {
                // caught under it, not half under its lip
                target.teleportTo(at.x, target.getY(), at.z);
                SkillCombat.stun(target, trap);
                held[0] = true;
            }
        });
        for (int i = 0; i < 3; i++) {
            int n = i;
            // the first toll is the bell landing; under the same tick's hold
            later(p, BELL_DROP + i * TOLL_GAP, () -> {
                sound(level, at, SoundEvents.BELL_BLOCK, 2f, 0.6f - 0.05f * n);
                if (n == 0) sound(level, at, SoundEvents.ANVIL_LAND, 0.8f, 0.5f);
                for (LivingEntity e : foes(p, at, TOLL_RADIUS)) {
                    float toll = e == target && held[0] ? dmg * 1.5f : dmg;
                    // a toll shakes, it doesn't shove: what is under the bell stays under it
                    RangerPath.unmoved(e, () -> magic(p, s, e, toll));
                    e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 0));
                }
            });
        }
        return true;
    }

    // ================================================================ Lifeseed

    /** A seed of life on a hunter: who planted it, until when, the share of health it heals. Server thread only. */
    private record Seed(ServerPlayer healer, long until, float share) {}

    private static final Map<Player, Seed> SEEDS = new WeakHashMap<>();

    /** A seed of life planted on the hunter in the healer's sights, or on the healer: when they fall low, it blooms. */
    static boolean lifeseed(ServerPlayer p, Skill s, int l) {
        Player ally = patient(p);
        SEEDS.put(ally, new Seed(p, p.level().getGameTime() + SEED_TICKS, bloomShare(l) / 100f));
        fx(ally, Kind.SEED, s.color(), ally.position(), 1, SEED_TICKS);
        sound(ally, SoundEvents.AZALEA_LEAVES_PLACE, 1f, 1.2f);
        sound(ally, SoundEvents.AMETHYST_BLOCK_CHIME, 0.8f, 1.6f);
        // planted on one who is low already, it blooms at once
        if (ally.getHealth() < ally.getMaxHealth() * BLOOM_AT) bloom(ally);
        return true;
    }

    /** Whether a hunter carries a seed of life now. Public for the game tests. */
    public static boolean seeded(Player ally) {
        Seed seed = SEEDS.get(ally);
        return seed != null && ally.level().getGameTime() < seed.until;
    }

    /** Seeds bloom on bearers that fell low, and wither on those who died or whose time ran out. */
    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (SEEDS.isEmpty()) return;
        List<Player> due = new ArrayList<>();
        for (var entry : SEEDS.entrySet()) {
            Player ally = entry.getKey();
            if (!ally.isAlive() || ally.level().getGameTime() >= entry.getValue().until || ally.getHealth() < ally.getMaxHealth() * BLOOM_AT) {
                due.add(ally);
            }
        }
        for (Player ally : due) bloom(ally);
    }

    /** The seed on {@code ally} blooms, healing them, if they live and it has not withered. */
    private static void bloom(Player ally) {
        Seed seed = SEEDS.remove(ally);
        if (seed == null || !ally.isAlive() || ally.level().getGameTime() >= seed.until) return;
        float amount = ally.getMaxHealth() * seed.share;
        if (seed.healer.isAlive() && !seed.healer.hasDisconnected()) HealerPath.mendRaw(seed.healer, ally, amount);
        else Balance.healRaw(ally, amount);
        SkillFx.play(ally, Kind.SEED, LIFESEED.color(), ally.position(), 0, 0, SkillElement.NATURE);
        sound(ally, SoundEvents.SPORE_BLOSSOM_PLACE, 1.2f, 1.1f);
        sound(ally, SoundEvents.AMETHYST_BLOCK_RESONATE, 0.8f, 1.5f);
    }

    // ================================================================ Grace Under Fire

    /** Grace Under Fire's share more healing, 0 when it is not lit. For {@link HealerPath#healing}. */
    static float grace(ServerPlayer p) {
        int l = SkillAPI.level(p, GRACE_UNDER_FIRE);
        return l > 0 && SkillAPI.hasBuff(p, BUFF_GRACE) ? graceBonus(l) / 100f : 0;
    }

    // ================================================================ Censer Sweep

    /**
     * A burning censer swung two laps round the healer on its chain: each lap strikes every creature it passes once, and
     * the second knocks them back. Its incense hangs where the healer stood, slowly healing them and their party.
     */
    static boolean censerSweep(ServerPlayer p, Skill s, int l) {
        float dmg = censerDamage(l, tier(p)) + stat(p, Stat.INT, 0.1f);
        float from = p.getYRot();
        int swing = LAP_TICKS * LAPS;
        fx(p, Kind.CENSER, s.color(), p.position(), (float) CENSER_REACH, swing + INCENSE_TICKS);
        sound(p, SoundEvents.CHAIN_PLACE, 1f, 0.8f);
        sound(p, SoundEvents.FIRECHARGE_USE, 0.5f, 1.4f);
        List<Set<Integer>> laps = new ArrayList<>();
        for (int i = 0; i < LAPS; i++) laps.add(new HashSet<>());
        for (int t = 1; t <= swing; t++) {
            int tick = t;
            later(p, t, () -> {
                float a0 = censerYaw(from, tick - 1), a1 = censerYaw(from, tick);
                Set<Integer> struck = laps.get(Math.min(LAPS - 1, (tick - 1) / LAP_TICKS));
                for (LivingEntity e : foes(p, p.position(), CENSER_REACH + 0.6)) {
                    if (struck.contains(e.getId()) || !swept(p, e, a0, a1)) continue;
                    struck.add(e.getId());
                    if (tick > (LAPS - 1) * LAP_TICKS) {
                        // the last lap flings them off
                        magic(p, s, e, dmg);
                        if (!Statuses.tough(e)) push(e, p.position(), 0.8, 0.35);
                    } else {
                        // the first leaves them where the second can find them
                        RangerPath.unmoved(e, () -> magic(p, s, e, dmg));
                    }
                    sound(e, SoundEvents.ANVIL_PLACE, 0.4f, 1.7f);
                }
                if (tick % 3 == 0) sound(p, SoundEvents.PLAYER_ATTACK_SWEEP, 0.5f, 0.6f + 0.02f * tick);
            });
        }
        Vec3 at = p.position();
        float share = incenseRegen(l) / 100f;
        for (int t = swing + 10; t < swing + INCENSE_TICKS; t += 20) later(p, t, () -> incense(p, at, share));
        return true;
    }

    /** Which way the censer hangs from the healer, in degrees of yaw, {@code tick} ticks into its swing begun facing {@code from}. */
    public static float censerYaw(float from, float tick) {
        return from + 360f * tick / LAP_TICKS;
    }

    /** Whether the chain or the censer passed over {@code e} between two of its angles. */
    private static boolean swept(ServerPlayer p, LivingEntity e, float a0, float a1) {
        double dx = e.getX() - p.getX(), dz = e.getZ() - p.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 0.6) return true;
        float bearing = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
        float width = (float) (Mth.atan2(e.getBbWidth() / 2 + 0.5, dist) * Mth.RAD_TO_DEG);
        float into = Mth.wrapDegrees(bearing - a0);
        return into >= -width && into <= (a1 - a0) + width;
    }

    /** The incense where the censer was swung: the healer and their party in it heal a little. */
    private static void incense(ServerPlayer p, Vec3 at, float share) {
        for (Player ally : hunters(p, at, INCENSE_RADIUS)) {
            if (ally == p || Parties.together(p, ally)) Balance.regen(ally, HealerPath.healing(p, ally.getMaxHealth() * share));
        }
    }

    // ================================================================ builders

    private static Skill active(String path, PlayerRank grade, int unlock, int color, float mana, int cooldown, int cooldownAtMax,
                                Skill.Action action, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.ACTIVE, PlayerClass.HEALER, grade, unlock, false, color, mana, cooldown, cooldownAtMax, action, args));
    }

    private static Skill passive(String path, PlayerRank grade, int unlock, int color, Skill.Args args) {
        return Skills.add(new Skill(path, Skill.Kind.PASSIVE, PlayerClass.HEALER, grade, unlock, false, color, 0, 0, 0, null, args));
    }

    /** Touch the class so its skills are registered. */
    static void init() {}

    private HealerSkills() {}
}
