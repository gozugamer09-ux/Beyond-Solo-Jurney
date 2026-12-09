package com.beyondsolo.economy;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.registry.ModComponents;
import com.beyondsolo.system.SystemAPI;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

import java.util.Objects;

/**
 * The shop's auto-sell box (Yordan, 2026-12-09): a stack dropped into it ({@link AutoSellMenu}) is sold to the System at
 * once and the box keeps its kind, the item and its grade; from then on every one the hunter picks up is sold straight
 * off the ground (even with a full inventory) at the shop's price ({@link SellPrices}). Clicking a kind in the box takes
 * it out. What the System pays nothing for is refused, and refined gear is never sold on its own.
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class AutoSell {
    /** Kinds the box holds (three rows). */
    public static final int SLOTS = 27;

    /** Whether a stack can go in the box: the System pays for it, and it is not refined gear. */
    public static boolean sellable(ItemStack stack) {
        return SellPrices.each(stack) > 0 && com.beyondsolo.gear.Enhancement.level(stack) <= 0;
    }

    /** The same kind: the same item and grade (rolled stats, wear and the rest don't matter). */
    public static boolean same(ItemStack kind, ItemStack stack) {
        return !kind.isEmpty() && !stack.isEmpty() && ItemStack.isSameItem(kind, stack)
                && Objects.equals(kind.get(ModComponents.GRADE.get()), stack.get(ModComponents.GRADE.get()));
    }

    /** Whether this hunter's box holds the stack's kind. */
    public static boolean wanted(Player p, ItemStack stack) {
        for (ItemStack kind : Economy.data(p).autoSell) if (same(kind, stack)) return true;
        return false;
    }

    /** The kinds in the hunter's box, by place (empty places included). */
    public static java.util.List<ItemStack> kinds(Player p) {
        return java.util.Collections.unmodifiableList(Economy.data(p).autoSell);
    }

    /** Empties the box (/solo reset autosell). */
    public static void clear(Player p) {
        Economy.data(p).autoSell.replaceAll(s -> ItemStack.EMPTY);
    }

    /** Opens the box. Only for hunters who have the System. */
    public static boolean open(ServerPlayer player) {
        if (!SystemAPI.hasSystem(player)) return false;
        Economy.sync(player);
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new AutoSellMenu(id, inv, Economy.data(player)),
                Component.translatable("shop.beyondsolo.autosell")));
        return true;
    }

    /** Pays the hunter for the stack (it is left as it is: the caller takes it away). Returns the gold. */
    static long pay(ServerPlayer p, ItemStack stack, boolean sound) {
        long worth = SellPrices.of(stack);
        if (worth <= 0) return 0;
        Economy.add(p, worth, Economy.Reason.SALE);
        if (sound) p.level().playSound(null, p.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.6f, 1.8f);
        return worth;
    }

    /** A kind in the box is picked up: it is sold where it lies, and flies to the hunter as if picked up. */
    @SubscribeEvent
    static void onPickup(ItemEntityPickupEvent.Pre event) {
        if (!(event.getPlayer() instanceof ServerPlayer p) || event.canPickup().isFalse()) return;
        ItemEntity item = event.getItemEntity();
        // only what the hunter could pick up right now (the touch comes every tick, the delay and an owner included)
        if (item.isRemoved() || item.hasPickUpDelay() || item.getTarget() != null && !item.getTarget().equals(p.getUUID())) return;
        ItemStack stack = item.getItem();
        if (!wanted(p, stack) || !sellable(stack) || !SystemAPI.hasSystem(p)) return;
        int n = stack.getCount();
        if (pay(p, stack, false) <= 0) return;
        event.setCanPickup(TriState.FALSE);
        p.take(item, n);
        p.awardStat(Stats.ITEM_PICKED_UP.get(stack.getItem()), n);
        item.discard();
    }

    private AutoSell() {}
}
