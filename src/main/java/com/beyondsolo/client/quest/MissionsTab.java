package com.beyondsolo.client.quest;

import com.beyondsolo.BeyondSolo;
import com.beyondsolo.client.ClientSystemData;
import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Icons;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.SysFont;
import com.beyondsolo.client.gfx.Ui;
import com.beyondsolo.client.screen.SystemScreen;
import com.beyondsolo.client.screen.SystemTab;
import com.beyondsolo.client.screen.SystemTabs;
import com.beyondsolo.network.MissionPayload;
import com.beyondsolo.quest.Quest;
import com.beyondsolo.quest.QuestCategory;
import com.beyondsolo.quest.QuestData;
import com.beyondsolo.quest.QuestObjective;
import com.beyondsolo.quest.mission.Mission;
import com.beyondsolo.quest.mission.Missions;
import com.beyondsolo.system.PlayerRank;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The MISSIONS page of the System window, in the QUESTS section: the System's board ({@link Missions}). A strip of
 * the six ranks on top, the chosen rank's missions under it, the chosen mission on the right with what the system is,
 * its goal, where it is done and what it pays. A rank above the hunter's own can be looked at, not taken. A mission is
 * taken from here; once taken it is a quest in the QUESTS page and on the HUD like any other.
 */
public class MissionsTab implements SystemTab {
    private static final float LIST_W = 132;
    private static final float STRIP_H = 16, STRIP_GAP = 2.4f;
    private static final float ROW_H = 18, ROW_GAP = 2;

    /** The rank and mission looked at, for as long as the game runs. */
    private static PlayerRank shownRank;
    private static String selected;

    private float indicatorY = Float.NaN;
    private double selectedAt = -10;
    private String shownDetail;

    private record Row(String id, float x, float y) {}

    private final List<Row> rows = new ArrayList<>();
    private final float[][] strip = new float[PlayerRank.values().length][];
    private float[] takeBtn, showBtn, questsBtn;

    /** What a mission is to the hunter right now. */
    enum State { DONE, TAKEN, OPEN, FULL, LOCKED }

    @Override
    public Component title() {
        return Component.translatable("tab.beyondsolo.missions");
    }

    /** Shown once the hunter's quest log has begun (after their evaluation). */
    @Override
    public boolean isVisible() {
        return ClientQuests.data().started();
    }

    /**
     * Missions of the ranks the System has told the hunter about and they haven't looked at yet, still to take: a
     * rank's whole board on the day it opens, nothing once they have been here.
     */
    @Override
    public int badge() {
        QuestData data = ClientQuests.data();
        if (data.mark(Missions.TOLD) <= 0) return 0;
        int from = data.mark(Missions.SEEN);
        int top = hunterRank().tier();
        int n = 0;
        for (Mission m : Missions.all()) {
            int t = m.rank().tier();
            if (t >= from && t <= top && !data.hasFinished(m.template()) && !data.has(m.template())) n++;
        }
        return n;
    }

    @Override
    public boolean batched() {
        return true;
    }

    @Override
    public void onOpened() {
        QuestData data = ClientQuests.data();
        int tier = hunterRank().tier();
        if (data.mark(Missions.SEEN) < tier + 1) {
            // the badge goes at once; the server's copy follows
            data.setMark(Missions.SEEN, tier + 1);
            PacketDistributor.sendToServer(MissionPayload.seen(tier));
        }
        if (shownRank == null) shownRank = firstUnfinished(data);
    }

    private static PlayerRank hunterRank() {
        return ClientSystemData.get().rank();
    }

    /** The lowest open rank with a mission still to do, else the hunter's own rank. */
    private static PlayerRank firstUnfinished(QuestData data) {
        PlayerRank hunter = hunterRank();
        for (PlayerRank r : PlayerRank.values()) {
            if (!Missions.open(hunter, r)) break;
            if (!Missions.rankDone(data, r)) return r;
        }
        return hunter;
    }

    static State state(QuestData data, Mission m) {
        if (data.hasFinished(m.template())) return State.DONE;
        if (data.has(m.template())) return State.TAKEN;
        if (!Missions.open(hunterRank(), m.rank())) return State.LOCKED;
        return Missions.taken(data) >= Missions.MAX_TAKEN ? State.FULL : State.OPEN;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        QuestData data = ClientQuests.data();
        if (shownRank == null) shownRank = firstUnfinished(data);
        rows.clear();
        takeBtn = showBtn = questsBtn = null;

        List<Mission> board = Missions.of(shownRank);
        Mission sel = null;
        for (Mission m : board) if (m.id().equals(selected)) sel = m;
        if (sel == null) {
            for (Mission m : board) if (sel == null && state(data, m) != State.DONE) sel = m;
            if (sel == null) sel = board.get(0);
            selected = sel.id();
        }
        if (!sel.id().equals(shownDetail)) {
            shownDetail = sel.id();
            selectedAt = Anim.now();
        }

        drawStrip(g, data, x, y, mouseX, mouseY);

        // ---- the rank's missions
        float ly = y + STRIP_H + 6;
        float selY = ly;
        for (Mission m : board) {
            if (ly + ROW_H > y + h - 10) break;
            boolean isSel = m.id().equals(selected);
            if (isSel) selY = ly;
            drawRow(g, data, m, x, ly, mouseX, mouseY, isSel);
            rows.add(new Row(m.id(), x, ly));
            ly += ROW_H + ROW_GAP;
        }
        indicatorY = Float.isNaN(indicatorY) ? selY : Anim.approach(indicatorY, selY, 18f);
        int rc = SystemTheme.rank(shownRank);
        Shapes.pill(x - 4, indicatorY + 4, 2, ROW_H - 8).fillV(Gfx.mix(rc, 0xFFFFFFFF, 0.4f), rc).glow(4, Gfx.alpha(rc, 0.7f)).draw(g);

        // ---- footer: how many are taken, how much of the board is done
        int taken = Missions.taken(data);
        String left = Component.translatable("missions.beyondsolo.taken_count", taken, Missions.MAX_TAKEN).getString();
        SysFont.text(g, left, x + 2, y + h - 8, 6.5f, taken >= Missions.MAX_TAKEN ? SystemTheme.GOLD : SystemTheme.TEXT_DIM);
        String right = Component.translatable("missions.beyondsolo.done_count", Missions.done(data), Missions.all().size()).getString();
        SysFont.draw(g, right, x + LIST_W - 2, y + h - 8, 6.5f, SystemTheme.TEXT_DIM, false, 1f);

        // ---- the mission
        float dx = x + LIST_W + 10;
        float dw = w - LIST_W - 10;
        float k = Anim.outCubic(Anim.progress(selectedAt, 0.28f));
        float old = Gfx.fade(k);
        g.pose().pushPose();
        g.pose().translate((1 - k) * 10, 0, 0);
        drawDetail(g, data, sel, dx, y, dw, h, mouseX, mouseY);
        g.pose().popPose();
        Gfx.setAlpha(old);
    }

    /** The six ranks: a letter each, how much of its board is done under it, a lock on the ones above the hunter. */
    private void drawStrip(GuiGraphics g, QuestData data, float x, float y, int mouseX, int mouseY) {
        PlayerRank[] ranks = PlayerRank.values();
        float cw = (LIST_W - STRIP_GAP * (ranks.length - 1)) / ranks.length;
        PlayerRank hunter = hunterRank();
        for (PlayerRank r : ranks) {
            float cx = x + r.tier() * (cw + STRIP_GAP);
            strip[r.tier()] = new float[]{cx, y, cw, STRIP_H};
            boolean sel = r == shownRank;
            boolean open = Missions.open(hunter, r);
            boolean hover = !sel && Ui.inside(mouseX, mouseY, cx, y, cw, STRIP_H);
            int color = SystemTheme.rank(r);
            int shown = open ? color : Gfx.mix(color, SystemTheme.TEXT_DIM, 0.65f);
            Shapes.box(cx, y, cw, STRIP_H).radius(4)
                    .fillV(Gfx.alpha(shown, sel ? 0.42f : hover ? 0.24f : 0.12f), Gfx.alpha(shown, sel ? 0.16f : 0.05f))
                    .border(sel ? 0.9f : 0.6f, Gfx.alpha(shown, sel ? 1f : hover ? 0.8f : 0.45f), Gfx.alpha(shown, 0.25f))
                    .glow(sel ? 5 : 0, Gfx.alpha(shown, 0.35f)).draw(g);
            int letter = sel ? 0xFFFFFFFF : open ? Gfx.mix(color, 0xFFFFFFFF, 0.35f) : Gfx.alpha(SystemTheme.TEXT_DIM, 0.9f);
            SysFont.draw(g, r.name(), cx + cw / 2f, SysFont.centerY(y, STRIP_H - 2.5f, 8.5f), 8.5f, letter, true, 0.5f);

            // the board's progress, a hairline at the bottom of the cell
            List<Mission> of = Missions.of(r);
            int done = 0;
            for (Mission m : of) if (data.hasFinished(m.template())) done++;
            float bw = cw - 6;
            Shapes.box(cx + 3, y + STRIP_H - 3, bw, 1.2f).radius(0.6f).fill(SystemTheme.TRACK).draw(g);
            if (done > 0) Shapes.box(cx + 3, y + STRIP_H - 3, bw * done / of.size(), 1.2f).radius(0.6f)
                    .fill(done == of.size() ? SystemTheme.GOLD : Gfx.mix(color, 0xFFFFFFFF, 0.2f)).draw(g);

            // a corner mark: the whole board done, or not open to the hunter yet
            float mx = cx + cw - 2.6f, my = y + 2.6f;
            if (done == of.size()) {
                Shapes.icon(Icons.CHECK, mx - 0.4f, my + 0.4f, 5.5f).fill(SystemTheme.GOLD).glow(1.5f, Gfx.alpha(SystemTheme.GOLD, 0.5f)).draw(g);
            } else if (!open) {
                Shapes.icon(Icons.LOCK, mx - 0.4f, my + 0.4f, 5f).fill(Gfx.alpha(SystemTheme.TEXT_DIM, 0.95f)).draw(g);
            }
        }
    }

    private void drawRow(GuiGraphics g, QuestData data, Mission m, float x, float y, int mouseX, int mouseY, boolean isSel) {
        State st = state(data, m);
        int rank = SystemTheme.rank(m.rank());
        int color = switch (st) {
            case DONE -> SystemTheme.GOOD;
            case LOCKED -> Gfx.mix(rank, SystemTheme.TEXT_DIM, 0.7f);
            default -> rank;
        };
        boolean hover = Ui.inside(mouseX, mouseY, x, y, LIST_W, ROW_H);
        Ui.card(g, x, y, LIST_W, ROW_H, 6, color, isSel ? 0.5f : hover ? 0.3f : st == State.TAKEN ? 0.22f : 0.1f);
        if (isSel) Shapes.box(x, y, LIST_W, ROW_H).radius(6).fill(0x00000000).border(0.9f, Gfx.alpha(color, 0.8f)).glow(4, Gfx.alpha(color, 0.25f)).draw(g);
        Shapes.icon(Icons.named(m.icon()), x + 10, y + ROW_H / 2f, 9).fill(st == State.LOCKED ? Gfx.alpha(SystemTheme.TEXT_DIM, 0.9f) : Gfx.mix(color, 0xFFFFFFFF, 0.3f))
                .glow(st == State.LOCKED ? 0 : 2, Gfx.alpha(color, 0.4f)).draw(g);
        int textColor = switch (st) {
            case DONE -> SystemTheme.TEXT_SOFT;
            case LOCKED -> SystemTheme.TEXT_DIM;
            default -> SystemTheme.TEXT;
        };
        SysFont.title(g, SysFont.fit(m.title().getString(), 7.5f, true, LIST_W - 20 - 16), x + 19, SysFont.centerY(y, ROW_H, 7.5f), 7.5f, textColor);

        // the right end: a check, the progress of a taken one, a lock
        float rx = x + LIST_W - 9;
        float ry = y + ROW_H / 2f;
        switch (st) {
            case DONE -> Shapes.icon(Icons.CHECK, rx, ry, 7.5f).fill(SystemTheme.GOOD).glow(2, Gfx.alpha(SystemTheme.GOOD, 0.5f)).draw(g);
            case LOCKED -> Shapes.icon(Icons.LOCK, rx, ry, 7f).fill(Gfx.alpha(SystemTheme.TEXT_DIM, 0.9f)).draw(g);
            case TAKEN -> {
                Quest q = Missions.quest(data, m);
                float f = q == null ? 0 : q.fraction();
                int c = QuestCategory.MISSION.color();
                Shapes.ring(rx, ry, 4.6f, 1.3f).fill(SystemTheme.TRACK).draw(g);
                if (f > 0.01f) Shapes.ring(rx, ry, 4.6f, 1.3f).fillAround(Gfx.mix(c, 0xFFFFFFFF, 0.3f), c).progress(f).glow(2, Gfx.alpha(c, 0.5f)).draw(g);
                Shapes.circle(rx, ry, 1.3f).fill(c).draw(g);
            }
            default -> {}
        }
    }

    private void drawDetail(GuiGraphics g, QuestData data, Mission m, float x, float y, float w, float h, int mouseX, int mouseY) {
        State st = state(data, m);
        Quest quest = st == State.TAKEN ? Missions.quest(data, m) : null;
        int rank = SystemTheme.rank(m.rank());
        int color = st == State.LOCKED ? Gfx.mix(rank, SystemTheme.TEXT_DIM, 0.6f) : rank;
        Ui.card(g, x, y, w, h, 9, color, 0.22f);
        float px = x + 10;
        float pw = w - 20;

        // emblem, chips, title
        float ex = px + 12, ey = y + 21;
        float spin = Anim.loop(16f);
        Shapes.circle(ex, ey, 12).fillV(0xF0142238, 0xF0070D1A).border(0.9f, Gfx.alpha(color, 0.95f), Gfx.alpha(color, 0.4f))
                .glow(st == State.TAKEN ? 5 + 3 * Anim.pulse(1.8f) : 4, Gfx.alpha(color, 0.35f)).draw(g);
        Shapes.ring(ex, ey, 14.5f, 0.6f).fill(Gfx.alpha(color, 0.6f)).dashes(14, 0.45f).rotation(spin).draw(g);
        Shapes.icon(Icons.named(m.icon()), ex, ey, 14).fill(st == State.LOCKED ? SystemTheme.TEXT_DIM : Gfx.mix(color, 0xFFFFFFFF, 0.45f))
                .glow(3, Gfx.alpha(color, 0.6f)).draw(g);
        if (st == State.LOCKED) Shapes.icon(Icons.LOCK, ex + 8.5f, ey + 8.5f, 7).fill(SystemTheme.TEXT_SOFT).draw(g);
        if (st == State.DONE) Shapes.icon(Icons.CHECK, ex + 8.5f, ey + 8.5f, 8).fill(SystemTheme.GOOD).glow(2, Gfx.alpha(SystemTheme.GOOD, 0.6f)).draw(g);

        float tx = px + 31;
        float tw = px + pw - tx;
        float chipX = tx;
        int mc = QuestCategory.MISSION.color();
        chipX += Ui.chip(g, chipX, y + 8, 10, QuestCategory.MISSION.displayName().getString(), 6f, mc, true) + 4;
        chipX += Ui.chip(g, chipX, y + 8, 10, Component.translatable("quest.beyondsolo.rank_chip", m.rank().name()).getString(), 6f, color, false) + 4;
        if (st == State.TAKEN) Ui.chip(g, chipX, y + 8, 10, Component.translatable("missions.beyondsolo.taken").getString(), 6f, SystemTheme.GOLD, true);
        SysFont.title(g, SysFont.fit(m.title().getString(), 11.5f, true, tw), tx, y + 22, 11.5f, st == State.LOCKED ? SystemTheme.TEXT_SOFT : SystemTheme.TEXT);

        // what the system is, and how to get at it
        float cy = y + 40;
        List<SysFont.Line> desc = SysFont.wrap(m.description(), 7f, false, pw, 4);
        int lines = desc.size();
        for (int i = 0; i < lines; i++) {
            SysFont.draw(g, desc.get(i), px, cy, SystemTheme.TEXT_SOFT, 0f);
            cy += 7f * SysFont.LINE;
        }
        cy += 4;

        // the goal and where it is done
        SysFont.spaced(g, Component.translatable("missions.beyondsolo.objective").getString(), px, cy, 6f, SystemTheme.ACCENT, true, 1.4f, 0f);
        cy += 9;
        QuestObjective o = quest != null && !quest.objectives().isEmpty() ? quest.objectives().get(0) : null;
        boolean met = st == State.DONE || (o != null && o.done());
        String count = o != null ? QuestText.count(o) : "";
        float cw = count.isEmpty() ? 0 : SysFont.width(count, 7f, true);
        if (met) Shapes.icon(Icons.CHECK, px + 4, cy + 3.5f, 7.5f).fill(SystemTheme.GOOD).glow(2, Gfx.alpha(SystemTheme.GOOD, 0.5f)).draw(g);
        else Shapes.icon(Icons.PIN, px + 4, cy + 3.5f, 7.5f).fill(Gfx.alpha(SystemTheme.TEXT_SOFT, 0.9f)).draw(g);
        SysFont.text(g, SysFont.fit(m.goalLine().getString(), 7.5f, false, pw - 16 - cw - 6), px + 12, cy, 7.5f, met ? SystemTheme.GOOD : SystemTheme.TEXT);
        if (!count.isEmpty()) SysFont.draw(g, count, px + pw, cy + 0.5f, 7f, met ? SystemTheme.GOOD : SystemTheme.TEXT_SOFT, true, 1f);
        if (o != null && o.display() == QuestObjective.Display.COUNT) {
            Ui.bar(g, px + 12, cy + 9, pw - 12, 2f, o.fraction(), met ? 0xFF3FAF6A : SystemTheme.MP_A, met ? SystemTheme.GOOD : SystemTheme.MP_B);
            cy += 3;
        }
        cy += 11;
        boolean onPage = !m.page().isEmpty();
        Component where = onPage ? Component.translatable("missions.beyondsolo.where.page", pageTitle(m)) : m.placeName();
        Shapes.icon(onPage ? Icons.PATH : Icons.COMPASS, px + 4, cy + 3.2f, 6.5f).fill(Gfx.alpha(SystemTheme.TEXT_DIM, 0.95f)).draw(g);
        SysFont.text(g, SysFont.fit(where.getString(), 6.5f, false, pw - 12), px + 12, cy + 0.5f, 6.5f, SystemTheme.TEXT_DIM);
        cy += 12;

        // what it pays
        SysFont.spaced(g, Component.translatable("quest.beyondsolo.rewards").getString(), px, cy, 6f, SystemTheme.GOLD, true, 1.4f, 0f);
        cy += 9;
        float rx = px;
        for (QuestText.Reward r : rewards(m, quest)) {
            String label = QuestText.rewardLabel(r, 1f);
            float rw = SysFont.width(label, 6.5f, true) + 18;
            if (rx + rw > px + pw) break;
            Shapes.pill(rx, cy, rw, 11).fill(Gfx.alpha(r.color(), 0.16f)).border(0.75f, Gfx.alpha(r.color(), 0.6f)).draw(g);
            Shapes.icon(r.icon(), rx + 6.5f, cy + 5.5f, 7).fill(Gfx.mix(r.color(), 0xFFFFFFFF, 0.3f)).draw(g);
            SysFont.title(g, label, rx + 12.5f, SysFont.centerY(cy, 11, 6.5f), 6.5f, SystemTheme.TEXT);
            rx += rw + 3;
        }

        drawFoot(g, data, m, st, quest, px, pw, y + h, mouseX, mouseY);
    }

    /** The bottom of the card: the buttons, or why there are none. */
    private void drawFoot(GuiGraphics g, QuestData data, Mission m, State st, Quest quest, float px, float pw, float bottom, int mouseX, int mouseY) {
        float by = bottom - 19;
        float right = px + pw;
        ResourceLocation page = page(m);
        switch (st) {
            case LOCKED -> {
                int rc = SystemTheme.rank(m.rank());
                Shapes.icon(Icons.LOCK, px + 4, by - 6.5f, 7.5f).fill(rc).glow(2, Gfx.alpha(rc, 0.5f)).draw(g);
                SysFont.title(g, Component.translatable("missions.beyondsolo.locked", m.rank().name()).getString(), px + 12, by - 10, 7.5f, Gfx.mix(rc, 0xFFFFFFFF, 0.3f));
                List<SysFont.Line> how = SysFont.wrap(Component.translatable("missions.beyondsolo.locked.how"), 6.5f, false, pw);
                float ly = by + 1;
                for (int i = 0; i < Math.min(2, how.size()); i++) {
                    SysFont.draw(g, how.get(i), px, ly, SystemTheme.TEXT_DIM, 0f);
                    ly += 6.5f * SysFont.LINE;
                }
            }
            case DONE -> {
                String done = Component.translatable("missions.beyondsolo.done").getString();
                float dw = SysFont.spacedWidth(done, 7.5f, true, 1.2f);
                Shapes.icon(Icons.CHECK, right - dw - 7, by + 7, 9).fill(SystemTheme.GOOD).glow(3, Gfx.alpha(SystemTheme.GOOD, 0.6f)).draw(g);
                SysFont.spaced(g, done, right - dw, SysFont.centerY(by, 14, 7.5f), 7.5f, SystemTheme.GOOD, true, 1.2f, 0f);
            }
            case TAKEN -> {
                String in = Component.translatable("missions.beyondsolo.in_quests").getString();
                float iw = SysFont.width(in, 7.5f, true) + 20;
                questsBtn = new float[]{right - iw, by, iw, 14};
                button(g, questsBtn, in, SystemTheme.ACCENT, true, true, mouseX, mouseY);
                if (page != null) showButton(g, right - iw - 5, by, mouseX, mouseY);
            }
            case OPEN, FULL -> {
                boolean full = st == State.FULL;
                String take = Component.translatable("missions.beyondsolo.take").getString();
                float aw = SysFont.width(take, 7.5f, true) + 22;
                takeBtn = full ? null : new float[]{right - aw, by, aw, 14};
                button(g, new float[]{right - aw, by, aw, 14}, take, SystemTheme.GOLD, true, !full, mouseX, mouseY);
                if (page != null) showButton(g, right - aw - 5, by, mouseX, mouseY);
                if (full) {
                    // why the button is off: across the card over the buttons (beside them, a SHOW ME or a longer
                    // language leaves too little room)
                    List<SysFont.Line> why = SysFont.wrap(Component.translatable("missions.beyondsolo.full", Missions.MAX_TAKEN), 6.5f, false, pw);
                    int n = Math.min(2, why.size());
                    float ly = by - 3 - n * 6.5f * SysFont.LINE;
                    for (int i = 0; i < n; i++) {
                        SysFont.draw(g, why.get(i), px, ly, Gfx.mix(SystemTheme.GOLD, SystemTheme.TEXT_SOFT, 0.5f), 0f);
                        ly += 6.5f * SysFont.LINE;
                    }
                }
            }
        }
    }

    /** SHOW ME, right-aligned at {@code right}; returns its left edge. */
    private float showButton(GuiGraphics g, float right, float by, int mouseX, int mouseY) {
        String show = Component.translatable("missions.beyondsolo.show").getString();
        float sw = SysFont.width(show, 7.5f, true) + 18;
        showBtn = new float[]{right - sw, by, sw, 14};
        button(g, showBtn, show, SystemTheme.TEXT_SOFT, false, true, mouseX, mouseY);
        return right - sw;
    }

    private static void button(GuiGraphics g, float[] r, String text, int color, boolean filled, boolean enabled, int mouseX, int mouseY) {
        boolean hover = enabled && Ui.inside(mouseX, mouseY, r[0], r[1], r[2], r[3]);
        int c = enabled ? color : Gfx.mix(color, SystemTheme.TEXT_DIM, 0.75f);
        float pulse = enabled && filled ? 0.06f * Anim.pulse(1.4f) : 0;
        Shapes.pill(r[0], r[1], r[2], r[3]).fillV(Gfx.alpha(c, (filled ? 0.38f : 0.08f) + (hover ? 0.15f : 0) + pulse), Gfx.alpha(c, filled ? 0.18f : 0.04f))
                .border(0.9f, Gfx.alpha(c, hover ? 1f : enabled ? 0.7f : 0.4f)).glow(hover ? 6 : enabled ? 2 : 0, Gfx.alpha(c, hover ? 0.4f : 0.15f)).draw(g);
        SysFont.draw(g, text, r[0] + r[2] / 2f, SysFont.centerY(r[1], r[3], 7.5f), 7.5f,
                !enabled ? Gfx.alpha(SystemTheme.TEXT_DIM, 0.8f) : hover ? 0xFFFFFFFF : Gfx.mix(c, 0xFFFFFFFF, 0.45f), true, 0.5f);
    }

    /** The page a mission is done at, if the window shows it. */
    private static ResourceLocation page(Mission m) {
        if (m.page().isEmpty()) return null;
        ResourceLocation id = BeyondSolo.id(m.page());
        return SystemScreen.shows(id) ? id : null;
    }

    private static final Map<String, Component> PAGE_TITLES = new HashMap<>();

    /** The name of the page a mission is done at, as its tab says it (asked once of the page itself). */
    private static Component pageTitle(Mission m) {
        return PAGE_TITLES.computeIfAbsent(m.page(), page -> {
            ResourceLocation id = BeyondSolo.id(page);
            for (SystemTabs.Entry e : SystemTabs.entries()) if (e.id().equals(id)) return e.factory().get().title();
            return Component.literal(page.toUpperCase(Locale.ROOT));
        });
    }

    /** What the mission pays: its quest's own rewards once taken, else what it would pay at the hunter's level. */
    private static List<QuestText.Reward> rewards(Mission m, Quest quest) {
        if (quest != null) return QuestText.rewards(quest);
        List<QuestText.Reward> list = new ArrayList<>();
        list.add(new QuestText.Reward(Icons.SPARKLE, "XP", SystemTheme.XP_B, m.xpAt(ClientSystemData.get().level())));
        if (m.points() > 0) {
            list.add(new QuestText.Reward(Icons.STAR, Component.translatable("quest.beyondsolo.reward.points").getString(), SystemTheme.GOLD, m.points()));
        }
        if (m.item() != null) {
            ItemStack stack = m.item().get();
            String name = stack.getHoverName().getString() + (stack.getCount() > 1 ? " x" + stack.getCount() : "");
            list.add(new QuestText.Reward(Icons.DIAMOND, name, SystemTheme.ACCENT_BRIGHT, -1));
        }
        return list;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (takeBtn != null && Ui.inside(mouseX, mouseY, takeBtn[0], takeBtn[1], takeBtn[2], takeBtn[3])) {
            PacketDistributor.sendToServer(MissionPayload.take(selected));
            SystemScreen.playClick();
            return true;
        }
        if (questsBtn != null && Ui.inside(mouseX, mouseY, questsBtn[0], questsBtn[1], questsBtn[2], questsBtn[3])) {
            Mission m = Missions.byId(selected);
            Quest q = m == null ? null : Missions.quest(ClientQuests.data(), m);
            if (q != null) QuestLogTab.select(q.id());
            SystemScreen.go(SystemTabs.QUESTS);
            return true;
        }
        if (showBtn != null && Ui.inside(mouseX, mouseY, showBtn[0], showBtn[1], showBtn[2], showBtn[3])) {
            Mission m = Missions.byId(selected);
            if (m != null && !m.page().isEmpty()) SystemScreen.go(BeyondSolo.id(m.page()));
            return true;
        }
        for (PlayerRank r : PlayerRank.values()) {
            float[] c = strip[r.tier()];
            if (c != null && Ui.inside(mouseX, mouseY, c[0], c[1], c[2], c[3])) {
                if (r != shownRank) {
                    shownRank = r;
                    selected = null;
                    SystemScreen.playClick();
                }
                return true;
            }
        }
        for (Row row : rows) {
            if (Ui.inside(mouseX, mouseY, row.x(), row.y(), LIST_W, ROW_H)) {
                if (!row.id().equals(selected)) {
                    selected = row.id();
                    SystemScreen.playClick();
                }
                return true;
            }
        }
        return false;
    }

    /** A scroll over the strip or the list steps through the ranks. */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        float[] first = strip[0];
        if (first == null || mouseX < first[0] || mouseX > first[0] + LIST_W || scrollY == 0) return false;
        int next = Math.max(0, Math.min(PlayerRank.values().length - 1, (shownRank == null ? 0 : shownRank.tier()) + (scrollY < 0 ? 1 : -1)));
        if (shownRank != null && next == shownRank.tier()) return true;
        shownRank = PlayerRank.values()[next];
        selected = null;
        SystemScreen.playTick(1.4f + 0.1f * next);
        return true;
    }

    /** Dev and tests: look at one mission (the UI test driver). */
    public static void show(String id) {
        Mission m = Missions.byId(id);
        if (m == null) return;
        shownRank = m.rank();
        selected = id;
    }
}
