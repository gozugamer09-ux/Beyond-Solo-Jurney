package com.beyondsolo.tower;

import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The System's blessings in the Crimson Citadel. Some floors give a pick of three; what is taken lasts until the climb
 * ends (a fall, the exit, logging out), so every climb grows its own way. Most can be taken up to three times, each
 * time stronger ({@link #max}). Their effects are worked in by {@link TowerRun}: guards through the guard floor, heals
 * as shares of max health, max health in percent, a death refused once a climb.
 */
public enum Blessing {
    /** More damage to the Citadel's creatures. */
    MIGHT(3, 12),
    /** Their blows land smaller (a guard). */
    BULWARK(3, 10),
    /** Every kill heals a share of max health. */
    BLOODLUST(3, 3),
    /** Every kill gives back a share of max mana and eases fatigue. */
    WELLSPRING(3, 5),
    /** Faster on foot. */
    FLEET(3, 8),
    /** A better chance of a critical blow. */
    KEEN(3, 5),
    /** More max health. */
    VIGOR(3, 10),
    /** A blow that would end the climb leaves you standing instead, once. */
    SECOND_WIND(1, 40),
    /** A share of every blow taken is struck back at whoever dealt it. */
    THORNS(3, 15),
    /** More damage to creatures under a third of their health. */
    EXECUTIONER(3, 25),
    /** Every floor begins with a shield of a share of max health. */
    AEGIS(3, 20),
    /** More XP and gold from the floors. */
    AVARICE(3, 20);

    /** Times it can be taken. */
    public final int max;
    /** The number its line shows for each time taken (a percentage). */
    public final int step;

    Blessing(int max, int step) {
        this.max = max;
        this.step = step;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public Component title() {
        return Component.translatable("tower.beyondsolo.blessing." + id());
    }

    /** What it does when taken {@code rank} times ("+24% damage to the Citadel's creatures"). */
    public Component description(int rank) {
        return Component.translatable("tower.beyondsolo.blessing." + id() + ".desc", step * Math.max(1, max == 1 ? 1 : rank));
    }

    public static Blessing byIndex(int i) {
        Blessing[] all = values();
        return all[Math.max(0, Math.min(all.length - 1, i))];
    }

    /** Up to three different blessings not yet taken as often as they can be ({@code ranks} by ordinal). */
    public static List<Blessing> offer(int[] ranks, RandomSource r) {
        List<Blessing> open = new ArrayList<>();
        for (Blessing b : values()) if (ranks[b.ordinal()] < b.max) open.add(b);
        List<Blessing> out = new ArrayList<>();
        while (out.size() < 3 && !open.isEmpty()) out.add(open.remove(r.nextInt(open.size())));
        return out;
    }

    /** The ranks of all of them in one number (two bits each), for the HUD. */
    public static int pack(int[] ranks) {
        int packed = 0;
        for (Blessing b : values()) packed |= (Math.min(3, ranks[b.ordinal()]) & 3) << (b.ordinal() * 2);
        return packed;
    }

    public static int rank(int packed, Blessing b) {
        return (packed >>> (b.ordinal() * 2)) & 3;
    }
}
