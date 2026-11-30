package com.beyondsolo.network;

import com.beyondsolo.BeyondSolo;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client -> server: the MISSIONS page of the System window ({@code quest.mission.Missions}). TAKE takes the mission
 * named; SEEN says the hunter has looked at the board up to rank tier {@code tier} (the page's badge stops counting it).
 */
public record MissionPayload(int action, String mission, int tier) implements CustomPacketPayload {
    public static final int TAKE = 0;
    public static final int SEEN = 1;

    public static final Type<MissionPayload> TYPE = new Type<>(BeyondSolo.id("mission"));
    public static final StreamCodec<ByteBuf, MissionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, MissionPayload::action,
            ByteBufCodecs.stringUtf8(64), MissionPayload::mission,
            ByteBufCodecs.VAR_INT, MissionPayload::tier,
            MissionPayload::new);

    public static MissionPayload take(String mission) {
        return new MissionPayload(TAKE, mission, 0);
    }

    public static MissionPayload seen(int tier) {
        return new MissionPayload(SEEN, "", tier);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
