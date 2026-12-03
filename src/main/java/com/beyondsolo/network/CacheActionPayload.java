package com.beyondsolo.network;

import com.beyondsolo.BeyondSolo;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;

/**
 * Client -> server: take or sell some of a reward cache's loot from its window.
 *
 * @param pos     the cache
 * @param version the loot's version the picks were made on ({@link CacheLootPayload#version})
 * @param action  {@link #TAKE} or {@link #SELL} the picked stacks, or {@link #TAKE_ALL}
 * @param picks   the picked stacks' places in the loot
 */
public record CacheActionPayload(BlockPos pos, int version, int action, List<Integer> picks) implements CustomPacketPayload {
    public static final int TAKE = 0, SELL = 1, TAKE_ALL = 2;

    public static final Type<CacheActionPayload> TYPE = new Type<>(BeyondSolo.id("cache_action"));
    public static final StreamCodec<ByteBuf, CacheActionPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, CacheActionPayload::pos,
            ByteBufCodecs.VAR_INT, CacheActionPayload::version,
            ByteBufCodecs.VAR_INT, CacheActionPayload::action,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(256)), CacheActionPayload::picks,
            CacheActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
