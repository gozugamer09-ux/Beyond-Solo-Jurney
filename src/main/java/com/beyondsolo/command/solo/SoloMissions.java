package com.beyondsolo.command.solo;

import com.beyondsolo.quest.Quest;
import com.beyondsolo.quest.QuestCategory;
import com.beyondsolo.quest.QuestData;
import com.beyondsolo.quest.QuestEngine;
import com.beyondsolo.quest.QuestTemplate;
import com.beyondsolo.quest.QuestTestAccess;
import com.beyondsolo.quest.mission.Mission;
import com.beyondsolo.quest.mission.Missions;
import com.beyondsolo.system.PlayerRank;
import com.beyondsolo.system.SystemAPI;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.stream.Stream;

/**
 * The System's missions board ({@code quest.mission.Missions}):
 * <pre>
 * /solo mission list [player]              the board for the player: every rank's missions, done, taken, open or locked
 * /solo mission take &lt;id&gt; [players]        takes a mission as the MISSIONS page does (their rank, three at once)
 * /solo mission done &lt;id&gt;|all [players]    finishes a mission with its rewards (taking it first, whatever their rank);
 *                                          all: every mission marked done, the last one played, so the title comes
 * /solo mission tell [players]             the System tells of their rank's missions again
 * /solo mission reset [players]            the board as new: taken missions dropped, done ones forgotten, nothing told
 * </pre>
 * What the board keeps lives in the quest log, so {@code /solo wipe} clears it with the log.
 */
final class SoloMissions {
    static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("mission")
                .then(Solo.target(Commands.literal("list"), (ctx, p) -> list(p)))
                .then(Commands.literal("take")
                        .then(Solo.targets(missionArg(false), (ctx, p) -> take(p, StringArgumentType.getString(ctx, "mission")))))
                .then(Commands.literal("done")
                        .then(Solo.targets(missionArg(true), (ctx, p) -> done(p, StringArgumentType.getString(ctx, "mission")))))
                .then(Solo.targets(Commands.literal("tell"), (ctx, p) -> {
                    Solo.needEvaluated(p);
                    Missions.announce(p, QuestEngine.data(p).mark(Missions.TOLD) <= 0);
                    return Solo.t("mission.told", p.getDisplayName(), SystemAPI.get(p).rank().displayName());
                }))
                .then(Solo.targets(Commands.literal("reset"), (ctx, p) -> reset(p))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> missionArg(boolean all) {
        return Solo.word("mission", () -> Stream.concat(Missions.all().stream().map(Mission::id), all ? Stream.of("all") : Stream.empty()));
    }

    private static Mission mission(String id) throws CommandSyntaxException {
        Mission m = Missions.byId(id);
        if (m == null) throw Solo.error("unknown_mission", id);
        return m;
    }

    private static Component list(ServerPlayer p) {
        QuestData data = QuestEngine.data(p);
        PlayerRank rank = SystemAPI.get(p).rank();
        MutableComponent out = Solo.t("mission.list", p.getDisplayName(), Missions.done(data), Missions.all().size(),
                Missions.taken(data), Missions.MAX_TAKEN);
        for (PlayerRank r : PlayerRank.values()) {
            boolean open = Missions.open(rank, r);
            out.append(Component.literal("\n" + r.name() + ": ").withStyle(open ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY));
            List<Mission> board = Missions.of(r);
            for (int i = 0; i < board.size(); i++) {
                Mission m = board.get(i);
                ChatFormatting style = data.hasFinished(m.template()) ? ChatFormatting.GREEN
                        : data.has(m.template()) ? ChatFormatting.GOLD : open ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY;
                Quest q = Missions.quest(data, m);
                String shown = m.id() + (q != null && !q.objectives().isEmpty() ? " " + q.objectives().get(0).progress() + "/" + q.objectives().get(0).required() : "");
                out.append(Component.literal(shown).withStyle(style));
                if (i < board.size() - 1) out.append(Component.literal(", ").withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        return out;
    }

    private static Component take(ServerPlayer p, String id) throws CommandSyntaxException {
        Mission m = mission(id);
        Missions.Answer a = Missions.take(p, id);
        if (a != Missions.Answer.TAKEN) throw Solo.error("mission_refused", p.getDisplayName(), m.title(),
                Component.translatable("missions.beyondsolo.refused." + a.key(), Missions.MAX_TAKEN));
        return Solo.t("mission.taken", p.getDisplayName(), m.title());
    }

    private static Component done(ServerPlayer p, String id) throws CommandSyntaxException {
        Solo.needEvaluated(p);
        if (id.equals("all")) {
            Mission last = null;
            for (Mission m : Missions.all()) {
                if (QuestEngine.data(p).hasFinished(m.template())) continue;
                if (last != null) quietlyDone(p, last);
                last = m;
            }
            if (last == null) throw Solo.error("missions_all_done", p.getDisplayName());
            finish(p, last);
            return Solo.t("mission.all_done", p.getDisplayName(), Missions.all().size());
        }
        Mission m = mission(id);
        if (QuestEngine.data(p).hasFinished(m.template())) throw Solo.error("mission_done_already", p.getDisplayName(), m.title());
        finish(p, m);
        return Solo.t("mission.done", p.getDisplayName(), m.title());
    }

    /** Plays a mission to its end: taken (whatever the board would say), its goal filled, its rewards paid. */
    private static void finish(ServerPlayer p, Mission m) throws CommandSyntaxException {
        QuestData data = QuestEngine.data(p);
        Quest q = Missions.quest(data, m);
        if (q == null) q = QuestEngine.start(p, m.template(), QuestTemplate.Context.NONE);
        if (q == null) throw Solo.error("quest_cannot_start", m.template());
        if (q.status() == Quest.Status.ACTIVE) QuestTestAccess.addProgress(p, q, Integer.MAX_VALUE / 2);
    }

    /** Marks a mission done without playing it (no rewards, no moment on screen). */
    private static void quietlyDone(ServerPlayer p, Mission m) {
        Quest q = Missions.quest(QuestEngine.data(p), m);
        if (q != null) QuestEngine.drop(p, q);
        QuestTestAccess.markFinished(p, m.template());
    }

    private static Component reset(ServerPlayer p) {
        QuestData data = QuestEngine.data(p);
        int dropped = 0, forgotten = 0;
        for (Quest q : List.copyOf(data.all())) {
            if (q.category() != QuestCategory.MISSION) continue;
            QuestEngine.drop(p, q);
            dropped++;
        }
        for (Mission m : Missions.all()) {
            if (!data.hasFinished(m.template())) continue;
            QuestTestAccess.forget(p, m.template());
            forgotten++;
        }
        data.setMark(Missions.SEEN, 0);
        data.setMark(Missions.TOLD, 0);
        QuestEngine.sync(p);
        return Solo.t("mission.reset", p.getDisplayName(), dropped, forgotten);
    }

    private SoloMissions() {}
}
