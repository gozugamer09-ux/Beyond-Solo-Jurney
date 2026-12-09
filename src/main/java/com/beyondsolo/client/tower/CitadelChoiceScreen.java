package com.beyondsolo.client.tower;

import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Icons;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.SysFont;
import com.beyondsolo.client.gfx.Ui;
import com.beyondsolo.network.TowerActionPayload;
import com.beyondsolo.network.TowerChoicePayload;
import com.beyondsolo.tower.Blessing;
import com.beyondsolo.tower.TowerFloors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * The System's choice between two floors of the Crimson Citadel, in cards like a blessed box's:
 * <ul>
 *   <li><b>a pick of blessings</b>: each card its blessing's sign, its name, what it does once taken, and how many
 *   times of its most it has been taken;</li>
 *   <li><b>the doors on</b>: each card what is behind it (its sign, its name, the floor it lands on, what it asks), the
 *   floors its stair climbs, its twist if it has one (and what that pays), and what clearing it gives.</li>
 * </ul>
 * Click a card or press its number. Esc puts the choice off: the System asks again at the stair.
 */
public class CitadelChoiceScreen extends Screen {
    private static final int GOLD = SystemTheme.GOLD;
    private static final String[] ROMAN = {"", "I", "II", "III"};

    private TowerChoicePayload offer;
    /** An offer that came while the card taken was still flashing: it follows (the doors after a blessing). */
    @org.jetbrains.annotations.Nullable
    private TowerChoicePayload next;
    private double openedAt = Anim.now();
    private final double[] hoverAt = new double[TowerFloors.MAX_DOORS];
    private int picked = -1;
    private double pickedAt;

    CitadelChoiceScreen(TowerChoicePayload offer) {
        super(heading(offer));
        this.offer = offer;
    }

    private static Component heading(TowerChoicePayload p) {
        return Component.translatable(doors(p) ? "tower.beyondsolo.choice.doors" : "tower.beyondsolo.choice.blessings");
    }

    /** What the window offers now (it changes from the blessings to the doors in place). */
    @Override
    public Component getTitle() {
        return heading(offer);
    }

    private static boolean doors(TowerChoicePayload p) {
        return p.kind() == TowerChoicePayload.DOORS;
    }

    /** The System asked again: the same offer only renews its number; another one takes the window. */
    void offer(TowerChoicePayload p) {
        if (p.kind() == offer.kind() && p.options().equals(offer.options()) && p.floor() == offer.floor()) {
            if (picked < 0) offer = p;
            return;
        }
        if (picked >= 0) {
            next = p;
            return;
        }
        show(p);
    }

    private void show(TowerChoicePayload p) {
        offer = p;
        next = null;
        picked = -1;
        openedAt = Anim.now();
        java.util.Arrays.fill(hoverAt, 0);
        sounds();
    }

    @Override
    protected void init() {
        super.init();
        if (Anim.since(openedAt) < 0.1f) sounds();
    }

    private void sounds() {
        var sounds = Minecraft.getInstance().getSoundManager();
        if (doors(offer)) {
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.IRON_DOOR_OPEN, 0.6f, 0.5f));
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.BEACON_POWER_SELECT, 0.8f, 0.35f));
        } else {
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.2f, 0.6f));
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.BEACON_POWER_SELECT, 1.5f, 0.35f));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBlurredBackground(partialTick);
    }

    @Override
    public void tick() {
        // the card taken flashes, then the window goes (or the offer that followed it comes up)
        if (picked >= 0 && Anim.since(pickedAt) > 0.45f) {
            if (next != null) show(next);
            else onClose();
        }
    }

    private int count() {
        return Math.min(TowerFloors.MAX_DOORS, offer.count());
    }

    private float cardW() {
        return Math.min(128, (width - 48 - 20) / 3f);
    }

    /** As tall as the fullest card needs, never taller than the window allows. */
    private float cardH() {
        float cw = cardW();
        float need = 0;
        for (int i = 0; i < count(); i++) need = Math.max(need, doors(offer) ? doorNeeds(i, cw) : blessingNeeds(i, cw));
        return Math.min(Math.max(136, need), Math.min(206, height - 96));
    }

    private float cardX(int i) {
        float cw = cardW();
        int n = count();
        return Math.round(width / 2f - (cw * n + 10 * (n - 1)) / 2f + i * (cw + 10));
    }

    private float cardY() {
        return Math.round(height / 2f - cardH() / 2f + 8);
    }

    private int accent() {
        return doors(offer) ? TowerHud.CRIMSON : GOLD;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        float t = Anim.since(openedAt);
        try (var batch = Shapes.batch(g)) {
            float old = Gfx.setAlpha(Math.min(1f, t / 0.15f));
            Shapes.vignette(0, 0, width, height, 0.15f, 1.5f).fill(0xC0080306).draw(g);
            Shapes.vignette(0, 0, width, height, 0.3f, 1.4f).fill(Gfx.alpha(accent(), 0.12f + 0.04f * Anim.pulse(2.5f))).draw(g);
            Gfx.setAlpha(old);
            header(g, t);
            for (int i = 0; i < count(); i++) {
                if (doors(offer)) door(g, i, t, mouseX, mouseY);
                else blessing(g, i, t, mouseX, mouseY);
            }
            footer(g, t);
        }
    }

    private void header(GuiGraphics g, float t) {
        float k = Anim.outCubic(Anim.window(t, 0f, 0.35f));
        float cx = width / 2f;
        float y = cardY() - 40 - (1 - k) * 6;
        float old = Gfx.fade(k);
        int accent = accent();
        String head = getTitle().getString();
        SysFont.spaced(g, head, cx, y, 8f, Gfx.mix(accent, 0xFFFFFFFF, 0.45f), true, 3f, 0.5f);
        float hw = SysFont.spacedWidth(head, 8f, true, 3f);
        float line = 50 * k;
        Ui.divider(g, cx - hw / 2f - 8 - line, y + 3f, line, Gfx.alpha(accent, 0.9f));
        Ui.divider(g, cx + hw / 2f + 8, y + 3f, line, Gfx.alpha(accent, 0.9f));
        String sub = doors(offer) ? Component.translatable("tower.beyondsolo.choice.doors.sub", offer.floor()).getString()
                : Component.translatable("tower.beyondsolo.choice.blessings.sub").getString();
        SysFont.draw(g, sub, cx, y + 14.5f, 7f, SystemTheme.TEXT_SOFT, false, 0.5f);
        Gfx.setAlpha(old);
    }

    /** Hover, the rise in and the fade of the cards not taken; returns {over, lift, alpha} for card {@code i}. */
    private float[] motion(int i, float t, int mouseX, int mouseY, float x, float y, float cw, float ch) {
        float in = Anim.outBackStrong(Anim.window(t, 0.15f + i * 0.12f, 0.6f + i * 0.12f));
        boolean over = picked < 0 && Ui.inside(mouseX, mouseY, x, y, cw, ch);
        if (over) {
            if (hoverAt[i] <= 0) hoverAt[i] = Anim.now();
        } else {
            hoverAt[i] = 0;
        }
        float lift = over ? Anim.outCubic(Anim.progress(hoverAt[i], 0.18f)) : 0;
        float fade = picked < 0 || picked == i ? 1f : 1 - Anim.clamp01(Anim.since(pickedAt) / 0.2f);
        return new float[]{over ? 1 : 0, lift, Math.min(1f, in) * fade, in};
    }

    /** The card's frame, its flash once taken, and the sign in the light at its top. */
    private void frame(GuiGraphics g, int i, float x, float y, float cw, float ch, int color, float lift, ResourceLocation icon) {
        int edge = picked == i ? 0xFFFFFFFF : color;
        Ui.panel(g, x, y, cw, ch, 9, color, 0.35f + 0.5f * lift);
        Shapes.box(x, y, cw, ch).radius(9).fill(0).border(0.9f + lift * 0.5f, Gfx.alpha(edge, 0.45f + 0.45f * lift), Gfx.alpha(color, 0.15f))
                .glow(lift * 8, Gfx.alpha(color, 0.35f)).draw(g);
        if (picked == i) {
            float f = 1 - Anim.clamp01(Anim.since(pickedAt) / 0.4f);
            Shapes.box(x, y, cw, ch).radius(9).fill(Gfx.alpha(0xFFFFFFFF, 0.35f * f)).additive().draw(g);
        }
        float cx = x + cw / 2f, iy = y + 44;
        Shapes.circle(cx, iy, 20).fill(0).glow(14, Gfx.alpha(color, 0.22f + 0.2f * lift)).additive().draw(g);
        Shapes.circle(cx, iy, 16).fillV(Gfx.alpha(color, 0.3f), Gfx.alpha(TowerHud.DEEP, 0.55f)).border(0.7f, Gfx.alpha(color, 0.8f)).draw(g);
        Shapes.ring(cx, iy, 19, 0.6f).fill(Gfx.alpha(color, 0.5f)).dashes(16, 0.5f).rotation(Anim.loop(14f) + i * 0.3f).draw(g);
        Shapes.icon(icon, cx, iy, 19 + 2 * lift).fillV(0xFFFFFFFF, Gfx.mix(color, 0xFFFFFFFF, 0.35f)).glow(3, Gfx.alpha(color, 0.7f)).draw(g);
    }

    /** How to take it, at the card's foot. */
    private void keyLine(GuiGraphics g, int i, float x, float y, float cw, float ch, boolean over, int color, String word) {
        String key = String.valueOf(i + 1);
        float kw = Ui.keycapWidth(10, key);
        float tw = SysFont.width(word, 6f, true);
        float bx = x + cw / 2f - (kw + 4 + tw) / 2f;
        float by = y + ch - 17;
        Ui.keycap(g, bx, by, 10, key, over ? 0xFFFFFFFF : color);
        SysFont.draw(g, word, bx + kw + 4, by + 2.2f, 6f, over ? SystemTheme.TEXT : SystemTheme.TEXT_SOFT, true, 0f);
    }

    // ---------------------------------------------------------------- blessings

    private Blessing blessingAt(int i) {
        return Blessing.byIndex(offer.get(i, 0));
    }

    /** The rank it will have once taken. */
    private int rankAt(int i) {
        return Math.max(1, offer.get(i, 1));
    }

    private float blessingNeeds(int i, float cw) {
        Blessing b = blessingAt(i);
        float h = 72;
        h += Math.min(2, SysFont.wrap(b.title(), 7.5f, true, cw - 14).size()) * 7.5f * SysFont.LINE + 9;
        h += Math.min(4, SysFont.wrap(b.description(rankAt(i)), 6f, false, cw - 20).size()) * 6f * SysFont.LINE + 4;
        if (b.max > 1) h += 10;
        return h + 26;
    }

    private void blessing(GuiGraphics g, int i, float t, int mouseX, int mouseY) {
        Blessing b = blessingAt(i);
        int rank = rankAt(i);
        float cw = cardW(), ch = cardH();
        float x = cardX(i), y0 = cardY();
        float[] m = motion(i, t, mouseX, mouseY, x, y0, cw, ch);
        if (m[3] <= 0.01f) return;
        boolean over = m[0] > 0;
        float y = y0 + (1 - m[3]) * 24 - m[1] * 4;
        float old = Gfx.fade(m[2]);
        frame(g, i, x, y, cw, ch, GOLD, m[1], icon(b));
        float cx = x + cw / 2f;
        String chip = rank <= 1 ? Component.translatable("tower.beyondsolo.choice.new").getString()
                : Component.translatable("tower.beyondsolo.choice.rank", ROMAN[Math.min(3, rank)]).getString();
        chip = chip.toUpperCase(Locale.ROOT);
        float chipW = SysFont.width(chip, 5.6f, true) + 9;
        Ui.chip(g, cx - chipW / 2f, y + 8, 10, chip, 5.6f, rank <= 1 ? Gfx.mix(GOLD, SystemTheme.TEXT_SOFT, 0.4f) : GOLD, rank > 1);
        float ty = y + 70;
        for (SysFont.Line line : first(SysFont.wrap(b.title(), 7.5f, true, cw - 14), 2)) {
            SysFont.draw(g, line, cx, ty, 0xFFFFF1C8, 0.5f);
            ty += 7.5f * SysFont.LINE;
        }
        ty += 4;
        Ui.divider(g, x + 14, ty, cw - 28, Gfx.alpha(GOLD, 0.3f));
        ty += 5;
        for (SysFont.Line line : first(SysFont.wrap(b.description(rank), 6f, false, cw - 20), 4)) {
            SysFont.draw(g, line, cx, ty, SystemTheme.TEXT, 0.5f);
            ty += 6f * SysFont.LINE;
        }
        if (b.max > 1) {
            // how many times of its most it will have been taken
            ty += 4;
            float gap = 7;
            float px = cx - gap * (b.max - 1) / 2f;
            for (int n = 0; n < b.max; n++) {
                boolean had = n < rank - 1, now = n == rank - 1;
                Shapes.circle(px + n * gap, ty + 2, 2.2f).fill(had ? GOLD : now ? Gfx.alpha(GOLD, 0.6f + 0.4f * Anim.pulse(1.6f)) : Gfx.alpha(GOLD, 0.15f))
                        .border(0.5f, Gfx.alpha(GOLD, 0.7f)).draw(g);
            }
        }
        keyLine(g, i, x, y, cw, ch, over, GOLD, Component.translatable("tower.beyondsolo.choice.take").getString());
        Gfx.setAlpha(old);
    }

    // ---------------------------------------------------------------- doors

    private TowerFloors.Door doorAt(int i) {
        return new TowerFloors.Door(TowerFloors.Kind.byIndex(offer.get(i, 0)), TowerFloors.Twist.byIndex(offer.get(i, 1)), Math.max(1, offer.get(i, 2)),
                TowerFloors.Reward.byIndex(offer.get(i, 3)));
    }

    /** What the floor asks; a gatekeeper's own name. */
    private Component asks(TowerFloors.Door d) {
        return d.kind().boss() ? TowerFloors.keeperName(d.landing(offer.floor())) : d.kind().title();
    }

    /** What clearing it gives on top of its XP and gold. */
    private Component gives(TowerFloors.Door d) {
        int landing = d.landing(offer.floor());
        if (d.kind() == TowerFloors.Kind.LORD) return Component.translatable("tower.beyondsolo.reward.lord");
        if (d.kind() == TowerFloors.Kind.KEEPER) {
            return Component.translatable(TowerFloors.endless(landing) ? "tower.beyondsolo.reward.keeper_spire" : "tower.beyondsolo.reward.keeper");
        }
        return d.reward().title();
    }

    private float doorNeeds(int i, float cw) {
        TowerFloors.Door d = doorAt(i);
        float h = 72;
        h += Math.min(2, SysFont.wrap(d.kind().label(), 7.5f, true, cw - 14).size()) * 7.5f * SysFont.LINE + 8;
        h += 9;
        h += Math.min(3, SysFont.wrap(asks(d), 6f, false, cw - 20).size()) * 6f * SysFont.LINE + 4;
        if (d.twist() != TowerFloors.Twist.NONE) {
            h += 13 + Math.min(3, SysFont.wrap(d.twist().description(), 5.6f, false, cw - 20).size()) * 5.6f * SysFont.LINE + 3;
        }
        h += 6 + Math.min(2, SysFont.wrap(gives(d), 6f, false, cw - 34).size()) * 6f * SysFont.LINE;
        return h + 26;
    }

    private void door(GuiGraphics g, int i, float t, int mouseX, int mouseY) {
        TowerFloors.Door d = doorAt(i);
        int landing = d.landing(offer.floor());
        int color = color(d.kind());
        float cw = cardW(), ch = cardH();
        float x = cardX(i), y0 = cardY();
        float[] m = motion(i, t, mouseX, mouseY, x, y0, cw, ch);
        if (m[3] <= 0.01f) return;
        boolean over = m[0] > 0;
        float y = y0 + (1 - m[3]) * 24 - m[1] * 4;
        float old = Gfx.fade(m[2]);
        frame(g, i, x, y, cw, ch, color, m[1], icon(d.kind()));
        float cx = x + cw / 2f;
        // how far its stair climbs
        String climb = Component.translatable(d.climb() == 1 ? "tower.beyondsolo.choice.climb.one" : "tower.beyondsolo.choice.climb", d.climb())
                .getString().toUpperCase(Locale.ROOT);
        float chipW = SysFont.width(climb, 5.6f, true) + 9;
        Ui.chip(g, cx - chipW / 2f, y + 8, 10, climb, 5.6f, d.climb() >= 3 ? GOLD : Gfx.mix(color, 0xFFFFFFFF, 0.3f), d.climb() >= 3);
        float ty = y + 70;
        for (SysFont.Line line : first(SysFont.wrap(d.kind().label(), 7.5f, true, cw - 14), 2)) {
            SysFont.draw(g, line, cx, ty, Gfx.mix(color, 0xFFFFFFFF, 0.6f), 0.5f);
            ty += 7.5f * SysFont.LINE;
        }
        SysFont.draw(g, TowerFloors.floorLabel(landing).getString(), cx, ty + 0.5f, 6f, SystemTheme.TEXT_SOFT, false, 0.5f);
        ty += 12;
        Ui.divider(g, x + 14, ty, cw - 28, Gfx.alpha(color, 0.3f));
        ty += 5;
        for (SysFont.Line line : first(SysFont.wrap(asks(d), 6f, false, cw - 20), 3)) {
            SysFont.draw(g, line, cx, ty, SystemTheme.TEXT, 0.5f);
            ty += 6f * SysFont.LINE;
        }
        ty += 4;
        if (d.twist() != TowerFloors.Twist.NONE) {
            // the twist, what it pays, and what it does
            String name = d.twist().title().getString().toUpperCase(Locale.ROOT);
            String pay = Component.translatable("tower.beyondsolo.choice.twist_pay", Math.round((d.twist().reward - 1) * 100)).getString();
            float tw = SysFont.width(name, 5.4f, true);
            float nw = tw + 14;
            float pw = SysFont.width(pay, 5.4f, false);
            float tx = cx - (nw + 4 + pw) / 2f;
            // a pill with the flame before the name
            Shapes.pill(tx, ty, nw, 9).fill(Gfx.alpha(TowerHud.EMBER, 0.22f)).border(0.75f, Gfx.alpha(TowerHud.EMBER, 0.6f)).draw(g);
            Shapes.icon(Icons.FLAME, tx + 5.5f, ty + 4.5f, 6).fill(0xFFFFFFFF).draw(g);
            SysFont.draw(g, name, tx + 10 + tw / 2f, SysFont.centerY(ty, 9, 5.4f), 5.4f, Gfx.mix(TowerHud.EMBER, 0xFFFFFFFF, 0.3f), true, 0.5f);
            SysFont.text(g, pay, tx + nw + 4, ty + 1.8f, 5.4f, 0xFFFFC9A8);
            ty += 13;
            for (SysFont.Line line : first(SysFont.wrap(d.twist().description(), 5.6f, false, cw - 20), 3)) {
                SysFont.draw(g, line, cx, ty, SystemTheme.TEXT_DIM, 0.5f);
                ty += 5.6f * SysFont.LINE;
            }
            ty += 3;
        }
        // what it gives
        Ui.divider(g, x + 14, ty, cw - 28, Gfx.alpha(color, 0.3f));
        ty += 6;
        List<SysFont.Line> gives = first(SysFont.wrap(gives(d), 6f, false, cw - 34), 2);
        int giveColor = d.reward() == TowerFloors.Reward.NONE && !d.kind().boss() ? SystemTheme.TEXT_DIM : 0xFFFFE6A8;
        Shapes.icon(icon(d), x + 15, ty + 3, 8).fill(giveColor).draw(g);
        for (SysFont.Line line : gives) {
            SysFont.draw(g, line, x + 22, ty, giveColor, 0f);
            ty += 6f * SysFont.LINE;
        }
        keyLine(g, i, x, y, cw, ch, over, color, Component.translatable("tower.beyondsolo.choice.go").getString());
        Gfx.setAlpha(old);
    }

    private void footer(GuiGraphics g, float t) {
        float k = Anim.outCubic(Anim.window(t, 0.6f, 0.9f));
        if (k <= 0) return;
        float old = Gfx.fade(k * (picked >= 0 ? 0 : 1));
        String hint = Component.translatable("tower.beyondsolo.choice.later").getString();
        String key = Component.translatable("key.keyboard.escape").getString();
        float kw = Ui.keycapWidth(10, key);
        float tw = SysFont.width(hint, 6.5f, false);
        float x = width / 2f - (kw + 5 + tw) / 2f;
        float y = cardY() + cardH() + 10;
        Ui.keycap(g, x, y, 10, key, SystemTheme.TEXT_DIM);
        SysFont.text(g, hint, x + kw + 5, y + 2, 6.5f, SystemTheme.TEXT_DIM);
        Gfx.setAlpha(old);
    }

    private void take(int i) {
        if (picked >= 0 || i < 0 || i >= count()) return;
        picked = i;
        pickedAt = Anim.now();
        int action = doors(offer) ? TowerActionPayload.PICK_DOOR : TowerActionPayload.PICK_BLESSING;
        PacketDistributor.sendToServer(new TowerActionPayload(action, offer.seq() << 3 | i));
        var sounds = Minecraft.getInstance().getSoundManager();
        if (doors(offer)) sounds.play(SimpleSoundInstance.forUI(SoundEvents.IRON_DOOR_CLOSE, 0.7f, 0.6f));
        else sounds.play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_CLUSTER_BREAK, 1.4f, 0.8f));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && picked < 0 && Anim.since(openedAt) > 0.4f) {
            for (int i = 0; i < count(); i++) {
                if (Ui.inside(mouseX, mouseY, cardX(i), cardY() - 4, cardW(), cardH() + 4)) {
                    take(i);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (picked < 0 && Anim.since(openedAt) > 0.4f && keyCode >= GLFW.GLFW_KEY_1 && keyCode < GLFW.GLFW_KEY_1 + count()) {
            take(keyCode - GLFW.GLFW_KEY_1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static <T> List<T> first(List<T> list, int n) {
        return list.size() <= n ? list : list.subList(0, n);
    }

    // ---------------------------------------------------------------- signs (the HUD uses them too)

    static ResourceLocation icon(Blessing b) {
        return Icons.named(switch (b) {
            case MIGHT -> "perk_might";
            case BULWARK -> "shield";
            case BLOODLUST -> "skill_bloodlust";
            case WELLSPRING -> "skill_tidewell";
            case FLEET -> "skill_tailwind";
            case KEEN -> "skill_keen_edge";
            case VIGOR -> "stat_vit";
            case SECOND_WIND -> "skill_second_wind";
            case THORNS -> "skill_crimson_thorns";
            case EXECUTIONER -> "skill_execution_order";
            case AEGIS -> "skill_aegis_dome";
            case AVARICE -> "coins";
        });
    }

    static ResourceLocation icon(TowerFloors.Kind k) {
        return Icons.named(switch (k) {
            case BATTLE -> "chronicle_sword";
            case ELITE -> "medal";
            case SIEGE -> "hourglass";
            case KEEPER -> "skull";
            case LORD -> "crown";
            case HUNT -> "skill_hunters_mark";
            case OBELISKS -> "skill_blood_geyser";
            case GAUNTLET -> "trap_spikes";
            case TREASURY -> "vault";
            case SANCTUM -> "skill_mending_light";
        });
    }

    private static ResourceLocation icon(TowerFloors.Door d) {
        if (d.kind().boss()) return d.kind() == TowerFloors.Kind.LORD ? Icons.CROWN : Icons.FLAG;
        return switch (d.reward()) {
            case BLESSING -> Icons.SPARKLE;
            case CACHE -> Icons.PACKAGE;
            case GOLD -> Icons.COINS;
            case NONE -> Icons.COIN;
        };
    }

    /** A door's colour: crimson for a fight, ember for a gatekeeper, gold for the treasury, jade for the sanctuary, steel for the traps. */
    static int color(TowerFloors.Kind k) {
        return switch (k) {
            case KEEPER, LORD -> TowerHud.EMBER;
            case TREASURY -> GOLD;
            case SANCTUM -> 0xFF7FE0C0;
            case GAUNTLET -> 0xFFB8C4D8;
            default -> TowerHud.CRIMSON;
        };
    }
}
