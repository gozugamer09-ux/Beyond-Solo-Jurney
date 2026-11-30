package com.beyondsolo.client.screen;

import com.beyondsolo.client.ClientEvents;
import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

/**
 * The System window: a glass panel whose header holds the sections (HUNTER, QUESTS, WORLD, ALLIES, ITEMS) and, under
 * them, the pages of the open one (Status, Quests, Log and every page registered later; see {@link SystemHeader}).
 */
public class SystemScreen extends Screen {
    public static final int WIDTH = 380;
    /** The header's two rows, the content (356 by 172) and its margin. */
    public static final int HEIGHT = SystemHeader.CONTENT_TOP + 172 + 12;

    private static ResourceLocation lastTab = SystemTabs.STATUS;

    private SystemHeader header;
    private int previous;
    private double openedAt = -1;
    private double closingAt = -1;
    private double tabChangedAt = -10;

    public SystemScreen() {
        super(Component.translatable("screen.beyondsolo.system"));
    }

    public static ResourceLocation lastTab() {
        return lastTab;
    }

    public static void openOn(ResourceLocation tab) {
        lastTab = tab;
    }

    @Override
    protected void init() {
        super.init();
        header = new SystemHeader(lastTab);
        previous = header.selected();
        if (!header.isEmpty()) header.tab().onOpened();
        if (openedAt < 0) {
            openedAt = Anim.now();
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.6f, 0.35f));
        }
    }

    private float left() {
        return (width - WIDTH) / 2f;
    }

    private float top() {
        return (height - HEIGHT) / 2f;
    }

    private boolean closing() {
        return closingAt >= 0;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBlurredBackground(partialTick);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float open = Anim.outCubic(Anim.progress(openedAt, 0.22f));
        if (closing()) open *= 1 - Anim.inCubic(Anim.progress(closingAt, 0.13f));
        renderBackground(g, mouseX, mouseY, partialTick);

        float x = left();
        float y = top();
        float oldAlpha = Gfx.setAlpha(open);

        // The window's frame, and the page if it is ready for it, is drawn in a few draw calls (see Shapes.batch).
        Shapes.Batch frame = Shapes.batch(g);
        try {
            // dim the world towards the edges so the window reads clearly
            Shapes.vignette(0, 0, width, height, 0.15f, 1.5f).fill(0xC8040912).draw(g);
            Shapes.box(0, 0, width, height).fill(0x30040912).draw(g);

            g.pose().pushPose();
            float scale = 0.95f + 0.05f * open;
            g.pose().translate(width / 2f, height / 2f, 0);
            g.pose().scale(scale, scale, 1f);
            g.pose().translate(-width / 2f, -height / 2f, 0);

            Ui.panel(g, x, y, WIDTH, HEIGHT, 11, SystemTheme.ACCENT, 1f);
            header.draw(g, x, y, mouseX, mouseY);

            if (!header.isEmpty()) {
                int cx = Math.round(x + 12);
                int cy = Math.round(y + SystemHeader.CONTENT_TOP);
                int cw = WIDTH - 24;
                int ch = HEIGHT - SystemHeader.CONTENT_TOP - 12;
                float switchT = Anim.outCubic(Anim.progress(tabChangedAt, 0.2f));
                float dir = Integer.compare(header.selected(), previous);
                float inner = Gfx.fade(switchT);
                SystemTab tab = header.tab();
                // a page that is not ready for batching gets the frame drawn first and draws as it always did
                if (!tab.batched()) frame.close();
                g.pose().pushPose();
                g.pose().translate(dir * (1 - switchT) * 10f, 0, 0);
                tab.render(g, font, cx, cy, cw, ch, mouseX, mouseY, partialTick);
                g.pose().popPose();
                Gfx.setAlpha(inner);
            }

            g.pose().popPose();
        } finally {
            frame.close();
        }
        Gfx.setAlpha(oldAlpha);
    }

    /** Opens the System window on a page without the opening animation (coming back from the storage window). */
    public static SystemScreen openInstant(ResourceLocation tab) {
        lastTab = tab;
        SystemScreen s = new SystemScreen();
        s.openedAt = Anim.now() - 1;
        return s;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (closing()) return true;
        int page = header.clicked(mouseX, mouseY);
        if (page >= 0) {
            select(page);
            return true;
        }
        if (!header.isEmpty() && header.tab().mouseClicked(mouseX, mouseY, button)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * Turns the open System window to another of its pages, as if its name were clicked (a page's own links: the
     * missions board's SHOW ME). False if the window isn't open or doesn't show that page.
     */
    public static boolean go(ResourceLocation tab) {
        if (!(Minecraft.getInstance().screen instanceof SystemScreen s) || s.header == null || s.closing()) return false;
        int index = s.header.indexOf(tab);
        if (index < 0) return false;
        if (index != s.header.selected()) s.select(index);
        return true;
    }

    /** True if the open System window shows the page (so a link to it can be offered). */
    public static boolean shows(ResourceLocation tab) {
        return Minecraft.getInstance().screen instanceof SystemScreen s && s.header != null && s.header.indexOf(tab) >= 0;
    }

    private void select(int index) {
        int was = header.selected();
        if (!header.select(index)) return;
        previous = was;
        lastTab = header.id(index);
        tabChangedAt = Anim.now();
        header.tab().onOpened();
        playClick();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!header.isEmpty() && header.tab().mouseScrolled(mouseX, mouseY, scrollY)) return true;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // the page first: a field being typed in keeps every key, the System key and Tab too
        if (!closing() && !header.isEmpty() && header.tab().keyPressed(keyCode, scanCode, modifiers)) return true;
        if (ClientEvents.OPEN_SYSTEM.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB && !header.isEmpty()) {
            select(header.step(hasShiftDown() ? -1 : 1));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!closing() && !header.isEmpty() && header.tab().charTyped(c, modifiers)) return true;
        return super.charTyped(c, modifiers);
    }

    @Override
    public void tick() {
        super.tick();
        if (closing() && Anim.progress(closingAt, 0.13f) >= 1f) Minecraft.getInstance().setScreen(null);
    }

    /** Plays the closing animation, then closes. */
    @Override
    public void onClose() {
        if (!closing()) closingAt = Anim.now();
    }

    public static void playClick() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.5f, 0.35f));
    }

    public static void playTick(float pitch) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_HAT.value(), pitch, 0.5f));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
