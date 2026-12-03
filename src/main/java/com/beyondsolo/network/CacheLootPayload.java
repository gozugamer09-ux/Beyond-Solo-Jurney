package com.beyondsolo.network;

import com.beyondsolo.BeyondSolo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Server -> client: what a reward cache still holds, for its loot window ({@code client.gate.CacheScreen}).
 *
 * @param pos     the cache
 * @param version how many times its loot has changed (an action names the one it was made on)
 * @param mode    {@link #OPEN} the window, {@link #UPDATE} it if it is open, or {@link #CLOSE} it (the cache is empty)
 * @param rank    the cache's rank tier, E..S = 0..5
 * @param look    0 a gate's, 1 a hidden chamber's, 2 a red gate's
 * @param loot    the stacks, in order
 */
public record CacheLootPayload(BlockPos pos, int version, int mode, int rank, int look, List<ItemStack> loot) implements CustomPacketPayload {
    public static final int OPEN = 0, UPDATE = 1, CLOSE = 2;

    public static final Type<CacheLootPayload> TYPE = new Type<>(BeyondSolo.id("cache_loot"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CacheLootPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, CacheLootPayload::pos,
            ByteBufCodecs.VAR_INT, CacheLootPayload::version,
            ByteBufCodecs.VAR_INT, CacheLootPayload::mode,
            ByteBufCodecs.VAR_INT, CacheLootPayload::rank,
            ByteBufCodecs.VAR_INT, CacheLootPayload::look,
            ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list(256)), CacheLootPayload::loot,
            CacheLootPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
