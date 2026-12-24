package greytrade;

import java.util.*;
import static greytrade.TradeRules.*;
import static greytrade.WorldLedger.check;

/** 北方枪弹和泰克配件按完整 ID 和单件组件摘要识别，其他特殊物品只保留摘要。 */
final class Market {
    private static BundledCatalog bundled() {
        try { return BundledCatalog.load(); }
        catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
    }

    enum Status { OPEN, HIDDEN, SPECIAL, EXPLOSIVE }
    enum Slot {
        SCOPE("瞄具"), MUZZLE("枪口"), GRIP("握把"), STOCK("枪托"), LASER("激光"), EXTENDED_MAG("弹匣");
        final String label;
        Slot(String label) { this.label = label; }
    }
    record Part(Slot slot, Status status) {}
    static final Map<String,Part> TECH;
    static final Map<String,BundledCatalog.Quote> NORTH;
    static final Map<String,BundledCatalog.Sample> SAMPLES;
    static final Map<String,String> SAMPLE_IDS;
    static {
        var data = bundled();
        var samples = new HashMap<>(data.samples());
        var ids = new HashMap<String,String>();
        var quotes = new TreeMap<String,BundledCatalog.Quote>();
        samples.forEach((id,sample)->{
            ids.put(sample.digest(),id);
            quotes.put(id,data.quotes().get(id));
        });
        var parts = new TreeMap<String,Part>();
        try {
            for (String row : BundledCatalog.rows("tech.tsv")) {
                var f = row.split("\t",-1);
                check(f.length==5 && f[2].equals("1") && f[3].matches("[0-9a-f]{64}"));
                check(parts.put(f[0],new Part(Slot.valueOf(f[1]),Status.valueOf(f[4])))==null);
                check(samples.put(f[0],new BundledCatalog.Sample(1,f[3]))==null && ids.put(f[3],f[0])==null);
            }
        } catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
        check(parts.keySet().equals(data.attachments().keySet()));
        TECH = Collections.unmodifiableMap(parts);
        SAMPLES = Map.copyOf(samples);
        SAMPLE_IDS = Map.copyOf(ids);
        NORTH = Map.copyOf(quotes);
    }

    static final String PERMIT = "greytrade:northern_permit";
    static final long PRICE = 4;
    static Catalog catalog(BundledCatalog data) {
        return catalog(data,PRICE,PERMIT_PRICE);
    }
    static Catalog catalog(SupplyPrices prices) {
        return catalog(prices.data(),prices.version(),prices.permit());
    }
    private static Catalog catalog(BundledCatalog data, long version, long permit) {
        var offers = new TreeMap<String,Offer>();
        data.quotes().forEach((id,q) -> {
            if (q.kind()==BundledCatalog.Kind.GOODS && !id.equals(PERMIT))
                offers.put(id,new Offer(q.price(),q.count(),null));
        });
        return new Catalog(version,data.membership(),offers,data.attachments(),permit);
    }

    record Intent(long price, String key, int quantity, String payment) {
        Intent(long price, String key, int quantity) { this(price,key,quantity,"g"); }
        Intent {
            check(Set.of("g","mixed","material").contains(payment));
            if (!payment.equals("g")) check(price>PRICE);
        }
        // 保持 v4 已提交订单的请求号，按原命令重试可查到原回执。
        String fingerprint() {
            return price==PRICE ? "Intent[price=4, key="+key+", quantity="+quantity+"]" : toString();
        }
        TradeRules.Order operation() {
            if (key.equals(PERMIT)) {
                check(quantity==1);
                return new Permit();
            }
            if (!key.contains(":")) return new Upgrade(new Level(Weapon.valueOf(key),quantity));
            return new Buy(key,quantity);
        }
    }

    record Trade(Intent intent, String before, String after) implements WorldLedger.InventoryChange {
        boolean needsSave() { return !before.equals(after); }
    }
    static boolean airdrop(Intent intent) {
        return intent.price>PRICE && (intent.key.startsWith("kit:") || SAMPLES.containsKey(intent.key));
    }
    enum Result { COMMIT, CANCEL, CONFLICT }
    record Resolve(UUID ref, Result result) implements WorldLedger.Action {}

    static Map<String,Long> counts(String snapshot) {
        var result = new HashMap<String,Long>();
        var slots = snapshot.split(",",-1);
        check(slots.length==36);
        for (String slot : slots) {
            if (slot.equals("-") || slot.matches("#[a-f0-9]{64}")) continue;
            if (slot.startsWith("@")) {
                check(slot.matches("@[a-z0-9_.-]+:[a-z0-9_./-]+~[a-f0-9]{64}=[1-9][0-9]?"));
                String key = slot.substring(1,slot.indexOf('~'));
                var sample = SAMPLES.get(key);
                check(sample!=null && slot.startsWith("@"+key+"~"+sample.digest()+"="));
                check(Integer.parseInt(slot.substring(slot.indexOf('=')+1))<=sample.limit());
                slot = key + slot.substring(slot.indexOf('='));
            }
            String[] pair = slot.split("=", -1);
            check(pair.length==2 && pair[0].matches("[a-z0-9_.-]+:[a-z0-9_./-]+"));
            long count = Long.parseLong(pair[1]);
            check(count>0 && count<=99);
            result.merge(pair[0],count,Math::addExact);
        }
        return result;
    }

    static Plan quote(WorldLedger.State state, Catalog shop, Intent intent, String snapshot) {
        return quote(state,shop,intent,snapshot,null);
    }

    static Plan quote(WorldLedger.State state, Catalog shop, Intent intent, String snapshot, SupplyPrices prices) {
        check(shop.version()==(prices==null ? PRICE : prices.version()));
        var a = state.account();
        // 容量由服务端在同一个逐槽副本中统一验证。
        var inv = new Inventory(snapshot.equals("-") ? Map.of() : counts(snapshot),Map.of(intent.key,Long.MAX_VALUE));
        boolean kit = intent.key.startsWith("kit:");
        String id = kit ? intent.key.substring(4).replaceFirst("/",":") : intent.key;
        var q = NORTH.containsKey(id) && prices!=null ? prices.data().quotes().get(id) : NORTH.get(id);
        if (!intent.payment.equals("g") && (q==null || q.level()==null))
            throw new IllegalArgumentException("仅枪械可选材料支付");
        if (q!=null) {
            if (q.level()!=null && intent.quantity!=1) throw new IllegalArgumentException("裸枪和起装每单限一把");
            if (kit) check(q.level()!=null && intent.key.equals("kit:"+id.replace(':','/')));
            if (q.level()==null && NORTH.values().stream().noneMatch(g->g.ammo().equals(id) && a.unlocked(g.level())))
                throw new IllegalArgumentException("尚未解锁适配枪种");
            var ammo = kit ? (prices==null ? NORTH : prices.data().quotes()).get(q.ammo()) : null;
            long price = q.price();
            var materials = new TreeMap<String,Long>();
            if (!intent.payment.equals("g")) {
                long total = 0;
                for (var entry : prices.recipe(id).entrySet()) {
                    var key = entry.getKey();
                    long unit = prices.unit(key);
                    long required = entry.getValue();
                    check(required>0);
                    total = Math.addExact(total,Math.multiplyExact(unit,required));
                    long take = intent.payment.equals("material") ? required
                            : Math.min(required,inv.available().getOrDefault(key,0L));
                    if (take>0) materials.put(key,take);
                    price = Math.subtractExact(price,Math.multiplyExact(unit,take));
                }
                check(total==q.price());
            }
            if (kit) price=Math.addExact(price,ammo.price());
            var offer = new Offer(price,q.count(),q.level(),materials);
            var single = new Catalog(shop.version(),shop.costs(),Map.of(intent.key,offer),Map.of());
            var purchase = plan(a.owner(),a,state.pouch(),inv,single,new Request(a.revision(),intent.price,intent.operation()));
            if (!kit) return purchase;
            return new Plan(purchase.next(),purchase.nextPouch(),purchase.take(),
                    Map.of(id,(long)intent.quantity,q.ammo(),Math.multiplyExact((long)intent.quantity,ammo.count())));
        }
        return plan(a.owner(),a,state.pouch(),inv,shop,new Request(a.revision(),intent.price,intent.operation()));
    }

    static Account reserve(WorldLedger.State state, Catalog shop, Trade t) {
        return reserve(state,shop,t,null).account();
    }

    /** 实物发生变化时先暂扣，空投清单只在存档核实后入账。 */
    record Reservation(Account account, Map<String,Long> cargo) {}
    static Reservation reserve(WorldLedger.State state, Catalog shop, Trade t, SupplyPrices prices) {
        var plan = quote(state,shop,t.intent,t.before,prices);
        var next = plan.next();
        if (t.intent.operation() instanceof Permit) {
            check(t.before.equals("-") && t.after.equals("-"));
            return new Reservation(next,Map.of());
        }
        boolean ship = airdrop(t.intent);
        var cargo = ship ? plan.give() : Map.<String,Long>of();
        if (ship && plan.take().isEmpty()) {
            check(!t.needsSave() && (!t.before.equals("-") || t.intent.payment.equals("g")));
            return new Reservation(next,cargo);
        }
        check(t.needsSave() && next.revision()<Long.MAX_VALUE);
        var expected = counts(t.before);
        plan.take().forEach((id,n)->expected.merge(id,-n,Math::addExact));
        expected.values().removeIf(n->n==0);
        if (!ship) plan.give().forEach((id,n)->expected.merge(id,n,Math::addExact));
        check(expected.equals(counts(t.after)));
        var b = t.before.split(",");
        var a = t.after.split(",");
        for (int i=0;i<36;i++) {
            if (b[i].equals(a[i])) continue;
            String token = (b[i].equals("-") ? a[i] : b[i]).split("=")[0];
            String id = token.startsWith("@") ? token.substring(1,token.indexOf('~')) : token;
            check(token.startsWith("@")==SAMPLES.containsKey(id));
            if (NORTH.containsKey(id) && NORTH.get(id).level()!=null) check(a[i].endsWith("=1") && b[i].equals("-"));
            check(plan.take().containsKey(id) || (!ship && plan.give().containsKey(id)));
            int from = b[i].equals("-") ? 0 : Integer.parseInt(b[i].split("=")[1]);
            int to = a[i].equals("-") ? 0 : Integer.parseInt(a[i].split("=")[1]);
            check(plan.take().containsKey(id) ? from>to : from<to);
            check((a[i].equals("-") || a[i].startsWith(token+"=")) && (b[i].equals("-") || b[i].startsWith(token+"=")));
        }
        return new Reservation(new Account(next.owner(),next.revision(),next.credits(),next.permits(),
                state.account().tiers(),next.memory()),cargo);
    }

    static Account resolve(Account a, WorldLedger.Receipt held, Result result) {
        long g = a.credits(), permits = a.permits();
        var tiers = new EnumMap<>(a.tiers());
        var t = (Trade)held.order().action();
        var memory = a.memory();
        if (result==Result.CANCEL) {
            memory = memory.plus(held.before().memory().minus(held.after().memory()));
            g = Math.addExact(g,held.before().credits()-held.after().credits());
            permits = Math.addExact(permits,held.before().permits()-held.after().permits());
        } else if (result==Result.COMMIT && t.intent.operation() instanceof Upgrade(Level level)) {
            tiers.put(level.type(),level.tier());
        }
        return new Account(a.owner(),Math.incrementExact(a.revision()),g,permits,tiers,memory);
    }
}
