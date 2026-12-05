package com.beyondsolo.client.duel;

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
import com.beyondsolo.duel.PlayerDuels;
import com.beyondsolo.network.DuelActionPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The DUELS page of the System window: duels between hunters ({@link PlayerDuels}). On the left the hunter's record
 * (wins, losses, draws, the streak) and the rules of a duel, or the duel under way with a button to yield. On the right
 * the challenges standing (accept, decline), the one the hunter has out (take it back), and the hunters near enough to
 * challenge, each with a button.
 */
public class DuelsTab implements SystemTab {
    private static final String K = "ui.beyondsolo.duel.pvp.page.";
    private static final float LEFT_W = 186;
    private static final int RIVAL = 0xFF000000 | PlayerDuels.RIVAL;
    private static final int ACCEPT = 0xFF8BE28B;
    private static final int WHITE = 0xFFFFFFFF;

    private static int pressAction = -1;
    private static UUID pressTarget = new UUID(0, 0);

    private final List<Object[]> hits = new ArrayList<>();
    private Component hint;
    private int scroll;

    @Override
    public Component title() {
        return Component.translatable(K + "tab");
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
    public int badge() {
        return DuelClient.challenges();
    }

    @Override
    public void onOpened() {
        DuelClient.send(DuelActionPayload.REFRESH, new UUID(0, 0));
    }

    private static String tr(String key, Object... args) {
        return Component.translatable(K + key, args).getString();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, Font font, int x, int y, int w, int h, int mouseX, int mouseY, float partialTick) {
        hits.clear();
        hint = null;
        CompoundTag s = DuelClient.page();
        record(g, s, x, y, LEFT_W, h, mouseX, mouseY);
        side(g, s, x + LEFT_W + 6, y, w - LEFT_W - 6, h, mouseX, mouseY);
        toast(g, x, y, w, h);
        if (pressAction >= 0) {
            int a = pressAction;
            pressAction = -1;
            act(a, pressTarget);
        }
    }

    /** The record, then the duel under way or the rules. */
    private void record(GuiGraphics g, CompoundTag s, float x, float y, float w, float h, int mouseX, int mouseY) {
        Ui.card(g, x, y, w, h, 9, RIVAL, 0.1f);
        Shapes.icon(Icons.DUEL, x + 14, y + 11, 11).fill(Gfx.mix(RIVAL, WHITE, 0.55f)).glow(2, Gfx.alpha(RIVAL, 0.5f)).draw(g);
        SysFont.spaced(g, tr("title"), x + 25, y + 5.5f, 7f, SystemTheme.TEXT, true, 1.8f, 0f);
        SysFont.text(g, SysFont.fit(tr("subtitle"), 5f, false, w - 34), x + 25, y + 14.5f, 5f, SystemTheme.TEXT_DIM);
        Ui.divider(g, x + 8, y + 23, w - 16, Gfx.alpha(RIVAL, 0.35f));

        // the record: three numbers, and the streak under them
        int[] n = {s.getInt("wins"), s.getInt("losses"), s.getInt("draws")};
        String[] keys = {"wins", "losses", "draws"};
        int[] colors = {SystemTheme.GOLD, SystemTheme.DANGER, 0xFF8FB4FF};
        float cw = (w - 16) / 3f;
        for (int i = 0; i < 3; i++) {
            float cx = x + 8 + cw * i + cw / 2f;
            SysFont.draw(g, String.valueOf(n[i]), cx, y + 27, 12f, Gfx.mix(colors[i], WHITE, 0.35f), true, 0.5f);
            SysFont.spaced(g, tr("record." + keys[i]).toUpperCase(Locale.ROOT), cx, y + 42, 4.6f, SystemTheme.TEXT_SOFT, true, 1.2f, 0.5f);
        }
        int streak = s.getInt("streak");
        String line = tr("record.streak", streak, s.getInt("best"));
        SysFont.draw(g, SysFont.fit(line, 5f, false, w - 16), x + w / 2f, y + 51, 5f, streak > 1 ? SystemTheme.GOLD : SystemTheme.TEXT_DIM, false, 0.5f);
        Ui.divider(g, x + 8, y + 60, w - 16, Gfx.alpha(RIVAL, 0.25f));

        float ry = y + 65;
        if (s.contains("rival")) {
            // the duel under way: who against, and giving up
            SysFont.spaced(g, tr("fighting"), x + w / 2f, ry + 4, 5.6f, Gfx.mix(RIVAL, WHITE, 0.4f), true, 1.6f, 0.5f);
            String rival = SysFont.fit(s.getString("rival"), 11f, true, w - 20);
            SysFont.draw(g, rival, x + w / 2f, ry + 15, 11f, Gfx.mix(RIVAL, WHITE, 0.5f + 0.15f * Anim.pulse(1.4f)), true, 0.5f);
            float ty = ry + 34;
            for (SysFont.Line l : SysFont.wrap(Component.translatable(K + "fighting.hint"), 5f, false, w - 24)) {
                SysFont.draw(g, l, x + w / 2f, ty, SystemTheme.TEXT_SOFT, 0.5f);
                ty += 5f * SysFont.LINE;
            }
            button(g, x + 12, y + h - 24, w - 24, 16, tr("yield"), Icons.FLAG, SystemTheme.DANGER, mouseX, mouseY,
                    DuelActionPayload.YIELD, Component.translatable(K + "hint.yield", s.getString("rival")));
            return;
        }
        SysFont.spaced(g, tr("rules"), x + 8, ry, 5.6f, Gfx.mix(RIVAL, WHITE, 0.45f), true, 1.3f, 0f);
        ry += 9;
        ResourceLocation[] icons = {Icons.FLAG, Icons.PIN, Icons.FLAME, Icons.HEART, Icons.HOURGLASS};
        Object[][] args = {
                {s.getInt("reach"), PlayerDuels.CHALLENGE_SECONDS},
                {s.getInt("radius"), s.getInt("outsideSeconds")},
                {},
                {},
                {clock(s.getInt("seconds") * 20L)}};
        for (int i = 0; i < icons.length; i++) {
            Shapes.icon(icons[i], x + 13, ry + 2.6f, 6).fill(Gfx.mix(RIVAL, WHITE, 0.35f)).draw(g);
            for (SysFont.Line l : SysFont.wrap(Component.translatable(K + "rule." + i, args[i]), 5f, false, w - 30)) {
                SysFont.draw(g, l, x + 20, ry, SystemTheme.TEXT_SOFT, 0f);
                ry += 5f * SysFont.LINE;
            }
            ry += 2;
        }
    }

    /** The right side: challenges standing, the one the hunter has out, the hunters near. */
    private void side(GuiGraphics g, CompoundTag s, float x, float y, float w, float h, int mouseX, int mouseY) {
        float cy = y;
        List<CompoundTag> in = new ArrayList<>();
        for (Tag t : s.getList("in", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            if (DuelClient.left(c.getInt("left")) > 0) in.add(c);
        }
        if (!in.isEmpty()) {
            int n = Math.min(2, in.size());
            float ch = 15 + n * 17;
            Ui.card(g, x, cy, w, ch, 8, RIVAL, 0.16f);
            float pulse = Anim.pulse(1.6f);
            Shapes.icon(Icons.DUEL, x + 10, cy + 7.5f, 7.5f).fill(Gfx.mix(RIVAL, WHITE, 0.35f)).glow(2 + 2 * pulse, Gfx.alpha(RIVAL, 0.5f)).draw(g);
            SysFont.spaced(g, tr("challenges"), x + 18, cy + 4.5f, 5.6f, Gfx.mix(RIVAL, WHITE, 0.45f), true, 1.3f, 0f);
            for (int i = 0; i < n; i++) {
                CompoundTag c = in.get(in.size() - 1 - i);
                String name = c.getString("name");
                UUID from = c.getUUID("id");
                float iy = cy + 14 + i * 17;
                Shapes.box(x + 4, iy, w - 8, 15).radius(5).fill(Gfx.alpha(RIVAL, 0.07f)).border(0.5f, Gfx.alpha(RIVAL, 0.3f)).draw(g);
                SysFont.text(g, SysFont.fit(name, 5.6f, true, w - 50), x + 8, iy + 2.2f, 5.6f, SystemTheme.TEXT);
                String sub = tr("challenge_line", clock(DuelClient.left(c.getInt("left"))));
                SysFont.text(g, SysFont.fit(sub, 4.4f, false, w - 50), x + 8, iy + 9.2f, 4.4f, SystemTheme.TEXT_DIM);
                iconButton(g, x + w - 8 - 12 - 14, iy + 1.5f, 12, Icons.CHECK, ACCEPT, true, mouseX, mouseY, DuelActionPayload.ACCEPT, from,
                        Component.translatable(K + "hint.accept", name));
                iconButton(g, x + w - 8 - 12, iy + 1.5f, 12, Icons.X, SystemTheme.DANGER, true, mouseX, mouseY, DuelActionPayload.DECLINE, from,
                        Component.translatable(K + "hint.decline", name));
            }
            cy += ch + 5;
        }
        UUID out = s.hasUUID("outId") ? s.getUUID("outId") : null;
        int outLeft = out == null ? 0 : DuelClient.left(s.getInt("outLeft"));
        if (out != null && outLeft > 0) {
            float ch = 17;
            Ui.card(g, x, cy, w, ch, 8, RIVAL, 0.08f);
            String name = s.getString("outName");
            SysFont.text(g, SysFont.fit(tr("out", name), 5.2f, true, w - 30), x + 8, cy + 2.6f, 5.2f, SystemTheme.TEXT);
            SysFont.text(g, SysFont.fit(tr("out_line", clock(outLeft)), 4.4f, false, w - 30), x + 8, cy + 9.6f, 4.4f, SystemTheme.TEXT_DIM);
            iconButton(g, x + w - 8 - 12, cy + 2.5f, 12, Icons.X, SystemTheme.DANGER, true, mouseX, mouseY, DuelActionPayload.CANCEL, out,
                    Component.translatable(K + "hint.cancel", name));
            cy += ch + 5;
        }
        hunters(g, s, x, cy, w, h - (cy - y), out != null && outLeft > 0 ? out : null, mouseX, mouseY);
    }

    /** The hunters near enough to challenge, by name, with how far and a button each. */
    private void hunters(GuiGraphics g, CompoundTag s, float x, float y, float w, float h, UUID out, int mouseX, int mouseY) {
        Ui.card(g, x, y, w, h, 8, RIVAL, 0.07f);
        SysFont.spaced(g, tr("near"), x + 8, y + 5, 5.6f, Gfx.mix(RIVAL, WHITE, 0.45f), true, 1.3f, 0f);
        int reach = s.getInt("reach") > 0 ? s.getInt("reach") : (int) PlayerDuels.REACH;
        boolean dueling = s.contains("rival");
        List<Player> list = dueling ? List.of() : near(reach);
        float ly = y + 15;
        if (list.isEmpty()) {
            String why = dueling ? tr("near.dueling") : tr("near.nobody", reach);
            float ty = ly + 2;
            for (SysFont.Line l : SysFont.wrap(Component.literal(why), 5f, false, w - 16)) {
                SysFont.draw(g, l, x + 8, ty, SystemTheme.TEXT_DIM, 0f);
                ty += 5f * SysFont.LINE;
            }
            return;
        }
        float rowH = 14;
        int fit = Math.max(1, (int) ((h - 17) / rowH));
        scroll = Mth.clamp(scroll, 0, Math.max(0, list.size() - fit));
        Minecraft mc = Minecraft.getInstance();
        for (int i = scroll; i < Math.min(list.size(), scroll + fit); i++) {
            Player p = list.get(i);
            String name = p.getGameProfile().getName();
            float ry = ly + (i - scroll) * rowH;
            boolean hover = Ui.inside(mouseX, mouseY, x + 4, ry, w - 8, rowH - 1);
            Shapes.box(x + 4, ry, w - 8, rowH - 1).radius(4).fill(Gfx.alpha(RIVAL, hover ? 0.12f : 0.05f)).draw(g);
            SysFont.text(g, SysFont.fit(name, 5.4f, true, w - 52), x + 8, SysFont.centerY(ry, rowH - 1, 5.4f), 5.4f, SystemTheme.TEXT);
            String d = tr("meters", Math.round(p.distanceTo(mc.player)));
            SysFont.draw(g, d, x + w - 24, SysFont.centerY(ry, rowH - 1, 4.4f), 4.4f, SystemTheme.TEXT_DIM, false, 1f);
            boolean sent = p.getUUID().equals(out);
            iconButton(g, x + w - 8 - 11, ry + 1, 11, sent ? Icons.HOURGLASS : Icons.DUEL, RIVAL, !sent, mouseX, mouseY,
                    DuelActionPayload.CHALLENGE, p.getUUID(), Component.translatable(K + (sent ? "hint.sent" : "hint.challenge"), name));
        }
        if (list.size() > fit) {
            String more = (scroll + fit) + " / " + list.size();
            SysFont.draw(g, more, x + w - 8, y + 5.5f, 4.4f, SystemTheme.TEXT_DIM, false, 1f);
        }
    }

    /** The other hunters in reach (and in the game), by name: the order doesn't jump as they move. */
    private static List<Player> near(int reach) {
        Minecraft mc = Minecraft.getInstance();
        List<Player> out = new ArrayList<>();
        if (mc.level == null || mc.player == null) return out;
        for (Player p : mc.level.players()) {
            if (p == mc.player || p.isSpectator() || !p.isAlive() || p.distanceTo(mc.player) > reach) continue;
            out.add(p);
        }
        out.sort(Comparator.comparing(p -> p.getGameProfile().getName().toLowerCase(Locale.ROOT)));
        return out;
    }

    static String clock(long ticks) {
        long sec = (ticks + 19) / 20;
        return sec / 60 + ":" + String.format(Locale.ROOT, "%02d", sec % 60);
    }

    private void iconButton(GuiGraphics g, float x, float y, float size, ResourceLocation icon, int color, boolean enabled, int mouseX, int mouseY,
                            int action, UUID target, Component tip) {
        boolean hover = Ui.inside(mouseX, mouseY, x, y, size, size);
        int c = enabled ? color : SystemTheme.TEXT_DIM;
        Shapes.circle(x + size / 2f, y + size / 2f, size / 2f).fillV(Gfx.alpha(c, hover ? 0.4f : 0.18f), Gfx.alpha(Gfx.shade(c, -0.4f), hover ? 0.3f : 0.12f))
                .border(0.6f, Gfx.alpha(c, hover ? 1f : 0.6f)).glow(hover && enabled ? 4 : 0, Gfx.alpha(c, 0.4f)).draw(g);
        Shapes.icon(icon, x + size / 2f, y + size / 2f, size * 0.62f).fill(enabled ? Gfx.mix(c, WHITE, hover ? 0.7f : 0.45f) : SystemTheme.TEXT_DIM).draw(g);
        if (hover) hint = tip;
        if (enabled) hits.add(new Object[]{x, y, size, size, action, target});
    }

    private void button(GuiGraphics g, float x, float y, float w, float h, String label, ResourceLocation icon, int color, int mouseX, int mouseY,
                        int action, Component tip) {
        boolean hover = Ui.inside(mouseX, mouseY, x, y, w, h);
        Shapes.pill(x, y, w, h).fillV(Gfx.alpha(color, hover ? 0.38f : 0.2f), Gfx.alpha(Gfx.shade(color, -0.4f), hover ? 0.28f : 0.14f))
                .border(0.8f, Gfx.alpha(Gfx.mix(color, WHITE, 0.25f), hover ? 1f : 0.7f), Gfx.alpha(color, 0.3f))
                .glow(hover ? 5 : 2, Gfx.alpha(color, 0.3f)).draw(g);
        float size = 5.6f;
        String text = SysFont.fit(label, size, true, w - 20);
        float lw = SysFont.spacedWidth(text, size, true, 1f);
        float lx = x + (w - lw - 9) / 2f;
        Shapes.icon(icon, lx + 3, y + h / 2f, 6.5f).fill(SystemTheme.TEXT).draw(g);
        SysFont.spaced(g, text, lx + 9, SysFont.centerY(y, h, size), size, SystemTheme.TEXT, true, 1f, 0f);
        if (hover) hint = tip;
        hits.add(new Object[]{x, y, w, h, action, new UUID(0, 0)});
    }

    /** The answer to the last button, or what the button under the mouse does. */
    private void toast(GuiGraphics g, float x, float y, float w, float h) {
        float since = DuelClient.sinceOutcome();
        Component text = null;
        int color = SystemTheme.TEXT_SOFT;
        float k = 1;
        if (since < 4f && !DuelClient.outcome().getString().isEmpty()) {
            text = DuelClient.outcome();
            color = DuelClient.outcomeOk() ? SystemTheme.GOOD : SystemTheme.DANGER;
            k = 1 - Anim.window(since, 3.4f, 4f);
        } else if (hint != null) {
            text = hint;
        }
        if (text == null || k <= 0.01f) return;
        String line = SysFont.fit(text.getString(), 5.4f, false, w - 40);
        float lw = SysFont.width(line, 5.4f, false) + 16;
        float tx = x + (w - lw) / 2f, ty = y + h + 1;
        float old = Gfx.fade(k);
        Shapes.pill(tx, ty, lw, 10).fill(Gfx.alpha(0xFF060A14, 0.9f)).border(0.6f, Gfx.alpha(color, 0.7f)).glow(4, Gfx.alpha(color, 0.25f)).draw(g);
        SysFont.draw(g, line, tx + lw / 2f, SysFont.centerY(ty, 10, 5.4f), 5.4f, Gfx.mix(color, WHITE, 0.3f), false, 0.5f);
        Gfx.setAlpha(old);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Object[] hit = hits.get(i);
            if (!Ui.inside(mouseX, mouseY, (float) hit[0], (float) hit[1], (float) hit[2], (float) hit[3])) continue;
            act((int) hit[4], (UUID) hit[5]);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        scroll -= (int) Math.signum(scrollY);
        return true;
    }

    private static void act(int action, UUID target) {
        DuelClient.send(action, target);
        SystemScreen.playClick();
        // (once a duel begins the window gets out of the way: DuelClient; a refusal stays here, in the toast)
    }

    // ------------------------------------------------------------------ UI test driver

    /** Presses a button of the page on the next frame (driver: {@code duelgo <action> [name]}). */
    public static void press(int action, UUID target) {
        pressAction = action;
        pressTarget = target;
    }
}
