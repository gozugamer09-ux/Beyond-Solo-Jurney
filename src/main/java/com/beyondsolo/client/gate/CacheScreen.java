package com.beyondsolo.client.gate;

import com.beyondsolo.client.ClientSystemData;
import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.economy.EconomyClient;
import com.beyondsolo.client.economy.GoldHud;
import com.beyondsolo.client.economy.ShopTab;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Icons;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.SysFont;
import com.beyondsolo.client.gfx.Ui;
import com.beyondsolo.client.screen.SystemScreen;
import com.beyondsolo.depths.HiddenRooms;
import com.beyondsolo.economy.SellPrices;
import com.beyondsolo.gate.RewardCacheBlockEntity;
import com.beyondsolo.network.CacheActionPayload;
import com.beyondsolo.network.CacheLootPayload;
import com.beyondsolo.system.PlayerRank;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * A reward cache's loot window ({@link RewardCacheBlockEntity}): what it holds, laid out in a grid. Click a stack to pick
 * it (again to let it go), then take the picks or sell them to the System; or take it all. What does not fit in the
 * inventory stays in the cache. Everyone with the window open sees what the others take. Esc, the inventory key or
 * walking away closes it; opening the cache again brings it back.
 */
public class CacheScreen extends Screen {
    private static final int COLS = 9;
    private static final float CELL = 22, PAD = 12, HEAD = 34, FOOT = 50, BTN_H = 17;
    /** A gate's System blue, a hidden chamber's violet, a red gate's blood red: the cache's own light. */
    private static final int[] ACCENTS = {SystemTheme.ACCENT, 0xFF000000 | HiddenRooms.VIOLET, 0xFFE0283C};
    private static final String[] TITLES = {"notify.beyondsolo.gate.cache.title", "notify.beyondsolo.depths.cache.title",
            "notify.beyondsolo.redgate.cache.title"};

    private final BlockPos pos;
    private final PlayerRank rank;
    private final int look;
    private int version;
    private List<ItemStack> loot;
    /** The picked stacks' places in the loot; cleared whenever the loot changes. */
    private final TreeSet<Integer> picks = new TreeSet<>();
    private final double openedAt = Anim.now();
    private double changedAt = -10;
    private int scroll;
    private final List<Object[]> hits = new ArrayList<>();

    private CacheScreen(CacheLootPayload p) {
        super(Component.translatable(TITLES[Mth.clamp(p.look(), 0, TITLES.length - 1)]));
        this.pos = p.pos();
        this.rank = PlayerRank.values()[Mth.clamp(p.rank(), 0, PlayerRank.values().length - 1)];
        this.look = Mth.clamp(p.look(), 0, ACCENTS.length - 1);
        this.version = p.version();
        this.loot = p.loot();
    }

    /** The server's word on a cache: open its window, show what is left in it, or close it once it is empty. */
    public static void onLoot(CacheLootPayload p) {
        Minecraft mc = Minecraft.getInstance();
        CacheScreen shown = mc.screen instanceof CacheScreen s && s.pos.equals(p.pos()) ? s : null;
        if (p.mode() == CacheLootPayload.CLOSE || p.loot().isEmpty()) {
            if (shown != null) shown.onClose();
        } else if (shown != null) {
            shown.refresh(p);
        } else if (p.mode() == CacheLootPayload.OPEN && (mc.screen == null || mc.screen instanceof CacheScreen)) {
            // never over another window (chat, inventory): opening the cache again brings it
            mc.setScreen(new CacheScreen(p));
        }
    }

    private void refresh(CacheLootPayload p) {
        version = p.version();
        loot = p.loot();
        picks.clear();
        changedAt = Anim.now();
    }

    @Override
    protected void init() {
        super.init();
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.4f, 0.5f));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
    }

    /** Closes once the hunter walks away or the cache is gone. */
    @Override
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        double reach = RewardCacheBlockEntity.REACH;
        if (mc.player == null || mc.level == null || !(mc.level.getBlockEntity(pos) instanceof RewardCacheBlockEntity)
                || mc.player.distanceToSqr(Vec3.atCenterOf(pos)) > reach * reach) onClose();
    }

    // ------------------------------------------------------------------ layout

    private int rows() {
        return Math.max(1, (loot.size() + COLS - 1) / COLS);
    }

    /** Up to five rows at once (fewer in a small window); the rest scroll. */
    private int shownRows() {
        return Mth.clamp(Math.min(rows(), (int) ((height - HEAD - FOOT - 24) / CELL)), 1, 5);
    }

    private float panelW() {
        return COLS * CELL + PAD * 2;
    }

    private float panelH() {
        return HEAD + shownRows() * CELL + FOOT;
    }

    private float cellX(float gx, int i) {
        return gx + (i % COLS) * CELL;
    }

    private float cellY(float gy, int i) {
        return gy + (i / COLS - scroll) * CELL;
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        hits.clear();
        float t = Anim.since(openedAt);
        float in = Anim.outCubic(Anim.clamp01(t / 0.25f));
        int accent = ACCENTS[look];
        float w = panelW(), h = panelH();
        float x = Math.round(width / 2f - w / 2f), y = Math.round(height / 2f - h / 2f + (1 - in) * 8);
        ItemStack tooltip = ItemStack.EMPTY;
        try (var batch = Shapes.batch(g)) {
            float old = Gfx.fade(in);
            float flash = 1 - Anim.clamp01(Anim.since(changedAt) / 0.4f);
            Ui.panel(g, x, y, w, h, 10, accent, 0.35f + 0.45f * flash);
            header(g, x, y, w, accent, mouseX, mouseY);
            tooltip = grid(g, x + PAD, y + HEAD, accent, mouseX, mouseY, t);
            footer(g, x, y + h - FOOT, w, accent, mouseX, mouseY);
            Gfx.setAlpha(old);
        }
        if (!tooltip.isEmpty()) g.renderTooltip(font, tooltip, mouseX, mouseY);
    }

    private void header(GuiGraphics g, float x, float y, float w, int accent, int mouseX, int mouseY) {
        // pick everything (to sell it all), or let it all go
        boolean all = !loot.isEmpty() && picks.size() == loot.size();
        String label = Component.translatable(all ? "gate.beyondsolo.cache.clear" : "gate.beyondsolo.cache.pick_all").getString().toUpperCase(Locale.ROOT);
        float lw = SysFont.width(label, 5.6f, true) + 9;
        float lx = x + w - PAD - lw;
        boolean over = Ui.inside(mouseX, mouseY, lx, y + 9.5f, lw, 10);
        Ui.chip(g, lx, y + 9.5f, 10, label, 5.6f, over ? 0xFFFFFFFF : accent, false);
        hits.add(new Object[]{"all", lx, y + 9.5f, lw, 10f, -1});
        // the cache's name and rank, in what room is left
        String rk = Component.translatable("box.beyondsolo.rank", rank.displayName()).getString().toUpperCase(Locale.ROOT);
        float rw = SysFont.width(rk, 5.6f, true) + 9;
        float room = lx - 8 - rw - 6 - (x + PAD);
        String title = getTitle().getString().toUpperCase(Locale.ROOT);
        int tc = Gfx.mix(accent, 0xFFFFFFFF, 0.45f);
        float tw = SysFont.spacedWidth(title, 8f, true, 2.2f);
        if (tw <= room) {
            SysFont.spaced(g, title, x + PAD, y + 11, 8f, tc, true, 2.2f, 0f);
        } else {
            title = SysFont.fit(title, 8f, true, room);
            SysFont.title(g, title, x + PAD, y + 11, 8f, tc);
            tw = SysFont.width(title, 8f, true);
        }
        Ui.chip(g, x + PAD + tw + 6, y + 9.5f, 10, rk, 5.6f, Gfx.opaque(rank.color()), true);
        Ui.divider(g, x + PAD, y + 26, w - PAD * 2, Gfx.alpha(accent, 0.35f));
    }

    /** The loot. Returns the stack under the mouse, for its tooltip. */
    private ItemStack grid(GuiGraphics g, float gx, float gy, int accent, int mouseX, int mouseY, float t) {
        int shown = shownRows();
        int max = Math.max(0, rows() - shown);
        scroll = Mth.clamp(scroll, 0, max);
        int first = scroll * COLS, last = Math.min(loot.size(), first + shown * COLS);
        float size = CELL - 2;
        ItemStack hover = ItemStack.EMPTY;
        // every cell first, then every item (a shape and an item are different draws)
        for (int i = first; i < last; i++) {
            float cx = cellX(gx, i), cy = cellY(gy, i);
            int gc = ShopTab.gradeColor(loot.get(i));
            boolean on = picks.contains(i);
            boolean over = Ui.inside(mouseX, mouseY, cx, cy, size, size);
            if (over) hover = loot.get(i);
            int edge = on ? Gfx.mix(accent, 0xFFFFFFFF, 0.3f) : gc;
            Shapes.box(cx, cy, size, size).radius(4)
                    .fill(Gfx.alpha(on ? accent : gc, on ? 0.3f : over ? 0.2f : 0.1f))
                    .border(on ? 1.1f : 0.6f, Gfx.alpha(edge, on ? 0.95f : over ? 0.7f : 0.4f))
                    .glow(on ? 3 : 0, Gfx.alpha(accent, 0.5f)).draw(g);
            hits.add(new Object[]{"cell", cx, cy, size, size, i});
        }
        for (int i = first; i < last; i++) {
            float k = Anim.outBack(Anim.window(t, 0.08f + 0.012f * (i - first), 0.3f + 0.012f * (i - first)));
            if (k <= 0.05f) continue;
            ItemStack s = loot.get(i);
            g.pose().pushPose();
            g.pose().translate(cellX(gx, i) + size / 2f, cellY(gy, i) + size / 2f, 0);
            g.pose().scale(k, k, 1);
            g.renderItem(s, -8, -8);
            g.renderItemDecorations(font, s, -8, -8);
            g.pose().popPose();
        }
        // a picked stack's check, over its item
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        for (int i : picks) {
            if (i < first || i >= last) continue;
            float cx = cellX(gx, i) + size - 3, cy = cellY(gy, i) + 3;
            Shapes.circle(cx, cy, 3.4f).fill(accent).border(0.5f, 0xFFFFFFFF).draw(g);
            Shapes.icon(Icons.CHECK, cx, cy, 5.5f).fill(0xFF06101E).draw(g);
        }
        g.pose().popPose();
        if (max > 0) {
            float gh = shown * CELL;
            float knob = Math.max(10, gh * shown / rows());
            Shapes.pill(gx + COLS * CELL + 2, gy + (gh - knob) * scroll / max, 2, knob).fill(Gfx.alpha(accent, 0.5f)).draw(g);
        }
        return hover;
    }

    private void footer(GuiGraphics g, float x, float y, float w, int accent, int mouseX, int mouseY) {
        Ui.divider(g, x + PAD, y + 4, w - PAD * 2, Gfx.alpha(accent, 0.35f));
        long worth = 0;
        for (int i : picks) worth += SellPrices.of(loot.get(i));
        boolean any = !picks.isEmpty();
        boolean system = ClientSystemData.get().hasSystem();
        String info = !any ? Component.translatable("gate.beyondsolo.cache.hint").getString()
                : !system ? Component.translatable("shop.beyondsolo.refused.no_system").getString()
                : Component.translatable("gate.beyondsolo.cache.picked", picks.size(), EconomyClient.format(worth)).getString();
        SysFont.text(g, SysFont.fit(info, 6f, false, w - PAD * 2), x + PAD, y + 10, 6f, any ? SystemTheme.TEXT_SOFT : SystemTheme.TEXT_DIM);
        float bw = (w - PAD * 2 - 12) / 3f, by = y + 24;
        button(g, x + PAD, by, bw, Component.translatable("gate.beyondsolo.cache.take").getString(), accent, any, mouseX, mouseY, "take");
        boolean sells = any && system && worth > 0;
        String sell = sells ? Component.translatable("gate.beyondsolo.cache.sell_for", EconomyClient.format(worth)).getString()
                : Component.translatable("gate.beyondsolo.cache.sell").getString();
        button(g, x + PAD + bw + 6, by, bw, sell, GoldHud.GOLD, sells, mouseX, mouseY, "sell");
        button(g, x + PAD + (bw + 6) * 2, by, bw, Component.translatable("gate.beyondsolo.cache.take_all").getString(), accent, true, mouseX, mouseY, "take_all");
    }

    private void button(GuiGraphics g, float x, float y, float w, String label, int color, boolean enabled, int mouseX, int mouseY, String action) {
        boolean over = enabled && Ui.inside(mouseX, mouseY, x, y, w, BTN_H);
        int c = enabled ? color : SystemTheme.TEXT_DIM;
        Shapes.pill(x, y, w, BTN_H).fillV(Gfx.alpha(c, over ? 0.42f : 0.24f), Gfx.alpha(Gfx.shade(c, -0.4f), over ? 0.3f : 0.14f))
                .border(0.9f, Gfx.alpha(Gfx.mix(c, 0xFFFFFFFF, 0.25f), enabled ? 0.95f : 0.35f), Gfx.alpha(c, 0.3f))
                .glow(enabled ? (over ? 6 : 3) : 0, Gfx.alpha(c, 0.3f)).draw(g);
        SysFont.draw(g, SysFont.fit(label, 6.5f, true, w - 8), x + w / 2f, SysFont.centerY(y, BTN_H, 6.5f), 6.5f,
                enabled ? SystemTheme.TEXT : SystemTheme.TEXT_DIM, true, 0.5f);
        if (enabled) hits.add(new Object[]{action, x, y, w, BTN_H, -1});
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && Anim.since(openedAt) > 0.2f) {
            for (int n = hits.size() - 1; n >= 0; n--) {
                Object[] hit = hits.get(n);
                if (!Ui.inside(mouseX, mouseY, (float) hit[1], (float) hit[2], (float) hit[3], (float) hit[4])) continue;
                switch ((String) hit[0]) {
                    case "cell" -> {
                        int i = (int) hit[5];
                        if (!picks.remove(i)) picks.add(i);
                        SystemScreen.playTick(picks.contains(i) ? 1.7f : 1.3f);
                    }
                    case "all" -> {
                        if (picks.size() == loot.size()) picks.clear();
                        else for (int i = 0; i < loot.size(); i++) picks.add(i);
                        SystemScreen.playTick(1.5f);
                    }
                    case "take" -> send(CacheActionPayload.TAKE);
                    case "sell" -> send(CacheActionPayload.SELL);
                    case "take_all" -> send(CacheActionPayload.TAKE_ALL);
                    default -> {
                        continue;
                    }
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Asks the server to take or sell; the window shows the result when the cache's new list comes back. */
    private void send(int action) {
        PacketDistributor.sendToServer(new CacheActionPayload(pos, version, action, List.copyOf(picks)));
        SystemScreen.playClick();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY != 0) scroll -= (int) Math.signum(scrollY);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (minecraft != null && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
