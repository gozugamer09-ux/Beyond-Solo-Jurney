package com.beyondsolo.system;

import com.beyondsolo.Config;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The power curve of the whole game, in one place.
 *
 * <p><b>The hunter.</b> Levels go from 1 to {@link #MAX_LEVEL}. Each level adds {@link #HEALTH_PER_LEVEL} max health
 * and {@link #LEVEL_DAMAGE} (3%) to every blow; each stat point is a big step of its own: a VIT point is +5% max
 * health, a STR point +10% melee damage, a SENSE point +10% bow damage, and every point a hunter's class leans on
 * raises the power of their skills, procs and summons ({@link #power}). A fresh hunter has the vanilla 20 health;
 * a level 75 hunter has about 1,500 (a VIT-heavy guardian twice that), and hits about sixty times harder.</p>
 *
 * <p><b>The creatures.</b> A gate rank is made for a hunter at its {@link #homeLevel} (E 3, D 15, C 30, B 46, A 62,
 * S 90), who clears one alone with real danger; a party of three takes it on from the start of its band, the level
 * hunters reach the rank at ({@link #bandStart}: E 1, D 11, C 24, B 39, A 54, S 72). Its creatures' health is multiplied by {@link #health} (as
 * much as a hunter's blows grew by then) and their damage by {@link #damage} (as much as a hunter's staying power
 * grew), both times how far a hunter's skills, sweeps and gear outgrow that plain growth ({@link #TOUGHER},
 * {@link #FIERCER}, measured on the fight bench). The higher ranks' pools hold heavier kinds, so each rank's numbers are
 * evened out by how heavy its pool is ({@code enemy.Enemies#poolScale}): the pool's average creature lands on the
 * curve and its kinds keep their spread around it. {@link #healthAt} and {@link #damageAt} are the same curve by
 * level, for content made for one hunter (the penalty zone, nests, great threats); {@link #strengthAt} is both in one
 * number, the scale creatures' hidden levels are read on. Summons, shadows, allies, duelists and trials keep pace with
 * the hunters' own growth instead ({@link #hunterHealthAt}, {@link #hunterDamageAt}).</p>
 *
 * <p><b>Old flat numbers.</b> Flat heals (food, potions, most healing skills), absorption shields, hazards and the
 * blows of creatures that are not the System's were sized for health pools of 20 to 60. They are multiplied by
 * {@link #legacyScale} (how much bigger the hunter's pool is than it would have been before), so each keeps the share
 * of a hunter's health it always had. Armour is worked out on the blow's size next to the body it lands on
 * ({@link #armorScale}), so it protects as much against a 400-damage blow on a 1,500-health hunter as against a
 * 6-damage blow on a 20-health one. All of it lives in {@link BalanceHooks}.</p>
 *
 * <p>The numbers come from a model of a hunter who spends their points the way their class leans (3.5 points a level
 * counting rewards) and wears their rank's armour. The final balancing pass (2026-11) set the ceilings below on top of it.</p>
 */
public final class Balance {
    public static final int MAX_LEVEL = 100;

    // ------------------------------------------------------------------ the hunter

    /** Max health each level adds on top of the vanilla 20. */
    public static final double HEALTH_PER_LEVEL = 4;
    /** Each VIT point: +5% max health (of the base, the levels and flat gear health). */
    public static final double VIT_HEALTH = 0.05;
    public static final double VIT_ARMOR = 0.05;
    public static final double VIT_TOUGHNESS = 0.05;
    /** Each STR point: +10% melee damage. */
    public static final double STR_DAMAGE = 0.10;
    /** Each SENSE point: +10% damage with bows, crossbows and thrown weapons. */
    public static final double SENSE_RANGED = 0.10;
    /** Each level: +3% to every blow, arrow, skill and summon. */
    public static final double LEVEL_DAMAGE = 0.03;
    /** Each point of a stat the hunter's class leans on: +3% skill, proc and summon power (scaled by how much it leans). */
    public static final double POWER_PER_POINT = 0.03;
    /** Each point of the stat a weapon's kind leans on: +5% to its signature art ({@link #artPower}). */
    public static final double ART_PER_POINT = 0.05;
    /**
     * Stat points beyond what a hunter's levels gave them (rank bonus, rewards, the job change) that count as one more
     * level on the creatures' level scale: a level is its three points and about as much again in health and damage.
     */
    public static final float POINTS_PER_LEVEL = 6f;
    /** Max health a VIT point gave before this curve. Only used to keep old flat numbers at their old share. */
    private static final double LEGACY_VIT_HEALTH = 0.5;

    // ------------------------------------------------------------------ creatures, by rank E D C B A S

    /**
     * The level each rank's gates are made for: a hunter of it can clear one alone, with real danger. A party of three
     * takes one on from the start of its band ({@link #bandStart}); far below that, its creatures crush a hunter.
     */
    private static final int[] HOME_LEVELS = {3, 15, 30, 46, 62, 90};
    /** The level a hunter usually reaches each rank at, and from which a party of three of them takes its gates on. */
    private static final int[] BAND_STARTS = {1, 11, 24, 39, 54, 72};
    private static final double[] CURVE_LEVELS = {1, 3, 13, 26, 41, 56, 74, 80, 90, 100};
    /**
     * How a hunter grows, by level, next to a fresh one: their blows (and so the health a creature needs to stand up to
     * them) and their staying power (and so the blows a creature needs to threaten them). The hunters' side of the
     * scale: summons, shadows, allies and duelists keep pace with it ({@link #hunterHealthAt}, {@link #hunterDamageAt}).
     */
    private static final double[] HUNTER_HEALTH = {0.705, 1, 3.39, 8.06, 17.06, 30.48, 55.03, 62.56, 76.15, 91.05};
    private static final double[] HUNTER_DAMAGE = {0.654, 1, 3.78, 9.79, 22.76, 39.87, 69.71, 80.60, 100.77, 123.52};
    /**
     * How much tougher and fiercer than that the System's creatures are, by the same levels. A hunter's skills, sweeps
     * and gear outgrow the plain curve (measured on the fight bench, {@code test/GateBench}: a hunter felled a creature
     * of their own level in under a second, and whole S-rank gates fell to level 50 hunters), and more so the higher they
     * go, so a creature of a level needs this much more health and bite to stand a real fight against a hunter of it.
     * Past A the climb is steeper still: S-rank gates and everything sized past them are for hunters with help (a party
     * of three from level 72 clears an S gate with some risk; one hunter alone needs the top levels and real skill).
     */
    private static final double[] TOUGHER = {1.0, 1.0, 2.4, 4.4, 9.5, 11.0, 12.0, 14.6, 20.2, 20.8};
    private static final double[] FIERCER = {1.0, 1.0, 1.0, 1.05, 1.15, 1.25, 1.35, 1.6, 2.24, 2.24};
    /** The creatures' curve: the hunters' times how much tougher and fiercer creatures are. */
    private static final double[] CURVE_HEALTH = times(HUNTER_HEALTH, TOUGHER);
    private static final double[] CURVE_DAMAGE = times(HUNTER_DAMAGE, FIERCER);

    private static double[] times(double[] a, double[] b) {
        double[] out = new double[a.length];
        for (int i = 0; i < a.length; i++) out[i] = a[i] * b[i];
        return out;
    }

    /** An E-rank dungeon boss; every rank multiplies it like its creatures. */
    public static final float BOSS_HEALTH = 300f;
    public static final float BOSS_DAMAGE = 7f;

    /**
     * The cave that hides a sealed door is fought by someone without the System yet, at the vanilla 20 health, whatever
     * the gate's rank: its creatures and boss stay at an old D-rank gate's strength.
     */
    public static final double DOOR_HEALTH = 1.4;
    public static final double DOOR_DAMAGE = 1.25;
    public static final float DOOR_BOSS_HEALTH = 228f;
    public static final float DOOR_BOSS_DAMAGE = 10.5f;

    /** Creature health multiplier for a gate rank: the creatures' curve at its home level (E 1, S about 1,540). */
    public static double health(PlayerRank rank) {
        return healthAt(homeLevel(rank));
    }

    /** Creature damage multiplier for a gate rank (E 1, S about 226). */
    public static double damage(PlayerRank rank) {
        return damageAt(homeLevel(rank));
    }

    /** The level a rank's gates are made for: a hunter of it clears one alone, with real danger. */
    public static int homeLevel(PlayerRank rank) {
        return HOME_LEVELS[rank.ordinal()];
    }

    /**
     * The level a hunter usually reaches a rank at (E 1, D 11, C 24, B 39, A 54, S 72), and from which a party of three
     * of them takes on that rank's gates. Between it and the home level a hunter alone needs help; below it, the rank's
     * creatures crush them.
     */
    public static int bandStart(PlayerRank rank) {
        return BAND_STARTS[rank.ordinal()];
    }

    /** Creature health multiplier for content made for a hunter of this level (fractions allowed, past 100 too). */
    public static double healthAt(double level) {
        return curve(CURVE_HEALTH, level);
    }

    /** Creature damage multiplier for content made for a hunter of this level. */
    public static double damageAt(double level) {
        return curve(CURVE_DAMAGE, level);
    }

    /**
     * How much a hunter of this level's blows have grown next to a fresh hunter's: what summons, shadows and allies
     * grow their blows by to keep pace with their hunters ({@link #summonDamage}).
     */
    public static double hunterHealthAt(double level) {
        return curve(HUNTER_HEALTH, level);
    }

    /** How much a hunter of this level's staying power has grown: what summons and allies grow their health by. */
    public static double hunterDamageAt(double level) {
        return curve(HUNTER_DAMAGE, level);
    }

    /** The rank a hunter of this level usually holds: the highest whose band they have reached ({@link #bandStart}). */
    public static PlayerRank rankFor(double level) {
        PlayerRank best = PlayerRank.E;
        for (PlayerRank r : PlayerRank.values()) if (level >= bandStart(r)) best = r;
        return best;
    }

    /**
     * How much stronger in all content for this level is than content for E's home level: the root of its health and
     * damage multipliers, the measure an even fight comes down to.
     */
    public static double strengthAt(double level) {
        return Math.sqrt(healthAt(level) * damageAt(level));
    }

    /**
     * How much tougher than the hunters' own growth the System's creatures of a level are ({@link #TOUGHER}): their
     * health next to the plain curve's.
     */
    public static double tougherAt(double level) {
        return healthAt(level) / hunterHealthAt(level);
    }

    /** The level whose content has this health multiplier ({@link #healthAt}): fractions allowed, at least 1, on past the cap. */
    public static double levelForHealth(double health) {
        int last = CURVE_LEVELS.length - 1;
        if (!(health > CURVE_HEALTH[0])) return CURVE_LEVELS[0];
        for (int i = 1; i <= last; i++) {
            if (health <= CURVE_HEALTH[i] || i == last) {
                double t = Math.log(health / CURVE_HEALTH[i - 1]) / Math.log(CURVE_HEALTH[i] / CURVE_HEALTH[i - 1]);
                return CURVE_LEVELS[i - 1] + t * (CURVE_LEVELS[i] - CURVE_LEVELS[i - 1]);
            }
        }
        return CURVE_LEVELS[last];
    }

    /** The level whose content has this strength ({@link #strengthAt}): fractions allowed, at least 1, on past the cap. */
    public static double levelForStrength(double strength) {
        int last = CURVE_LEVELS.length - 1;
        if (!(strength > Math.sqrt(CURVE_HEALTH[0] * CURVE_DAMAGE[0]))) return CURVE_LEVELS[0];
        for (int i = 1; i <= last; i++) {
            double from = Math.sqrt(CURVE_HEALTH[i - 1] * CURVE_DAMAGE[i - 1]);
            double to = Math.sqrt(CURVE_HEALTH[i] * CURVE_DAMAGE[i]);
            if (strength <= to || i == last) {
                double t = Math.log(strength / from) / Math.log(to / from);
                return CURVE_LEVELS[i - 1] + t * (CURVE_LEVELS[i] - CURVE_LEVELS[i - 1]);
            }
        }
        return CURVE_LEVELS[last];
    }

    public static float bossHealth(PlayerRank rank) {
        return (float) (BOSS_HEALTH * health(rank));
    }

    public static float bossDamage(PlayerRank rank) {
        return (float) (BOSS_DAMAGE * damage(rank));
    }

    /** Smooth between the anchor levels (a constant growth rate on each stretch), and on along the last stretch. */
    private static double curve(double[] values, double level) {
        if (level <= CURVE_LEVELS[0]) return values[0];
        int last = CURVE_LEVELS.length - 1;
        int i = 1;
        while (i < last && level > CURVE_LEVELS[i]) i++;
        double t = (level - CURVE_LEVELS[i - 1]) / (CURVE_LEVELS[i] - CURVE_LEVELS[i - 1]);
        return values[i - 1] * Math.pow(values[i] / values[i - 1], t);
    }

    // ------------------------------------------------------------------ the hunter's numbers

    /** Max health a hunter's levels add. */
    public static double levelHealth(int level) {
        return HEALTH_PER_LEVEL * (Math.max(1, level) - 1);
    }

    /** Everything a hunter deals is multiplied by this: +3% a level. */
    public static double levelDamage(int level) {
        return 1 + LEVEL_DAMAGE * (Math.max(1, level) - 1);
    }

    /** XP needed to go from {@code level} to the next. Level 1 needs 102; about 102,000 at level 74. */
    public static long xpToNext(int level) {
        int l = Math.max(1, level);
        return Math.round(100 * Math.pow(l, 1.4) * xpGrowth(l));
    }

    /** How much more a level costs than the old curve did: fixed rewards that grow with level grow by it too. */
    public static double xpGrowth(int level) {
        return 1 + Math.max(1, level) / 50.0;
    }

    /**
     * Where a hunter stands on the creatures' level scale: their level, plus every stat point they have beyond what
     * their levels gave (rank bonus, rewards, the job change; unspent points count too), {@link #POINTS_PER_LEVEL} to
     * a level. Never below E's home level: E gates are made for hunters who have just awakened. Works on both sides.
     * Points from worn gear do not count: like a weapon's rolls, they are what the hunter carries, not who they are.
     */
    public static float powerLevel(SystemData d) {
        int points = d.statPoints();
        for (Stat s : Stat.values()) points += d.stat(s) - Stat.BASE;
        int level = Math.max(1, d.level());
        int fromLevels = Config.STAT_POINTS_PER_LEVEL.get() * (level - 1);
        return Math.max(homeLevel(PlayerRank.E), level + (points - fromLevels) / POINTS_PER_LEVEL);
    }

    /**
     * A hunter's power: skills, procs and the bonus blows of gear grow with it. Each level adds 3%, and each stat point
     * adds {@link #POWER_PER_POINT} weighted by how much their class leans on the stat (its main stat counts fully, a
     * stat it ignores not at all). A hunter who builds the way their class leans ends up near the same power whatever
     * the class. 1 for anyone without the System.
     */
    public static double power(SystemData d) {
        if (!d.isAwakened()) return 1;
        PlayerClass c = d.playerClass();
        int max = 1;
        for (Stat s : Stat.values()) max = Math.max(max, c.statWeight(s));
        double weighted = 0;
        for (Stat s : Stat.values()) weighted += (double) c.statWeight(s) / max * Math.max(0, d.total(s) - Stat.BASE);
        return levelDamage(d.level()) * (1 + POWER_PER_POINT * weighted);
    }

    public static double power(Player p) {
        return power(SystemAPI.get(p));
    }

    /** What one stat's points add to {@link #power} (0.3 = +30%), before the level bonus. 0 if the class ignores it. */
    public static double powerFrom(SystemData d, Stat stat) {
        if (!d.isAwakened()) return 0;
        PlayerClass c = d.playerClass();
        int max = 1;
        for (Stat s : Stat.values()) max = Math.max(max, c.statWeight(s));
        return POWER_PER_POINT * c.statWeight(stat) / max * Math.max(0, d.total(stat) - Stat.BASE);
    }

    /**
     * The power of a weapon's signature art: the level bonus, and {@link #ART_PER_POINT} for every point of the stat the
     * weapon's kind leans on ({@code item.arsenal.WeaponKind#stat}), whatever the wielder's class. 1 without the System.
     */
    public static double artPower(SystemData d, Stat stat) {
        if (!d.isAwakened()) return 1;
        return levelDamage(d.level()) * (1 + ART_PER_POINT * Math.max(0, d.total(stat) - Stat.BASE));
    }

    /** Bows, crossbows and thrown weapons: +10% a SENSE point and the level bonus. */
    public static double rangedPower(SystemData d) {
        if (!d.isAwakened()) return 1;
        return levelDamage(d.level()) * (1 + SENSE_RANGED * Math.max(0, d.total(Stat.SENSE) - Stat.BASE));
    }

    /**
     * How many times bigger a hunter's health pool is than it was before this curve (20 health and half a point a VIT
     * point). Flat heals, absorption shields, hazards and the blows of creatures that are not the System's are
     * multiplied by it, so each keeps its old share of the hunter's health. 1 for anyone without the System.
     */
    public static double legacyScale(SystemData d) {
        if (!d.isAwakened()) return 1;
        double vit = Math.max(0, d.total(Stat.VIT) - Stat.BASE);
        double now = (20 + levelHealth(d.level())) * (1 + VIT_HEALTH * vit);
        double before = 20 + LEGACY_VIT_HEALTH * vit;
        return Math.max(1, now / before);
    }

    public static double legacyScale(LivingEntity e) {
        return e instanceof Player p ? legacyScale(SystemAPI.get(p)) : 1;
    }

    /**
     * A summon or a shadow keeps pace with its master: its blows grow as a hunter's do, its health as a hunter's staying
     * power does (the hunters' side of the curve, {@link #hunterHealthAt}). At least what it was made with.
     */
    public static double summonDamage(SystemData d) {
        return d.isAwakened() ? Math.max(1, hunterHealthAt(powerLevel(d))) : 1;
    }

    public static double summonHealth(SystemData d) {
        return d.isAwakened() ? Math.max(1, hunterDamageAt(powerLevel(d))) : 1;
    }

    /** A flat bonus blow (a gear proc, a burst) by this attacker, grown the way its other blows grow. */
    public static float flatDamage(@Nullable Entity attacker, float amount) {
        return attacker instanceof Player p ? (float) (amount * power(p)) : amount;
    }

    /**
     * A part of a skill's damage that is already in today's sizes (health paid, blows taken and thrown back): divided
     * by the hunter's power, so the skill hit, which multiplies everything by it, leaves this part as it is.
     */
    public static float keepSize(Player p, float amount) {
        return (float) (amount / power(p));
    }

    /**
     * Armour works on a blow's size next to the body it lands on: a body of {@code n} times the vanilla 20 health takes
     * a blow as if it were {@code n} times smaller, so armour keeps its share against big numbers.
     */
    public static float armorScale(LivingEntity e) {
        return Math.max(1f, e.getMaxHealth() / 20f);
    }

    // ------------------------------------------------------------------ ceilings

    /**
     * However many guards stand over one blow (skills, sets, titles, runes, a domain, a sanctum, a crown), at least this
     * share of it still lands ({@link BalanceHooks#keep}): stacked guards make a body hard to hurt, never untouchable.
     */
    public static final float GUARD_FLOOR = 0.25f;
    /**
     * Every chance to let a blow pass by (dodge from AGI and gear, mirror images, the mist, a set's veil, a riposte), all
     * together, at most this ({@link BalanceHooks#avoids}): half the blows still land, however lucky the build.
     */
    public static final float MAX_AVOID = 0.5f;
    /**
     * Healing over time ({@link #regen}: passives, mending in a domain or a sanctum, regenerating allies), all of it
     * together, at most this share of max health a second.
     */
    public static final float REGEN_CAP = 0.02f;
    /**
     * ...but never less than this much a second (vanilla's own regeneration on a well-fed body): the ceiling is for the
     * big pools of the high ranks, where shares of max health and stacked passives add up, not for a fresh hunter.
     */
    public static final float REGEN_FLOOR = 2f;
    /** VIT's bonus to healing received stops at +100%. */
    public static final double VIT_HEALING_CAP = 1.0;
    /**
     * Burns, poisons and bursts that take a share of max health ({@link #dotShare}) take only this much of their share
     * from a great threat (a world boss, a monarch, a ruler, the hive's royalty): a share of a hundred thousand health is
     * not a burn, it is the whole fight. A national-level hunter in a duel takes {@link #DUEL_DOT_SHARE} of it.
     */
    public static final float GREAT_DOT_SHARE = 0.05f;
    public static final float DUEL_DOT_SHARE = 0.25f;
    /**
     * The hunters the guilds and the rankings send along (hired hunters, guests, the story's own) land this share of
     * their blows on a great threat: they hold the small fry and the hunters' backs, but a great threat is the hunters'
     * to bring down.
     */
    public static final float ALLY_GREAT_SHARE = 0.25f;

    /**
     * What share of a max-health burn or burst a creature takes: 1 for most, far less for a great threat or a duelist
     * (a national-level hunter, or a hunter in a duel with another while they fight: their burns are not made smaller
     * by the duel's depth, {@link #duelDepth}, so they take the national-level hunters' share).
     */
    public static float dotShare(LivingEntity e) {
        if (e instanceof com.beyondsolo.worldboss.ColossalBoss) return GREAT_DOT_SHARE;
        if (e instanceof com.beyondsolo.duel.DuelistEntity) return DUEL_DOT_SHARE;
        if (e instanceof Player && com.beyondsolo.duel.PlayerDuels.fighting(e)) return DUEL_DOT_SHARE;
        return 1f;
    }

    // ------------------------------------------------------------------ duels between hunters

    /**
     * Two hunters in a duel ({@code duel.PlayerDuels}) take each other's blows this many times smaller. A hunter's blows
     * are made for creatures with {@link #tougherAt} times the health of a hunter of their level, and more than that
     * (skills, sweeps, gear): between two hunters a duel would be over in a blow or two. Fitted on the fight bench
     * (2026-12-05) at twice this depth: two hunters of a level built to deal damage, every skill at hand and maxed,
     * standing and trading blows, fought 26 to 50 s (no blow over 8% of a bar). Real hunters, with fewer skills and
     * lower ranks in them, landed blows of half a point to three (Yordan's playtest, 2026-12-09), so the depth was
     * halved: blows land twice as hard and those bench fights take 13 to 25 s.
     */
    public static double duelDepth(double level) {
        return DUEL_DEPTH * tougherAt(level);
    }

    /** The duel depth for each step of {@link #tougherAt} (20 until the 2026-12-09 playtest, halved since). */
    private static final double DUEL_DEPTH = 10;
    /**
     * A duelist's heals shrink with the duel's depth too (the same fight drawn out), but this many times less: heals
     * are made for monsters' blows, so drawn out in full they'd come to nothing, and a healer's craft should still count.
     * 4 until the 2026-12-09 playtest ("let the healers actually heal"): with the depth halved as well, a heal in a duel
     * now lands three times what it did.
     */
    public static final double DUEL_HEALING = 6;

    private static final Map<LivingEntity, long[]> REGEN = new WeakHashMap<>();

    /**
     * Heals over time by an amount already sized like {@link #healRaw}'s, inside the ceiling: everything healed this way
     * in a second comes to at most {@link #REGEN_CAP} of max health (after healing received; {@link #REGEN_FLOOR} for small
     * bodies). Returns what it healed.
     */
    public static float regen(LivingEntity e, float amount) {
        if (amount <= 0 || e.level().isClientSide || !e.isAlive() || e.getHealth() >= e.getMaxHealth()) return 0;
        long second = e.level().getGameTime() / 20;
        // {second, healed this second (thousandths of a point)}
        long[] spent = REGEN.computeIfAbsent(e, k -> new long[]{second, 0});
        if (spent[0] != second) {
            spent[0] = second;
            spent[1] = 0;
        }
        float room = Math.max(REGEN_CAP * e.getMaxHealth(), REGEN_FLOOR) - spent[1] / 1000f;
        if (room <= 0) return 0;
        var received = e.getAttribute(dev.shadowsoffire.apothic_attributes.api.ALObjects.Attributes.HEALING_RECEIVED);
        double grow = received == null ? 1 : Math.max(0.05, received.getValue());
        float before = e.getHealth();
        healRaw(e, (float) Math.min(amount, room / grow));
        float healed = Math.max(0, e.getHealth() - before);
        spent[1] += Math.round(healed * 1000);
        return healed;
    }

    /** {@link #regen} for a flat heal sized for vanilla health (a passive's few points a second): grown first like any flat heal. */
    public static float regenFlat(LivingEntity e, float amount) {
        return regen(e, (float) (amount * legacyScale(e)));
    }

    // ------------------------------------------------------------------ heals

    private static int rawHeals;

    /**
     * Heals by an amount already sized for today's health pools (a share of max health, a share of the damage dealt),
     * so it is not grown by {@link #legacyScale} like flat heals are.
     */
    public static void healRaw(LivingEntity e, float amount) {
        rawHeals++;
        try {
            e.heal(amount);
        } finally {
            rawHeals--;
        }
    }

    static boolean healingRaw() {
        return rawHeals > 0;
    }

    private Balance() {}
}
