package com.beyondsolo.quest.mission;

import com.beyondsolo.chronicle.title.PerkLine;
import com.beyondsolo.chronicle.title.TitleCategory;
import com.beyondsolo.chronicle.title.TitleDef;
import com.beyondsolo.chronicle.title.TitlePerk;
import com.beyondsolo.chronicle.title.TitleTier;
import com.beyondsolo.chronicle.title.Titles;
import com.beyondsolo.network.MissionPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.List;

/**
 * Registers the System's missions board ({@link Missions}): the missions' quest templates, the MISSIONS page's message
 * and the title for finishing the board. Nothing of its own is kept on the hunter: what they took and finished lives in
 * the quest log, so {@code /solo wipe} clears it with the log. Lang lives in {@code assets/beyondsolo_missions/lang}.
 * Called once from the mod constructor.
 */
public final class MissionModule {
    public static void init(IEventBus modBus) {
        Missions.registerTemplates();
        modBus.addListener(MissionModule::payloads);
        Titles.register(new TitleDef("every_door", TitleCategory.SYSTEM, TitleTier.EPIC, null, 0,
                List.of(new PerkLine(TitlePerk.XP, 0.04f), new PerkLine(TitlePerk.GOLD, 0.04f)), false));
    }

    private static void payloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToServer(MissionPayload.TYPE, MissionPayload.STREAM_CODEC, (payload, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer p)) return;
            switch (payload.action()) {
                case MissionPayload.TAKE -> Missions.takeAsked(p, payload.mission());
                case MissionPayload.SEEN -> Missions.seen(p, payload.tier());
                default -> {}
            }
        }));
    }

    private MissionModule() {}
}
