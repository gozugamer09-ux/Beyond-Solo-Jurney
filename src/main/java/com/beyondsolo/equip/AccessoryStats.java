package com.beyondsolo.equip;

import com.beyondsolo.system.Stat;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The System stat points an accessory rolled when it dropped ({@code beyondsolo:accessory_stats}): its main stat
 * first, then the second one if it has one. While it is worn they add to the hunter's own points (see
 * {@link AccessoryStatsSync}).
 */
public record AccessoryStats(List<Points> points) {
    public static final AccessoryStats NONE = new AccessoryStats(List.of());

    public record Points(Stat stat, int amount) {
        static final Codec<Stat> STAT_CODEC = Codec.STRING.xmap(s -> {
            for (Stat st : Stat.values()) if (st.key().equals(s)) return st;
            return Stat.STR;
        }, Stat::key);
        public static final Codec<Points> CODEC = RecordCodecBuilder.create(i -> i.group(
                STAT_CODEC.fieldOf("stat").forGetter(Points::stat),
                Codec.intRange(0, 999).fieldOf("points").forGetter(Points::amount)).apply(i, Points::new));
        public static final StreamCodec<ByteBuf, Points> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> Stat.values()[i], Enum::ordinal), Points::stat,
                ByteBufCodecs.VAR_INT, Points::amount,
                Points::new);
    }

    public static final Codec<AccessoryStats> CODEC = Points.CODEC.listOf().xmap(AccessoryStats::new, AccessoryStats::points);
    public static final StreamCodec<ByteBuf, AccessoryStats> STREAM_CODEC = Points.STREAM_CODEC.apply(ByteBufCodecs.list())
            .map(AccessoryStats::new, AccessoryStats::points);

    public AccessoryStats {
        points = List.copyOf(points);
    }

    public boolean isEmpty() {
        return points.isEmpty();
    }

    /** The stat the accessory is named after (its biggest roll, which is always first). */
    public @Nullable Stat main() {
        return points.isEmpty() ? null : points.get(0).stat();
    }

    public int get(Stat stat) {
        int t = 0;
        for (Points p : points) if (p.stat == stat) t += p.amount;
        return t;
    }

    public int total() {
        int t = 0;
        for (Points p : points) t += p.amount;
        return t;
    }

    /** Adds these points to a per-stat array (in {@link Stat} order). */
    public void addTo(int[] out) {
        for (Points p : points) out[p.stat.ordinal()] += p.amount;
    }
}
