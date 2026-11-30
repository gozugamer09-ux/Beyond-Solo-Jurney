package com.beyondsolo.economy;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Where a fallen hunter's things wait out in the world: the graves a grave mod leaves. The System only reads them
 * through a {@link Source}, so it works with whichever grave mod the pack has (GraveStone today, through
 * {@link GraveStoneGraves}, only when that mod is loaded) and with none at all (then there is simply never a grave),
 * and game tests can lay graves of their own.
 */
public final class Graves {
    /** How far from where a hunter fell their grave is looked for, in chunks either way (a grave mod moves it to free ground). */
    public static final int SEARCH_CHUNKS = 1;

    /** One grave out in the world. */
    public interface Grave {
        BlockPos pos();

        UUID owner();

        /** When its owner fell (newer graves are newer deaths). */
        long timestamp();

        /** Items still in it (every stack's count added up). */
        int items();

        /** Empties the grave and takes it away: what it held, slot by slot where the grave mod kept that. */
        Contents take();

        /** After its things are back with their owner: anything the grave mod gave them about it goes (an obituary). */
        default void forget(ServerPlayer owner, Contents taken) {}
    }

    /**
     * What a grave held. {@code main} is indexed like the inventory's 36 slots, {@code armor} like the armour slots
     * (feet first) and {@code offhand} like the off hand, when the grave mod kept that; anything else is in
     * {@code other}. Lists may be empty. {@code id} names the death, if the grave mod gives deaths one. (Experience
     * is not in it: the world drops it where its owner fell, as without a grave mod.)
     */
    public record Contents(List<ItemStack> main, List<ItemStack> armor, List<ItemStack> offhand, List<ItemStack> other, @Nullable UUID id) {
        public int count() {
            int n = 0;
            for (List<ItemStack> list : List.of(main, armor, offhand, other)) for (ItemStack s : list) if (!s.isEmpty()) n += s.getCount();
            return n;
        }
    }

    /** A grave mod (or a test) the System can look into. */
    public interface Source {
        /** The newest grave of {@code owner} within {@link #SEARCH_CHUNKS} chunks of {@code near}, or null. */
        @Nullable
        Grave newest(ServerLevel level, BlockPos near, UUID owner);

        /** The grave at {@code pos}, or null if there is none there (any more). Loads its chunk if need be. */
        @Nullable
        Grave at(ServerLevel level, BlockPos pos);
    }

    private static final List<Source> SOURCES = new CopyOnWriteArrayList<>();
    private static volatile boolean modsChecked;

    public static void register(Source source) {
        if (!SOURCES.contains(source)) SOURCES.add(source);
    }

    public static void unregister(Source source) {
        SOURCES.remove(source);
    }

    private static List<Source> sources() {
        if (!modsChecked) {
            synchronized (Graves.class) {
                if (!modsChecked) {
                    // GraveStoneGraves only loads (with the GraveStone classes it reads) when that mod is there
                    if (ModList.get() != null && ModList.get().isLoaded("gravestone")) register(GraveStoneGraves.create());
                    modsChecked = true;
                }
            }
        }
        return SOURCES;
    }

    /** True if some grave mod (or a test's graves) is there for the System to look into. */
    public static boolean any() {
        return !sources().isEmpty();
    }

    /** The newest grave of {@code owner} near where they fell, across every source, or null. */
    @Nullable
    public static Grave newest(ServerLevel level, BlockPos near, UUID owner) {
        Grave best = null;
        for (Source s : sources()) {
            Grave g = s.newest(level, near, owner);
            if (g != null && (best == null || g.timestamp() > best.timestamp())) best = g;
        }
        return best;
    }

    /** The grave at {@code pos}, or null. */
    @Nullable
    public static Grave at(ServerLevel level, BlockPos pos) {
        for (Source s : sources()) {
            Grave g = s.at(level, pos);
            if (g != null) return g;
        }
        return null;
    }

    private Graves() {}
}
