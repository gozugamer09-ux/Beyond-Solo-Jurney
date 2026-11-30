package com.beyondsolo.client.screen;

import com.beyondsolo.client.ClientConfig;
import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Icons;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.SysFont;
import com.beyondsolo.client.gfx.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The System window's header, drawn the same by the window and by the storage page (a container screen of its own).
 * The first row holds the mark, the title and the {@link SystemTabs.Section sections}; under its line, the pages of
 * the open section, each with its {@link SystemTab#badge badge}. A section shows a dot while a page in it has one.
 * Picking a section opens the page that was last open in it.
 */
public final class SystemHeader {
    /** The first row (mark, title, sections), down to the line under it. */
    public static final float ROW = 30;
    /** From the window's top to its content: the first row, then the pages' row. */
    public static final int CONTENT_TOP = 52;

    private static final float PILL_H = 16;
    private static final float SECTION_SIZE = 8f;
    private static final float SECTION_TRACKING = 0.7f;
    /** A section's icon, and the gap between it and the name. */
    private static final float ICON = 8.5f, ICON_GAP = 3.5f;
    /** The least padding a section's pill keeps when the sections share the row with the title. */
    private static final float TITLED_PAD = 6;

    private static final float PAGE_TOP = ROW + 4, PAGE_H = 13;
    private static final float PAGE_SIZE = 7f, PAGE_TRACKING = 1f, PAGE_GAP = 13;
    private static final float BADGE_SIZE = 5.5f, BADGE_H = 7.5f;

    /** The page last open in each section, for as long as the game runs. */
    private static final Map<SystemTabs.Section, ResourceLocation> LAST = new EnumMap<>(SystemTabs.Section.class);

    private final List<SystemTabs.Entry> entries = new ArrayList<>();
    private final List<SystemTab> tabs = new ArrayList<>();
    private final List<SystemTabs.Section> sections = new ArrayList<>();
    private int selected;

    // laid out while drawing: each section's pill {x, y, w, label size, letter spacing, padding}, each page of the open
    // section {x, y, w, h, page index, name width}
    private List<float[]> sectionRects = List.of();
    private final List<float[]> pageRects = new ArrayList<>();
    private float sectionX = Float.NaN, sectionW;
    private float pageX = Float.NaN, pageW;
    private SystemTabs.Section underlined;

    /** The header of a window opening on page {@code open} (the first page if it is not shown). */
    public SystemHeader(ResourceLocation open) {
        for (SystemTabs.Entry e : SystemTabs.entries()) {
            SystemTab tab = e.factory().get();
            if (!tab.isVisible()) continue;
            entries.add(e);
            tabs.add(tab);
            if (!sections.contains(e.section())) sections.add(e.section());
        }
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).id().equals(open)) selected = i;
        if (!entries.isEmpty()) LAST.put(entries.get(selected).section(), entries.get(selected).id());
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** The open page's index. */
    public int selected() {
        return selected;
    }

    /** The open page. */
    public SystemTab tab() {
        return tabs.get(selected);
    }

    public ResourceLocation id(int index) {
        return entries.get(index).id();
    }

    /** The shown page's index, or -1 if it isn't shown (not registered, or hidden for now). */
    public int indexOf(ResourceLocation id) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).id().equals(id)) return i;
        return -1;
    }

    /** Opens page {@code index}; false if it already is open or there is no such page. */
    public boolean select(int index) {
        if (index == selected || index < 0 || index >= entries.size()) return false;
        selected = index;
        LAST.put(entries.get(index).section(), entries.get(index).id());
        return true;
    }

    /** The page {@code step} pages on from the open one, round the end and on into the next section (Tab, Shift+Tab). */
    public int step(int step) {
        return entries.isEmpty() ? 0 : Math.floorMod(selected + step, entries.size());
    }

    /** The page that picking a section opens: the one last open in it, else its first. -1 if it has none shown. */
    public int pageOf(SystemTabs.Section section) {
        ResourceLocation last = LAST.get(section);
        int first = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).section() != section) continue;
            if (first < 0) first = i;
            if (entries.get(i).id().equals(last)) return i;
        }
        return first;
    }

    /** The page a click opens (through a section or a page's name), or -1 if it is on neither. Needs a drawn header. */
    public int clicked(double mouseX, double mouseY) {
        for (int i = 0; i < sectionRects.size(); i++) {
            float[] r = sectionRects.get(i);
            if (Ui.inside(mouseX, mouseY, r[0], r[1], r[2], PILL_H)) return pageOf(sections.get(i));
        }
        for (float[] r : pageRects) {
            if (Ui.inside(mouseX, mouseY, r[0], r[1], r[2], r[3])) return (int) r[4];
        }
        return -1;
    }

    /** Draws the header of a System window whose top left corner is at (x, y). */
    public void draw(GuiGraphics g, float x, float y, int mouseX, int mouseY) {
        float mid = y + ROW / 2f + 1;
        float pulse = Anim.pulse(2.6f);
        Shapes.icon(Icons.DIAMOND, x + 17, mid, 9).fill(SystemTheme.ACCENT_BRIGHT).glow(3 + pulse * 1.5f, Gfx.alpha(SystemTheme.ACCENT, 0.5f + 0.3f * pulse)).draw(g);

        List<String> titles = new ArrayList<>(sections.size());
        for (SystemTabs.Section s : sections) titles.add(s.title().getString());
        String title = Component.translatable("screen.beyondsolo.system.header").getString();
        sectionRects = layoutSections(titles, title, x, y);

        // the title gives way when the sections need the room
        float sectionsLeft = sectionRects.isEmpty() ? x + SystemScreen.WIDTH : sectionRects.get(0)[0];
        if (x + 27 + titleWidth(title) < sectionsLeft - 10) {
            SysFont.spaced(g, title, x + 27, SysFont.centerY(mid - 6, 12, 10.5f), 10.5f, SystemTheme.TEXT, true, 2.6f, 0f);
        }
        if (!entries.isEmpty()) {
            drawSections(g, titles, mouseX, mouseY);
            layoutPages(x, y);
            drawPages(g, mouseX, mouseY);
        }
        Ui.divider(g, x + 12, y + ROW, SystemScreen.WIDTH - 24, Gfx.alpha(SystemTheme.ACCENT, 0.55f));
    }

    // ------------------------------------------------------------------ the sections

    private void drawSections(GuiGraphics g, List<String> titles, int mouseX, int mouseY) {
        int open = sections.indexOf(entries.get(selected).section());
        float[] target = sectionRects.get(open);
        if (Float.isNaN(sectionX)) {
            sectionX = target[0];
            sectionW = target[2];
        }
        sectionX = Anim.approach(sectionX, target[0], 20f);
        sectionW = Anim.approach(sectionW, target[2], 20f);
        Shapes.pill(sectionX, target[1], sectionW, PILL_H)
                .fillV(Gfx.alpha(SystemTheme.ACCENT, 0.34f), Gfx.alpha(SystemTheme.ACCENT_DEEP, 0.2f))
                .border(0.75f, Gfx.alpha(SystemTheme.ACCENT, 0.95f), Gfx.alpha(SystemTheme.ACCENT, 0.4f))
                .glow(5, Gfx.alpha(SystemTheme.ACCENT, 0.3f)).draw(g);

        for (int i = 0; i < sectionRects.size(); i++) {
            float[] r = sectionRects.get(i);
            boolean sel = i == open;
            boolean hover = !sel && Ui.inside(mouseX, mouseY, r[0], r[1], r[2], PILL_H);
            if (hover) Shapes.pill(r[0], r[1], r[2], PILL_H).fill(0x18FFFFFF).border(0.5f, 0x30FFFFFF).draw(g);
            int color = sel ? SystemTheme.TEXT : hover ? SystemTheme.ACCENT_BRIGHT : SystemTheme.TEXT_SOFT;
            float size = r[3];
            float icon = ICON * Math.min(1f, size / SECTION_SIZE + 0.15f);
            float ix = r[0] + r[5] / 2f;
            Shapes.icon(sections.get(i).icon(), ix + icon / 2f, r[1] + PILL_H / 2f, icon)
                    .fill(sel ? SystemTheme.ACCENT_BRIGHT : Gfx.alpha(color, 0.85f)).draw(g);
            SysFont.spaced(g, titles.get(i), ix + icon + ICON_GAP * size / SECTION_SIZE, SysFont.centerY(r[1], PILL_H, size), size, color, true, r[4], 0f);
            if (waiting(sections.get(i))) {
                float pulse = Anim.pulse(1.6f);
                Shapes.circle(r[0] + r[2] - 3f, r[1] + 3f, 1.9f).fill(SystemTheme.GOLD)
                        .glow(2.5f + pulse, Gfx.alpha(SystemTheme.GOLD, 0.45f + 0.25f * pulse)).draw(g);
            }
        }
    }

    /** True if a page in the section has something waiting. */
    private boolean waiting(SystemTabs.Section section) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).section() == section && tabs.get(i).badge() > 0) return true;
        return false;
    }

    /** Ever tighter ways to fit the sections: pill padding, gap, letter spacing (share of normal), smallest name (share of normal). */
    private static final float[][] TIGHTER = {
            {12, 4, 1f, 1f},
            {9, 3, 1f, 0.8f},
            {7, 2, 0.5f, 0.7f},
            {6, 2, 0.35f, 0.6f}};

    private static List<String> layoutTitles = List.of();
    private static String layoutTitle = "";
    private static List<float[]> layout = List.of();
    private static float layoutX = Float.NaN, layoutY = Float.NaN, layoutContent;
    private static double layoutGui;
    private static boolean layoutFont;

    private static float titleWidth(String title) {
        return SysFont.spacedWidth(title, 10.5f, true, 2.6f);
    }

    /**
     * Where the section pills go in a window at (x, y): right-aligned in the first row, beside the window's title if
     * they fit there at their full size. With long names (as in Spanish) the title gives way, then the padding
     * shrinks, then the names get smaller, then the pills move closer.
     */
    private static List<float[]> layoutSections(List<String> titles, String title, float x, float y) {
        // measuring every name at every step is the costly part, and the answer only changes with the names, the
        // window's place, the GUI scale and the font: keep the last one
        double gui = Minecraft.getInstance().getWindow().getGuiScale();
        boolean font = ClientConfig.SYSTEM_FONT.get();
        float content = SysFont.contentScale();
        if (x == layoutX && y == layoutY && gui == layoutGui && font == layoutFont && content == layoutContent && titles.equals(layoutTitles)
                && title.equals(layoutTitle)) {
            return layout;
        }
        // beside the title: from past it to the right edge's margin
        float besideTitle = SystemScreen.WIDTH - 12 - (27 + titleWidth(title) + 12);
        float[] text = new float[titles.size()];
        float need = measure(titles, SECTION_SIZE, SECTION_TRACKING, text) + (TITLED_PAD + iconRoom(SECTION_SIZE)) * titles.size()
                + 4 * Math.max(0, titles.size() - 1);
        layout = List.copyOf(need <= besideTitle ? place(titles, text, SECTION_SIZE, SECTION_TRACKING, 4, TITLED_PAD, besideTitle, x, y)
                : measureSections(titles, x, y));
        layoutTitles = List.copyOf(titles);
        layoutTitle = title;
        layoutX = x;
        layoutY = y;
        layoutGui = gui;
        layoutFont = font;
        layoutContent = content;
        return layout;
    }

    private static List<float[]> measureSections(List<String> titles, float x, float y) {
        int n = titles.size();
        float[] text = new float[n];
        // from just past the mark at the window's corner to the right edge's margin
        float avail = SystemScreen.WIDTH - 12 - 30;
        float size = SECTION_SIZE, tracking = SECTION_TRACKING, gap = 4, minPad = 12, textTotal = 0;
        for (float[] step : TIGHTER) {
            minPad = step[0];
            gap = step[1];
            tracking = SECTION_TRACKING * step[2];
            size = SECTION_SIZE;
            textTotal = measure(titles, size, tracking, text);
            float budget = avail - gap * Math.max(0, n - 1) - (minPad + iconRoom(size)) * n;
            for (int i = 0; i < 5 && textTotal > budget && size > SECTION_SIZE * step[3]; i++) {
                size = Math.max(SECTION_SIZE * step[3], size * Math.max(0.5f, budget / textTotal));
                textTotal = measure(titles, size, tracking, text);
                budget = avail - gap * Math.max(0, n - 1) - (minPad + iconRoom(size)) * n;
            }
            if (textTotal <= budget) break;
        }
        // still too wide: the names get as small as it takes, so the pills never run over the mark
        for (int i = 0; i < 4; i++) {
            float last = avail - gap * Math.max(0, n - 1) - (minPad + iconRoom(size)) * n;
            if (textTotal <= last || textTotal <= 0) break;
            size *= Math.max(0.8f, last / textTotal);
            textTotal = measure(titles, size, tracking, text);
        }
        return place(titles, text, size, tracking, gap, minPad, avail, x, y);
    }

    /** Lays the pills out right-aligned in {@code avail}, padded by what room is left (at least {@code minPad}, at most 16). */
    private static List<float[]> place(List<String> titles, float[] text, float size, float tracking, float gap, float minPad, float avail,
                                       float x, float y) {
        int n = titles.size();
        float textTotal = 0;
        for (int i = 0; i < n; i++) textTotal += text[i];
        float gaps = gap * Math.max(0, n - 1);
        float room = avail - gaps - textTotal - iconRoom(size) * n;
        float pad = n == 0 ? 20 : Math.max(minPad, Math.min(16, room / n));
        float total = textTotal + (pad + iconRoom(size)) * n + gaps;
        float tx = x + SystemScreen.WIDTH - 12 - total;
        float ty = y + (ROW - PILL_H) / 2f + 1;
        List<float[]> rects = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            float w = text[i] + pad + iconRoom(size);
            rects.add(new float[]{tx, ty, w, size, tracking * size / SECTION_SIZE, pad});
            tx += w + gap;
        }
        return rects;
    }

    private static float iconRoom(float size) {
        return (ICON * Math.min(1f, size / SECTION_SIZE + 0.15f)) + ICON_GAP * size / SECTION_SIZE;
    }

    private static float measure(List<String> titles, float size, float tracking, float[] out) {
        float total = 0;
        for (int i = 0; i < titles.size(); i++) {
            out[i] = SysFont.spacedWidth(titles.get(i), size, true, tracking * size / SECTION_SIZE);
            total += out[i];
        }
        return total;
    }

    // ------------------------------------------------------------------ the open section's pages

    private void layoutPages(float x, float y) {
        pageRects.clear();
        SystemTabs.Section open = entries.get(selected).section();
        float px = x + 14;
        float py = y + PAGE_TOP;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).section() != open) continue;
            String name = tabs.get(i).title().getString();
            float w = SysFont.spacedWidth(name, PAGE_SIZE, true, PAGE_TRACKING);
            int badge = tabs.get(i).badge();
            float bw = badge > 0 ? badgeWidth(badge) + 3 : 0;
            // the click area reaches half a gap either side of the name
            pageRects.add(new float[]{px - 5, py, w + bw + 10, PAGE_H, i, w});
            px += w + bw + PAGE_GAP;
        }
    }

    private void drawPages(GuiGraphics g, int mouseX, int mouseY) {
        SystemTabs.Section open = entries.get(selected).section();
        float textY = SysFont.centerY(0, PAGE_H - 2, PAGE_SIZE);
        for (float[] r : pageRects) {
            int i = (int) r[4];
            boolean sel = i == selected;
            boolean hover = !sel && Ui.inside(mouseX, mouseY, r[0], r[1], r[2], r[3]);
            int color = sel ? SystemTheme.TEXT : hover ? SystemTheme.ACCENT_BRIGHT : SystemTheme.TEXT_DIM;
            float tx = r[0] + 5;
            SysFont.spaced(g, tabs.get(i).title().getString(), tx, r[1] + textY, PAGE_SIZE, color, true, PAGE_TRACKING, 0f);
            int badge = tabs.get(i).badge();
            if (badge > 0) drawBadge(g, badge, tx + r[5] + 3, r[1] + (PAGE_H - 2) / 2f);
            if (sel) {
                if (Float.isNaN(pageX) || underlined != open) {
                    pageX = tx;
                    pageW = r[5];
                    underlined = open;
                }
                pageX = Anim.approach(pageX, tx, 20f);
                pageW = Anim.approach(pageW, r[5], 20f);
            }
        }
        if (!Float.isNaN(pageX)) {
            float uy = pageRects.isEmpty() ? 0 : pageRects.get(0)[1] + PAGE_H - 1.5f;
            Shapes.box(pageX - 1, uy, pageW + 2, 1.5f).radius(0.75f).fill(SystemTheme.ACCENT_BRIGHT)
                    .glow(4, Gfx.alpha(SystemTheme.ACCENT, 0.6f)).draw(g);
        }
    }

    private static String badgeText(int badge) {
        return badge > 99 ? "99+" : String.valueOf(badge);
    }

    private static float badgeWidth(int badge) {
        return Math.max(BADGE_H, SysFont.width(badgeText(badge), BADGE_SIZE, true) + 4);
    }

    /** A gold count bubble whose left edge is at x, centred on y. */
    private static void drawBadge(GuiGraphics g, int badge, float x, float y) {
        float w = badgeWidth(badge);
        float top = y - BADGE_H / 2f;
        Shapes.pill(x, top, w, BADGE_H).fillV(SystemTheme.GOLD, Gfx.mix(SystemTheme.GOLD, 0xFFB86A10, 0.45f))
                .glow(2.5f, Gfx.alpha(SystemTheme.GOLD, 0.45f)).draw(g);
        SysFont.draw(g, badgeText(badge), x + w / 2f, SysFont.centerY(top, BADGE_H, BADGE_SIZE), BADGE_SIZE, 0xFF2A1800, true, 0.5f);
    }
}
