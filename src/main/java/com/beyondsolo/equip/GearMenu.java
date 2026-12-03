package com.beyondsolo.equip;

import com.mojang.datafixers.util.Pair;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.StackedContents;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.inventory.RecipeBookType;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.jetbrains.annotations.Nullable;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

import java.util.Optional;

/**
 * The GEAR page's container: the vanilla inventory's slots (2x2 crafting, armor, inventory, hotbar, off hand), the
 * held weapon, and the eight Curios places (six for jewelry, the cloak and the gloves), which are the player's own
 * Curios slots. Laid out for {@code client.equip.GearScreen} (the System window, 380 x 236).
 *
 * <p>Slot order: 0 crafting result, 1-4 crafting grid, 5-8 armor (head to feet), 9-35 inventory, 36-44 hotbar,
 * 45 off hand: the same numbers as vanilla's inventory, so the recipe book and other mods' helpers find them. Then
 * 46-53 the Curios places (necklace, earring, earring, ring, ring, bracelet, cloak, gloves) and 54 the main hand, which
 * is the selected hotbar slot shown a second time beside the armor.</p>
 *
 * <p>The left column is head, cloak, chest, legs, feet, weapon, off hand; the right one necklace, earring, earring,
 * gloves, ring, ring, bracelet.</p>
 */
public class GearMenu extends RecipeBookMenu<CraftingInput, CraftingRecipe> {
    public static final int RESULT = 0;
    public static final int GRID_START = 1, GRID_END = 5;
    public static final int ARMOR_START = 5, ARMOR_END = 9;
    public static final int INV_START = 9, INV_END = 36;
    public static final int HOTBAR_START = 36, HOTBAR_END = 45;
    public static final int OFFHAND = 45;
    public static final int ACCESSORY_START = 46, ACCESSORY_END = 54;
    public static final int MAINHAND = 54;

    // where the slots sit in the window (top-left of the item; its cell is drawn a pixel further out)
    /** The equipment columns either side of the figure, and the seven rows they share. */
    public static final int LEFT_X = 23, RIGHT_X = 167, ROW_Y = 63, ROW_STEP = 20;
    public static final int INV_X = 201, INV_Y = 125, HOTBAR_Y = INV_Y + 3 * 18 + 4;
    public static final int GRID_X = 291, GRID_Y = 75, RESULT_X = 349, RESULT_Y = 84;

    /** The Curios places in order: their Curios slot and index there, and where each sits (column, row). */
    public static final String[] ACCESSORY_SLOTS = {"necklace", "earring", "earring", "ring", "ring", "bracelet", "back", "hands"};
    public static final int[] ACCESSORY_INDEX = {0, 0, 1, 0, 1, 0, 0, 0};
    private static final boolean[] ACCESSORY_LEFT = {false, false, false, false, false, false, true, false};
    private static final int[] ACCESSORY_ROW = {0, 1, 2, 4, 5, 6, 1, 3};
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** The left column's rows for the armor (head to feet), the weapon and the off hand. */
    private static final int[] ARMOR_ROW = {0, 2, 3, 4};
    private static final int WEAPON_ROW = 5, OFFHAND_ROW = 6;

    private final CraftingContainer craftSlots = new TransientCraftingContainer(this, 2, 2);
    private final ResultContainer resultSlots = new ResultContainer();
    private final Player owner;
    /** The hotbar slot shown as the weapon place. */
    private final int weapon;

    /**
     * Client side, from the server's opening: the weapon place is the hotbar slot the server chose, so both sides show
     * the same one even when the hotbar moved as the page opened; the hand follows it.
     */
    public GearMenu(int id, Inventory inv, @Nullable RegistryFriendlyByteBuf data) {
        this(id, inv, data != null ? Mth.clamp(data.readVarInt(), 0, Inventory.getSelectionSize() - 1) : inv.selected);
        if (data != null && inv.player.level().isClientSide) inv.selected = weapon;
    }

    /** The hotbar slot held as the weapon is the one selected now. */
    public GearMenu(int id, Inventory inv) {
        this(id, inv, inv.selected);
    }

    /** {@code weapon}: the hotbar slot (0-8) the weapon place shows. */
    public GearMenu(int id, Inventory inv, int weapon) {
        super(EquipModule.GEAR_MENU.get(), id);
        this.weapon = weapon;
        this.owner = inv.player;
        addSlot(new ResultSlot(owner, craftSlots, resultSlots, 0, RESULT_X, RESULT_Y));
        for (int r = 0; r < 2; r++) {
            for (int c = 0; c < 2; c++) addSlot(new Slot(craftSlots, c + r * 2, GRID_X + c * 18, GRID_Y + r * 18));
        }
        for (int k = 0; k < 4; k++) addSlot(new GearArmorSlot(inv, owner, ARMOR[k], 39 - k, LEFT_X, ROW_Y + ARMOR_ROW[k] * ROW_STEP));
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 9; c++) addSlot(new Slot(inv, 9 + c + r * 9, INV_X + c * 18, INV_Y + r * 18));
        }
        for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c, INV_X + c * 18, HOTBAR_Y));
        addSlot(new HandSlot(inv, 40, EquipmentSlot.OFFHAND, LEFT_X, ROW_Y + OFFHAND_ROW * ROW_STEP));

        var curios = CuriosApi.getCuriosInventory(owner);
        for (int i = 0; i < ACCESSORY_SLOTS.length; i++) {
            String id2 = ACCESSORY_SLOTS[i];
            int index = ACCESSORY_INDEX[i];
            int x = ACCESSORY_LEFT[i] ? LEFT_X : RIGHT_X;
            int y = ROW_Y + ACCESSORY_ROW[i] * ROW_STEP;
            Optional<IDynamicStackHandler> stacks = curios.flatMap(h -> h.getStacksHandler(id2)).map(ICurioStacksHandler::getStacks);
            if (stacks.isPresent() && index < stacks.get().getSlots()) addSlot(new AccessorySlot(owner, stacks.get(), id2, index, x, y));
            else addSlot(new MissingSlot(x, y));
        }
        // the weapon in hand: the selected hotbar slot, beside the armor
        addSlot(new HandSlot(inv, weapon, EquipmentSlot.MAINHAND, LEFT_X, ROW_Y + WEAPON_ROW * ROW_STEP));
    }

    /** Opens the GEAR page for a player (closing whatever window they had open). */
    public static void open(ServerPlayer player) {
        if (player.isSpectator()) return;
        int weapon = player.getInventory().selected;
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new GearMenu(id, inv, weapon), Component.translatable("screen.beyondsolo.gear")),
                buf -> buf.writeVarInt(weapon));
    }

    public Player owner() {
        return owner;
    }

    /** Is this an accessory slot that exists (the player's Curios slots were found)? */
    public boolean accessoryActive(int index) {
        return slots.get(index) instanceof AccessorySlot;
    }

    // ------------------------------------------------------------------ crafting

    @Override
    public void slotsChanged(Container container) {
        Level level = owner.level();
        if (level.isClientSide || !(owner instanceof ServerPlayer player)) return;
        CraftingInput input = craftSlots.asCraftInput();
        ItemStack result = ItemStack.EMPTY;
        Optional<RecipeHolder<CraftingRecipe>> recipe = level.getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        if (recipe.isPresent() && resultSlots.setRecipeUsed(level, player, recipe.get())) {
            ItemStack made = recipe.get().value().assemble(input, level.registryAccess());
            if (made.isItemEnabled(level.enabledFeatures())) result = made;
        }
        resultSlots.setItem(0, result);
        setRemoteSlot(0, result);
        player.connection.send(new ClientboundContainerSetSlotPacket(containerId, incrementStateId(), 0, result));
    }

    @Override
    public void fillCraftSlotsStackedContents(StackedContents contents) {
        craftSlots.fillStackedContents(contents);
    }

    @Override
    public void clearCraftingContent() {
        resultSlots.clearContent();
        craftSlots.clearContent();
    }

    @Override
    public boolean recipeMatches(RecipeHolder<CraftingRecipe> recipe) {
        return recipe.value().matches(craftSlots.asCraftInput(), owner.level());
    }

    @Override
    public int getResultSlotIndex() {
        return RESULT;
    }

    @Override
    public int getGridWidth() {
        return craftSlots.getWidth();
    }

    @Override
    public int getGridHeight() {
        return craftSlots.getHeight();
    }

    @Override
    public int getSize() {
        return 5;
    }

    @Override
    public RecipeBookType getRecipeBookType() {
        return RecipeBookType.CRAFTING;
    }

    @Override
    public boolean shouldMoveToInventory(int slot) {
        return slot != RESULT;
    }

    public CraftingContainer craftSlots() {
        return craftSlots;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        resultSlots.clearContent();
        if (!player.level().isClientSide) clearContainer(player, craftSlots);
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != resultSlots && slot.index != MAINHAND && super.canTakeItemForPickAll(stack, slot);
    }

    /** The main hand is the hotbar slot shown twice: dragging a stack across the window fills it there only. */
    @Override
    public boolean canDragTo(Slot slot) {
        return slot.index != MAINHAND && super.canDragTo(slot);
    }

    // ------------------------------------------------------------------ shift-click

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        EquipmentSlot eq = player.getEquipmentSlotForItem(copy);
        if (index == RESULT) {
            if (!moveItemStackTo(stack, INV_START, HOTBAR_END, true)) return ItemStack.EMPTY;
            slot.onQuickCraft(stack, copy);
        } else if (index == MAINHAND) {
            // the hotbar slot itself: into the inventory above it, never back into the hotbar (it would meet itself)
            if (!moveItemStackTo(stack, INV_START, INV_END, false)) return ItemStack.EMPTY;
        } else if (index < INV_START || index == OFFHAND || index >= ACCESSORY_START) {
            // out of the grid, the armor, the hands and the accessories: into the inventory
            if (!moveItemStackTo(stack, INV_START, HOTBAR_END, false)) return ItemStack.EMPTY;
        } else if (eq.getType() == EquipmentSlot.Type.HUMANOID_ARMOR && !slots.get(armorSlot(eq)).hasItem()) {
            int i = armorSlot(eq);
            if (!moveItemStackTo(stack, i, i + 1, false)) return ItemStack.EMPTY;
        } else if (freeAccessorySlot(stack) >= 0) {
            int i = freeAccessorySlot(stack);
            if (!moveItemStackTo(stack, i, i + 1, false)) return ItemStack.EMPTY;
        } else if (eq == EquipmentSlot.OFFHAND && !slots.get(OFFHAND).hasItem()) {
            if (!moveItemStackTo(stack, OFFHAND, OFFHAND + 1, false)) return ItemStack.EMPTY;
        } else if (index < INV_END) {
            if (!moveItemStackTo(stack, HOTBAR_START, HOTBAR_END, false)) return ItemStack.EMPTY;
        } else if (index < HOTBAR_END) {
            if (!moveItemStackTo(stack, INV_START, INV_END, false)) return ItemStack.EMPTY;
        } else if (!moveItemStackTo(stack, INV_START, HOTBAR_END, false)) {
            return ItemStack.EMPTY;
        }

        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY, copy);
        else slot.setChanged();
        if (stack.getCount() == copy.getCount()) return ItemStack.EMPTY;
        slot.onTake(player, stack);
        if (index == RESULT) player.drop(stack, false);
        return copy;
    }

    private static int armorSlot(EquipmentSlot eq) {
        return ARMOR_START + (3 - eq.getIndex());
    }

    /** The first empty accessory slot this stack can go in, or -1. */
    public int freeAccessorySlot(ItemStack stack) {
        for (int i = ACCESSORY_START; i < ACCESSORY_END; i++) {
            Slot s = slots.get(i);
            if (s instanceof AccessorySlot && !s.hasItem() && s.mayPlace(stack)) return i;
        }
        return -1;
    }

    // ------------------------------------------------------------------ slots

    /** Armor, as in vanilla's inventory (whose slot class is not public). */
    public static class GearArmorSlot extends Slot {
        public final EquipmentSlot slot;
        private final Player owner;

        GearArmorSlot(Container container, Player owner, EquipmentSlot slot, int index, int x, int y) {
            super(container, index, x, y);
            this.owner = owner;
            this.slot = slot;
        }

        @Override
        public void setByPlayer(ItemStack newStack, ItemStack oldStack) {
            owner.onEquipItem(slot, oldStack, newStack);
            super.setByPlayer(newStack, oldStack);
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return stack.canEquip(slot, owner);
        }

        @Override
        public boolean mayPickup(Player player) {
            ItemStack stack = getItem();
            return (stack.isEmpty() || player.isCreative() || !EnchantmentHelper.has(stack, EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE))
                    && super.mayPickup(player);
        }
    }

    /** A hand: the off hand, or the selected hotbar slot as the main hand. */
    public static class HandSlot extends Slot {
        public final EquipmentSlot hand;
        private final Player owner;

        HandSlot(Inventory inv, int index, EquipmentSlot hand, int x, int y) {
            super(inv, index, x, y);
            this.owner = inv.player;
            this.hand = hand;
        }

        @Override
        public void setByPlayer(ItemStack newStack, ItemStack oldStack) {
            owner.onEquipItem(hand, oldStack, newStack);
            super.setByPlayer(newStack, oldStack);
        }
    }

    /** One of the player's Curios slots. Curios checks what may go in (its tag, the level an accessory needs). */
    public static class AccessorySlot extends SlotItemHandler {
        public final String identifier;
        private final Player owner;
        private final SlotContext context;

        AccessorySlot(Player owner, IDynamicStackHandler handler, String identifier, int index, int x, int y) {
            super(handler, index, x, y);
            this.owner = owner;
            this.identifier = identifier;
            this.context = new SlotContext(identifier, owner, index, false, true);
        }

        @Override
        public void setByPlayer(ItemStack newStack, ItemStack oldStack) {
            super.setByPlayer(newStack, oldStack);
            // the clink of putting it on (Curios' own slots do the same)
            if (!owner.level().isClientSide && !newStack.isEmpty() && !ItemStack.matches(newStack, oldStack)) {
                CuriosApi.getCurio(newStack).ifPresent(c -> c.onEquipFromUse(context));
            }
        }

        @Override
        public int getMaxStackSize() {
            return 1;
        }

        @Override
        public int getMaxStackSize(ItemStack stack) {
            return 1;
        }
    }

    /** An accessory slot the player does not have (a pack that took Curios' slot away): shown locked, holds nothing. */
    public static class MissingSlot extends Slot {
        MissingSlot(int x, int y) {
            super(new SimpleContainer(1), 0, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return false;
        }

        @Override
        public boolean mayPickup(Player player) {
            return false;
        }

        @Override
        public boolean isActive() {
            return false;
        }

        @Override
        public @Nullable Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            return null;
        }
    }
}
