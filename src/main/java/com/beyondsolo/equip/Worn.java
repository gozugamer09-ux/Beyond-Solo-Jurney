package com.beyondsolo.equip;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What a player wears in the Curios slots (the GEAR page's accessory column, and any other mod's curios): read, put on
 * and taken off for the commands and the tests. The GEAR page itself moves stacks through its menu's slots.
 */
public final class Worn {
    /** One worn stack: the Curios slot it sits in ({@code ring}) and which of that slot's places ({@code 0}, {@code 1}). */
    public record Entry(String slot, int index, ItemStack stack) {}

    /** Every stack worn in a Curios slot, in the slots' order. */
    public static List<Entry> all(Player player) {
        List<Entry> out = new ArrayList<>();
        CuriosApi.getCuriosInventory(player).ifPresent(inv -> {
            for (Map.Entry<String, ICurioStacksHandler> e : inv.getCurios().entrySet()) {
                IDynamicStackHandler stacks = e.getValue().getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    ItemStack stack = stacks.getStackInSlot(i);
                    if (!stack.isEmpty()) out.add(new Entry(e.getKey(), i, stack));
                }
            }
        });
        return out;
    }

    /** How many places the player has in a Curios slot ({@code ring}: 2). */
    public static int places(Player player, String slot) {
        return CuriosApi.getCuriosInventory(player).flatMap(inv -> inv.getStacksHandler(slot)).map(ICurioStacksHandler::getSlots).orElse(0);
    }

    /** The stack in a place of a Curios slot (empty when there is no such place). */
    public static ItemStack get(Player player, String slot, int index) {
        return CuriosApi.getCuriosInventory(player).flatMap(inv -> inv.getStacksHandler(slot))
                .map(h -> index < h.getSlots() ? h.getStacks().getStackInSlot(index) : ItemStack.EMPTY).orElse(ItemStack.EMPTY);
    }

    /**
     * Puts the stack on in the first empty place of its accessory's slot, as the commands do (no level check: a piece the
     * level is too low for is worn but adds nothing). Returns whether it went on.
     */
    public static boolean putOn(Player player, ItemStack stack) {
        if (!(stack.getItem() instanceof AccessoryItem item)) return false;
        return CuriosApi.getCuriosInventory(player).flatMap(inv -> inv.getStacksHandler(item.kind().slot)).map(h -> {
            IDynamicStackHandler stacks = h.getStacks();
            for (int i = 0; i < stacks.getSlots(); i++) {
                if (stacks.getStackInSlot(i).isEmpty()) {
                    stacks.setStackInSlot(i, stack.copy());
                    return true;
                }
            }
            return false;
        }).orElse(false);
    }

    /** Takes everything off every Curios slot (cosmetic ones too) and returns it. */
    public static List<ItemStack> takeAll(Player player) {
        List<ItemStack> out = new ArrayList<>();
        CuriosApi.getCuriosInventory(player).ifPresent(inv -> {
            for (ICurioStacksHandler h : inv.getCurios().values()) {
                for (IDynamicStackHandler stacks : List.of(h.getStacks(), h.getCosmeticStacks())) {
                    for (int i = 0; i < stacks.getSlots(); i++) {
                        ItemStack stack = stacks.getStackInSlot(i);
                        if (stack.isEmpty()) continue;
                        out.add(stack.copy());
                        stacks.setStackInSlot(i, ItemStack.EMPTY);
                    }
                }
            }
        });
        return out;
    }

    private Worn() {}
}
