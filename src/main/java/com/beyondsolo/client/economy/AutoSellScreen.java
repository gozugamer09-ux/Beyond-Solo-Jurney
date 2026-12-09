package com.beyondsolo.client.economy;

import com.beyondsolo.client.ClientEvents;
import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Icons;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.SysFont;
import com.beyondsolo.client.gfx.Ui;
import com.beyondsolo.client.screen.SystemHeader;
import com.beyondsolo.client.screen.SystemScreen;
import com.beyondsolo.economy.AutoSell;
import com.beyondsolo.economy.AutoSellMenu;
import com.beyondsolo.economy.SellPrices;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * The shop's auto-sell box ({@link AutoSell}), drawn as the SHOP page of the System window, like the storage's window.
 * Left: the box's kinds in gold-rimmed cells, how many there are, and what it does. Right: the inventory and the wallet.
 * Picking SHOP (or another page) in the header goes back to the System window.
 */
public class AutoSellScreen extends AbstractContainerScreen<AutoSellMenu> {
    private static final int W = SystemScreen.WIDTH;
    private static final int H = SystemScreen.HEIGHT;

    private SystemHeader header;
    private double openedAt = -1;
    private double closingAt = -1;

    public AutoSellScreen(AutoSellMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = W;
        imageHeight = H;
    }

    @Override
    protected void init() {
        super.init();
        header = new SystemHeader(EconomyClientEvents.SHOP_TAB);
        SystemScreen.openOn(EconomyClientEvents.SHOP_TAB);
        // it opens from the shop page, already on screen
        if (openedAt < 0) openedAt = Anim.now() - 1;
    }

    private boolean closing() {
        return closingAt >= 0;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float open = Anim.outCubic(Anim.progress(openedAt, 0.22f));
        if (closing()) open *= 1 - Anim.inCubic(Anim.progress(closingAt, 0.13f));
        float oldAlpha = Gfx.setAlpha(open);
        renderBlurredBackground(partialTick);
        try (var b = Shapes.batch(g)) {
            Shapes.vignette(0, 0, width, height, 0.15f, 1.5f).fill(0xC8040912).draw(g);
            Shapes.box(0, 0, width, height).fill(0x30040912).draw(g);
        }
        super.render(g, mouseX, mouseY, partialTick);
        Gfx.setAlpha(oldAlpha);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        try (var b = Shapes.batch(g)) {
            float x = leftPos, y = topPos;
            Ui.panel(g, x, y, W, H, 11, SystemTheme.ACCENT, 1f);
            header.draw(g, x, y, mouseX, mouseY);
            box(g, x, y);
            StorageScreen.inventoryAndWallet(g, menu, AutoSell.SLOTS, x, y);
            hints(g, x, y);
        }
    }

    private void box(GuiGraphics g, float x, float y) {
        float gx = x + AutoSellMenu.BOX_X;
        float gw = AutoSellMenu.COLS * 18;
        float top = y + SystemHeader.CONTENT_TOP;
        Shapes.icon(Icons.COINS, gx + 4, top + 7, 9).fill(GoldHud.GOLD).glow(2, Gfx.alpha(GoldHud.GOLD, 0.5f)).draw(g);
        SysFont.spaced(g, Component.translatable("shop.beyondsolo.autosell").getString().toUpperCase(Locale.ROOT), gx + 12, top + 4, 6.5f,
                0xFFFFE7A6, true, 1.4f, 0f);
        SysFont.draw(g, menu.kinds() + " / " + AutoSell.SLOTS, gx + gw, top + 4, 6.5f, SystemTheme.TEXT_SOFT, true, 1f);

        float wy = y + AutoSellMenu.BOX_Y;
        Shapes.box(gx - 4, wy - 4, gw + 8, AutoSellMenu.ROWS * 18 + 8).radius(7)
                .fillV(0x60140C02, 0x90140C02).border(0.75f, Gfx.alpha(GoldHud.GOLD, 0.45f), Gfx.alpha(GoldHud.GOLD, 0.12f)).draw(g);
        for (int i = 0; i < AutoSell.SLOTS; i++) {
            Slot s = menu.slots.get(i);
            boolean kind = s.hasItem();
            Shapes.box(x + s.x - 1, y + s.y - 1, 18, 18).radius(3.5f)
                    .fillV(Gfx.alpha(0xFF3A2A0C, kind ? 0.85f : 0.55f), Gfx.alpha(0xFF1E1404, kind ? 0.85f : 0.55f))
                    .border(0.6f, Gfx.alpha(GoldHud.GOLD, kind ? 0.6f : 0.25f), Gfx.alpha(GoldHud.GOLD, 0.08f)).draw(g);
        }

        // what it does, under the box
        float ty = wy + AutoSellMenu.ROWS * 18 + 10;
        List<SysFont.Line> lines = SysFont.wrap(Component.translatable("shop.beyondsolo.autosell.how"), 6f, false, gw);
        int shown = Math.min(5, lines.size());
        for (int i = 0; i < shown; i++) SysFont.draw(g, lines.get(i), gx, ty + i * 8.5f, SystemTheme.TEXT_SOFT, 0f);

        // why the last drop was refused, for 3 s (the action bar is under the window)
        if (menu.refused != null && minecraft != null && minecraft.level != null
                && minecraft.level.getGameTime() - menu.refusedAt < 60) {
            List<SysFont.Line> why = SysFont.wrap(Component.translatable(menu.refused), 6f, false, gw);
            for (int i = 0; i < Math.min(2, why.size()); i++)
                SysFont.draw(g, why.get(i), gx, ty + (shown + 0.6f + i) * 8.5f, SystemTheme.DANGER, 0f);
        }
    }

    private void hints(GuiGraphics g, float x, float y) {
        float hy = y + H - 22;
        Ui.divider(g, x + 16, hy - 6, W - 32, Gfx.alpha(SystemTheme.ACCENT, 0.25f));
        float kx = x + AutoSellMenu.BOX_X;
        kx += Ui.keycap(g, kx, hy, 9, Component.translatable("storage.beyondsolo.key.shift").getString(), GoldHud.GOLD) + 3;
        String a = Component.translatable("shop.beyondsolo.autosell.hint.shift").getString();
        SysFont.text(g, a, kx, hy + 1.5f, 6f, SystemTheme.TEXT_SOFT);
    }

    /** A kind's tooltip says what one sells for. */
    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = super.getTooltipFromContainerItem(stack);
        if (hoveredSlot != null && hoveredSlot.index < AutoSell.SLOTS) {
            lines = new java.util.ArrayList<>(lines);
            lines.add(Component.translatable("shop.beyondsolo.autosell.each", EconomyClient.format(SellPrices.each(stack)))
                    .withStyle(net.minecraft.ChatFormatting.GOLD));
            lines.add(Component.translatable("shop.beyondsolo.autosell.remove").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        return lines;
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // the window draws its own titles
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!slot.isHighlightable()) return;
        int c = slot.index < AutoSell.SLOTS ? GoldHud.GOLD : SystemTheme.ACCENT;
        Shapes.box(slot.x - 1, slot.y - 1, 18, 18).radius(3.5f).fill(Gfx.alpha(c, 0.18f)).border(0.9f, Gfx.alpha(Gfx.mix(c, 0xFFFFFFFF, 0.3f), 0.9f))
                .glow(4, Gfx.alpha(c, 0.45f)).draw(g);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (closing()) return true;
        int page = header.clicked(mouseX, mouseY);
        if (page >= 0) {
            // SHOP too: back to the shop page
            goToTab(header.id(page));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top, int button) {
        return mouseX < left || mouseY < top || mouseX >= left + imageWidth || mouseY >= top + imageHeight;
    }

    private void goToTab(ResourceLocation id) {
        Minecraft mc = Minecraft.getInstance();
        SystemScreen.playClick();
        if (mc.player != null) mc.player.closeContainer();
        mc.setScreen(SystemScreen.openInstant(id));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ClientEvents.OPEN_SYSTEM.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB && !header.isEmpty()) {
            goToTab(header.id(header.step(hasShiftDown() ? -1 : 1)));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (closing() && Anim.progress(closingAt, 0.13f) >= 1f && minecraft != null && minecraft.player != null) minecraft.player.closeContainer();
    }

    @Override
    public void onClose() {
        if (!closing()) {
            closingAt = Anim.now();
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.9f, 0.2f));
        }
    }
}
