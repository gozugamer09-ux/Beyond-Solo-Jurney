package com.beyondsolo.duel;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * A duel between two hunters ({@link PlayerDuels}): one challenged, the other accepted, and a ring is marked out
 * between them. Kept in memory only: a server that stops mid-duel calls it off.
 */
public final class PlayerDuel {
    /** How it ended. */
    public enum End {
        /** One brought the other to the end of their strength (a blow that would have killed them). */
        BEATEN,
        /** One gave up ({@code /duel yield}). */
        YIELDED,
        /** One left: the ring for too long, the world, the game. */
        FORFEIT,
        /** The time ran out. */
        DRAWN,
        /** Nobody won: a command, the server. */
        CALLED_OFF
    }

    public final UUID id = UUID.randomUUID();
    /** The one who challenged, and the one who accepted. */
    public final UUID a, b;
    public final String aName, bName;
    public final ResourceKey<Level> dimension;
    public final Vec3 center;
    public final double radius;
    /** How many times deeper both of them run while they fight ({@link PlayerDuels#depth}). */
    public final double depth;
    public Duel.Phase phase = Duel.Phase.COUNTDOWN;
    /** Game times: the count began, the bell (or when it will ring), the time runs out, it ended. */
    public long startedAt, fightAt, endsAt, overAt;
    /** Ticks each has stood outside the ring in a row. */
    public int outsideA, outsideB;
    /** The winner (null for a draw or a duel called off), and how it ended. */
    @Nullable
    public UUID winner;
    @Nullable
    public End end;
    /** The end of it has been settled (the records, the news): until then nothing more lands on either of them. */
    public boolean settled;

    PlayerDuel(UUID a, String aName, UUID b, String bName, ResourceKey<Level> dimension, Vec3 center, double radius, double depth) {
        this.a = a;
        this.aName = aName;
        this.b = b;
        this.bName = bName;
        this.dimension = dimension;
        this.center = center;
        this.radius = radius;
        this.depth = depth;
    }

    public boolean fighting() {
        return phase == Duel.Phase.FIGHT;
    }

    /** True for either of the two. */
    public boolean has(@Nullable UUID who) {
        return a.equals(who) || b.equals(who);
    }

    /** The other one of the two. */
    public UUID other(UUID who) {
        return a.equals(who) ? b : a;
    }

    public String name(UUID who) {
        return a.equals(who) ? aName : bName;
    }

    /** True if (x, z) is inside the ring. */
    public boolean inside(Vec3 at, double margin) {
        double dx = at.x - center.x, dz = at.z - center.z;
        return dx * dx + dz * dz <= (radius + margin) * (radius + margin);
    }
}
