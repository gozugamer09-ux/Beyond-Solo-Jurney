package com.beyondsolo.network;

import com.beyondsolo.BeyondSolo;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/**
 * Client -> server: a button on the DUELS page ({@code duel.PlayerDuels}). {@code target} is the hunter the action is
 * about (the one to challenge, the challenger to answer); unused for the rest. The server checks everything again.
 */
public record DuelActionPayload(int action, UUID target) implements CustomPacketPayload {
    public static final int CHALLENGE = 0, ACCEPT = 1, DECLINE = 2, CANCEL = 3, YIELD = 4, REFRESH = 5;

    public static final Type<DuelActionPayload> TYPE = new Type<>(BeyondSolo.id("duel_action"));
    public static final StreamCodec<ByteBuf, DuelActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DuelActionPayload::action,
            UUIDUtil.STREAM_CODEC, DuelActionPayload::target,
            DuelActionPayload::new);

    public static DuelActionPayload of(int action) {
        return new DuelActionPayload(action, new UUID(0, 0));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
