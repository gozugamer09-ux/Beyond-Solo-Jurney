package com.beyondsolo.network;

import com.beyondsolo.BeyondSolo;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client -> server: something asked of the GEAR page. */
public record GearActionPayload(int action) implements CustomPacketPayload {
    /** Open the GEAR page (the inventory key, or its page in the System window). */
    public static final int OPEN = 0;

    public static final Type<GearActionPayload> TYPE = new Type<>(BeyondSolo.id("gear_action"));
    public static final StreamCodec<ByteBuf, GearActionPayload> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(GearActionPayload::new, GearActionPayload::action);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
