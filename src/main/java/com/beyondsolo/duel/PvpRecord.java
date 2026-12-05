package com.beyondsolo.duel;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.UnknownNullability;

/**
 * A hunter's duels with other hunters ({@code beyondsolo:pvp_duels}, kept through death, {@link PlayerDuels}): wins,
 * losses and draws, the run of wins they are on and their best one.
 */
public final class PvpRecord implements INBTSerializable<CompoundTag> {
    public int wins, losses, draws, streak, best;

    void won() {
        wins++;
        streak++;
        best = Math.max(best, streak);
    }

    void lost() {
        losses++;
        streak = 0;
    }

    void drew() {
        draws++;
    }

    public int fought() {
        return wins + losses + draws;
    }

    @Override
    public @UnknownNullability CompoundTag serializeNBT(HolderLookup.Provider provider) {
        CompoundTag t = new CompoundTag();
        t.putInt("wins", wins);
        t.putInt("losses", losses);
        t.putInt("draws", draws);
        t.putInt("streak", streak);
        t.putInt("best", best);
        return t;
    }

    @Override
    public void deserializeNBT(HolderLookup.Provider provider, CompoundTag t) {
        wins = t.getInt("wins");
        losses = t.getInt("losses");
        draws = t.getInt("draws");
        streak = t.getInt("streak");
        best = t.getInt("best");
    }
}
