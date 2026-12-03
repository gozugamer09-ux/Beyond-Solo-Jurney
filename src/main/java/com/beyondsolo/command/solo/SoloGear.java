package com.beyondsolo.command.solo;

import com.beyondsolo.equip.AccessoryItem;
import com.beyondsolo.equip.AccessoryKind;
import com.beyondsolo.equip.AccessoryRolls;
import com.beyondsolo.equip.AccessoryStats;
import com.beyondsolo.equip.AccessoryStatsSync;
import com.beyondsolo.equip.GearMenu;
import com.beyondsolo.equip.Relic;
import com.beyondsolo.equip.Worn;
import com.beyondsolo.gate.GateLoot;
import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemAPI;
import com.beyondsolo.system.SystemData;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * The GEAR page and its accessories ({@code com.beyondsolo.equip}):
 * <pre>
 * /solo gear give &lt;kind&gt;|set [grade] [stat] [players]   a piece (set: one for each of the eight places, any design),
 *                                                     rolled at the grade (left out: as a gate of the player's rank
 *                                                     rolls it), with the main stat named (left out: any of the five;
 *                                                     cloaks and gloves have none)
 * /solo gear relic &lt;id&gt;|all [players]                a relic, rolled (all: one of each of the sixteen)
 * /solo gear wear &lt;grade&gt; [stat] [players]           fills every empty place with a fresh piece of the grade, any design
 * /solo gear info [player]                           what the player wears, the stat points it adds and what counts
 * /solo gear strip [players]                         takes everything off the accessory places, into the inventory
 * /solo gear open [player]                           opens the GEAR page for the player
 * </pre>
 * Worn accessories sit in Curios' slots; the stat points they add are part of the System's data, so /solo wipe
 * clears them with it ({@code wipe all} takes the accessories off too, with everything else carried).
 */
final class SoloGear {
    /** The eight places (by their Curios slot), in the order the GEAR page lists them. */
    static final List<String> SET = List.of("necklace", "earring", "earring", "ring", "ring", "bracelet", "back", "hands");

    static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("gear")
                .then(Commands.literal("give").then(give()))
                .then(Commands.literal("relic").then(Solo.targets(Solo.word("relic",
                        () -> Stream.concat(Arrays.stream(Relic.values()).map(Relic::id), Stream.of("all"))), SoloGear::relic)))
                .then(wear())
                .then(Solo.target(Commands.literal("info"), (ctx, p) -> info(p)))
                .then(Solo.targets(Commands.literal("strip"), (ctx, p) -> strip(p)))
                .then(Solo.target(Commands.literal("open"), (ctx, p) -> {
                    GearMenu.open(p);
                    return Solo.t("gear.opened", p.getDisplayName());
                })));
    }

    private static List<ItemGrade> grades() {
        return Arrays.stream(ItemGrade.values()).filter(g -> !g.atLeast(ItemGrade.MONARCH)).toList();
    }

    // ---------------------------------------------------------------- give

    /** {@code <kind>|set [grade] [stat] [players]}: the grades and stats are words of their own, so they never take a player's place. */
    private static RequiredArgumentBuilder<CommandSourceStack, String> give() {
        RequiredArgumentBuilder<CommandSourceStack, String> kind = Solo.word("kind",
                () -> Stream.concat(Arrays.stream(AccessoryKind.values()).map(AccessoryKind::id), Stream.of("set")));
        for (ItemGrade g : grades()) {
            LiteralArgumentBuilder<CommandSourceStack> grade = Commands.literal(g.getSerializedName());
            for (Stat s : Stat.values()) grade.then(Solo.targets(Commands.literal(s.key()), (ctx, p) -> give(ctx, p, g, s)));
            kind.then(Solo.targets(grade, (ctx, p) -> give(ctx, p, g, null)));
        }
        return Solo.targets(kind, (ctx, p) -> give(ctx, p, null, null));
    }

    private static Component give(CommandContext<CommandSourceStack> ctx, ServerPlayer p, @Nullable ItemGrade grade, @Nullable Stat main)
            throws CommandSyntaxException {
        String name = StringArgumentType.getString(ctx, "kind");
        List<AccessoryKind> kinds = new ArrayList<>();
        if (name.equalsIgnoreCase("set")) {
            for (String slot : SET) kinds.add(anyDesign(slot, p));
        } else {
            AccessoryKind kind = AccessoryKind.byId(name);
            if (kind == null) throw Solo.error("unknown_accessory", name);
            kinds.add(kind);
        }
        ItemGrade g = grade != null ? grade : GateLoot.rollGrade(SystemAPI.get(p).rank().tier(), p.getRandom());
        List<ItemStack> out = new ArrayList<>();
        for (AccessoryKind k : kinds) out.add(AccessoryRolls.create(k, g, main, p.getRandom()));
        SoloGive.hand(p, out);
        return kinds.size() == 1 ? Solo.t("give.done", p.getDisplayName(), 1, out.get(0).getDisplayName())
                : Solo.t("gear.given_set", p.getDisplayName(), AccessoryRolls.clamp(g).displayName());
    }

    // ---------------------------------------------------------------- relics

    /** {@code relic <id>|all [players]}: a relic, rolled (all: one of each). */
    private static Component relic(CommandContext<CommandSourceStack> ctx, ServerPlayer p) throws CommandSyntaxException {
        String name = StringArgumentType.getString(ctx, "relic");
        List<ItemStack> out = new ArrayList<>();
        if (name.equalsIgnoreCase("all")) {
            for (Relic r : Relic.values()) out.add(r.create(p.getRandom()));
        } else {
            Relic r = Relic.byId(name);
            if (r == null) throw Solo.error("unknown_relic", name);
            out.add(r.create(p.getRandom()));
        }
        SoloGive.hand(p, out);
        return out.size() == 1 ? Solo.t("give.done", p.getDisplayName(), 1, out.get(0).getDisplayName())
                : Solo.t("gear.given_relics", p.getDisplayName(), out.size());
    }

    // ---------------------------------------------------------------- wear

    /** {@code wear <grade> [stat] [players]}. */
    private static LiteralArgumentBuilder<CommandSourceStack> wear() {
        LiteralArgumentBuilder<CommandSourceStack> wear = Commands.literal("wear");
        for (ItemGrade g : grades()) {
            LiteralArgumentBuilder<CommandSourceStack> grade = Commands.literal(g.getSerializedName());
            for (Stat s : Stat.values()) grade.then(Solo.targets(Commands.literal(s.key()), (ctx, p) -> wear(p, g, s)));
            wear.then(Solo.targets(grade, (ctx, p) -> wear(p, g, null)));
        }
        return wear;
    }

    private static Component wear(ServerPlayer p, ItemGrade grade, @Nullable Stat main) throws CommandSyntaxException {
        int worn = 0;
        for (String slot : new java.util.LinkedHashSet<>(SET)) {
            int free = 0;
            for (int i = 0; i < Worn.places(p, slot); i++) if (Worn.get(p, slot, i).isEmpty()) free++;
            for (int i = 0; i < free; i++) {
                if (Worn.putOn(p, AccessoryRolls.create(anyDesign(slot, p), grade, main, p.getRandom()))) worn++;
            }
        }
        if (worn == 0) throw Solo.error("accessories_full", p.getDisplayName());
        AccessoryStatsSync.update(p);
        return Solo.t("gear.worn", p.getDisplayName(), worn, AccessoryRolls.clamp(grade).displayName());
    }

    // ---------------------------------------------------------------- info, strip

    private static Component info(ServerPlayer p) {
        AccessoryStatsSync.update(p);
        SystemData d = SystemAPI.get(p);
        List<Worn.Entry> worn = Worn.all(p);
        MutableComponent out = Solo.t("gear.info", p.getDisplayName(), worn.size());
        MutableComponent sum = Component.empty();
        boolean any = false;
        for (Stat s : Stat.values()) {
            if (d.gear(s) <= 0) continue;
            if (any) sum.append(", ");
            sum.append(Component.literal("+" + d.gear(s) + " ")).append(s.displayName());
            any = true;
        }
        out.append("\n").append(Solo.t("gear.info.points", any ? sum : Component.literal("-")).withStyle(ChatFormatting.GOLD));
        for (Worn.Entry e : worn) {
            MutableComponent line = Component.literal("\n  " + e.slot() + " " + (e.index() + 1) + ": ").withStyle(ChatFormatting.GRAY)
                    .append(e.stack().getDisplayName());
            if (e.stack().getItem() instanceof AccessoryItem item) {
                AccessoryStats stats = AccessoryItem.stats(e.stack());
                for (AccessoryStats.Points pt : stats.points()) {
                    line.append(Component.literal(" +" + pt.amount() + " ").withStyle(ChatFormatting.YELLOW)).append(pt.stat().displayName());
                }
                if (!item.wearableBy(p)) {
                    line.append(" ").append(Solo.t("gear.info.too_low", item.requiredLevel()).withStyle(ChatFormatting.RED));
                }
            }
            out.append(line);
        }
        return out;
    }

    private static Component strip(ServerPlayer p) throws CommandSyntaxException {
        List<ItemStack> off = Worn.takeAll(p);
        if (off.isEmpty()) throw Solo.error("nothing_worn", p.getDisplayName());
        SoloGive.hand(p, off);
        AccessoryStatsSync.update(p);
        return Solo.t("gear.stripped", p.getDisplayName(), off.size());
    }

    private static AccessoryKind anyDesign(String slot, ServerPlayer p) {
        List<AccessoryKind> designs = AccessoryKind.forSlot(slot);
        return designs.get(p.getRandom().nextInt(designs.size()));
    }

    private SoloGear() {}
}
