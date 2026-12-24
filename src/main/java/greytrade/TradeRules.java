package greytrade;

import greytrade.FindRules.Memory;
import greytrade.FindRules.Pouch;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** 纯规则层。调用方负责鉴权、锁定玩家、生成库存快照及原子提交。 */
public final class TradeRules {
    private TradeRules() {}

    public static final String VERSION = "0.4";
    public static final long PERMIT_PRICE = 300;
    public static final String IRON = "minecraft:iron_ingot";
    public static final String DIAMOND = "minecraft:diamond";
    public enum Weapon { PISTOL, SHOTGUN, SMG, SNIPER, RIFLE, MG, RPG }
    public record Level(Weapon type, int tier) {
        public Level {
            Objects.requireNonNull(type);
            require(tier >= 1 && tier <= 3);
        }
    }
    public record Cost(long iron, long diamond, int permits) {
        public Cost {
            require(iron >= 0 && diamond >= 0 && permits >= 0);
        }
    }

    private static void require(boolean ok) {
        if (!ok) throw new IllegalArgumentException("无效的交易数据");
    }

    public static Map<Level, Cost> readCosts(Path file) throws IOException {
        return parseCosts(Files.readAllLines(file));
    }

    static Map<Level, Cost> parseCosts(List<String> rows) {
        require(!rows.isEmpty() && rows.getFirst().equals("type\ttier\tiron\tdiamond\tpermits"));
        var costs = new HashMap<Level, Cost>();
        for (String row : rows.subList(1, rows.size())) {
            String[] f = row.split("\t", -1);
            require(f.length == 5);
            var level = new Level(Weapon.valueOf(f[0].toUpperCase(java.util.Locale.ROOT)),
                                  Integer.parseInt(f[1]));
            var cost = new Cost(Long.parseLong(f[2]), Long.parseLong(f[3]), Integer.parseInt(f[4]));
            require(costs.putIfAbsent(level, cost) == null);
        }
        checkCosts(costs);
        return Map.copyOf(costs);
    }

    private static void checkCosts(Map<Level, Cost> costs) {
        require(costs.size() == Weapon.values().length * 3);
        for (Weapon type : Weapon.values()) {
            for (int tier = 3; tier >= 1; tier--) {
                Cost c = costs.get(new Level(type, tier));
                require(c != null);
                if (type == Weapon.PISTOL && tier == 3) require(c.equals(new Cost(0, 0, 0)));
                else require(c.iron > 0 && c.diamond > 0 && c.permits == 1);
            }
        }
    }

    /** tier 越小权限越高，0 或缺省表示未解锁。许可仅记在持有者账户。 */
    public record Account(UUID owner, long revision, long credits, long permits, Map<Weapon, Integer> tiers,
                          Memory memory) {
        public Account {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(memory);
            require(revision >= 0 && credits >= 0 && permits >= 0);
            tiers = Map.copyOf(tiers);
            require(tiers.getOrDefault(Weapon.PISTOL, 0) != 0);
            tiers.values().forEach(t -> require(t >= 0 && t <= 3));
        }
        public static Account initial(UUID owner) {
            return new Account(owner, 0, 0, 0, Map.of(Weapon.PISTOL, 3), Memory.ZERO);
        }
        public int tier(Weapon type) { return tiers.getOrDefault(type, 0); }
        public boolean unlocked(Level level) {
            int current = tier(level.type);
            return current > 0 && current <= level.tier;
        }
    }

    /** 商品键使用完整物品或 GunId/AmmoId。普通材料可省略会员门槛。 */
    public record Offer(long credits, long units, Level required, Map<String,Long> materials) {
        public Offer(long credits, long units, Level required) { this(credits,units,required,Map.of()); }
        public Offer {
            materials = Map.copyOf(materials);
            require(credits >= 0 && units > 0 && (credits > 0 || !materials.isEmpty()));
            if (!materials.isEmpty()) require(required != null && units == 1);
            materials.values().forEach(n -> require(n > 0));
        }
    }

    /** 泰克改枪店按件收费。档位由 AttachmentId 确定，与枪种会员无关。 */
    public record Attachment(int tier, long credits) {
        public Attachment { require(tier >= 0 && tier <= 3 && credits > 0); }
        public Memory cost(long count) {
            require(count >= 1 && count <= 64);
            return switch (tier) {
                case 0 -> new Memory(0, 0, count);
                case 1 -> new Memory(0, count, 0);
                case 2 -> new Memory(count, 0, 0);
                default -> Memory.ZERO;
            };
        }
    }

    public static Map<String, Attachment> readAttachments(Path file) throws IOException {
        return parseAttachments(Files.readAllLines(file));
    }

    static Map<String, Attachment> parseAttachments(List<String> rows) {
        require(!rows.isEmpty() && rows.getFirst().equals("id\ttier\tprice"));
        var items = new HashMap<String, Attachment>();
        for (String row : rows.subList(1, rows.size())) {
            String[] f = row.split("\t", -1);
            require(f.length == 3 && f[0].matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
            var part = new Attachment(Integer.parseInt(f[1]), Long.parseLong(f[2]));
            require(items.putIfAbsent(f[0], part) == null);
        }
        require(items.values().stream().map(Attachment::tier).distinct().count() == 4);
        return Map.copyOf(items);
    }

    public record Catalog(long version, Map<Level, Cost> costs, Map<String, Offer> offers,
                          Map<String, Attachment> attachments, long permitPrice) {
        public Catalog(long version, Map<Level, Cost> costs, Map<String, Offer> offers,
                       Map<String, Attachment> attachments) {
            this(version,costs,offers,attachments,PERMIT_PRICE);
        }
        public Catalog {
            require(version >= 0 && permitPrice > 0);
            costs = Map.copyOf(costs);
            checkCosts(costs);
            offers = Map.copyOf(offers);
            attachments = Map.copyOf(attachments);
            for (String id : offers.keySet()) require(!id.isBlank() && !attachments.containsKey(id));
            for (String id : attachments.keySet()) require(!id.isBlank());
        }
    }

    /** 仅接受服务端已核验的实物数和按具体商品模拟插入得到的可容纳件数。 */
    public record Inventory(Map<String, Long> available, Map<String, Long> space) {
        public Inventory {
            available = Map.copyOf(available);
            space = Map.copyOf(space);
            available.values().forEach(n -> require(n >= 0));
            space.values().forEach(n -> require(n >= 0));
        }
    }

    public sealed interface Order permits Permit, Upgrade, Buy, RedemptionOrder {}
    public record Permit() implements Order {}
    public record Upgrade(Level target) implements Order {
        public Upgrade { Objects.requireNonNull(target); }
    }
    public record Buy(String id, long packs) implements Order {
        public Buy { require(!id.isBlank() && packs > 0 && packs <= 64); }
    }
    /** 格雷只核销已结算货单。客户端不能指定 G、品质或记忆数。 */
    public sealed interface RedemptionOrder extends Order permits RedeemAll, RedeemOne {
        long pouchRevision();
    }
    public record RedeemAll(long pouchRevision) implements RedemptionOrder {
        public RedeemAll { require(pouchRevision >= 0); }
    }
    public record RedeemOne(long pouchRevision, String id, String version)
            implements RedemptionOrder {
        public RedeemOne {
            require(pouchRevision >= 0 && !id.isBlank() && !version.isBlank());
        }
    }
    public record Request(long revision, long catalogVersion, Order order) {
        public Request {
            require(revision >= 0 && catalogVersion >= 0);
            Objects.requireNonNull(order);
        }
    }

    /** 账户与货单修订、报价和背包均未改变时，连同请求回执原子提交。 */
    public record Plan(Account next, Pouch nextPouch, Map<String, Long> take, Map<String, Long> give) {
        public Plan {
            take = Map.copyOf(take);
            give = Map.copyOf(give);
        }
    }

    public enum Reason { WRONG_OWNER, STALE_ACCOUNT, STALE_PRICE, STALE_POUCH, UNKNOWN_ITEM, WRONG_TIER,
        LOCKED, NO_PERMIT, NO_CREDITS, NO_MEMORY, MISSING_ITEMS, NO_SPACE, OVERFLOW }
    public static final class Denied extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public final Reason reason;
        private Denied(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }
    }

    public static Plan plan(UUID caller, Account a, Pouch pouch, Inventory inv, Catalog shop, Request r) {
        if (!a.owner.equals(caller) || !pouch.owner().equals(caller)) throw new Denied(Reason.WRONG_OWNER);
        if (r.revision != a.revision) throw new Denied(Reason.STALE_ACCOUNT);
        if (r.catalogVersion != shop.version) throw new Denied(Reason.STALE_PRICE);
        try {
            return evaluate(a, pouch, inv, shop, r.order);
        } catch (ArithmeticException overflow) {
            throw new Denied(Reason.OVERFLOW);
        }
    }

    private static Plan evaluate(Account a, Pouch pouch, Inventory inv, Catalog shop, Order order) {
        long credits = a.credits;
        long permits = a.permits;
        Memory memory = a.memory;
        var tiers = new EnumMap<>(a.tiers);
        Map<String, Long> take = Map.of(), give = Map.of();
        switch (order) {
            case Permit ignored -> {
                if (credits < shop.permitPrice) throw new Denied(Reason.NO_CREDITS);
                credits -= shop.permitPrice;
                permits = Math.incrementExact(permits);
            }
            case Upgrade(Level level) -> {
                int current = a.tier(level.type);
                if (level.tier != (current == 0 ? 3 : current - 1)) throw new Denied(Reason.WRONG_TIER);
                Cost cost = shop.costs.get(level);
                if (permits < cost.permits) throw new Denied(Reason.NO_PERMIT);
                take = Map.of(IRON, cost.iron, DIAMOND, cost.diamond);
                permits -= cost.permits;
                tiers.put(level.type, level.tier);
            }
            case Buy(String id, long packs) -> {
                Attachment part = shop.attachments.get(id);
                long price, units;
                Memory cost = Memory.ZERO;
                if (part != null) {
                    cost = part.cost(packs);
                    price = Math.multiplyExact(part.credits, packs);
                    units = packs;
                } else {
                    Offer offer = shop.offers.get(id);
                    if (offer == null) throw new Denied(Reason.UNKNOWN_ITEM);
                    if (offer.required != null && !a.unlocked(offer.required)) throw new Denied(Reason.LOCKED);
                    if (!offer.materials.isEmpty()) {
                        require(packs == 1);
                        take = offer.materials;
                    }
                    price = Math.multiplyExact(offer.credits, packs);
                    units = Math.multiplyExact(offer.units, packs);
                }
                if (credits < price) throw new Denied(Reason.NO_CREDITS);
                if (!memory.covers(cost)) throw new Denied(Reason.NO_MEMORY);
                if (inv.space.getOrDefault(id, 0L) < units) throw new Denied(Reason.NO_SPACE);
                credits -= price;
                memory = memory.minus(cost);
                give = Map.of(id, units);
            }
            case RedemptionOrder request -> {
                if (request.pouchRevision() != pouch.revision()) throw new Denied(Reason.STALE_POUCH);
                var sale = switch (request) {
                    case RedeemAll all -> FindRules.redeem(pouch, a.owner, all.pouchRevision);
                    case RedeemOne one -> {
                        var item = pouch.settled().keySet().stream()
                                .filter(f -> f.id().equals(one.id) && f.version().equals(one.version))
                                .findFirst().orElseThrow(() -> new Denied(Reason.MISSING_ITEMS));
                        yield FindRules.redeemOne(pouch, a.owner, one.pouchRevision, item);
                    }
                };
                if (sale.credits() == 0) throw new Denied(Reason.MISSING_ITEMS);
                credits = Math.addExact(credits, sale.credits());
                memory = memory.plus(sale.memory());
                pouch = sale.next();
            }
        }
        for (var entry : take.entrySet()) {
            if (inv.available.getOrDefault(entry.getKey(), 0L) < entry.getValue())
                throw new Denied(Reason.MISSING_ITEMS);
        }
        return new Plan(new Account(a.owner, Math.incrementExact(a.revision), credits, permits, tiers, memory),
                        pouch, take, give);
    }
}
