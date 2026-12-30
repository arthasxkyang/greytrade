package greytrade;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 每次只读一个玩家和当前逻辑容器的一个首开键。服务端按世界分账，负责双箱归并、
 * 拆放防重、开箱资格、结构定位、随机数与玩家身份。首开预记确认后才可发放实物。
 * 回收增量与货单、钱包版本、请求回执同事务提交，重试用原回执，禁止重复加款。
 */
public final class FindRules {
    private FindRules() {}
    public static final String LOOT_VERSION = "0.2";
    public static final String DIMENSION = "minecraft:overworld";
    public static final int PPM = 1_000_000;
    private static final int ITEMS = 36;
    private static final Set<String> DISABLED = Set.of("idas:chests/brickhouse_windmill",
            "kaisyn:village/village_forest_ruins/forest_ruins_temple");

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    /** 外部记忆分色记账，三个余额不能相互抵扣。 */
    public record Memory(long purple, long gold, long red) {
        public static final Memory ZERO = new Memory(0, 0, 0);
        public Memory {
            require(purple >= 0 && gold >= 0 && red >= 0, "记忆余额无效");
        }
        public Memory plus(Memory other) {
            return new Memory(Math.addExact(purple, other.purple),
                    Math.addExact(gold, other.gold), Math.addExact(red, other.red));
        }
        public boolean covers(Memory cost) {
            return purple >= cost.purple && gold >= cost.gold && red >= cost.red;
        }
        public Memory minus(Memory cost) {
            return new Memory(purple - cost.purple, gold - cost.gold, red - cost.red);
        }
    }

    /** 品质、面值与版本均取自发放时的服务端目录。 */
    public record Find(String id, String version, int credits, String color) {
        private static final Set<String> COLORS = Set.of("灰", "绿", "蓝", "紫", "金", "红");
        public Find {
            require(id.matches("greytrade:find/[a-z0-9_./-]+") && !version.isBlank(), "搜获物标识无效");
            require(credits > 0, "回收价必须为正数");
            require(COLORS.contains(color), "搜获物品质无效");
        }
        Memory reward(long count) {
            return switch (color) {
                case "紫" -> new Memory(count, 0, 0);
                case "金" -> new Memory(0, count, 0);
                case "红" -> new Memory(0, 0, count);
                default -> Memory.ZERO;
            };
        }
    }

    public record Source(String table, String structure) {
        public Source {
            require(table.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && !DISABLED.contains(table), "原表无效");
            require(structure.isEmpty() || structure.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"), "结构无效");
        }
    }

    /** 按图鉴顺序存储不含上界的累计权重。零权重不占抽取区间。 */
    public static final class Profile {
        private final List<Find> items;
        private final int[] limits = new int[ITEMS];

        private Profile(List<Find> items, String text) {
            this.items = items;
            String[] weights = text.split(",", -1);
            require(weights.length == ITEMS, "权重数量不符");
            int end = 0;
            for (int i = 0; i < ITEMS; i++) {
                int weight = Integer.parseInt(weights[i]);
                require(weight >= 0 && weight <= PPM, "单件权重无效");
                limits[i] = end += weight;
            }
            require(end == PPM, "权重合计必须为一百万");
        }

        public int weight(int i) { return limits[i] - (i == 0 ? 0 : limits[i - 1]); }

        public Find draw(int roll) {
            require(roll >= 0 && roll < PPM, "抽取点数超出范围");
            int lo = 0, hi = limits.length;
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (roll < limits[mid]) hi = mid;
                else lo = mid + 1;
            }
            return items.get(lo);
        }
    }

    public static final class Catalog {
        private final List<Find> items;
        private final Map<Source, Profile> rules;

        public Catalog(Path data) throws IOException {
            this(Files.readAllLines(data.resolve("finds.tsv")), Files.readAllLines(data.resolve("rolls.tsv")));
        }

        Catalog(List<String> finds, List<String> rolls) {
            this(finds, rolls, List.of());
        }

        Catalog(List<String> finds, List<String> rolls, List<String> aliases) {
            require(finds.size() == ITEMS + 1 && finds.getFirst().equals("id\tprice\tcolor"), "搜获物表头或数量不符");
            var list = new ArrayList<Find>();
            var ids = new HashSet<String>();
            for (String row : finds.subList(1, finds.size())) {
                String[] fields = row.split("\t", -1);
                require(fields.length == 3 && ids.add(fields[0]), "搜获物行无效或 ID 重复");
                // 发放版本对应回收报价。将来只调价而不变更权重时，旧货仍能按原价核销。
                list.add(new Find(fields[0], TradeRules.VERSION, Integer.parseInt(fields[1]), fields[2]));
            }
            items = List.copyOf(list);
            require(rolls.size() == 126 && rolls.getFirst().equals("table\tstructure\tweights"), "抽取规则表头或数量不符");
            var profiles = new HashMap<Source, Profile>();
            int defaults = 0;
            for (String row : rolls.subList(1, rolls.size())) {
                String[] fields = row.split("\t", -1);
                require(fields.length == 3, "抽取规则行无效");
                var key = new Source(fields[0], fields[1]);
                require(profiles.putIfAbsent(key, new Profile(items, fields[2])) == null, "抽取规则重复");
                if (key.structure.isEmpty()) defaults++;
            }
            require(defaults == 119, "默认表数量不符");
            for (Source key : profiles.keySet()) {
                require(profiles.containsKey(new Source(key.table, "")), "结构例外缺少默认表");
            }
            if (!aliases.isEmpty()) {
                require(aliases.size() == 745 && aliases.getFirst().equals("table\tprofile"), "箱表映射数量或表头错误");
                var originals = Map.copyOf(profiles);
                for (String row : aliases.subList(1, aliases.size())) {
                    String[] fields = row.split("\t", -1);
                    require(fields.length == 2, "箱表映射格式错误");
                    var profile = originals.get(new Source(fields[1], ""));
                    require(profile != null, "箱表引用了未知权重");
                    require(profiles.putIfAbsent(new Source(fields[0], ""), profile) == null, "箱表重复");
                }
            }
            rules = Map.copyOf(profiles);
        }

        public List<Find> items() { return items; }
        public Map<Source, Profile> rules() { return rules; }

        /**
         * 只传外层表。每个不同结构起点传一次结构 ID，同一实例多个分片须先合并。
         * 不同起点即使同名也保留多项。无法定位结构时传空列表。
         */
        public Optional<Profile> select(String table, List<String> instances) {
            if (table == null || DISABLED.contains(table) || !table.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                return Optional.empty();
            Profile base = rules.get(new Source(table, ""));
            if (base == null || instances.size() != 1) return Optional.ofNullable(base);
            String id = instances.getFirst();
            if (id == null || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) return Optional.of(base);
            return Optional.of(rules.getOrDefault(new Source(table, id), base));
        }

        public Opening open(Pouch p, Claim claim, boolean eligible, String table, List<String> instances, int roll) {
            p.checkOwner(claim.key.player);
            if (!eligible || claim.claimed || !DIMENSION.equals(claim.key.dimension))
                return new Opening(p, claim, Optional.empty());
            var chosen = select(table, instances);
            if (chosen.isEmpty()) return new Opening(p, claim, Optional.empty());
            Find item = chosen.get().draw(roll);
            var discovered = new HashSet<>(p.discovered);
            discovered.add(item.id);
            var next = new Pouch(p.owner, Math.incrementExact(p.revision),
                    add(p.pending, Map.of(item, 1L)), p.settled, discovered);
            return new Opening(next, new Claim(claim.key, true), Optional.of(item));
        }
    }

    public record Key(String dimension, UUID lootrId, UUID player) {
        public Key {
            require(!dimension.isBlank(), "缺少维度");
            Objects.requireNonNull(lootrId);
            Objects.requireNonNull(player);
        }
    }

    public record Claim(Key key, boolean claimed) {
        public Claim { Objects.requireNonNull(key); }
    }

    /** 兼容旧账本的两组存货。实物版只用它们记录尚未放入背包的奖励。 */
    public record Pouch(UUID owner, long revision, Map<Find, Long> pending, Map<Find, Long> settled,
                        Set<String> discovered) {
        public Pouch {
            Objects.requireNonNull(owner);
            require(revision >= 0, "版本无效");
            discovered = Set.copyOf(discovered);
            pending = Map.copyOf(pending);
            settled = Map.copyOf(settled);
            // 单件回收只接收 ID 和版本，同一版本的面值或品质冲突时禁止凭遍历顺序选货。
            record Edition(String id, String version) {}
            var editions = new HashMap<Edition, Find>();
            for (var stock : List.of(pending, settled)) {
                for (var entry : stock.entrySet()) {
                    Find item = entry.getKey();
                    require(entry.getValue() > 0 && discovered.contains(item.id), "货单或图鉴不一致");
                    Find previous = editions.putIfAbsent(new Edition(item.id, item.version), item);
                    require(previous == null || previous.equals(item), "同版本搜获物面值或品质不一致");
                }
            }
        }
        public static Pouch empty(UUID owner) {
            return new Pouch(owner, 0, Map.of(), Map.of(), Set.of());
        }
        Map<Find,Long> waiting() {
            return add(pending, settled);
        }
        Pouch granted(Map<Find,Long> moved) {
            var recent = new HashMap<>(pending);
            var legacy = new HashMap<>(settled);
            moved.forEach((item, count) -> {
                long left = count;
                for (var stock : List.of(recent, legacy)) {
                    long available = stock.getOrDefault(item, 0L);
                    long take = Math.min(left, available);
                    if (take == available) stock.remove(item);
                    else stock.put(item, available - take);
                    left -= take;
                }
                require(count > 0 && left == 0, "待发搜获物不足");
            });
            return new Pouch(owner, Math.incrementExact(revision), recent, legacy, discovered);
        }
        private void checkOwner(UUID actor) {
            require(owner.equals(actor), "玩家不匹配");
        }
    }

    public record Opening(Pouch next, Claim claim, Optional<Find> received) {}
    public enum Outcome { EXTRACTED, DIED }
    public record Redemption(Pouch next, long credits, Memory memory) {}

    private static Map<Find, Long> add(Map<Find, Long> base, Map<Find, Long> extra) {
        var result = new HashMap<>(base);
        extra.forEach((item, n) -> result.merge(item, n, Math::addExact));
        return result;
    }

    /** 阵亡和历史撤离记录保留原有的待回收货单。 */
    public static Pouch settle(Pouch p, UUID player, long expectedRevision, Outcome outcome) {
        p.checkOwner(player);
        Objects.requireNonNull(outcome);
        if (expectedRevision != p.revision || p.pending.isEmpty()) return p;
        return new Pouch(p.owner, Math.incrementExact(p.revision), Map.of(),
                add(p.settled, p.pending), p.discovered);
    }

    /** 仅核销服务端货单中已结算且与发放记录一致的一件。 */
    public static Redemption redeemOne(Pouch p, UUID player, long expectedRevision, Find item) {
        p.checkOwner(player);
        if (expectedRevision != p.revision || !p.settled.containsKey(item)) return new Redemption(p, 0, Memory.ZERO);
        var remaining = new HashMap<>(p.settled);
        remaining.compute(item, (key, n) -> n == 1 ? null : n - 1);
        var next = new Pouch(p.owner, Math.incrementExact(p.revision), p.pending, remaining, p.discovered);
        return new Redemption(next, item.credits, item.reward(1));
    }

    /** 一键回收全部已结算物品。钱包加法也须检查溢出。 */
    public static Redemption redeem(Pouch p, UUID player, long expectedRevision) {
        p.checkOwner(player);
        if (expectedRevision != p.revision || p.settled.isEmpty())
            return new Redemption(p, 0, Memory.ZERO);
        var next = new Pouch(p.owner, Math.incrementExact(p.revision), p.pending, Map.of(), p.discovered);
        return payout(next, p.settled);
    }

    /** 本趟交货按获得时的价格和品质一次付清。旧货即便与本趟同名也留在原货单。 */
    public static Redemption deliver(Pouch p, UUID player, long expectedRevision) {
        p.checkOwner(player);
        require(expectedRevision == p.revision && !p.pending.isEmpty(), "货单已变化或没有待交货物");
        var next = new Pouch(p.owner, Math.incrementExact(p.revision), Map.of(), p.settled, p.discovered);
        return payout(next, p.pending);
    }

    static Redemption payout(Pouch next, Map<Find,Long> stock) {
        long delta = 0;
        Memory memory = Memory.ZERO;
        for (var entry : stock.entrySet()) {
            Find item = entry.getKey();
            long count = entry.getValue();
            delta = Math.addExact(delta, Math.multiplyExact(count, item.credits));
            memory = memory.plus(item.reward(count));
        }
        return new Redemption(next, delta, memory);
    }
}
