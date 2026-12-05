package com.beyondsolo.duel;

import com.beyondsolo.BeyondSolo;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.UUID;

/**
 * {@code /duel}: everything the DUELS page does, for everyone (hunters the System has not bound to yet have no System
 * window, so this and the buttons in chat are how they duel). No permission needed.
 * <pre>
 * /duel                       the record and the challenges standing, with buttons
 * /duel challenge &lt;player&gt;    challenge a hunter within reach
 * /duel accept|decline [name] answer a challenge (the newest without a name)
 * /duel cancel                take back the challenge you have out
 * /duel yield                 give up the duel under way
 * </pre>
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class DuelCommand {
    private static final SuggestionProvider<CommandSourceStack> CHALLENGERS = (ctx, b) -> {
        ServerPlayer p = ctx.getSource().getPlayer();
        return SharedSuggestionProvider.suggest(p == null ? List.of() : PlayerDuels.challengerNames(p), b);
    };

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("duel")
                .executes(DuelCommand::status)
                .then(Commands.literal("challenge").then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> run(ctx, PlayerDuels.challenge(me(ctx), EntityArgument.getPlayer(ctx, "player"))))))
                .then(Commands.literal("accept")
                        .executes(ctx -> run(ctx, PlayerDuels.accept(me(ctx), null)))
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CHALLENGERS)
                                .executes(ctx -> run(ctx, PlayerDuels.accept(me(ctx), challenger(ctx))))))
                .then(Commands.literal("decline")
                        .executes(ctx -> run(ctx, PlayerDuels.decline(me(ctx), null)))
                        .then(Commands.argument("name", StringArgumentType.word()).suggests(CHALLENGERS)
                                .executes(ctx -> run(ctx, PlayerDuels.decline(me(ctx), challenger(ctx))))))
                .then(Commands.literal("cancel").executes(ctx -> run(ctx, PlayerDuels.cancel(me(ctx)))))
                .then(Commands.literal("yield").executes(ctx -> run(ctx, PlayerDuels.giveUp(me(ctx))))));
    }

    private static ServerPlayer me(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return ctx.getSource().getPlayerOrException();
    }

    private static int run(CommandContext<CommandSourceStack> ctx, PlayerDuels.Outcome out) {
        // always said (not command feedback, which a server can turn off): for a hunter without the System it is the only answer
        if (out.ok()) ctx.getSource().sendSystemMessage(PlayerDuels.tag().append(out.message().copy().withStyle(ChatFormatting.GRAY)));
        else ctx.getSource().sendFailure(out.message());
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p != null) PlayerDuels.syncPage(p, null);
        return out.ok() ? 1 : 0;
    }

    /** Who challenged the player by the name typed, or an id that is nobody's. */
    private static UUID challenger(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        UUID id = PlayerDuels.challengerNamed(me(ctx), StringArgumentType.getString(ctx, "name"));
        return id == null ? new UUID(-1, -1) : id;
    }

    /** The record, the challenges standing (with buttons), the duel under way, and how to challenge someone. */
    private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer me = me(ctx);
        PvpRecord r = PlayerDuels.record(me);
        ctx.getSource().sendSystemMessage(PlayerDuels.tag().append(PlayerDuels.t("status.record", r.wins, r.losses, r.draws, r.streak, r.best)
                .copy().withStyle(ChatFormatting.WHITE)));
        for (String from : PlayerDuels.challengerNames(me)) {
            ctx.getSource().sendSystemMessage(Component.literal("  ")
                    .append(PlayerDuels.t("status.challenge", PlayerDuels.name(from)).copy().withStyle(ChatFormatting.GRAY))
                    .append(" ").append(PlayerDuels.button("accept", ChatFormatting.GREEN, "/duel accept " + from))
                    .append(" ").append(PlayerDuels.button("decline", ChatFormatting.RED, "/duel decline " + from)));
        }
        PlayerDuel d = PlayerDuels.running(me.getUUID());
        MutableComponent foot;
        if (d != null && d.phase != Duel.Phase.OVER) {
            foot = PlayerDuels.t("status.fighting", PlayerDuels.name(d.name(d.other(me.getUUID())))).copy().withStyle(ChatFormatting.GRAY)
                    .append(" ").append(PlayerDuels.button("yield", ChatFormatting.RED, "/duel yield"));
        } else {
            foot = PlayerDuels.t("status.hint", (int) PlayerDuels.REACH).copy().withStyle(ChatFormatting.DARK_GRAY);
            if (PlayerDuels.outName(me) != null) {
                foot = PlayerDuels.t("status.out", PlayerDuels.name(PlayerDuels.outName(me))).copy().withStyle(ChatFormatting.GRAY)
                        .append(" ").append(PlayerDuels.button("cancel", ChatFormatting.RED, "/duel cancel"));
            }
        }
        ctx.getSource().sendSystemMessage(Component.literal("  ").append(foot));
        return 1;
    }

    private DuelCommand() {}
}
