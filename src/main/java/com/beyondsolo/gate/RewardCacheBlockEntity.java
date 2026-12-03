package com.beyondsolo.gate;

import com.beyondsolo.network.CacheActionPayload;
import com.beyondsolo.network.CacheLootPayload;
import com.beyondsolo.notify.Notifications;
import com.beyondsolo.notify.SystemNotification;
import com.beyondsolo.registry.ModBlockEntities;
import com.beyondsolo.system.PlayerRank;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

/**
 * The boss's reward: comes down out of a beam of light (the renderer plays the fall from {@link #droppedAt}), lands
 * with a ring of light, and waits. Opening it plays the lid animation, then its light bursts, the loot is listed in a
 * pop-up and its window opens ({@code client.gate.CacheScreen}): the loot stays inside, to be taken or sold to the
 * System a pick at a time, or taken all at once, by anyone who opens it. It used to throw the loot out in a ring, and
 * whatever fell in lava was lost (Yordan, 2026-12-03). It fades away once it is empty. The Arbiter's cache still
 * throws its one legendary weapon up out of the light, and fades a little while later.
 */
public class RewardCacheBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int DROP_TICKS = 34;
    public static final int BURST_DELAY = 16;
    public static final int LINGER_TICKS = 20 * 12;
    /** How far from the cache its window works. */
    public static final double REACH = 8;

    public static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.beyondsolo.reward_cache.idle");
    public static final RawAnimation OPEN = RawAnimation.begin().thenPlayAndHold("animation.beyondsolo.reward_cache.open");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private PlayerRank rank = PlayerRank.E;
    @Nullable private BossKind boss;
    private boolean ascended;
    private long droppedAt = -1;
    private long openedAt = -1;
    private boolean burst;
    /** The Arbiter's cache: one legendary weapon instead of a gate's loot. */
    private boolean legendary;
    /** A hidden chamber's cache ({@code depths.HiddenRooms}): violet light, and now and then a dungeon key. */
    private boolean hidden;
    @Nullable private java.util.UUID legendaryFor;
    /** A red gate's cache ({@code redgate.RedGates}): blood-red light, its rank's loot twice over, and often a key. */
    private boolean red;
    /** What it holds, once rolled (at the burst), until it is all taken or sold. */
    private final List<ItemStack> loot = new java.util.ArrayList<>();
    /** How many times the loot has changed: a pick made on an older list is refused (someone else took something). */
    private int version;
    /** Who has opened its window, to be shown what is left. */
    private final java.util.Set<java.util.UUID> viewers = new java.util.HashSet<>();

    public RewardCacheBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.REWARD_CACHE.get(), pos, state);
    }

    public PlayerRank rank() { return rank; }
    public long droppedAt() { return droppedAt; }
    public long openedAt() { return openedAt; }
    public boolean isOpen() { return openedAt >= 0; }
    public boolean isLegendary() { return legendary; }
    public boolean isHidden() { return hidden; }
    public boolean isRed() { return red; }

    public void setRed(boolean red) {
        this.red = red;
        changed();
    }

    /** A hidden chamber's cache, holding loot of {@code rank}. {@code droppedAt} -1: it was always there. */
    public void setupHidden(PlayerRank rank, long droppedAt) {
        this.rank = rank;
        this.hidden = true;
        this.boss = null;
        this.droppedAt = droppedAt;
        changed();
    }

    /** Makes this the cache of the Hollow Arbiter (awakening trial): it holds one legendary weapon for {@code owner}. */
    public void setupLegendary(@Nullable java.util.UUID owner, long droppedAt) {
        this.rank = PlayerRank.S;
        this.legendary = true;
        this.legendaryFor = owner;
        this.droppedAt = droppedAt;
        changed();
    }

    public void setup(PlayerRank rank, long droppedAt) {
        setup(rank, null, false, droppedAt);
    }

    /** A boss's cache: its rank's loot plus the boss's signature loot table ({@link GateLoot#signature}). */
    public void setup(PlayerRank rank, @Nullable BossKind boss, boolean ascended, long droppedAt) {
        this.boss = boss;
        this.ascended = ascended;
        this.rank = rank;
        this.droppedAt = droppedAt;
        changed();
    }

    /** 0 while falling from the sky, 1 once it has landed. */
    public float landed(float partialTick) {
        if (level == null || droppedAt < 0) return 1f;
        return Mth.clamp((level.getGameTime() + partialTick - droppedAt) / DROP_TICKS, 0f, 1f);
    }

    /** How many times its loot has changed (a window's action names the one it saw). */
    public int version() {
        return version;
    }

    /** What it still holds (a copy). */
    public List<ItemStack> loot() {
        return loot.stream().map(ItemStack::copy).toList();
    }

    /** Opens it (its window comes once the light has burst), or opens its window again for whoever opens it after. */
    public void open(@Nullable ServerPlayer player) {
        if (level == null || landed(0) < 1f) return;
        if (openedAt >= 0) {
            if (player != null && burst && !legendary && !loot.isEmpty()) show(player, CacheLootPayload.OPEN);
            else if (player != null && !burst) viewers.add(player.getUUID());
            return;
        }
        openedAt = level.getGameTime();
        if (player != null) viewers.add(player.getUUID());
        changed();
        level.playSound(null, worldPosition, SoundEvents.VAULT_OPEN_SHUTTER, SoundSource.BLOCKS, 1.2f, 0.8f);
        level.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.5f, 1.2f);
    }

    private void changed() {
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, RewardCacheBlockEntity cache) {
        if (!(level instanceof ServerLevel server)) return;
        long now = level.getGameTime();
        if (cache.droppedAt >= 0 && now - cache.droppedAt == DROP_TICKS) {
            server.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5, 30, 0.8, 0.05, 0.8, 0.12);
            level.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.7f, 0.6f);
            level.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1f, 1.4f);
        }
        if (cache.openedAt < 0) return;
        if (!cache.burst && now - cache.openedAt >= BURST_DELAY) {
            cache.burst = true;
            cache.burst(server);
        }
        // the Arbiter's cache fades a while after its weapon is out; a gate's once it is empty
        if (cache.legendary ? now - cache.openedAt >= LINGER_TICKS : cache.burst && cache.loot.isEmpty()) {
            server.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 25, 0.4, 0.4, 0.4, 0.06);
            level.removeBlock(pos, false);
        }
    }

    // ------------------------------------------------------------------ its window

    private CacheLootPayload payload(int mode) {
        return new CacheLootPayload(worldPosition, version, mode, rank.tier(), hidden ? 1 : red ? 2 : 0, loot());
    }

    /** Shows this hunter its window ({@link CacheLootPayload#OPEN}) or what is left in it. */
    private void show(ServerPlayer player, int mode) {
        viewers.add(player.getUUID());
        PacketDistributor.sendToPlayer(player, payload(mode));
    }

    /** Everyone with its window open (near it, in its level) sees what is left; an empty cache closes them. */
    private void broadcast() {
        if (!(level instanceof ServerLevel server)) return;
        CacheLootPayload update = payload(loot.isEmpty() ? CacheLootPayload.CLOSE : CacheLootPayload.UPDATE);
        viewers.removeIf(id -> {
            ServerPlayer p = server.getServer().getPlayerList().getPlayer(id);
            if (p == null || p.level() != level || p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(worldPosition)) > 16 * 16) return true;
            PacketDistributor.sendToPlayer(p, update);
            return false;
        });
    }

    /**
     * Takes or sells stacks from its window ({@link CacheActionPayload}): the picked ones (by their place in the loot the
     * hunter saw) or all of them. Taking puts in the inventory what fits and leaves the rest; selling pays what the System
     * shop would ({@code economy.SellPrices}) and needs the System. A pick made on a list that has changed since is
     * refused and the hunter shown the list as it is now. Returns whether anything was taken or sold.
     */
    public boolean act(ServerPlayer player, int seen, int action, List<Integer> picks) {
        if (!burst || legendary || level == null || player.level() != level
                || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(worldPosition)) > REACH * REACH) return false;
        if (seen != version) {
            show(player, loot.isEmpty() ? CacheLootPayload.CLOSE : CacheLootPayload.UPDATE);
            return false;
        }
        // the picked places, each once, from the last down so that taking one does not move the rest
        java.util.TreeSet<Integer> which = new java.util.TreeSet<>(java.util.Comparator.reverseOrder());
        if (action == CacheActionPayload.TAKE_ALL) {
            for (int i = 0; i < loot.size(); i++) which.add(i);
        } else {
            for (int i : picks) if (i >= 0 && i < loot.size()) which.add(i);
        }
        if (which.isEmpty()) return false;
        if (action == CacheActionPayload.SELL) {
            if (!com.beyondsolo.system.SystemAPI.hasSystem(player)) {
                player.displayClientMessage(Component.translatable("shop.beyondsolo.refused.no_system"), true);
                return false;
            }
            long total = 0;
            for (int i : which) {
                long worth = com.beyondsolo.economy.SellPrices.of(loot.get(i));
                if (worth <= 0) continue;
                total += worth;
                loot.remove((int) i);
            }
            if (total <= 0) return false;
            com.beyondsolo.economy.Economy.add(player, total, com.beyondsolo.economy.Economy.Reason.SALE);
            level.playSound(null, player.blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.PLAYERS, 0.6f, 1.8f);
        } else {
            boolean took = false;
            for (int i : which) {
                ItemStack s = loot.get(i);
                int before = s.getCount();
                player.getInventory().add(s);
                if (s.getCount() != before) took = true;
                if (s.isEmpty()) loot.remove((int) i);
            }
            if (!took) {
                player.displayClientMessage(Component.translatable("gate.beyondsolo.cache.full"), true);
                return false;
            }
            level.playSound(null, player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5f, 1.2f);
            player.containerMenu.broadcastChanges();
        }
        version++;
        setChanged();
        broadcast();
        return true;
    }

    private void burst(ServerLevel server) {
        double x = worldPosition.getX() + 0.5, y = worldPosition.getY() + 1.0, z = worldPosition.getZ() + 0.5;
        if (legendary) {
            // one weapon, straight up out of the light, and it is theirs
            ItemEntity item = new ItemEntity(server, x, y, z, com.beyondsolo.awakening.AwakeningService.rollLegendary(server.random));
            item.setDeltaMovement(0, 0.5, 0);
            item.setPickUpDelay(30);
            item.setGlowingTag(true);
            server.addFreshEntity(item);
            server.sendParticles(ParticleTypes.FIREWORK, x, y, z, 80, 0.3, 0.3, 0.3, 0.35);
            server.sendParticles(ParticleTypes.END_ROD, x, y + 1, z, 60, 0.4, 1.2, 0.4, 0.12);
            server.playSound(null, worldPosition, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.BLOCKS, 1.5f, 0.8f);
            server.playSound(null, worldPosition, SoundEvents.TOTEM_USE, SoundSource.BLOCKS, 1f, 1.2f);
            com.beyondsolo.awakening.AwakeningService.legendaryOut(server, legendaryFor, item);
            return;
        }
        List<ItemStack> loot = new java.util.ArrayList<>(GateLoot.roll(rank, server.random));
        // a red gate's master guarded twice the treasure, and often the key to a gate of its rank
        if (red) loot.addAll(GateLoot.roll(rank, server.random));
        if (boss != null) loot.addAll(GateLoot.signature(server, boss, rank, ascended, worldPosition));
        if (red && server.random.nextFloat() < 0.5f) loot.add(com.beyondsolo.key.DungeonKeys.key(rank));
        // what a hidden chamber kept: often a key to a gate of its rank
        if (hidden && server.random.nextFloat() < 0.5f) loot.add(com.beyondsolo.key.DungeonKeys.key(rank));
        // now and then a random box: a red gate's cursed, a hidden chamber's or an ascended boss's often blessed
        loot.addAll(com.beyondsolo.reward.RewardBoxes.fromCache(rank, boss != null, ascended, red, hidden, server.random));
        // where the mana is thick enough to poison, a purifying draught for the way on
        if (com.beyondsolo.manapoison.ManaPoisonConfig.enabled() && rank.tier() >= com.beyondsolo.manapoison.ManaPoisonConfig.minGateRank().tier()
                && (hidden || server.random.nextFloat() < 0.5f)) {
            loot.add(new ItemStack(com.beyondsolo.manapoison.ManaPoisonModule.DRAUGHT.get(), hidden ? 2 : 1));
        }
        // a high gate's hidden chamber keeps Elder Root Dew for the hunter looking for a cure
        if (hidden) loot.addAll(com.beyondsolo.story.LongSleep.dew(server, worldPosition, rank));
        // it keeps them, for its window: nothing is thrown out to be lost in lava or a pit
        for (ItemStack s : loot) if (!s.isEmpty()) this.loot.add(s.copy());
        version++;
        setChanged();
        server.sendParticles(ParticleTypes.FIREWORK, x, y, z, 40, 0.3, 0.3, 0.3, 0.25);
        server.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 1f, 1.5f);
        for (java.util.UUID id : java.util.List.copyOf(viewers)) {
            ServerPlayer p = server.getServer().getPlayerList().getPlayer(id);
            if (p != null && p.level() == server) show(p, CacheLootPayload.OPEN);
        }

        MutableComponent list = Component.empty();
        for (int i = 0; i < loot.size(); i++) {
            if (i > 0) list.append(", ");
            list.append(Component.literal(loot.get(i).getCount() + "x ")).append(loot.get(i).getHoverName());
        }
        for (ServerPlayer p : server.getEntitiesOfClass(ServerPlayer.class, new net.minecraft.world.phys.AABB(worldPosition).inflate(32))) {
            Notifications.send(p, SystemNotification.of(SystemNotification.Kind.REWARD,
                    Component.translatable(hidden ? "notify.beyondsolo.depths.cache.title" : red ? "notify.beyondsolo.redgate.cache.title"
                            : "notify.beyondsolo.gate.cache.title"), list));
        }
        // the boss's signature drops get their own call-out
        MutableComponent sig = Component.empty();
        int sigs = 0;
        for (ItemStack s : loot) {
            if (!com.beyondsolo.gear.BossLoot.isSignature(s, rank)) continue;
            if (sigs++ > 0) sig.append(", ");
            sig.append(s.getHoverName());
        }
        if (sigs > 0) {
            Object bossName = boss != null ? boss.name(rank) : com.beyondsolo.gate.GateTheme.values()[rank.tier()].bossName();
            for (ServerPlayer p : server.getEntitiesOfClass(ServerPlayer.class, new net.minecraft.world.phys.AABB(worldPosition).inflate(32))) {
                Notifications.send(p, SystemNotification.of(SystemNotification.Kind.REWARD,
                        Component.translatable("notify.beyondsolo.gear.signature.title", bossName), sig));
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("rank", rank.name());
        tag.putLong("droppedAt", droppedAt);
        tag.putLong("openedAt", openedAt);
        tag.putBoolean("burst", burst);
        tag.putBoolean("legendary", legendary);
        tag.putBoolean("hidden", hidden);
        tag.putBoolean("red", red);
        if (boss != null) tag.putString("boss", boss.id);
        tag.putBoolean("ascended", ascended);
        if (legendaryFor != null) tag.putUUID("legendaryFor", legendaryFor);
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (ItemStack s : loot) if (!s.isEmpty()) list.add(s.save(registries));
        tag.put("loot", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        PlayerRank r = PlayerRank.byName(tag.getString("rank"));
        rank = r == null ? PlayerRank.E : r;
        droppedAt = tag.contains("droppedAt") ? tag.getLong("droppedAt") : -1;
        openedAt = tag.contains("openedAt") ? tag.getLong("openedAt") : -1;
        burst = tag.getBoolean("burst");
        legendary = tag.getBoolean("legendary");
        hidden = tag.getBoolean("hidden");
        red = tag.getBoolean("red");
        boss = tag.contains("boss") ? BossKind.byId(tag.getString("boss")) : null;
        ascended = tag.getBoolean("ascended");
        legendaryFor = tag.hasUUID("legendaryFor") ? tag.getUUID("legendaryFor") : null;
        loot.clear();
        for (net.minecraft.nbt.Tag t : tag.getList("loot", net.minecraft.nbt.Tag.TAG_COMPOUND)) ItemStack.parse(registries, t).ifPresent(loot::add);
    }

    /** What the clients need to draw it: not its loot, which only its window shows. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        tag.remove("loot");
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "cache", 0, state -> state.setAndContinue(openedAt >= 0 ? OPEN : IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
