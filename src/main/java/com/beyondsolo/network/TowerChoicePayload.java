package com.beyondsolo.network;

import com.beyondsolo.BeyondSolo;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;

/**
 * Server -> client: a choice the System puts to the hunter between two floors of the Crimson Citadel, a pick of three
 * blessings or the doors on to the next floor. The answer goes back as a {@link TowerActionPayload} ({@code PICK_BLESSING}
 * or {@code PICK_DOOR}, its arg {@code seq << 3 | index}); the server checks it against what it offered.
 *
 * @param kind    {@link #BLESSINGS} or {@link #DOORS} ({@link #NONE}: nothing is asked any more)
 * @param seq     which offer this is (a pick from an older window is ignored)
 * @param floor   the floor just won
 * @param options four numbers an option: a blessing's ordinal, its rank once taken, its most ranks, 0; or a door's kind,
 *                twist, floors climbed and reward ({@code TowerFloors} ordinals)
 */
public record TowerChoicePayload(int kind, int seq, int floor, List<Integer> options) implements CustomPacketPayload {
    public static final int NONE = 0;
    public static final int BLESSINGS = 1;
    public static final int DOORS = 2;
    /** Numbers per option. */
    public static final int STRIDE = 4;

    public static final Type<TowerChoicePayload> TYPE = new Type<>(BeyondSolo.id("tower_choice"));
    public static final StreamCodec<ByteBuf, TowerChoicePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, TowerChoicePayload::kind,
            ByteBufCodecs.VAR_INT, TowerChoicePayload::seq,
            ByteBufCodecs.VAR_INT, TowerChoicePayload::floor,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(16)), TowerChoicePayload::options,
            TowerChoicePayload::new);

    public int count() {
        return options.size() / STRIDE;
    }

    /** Number {@code n} (0..3) of option {@code i}. */
    public int get(int i, int n) {
        int at = i * STRIDE + n;
        return at < options.size() ? options.get(at) : 0;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
