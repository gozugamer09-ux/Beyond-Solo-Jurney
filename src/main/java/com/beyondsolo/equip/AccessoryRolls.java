package com.beyondsolo.equip;

import com.beyondsolo.gear.BonusStat;
import com.beyondsolo.gear.BonusStats;
import com.beyondsolo.gear.GearModule;
import com.beyondsolo.gear.GearRolls;
import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.registry.ModComponents;
import com.beyondsolo.system.Stat;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What an accessory rolls when it drops: System stat points (a main stat, and from rare up usually a second one) and
 * a few extra stats from its kind's list ({@link AccessoryKind#extras}). Cloaks and gloves roll the extras only: their
 * armor points come with the grade, and they carry no stat points.
 *
 * <p>Sized on the power curve ({@code system.Balance}): six accessories of the grade a rank's gates drop add about a
 * sixth to the points a hunter at that rank's home level has earned (legendary at A, about 30 points next to 195),
 * so a full set is worth several levels but never a rank. Each grade needs a level to be worn, so a lucky early drop
 * waits for its hunter. Points from gear never count towards re-evaluations, rankings or the hidden level.</p>
 */
public final class AccessoryRolls {
    /** Main stat points by grade, common..divine: {min, max}. */
    static final int[][] MAIN = {{1, 1}, {1, 2}, {2, 3}, {3, 4}, {4, 5}, {5, 6}};
    /** Second stat points by grade. */
    static final int[][] SECOND = {{0, 0}, {1, 1}, {1, 1}, {1, 2}, {2, 2}, {2, 3}};
    /** Chance of a second stat by grade. */
    static final float[] SECOND_CHANCE = {0f, 0.5f, 1f, 1f, 1f, 1f};
    /** Extra stats by grade. */
    static final int[] EXTRAS = {0, 1, 1, 2, 2, 3};
    /** An extra rolls this share of what the same stat rolls on a weapon or armor piece of the grade. */
    public static final float EXTRA_SCALE = 0.6f;
    /** The level each grade needs to be worn: common, rare, epic, legendary, mythic, divine. */
    static final int[] LEVEL = {1, 10, 25, 40, 55, 70};

    /** Accessories come in common..divine (never monarch). */
    public static ItemGrade clamp(ItemGrade grade) {
        return grade.atLeast(ItemGrade.DIVINE) ? ItemGrade.DIVINE : grade;
    }

    public static int requiredLevel(ItemGrade grade) {
        return LEVEL[clamp(grade).tier()];
    }

    /** The most points one accessory of this grade can give (for tests and balance checks). */
    public static int maxPoints(ItemGrade grade) {
        int t = clamp(grade).tier();
        return MAIN[t][1] + SECOND[t][1];
    }

    /** A fresh accessory of this kind and grade, rolled. */
    public static ItemStack create(AccessoryKind kind, ItemGrade grade, @Nullable Stat main, RandomSource r) {
        return roll(new ItemStack(EquipModule.accessory(kind, clamp(grade))), main, r);
    }

    /** A dropped accessory of this grade: a kind by {@link AccessoryKind#weight}, rolled. */
    public static ItemStack random(ItemGrade grade, RandomSource r) {
        int total = 0;
        for (AccessoryKind k : AccessoryKind.values()) total += k.weight;
        int pick = r.nextInt(total);
        AccessoryKind kind = AccessoryKind.RING;
        for (AccessoryKind k : AccessoryKind.values()) {
            pick -= k.weight;
            if (pick < 0) {
                kind = k;
                break;
            }
        }
        return create(kind, grade, null, r);
    }

    /**
     * Rolls fresh stats onto an accessory for its own grade; {@code main} picks the main stat (null: any of the five;
     * armor pieces roll none).
     */
    public static ItemStack roll(ItemStack stack, @Nullable Stat main, RandomSource r) {
        if (!(stack.getItem() instanceof AccessoryItem item)) return stack;
        ItemGrade grade = clamp(item.grade());
        stack.set(ModComponents.GRADE.get(), grade);
        int t = grade.tier();
        if (item.kind().isArmor()) {
            stack.set(EquipModule.ACCESSORY_STATS.get(), AccessoryStats.NONE);
            return rollExtras(stack, item.kind(), grade, r);
        }

        Stat first = main != null ? main : Stat.values()[r.nextInt(Stat.values().length)];
        List<AccessoryStats.Points> points = new ArrayList<>();
        points.add(new AccessoryStats.Points(first, between(MAIN[t], r)));
        if (SECOND[t][1] > 0 && r.nextFloat() < SECOND_CHANCE[t]) {
            Stat second = Stat.values()[r.nextInt(Stat.values().length - 1)];
            if (second.ordinal() >= first.ordinal()) second = Stat.values()[second.ordinal() + 1];
            points.add(new AccessoryStats.Points(second, between(SECOND[t], r)));
        }
        stack.set(EquipModule.ACCESSORY_STATS.get(), new AccessoryStats(points));
        return rollExtras(stack, item.kind(), grade, r);
    }

    private static ItemStack rollExtras(ItemStack stack, AccessoryKind kind, ItemGrade grade, RandomSource r) {
        List<BonusStat> pool = new ArrayList<>(kind.extras);
        int n = Math.min(pool.size(), EXTRAS[grade.tier()]);
        float scale = GearRolls.gradeScale(grade) * EXTRA_SCALE;
        List<BonusStats.Roll> rolls = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            BonusStat s = pool.remove(r.nextInt(pool.size()));
            float v = (s.min + r.nextFloat() * (s.max - s.min)) * scale;
            rolls.add(new BonusStats.Roll(s, Math.round(v * 1000) / 1000f));
        }
        if (rolls.isEmpty()) stack.remove(GearModule.BONUS_STATS.get());
        else stack.set(GearModule.BONUS_STATS.get(), new BonusStats(rolls));
        return stack;
    }

    private static int between(int[] range, RandomSource r) {
        return range[0] + (range[1] > range[0] ? r.nextInt(range[1] - range[0] + 1) : 0);
    }

    private AccessoryRolls() {}
}
