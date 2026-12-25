package greytrade;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.storage.loot.LootTable;
import noobanidus.mods.lootr.common.api.LootrAPI;
import noobanidus.mods.lootr.common.api.data.ILootrInfoProvider;
import noobanidus.mods.lootr.common.data.LootrSavedData;
import static greytrade.WorldLedger.*;
import static greytrade.FindRules.*;

/** 只观察一次服务端交互内的四个返回点，不写 Lootr 库存。 */
public final class Openings {
    private static final ThreadLocal<Openings> CURRENT = new ThreadLocal<>();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static MinecraftServer server;
    private static WorldLedger ledger;
    private static Catalog catalog;
    private static final Set<String> warned = new HashSet<>();
    // 首开预记已固定归属与结果。确认前，补发、待入包清单和图鉴都读不到这一件。
    private enum Completion { REVEAL, CLOSE, DETACH }
    private record Search(ServerPlayer player, ChestMenu menu, UUID request, BlockPos pos, long due) {}
    private static final Map<UUID,Search> searches = new HashMap<>();
    private static long ticks;
    private final ServerPlayer player;
    private final ServerboundUseItemOnPacket packet;
    private final BlockPos pos;
    private ILootrInfoProvider provider;
    private Container inventory;
    private boolean stored;
    private boolean opened;
    private String table;

    static void start(MinecraftServer owner, WorldLedger book, Catalog rules) {
        server = owner;
        ledger = book;
        catalog = rules;
    }

    static void stop() {
        CURRENT.remove();
        warned.clear();
        searches.clear();
        ticks = 0;
        server = null;
        ledger = null;
        catalog = null;
    }

    private Openings(ServerPlayer player, ServerboundUseItemOnPacket packet) {
        this.player = player;
        this.packet = packet;
        pos = packet.getHitResult().getBlockPos();
    }

    private static void warn(String reason) {
        if (warned.add(reason)) LogUtils.getLogger().warn("归航贸易跳过首开 {}", reason);
    }

    public static void begin(ServerPlayer p, ServerboundUseItemOnPacket packet) {
        if (!p.serverLevel().getServer().isSameThread()) return;
        CURRENT.remove();
        try {
            if (server == null || server != p.getServer() || p.serverLevel() != server.overworld()
                    || p.gameMode.getGameModeForPlayer() != GameType.SURVIVAL || !p.isAlive()
                    || server.getPlayerList().getPlayer(p.getUUID()) != p
                    || p.containerMenu != p.inventoryMenu || LootrAPI.isFakePlayer(p)) return;
            // 即使另一个模组直接替换了菜单，同一刻的下一次交互也要先结束上一箱。
            finish(searches.get(p.getUUID()), Completion.REVEAL);
            var use = new Openings(p, packet);
            if (p.canInteractWithBlock(use.pos, 0) && p.serverLevel().isLoaded(use.pos))
                CURRENT.set(use);
        } catch (RuntimeException e) { warn(e.toString()); }
    }

    public static void filled(ILootrInfoProvider info, Player p, ResourceKey<LootTable> key,
                              LootTable loot, Container result) {
        var use = CURRENT.get();
        if (use == null || p != use.player) return;
        try {
            if (LootrAPI.isTeamLoot() || LootrAPI.shouldRefreshAll()
                    || !LootrAPI.getRefreshWhitelist().isEmpty() || !LootrAPI.getRefreshModids().isEmpty()
                    || !LootrAPI.getRefreshDimensions().isEmpty()
                    // 原包总是注册空 refresh 标签，不能仅按标签存在判定。
                    || server.registryAccess().registryOrThrow(Registries.STRUCTURE)
                            .getTag(noobanidus.mods.lootr.common.api.LootrTags.Structure.REFRESH_STRUCTURES)
                            .filter(tag -> tag.size() > 0).isPresent()) {
                CURRENT.remove();
                warn("团队共享或刷新已开启");
                return;
            }
            var level = use.player.serverLevel();
            if (use.provider != null || info != level.getBlockEntity(use.pos)
                    || !use.pos.equals(info.getInfoPos()) || info.hasServerOpened(p)
                    || key != info.getInfoLootTable() || loot == LootTable.EMPTY
                    || server.reloadableRegistries().getLootTable(key) != loot) {
                CURRENT.remove();
                return;
            }
            use.provider = info;
            use.inventory = result;
            use.table = key.location().toString();
        } catch (RuntimeException e) { CURRENT.remove(); warn(e.toString()); }
    }

    public static void stored(ILootrInfoProvider info, ServerPlayer p, LootrSavedData data, Container result) {
        var use = CURRENT.get();
        if (use == null || p != use.player || info != use.provider || result != use.inventory) return;
        try {
            use.stored = p.getUUID().equals(LootrAPI.resolveServerPlayerTeam(p))
                    && data.getInventory(p.getUUID()) == result;
        } catch (RuntimeException e) { CURRENT.remove(); warn(e.toString()); }
    }

    public static void opened(ILootrInfoProvider info, ServerPlayer p) {
        var use = CURRENT.get();
        if (use != null && p == use.player && info == use.provider && use.stored
                && p.containerMenu instanceof ChestMenu menu && menu.getContainer() == use.inventory)
            use.opened = true;
    }

    public static void end(ServerPlayer p, ServerboundUseItemOnPacket packet) {
        var use = CURRENT.get();
        CURRENT.remove();
        if (use == null || use.packet != packet || p != use.player || !use.opened) return;
        try {
            use.commit();
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().error("归航贸易首开未完成，保留原箱及已有记录", e);
        }
    }

    private Source source(ServerLevel level) {
        if (catalog.select(table, List.of()).isEmpty()) { warn(table); return null; }
        try {
            var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            var matches = level.structureManager().startsForStructure(new ChunkPos(pos), s -> true).stream()
                    .filter(s -> s.isValid() && s.getPieces().stream().anyMatch(piece -> piece.getBoundingBox().isInside(pos)))
                    .limit(2).map(s -> Objects.requireNonNull(registry.getKey(s.getStructure())).toString()).toList();
            if (matches.size() == 1) {
                var specific = new Source(table, matches.getFirst());
                if (catalog.rules().containsKey(specific)) return specific;
            }
        } catch (RuntimeException e) { warn("结构查询失败，采用默认规则"); }
        return new Source(table, "");
    }

    private void commit() throws IOException {
        var level = player.serverLevel();
        if (level != server.overworld() || level.getBlockEntity(pos) != provider
                || !(player.containerMenu instanceof ChestMenu menu) || menu.getContainer() != inventory
                || !provider.hasServerOpened(player)) return;
        var state = level.getBlockState(pos);
        String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (!Set.of("lootr:lootr_chest", "lootr:lootr_trapped_chest", "lootr:lootr_barrel").contains(block)) return;
        var positions = new HashSet<>(Set.of(pos.asLong()));
        var ids = new HashSet<>(Set.of(provider.getInfoUUID()));
        if (state.hasProperty(ChestBlock.TYPE)) {
            var type = state.getValue(ChestBlock.TYPE);
            var facing = state.getValue(ChestBlock.FACING);
            // Lootr 的 safeReplace 会丢弃左右属性。只归并互为唯一候选的同向同表箱。
            for (var direction : List.of(facing.getClockWise(), facing.getCounterClockWise())) {
                if (type != ChestType.SINGLE && direction != ChestBlock.getConnectedDirection(state)) continue;
                var other = pos.relative(direction);
                if (!level.isLoaded(other)) { warn("相邻区块未加载"); return; }
                var half = level.getBlockState(other);
                if (type == ChestType.SINGLE && !(half.getBlock() instanceof ChestBlock)) continue;
                var outer = other.relative(direction);
                if (!half.is(state.getBlock()) || half.getValue(ChestBlock.TYPE) != type.getOpposite()
                        || half.getValue(ChestBlock.FACING) != facing
                        || !(level.getBlockEntity(other) instanceof ILootrInfoProvider second)
                        || second.getInfoLootTable() != provider.getInfoLootTable()
                        || positions.size() != 1 || second.hasServerOpened(player)
                        || type == ChestType.SINGLE && (!level.isLoaded(outer)
                            || level.getBlockState(outer).getBlock() instanceof ChestBlock)) {
                    warn("双箱身份不明确或已有开启记录");
                    return;
                }
                positions.add(other.asLong());
                ids.add(second.getInfoUUID());
            }
        }
        Source source = source(level);
        UUID id = player.getUUID();
        if (source == null || !ledger.available(id, new Box(DIMENSION, ids, positions, source, 0))) return;
        var box = new Box(DIMENSION, ids, positions, source, RANDOM.nextInt(PPM));
        UUID request = UUID.randomUUID();
        var held = ledger.submit(new Order(id, request, ledger.state(id).account().revision(), new Reserve(box, true)));
        var search = new Search(player, menu, request, pos, ticks + Reveal.ticks(held.award().color()));
        searches.put(id, search);
        try {
            Channel.search(player, request, menu.containerId, held.award());
        } catch (RuntimeException e) {
            LogUtils.getLogger().warn("归航贸易搜索提示发送失败，仍按时发放", e);
        }
    }

    static void tick() {
        ++ticks;
        if (searches.isEmpty()) return;
        for (var search : List.copyOf(searches.values())) {
            var p = search.player;
            if (!Trips.survival(p) || p.serverLevel() != server.overworld()) finish(search, Completion.DETACH);
            else if (ticks >= search.due || p.containerMenu != search.menu) finish(search, Completion.REVEAL);
        }
    }

    static void close(ServerPlayer p, AbstractContainerMenu menu) {
        var search = searches.get(p.getUUID());
        if (search != null && p == search.player && menu == search.menu) finish(search, Completion.CLOSE);
    }

    // 切换玩家实体或离线时只确认归属，不向将要废弃的背包写入物品。
    static void detach(ServerPlayer p) {
        if (server == null || p.getServer() != server || !server.isSameThread()) return;
        var search = searches.get(p.getUUID());
        if (search != null && (search.player == p || Trips.online(p))) finish(search, Completion.DETACH);
    }

    private static void finish(Search search, Completion completion) {
        if (search == null) return;
        var p = search.player;
        var id = p.getUUID();
        // 关箱和到期可能在同一刻发生。先移除任务，后续回调也不能再次确认。
        if (!searches.remove(id, search)) return;
        Find item;
        try {
            var order = new Order(id, UUID.randomUUID(), ledger.state(id).account().revision(),
                    new Confirm(search.request));
            item = ledger.submit(order).award();
        } catch (IOException | RuntimeException e) {
            LogUtils.getLogger().error("归航贸易首开确认失败，保留预记供重启核对", e);
            return;
        }
        if (completion == Completion.DETACH || !Trips.survival(p) || p.serverLevel() != server.overworld()) return;
        try {
            int added = Checkout.grant(ledger, p);
            // NeoForge 关箱回调在背包接收旧菜单状态后、切回背包菜单前触发。
            if (completion == Completion.CLOSE && added > 0) p.inventoryMenu.broadcastChanges();
            boolean waiting = ledger.state(id).pouch().waiting().containsKey(item);
            Channel.award(p, search.request, search.menu.containerId, item, waiting, search.pos);
        } catch (RuntimeException e) {
            LogUtils.getLogger().warn("归航贸易搜获物已确认，入包与提示状态请核对背包和货单", e);
        }
    }
}
