package com.beyondsolo.economy;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The auto-sell box's window ({@link AutoSell}): the box's {@link AutoSell#SLOTS} kinds and the hunter's inventory, laid
 * out as the storage window is. A stack dropped on the box (or shift-clicked from the inventory) is sold and its kind
 * kept; a click on a kind takes it out. The kinds are never items the hunter can take: they only show what sells.
 */
public class AutoSellMenu extends AbstractContainerMenu {
    public static final int COLS = 9;
    public static final int ROWS = AutoSell.SLOTS / COLS;
    public static final int BOX_X = StorageMenu.STORAGE_X;
    public static final int BOX_Y = StorageMenu.STORAGE_Y;

    private final Container box;
    /** Why the last drop was refused (a lang key, null after a sale) and the game time it was, for the window to say. */
    public String refused;
    public long refusedAt;

    /** Client side. */
    public AutoSellMenu(int id, Inventory inv) {
        this(id, inv, new SimpleContainer(AutoSell.SLOTS));
    }

    /** Server side: the box shows the hunter's kinds and every change goes back into them. */
    public AutoSellMenu(int id, Inventory inv, HunterData hunter) {
        this(id, inv, view(hunter));
    }

    private static Container view(HunterData hunter) {
        SimpleContainer view = new SimpleContainer(AutoSell.SLOTS);
        for (int i = 0; i < AutoSell.SLOTS; i++) view.setItem(i, hunter.autoSell.get(i).copy());
        view.addListener(c -> {
            for (int i = 0; i < AutoSell.SLOTS; i++) hunter.autoSell.set(i, c.getItem(i).copy());
        });
        return view;
    }

    private AutoSellMenu(int id, Inventory inv, Container box) {
        super(EconomyModule.AUTO_SELL_MENU.get(), id);
        this.box = box;
        for (int r = 0; r < ROWS; r++)
            for (int c = 0; c < COLS; c++)
                addSlot(new KindSlot(box, c + r * COLS, BOX_X + c * 18, BOX_Y + r * 18));
        for (int r = 0; r < 3; r++)
            for (int c = 0; c < 9; c++)
                addSlot(new Slot(inv, 9 + c + r * 9, StorageMenu.INV_X + c * 18, StorageMenu.INV_Y + r * 18));
        for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c, StorageMenu.INV_X + c * 18, StorageMenu.HOTBAR_Y));
    }

    /** How many kinds the box holds. */
    public int kinds() {
        int n = 0;
        for (int i = 0; i < AutoSell.SLOTS; i++) if (!box.getItem(i).isEmpty()) n++;
        return n;
    }

    /**
     * The box's own clicks: a stack dropped on it is sold and its kind kept there (or where it already is); an empty
     * click (or a shift-click) on a kind takes it out; nothing else (drags, swaps, throws) touches it. Run on both sides,
     * so the window's guess matches; only the server pays.
     */
    @Override
    public void clicked(int slotId, int button, ClickType type, Player player) {
        if (slotId < 0 || slotId >= AutoSell.SLOTS) {
            super.clicked(slotId, button, type, player);
            return;
        }
        if (type != ClickType.PICKUP && type != ClickType.QUICK_MOVE) return;
        ItemStack carried = getCarried();
        if (type == ClickType.PICKUP && !carried.isEmpty()) {
            if (sell(player, carried, slotId)) setCarried(ItemStack.EMPTY);
            return;
        }
        if (!box.getItem(slotId).isEmpty()) box.setItem(slotId, ItemStack.EMPTY);
    }

    /** Shift-click in the inventory: the stack is sold and its kind kept, if the box has room for it. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < AutoSell.SLOTS || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (slot.hasItem() && sell(player, slot.getItem(), -1)) slot.set(ItemStack.EMPTY);
        return ItemStack.EMPTY;
    }

    /**
     * Sells the stack (it is the caller's to take away) and keeps its kind: where it already is, else in {@code at} (-1:
     * the first free place). Refused, with a word why, if the System pays nothing for it or the box is full.
     */
    private boolean sell(Player player, ItemStack stack, int at) {
        if (!AutoSell.sellable(stack)) return refuse(player, "shop.beyondsolo.autosell.worthless");
        int place = -1;
        for (int i = 0; i < AutoSell.SLOTS && place < 0; i++) if (AutoSell.same(box.getItem(i), stack)) place = i;
        if (place < 0) {
            if (at < 0) {
                for (int i = 0; i < AutoSell.SLOTS && at < 0; i++) if (box.getItem(i).isEmpty()) at = i;
                if (at < 0) return refuse(player, "shop.beyondsolo.autosell.full");
            }
            box.setItem(at, stack.copyWithCount(1));
        }
        if (player instanceof ServerPlayer sp) AutoSell.pay(sp, stack, true);
        refused = null;
        return true;
    }

    /** Kept on the menu (both sides) rather than said on the action bar, which the open window covers. */
    private boolean refuse(Player player, String why) {
        refused = why;
        refusedAt = player.level().getGameTime();
        return false;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != box;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.isAlive();
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer sp) Economy.sync(sp);
    }

    /** A place in the box: shows a kind, never taken or filled by the usual clicks ({@link #clicked} does it). */
    private static final class KindSlot extends Slot {
        KindSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }
    }
}
