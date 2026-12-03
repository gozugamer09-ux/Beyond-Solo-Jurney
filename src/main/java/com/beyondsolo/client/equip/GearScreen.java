package com.beyondsolo.client.equip;

import com.beyondsolo.client.ClientEvents;
import com.beyondsolo.client.ClientSystemData;
import com.beyondsolo.client.SystemTheme;
import com.beyondsolo.client.gfx.Anim;
import com.beyondsolo.client.gfx.Gfx;
import com.beyondsolo.client.gfx.Icons;
import com.beyondsolo.client.gfx.Shapes;
import com.beyondsolo.client.gfx.SysFont;
import com.beyondsolo.client.gfx.Ui;
import com.beyondsolo.client.screen.SystemHeader;
import com.beyondsolo.client.screen.SystemScreen;
import com.beyondsolo.client.screen.SystemTabs;
import com.beyondsolo.equip.AccessoryItem;
import com.beyondsolo.equip.GearMenu;
import com.beyondsolo.item.ItemGrade;
import com.beyondsolo.system.Stat;
import com.beyondsolo.system.SystemData;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TridentItem;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The GEAR page: the inventory, drawn as a page of the System window. Left, the hunter: their figure with the armor
 * and the weapons in hand down one side and the six accessories down the other. Right, the stats the gear adds to,
 * the small crafting grid and the inventory. Before the System binds to the player it is a plain inventory in the
 * same glass, without the System's header or stats.
 */
public class GearScreen extends AbstractContainerScreen<GearMenu> {
    private static final int W = SystemScreen.WIDTH;
    private static final int H = SystemScreen.HEIGHT;

    // the hunter's card, and the figure in the middle of it
    private static final float CARD_X = 14, CARD_Y = 57, CARD_W = 176, CARD_H = 148;
    private static final float FIG_CX = CARD_X + CARD_W / 2f;
    // the stats and crafting cards above the inventory
    private static final float TOP_Y = 57, TOP_H = 60;
    private static final float STATS_X = 196, STATS_W = 85;
    private static final float CRAFT_X = 285, CRAFT_W = 83;

    /** The equipment slots, down the left column then the right. */
    private static final int[] EQUIP = {5, 52, 6, 7, 8, GearMenu.MAINHAND, GearMenu.OFFHAND, 46, 47, 48, 53, 49, 50, 51};
    /** A dormant window's accent, before the System. */
    private static final int DORMANT = 0xFF8FA3B8;

    @Nullable
    private SystemHeader header;
    private double openedAt = -1;
    private double closingAt = -1;
    private final ItemStack[] shown = new ItemStack[EQUIP.length];
    private final double[] equippedAt = new double[EQUIP.length];
    private final int[] lastGear = new int[Stat.values().length];
    private final double[] gearChangedAt = new double[Stat.values().length];
    private boolean first = true;
    private final List<float[]> buttons = new ArrayList<>();
    @Nullable
    private Stat hoveredStat;
    private boolean hoveredPoints;

    private static final int BTN_VANILLA = 0, BTN_POINTS = 1;

    public GearScreen(GearMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = W;
        imageHeight = H;
        for (int i = 0; i < EQUIP.length; i++) equippedAt[i] = -10;
        for (int i = 0; i < gearChangedAt.length; i++) gearChangedAt[i] = -10;
    }

    private static boolean awake() {
        return ClientSystemData.get().hasSystem();
    }

    private int accent() {
        return awake() ? SystemTheme.ACCENT : DORMANT;
    }

    @Override
    protected void init() {
        super.init();
        header = null;
        refreshHeader();
        // coming from the System window it is already open; from the key it opens like the window does
        if (openedAt < 0) openedAt = GearClient.fromWindow() && Anim.since(GearClient.requestedAt()) < 3 ? Anim.now() - 1 : Anim.now();
    }

    private boolean closing() {
        return closingAt >= 0;
    }

    /** The System's header once the System is bound (it can bind while the page is open), the plain title before. */
    private void refreshHeader() {
        if (header == null && awake()) {
            SystemHeader h = new SystemHeader(GearClient.GEAR_TAB);
            if (!h.isEmpty()) {
                header = h;
                SystemScreen.openOn(GearClient.GEAR_TAB);
            }
        } else if (header != null && !awake()) {
            header = null;
        }
    }

    // ------------------------------------------------------------------ frame

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float open = Anim.outCubic(Anim.progress(openedAt, 0.22f));
        if (closing()) open *= 1 - Anim.inCubic(Anim.progress(closingAt, 0.13f));
        track();
        float oldAlpha = Gfx.setAlpha(open);
        renderBlurredBackground(partialTick);
        try (var b = Shapes.batch(g)) {
            Shapes.vignette(0, 0, width, height, 0.15f, 1.5f).fill(0xC8040912).draw(g);
            Shapes.box(0, 0, width, height).fill(0x30040912).draw(g);
        }
        g.pose().pushPose();
        float scale = 0.95f + 0.05f * open;
        g.pose().translate(width / 2f, height / 2f, 0);
        g.pose().scale(scale, scale, 1f);
        g.pose().translate(-width / 2f, -height / 2f, 0);
        super.render(g, mouseX, mouseY, partialTick);
        g.pose().popPose();
        Gfx.setAlpha(oldAlpha);
        renderTooltip(g, mouseX, mouseY);
        extraTooltips(g, mouseX, mouseY);
    }

    /** Notes what changed since the last frame: a piece put on flashes its slot, a stat that gear moved lights up. */
    private void track() {
        for (int i = 0; i < EQUIP.length; i++) {
            ItemStack now = menu.slots.get(EQUIP[i]).getItem();
            if (!first && !now.isEmpty() && (shown[i] == null || !ItemStack.isSameItemSameComponents(now, shown[i]))) equippedAt[i] = Anim.now();
            shown[i] = now.copy();
        }
        SystemData d = ClientSystemData.get();
        for (Stat s : Stat.values()) {
            int gear = d.gear(s);
            if (!first && gear != lastGear[s.ordinal()]) gearChangedAt[s.ordinal()] = Anim.now();
            lastGear[s.ordinal()] = gear;
        }
        first = false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBg(g, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        try (var b = Shapes.batch(g)) {
            drawWindow(g, mouseX, mouseY);
        }
        drawFigure(g, mouseX, mouseY);
    }

    private void drawWindow(GuiGraphics g, int mouseX, int mouseY) {
        float x = leftPos;
        float y = topPos;
        int accent = accent();
        Ui.panel(g, x, y, W, H, 11, accent, awake() ? 1f : 0.35f);
        buttons.clear();
        if (header != null) {
            header.draw(g, x, y, mouseX, mouseY);
        } else {
            // before the System: a plain title where its header would be
            Shapes.icon(Icons.PACKAGE, x + 22, y + 22, 10).fill(Gfx.mix(accent, 0xFFFFFFFF, 0.3f)).draw(g);
            SysFont.spaced(g, Component.translatable("gear.beyondsolo.inventory").getString(), x + 31, y + 18, 9f, Gfx.mix(accent, 0xFFFFFFFF, 0.4f), true, 2f, 0f);
            Ui.divider(g, x + 16, y + 40, W - 32, Gfx.alpha(accent, 0.3f));
        }
        hunterCard(g, x, y, mouseX, mouseY);
        statsCard(g, x, y, mouseX, mouseY);
        craftCard(g, x, y);
        inventoryWell(g, x, y);
        hints(g, x, y, mouseX, mouseY);
    }

    // ------------------------------------------------------------------ left: the hunter

    private void hunterCard(GuiGraphics g, float x, float y, int mouseX, int mouseY) {
        int accent = accent();
        SystemData d = ClientSystemData.get();
        Player player = Minecraft.getInstance().player;
        float cx = x + FIG_CX;
        int glowColor = d.isAwakened() ? SystemTheme.rank(d.rank()) : accent;
        Ui.card(g, x + CARD_X, y + CARD_Y, CARD_W, CARD_H, 9, accent, 0.12f);

        // light behind and under the figure
        Shapes.circle(cx, y + 118, 3).fill(0x00FFFFFF).glow(52, Gfx.alpha(glowColor, 0.16f)).draw(g);
        float feet = y + 183;
        Shapes.box(cx - 32, feet - 4, 64, 8).radius(4).fill(Gfx.alpha(accent, 0.10f)).border(0.75f, Gfx.alpha(accent, 0.5f)).glow(6, Gfx.alpha(accent, 0.2f)).draw(g);
        Shapes.box(cx - 22, feet - 1.5f, 44, 3).radius(1.5f).fill(Gfx.alpha(Gfx.mix(accent, 0xFFFFFFFF, 0.4f), 0.25f + 0.15f * Anim.pulse(2.4f))).draw(g);
        // a slow ring of marks round the figure, as the System draws its circles
        Shapes.ring(cx, y + 120, 47, 0.6f).fill(Gfx.alpha(accent, 0.22f)).dashes(36, 0.35f).rotation(Anim.loop(40f)).draw(g);

        // the columns: armor and hands on the left, accessories on the right, each slot joined to the figure
        for (int i = 0; i < EQUIP.length; i++) slotCell(g, x, y, i, mouseX, mouseY);

        // who they are: the name over the figure, level, rank and class under it
        if (player != null) {
            String name = SysFont.fit(player.getName().getString(), 8f, true, 104);
            SysFont.draw(g, name, cx, y + CARD_Y + 4, 8f, SystemTheme.TEXT, true, 0.5f);
            if (!d.title().isEmpty()) {
                String title = SysFont.fit(Component.translatable(d.title()).getString(), 6f, false, 104);
                SysFont.draw(g, title, cx, y + CARD_Y + 13.5f, 6f, Gfx.mix(com.beyondsolo.client.chronicle.ChronicleClient.titleColor(d.title()), 0xFFFFFFFF, 0.2f), false, 0.5f);
            }
        }
        float iy = y + CARD_Y + CARD_H - 12;
        if (d.isAwakened()) {
            int rankColor = SystemTheme.rank(d.rank());
            int classColor = SystemTheme.playerClass(d.playerClass());
            com.beyondsolo.job.Subclass sub = com.beyondsolo.client.job.JobClient.subclass();
            if (sub != null) classColor = Gfx.opaque(sub.color());
            String lv = Component.translatable("gear.beyondsolo.level", d.level()).getString();
            String rank = d.rank().displayName().getString();
            String cls = (sub != null ? sub.displayName() : d.playerClass().displayName()).getString();
            float lw = SysFont.width(lv, 6.5f, true), rw = SysFont.width(rank, 6.5f, true), cw = SysFont.width(cls, 6.5f, true);
            float total = lw + rw + cw + 16;
            float lx = cx - total / 2f;
            SysFont.draw(g, lv, lx, iy, 6.5f, SystemTheme.TEXT, true, 0f);
            Shapes.circle(lx + lw + 4, iy + 2.6f, 1.2f).fill(SystemTheme.TEXT_DIM).draw(g);
            SysFont.draw(g, rank, lx + lw + 8, iy, 6.5f, rankColor, true, 0f);
            Shapes.circle(lx + lw + rw + 12, iy + 2.6f, 1.2f).fill(SystemTheme.TEXT_DIM).draw(g);
            SysFont.draw(g, cls, lx + lw + rw + 16, iy, 6.5f, Gfx.mix(classColor, 0xFFFFFFFF, 0.2f), true, 0f);
        } else {
            SysFont.draw(g, Component.translatable(d.hasSystem() ? "gear.beyondsolo.unevaluated" : "gear.beyondsolo.no_system").getString(),
                    cx, iy, 6f, SystemTheme.TEXT_DIM, false, 0.5f);
        }
    }

    /** One equipment slot's cell: its well, the joint to the figure, and the empty slot's icon or the lit frame of what is worn. */
    private void slotCell(GuiGraphics g, float x, float y, int i, int mouseX, int mouseY) {
        int index = EQUIP[i];
        Slot s = menu.slots.get(index);
        int accent = accent();
        float sx = x + s.x - 1;
        float sy = y + s.y - 1;
        boolean left = s.x < FIG_CX;
        ItemStack carried = menu.getCarried();
        boolean missing = index >= GearMenu.ACCESSORY_START && index < GearMenu.ACCESSORY_END && !menu.accessoryActive(index);
        boolean fits = !carried.isEmpty() && !missing && belongs(index, carried) && s.mayPlace(carried);
        // an accessory of this place's kind the hunter's level is still too low for: the place shows it, in red
        boolean tooLow = !carried.isEmpty() && !missing && !fits && s instanceof GearMenu.AccessorySlot a
                && carried.getItem() instanceof AccessoryItem acc && acc.kind().slot.equals(a.identifier);
        ItemGrade grade = ItemGrade.of(s.getItem());
        int edge = grade != null && grade != ItemGrade.COMMON ? 0xFF000000 | grade.color() : accent;

        // the joint: a short line from the cell towards the figure, with a node at its end
        float jy = sy + 9;
        float jx0 = left ? sx + 18 : sx;
        float jx1 = left ? jx0 + 5 : jx0 - 5;
        Shapes.box(Math.min(jx0, jx1), jy - 0.4f, 5, 0.8f).fill(Gfx.alpha(edge, s.hasItem() ? 0.6f : 0.25f)).draw(g);
        Shapes.circle(jx1, jy, 1.1f).fill(Gfx.alpha(edge, s.hasItem() ? 0.9f : 0.35f)).draw(g);

        if (missing) {
            Shapes.box(sx + 1, sy + 1, 16, 16).radius(3f).fill(Gfx.alpha(0xFF02050C, 0.6f)).border(0.5f, 0x18FFFFFF).draw(g);
            Shapes.icon(Icons.LOCK, sx + 9, sy + 9, 7).fill(Gfx.alpha(SystemTheme.TEXT_DIM, 0.45f)).draw(g);
            return;
        }
        if (tooLow) {
            float p = 0.5f + 0.5f * Anim.pulse(0.9f);
            Shapes.box(sx, sy, 18, 18).radius(3.5f).fillV(Gfx.alpha(0xFF3A1420, 0.8f), Gfx.alpha(0xFF1C0A12, 0.8f))
                    .border(1f, Gfx.alpha(SystemTheme.DANGER, 0.5f + 0.4f * p), Gfx.alpha(SystemTheme.DANGER, 0.15f))
                    .glow(2 + 2 * p, Gfx.alpha(SystemTheme.DANGER, 0.25f)).draw(g);
            if (!s.hasItem()) Shapes.icon(emptyIcon(index), sx + 9, sy + 9, 11).fill(Gfx.alpha(SystemTheme.DANGER, 0.35f)).draw(g);
            Shapes.circle(sx + 15.5f, sy + 2.5f, 3.4f).fill(0xF0200810).border(0.6f, Gfx.alpha(SystemTheme.DANGER, 0.9f)).draw(g);
            Shapes.icon(Icons.LOCK, sx + 15.5f, sy + 2.5f, 4.2f).fill(SystemTheme.DANGER).draw(g);
            return;
        }
        float pulse = fits ? 0.5f + 0.5f * Anim.pulse(0.9f) : 0;
        Shapes.box(sx, sy, 18, 18).radius(3.5f).fillV(Gfx.alpha(0xFF183052, 0.8f), Gfx.alpha(0xFF0D1C36, 0.8f))
                .border(fits ? 1f : 0.7f, Gfx.alpha(fits ? SystemTheme.GOOD : edge, fits ? 0.6f + 0.4f * pulse : s.hasItem() ? 0.7f : 0.35f),
                        Gfx.alpha(fits ? SystemTheme.GOOD : edge, 0.15f))
                .glow(fits ? 3 + 3 * pulse : s.hasItem() && grade != null && grade.shimmers() ? 3 : 0,
                        Gfx.alpha(fits ? SystemTheme.GOOD : edge, fits ? 0.35f * pulse + 0.15f : 0.3f)).draw(g);
        if (!s.hasItem()) {
            Shapes.icon(emptyIcon(index), sx + 9, sy + 9, 11).fill(Gfx.alpha(fits ? SystemTheme.GOOD : SystemTheme.TEXT_DIM, fits ? 0.75f : 0.42f)).draw(g);
        }
    }

    /**
     * Whether the carried stack is the kind of thing the place is for (the green pulse): armor and accessories go by
     * their own checks; the weapon place lights for weapons and tools of war, the off hand for what is held there.
     */
    private static boolean belongs(int index, ItemStack stack) {
        if (index == GearMenu.MAINHAND) {
            Item item = stack.getItem();
            return item instanceof ProjectileWeaponItem || item instanceof TridentItem
                    || stack.getAttributeModifiers().modifiers().stream().anyMatch(e -> e.attribute().equals(Attributes.ATTACK_DAMAGE));
        }
        if (index == GearMenu.OFFHAND) {
            Player p = Minecraft.getInstance().player;
            return p != null && p.getEquipmentSlotForItem(stack) == EquipmentSlot.OFFHAND;
        }
        return true;
    }

    private void drawFigure(GuiGraphics g, int mouseX, int mouseY) {
        Player player = Minecraft.getInstance().player;
        if (player == null || Gfx.alpha() <= 0.6f) return;
        float cx = leftPos + FIG_CX;
        float ax = (float) Math.atan((cx - mouseX) / 70f) + (float) Math.sin(Anim.now() * 0.7) * 0.18f;
        float ay = (float) Math.atan((topPos + 100 - mouseY) / 90f) * 0.6f;
        Shapes.flush(g);
        int x0 = Math.round(leftPos + CARD_X + 34);
        int x1 = Math.round(leftPos + CARD_X + CARD_W - 34);
        InventoryScreen.renderEntityInInventoryFollowsAngle(g, x0, topPos + 76, x1, topPos + 188, 50, 0.0625f, ax, ay, player);
    }

    // ------------------------------------------------------------------ right: stats, crafting, inventory

    private void statsCard(GuiGraphics g, float x, float y, int mouseX, int mouseY) {
        int accent = accent();
        SystemData d = ClientSystemData.get();
        float cx = x + STATS_X;
        float cy = y + TOP_Y;
        Ui.card(g, cx, cy, STATS_W, TOP_H, 7, accent, 0.08f);
        hoveredStat = null;
        if (!d.isAwakened()) {
            // before the System: what any adventurer can see of themselves
            SysFont.spaced(g, Component.translatable("gear.beyondsolo.vitals").getString(), cx + 6, cy + 4, 5.8f, SystemTheme.TEXT_DIM, true, 1.2f, 0f);
            Player p = Minecraft.getInstance().player;
            if (p == null) return;
            String[][] rows = {
                    {Component.translatable("gear.beyondsolo.vital.health").getString(), Math.round(p.getHealth()) + " / " + Math.round(p.getMaxHealth())},
                    {Component.translatable("gear.beyondsolo.vital.armor").getString(), String.valueOf(p.getArmorValue())},
                    {Component.translatable("gear.beyondsolo.vital.attack").getString(), BonusFormat.one(p.getAttributeValue(Attributes.ATTACK_DAMAGE))},
            };
            ResourceLocation[] icons = {Icons.HEART, Icons.SHIELD, Icons.GEAR_WEAPON};
            for (int i = 0; i < rows.length; i++) {
                float ry = cy + 15 + i * 13;
                Shapes.icon(icons[i], cx + 9, ry + 2.5f, 7).fill(Gfx.mix(accent, 0xFFFFFFFF, 0.2f)).draw(g);
                SysFont.text(g, rows[i][0], cx + 15, ry, 6.2f, SystemTheme.TEXT_SOFT);
                SysFont.draw(g, rows[i][1], cx + STATS_W - 6, ry, 6.5f, SystemTheme.TEXT, true, 1f);
            }
            return;
        }
        String label = Component.translatable("gear.beyondsolo.stats").getString();
        SysFont.spaced(g, label, cx + 6, cy + 4, 5.8f, SystemTheme.TEXT_DIM, true, 1.2f, 0f);
        // unspent points: a gold chip that leads to the Status page, only the number when the words would reach the label
        hoveredPoints = false;
        if (d.statPoints() > 0) {
            String pts = Component.translatable("gear.beyondsolo.points", d.statPoints()).getString();
            float pw = SysFont.width(pts, 5.5f, true) + 8;
            if (cx + STATS_W - 4 - pw < cx + 6 + SysFont.spacedWidth(label, 5.8f, true, 1.2f) + 4) {
                pts = "+" + d.statPoints();
                pw = SysFont.width(pts, 5.5f, true) + 8;
            }
            float px = cx + STATS_W - 4 - pw;
            boolean hover = Ui.inside(mouseX, mouseY, px, cy + 2.5f, pw, 8.5f);
            hoveredPoints = hover;
            float glow = Anim.pulse(1.6f);
            Shapes.pill(px, cy + 2.5f, pw, 8.5f).fill(Gfx.alpha(SystemTheme.GOLD, hover ? 0.32f : 0.16f)).border(0.6f, Gfx.alpha(SystemTheme.GOLD, 0.8f))
                    .glow(2 + 2 * glow, Gfx.alpha(SystemTheme.GOLD, 0.2f + 0.15f * glow)).draw(g);
            SysFont.draw(g, pts, px + pw / 2f, cy + 4.2f, 5.5f, SystemTheme.GOLD, true, 0.5f);
            buttons.add(new float[]{px, cy + 2.5f, pw, 8.5f, BTN_POINTS});
        }
        Stat[] stats = Stat.values();
        for (int i = 0; i < stats.length; i++) {
            Stat s = stats[i];
            float ry = cy + 13.5f + i * 9.2f;
            boolean hover = Ui.inside(mouseX, mouseY, cx + 2, ry - 1.5f, STATS_W - 4, 9);
            if (hover) {
                hoveredStat = s;
                Shapes.box(cx + 2, ry - 1.5f, STATS_W - 4, 9).radius(2.5f).fill(Gfx.alpha(accent, 0.12f)).draw(g);
            }
            float lit = 1 - Anim.outCubic(Anim.progress(gearChangedAt[i], 0.8f));
            int gear = d.gear(s);
            Shapes.icon(Icons.of(s), cx + 8.5f, ry + 2.6f, 6.5f).fill(Gfx.mix(accent, 0xFFFFFFFF, 0.2f + 0.5f * lit)).draw(g);
            SysFont.title(g, s.displayName(), cx + 14, ry, 6.2f, Gfx.mix(SystemTheme.TEXT_SOFT, SystemTheme.TEXT, hover ? 1 : 0));
            String total = String.valueOf(d.total(s));
            float right = cx + STATS_W - 6;
            float size = 6.8f + lit * 1.2f;
            SysFont.draw(g, total, right, ry - lit * 0.6f, size, Gfx.mix(SystemTheme.TEXT, SystemTheme.GOOD, lit), true, 1f);
            if (gear > 0) {
                String plus = "+" + gear;
                float tw = SysFont.width(total, size, true);
                SysFont.draw(g, plus, right - tw - 3, ry + 0.8f, 5.4f, Gfx.mix(SystemTheme.GOOD, 0xFFFFFFFF, lit * 0.5f), true, 1f);
            }
        }
    }

    private void craftCard(GuiGraphics g, float x, float y) {
        int accent = accent();
        float cx = x + CRAFT_X;
        float cy = y + TOP_Y;
        Ui.card(g, cx, cy, CRAFT_W, TOP_H, 7, accent, 0.08f);
        SysFont.spaced(g, Component.translatable("gear.beyondsolo.craft").getString(), cx + 6, cy + 4, 5.8f, SystemTheme.TEXT_DIM, true, 1.2f, 0f);
        for (int i = GearMenu.GRID_START; i < GearMenu.GRID_END; i++) {
            Slot s = menu.slots.get(i);
            Shapes.box(x + s.x - 1, y + s.y - 1, 18, 18).radius(3.5f).fillV(0x70183052, 0x700D1C36).border(0.6f, Gfx.alpha(accent, 0.3f), Gfx.alpha(accent, 0.1f)).draw(g);
        }
        Slot result = menu.slots.get(GearMenu.RESULT);
        boolean made = result.hasItem();
        float ax = x + GearMenu.GRID_X + 36 + 2;
        float ay = y + GearMenu.RESULT_Y + 8;
        Shapes.icon(Icons.ARROW, ax + 6, ay, 8).fill(Gfx.alpha(made ? SystemTheme.ACCENT_BRIGHT : SystemTheme.TEXT_DIM, made ? 0.9f : 0.5f)).draw(g);
        float rx = x + result.x - 3;
        float ry = y + result.y - 3;
        Shapes.box(rx, ry, 22, 22).radius(5).fillV(Gfx.alpha(0xFF1E3B66, 0.8f), Gfx.alpha(0xFF0D1C36, 0.8f))
                .border(0.8f, Gfx.alpha(made ? SystemTheme.ACCENT_BRIGHT : accent, made ? 0.9f : 0.4f), Gfx.alpha(accent, 0.15f))
                .glow(made ? 4 + 2 * Anim.pulse(1.4f) : 0, Gfx.alpha(accent, 0.35f)).draw(g);
    }

    private void inventoryWell(GuiGraphics g, float x, float y) {
        int accent = accent();
        float ix = x + GearMenu.INV_X;
        float iw = 9 * 18;
        Shapes.box(ix - 4, y + GearMenu.INV_Y - 4, iw + 8, GearMenu.HOTBAR_Y - GearMenu.INV_Y + 18 + 8).radius(7)
                .fillV(0x50050B18, 0x80050B18).border(0.75f, Gfx.alpha(accent, 0.19f), Gfx.alpha(accent, 0.06f)).draw(g);
        int selected = Minecraft.getInstance().player == null ? -1 : Minecraft.getInstance().player.getInventory().selected;
        for (int i = GearMenu.INV_START; i < GearMenu.HOTBAR_END; i++) {
            Slot s = menu.slots.get(i);
            float sx = x + s.x - 1;
            float sy = y + s.y - 1;
            boolean hotbar = i >= GearMenu.HOTBAR_START;
            boolean held = hotbar && i - GearMenu.HOTBAR_START == selected;
            Shapes.box(sx, sy, 18, 18).radius(3.5f).fillV(hotbar ? 0x80203A60 : 0x70183052, 0x700D1C36)
                    .border(held ? 0.9f : 0.6f, Gfx.alpha(held ? SystemTheme.ACCENT_BRIGHT : accent, held ? 0.75f : hotbar ? 0.31f : 0.19f), Gfx.alpha(accent, 0.06f)).draw(g);
        }
    }

    /** Key hints along the bottom: shift-click, the key that closes the page, and Minecraft's own inventory. */
    private void hints(GuiGraphics g, float x, float y, int mouseX, int mouseY) {
        int accent = accent();
        float hy = y + H - 22;
        Ui.divider(g, x + 16, hy - 6, W - 32, Gfx.alpha(accent, 0.25f));
        float kx = x + CARD_X + 2;
        kx += Ui.keycap(g, kx, hy, 9, Component.translatable("storage.beyondsolo.key.shift").getString(), accent) + 3;
        String a = Component.translatable("gear.beyondsolo.hint.move").getString();
        SysFont.text(g, a, kx, hy + 1.5f, 6f, SystemTheme.TEXT_SOFT);
        kx += SysFont.width(a, 6f, false) + 10;
        kx += Ui.keycap(g, kx, hy, 9, keyName(Minecraft.getInstance().options.keyInventory), accent) + 3;
        String b = Component.translatable("gear.beyondsolo.hint.close").getString();
        SysFont.text(g, b, kx, hy + 1.5f, 6f, SystemTheme.TEXT_SOFT);

        // Minecraft's own inventory, on the right: a button as well as a key
        String label = Component.translatable("gear.beyondsolo.hint.vanilla").getString();
        String key = GearClient.VANILLA_INVENTORY.getTranslatedKeyMessage().getString().toUpperCase();
        float lw = SysFont.width(label, 6f, false);
        float kw = Ui.keycapWidth(9, key);
        float bw = kw + 3 + lw + 8;
        float bx = x + W - 16 - bw;
        boolean hover = Ui.inside(mouseX, mouseY, bx, hy - 2, bw, 13);
        if (hover) Shapes.box(bx, hy - 2, bw, 13).radius(4).fill(Gfx.alpha(accent, 0.14f)).border(0.5f, Gfx.alpha(accent, 0.5f)).draw(g);
        Ui.keycap(g, bx + 4, hy, 9, key, accent);
        SysFont.text(g, label, bx + 4 + kw + 3, hy + 1.5f, 6f, hover ? SystemTheme.TEXT : SystemTheme.TEXT_SOFT);
        buttons.add(new float[]{bx, hy - 2, bw, 13, BTN_VANILLA});
    }

    private static String keyName(KeyMapping k) {
        String s = k.getTranslatedKeyMessage().getString().toUpperCase();
        return s.length() > 5 ? s.substring(0, 5) : s;
    }

    // ------------------------------------------------------------------ over the items

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        try (var b = Shapes.batch(g)) {
            // a piece put on: its slot rings out
            for (int i = 0; i < EQUIP.length; i++) {
                float t = Anim.progress(equippedAt[i], 0.6f);
                if (t >= 1f) continue;
                Slot s = menu.slots.get(EQUIP[i]);
                ItemGrade grade = ItemGrade.of(s.getItem());
                int c = grade != null && grade != ItemGrade.COMMON ? 0xFF000000 | grade.color() : SystemTheme.ACCENT_BRIGHT;
                float k = Anim.outCubic(t);
                Shapes.ring(s.x + 8, s.y + 8, 9 + 9 * k, 1.4f * (1 - t) + 0.3f).fill(Gfx.alpha(c, 0.9f * (1 - t))).glow(4, Gfx.alpha(c, 0.4f * (1 - t))).draw(g);
                Shapes.box(s.x - 1, s.y - 1, 18, 18).radius(3.5f).fill(Gfx.alpha(c, 0.35f * (1 - k))).draw(g);
            }
        }
    }

    @Override
    protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mouseX, int mouseY, float partialTick) {
        if (!slot.isHighlightable()) return;
        int c = accent();
        Shapes.box(slot.x - 1, slot.y - 1, 18, 18).radius(3.5f).fill(Gfx.alpha(c, 0.18f)).border(0.9f, Gfx.alpha(Gfx.mix(c, 0xFFFFFFFF, 0.3f), 0.9f))
                .glow(4, Gfx.alpha(c, 0.45f)).draw(g);
    }

    /** The name of an empty equipment slot, and what gear adds to a stat. */
    private void extraTooltips(GuiGraphics g, int mouseX, int mouseY) {
        if (!menu.getCarried().isEmpty()) return;
        if (hoveredSlot != null && !hoveredSlot.hasItem()) {
            int i = indexOf(hoveredSlot.index);
            if (i >= 0) {
                List<Component> lines = new ArrayList<>();
                lines.add(Component.translatable("gear.beyondsolo.slot." + slotKey(hoveredSlot.index)));
                if (hoveredSlot.index >= GearMenu.ACCESSORY_START && hoveredSlot.index < GearMenu.ACCESSORY_END) {
                    lines.add(Component.translatable("gear.beyondsolo.slot.accessory_hint").withStyle(net.minecraft.ChatFormatting.GRAY));
                }
                g.renderComponentTooltip(font, lines, mouseX, mouseY);
            }
            return;
        }
        if (hoveredPoints) {
            int points = ClientSystemData.get().statPoints();
            g.renderComponentTooltip(font, List.of(Component.translatable("gear.beyondsolo.points.tip", points),
                    Component.translatable("gear.beyondsolo.points.click").withStyle(net.minecraft.ChatFormatting.GRAY)), mouseX, mouseY);
            return;
        }
        if (hoveredStat != null) {
            SystemData d = ClientSystemData.get();
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gear.beyondsolo.stat.total", hoveredStat.displayName(), d.total(hoveredStat)));
            lines.add(Component.translatable("gear.beyondsolo.stat.own", d.stat(hoveredStat)).withStyle(net.minecraft.ChatFormatting.GRAY));
            if (d.gear(hoveredStat) > 0) {
                lines.add(Component.translatable("gear.beyondsolo.stat.gear", d.gear(hoveredStat)).withStyle(s -> s.withColor(SystemTheme.GOOD & 0xFFFFFF)));
            }
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    private static int indexOf(int slotIndex) {
        for (int i = 0; i < EQUIP.length; i++) if (EQUIP[i] == slotIndex) return i;
        return -1;
    }

    private static ResourceLocation emptyIcon(int index) {
        return switch (slotKey(index)) {
            case "head" -> Icons.GEAR_HEAD;
            case "chest" -> Icons.GEAR_CHEST;
            case "legs" -> Icons.GEAR_LEGS;
            case "feet" -> Icons.GEAR_FEET;
            case "weapon" -> Icons.GEAR_WEAPON;
            case "offhand" -> Icons.GEAR_OFFHAND;
            case "necklace" -> Icons.GEAR_NECKLACE;
            case "earring" -> Icons.GEAR_EARRING;
            case "ring" -> Icons.GEAR_RING;
            case "back" -> Icons.GEAR_BACK;
            case "hands" -> Icons.GEAR_HANDS;
            default -> Icons.GEAR_BRACELET;
        };
    }

    /** The slot's name in the language files: head, chest, legs, feet, weapon, offhand, or the accessory's Curios slot. */
    static String slotKey(int index) {
        return switch (index) {
            case 5 -> "head";
            case 6 -> "chest";
            case 7 -> "legs";
            case 8 -> "feet";
            case GearMenu.MAINHAND -> "weapon";
            case GearMenu.OFFHAND -> "offhand";
            default -> index >= GearMenu.ACCESSORY_START && index < GearMenu.ACCESSORY_END
                    ? GearMenu.ACCESSORY_SLOTS[index - GearMenu.ACCESSORY_START] : "slot";
        };
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (closing()) return true;
        if (header != null) {
            int page = header.clicked(mouseX, mouseY);
            if (page >= 0) {
                if (page != header.selected()) goToTab(header.id(page));
                return true;
            }
        }
        for (float[] b : buttons) {
            if (!Ui.inside(mouseX, mouseY, b[0], b[1], b[2], b[3])) continue;
            press((int) b[4]);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** Presses one of the page's buttons (also for the UI test driver): 0 Minecraft's inventory, 1 the Status page. */
    public void press(int id) {
        SystemScreen.playClick();
        if (id == BTN_VANILLA) toVanilla();
        else if (id == BTN_POINTS) goToTab(SystemTabs.STATUS);
    }

    private void toVanilla() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.closeContainer();
        GearClient.openVanilla(mc);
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
        if (GearClient.VANILLA_INVENTORY.matches(keyCode, scanCode) && GearClient.VANILLA_INVENTORY.getKeyModifier().isActive(KeyConflictContext.GUI)) {
            toVanilla();
            return true;
        }
        if (header != null && ClientEvents.OPEN_SYSTEM.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_TAB && header != null) {
            goToTab(header.id(header.step(hasShiftDown() ? -1 : 1)));
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshHeader();
        if (closing() && Anim.progress(closingAt, 0.13f) >= 1f && minecraft != null && minecraft.player != null) minecraft.player.closeContainer();
    }

    @Override
    public void onClose() {
        if (!closing()) {
            closingAt = Anim.now();
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.9f, 0.2f));
        }
    }

    /** Short numbers for the vitals ("7", "7.5"). */
    private static final class BonusFormat {
        static String one(double v) {
            double r = Math.round(v * 10) / 10.0;
            return r == Math.floor(r) ? String.valueOf((long) r) : String.valueOf(r);
        }
    }

    /** Is this an accessory a stack the hunter can wear now (for the test driver)? */
    static boolean wearable(ItemStack stack) {
        Player p = Minecraft.getInstance().player;
        return p != null && stack.getItem() instanceof AccessoryItem a && a.wearableBy(p);
    }
}
