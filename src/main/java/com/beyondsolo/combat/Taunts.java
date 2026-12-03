package com.beyondsolo.combat;

import com.beyondsolo.BeyondSolo;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A taunt that holds: a monster made to turn on someone stays on them for a while, though others strike it in the
 * meantime (without this the first hit from anyone else took it back at once, and a cry that drives an army on was
 * undone by the army's first blow).
 */
@EventBusSubscriber(modid = BeyondSolo.MOD_ID)
public final class Taunts {
    private record Hold(LivingEntity by, long until) {}

    private static final Map<Mob, Hold> HOLDS = new WeakHashMap<>();

    /** Turns {@code mob} on {@code by} and keeps it there for {@code ticks}, unless {@code by} falls or goes. */
    public static void hold(Mob mob, LivingEntity by, int ticks) {
        mob.setTarget(by);
        if (mob.getTarget() == by) HOLDS.put(mob, new Hold(by, mob.level().getGameTime() + ticks));
    }

    /** Lets {@code mob} go before its time: its target can change again. */
    public static void release(Mob mob) {
        HOLDS.remove(mob);
    }

    /** Whether {@code mob} is held on {@code by} now. */
    public static boolean held(Mob mob, LivingEntity by) {
        Hold h = HOLDS.get(mob);
        return h != null && h.by == by && lasts(mob, h);
    }

    private static boolean lasts(Mob mob, Hold h) {
        return h.until > mob.level().getGameTime() && h.by.isAlive() && !h.by.isRemoved() && h.by.level() == mob.level();
    }

    @SubscribeEvent
    static void onChangeTarget(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide) return;
        Hold h = HOLDS.get(mob);
        if (h == null) return;
        if (!lasts(mob, h)) {
            HOLDS.remove(mob);
            return;
        }
        if (event.getNewAboutToBeSetTarget() != h.by) event.setCanceled(true);
    }

    private Taunts() {}
}
