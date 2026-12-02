package com.beyondsolo.client.equip;

import com.beyondsolo.client.ClientSystemData;
import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Icons;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.SysFont;
import com.beyondsolo.client.screen.SystemTab;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * The GEAR page of the System window. Its slots need a real container window, so picking the page asks the server
 * to open {@link GearScreen}, which draws the same window around the hunter's gear; this page only shows for the
 * moment that takes.
 */
public class GearTab implements SystemTab {
    private double openedAt = -10;

    @Override
    public Component title() {
        return Component.translatable("tab.beyondsolo.gear");
    }

    @Override
    public boolean batched() {
        return true;
    }

    @Override
    public boolean isVisible() {
        return ClientSystemData.get().hasSystem();
    }

    @Override
    public void onOpened() {
        openedAt = Anim.now();
        GearClient.open(true);
    }

    @Override
    public void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        float cx = x + w / 2f;
        float cy = y + h / 2f - 6;
        float t = Anim.loop(1.2f);
        Shapes.ring(cx, cy, 14, 1.5f).fill(Gfx.alpha(SystemTheme.ACCENT, 0.8f)).progress(0.3f).rotation(t).glow(3, Gfx.alpha(SystemTheme.ACCENT, 0.5f)).draw(g);
        Shapes.icon(Icons.GEAR_CHEST, cx, cy, 13).fill(SystemTheme.ACCENT_BRIGHT).draw(g);
        if (Anim.since(openedAt) > 0.4f) {
            SysFont.draw(g, Component.translatable("gear.beyondsolo.opening"), cx, cy + 22, 7f, SystemTheme.TEXT_SOFT, false, 0.5f);
        }
    }
}
