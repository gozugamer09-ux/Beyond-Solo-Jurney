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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The boss's reward: comes down out of a beam of light (the renderer plays the fall from {@link #droppedAt}), lands
 * with a ring of light, and waits. Opening it plays the lid animation, then its light bursts, the loot is listed in a
 * pop-up and its window opens ({@code client.gate.CacheScreen}): the loot stays inside, to be taken or sold to the
 * System a pick at a time. It used to throw the loot out in a ring, and whatever fell in lava was lost (Yordan,
 * 2026-12-03).
 *
 * <p>It is for the hunters who were inside when its boss fell ({@link #entitle}; a cache nobody was named for, like a
 * hidden chamber's, is for whoever is in the cave or near it when it is first opened), and each of them has a share
 * of their own, rolled when they first open it: nobody can empty it before the others get to it, and nobody else can
 * open it (Yordan, 2026-12-09). There is no taking it all at once: each stack is picked by hand. It fades away once
 * every share is empty (after half an hour, every share someone came for). The Arbiter's cache still throws its one legendary weapon up out of the light, and fades a
 * little while later.</p>
 */
public class RewardCacheBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int DROP_TICKS = 34;
    public static final int BURST_DELAY = 16;
    public static final int LINGER_TICKS = 20 * 12;
    /** How far from the cache its window works. */
    public static final double REACH = 8;
    /** A cache nobody was named for is for the hunters this near it (or in its cave) when it is first opened. */
    public static final double NEAR = 32;
    /** Half an hour after it opened, the shares nobody came for are given up (it is unbreakable: it must not stay forever). */
    public static final int UNCLAIMED_TICKS = 20 * 60 * 30;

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
    /** Who it is for, each with a share of their own; null until named ({@link #entitle}) or first opened. */
    @Nullable private Set<UUID> entitled;
    /** Each hunter's share, rolled when they first open it, until it is all taken or sold. */
    private final Map<UUID, Share> shares = new LinkedHashMap<>();
    /** Hunters who opened it before its light burst: their shares come with the burst. Not saved (16 ticks). */
    private final List<ServerPlayer> waiting = new ArrayList<>();
    /** What a cache kept for anyone before there were shares (an older world): the first to open it takes it. */
    private final List<ItemStack> legacy = new ArrayList<>();

    /** One hunter's share: what is left of it, and how many times it has changed (a pick made on an older list is refused). */
    private static final class Share {
        final List<ItemStack> loot = new ArrayList<>();
        int version;
    }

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

    /**
     * Names who it is for: the hunters inside when its boss fell. Each gets a share of their own and nobody else can
     * open it. Naming nobody leaves it for whoever is near when it is first opened.
     */
    public void entitle(java.util.Collection<ServerPlayer> hunters) {
        if (hunters.isEmpty()) return;
        entitled = new LinkedHashSet<>();
        for (ServerPlayer p : hunters) entitled.add(p.getUUID());
        setChanged();
    }

    /** Whether this hunter may open it: one of those it is for (anyone, until that is settled). */
    public boolean isFor(ServerPlayer p) {
        return entitled == null || entitled.contains(p.getUUID());
    }

    /** How many times this hunter's share has changed (a window's action names the one it saw); -1 if it has none yet. */
    public int version(ServerPlayer p) {
        Share s = shares.get(p.getUUID());
        return s == null ? -1 : s.version;
    }

    /** What is left of this hunter's share (a copy); empty if they have none yet. */
    public List<ItemStack> loot(ServerPlayer p) {
        Share s = shares.get(p.getUUID());
        return s == null ? List.of() : s.loot.stream().map(ItemStack::copy).toList();
    }

    /**
     * Opens it for this hunter: the first opening lifts the lid and their share comes with the light's burst; after that,
     * a hunter's first opening rolls their own share and opens its window, and later ones open the window again. A
     * hunter it is not for is turned away.
     */
    public void open(@Nullable ServerPlayer player) {
        if (level == null || landed(0) < 1f) return;
        if (player != null && !legendary) {
            if (entitled == null) entitled = hereNow(player);
            if (!entitled.contains(player.getUUID())) {
                player.displayClientMessage(Component.translatable("gate.beyondsolo.cache.not_yours"), true);
                return;
            }
        }
        if (openedAt < 0) {
            openedAt = level.getGameTime();
            if (player != null && !legendary) waiting.add(player);
            changed();
            level.playSound(null, worldPosition, SoundEvents.VAULT_OPEN_SHUTTER, SoundSource.BLOCKS, 1.2f, 0.8f);
            level.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.5f, 1.2f);
            return;
        }
        if (player == null || legendary || !(level instanceof ServerLevel server)) return;
        if (!burst) {
            if (!waiting.contains(player)) waiting.add(player);
            return;
        }
        Share s = shares.get(player.getUUID());
        if (s == null) share(server, player);
        else if (s.loot.isEmpty()) player.displayClientMessage(Component.translatable("gate.beyondsolo.cache.taken"), true);
        else show(player, CacheLootPayload.OPEN);
    }

    /**
     * Who a cache nobody was named for is for, settled when it is first opened: the hunters in its gate's cave if it
     * stands in one, else those within {@link #NEAR} of it; and always whoever opened it.
     */
    private Set<UUID> hereNow(ServerPlayer opener) {
        Set<UUID> out = new LinkedHashSet<>();
        out.add(opener.getUUID());
        if (!(level instanceof ServerLevel server)) return out;
        GateInstance g = GateService.isDungeon(server) ? GateData.get(server.getServer()).bySlotPos(worldPosition) : null;
        if (g != null) {
            for (ServerPlayer p : GateService.playersIn(server, g)) out.add(p.getUUID());
        } else {
            for (ServerPlayer p : server.getEntitiesOfClass(ServerPlayer.class, new net.minecraft.world.phys.AABB(worldPosition).inflate(NEAR))) {
                if (!p.isSpectator()) out.add(p.getUUID());
            }
        }
        return out;
    }

    /**
     * Every hunter it is for has had their share and taken or sold all of it; or, once {@link #UNCLAIMED_TICKS} have
     * passed since it opened, every hunter who came for theirs has.
     */
    private boolean allTaken(long now) {
        if (entitled == null || !legacy.isEmpty() || !waiting.isEmpty()) return false;
        boolean late = now - openedAt >= UNCLAIMED_TICKS;
        for (UUID id : entitled) {
            Share s = shares.get(id);
            if (s == null ? !late : !s.loot.isEmpty()) return false;
        }
        return true;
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
        // the Arbiter's cache fades a while after its weapon is out; a gate's once every share in it is empty
        if (cache.legendary ? now - cache.openedAt >= LINGER_TICKS : cache.burst && cache.allTaken(now)) {
            server.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 25, 0.4, 0.4, 0.4, 0.06);
            level.removeBlock(pos, false);
        }
    }

    // ------------------------------------------------------------------ its window

    /** Shows this hunter the window on their own share ({@link CacheLootPayload#OPEN}), or what is left of it. */
    private void show(ServerPlayer player, int mode) {
        Share s = shares.get(player.getUUID());
        if (s == null) return;
        PacketDistributor.sendToPlayer(player, new CacheLootPayload(worldPosition, s.version, mode, rank.tier(), hidden ? 1 : red ? 2 : 0,
                s.loot.stream().map(ItemStack::copy).toList()));
    }

    /**
     * Takes or sells the picked stacks of the hunter's own share ({@link CacheActionPayload}), by their place in the list
     * the hunter saw. Taking puts in the inventory what fits and leaves the rest; selling pays what the System shop would
     * ({@code economy.SellPrices}) and needs the System. A pick made on a list that has changed since is refused and the
     * hunter shown the list as it is now. Returns whether anything was taken or sold.
     */
    public boolean act(ServerPlayer player, int seen, int action, List<Integer> picks) {
        if (!burst || legendary || level == null || player.level() != level
                || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(worldPosition)) > REACH * REACH) return false;
        Share share = shares.get(player.getUUID());
        if (share == null) return false;
        List<ItemStack> loot = share.loot;
        if (seen != share.version) {
            show(player, loot.isEmpty() ? CacheLootPayload.CLOSE : CacheLootPayload.UPDATE);
            return false;
        }
        // the picked places, each once, from the last down so that taking one does not move the rest
        java.util.TreeSet<Integer> which = new java.util.TreeSet<>(java.util.Comparator.reverseOrder());
        for (int i : picks) if (i >= 0 && i < loot.size()) which.add(i);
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
        share.version++;
        setChanged();
        show(player, loot.isEmpty() ? CacheLootPayload.CLOSE : CacheLootPayload.UPDATE);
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
        server.sendParticles(ParticleTypes.FIREWORK, x, y, z, 40, 0.3, 0.3, 0.3, 0.25);
        server.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 1f, 1.5f);
        // the shares of those who opened it while the lid lifted
        for (ServerPlayer p : List.copyOf(waiting)) if (!p.hasDisconnected()) share(server, p);
        waiting.clear();
        setChanged();
    }

    /**
     * Rolls this hunter's own share (an older cache's leftover loot, if it kept any, goes to the first), opens its
     * window and lists it in a pop-up; a hunter opening it after its burst sees its light again.
     */
    private void share(ServerLevel server, ServerPlayer p) {
        if (shares.containsKey(p.getUUID())) {
            show(p, CacheLootPayload.OPEN);
            return;
        }
        Share s = new Share();
        if (!legacy.isEmpty()) {
            s.loot.addAll(legacy);
            legacy.clear();
        } else {
            for (ItemStack i : roll(server, p)) if (!i.isEmpty()) s.loot.add(i.copy());
        }
        shares.put(p.getUUID(), s);
        setChanged();
        if (!waiting.contains(p)) {
            double x = worldPosition.getX() + 0.5, y = worldPosition.getY() + 1.0, z = worldPosition.getZ() + 0.5;
            server.sendParticles(ParticleTypes.FIREWORK, x, y, z, 24, 0.3, 0.3, 0.3, 0.2);
            server.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 1.6f);
        }
        if (s.loot.isEmpty()) return;
        if (p.level() == server) show(p, CacheLootPayload.OPEN);

        MutableComponent list = Component.empty();
        for (int i = 0; i < s.loot.size(); i++) {
            if (i > 0) list.append(", ");
            list.append(Component.literal(s.loot.get(i).getCount() + "x ")).append(s.loot.get(i).getHoverName());
        }
        Notifications.send(p, SystemNotification.of(SystemNotification.Kind.REWARD,
                Component.translatable(hidden ? "notify.beyondsolo.depths.cache.title" : red ? "notify.beyondsolo.redgate.cache.title"
                        : "notify.beyondsolo.gate.cache.title"), list));
        // the boss's signature drops get their own call-out
        MutableComponent sig = Component.empty();
        int sigs = 0;
        for (ItemStack i : s.loot) {
            if (!com.beyondsolo.gear.BossLoot.isSignature(i, rank)) continue;
            if (sigs++ > 0) sig.append(", ");
            sig.append(i.getHoverName());
        }
        if (sigs > 0) {
            Object bossName = boss != null ? boss.name(rank) : com.beyondsolo.gate.GateTheme.values()[rank.tier()].bossName();
            Notifications.send(p, SystemNotification.of(SystemNotification.Kind.REWARD,
                    Component.translatable("notify.beyondsolo.gear.signature.title", bossName), sig));
        }
    }

    /** One hunter's share of what it holds: its rank's loot, the boss's signature loot, and what goes with where it stands. */
    private List<ItemStack> roll(ServerLevel server, ServerPlayer p) {
        List<ItemStack> loot = new ArrayList<>(GateLoot.roll(rank, server.random));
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
        if (hidden) loot.addAll(com.beyondsolo.story.LongSleep.dew(p, rank));
        return loot;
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
        if (entitled != null) {
            net.minecraft.nbt.ListTag ids = new net.minecraft.nbt.ListTag();
            for (UUID id : entitled) ids.add(net.minecraft.nbt.NbtUtils.createUUID(id));
            tag.put("for", ids);
        }
        CompoundTag all = new CompoundTag();
        for (Map.Entry<UUID, Share> e : shares.entrySet()) {
            CompoundTag one = new CompoundTag();
            one.put("loot", save(e.getValue().loot, registries));
            one.putInt("version", e.getValue().version);
            all.put(e.getKey().toString(), one);
        }
        tag.put("shares", all);
        if (!legacy.isEmpty()) tag.put("loot", save(legacy, registries));
    }

    private static net.minecraft.nbt.ListTag save(List<ItemStack> stacks, HolderLookup.Provider registries) {
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (ItemStack s : stacks) if (!s.isEmpty()) list.add(s.save(registries));
        return list;
    }

    private static void load(net.minecraft.nbt.ListTag list, List<ItemStack> into, HolderLookup.Provider registries) {
        into.clear();
        for (net.minecraft.nbt.Tag t : list) ItemStack.parse(registries, t).ifPresent(into::add);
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
        entitled = null;
        if (tag.contains("for")) {
            entitled = new LinkedHashSet<>();
            for (net.minecraft.nbt.Tag t : tag.getList("for", net.minecraft.nbt.Tag.TAG_INT_ARRAY)) entitled.add(net.minecraft.nbt.NbtUtils.loadUUID(t));
        }
        shares.clear();
        CompoundTag all = tag.getCompound("shares");
        for (String key : all.getAllKeys()) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            CompoundTag one = all.getCompound(key);
            Share s = new Share();
            load(one.getList("loot", net.minecraft.nbt.Tag.TAG_COMPOUND), s.loot, registries);
            s.version = one.getInt("version");
            shares.put(id, s);
        }
        // a cache saved before shares kept one list for anyone: the first to open it now takes it
        load(tag.getList("loot", net.minecraft.nbt.Tag.TAG_COMPOUND), legacy, registries);
    }

    /** What the clients need to draw it: not its loot or who it is for, which only the windows show. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        tag.remove("loot");
        tag.remove("shares");
        tag.remove("for");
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
