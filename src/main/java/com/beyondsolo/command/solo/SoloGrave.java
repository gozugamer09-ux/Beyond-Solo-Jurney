package com.beyondsolo.command.solo;

import com.beyondsolo.economy.GraveRecovery;
import com.beyondsolo.economy.Graves;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * A fallen hunter's grave and the System's offer to bring it back ({@code economy.GraveRecovery}):
 * <pre>
 * /solo grave info [player]     their newest grave where they last fell: where it is, what it holds, the open offer
 * /solo grave offer [player]    the System offers again to bring it back, as when they get up
 * /solo grave recover [player]  the System brings it back now, free
 * </pre>
 * Graves are the pack's grave mod's; without one there is never a grave.
 */
final class SoloGrave {
    static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("grave")
                .then(Solo.target(Commands.literal("info"), (ctx, p) -> {
                    Graves.Grave grave = grave(p);
                    GlobalPos last = p.getLastDeathLocation().orElseThrow();
                    return Solo.t(GraveRecovery.openOffer(p) != null ? "grave.info.offered" : "grave.info", p.getDisplayName(),
                            grave.pos().toShortString(), last.dimension().location().toString(), grave.items());
                }))
                .then(Solo.target(Commands.literal("offer"), (ctx, p) -> {
                    Graves.Grave grave = grave(p);
                    GraveRecovery.offer(p, p.getLastDeathLocation().orElseThrow().dimension(), grave);
                    return Solo.t("grave.offered", p.getDisplayName(), grave.pos().toShortString(), GraveRecovery.FEE);
                }))
                .then(Solo.target(Commands.literal("recover"), (ctx, p) -> {
                    Graves.Grave grave = grave(p);
                    ServerLevel level = p.server.getLevel(p.getLastDeathLocation().orElseThrow().dimension());
                    int count = GraveRecovery.recover(p, level, grave, 0);
                    return Solo.t("grave.recovered", p.getDisplayName(), count);
                })));
    }

    /** Their newest grave that still holds something, or the reason there is none. */
    private static Graves.Grave grave(ServerPlayer p) throws CommandSyntaxException {
        if (!Graves.any()) throw Solo.error("no_grave_mod");
        if (p.getLastDeathLocation().isEmpty()) throw Solo.error("never_fell", p.getDisplayName());
        Graves.Grave grave = GraveRecovery.newest(p);
        if (grave == null || grave.items() == 0) throw Solo.error("no_grave", p.getDisplayName());
        return grave;
    }

    private SoloGrave() {}
}
